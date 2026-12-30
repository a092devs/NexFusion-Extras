package io.github.a092devs.nexfusion.extras.facebooklite

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import app.fblite.extension.Host
import app.fblite.extension.UseSystemFontPatch
import app.fblite.extension.feedfont.SystemRasterizer
import app.fblite.extension.hideads544.SponsoredPosts
import app.fblite.extension.settings.MorpheLog
import app.fblite.extension.settings.MorpheSettings
import app.fblite.extension.video.VideoFeatures
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodHook.MethodHookParam
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.common.SafeModeGuard
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runtime bootstrap shared by the Facebook Lite patches (544.0.0.11.106).
 *
 * The Morphe patches of israfilbd/facebook-lite-morphe inject calls into
 * ClientApplicationSplittedShell.attachBaseContext and shadow classes of the compressed secondary
 * superpack dex. NexFusion cannot edit the APK, so this port:
 *  - sets [Host] so the ported extension code can reach app classes through the app's class loader;
 *  - watches the app's superpack class loader (X.083) for the classes the patches hook
 *    (X.155 props decoder, X.0eI glyph rasterizer, MainActivity) and installs runtime hooks on them;
 *  - installs the settings trigger, the external browser redirect and the video feature watcher.
 */
internal object FacebookLiteRuntime {
    const val PACKAGE = "com.facebook.lite"
    const val MAIN_ACTIVITY = "com.facebook.lite.MainActivity"
    const val SUPPORTED_VERSION = "544.0.0.11.106"
    private const val SETTINGS_ACTION = "io.github.a092devs.nexfusion.extras.facebooklite.OPEN_SETTINGS"
    private const val SETTINGS_EXTRA = "nexfusion_settings"
    private const val SETTINGS_SHORTCUT_ID = "nexfusion_settings"

    /** In-app browser activities declared in the 544 manifest, plus upstream's two names. */
    private val IN_APP_BROWSER_ACTIVITIES = setOf(
        "com.facebook.browser.lite.BrowserLiteInMainProcessActivity",
        "com.facebook.lite.inappbrowser.common.BrowserLiteProxyActivity",
        "com.facebook.browser.lite.BrowserLiteActivity",
        "com.facebook.lite.inappbrowser.activity.FBLiteBrowserLiteInMainProcessActivity",
        "com.facebook.lite.inappbrowser.activity.FBLiteBrowserLiteActivity",
    )

    private val HOME_TRIGGER_DESCRIPTIONS = setOf(
        "home", "feed", "news feed", "inicio", "accueil", "startseite", "главная", "होम", "الرئيسية",
        "首页", "首頁", "홈",
    )
    private val TOP_TRIGGER_DESCRIPTIONS = setOf("facebook", "facebook lite", "logo")
    private val BOTTOM_TRIGGER_DESCRIPTIONS = setOf("menu", "more", "profile", "you", "me", "account")

    @Volatile private var appLoader: ClassLoader? = null
    @Volatile private var appRef: Application? = null

    private val loaderHooksInstalled = AtomicBoolean(false)
    private val watchers = ConcurrentHashMap<String, CopyOnWriteArrayList<(Class<*>) -> Unit>>()
    private val dispatched = ConcurrentHashMap.newKeySet<String>()
    private val installedOnce = ConcurrentHashMap.newKeySet<String>()

    private val videoWatcherInstalled = AtomicBoolean(false)
    private val settingsInstalled = AtomicBoolean(false)
    private val browserHooksInstalled = AtomicBoolean(false)
    private val shortcutPublished = AtomicBoolean(false)
    private val fontBlock = FontBlockState()

    /** Original long-click state of every view whose long-clickable flag the scanner changed. */
    private val armedViews: MutableMap<View, Boolean> = Collections.synchronizedMap(WeakHashMap())
    @Volatile private var lastDialogAtMs = 0L
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    // ---------------------------------------------------------------- base

    /** Fills Host in and starts watching the app's secondary-dex loader. Idempotent. */
    fun ensure(classLoader: ClassLoader, application: Application) {
        appLoader = classLoader
        appRef = application
        Host.init(classLoader, application.applicationInfo.dataDir)
        installLoaderWatchers()
    }

    fun versionName(application: Application? = appRef): String? {
        val app = application ?: return null
        return runCatching {
            app.packageManager.getPackageInfo(app.packageName, 0).versionName
        }.getOrNull()
    }

    private fun installLoaderWatchers() {
        if (loaderHooksInstalled.get()) return
        val loader = appLoader ?: return
        val x083 = runCatching { Class.forName("X.083", false, loader) }.getOrNull() ?: return
        if (!loaderHooksInstalled.compareAndSet(false, true)) return

        val callback = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (param.throwable != null) return
                val loaded = param.result as? Class<*> ?: return
                if (watchers.containsKey(loaded.name)) dispatch(loaded)
            }
        }
        runCatching { XposedBridge.hookAllMethods(x083, "loadClass", callback) }
            .onFailure { PatcherLog.warn(it) { "Facebook Lite: X.083.loadClass hook failed" } }
        runCatching { XposedBridge.hookAllMethods(x083, "findClass", callback) }
            .onFailure { PatcherLog.warn(it) { "Facebook Lite: X.083.findClass hook failed" } }
        // Classes can also be defined directly through the static DexFile.loadClass helper.
        runCatching { XposedBridge.hookAllMethods(x083, "A02", callback) }
            .onFailure { PatcherLog.info(it) { "Facebook Lite: X.083.A02 hook skipped" } }
        PatcherLog.state { "Facebook Lite: secondary-dex class watcher installed on X.083" }

        for (name in watchers.keys.toList()) tryImmediate(name)
    }

    /** Runs [onLoaded] once, as soon as the app's class loader has a class with [name]. */
    private fun whenClassLoaded(name: String, onLoaded: (Class<*>) -> Unit) {
        watchers.computeIfAbsent(name) { CopyOnWriteArrayList() }.add(onLoaded)
        installLoaderWatchers()
        tryImmediate(name)
    }

    private fun tryImmediate(name: String) {
        if (dispatched.contains(name)) return
        val loader = appLoader ?: return
        val cls = runCatching { Class.forName(name, false, loader) }.getOrNull() ?: return
        dispatch(cls)
    }

    private fun dispatch(cls: Class<*>) {
        val callbacks = watchers[cls.name] ?: return
        if (!dispatched.add(cls.name)) return
        for (callback in callbacks) {
            runCatching { callback(cls) }
                .onFailure { PatcherLog.error(it) { "Facebook Lite: hooks for ${cls.name} failed" } }
        }
    }

    private fun once(key: String): Boolean = installedOnce.add(key)

    // ---------------------------------------------------------------- hide sponsored posts

    /** Hooks X.155.A02(container, ...) after the container is decoded and hides sponsored posts in it. */
    fun hookPropsDecoder() {
        if (!once("props-decoder")) return
        whenClassLoaded("X.155") { cls ->
            val hooks = XposedBridge.hookAllMethods(
                cls,
                "A02",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.throwable != null) return
                        runCatching { SponsoredPosts.afterDecode(param.args.getOrNull(0)) }
                            .onFailure { PatcherLog.info(it) { "Facebook Lite: sponsored post filter failed" } }
                    }
                },
            )
            PatcherLog.state { "Facebook Lite: X.155 decoder hooked (${hooks.size} methods)" }
        }
    }

    // ---------------------------------------------------------------- feed font

    /** Hooks the X.0eI constructor and A03 rasterizer, replacing it with the system-font renderer. */
    fun hookFeedFont() {
        if (!once("feed-font")) return
        whenClassLoaded("X.0eI") { cls ->
            XposedBridge.hookAllConstructors(
                cls,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        SystemRasterizer.attach(param.thisObject, param.args)
                    }
                },
            )
            val hooks = XposedBridge.hookAllMethods(
                cls,
                "A03",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val self = param.thisObject ?: return
                        if (!SystemRasterizer.canHandle(self)) return
                        val data = param.args.getOrNull(0) as? ByteArray ?: return
                        val c = param.args.getOrNull(1) as? Char ?: return
                        // A null replacement (failed reflection, full atlas, missing fallback glyph) leaves
                        // the result unset so the app's own A03 draws the glyph.
                        val replacement = glyphOrFallback { SystemRasterizer.rasterize(self, data, c) }
                        if (replacement != null) param.result = replacement
                    }
                },
            )
            PatcherLog.state { "Facebook Lite: feed font hooks installed on X.0eI (${hooks.size} methods)" }
        }
    }

    // ---------------------------------------------------------------- video features

    fun installVideoFeatures(application: Application) {
        if (!videoWatcherInstalled.compareAndSet(false, true)) return
        VideoFeatures.install(application)
        PatcherLog.state { "Facebook Lite: video feature watcher installed" }
    }

    fun isSettingsInstalled(): Boolean = settingsInstalled.get()

    /** Marks that the "Use system font" patch ran in this process, so the font folders must stay blocked. */
    fun markFontBlockActive() {
        fontBlock.markBlockRequested()
    }

    /**
     * Internal cleanup patch body. The check is posted to the main looper instead of running inline:
     * on a heavy startup NexFusion runs unnamed patches first and posts the named patches at the
     * front of the main queue afterwards, so "Use system font" has either run (markBlockRequested)
     * or been skipped by the time this posted check runs. If it did not run, the .blocked font
     * folders from an earlier launch are removed.
     */
    fun scheduleFontCleanup(application: Application) {
        Handler(Looper.getMainLooper()).post {
            if (fontBlock.shouldRestoreBlockedFonts()) {
                UseSystemFontPatch.restoreDownloadedFonts(application)
            }
        }
    }

    // ---------------------------------------------------------------- settings

    fun installSettings(application: Application) {
        if (!settingsInstalled.compareAndSet(false, true)) return
        applyFontScale(application)
        MorpheLog.init(application)
        runCatching {
            val prefs = application.getSharedPreferences(MorpheSettings.PREFERENCES, Context.MODE_PRIVATE)
            SafeModeGuard.attach(application, "facebooklite", prefs) { activity ->
                FacebookLiteSettings.show(activity)
            }
        }.onFailure { PatcherLog.info(it) { "Facebook Lite: SafeModeGuard attach skipped" } }
        installSettingsTriggers()
    }

    private fun applyFontScale(application: Application) {
        runCatching {
            val base = application.baseContext ?: return
            val wrapped = MorpheSettings.wrapBaseContext(base)
            if (wrapped !== base) {
                // NexFusion runs patches after the app's attachBaseContext has returned; installing the
                // configuration context as the application's base context still happens before onCreate().
                val field = XposedHelpers.findField(ContextWrapper::class.java, "mBase")
                field.isAccessible = true
                field.set(application, wrapped)
                PatcherLog.state { "Facebook Lite: base context wrapped for the chosen font scale" }
            }
        }.onFailure { PatcherLog.warn(it) { "Facebook Lite: font scale could not be applied" } }
    }

    private fun installSettingsTriggers() {
        val onCreate = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (activity.javaClass.name != MAIN_ACTIVITY) return
                if (!consumeSettingsIntent(activity.intent)) return
                val decor = activity.window?.decorView
                if (decor != null) decor.post { FacebookLiteSettings.show(activity) }
                else FacebookLiteSettings.show(activity)
            }
        }
        val onNewIntent = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (activity.javaClass.name != MAIN_ACTIVITY) return
                // getIntent() still returns the original launch intent here; the new one is the argument.
                val incoming = param.args.getOrNull(0) as? Intent ?: return
                if (!consumeSettingsIntent(incoming)) return
                val decor = activity.window?.decorView
                if (decor != null) decor.post { FacebookLiteSettings.show(activity) }
                else FacebookLiteSettings.show(activity)
            }
        }
        val onResume = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                if (activity.javaClass.name != MAIN_ACTIVITY) return
                publishShortcut(activity)
                FacebookLiteOverlay.attach(activity)
                val decor = activity.window?.decorView ?: return
                decor.post { armTriggers(activity) }
                decor.postDelayed({ armTriggers(activity) }, 1200L)
            }
        }

        runCatching { XposedBridge.hookAllMethods(Activity::class.java, "onCreate", onCreate) }
        runCatching { XposedBridge.hookAllMethods(Activity::class.java, "onNewIntent", onNewIntent) }
        runCatching { XposedBridge.hookAllMethods(Activity::class.java, "onResume", onResume) }

        // MainActivity is in the superpack dex; hooking its own overrides keeps the triggers working
        // even if an override skips its super call. The callbacks above are idempotent, so the
        // double delivery when MainActivity does call super is harmless.
        whenClassLoaded(MAIN_ACTIVITY) { cls ->
            runCatching { XposedBridge.hookAllMethods(cls, "onCreate", onCreate) }
                .onFailure { PatcherLog.info(it) { "Facebook Lite: MainActivity.onCreate hook skipped" } }
            runCatching { XposedBridge.hookAllMethods(cls, "onNewIntent", onNewIntent) }
                .onFailure { PatcherLog.info(it) { "Facebook Lite: MainActivity.onNewIntent hook skipped" } }
            runCatching { XposedBridge.hookAllMethods(cls, "onResume", onResume) }
                .onFailure { PatcherLog.info(it) { "Facebook Lite: MainActivity.onResume hook skipped" } }
        }

        // Long-press trigger on a Home / Menu style tab, mirroring the Facebook and Instagram ports.
        runCatching {
            XposedHelpers.findAndHookMethod(
                View::class.java,
                "setContentDescription",
                CharSequence::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val view = param.thisObject as? View ?: return
                        val desc = normalizeDescription(param.args.getOrNull(0) as? CharSequence)
                        if (desc in HOME_TRIGGER_DESCRIPTIONS ||
                            desc in TOP_TRIGGER_DESCRIPTIONS ||
                            desc in BOTTOM_TRIGGER_DESCRIPTIONS
                        ) {
                            armLongClick(view)
                        } else {
                            // A recycled view must not keep the long-press behaviour of its old content.
                            disarmLongClick(view)
                        }
                    }
                },
            )
            XposedHelpers.findAndHookMethod(
                View::class.java,
                "setLongClickable",
                Boolean::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val view = param.thisObject as? View ?: return
                        if (param.args.getOrNull(0) == false && isArmed(view) && isTriggerViewNow(view)) {
                            param.args[0] = true
                        }
                    }
                },
            )
            val performLongClick = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    // Re-check the current description and position: recycled views keep listeners.
                    if (!isTriggerViewNow(view)) return
                    openSettings(view.context)
                    param.result = true
                }
            }
            XposedHelpers.findAndHookMethod(View::class.java, "performLongClick", performLongClick)
            runCatching {
                XposedHelpers.findAndHookMethod(
                    View::class.java,
                    "performLongClick",
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                    performLongClick,
                )
            }
        }.onFailure { PatcherLog.info(it) { "Facebook Lite: long-press trigger hook skipped" } }

        PatcherLog.state { "Facebook Lite: settings triggers installed" }
    }

    private fun consumeSettingsIntent(intent: Intent?): Boolean {
        val target = intent ?: return false
        if (!isSettingsLaunchIntent(target.action, target.getBooleanExtra(SETTINGS_EXTRA, false))) return false
        // Keep ACTION_MAIN for the app's own launch handling; only take our trigger away.
        if (target.action == SETTINGS_ACTION) target.action = null
        target.removeExtra(SETTINGS_EXTRA)
        return true
    }

    private fun publishShortcut(activity: Activity) {
        if (!shortcutPublished.compareAndSet(false, true)) return
        runCatching {
            val manager = activity.getSystemService(ShortcutManager::class.java) ?: return
            // A plain launcher intent with an extra: the app handles it like its normal launch,
            // and the consume hook below opens the settings dialog and clears the extra.
            val intent = Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .setClassName(activity.packageName, MAIN_ACTIVITY)
                .putExtra(SETTINGS_EXTRA, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val shortcut = ShortcutInfo.Builder(activity, SETTINGS_SHORTCUT_ID)
                .setShortLabel("NexFusion")
                .setLongLabel("Facebook Lite NexFusion settings")
                .setIntent(intent)
                .build()
            // pushDynamicShortcut was added in Android 11 (API 30). addDynamicShortcuts (API 25)
            // adds ours without touching the shortcuts the app already publishes.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                manager.pushDynamicShortcut(shortcut)
            } else {
                manager.addDynamicShortcuts(listOf(shortcut))
            }
            PatcherLog.state { "Facebook Lite: settings shortcut pushed to the launcher" }
        }.onFailure { PatcherLog.info(it) { "Facebook Lite: settings shortcut could not be pushed" } }
    }

    private fun armLongClick(view: View) {
        synchronized(armedViews) {
            if (armedViews.containsKey(view)) return
            armedViews[view] = view.isLongClickable
        }
        runCatching { view.isLongClickable = true }
    }

    private fun disarmLongClick(view: View) {
        val original = synchronized(armedViews) { armedViews.remove(view) } ?: return
        // Restore the state the view had before arming, but only if we were the ones changing it.
        if (!original) runCatching { view.isLongClickable = false }
    }

    private fun isArmed(view: View): Boolean = synchronized(armedViews) { armedViews.containsKey(view) }

    private fun normalizeDescription(desc: CharSequence?): String {
        val raw = desc?.toString()?.trim()?.lowercase(Locale.ROOT) ?: return ""
        if (raw.isEmpty()) return ""
        return raw.substringBefore(',').substringBefore('.').trim()
    }

    private fun isLogoResource(view: View): Boolean {
        if (view.id == View.NO_ID || view.height <= 0) return false
        val name = runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()?.lowercase(Locale.ROOT) ?: return false
        return name.contains("logo") || name.contains("wordmark")
    }

    /** Current trigger check: description match in the edge zones, or a logo/wordmark view at the top. */
    private fun isTriggerViewNow(view: View): Boolean {
        val metrics = view.resources.displayMetrics
        val screenHeight = metrics.heightPixels.coerceAtLeast(1)
        val loc = IntArray(2)
        view.getLocationOnScreen(loc)
        val centerY = loc[1] + view.height / 2
        val topZone = centerY in 0..(screenHeight * 0.16f).toInt()
        val bottomZone = centerY >= (screenHeight * 0.84f).toInt() && centerY <= screenHeight
        val desc = normalizeDescription(view.contentDescription)
        if (desc.isEmpty()) return topZone && isLogoResource(view)
        return (desc in HOME_TRIGGER_DESCRIPTIONS && (topZone || bottomZone)) ||
            (desc in TOP_TRIGGER_DESCRIPTIONS && topZone) ||
            (desc in BOTTOM_TRIGGER_DESCRIPTIONS && bottomZone)
    }

    private fun armTriggers(activity: Activity) {
        if (activity.javaClass.name != MAIN_ACTIVITY) return
        runCatching {
            val decor = activity.window?.decorView ?: return
            val queue = ArrayDeque<View>()
            queue.add(decor)
            var visited = 0
            while (queue.isNotEmpty() && visited < 2000) {
                val view = queue.removeFirst()
                visited++
                if (view.visibility != View.VISIBLE) continue
                if (view is ViewGroup) {
                    for (i in 0 until view.childCount) view.getChildAt(i)?.let(queue::add)
                }
                if (isTriggerViewNow(view)) armLongClick(view)
            }
        }.onFailure { PatcherLog.info(it) { "Facebook Lite: trigger scan failed" } }
    }

    private fun openSettings(context: Context?) {
        val activity = findActivity(context) ?: return
        val now = SystemClock.uptimeMillis()
        if (now - lastDialogAtMs < 600L) return
        lastDialogAtMs = now
        if (Looper.myLooper() == Looper.getMainLooper()) FacebookLiteSettings.show(activity)
        else mainHandler.post { FacebookLiteSettings.show(activity) }
    }

    private fun findActivity(context: Context?): Activity? {
        var current = context
        var depth = 0
        while (current != null && depth++ < 10) {
            if (current is Activity) return current
            current = (current as? ContextWrapper)?.baseContext
        }
        return null
    }

    // ---------------------------------------------------------------- in-app browser redirect

    fun installExternalBrowserHooks() {
        if (!browserHooksInstalled.compareAndSet(false, true)) return
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                rewriteInAppBrowserIntent(param)
            }
        }
        var hooked = 0
        fun hookStarts(cls: Class<*>) {
            for (method in cls.declaredMethods) {
                if (method.name != "startActivity" &&
                    method.name != "startActivityForResult" &&
                    method.name != "startActivityIfNeeded"
                ) continue
                if (method.parameterTypes.isEmpty() || method.parameterTypes[0] != Intent::class.java) continue
                runCatching {
                    XposedBridge.hookMethod(method, hook)
                    hooked++
                }
            }
        }
        runCatching { hookStarts(Activity::class.java) }
        runCatching { hookStarts(ContextWrapper::class.java) }
        runCatching { hookStarts(Class.forName("android.app.ContextImpl")) }
        PatcherLog.state { "Facebook Lite: in-app browser redirect hooks installed ($hooked methods)" }
    }

    /** True for an http(s) URL aimed at one of the app's in-app browser activities. */
    internal fun isInAppBrowserRedirect(url: String?, componentClass: String?): Boolean {
        if (url == null || componentClass == null || componentClass !in IN_APP_BROWSER_ACTIVITIES) return false
        return url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
    }

    /** True when an intent asks for the NexFusion settings screen. */
    internal fun isSettingsLaunchIntent(action: String?, hasSettingsExtra: Boolean): Boolean =
        hasSettingsExtra || action == SETTINGS_ACTION

    private fun rewriteInAppBrowserIntent(param: MethodHookParam) {
        val original = param.args.getOrNull(0) as? Intent ?: return
        val url = original.data?.toString()
        if (!isInAppBrowserRedirect(url, original.component?.className)) return
        // Fresh intent: none of the original extras, ClipData, selector or grant flags reach the browser.
        val external = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        param.args[0] = external
        PatcherLog.info { "Facebook Lite: redirecting in-app browser link to the system browser" }
    }
}

/**
 * Runs [render] and yields its glyph, or null on any failure or null result. Callers then leave the
 * hooked method's result unset so the app's original implementation runs.
 */
internal fun glyphOrFallback(render: () -> Any?): Any? = runCatching(render).getOrNull()

/**
 * Whether the named "Use system font" patch ran before the deferred font-cleanup check.
 * NexFusion can apply unnamed patches before named ones (heavy startup), so the check must not
 * run inline; by the time the main-looper check executes, a selected named patch has marked it.
 */
internal class FontBlockState {
    @Volatile private var blockRequested = false

    fun markBlockRequested() {
        blockRequested = true
    }

    fun shouldRestoreBlockedFonts(): Boolean = !blockRequested
}
