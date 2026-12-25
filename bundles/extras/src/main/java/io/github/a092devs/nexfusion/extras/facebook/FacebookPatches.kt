package io.github.a092devs.nexfusion.extras.facebook

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.common.installScreenshotBypass
import io.github.a092devs.nexfusion.patch
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
import java.io.File
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.net.URLDecoder
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

// Ported from Loukious/FacebookAppAdsRemover (GPL-3.0).

private object FacebookBootstrap {
    private const val APP_CLASS = "com.facebook.katana.app.FacebookApplication"
    private const val TAB_BAR_CLASS = "com.facebook.navigation.tabbar.ui.TabBarContainerLayout"
    private const val EDGE_CLASS = "com.facebook.graphql.model.GraphQLFeedUnitEdge"
    private const val CATEGORY_ENUM = "com.crossapp.graphql.facebook.enums.GraphQLFeedStoryCategory"
    private const val IMMUTABLE_COLLECTION = "com.google.common.collect.ImmutableCollection"
    private const val IMMUTABLE_LIST = "com.google.common.collect.ImmutableList"

    private val hooked = AtomicBoolean(false)
    private val appCreatedDone = AtomicBoolean(false)
    @Volatile private var currentActivityName: String = ""
    private val discoveryDone = AtomicBoolean(false)
    private val nativeNavDone = AtomicBoolean(false)

    private val longPressArmedViews = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    private val armingLongPress = ThreadLocal<Boolean>()
    private val hiddenTabs = Collections.synchronizedMap(WeakHashMap<View, Int>())
    private val LPHP_PATTERN = Regex(".+?l\\.php\\?u=(.+?)(%26|%3F)fbclid.+")
    private val META_HOSTS = setOf(
        "facebook.com", "m.facebook.com", "www.facebook.com", "fb.com", "fb.me",
        "fb.watch", "instagram.com", "www.instagram.com", "threads.net", "messenger.com",
    )

    private val isMainProcess: Boolean by lazy {
        val proc = runCatching {
            if (Build.VERSION.SDK_INT >= 28) Application.getProcessName()
            else Class.forName("android.app.ActivityThread")
                .getDeclaredMethod("currentProcessName")
                .invoke(null) as? String
        }.getOrNull()
        proc == null || proc == "com.facebook.katana"
    }

    fun install(classLoader: ClassLoader, appContext: Context) {
        if (!isMainProcess) return
        if (!hooked.compareAndSet(false, true)) return

        FacebookFeatureState.syncFromPrefs(appContext)
        val appCls = runCatching { Class.forName(APP_CLASS, false, classLoader) }.getOrNull()
        if (appCls == null) {
            onAppCreated(appContext)
            return
        }

        var cls: Class<*>? = appCls
        var onCreateMethod: Method? = null
        while (cls != null && cls != Any::class.java) {
            onCreateMethod = runCatching { cls.getDeclaredMethod("onCreate") }.getOrNull()
            if (onCreateMethod != null) break
            cls = cls.superclass
        }
        if (onCreateMethod == null) {
            onAppCreated(appContext)
            return
        }

        XposedBridge.hookMethod(
            onCreateMethod,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val ctx = (param.thisObject as? Context) ?: appContext
                    onAppCreated(ctx)
                }
            },
        )
        PatcherLog.state { "Facebook: hooked ${onCreateMethod.declaringClass.name}#onCreate" }
    }

    private fun onAppCreated(context: Context) {
        if (!appCreatedDone.compareAndSet(false, true)) return
        FacebookFeatureState.syncFromPrefs(context)
        (context.applicationContext as? android.app.Application)?.registerActivityLifecycleCallbacks(
            object : android.app.Application.ActivityLifecycleCallbacks {
                override fun onActivityResumed(activity: Activity) { currentActivityName = activity.javaClass.name }
                override fun onActivityCreated(activity: Activity, savedInstanceState: android.os.Bundle?) {}
                override fun onActivityStarted(activity: Activity) {}
                override fun onActivityPaused(activity: Activity) {}
                override fun onActivityStopped(activity: Activity) {}
                override fun onActivitySaveInstanceState(activity: Activity, outState: android.os.Bundle) {}
                override fun onActivityDestroyed(activity: Activity) {}
            },
        )

        installNavigationAndTriggerHooks()
        installLinkHooks()
        installHdrHooks()
        installAmoledHooks()
        installBackgroundPlaybackFrameworkHooks()
        installScreenshotBypass(
            tag = "Facebook",
            classLoader = context.classLoader ?: FacebookBootstrap::class.java.classLoader!!,
            downgradeMediaDrmToL3 = false,
            shouldEnable = { FacebookFeatureState.allowScreenshots },
        )

        val mainHandler = Handler(Looper.getMainLooper())
        val delays = longArrayOf(1000L, 3000L, 7000L, 15000L, 30000L)
        for (d in delays) {
            mainHandler.postDelayed({ probeAndDiscover(context) }, d)
        }
        probeAndDiscover(context)
    }

    private fun isHomeOrLogoDescription(desc: CharSequence?): Boolean {
        val s = desc?.toString()?.trim()?.lowercase() ?: return false
        if (s.isEmpty()) return false
        // Match Facebook logo across English and localized layouts.
        if (s == "facebook" || s.contains("facebook logo") || s.contains("facebook-logo")) return true
        if (s.contains("facebook") && (
                s.contains("logo") ||
                    s.contains("logotip") ||
                    s.contains("wordmark") ||
                    s.contains("home") ||
                    s.contains("徽标") ||
                    s.contains("標誌") ||
                    s.contains("شعار") ||
                    s.contains("लोगो") ||
                    s.contains("лого") ||
                    s.contains("로고")
                )
        ) return true
        // Fallback: Home tab exists on every Facebook account layout (including alternate A/B headers).
        if (s == "home" || s.startsWith("home,") || s.startsWith("home ") ||
            s == "inicio" || s.startsWith("inicio,") ||
            s == "accueil" || s.startsWith("accueil,") ||
            s == "startseite" || s.startsWith("startseite,") ||
            s == "главная" || s.startsWith("главная,") ||
            s == "होम" || s.startsWith("होम,") ||
            s == "الرئيسية" || s.startsWith("الرئيسية,") ||
            s == "首页" || s == "首頁" || s == "홈"
        ) return true
        return false
    }

    @Volatile private var lastDialogOpenMs: Long = 0L

    private fun openSettingsDebounced(context: Context) {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastDialogOpenMs < 600L) return
        lastDialogOpenMs = now
        FacebookSettingsDialog.show(context)
    }

    private fun armLongPressTrigger(view: View) {
        if (longPressArmedViews[view] == true) return
        longPressArmedViews[view] = true
        armingLongPress.set(true)
        try {
            view.isLongClickable = true
            view.setOnLongClickListener { v ->
                openSettingsDebounced(v.context)
                true
            }
            PatcherLog.state { "Facebook: armed logo long-press on ${view.javaClass.simpleName} desc='${view.contentDescription}'" }
        } finally {
            armingLongPress.remove()
        }
    }

    private fun shouldHideTabDescription(desc: CharSequence?): Boolean {
        val s = desc?.toString()?.trim()?.lowercase() ?: return false
        if (FacebookFeatureState.navHideReels && (s == "reels" || s.startsWith("reels,") || s.startsWith("reels "))) return true
        if (FacebookFeatureState.navHideMarketplace && (s == "marketplace" || s.startsWith("marketplace,") || s.startsWith("marketplace "))) return true
        if (FacebookFeatureState.navHideGames && (s == "gaming" || s == "games" || s.startsWith("gaming,") || s.startsWith("games,"))) return true
        return false
    }

    private fun installNavigationAndTriggerHooks() {
        runCatching {
            XposedHelpers.findAndHookMethod(
                View::class.java,
                "setContentDescription",
                CharSequence::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val v = param.thisObject as? View ?: return
                        val desc = param.args.firstOrNull() as? CharSequence ?: return
                        if (isHomeOrLogoDescription(desc)) {
                            armLongPressTrigger(v)
                        }
                        if (shouldHideTabDescription(desc)) {
                            hiddenTabs[v] = v.visibility
                            v.visibility = View.GONE
                        }
                    }
                },
            )
            XposedHelpers.findAndHookMethod(
                View::class.java,
                "setOnLongClickListener",
                View.OnLongClickListener::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (armingLongPress.get() == true) return
                        val v = param.thisObject as? View ?: return
                        if (longPressArmedViews[v] == true) {
                            param.result = null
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
                        if (armingLongPress.get() == true) return
                        val v = param.thisObject as? View ?: return
                        if (longPressArmedViews[v] == true && param.args.firstOrNull() == false) {
                            param.args[0] = true
                        }
                    }
                },
            )
            val performLongClickHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val v = param.thisObject as? View ?: return
                    if (longPressArmedViews[v] == true || isHomeOrLogoDescription(v.contentDescription)) {
                        openSettingsDebounced(v.context)
                        param.result = true
                    }
                }
            }
            XposedHelpers.findAndHookMethod(View::class.java, "performLongClick", performLongClickHook)
            runCatching {
                XposedHelpers.findAndHookMethod(
                    View::class.java,
                    "performLongClick",
                    Float::class.javaPrimitiveType,
                    Float::class.javaPrimitiveType,
                    performLongClickHook,
                )
            }
            XposedHelpers.findAndHookMethod(
                LinearLayout::class.java,
                "onMeasure",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val ll = param.thisObject as? LinearLayout ?: return
                        for (i in 0 until ll.childCount) {
                            val child = ll.getChildAt(i) ?: continue
                            val desc = child.contentDescription
                            if (isHomeOrLogoDescription(desc)) {
                                armLongPressTrigger(child)
                            }
                            if (shouldHideTabDescription(desc)) {
                                if (child.visibility != View.GONE) child.visibility = View.GONE
                            }
                        }
                    }
                },
            )
            // Fallback for XML-inflated / Litho / non-LinearLayout logo views on other devices & locales.
            XposedHelpers.findAndHookMethod(
                android.app.Activity::class.java,
                "onResume",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? android.app.Activity ?: return
                        val decor = activity.window?.decorView ?: return
                        val scan = Runnable {
                            runCatching {
                                val maxTop = (decor.resources.displayMetrics.heightPixels * 0.20f).toInt()
                                val queue = java.util.ArrayDeque<View>()
                                queue.add(decor)
                                while (queue.isNotEmpty()) {
                                    val v = queue.removeFirst()
                                    if (v.visibility == View.VISIBLE) {
                                        val desc = v.contentDescription
                                        if (isHomeOrLogoDescription(desc)) {
                                            armLongPressTrigger(v)
                                        } else if (v.id != View.NO_ID && v.height > 0) {
                                            val loc = IntArray(2)
                                            v.getLocationOnScreen(loc)
                                            if (loc[1] in 0..maxTop) {
                                                val resName = runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull()?.lowercase()
                                                if (resName != null && (resName.contains("fb_logo") || resName.contains("facebook_logo") || resName.contains("wordmark"))) {
                                                    armLongPressTrigger(v)
                                                }
                                            }
                                        }
                                        if (v is android.view.ViewGroup) {
                                            for (i in 0 until v.childCount) {
                                                v.getChildAt(i)?.let(queue::add)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        decor.postDelayed(scan, 800L)
                        decor.postDelayed(scan, 2500L)
                    }
                },
            )
        }.onFailure { PatcherLog.error(it) { "Facebook: nav/trigger hooks failed" } }
    }

    private fun installLinkHooks() {
        runCatching {
            val activityCls = Activity::class.java
            for (m in activityCls.declaredMethods) {
                if (m.name != "startActivity" || Modifier.isAbstract(m.modifiers)) continue
                if (m.parameterTypes.isEmpty() || m.parameterTypes[0] != Intent::class.java) continue
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val intent = param.args.firstOrNull() as? Intent ?: return
                            val data = intent.data ?: return
                            var url = data.toString()

                            if (FacebookFeatureState.cleanUrls && url.contains("fbclid", ignoreCase = true)) {
                                val match = LPHP_PATTERN.matchEntire(url)
                                if (match != null) {
                                    runCatching {
                                        val decoded = URLDecoder.decode(match.groupValues[1], "UTF-8")
                                        if (decoded.startsWith("http://") || decoded.startsWith("https://")) {
                                            url = decoded
                                            intent.data = Uri.parse(url)
                                        }
                                    }
                                } else {
                                    runCatching {
                                        val parsed = Uri.parse(url)
                                        if (parsed.getQueryParameter("fbclid") != null) {
                                            val b = parsed.buildUpon().clearQuery()
                                            for (name in parsed.queryParameterNames) {
                                                if (name != "fbclid") {
                                                    for (v in parsed.getQueryParameters(name)) {
                                                        b.appendQueryParameter(name, v)
                                                    }
                                                }
                                            }
                                            url = b.build().toString()
                                            intent.data = Uri.parse(url)
                                        }
                                    }
                                }
                            }

                            if (FacebookFeatureState.externalBrowser &&
                                (url.startsWith("http://") || url.startsWith("https://"))
                            ) {
                                val host = Uri.parse(url).host?.lowercase().orEmpty()
                                val isMeta = META_HOSTS.any { host == it || host.endsWith(".$it") }
                                if (!isMeta && intent.component?.packageName == (param.thisObject as? Context)?.packageName) {
                                    intent.component = null
                                    intent.setPackage(null)
                                    intent.action = Intent.ACTION_VIEW
                                }
                            }
                        }
                    },
                )
            }
        }.onFailure { PatcherLog.error(it) { "Facebook: link hooks failed" } }
    }

    private fun installHdrHooks() {
        runCatching {
            if (Build.VERSION.SDK_INT >= 26) {
                XposedHelpers.findAndHookMethod(
                    Display::class.java,
                    "isHdr",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (FacebookFeatureState.noHdr) param.result = false
                        }
                    },
                )
                XposedHelpers.findAndHookMethod(
                    Configuration::class.java,
                    "isScreenHdr",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (FacebookFeatureState.noHdr) param.result = false
                        }
                    },
                )
            }
        }.onFailure { PatcherLog.error(it) { "Facebook: HDR hooks failed" } }
    }

    private fun installAmoledHooks() {
        runCatching {
            val phoneWindowCls = XposedHelpers.findClassIfExists("com.android.internal.policy.PhoneWindow", null)
            if (phoneWindowCls != null) {
                XposedHelpers.findAndHookMethod(
                    phoneWindowCls,
                    "setNavigationBarColor",
                    Int::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!FacebookFeatureState.amoledDark) return
                            val c = param.args.firstOrNull() as? Int ?: return
                            if (isDarkNeutral(c)) param.args[0] = Color.BLACK
                        }
                    },
                )
                XposedHelpers.findAndHookMethod(
                    phoneWindowCls,
                    "setStatusBarColor",
                    Int::class.javaPrimitiveType,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!FacebookFeatureState.amoledDark) return
                            val c = param.args.firstOrNull() as? Int ?: return
                            if (isDarkNeutral(c)) param.args[0] = Color.BLACK
                        }
                    },
                )
            }
            XposedHelpers.findAndHookMethod(
                View::class.java,
                "setBackgroundColor",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!FacebookFeatureState.amoledDark) return
                        val c = param.args.firstOrNull() as? Int ?: return
                        if (isDarkNeutral(c)) param.args[0] = Color.BLACK
                    }
                },
            )
            XposedHelpers.findAndHookMethod(
                android.graphics.drawable.ColorDrawable::class.java,
                "setColor",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!FacebookFeatureState.amoledDark) return
                        val c = param.args.firstOrNull() as? Int ?: return
                        if (isDarkNeutral(c)) param.args[0] = Color.BLACK
                    }
                },
            )
            XposedHelpers.findAndHookMethod(
                android.graphics.drawable.GradientDrawable::class.java,
                "setColor",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!FacebookFeatureState.amoledDark) return
                        val c = param.args.firstOrNull() as? Int ?: return
                        if (isDarkNeutral(c)) param.args[0] = Color.BLACK
                    }
                },
            )
            XposedHelpers.findAndHookMethod(
                Color::class.java,
                "parseColor",
                String::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!FacebookFeatureState.amoledDark) return
                        val c = param.result as? Int ?: return
                        if (isDarkNeutral(c)) param.result = Color.BLACK
                    }
                },
            )
        }.onFailure { PatcherLog.error(it) { "Facebook: AMOLED hooks failed" } }
    }

    private fun isDarkNeutral(color: Int): Boolean {
        if (Color.alpha(color) < 230) return false
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        return max in 10..55 && (max - min) <= 18
    }

    private fun installBackgroundPlaybackFrameworkHooks() {
        runCatching {
            XposedHelpers.findAndHookMethod(
                AudioManager::class.java,
                "abandonAudioFocus",
                AudioManager.OnAudioFocusChangeListener::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (FacebookFeatureState.backgroundPlayback) {
                            param.result = AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                        }
                    }
                },
            )
        }
    }

    private fun findSecondaryDexZip(context: Context): String? {
        val dataDir = context.dataDir ?: return null
        val candidates = listOf(File(dataDir, "dex"), File(dataDir, "app_dex"))
        for (dir in candidates) {
            if (!dir.isDirectory) continue
            val zips = dir.listFiles { f -> f.isFile && f.name.startsWith("z-") && f.name.endsWith(".zip") }
            val newest = zips?.maxByOrNull { it.lastModified() }
            if (newest != null && newest.length() > 0L) return newest.absolutePath
        }
        return null
    }

    private fun probeAndDiscover(context: Context) {
        val classLoader = context.classLoader ?: return
        if (!nativeNavDone.get()) {
            val tabBarCls = runCatching { Class.forName(TAB_BAR_CLASS, false, classLoader) }.getOrNull()
            if (tabBarCls != null && nativeNavDone.compareAndSet(false, true)) {
                runCatching {
                    val onChildAdded = tabBarCls.getDeclaredMethod("onChildViewAdded", View::class.java, View::class.java)
                    XposedBridge.hookMethod(
                        onChildAdded,
                        object : XC_MethodHook() {
                            override fun afterHookedMethod(param: MethodHookParam) {
                                val child = param.args.getOrNull(1) as? View ?: return
                                val desc = child.contentDescription
                                if (isHomeOrLogoDescription(desc)) armLongPressTrigger(child)
                                if (shouldHideTabDescription(desc)) {
                                    hiddenTabs[child] = child.visibility
                                    child.visibility = View.GONE
                                }
                            }
                        },
                    )
                    PatcherLog.state { "Facebook: hooked TabBarContainerLayout#onChildViewAdded" }
                }
            }
        }

        if (discoveryDone.get()) return
        val edgeCls = runCatching { Class.forName(EDGE_CLASS, false, classLoader) }.getOrNull()
        if (edgeCls == null) return // secondary dexes not loaded yet
        if (!discoveryDone.compareAndSet(false, true)) return

        // Hook Facebook's Mig/FDS dark color scheme resolvers for AMOLED black
        val schemeHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!FacebookFeatureState.amoledDark) return
                val c = param.result as? Int ?: return
                if (isDarkNeutral(c)) param.result = Color.BLACK
            }
        }
        var schemeHooked = 0
        for (schemeName in listOf(
            "com.facebook.mig.scheme.schemes.DarkColorScheme",
            "com.facebook.fds.core.theme.component.FDSColors",
            "com.facebook.mig.scheme.schemes.fds.FdsColorScheme",
            "com.facebook.mig.scheme.schemes.fds.FdsDarkColorScheme",
        )) {
            val sCls = runCatching { Class.forName(schemeName, false, classLoader) }.getOrNull() ?: continue
            for (m in sCls.declaredMethods) {
                if (!Modifier.isAbstract(m.modifiers) && m.returnType == Int::class.javaPrimitiveType) {
                    runCatching {
                        XposedBridge.hookMethod(m, schemeHook)
                        schemeHooked++
                    }
                }
            }
        }
        if (schemeHooked > 0) PatcherLog.state { "Facebook: hooked AMOLED scheme resolvers ($schemeHooked)" }

        val sources = listOfNotNull(findSecondaryDexZip(context), context.applicationInfo.sourceDir).distinct()
        Thread {
            for (src in sources) {
                val ok = runCatching {
                    DexKitBridge.create(src).use { bridge ->
                        val probe = bridge.findMethod {
                            matcher { usingStrings("Added stories to FUC") }
                        }
                        if (probe.isEmpty()) return@use false
                        installDexKitHooks(bridge, classLoader)
                        true
                    }
                }.getOrDefault(false)
                if (ok) {
                    PatcherLog.state { "Facebook: DexKit discovery completed from $src" }
                    return@Thread
                }
            }
            PatcherLog.state { "Facebook: DexKit discovery found no matching dex source" }
        }.apply { isDaemon = true }.start()
    }

    private fun installDexKitHooks(bridge: DexKitBridge, classLoader: ClassLoader) {
        // 1. Ads Opt-Out Spoof ("adprefs/")
        runCatching {
            val optOutCls = bridge.findClass {
                matcher { addUsingString("adprefs/", StringMatchType.Equals) }
            }.firstOrNull()?.let { runCatching { Class.forName(it.name, false, classLoader) }.getOrNull() }
            if (optOutCls != null) {
                var count = 0
                for (m in optOutCls.declaredMethods) {
                    if (!Modifier.isStatic(m.modifiers) && m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.isEmpty()) {
                        XposedBridge.hookMethod(
                            m,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam) {
                                    if (FacebookFeatureState.adsOptOut) param.result = true
                                }
                            },
                        )
                        count++
                    }
                }
                PatcherLog.state { "Facebook: hooked AdsOptOut (${optOutCls.name}, $count getters)" }
            }
        }

        // 2. Ad Channel / Sponsored / Reels / Video Ads null-blockers
        val adAnchors = listOf(
            "FeedNetworkController.doAdChannelNetworkRequest" to { FacebookFeatureState.adsNewsFeed },
            "FeedSponsoredStoryHolder.getTopValidAd" to { FacebookFeatureState.adsNewsFeed },
            "Cannot add null or non-sponsored story" to { FacebookFeatureState.adsNewsFeed },
            "FBMultiAdsFeedUnitKComponent" to { FacebookFeatureState.adsNewsFeed },
            "Kicking off video ad fetch" to { FacebookFeatureState.adsNewsFeed || FacebookFeatureState.adsReels },
            "Kicking off extended breaks fetch" to { FacebookFeatureState.adsNewsFeed || FacebookFeatureState.adsReels },
            "FBShortsSponsored" to { FacebookFeatureState.adsReels },
            "MarketplaceHomeFeedAds" to { FacebookFeatureState.adsMarketplace },
            "AffiliateLink" to { FacebookFeatureState.hideAffiliateLinks },
        )
        for ((anchor, gate) in adAnchors) {
            runCatching {
                val hits = bridge.findMethod { matcher { usingStrings(anchor) } }
                var hookedCount = 0
                for (md in hits) {
                    val cls = runCatching { Class.forName(md.declaredClassName, false, classLoader) }.getOrNull() ?: continue
                    val m = cls.declaredMethods.firstOrNull {
                        it.name == md.methodName && it.parameterTypes.size == md.paramCount
                    } ?: continue
                    if (Modifier.isAbstract(m.modifiers) || m.returnType == String::class.java) continue
                    val rt = m.returnType
                    val isSupportedReturn = rt == Void.TYPE ||
                        rt == Boolean::class.javaPrimitiveType ||
                        rt == Int::class.javaPrimitiveType ||
                        rt == Long::class.javaPrimitiveType ||
                        rt == Float::class.javaPrimitiveType ||
                        rt == Double::class.javaPrimitiveType ||
                        rt == List::class.java ||
                        rt == Collection::class.java
                    if (!isSupportedReturn) continue
                    XposedBridge.hookMethod(
                        m,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (gate()) {
                                    param.result = when (rt) {
                                        Boolean::class.javaPrimitiveType -> false
                                        Int::class.javaPrimitiveType -> 0
                                        Long::class.javaPrimitiveType -> 0L
                                        Float::class.javaPrimitiveType -> 0f
                                        Double::class.javaPrimitiveType -> 0.0
                                        List::class.java, Collection::class.java -> emptyList<Any>()
                                        else -> null
                                    }
                                }
                            }
                        },
                    )
                    hookedCount++
                }
                if (hookedCount > 0) {
                    PatcherLog.state { "Facebook: hooked ad anchor '$anchor' ($hookedCount)" }
                }
            }
        }

        // 3. Newsfeed Content Filter (FeedUnitCollectionManager.addNewEdgeToCollection + "Added stories to FUC" Runnable)
        runCatching {
            val edgeCls = Class.forName(EDGE_CLASS, false, classLoader)
            val catCls = Class.forName(CATEGORY_ENUM, false, classLoader)
            val immCollCls = Class.forName(IMMUTABLE_COLLECTION, false, classLoader)
            val immListCls = Class.forName(IMMUTABLE_LIST, false, classLoader)
            val copyOfMethod = immListCls.getDeclaredMethod("copyOf", Collection::class.java)
            val catGetter = edgeCls.declaredMethods.firstOrNull {
                !Modifier.isStatic(it.modifiers) && it.parameterTypes.isEmpty() && it.returnType == catCls
            }?.apply { isAccessible = true }
            val unitGetter = bridge.findMethod {
                matcher {
                    declaredClass(EDGE_CLASS)
                    usingStrings("inflateFeedUnit")
                }
            }.firstOrNull()?.let { md ->
                edgeCls.declaredMethods.firstOrNull {
                    it.name == md.methodName && !Modifier.isStatic(it.modifiers) && it.parameterTypes.isEmpty()
                }?.apply { isAccessible = true }
            }
            val typeNameCache = ConcurrentHashMap<Class<*>, Method?>()
            val suggestedUnitTypes = setOf(
                "GroupsYouShouldJoinFeedUnit",
                "ThrowbackPromotionFeedUnit",
                "ThrowbackSectionHeaderFeedUnit",
                "ThrowbackPermalinkStoryFeedUnit",
                "GoodwillThrowbackFeedUnit",
                "FriendsLocationsFeedUnit",
                "ClientTriggeredQPFeedUnit",
                "SocialListPromptFeedUnit",
                "PaginatedGroupsPeopleYouMayInviteFeedUnit",
                "SuggestedShowsFeedUnit",
            )
            val storyUnitTypes = setOf(
                "DiscoverFeedUnit",
                "StoriesTrayFeedUnit",
                "StoriesOneColumnOneRowLargeTileFeedUnit",
                "StoriesSingleBucketInlineViewerFeedUnit",
            )
            val pymkUnitTypes = setOf(
                "PaginatedPeopleYouMayKnowFeedUnit",
                "FriendRequestsFeedUnit",
            )
            val aiUnitTypes = setOf(
                "XFBFBImplicitMetaAIFeedUnit",
                "VibesRifuQuickPromotionFeedUnit",
            )

            fun getUnitTypeName(edgeObj: Any): String? {
                val unit = unitGetter?.let { runCatching { it.invoke(edgeObj) }.getOrNull() } ?: return null
                val uCls = unit.javaClass
                val m = typeNameCache.computeIfAbsent(uCls) { c ->
                    var cur: Class<*>? = c
                    var found: Method? = null
                    while (cur != null && cur != Any::class.java && found == null) {
                        found = runCatching { cur.getDeclaredMethod("getTypeName") }.getOrNull()
                            ?.takeIf { it.returnType == String::class.java }
                        cur = cur.superclass
                    }
                    found?.apply { isAccessible = true }
                } ?: return null
                return runCatching { m.invoke(unit) as? String }.getOrNull()
            }

            val aiDetectedInfoHash = "ai_generated_detected_info".hashCode()
            val aiDetectedFlagHash = "was_detected_as_ai_generated".hashCode()
            val aiSelfInfoHash = "ai_generated_self_disclosure_info".hashCode()
            val aiSelfFlagHash = "was_self_disclosed_as_ai_generated".hashCode()

            fun isAiLabeledUnit(unit: Any?): Boolean {
                if (unit == null) return false
                return runCatching {
                    val boolM = unit.javaClass.methods.firstOrNull {
                        it.name == "getBooleanValue" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
                    }
                    if (boolM?.invoke(unit, aiDetectedFlagHash) == true || boolM?.invoke(unit, aiSelfFlagHash) == true) {
                        return@runCatching true
                    }
                    val treeM = unit.javaClass.methods.firstOrNull {
                        it.name == "getTree" && it.parameterCount == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
                    } ?: return@runCatching false
                    val detTree = treeM.invoke(unit, aiDetectedInfoHash)
                    if (detTree != null) {
                        val subBool = detTree.javaClass.methods.firstOrNull {
                            it.name == "getBooleanValue" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
                        }
                        if (subBool?.invoke(detTree, aiDetectedFlagHash) == true) return@runCatching true
                    }
                    val selfTree = treeM.invoke(unit, aiSelfInfoHash)
                    if (selfTree != null) {
                        val subBool = selfTree.javaClass.methods.firstOrNull {
                            it.name == "getBooleanValue" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
                        }
                        if (subBool?.invoke(selfTree, aiSelfFlagHash) == true) return@runCatching true
                    }
                    false
                }.getOrDefault(false)
            }

            fun shouldDropEdge(edgeObj: Any): Boolean {
                val catName = catGetter?.let { runCatching { (it.invoke(edgeObj) as? Enum<*>)?.name }.getOrNull() }
                val typeName = getUnitTypeName(edgeObj)
                if (FacebookFeatureState.adsNewsFeed && (catName == "SPONSORED" || typeName == "FBMultiAdsFeedUnit")) return true
                if (FacebookFeatureState.feedStories && (catName == "MULTI_FB_STORIES_TRAY" || typeName in storyUnitTypes)) return true
                if (FacebookFeatureState.storiesHideSuggested && typeName == "DiscoverFeedUnit") {
                    val unit = unitGetter?.let { runCatching { it.invoke(edgeObj) }.getOrNull() }
                    val isUnconnected = unit != null && runCatching {
                        val m = unit.javaClass.methods.firstOrNull {
                            it.name == "getBooleanValue" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
                        }
                        m?.invoke(unit, "is_unconnected_mbsu".hashCode()) as? Boolean
                    }.getOrDefault(false) == true
                    if (isUnconnected) return true
                }
                val inReelsOrVideo = currentActivityName.contains("Reels", ignoreCase = true) ||
                    currentActivityName.contains("Shorts", ignoreCase = true) ||
                    currentActivityName.contains("Watch", ignoreCase = true) ||
                    currentActivityName.contains("Video", ignoreCase = true)
                if (!inReelsOrVideo && FacebookFeatureState.feedReels && (catName == "FB_SHORTS" || typeName?.contains("FBShorts", ignoreCase = true) == true)) return true
                if (!inReelsOrVideo && FacebookFeatureState.feedSuggestedReels && typeName == "FBShortsMidCardFeedUnit") return true
                if (FacebookFeatureState.feedPymk && (catName == "ENGAGEMENT_QP" || typeName in pymkUnitTypes)) return true
                if (FacebookFeatureState.feedSuggestions && (catName == "ENGAGEMENT" || catName == "INJECTED_STORY" || catName == "TRENDING" || typeName in suggestedUnitTypes)) return true
                if (FacebookFeatureState.feedThreads && catName == "PROMOTION") return true
                if (FacebookFeatureState.feedAiContent) {
                    if (typeName in aiUnitTypes) return true
                    val unit = unitGetter?.let { runCatching { it.invoke(edgeObj) }.getOrNull() }
                    if (isAiLabeledUnit(unit)) return true
                }
                return false
            }

            // 3a. FeedUnitCollectionManager.addNewEdgeToCollection & its outlined helper(s)
            val funnelHits = bridge.findMethod {
                matcher {
                    name = "addNewEdgeToCollection"
                    returnType = "boolean"
                    paramTypes(listOf(null, EDGE_CLASS, null))
                }
            }
            var funnelHooked = 0
            val hookedFunnelClasses = HashSet<String>()
            for (md in funnelHits) {
                if (!hookedFunnelClasses.add(md.declaredClassName)) continue
                val cls = runCatching { Class.forName(md.declaredClassName, false, classLoader) }.getOrNull() ?: continue
                for (m in cls.declaredMethods) {
                    if (Modifier.isAbstract(m.modifiers) || m.returnType != Boolean::class.javaPrimitiveType) continue
                    val edgeIdx = m.parameterTypes.indexOfFirst { it == edgeCls }
                    if (edgeIdx < 0) continue
                    XposedBridge.hookMethod(
                        m,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                val edgeObj = param.args.getOrNull(edgeIdx) ?: return
                                if (shouldDropEdge(edgeObj)) {
                                    param.result = false
                                }
                            }
                        },
                    )
                    funnelHooked++
                }
                PatcherLog.state { "Facebook: hooked FeedFunnel -> ${cls.name} ($funnelHooked methods, unitGetter=${unitGetter?.name})" }
            }

            // 3b. Fallback "Added stories to FUC" Runnable
            val runHits = bridge.findMethod { matcher { usingStrings("Added stories to FUC") } }
            for (md in runHits) {
                val runCls = runCatching { Class.forName(md.declaredClassName, false, classLoader) }.getOrNull() ?: continue
                val runM = runCatching { runCls.getDeclaredMethod("run") }.getOrNull() ?: continue
                XposedBridge.hookMethod(
                    runM,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val runnable = param.thisObject ?: return
                            if (catGetter == null) return
                            val holder = runnable.javaClass.declaredFields
                                .firstOrNull { !Modifier.isStatic(it.modifiers) && !it.type.isPrimitive && it.type != String::class.java }
                                ?.let { f -> f.isAccessible = true; f.get(runnable) } ?: return
                            val collField = holder.javaClass.declaredFields.firstOrNull {
                                immCollCls.isAssignableFrom(it.type)
                            }?.apply { isAccessible = true } ?: return
                            val coll = collField.get(holder) as? Collection<*> ?: return
                            if (coll.isEmpty()) return

                            val filtered = ArrayList<Any>(coll.size)
                            for (item in coll) {
                                if (item == null) continue
                                if (!edgeCls.isInstance(item)) {
                                    filtered.add(item)
                                    continue
                                }
                                if (!shouldDropEdge(item)) filtered.add(item)
                            }
                            if (filtered.size != coll.size) {
                                runCatching { collField.set(holder, copyOfMethod.invoke(null, filtered)) }
                            }
                        }
                    },
                )
                PatcherLog.state { "Facebook: hooked NewsfeedFilter -> ${runCls.name}#run" }
            }
        }.onFailure { PatcherLog.error(it) { "Facebook: NewsfeedFilter hook failed" } }

        // 4. Hide Seen Story ("StoryviewerFragment.initializeNonCriticalControllers")
        runCatching {
            val hits = bridge.findMethod { matcher { usingStrings("StoryviewerFragment.initializeNonCriticalControllers") } }
            for (md in hits) {
                val cls = runCatching { Class.forName(md.declaredClassName, false, classLoader) }.getOrNull() ?: continue
                val m = cls.declaredMethods.firstOrNull { it.name == md.methodName && it.parameterTypes.size == md.paramCount } ?: continue
                if (m.returnType != Void.TYPE) continue
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (FacebookFeatureState.storiesHideSeen) param.result = null
                        }
                    },
                )
                PatcherLog.state { "Facebook: hooked HideSeenStory -> ${cls.name}#${m.name}" }
            }
        }

        // 5. Hide Stories Tray (NewsFeedAdapterConfiguration.addStoriesAdapter + unified tofu tray -> getItemCount() = 0)
        runCatching {
            val trayAdapterClasses = Collections.newSetFromMap(ConcurrentHashMap<Class<*>, Boolean>())
            val hookedCountDeclaringClasses = Collections.newSetFromMap(ConcurrentHashMap<Class<*>, Boolean>())

            fun hookTrayAdapterGetter(m: Method, label: String) {
                if (m.returnType == Void.TYPE || m.returnType.isPrimitive) return
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val adapter = param.result ?: return
                            val adapterCls = adapter.javaClass
                            if (!trayAdapterClasses.add(adapterCls)) return
                            var cur: Class<*>? = adapterCls
                            var getCountM: Method? = null
                            while (cur != null && cur != Any::class.java && getCountM == null) {
                                getCountM = runCatching { cur.getDeclaredMethod("getItemCount") }.getOrNull()
                                    ?.takeIf { it.returnType == Int::class.javaPrimitiveType }
                                cur = cur.superclass
                            }
                            if (getCountM != null && hookedCountDeclaringClasses.add(getCountM.declaringClass)) {
                                XposedBridge.hookMethod(
                                    getCountM,
                                    object : XC_MethodHook() {
                                        override fun beforeHookedMethod(param: MethodHookParam) {
                                            if (FacebookFeatureState.storiesHideTray &&
                                                param.thisObject != null &&
                                                trayAdapterClasses.contains(param.thisObject.javaClass)
                                            ) {
                                                param.result = 0
                                            }
                                        }
                                    },
                                )
                                PatcherLog.state { "Facebook: hooked StoriesTray getItemCount -> ${adapterCls.name} (${getCountM.declaringClass.name})" }
                            }
                        }
                    },
                )
                PatcherLog.state { "Facebook: hooked StoriesTray getter ($label) -> ${m.declaringClass.name}#${m.name}" }
            }

            val legacyHits = bridge.findMethod { matcher { usingStrings("NewsFeedAdapterConfiguration.addStoriesAdapter") } }
            for (md in legacyHits) {
                val cls = runCatching { Class.forName(md.declaredClassName, false, classLoader) }.getOrNull() ?: continue
                val m = cls.declaredMethods.firstOrNull { it.name == md.methodName && it.parameterTypes.size == md.paramCount } ?: continue
                hookTrayAdapterGetter(m, "legacy")
            }

            val tofuHits = bridge.findMethod {
                matcher {
                    usingStrings("stories_tray_create_adapter_start", "stories_tray_create_adapter_stop", "tofu")
                }
            }
            for (md in tofuHits) {
                val cls = runCatching { Class.forName(md.declaredClassName, false, classLoader) }.getOrNull() ?: continue
                val m = cls.declaredMethods.firstOrNull { it.name == md.methodName && it.parameterTypes.size == md.paramCount } ?: continue
                if (m.parameterTypes.any { it.name.contains("ImmutableList\$Builder") }) {
                    hookTrayAdapterGetter(m, "tofu")
                }
            }
        }

        // 6. Disable Auto-Refresh
        for (anchor in listOf(
            "maybeRefreshForWarmStart",
            "-maybeRefreshForHotStart",
            "maybeRefreshStalePost-REFRESH_FROM_NETWORK_AND_CLEAR_UI",
            "decideForegroundAutoScroll",
            "NewsFeedTabDataFetchSpec",
        )) {
            runCatching {
                val hits = bridge.findMethod { matcher { usingStrings(anchor) } }
                var hookedCount = 0
                for (md in hits) {
                    val cls = runCatching { Class.forName(md.declaredClassName, false, classLoader) }.getOrNull() ?: continue
                    val m = cls.declaredMethods.firstOrNull { it.name == md.methodName && it.parameterTypes.size == md.paramCount } ?: continue
                    if (Modifier.isAbstract(m.modifiers)) continue
                    val validRet = m.returnType == Void.TYPE ||
                        m.returnType == Boolean::class.javaPrimitiveType ||
                        (anchor == "maybeRefreshForWarmStart" && m.returnType == Int::class.javaPrimitiveType) ||
                        (anchor == "decideForegroundAutoScroll" && m.returnType == String::class.java)
                    if (!validRet) continue
                    XposedBridge.hookMethod(
                        m,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (FacebookFeatureState.feedNoAutoRefresh) {
                                    param.result = when {
                                        m.returnType == Boolean::class.javaPrimitiveType -> false
                                        anchor == "maybeRefreshForWarmStart" && m.returnType == Int::class.javaPrimitiveType -> 2
                                        anchor == "decideForegroundAutoScroll" && m.returnType == String::class.java -> "NONE"
                                        m.returnType == Void.TYPE -> null
                                        else -> return
                                    }
                                }
                            }
                        },
                    )
                    hookedCount++
                }
                if (hookedCount > 0) {
                    PatcherLog.state { "Facebook: hooked AutoRefresh anchor '$anchor' ($hookedCount)" }
                }
            }
        }

        // 7. RichVideoPlayer Video URL Capture ("has already been attached to a RichVideoPlayer")
        runCatching {
            val hits = bridge.findMethod { matcher { usingStrings("has already been attached to a RichVideoPlayer") } }
            val rvpCls = hits.firstOrNull()?.let { runCatching { Class.forName(it.declaredClassName, false, classLoader) }.getOrNull() }
            if (rvpCls != null) {
                for (m in rvpCls.declaredMethods) {
                    if (Modifier.isAbstract(m.modifiers)) continue
                    XposedBridge.hookMethod(
                        m,
                        object : XC_MethodHook() {
                            override fun afterHookedMethod(param: MethodHookParam) {
                                for (arg in param.args) {
                                    if (arg == null) continue
                                    val s = runCatching { arg.toString() }.getOrNull() ?: continue
                                    if (s.contains("VideoId: ") && !s.contains("VideoId: null")) {
                                        FacebookMediaCapture.captureFromDump(s)
                                        FacebookMediaCapture.captureFromObject(arg)
                                        break
                                    }
                                }
                            }
                        },
                    )
                }
                PatcherLog.state { "Facebook: hooked RichVideoPlayer capture -> ${rvpCls.name}" }
            }
        }

        // 8. Unlock Story Save / Download ("StoryViewerMoreButtonCallback")
        runCatching {
            val storyMenuCls = Class.forName(
                "com.facebook.stories.viewer.ui.buckets.regular.topbar.menu.StoryViewerMoreButtonCallback",
                false,
                classLoader,
            )
            val builders = bridge.findMethod {
                matcher { declaredClass(storyMenuCls.name) }
            }.filter { m -> m.paramTypeNames.any { it.contains("ImmutableList\$Builder") } }
            for (b in builders) {
                for (inv in b.invokes) {
                    if (inv.paramCount == 0 && inv.returnTypeName == "boolean" && !Modifier.isStatic(inv.modifiers) &&
                        !inv.declaredClassName.startsWith("java.") && !inv.declaredClassName.startsWith("android.")
                    ) {
                        val capCls = runCatching { Class.forName(inv.declaredClassName, false, classLoader) }.getOrNull() ?: continue
                        val capM = capCls.declaredMethods.firstOrNull { it.name == inv.methodName && it.parameterTypes.isEmpty() } ?: continue
                        XposedBridge.hookMethod(
                            capM,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam) {
                                    if (FacebookFeatureState.dlStories) param.result = true
                                }
                            },
                        )
                        PatcherLog.state { "Facebook: hooked StorySave capability -> ${capCls.name}#${capM.name}" }
                    }
                }
            }
        }

        // 9. Feed & Watch 3-dot Menu Download injection (base post menu builder + PopupMenu fallback)
        runCatching {
            val hits = bridge.findClass {
                matcher {
                    usingStrings("VideoFeedStoryMenuHelper")
                }
            }.flatMap { cls ->
                cls.methods.filter { m ->
                    val p = m.paramTypeNames
                    m.returnTypeName == "void" &&
                        p.size >= 3 &&
                        p[0] == "android.view.Menu" &&
                        p[1] == "android.view.View"
                }
            }
            val vm = hits.firstOrNull()
            if (vm != null) {
                val vmCls = Class.forName(vm.declaredClassName, false, classLoader)
                val baseCls = vmCls.superclass
                val paramClasses = vm.paramTypeNames.map { Class.forName(it, false, classLoader) }.toTypedArray()
                val targets = listOfNotNull(baseCls, vmCls).distinct()
                var hooked = 0
                for (t in targets) {
                    val m = runCatching { t.getDeclaredMethod(vm.methodName, *paramClasses) }.getOrNull() ?: continue
                    XposedBridge.hookMethod(
                        m,
                        object : XC_MethodHook() {
                            override fun afterHookedMethod(param: MethodHookParam) {
                                if (!FacebookFeatureState.dlFeedMedia && !FacebookFeatureState.dlReels) return
                                val menu = param.args.getOrNull(0) as? android.view.Menu ?: return
                                val view = param.args.getOrNull(1) as? android.view.View ?: return
                                val hasDl = (0 until menu.size()).any {
                                    menu.getItem(it).title?.toString()?.contains("Download (NexFusion)", ignoreCase = true) == true
                                }
                                if (hasDl) return
                                val itemObj = param.args.getOrNull(2)
                                if (itemObj != null) FacebookMediaCapture.captureFromObject(itemObj)
                                if (FacebookMediaCapture.lastHdUrl.isNullOrBlank() && FacebookMediaCapture.lastSdUrl.isNullOrBlank()) return
                                menu.add("Download (NexFusion)").setOnMenuItemClickListener {
                                    FacebookMediaCapture.downloadLast(view.context)
                                    true
                                }
                            }
                        },
                    )
                    hooked++
                }
                PatcherLog.state { "Facebook: hooked Feed/Watch 3-dot Menu Download ($hooked) -> ${baseCls?.name}#${vm.methodName}" }
            } else {
                PatcherLog.state { "Facebook: Feed/Watch 3-dot Menu helper not found via VideoFeedStoryMenuHelper" }
            }
        }.onFailure { PatcherLog.error(it) { "Facebook: Feed/Watch 3-dot Menu hook failed" } }
        runCatching {
            XposedHelpers.findAndHookMethod(
                android.widget.PopupMenu::class.java,
                "show",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!FacebookFeatureState.dlReels && !FacebookFeatureState.dlFeedMedia) return
                        val pm = param.thisObject as? android.widget.PopupMenu ?: return
                        val menu = pm.menu ?: return
                        val hasDl = (0 until menu.size()).any {
                            menu.getItem(it).title?.toString()?.contains("Download", ignoreCase = true) == true
                        }
                        if (!hasDl && FacebookMediaCapture.lastHdUrl != null) {
                            menu.add("Download (NexFusion)").setOnMenuItemClickListener {
                                val ctx = runCatching { XposedHelpers.getObjectField(pm, "mContext") as? Context }.getOrNull()
                                if (ctx != null) FacebookMediaCapture.downloadLast(ctx)
                                true
                            }
                        }
                    }
                },
            )
        }

        // 11. Native Reel Download Button ("UDDSideBarComponent")
        runCatching {
            installReelDownloadHook(bridge, classLoader)
        }.onFailure { PatcherLog.error(it) { "Facebook: Reel download hook failed" } }

        // 12. Hide Suggested Stories ("StoriesTrayLightFetchControllerQueryOps.postProcessResult")
        runCatching {
            val immListCls = Class.forName(IMMUTABLE_LIST, false, classLoader)
            val copyOfM = immListCls.getDeclaredMethod("copyOf", Collection::class.java)
            val treeJniCls = runCatching { Class.forName("com.facebook.graphservice.tree.TreeJNI", false, classLoader) }.getOrNull()
            val getBoolValM = treeJniCls?.declaredMethods?.firstOrNull {
                it.name == "getBooleanValue" && it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
            }?.apply { isAccessible = true }
            val suggestedHash = "is_story_bucket_suggested".hashCode()
            val postHits = bridge.findMethod { matcher { usingStrings("StoriesTrayLightFetchControllerQueryOps.postProcessResult") } }
            val trayDataCls = postHits.firstNotNullOfOrNull { md ->
                val retName = md.returnTypeName
                if (retName.startsWith("java.") || retName == "void") null
                else runCatching { Class.forName(retName, false, classLoader) }.getOrNull()
            }
            if (trayDataCls != null) {
                var hookedCtors = 0
                for (ctor in trayDataCls.declaredConstructors) {
                    val listIdx = ctor.parameterTypes.indexOfFirst { List::class.java.isAssignableFrom(it) }
                    if (listIdx < 0) continue
                    XposedBridge.hookMethod(
                        ctor,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (!FacebookFeatureState.storiesHideSuggested) return
                                val orig = param.args.getOrNull(listIdx) as? List<*> ?: return
                                if (orig.isEmpty()) return
                                val kept = ArrayList<Any>(orig.size)
                                for (bucket in orig) {
                                    if (bucket == null) continue
                                    val isSuggestedFlag = if (treeJniCls != null && getBoolValM != null && treeJniCls.isInstance(bucket)) {
                                        runCatching { getBoolValM.invoke(bucket, suggestedHash) as? Boolean }.getOrDefault(false) ?: false
                                    } else false
                                    val isSuggestedMethod = if (!isSuggestedFlag) {
                                        bucket.javaClass.methods.any { m ->
                                            m.parameterTypes.isEmpty() &&
                                                m.returnType == Boolean::class.javaPrimitiveType &&
                                                m.name.equals("isSuggested", ignoreCase = true) &&
                                                (runCatching { m.invoke(bucket) as? Boolean }.getOrDefault(false) == true)
                                        }
                                    } else false
                                    val isPymk = runCatching {
                                        val s = bucket.toString()
                                        s.contains("PYMK_STORY") ||
                                            s.contains("PYMK_PROFILE_FORWARD_STORY") ||
                                            s.contains("CONTACT_IMPORTER_STORY")
                                    }.getOrDefault(false)
                                    if (!isSuggestedFlag && !isSuggestedMethod && !isPymk) {
                                        kept.add(bucket)
                                    }
                                }
                                if (kept.size != orig.size) {
                                    param.args[listIdx] = runCatching { copyOfM.invoke(null, kept) }.getOrNull() ?: kept
                                }
                            }
                        },
                    )
                    hookedCtors++
                }
                PatcherLog.state { "Facebook: hooked HideSuggestedStories ($hookedCtors) -> ${trayDataCls.name}" }
            }
        }.onFailure { PatcherLog.error(it) { "Facebook: HideSuggestedStories hook failed" } }
    }

    private data class ReelCallState(
        val owner: Any,
        val scoped: Any?,
        var factoryTemplate: Array<Any?>? = null,
        var injected: Boolean = false,
    )

    private val reelCallLocal = ThreadLocal<ReelCallState?>()

    private fun reelLayoutMatch(types: List<String>): Pair<Int, Int>? {
        val session = "com.facebook.auth.usersession.FbUserSession"
        val fn1 = "kotlin.jvm.functions.Function1"
        if (types.firstOrNull() != session) return null
        val layouts = listOf(0 to 0, 1 to 0, 1 to 2)
        for ((extraPrimary, insertedAfterIcon) in layouts) {
            fun idx(k: Int) = k + (if (k >= 3) extraPrimary else 0) + (if (k >= 6) insertedAfterIcon else 0)
            if (types.size <= idx(18)) continue
            if (extraPrimary == 1 && types[2] != types[3]) continue
            if (types.getOrNull(idx(3)) != types.getOrNull(idx(4))) continue
            val inserted = types.subList(minOf(idx(5) + 1, types.size), minOf(idx(6), types.size))
            if (inserted.any { it == fn1 || it == session || it.startsWith("java.") || '.' !in it }) continue
            if (types.getOrNull(idx(6)) != "java.lang.Boolean" || types.getOrNull(idx(7)) != "java.lang.Boolean") continue
            if (types.getOrNull(idx(8)) !in setOf("java.lang.Object", "java.lang.String")) continue
            if (!(9..10).all { types.getOrNull(idx(it)) == "java.lang.String" }) continue
            if (!(11..14).all { types.getOrNull(idx(it)) == fn1 }) continue
            if (types.getOrNull(idx(15)) != "int") continue
            if (!types.drop(idx(16)).all { it == "boolean" }) continue
            return extraPrimary to insertedAfterIcon
        }
        return null
    }

    private fun installReelDownloadHook(bridge: DexKitBridge, classLoader: ClassLoader) {
        val fn1 = "kotlin.jvm.functions.Function1"
        val session = "com.facebook.auth.usersession.FbUserSession"
        val anchorHits = bridge.findMethod { matcher { usingStrings("UDDSideBarComponent") } }
        fun isAssembly(m: org.luckypray.dexkit.result.MethodData) =
            m.paramTypeNames.count { it == "java.util.ArrayList" } == 2 && "java.util.List" in m.paramTypeNames
        fun isFactory(m: org.luckypray.dexkit.result.MethodData) =
            !m.isConstructor && Modifier.isStatic(m.modifiers) && reelLayoutMatch(m.paramTypeNames) != null

        val renderCandidates = anchorHits.filter { m ->
            m.paramCount == 1 && !Modifier.isStatic(m.modifiers) && m.invokes.any(::isAssembly)
        }
        val sidebar = renderCandidates.firstOrNull { rc ->
            rc.invokes.any(::isFactory) || rc.invokes.filter { !it.isConstructor }.flatMap { it.invokes }.any(::isFactory)
        } ?: return

        val allCalls = sidebar.invokes + sidebar.invokes
            .filter { !it.isConstructor && (it.declaredClassName == sidebar.declaredClassName || session in it.paramTypeNames) }
            .flatMap { it.invokes }
        val factoryMd = allCalls.firstOrNull(::isFactory) ?: return
        val assemblyMd = sidebar.invokes.firstOrNull(::isAssembly) ?: return

        val layout = reelLayoutMatch(factoryMd.paramTypeNames) ?: return
        fun argIdx(k: Int) = k + (if (k >= 3) layout.first else 0) + (if (k >= 6) layout.second else 0)
        val iconBaseType = factoryMd.paramTypeNames[argIdx(5)]
        val wrapperCtor = allCalls.firstOrNull {
            it.isConstructor && it.paramCount == 1 && it.declaredClass?.superClass?.name == iconBaseType
        } ?: return
        val iconEnumType = wrapperCtor.paramTypeNames.single()
        val markerMd = sidebar.invokes.firstOrNull {
            it.paramCount == 1 && it.paramTypeNames.single() == iconEnumType && it.returnTypeName != "void"
        } ?: return

        val iconFieldData = bridge.findMethod { matcher { usingStrings("fds_control_download_video") } }
            .flatMap { it.usingFields }.map { it.field }
            .firstOrNull { Modifier.isStatic(it.modifiers) && it.typeName == iconEnumType } ?: return

        val sidebarCls = Class.forName(sidebar.declaredClassName, false, classLoader)
        val builderM = sidebarCls.declaredMethods.firstOrNull {
            it.name == sidebar.methodName && it.parameterTypes.size == 1
        } ?: return
        val factoryCls = Class.forName(factoryMd.declaredClassName, false, classLoader)
        val factoryM = factoryCls.declaredMethods.firstOrNull {
            it.name == factoryMd.methodName && it.parameterTypes.size == factoryMd.paramCount
        }?.apply { isAccessible = true } ?: return
        val assemblyCls = Class.forName(assemblyMd.declaredClassName, false, classLoader)
        val assemblyM = assemblyCls.declaredMethods.firstOrNull {
            it.name == assemblyMd.methodName && it.parameterTypes.size == assemblyMd.paramCount
        }?.apply { isAccessible = true } ?: return
        val markerCls = Class.forName(markerMd.declaredClassName, false, classLoader)
        val markerM = markerCls.declaredMethods.firstOrNull {
            it.name == markerMd.methodName && it.parameterTypes.size == 1
        }?.apply { isAccessible = true } ?: return

        val iconOwnerCls = Class.forName(iconFieldData.declaredClassName, false, classLoader)
        val iconField = iconOwnerCls.getDeclaredField(iconFieldData.fieldName).apply { isAccessible = true }
        val iconWrapperCls = Class.forName(wrapperCtor.declaredClassName, false, classLoader)
        val scopedType = builderM.parameterTypes.single()
        val contextField = scopedType.declaredFields.firstOrNull { it.type == Context::class.java }?.apply { isAccessible = true } ?: return
        val playerField = sidebarCls.declaredFields.firstOrNull { f ->
            f.type.declaredFields.any { it.type.name == "com.facebook.video.engine.api.VideoPlayerParams" }
        }?.apply { isAccessible = true } ?: return

        XposedBridge.hookMethod(
            builderM,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val owner = param.thisObject ?: return
                    reelCallLocal.set(ReelCallState(owner, param.args.getOrNull(0)))
                }
                override fun afterHookedMethod(param: MethodHookParam) {
                    reelCallLocal.remove()
                }
            },
        )
        XposedBridge.hookMethod(
            factoryM,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val call = reelCallLocal.get() ?: return
                    if (call.factoryTemplate == null) {
                        call.factoryTemplate = param.args.clone()
                    }
                }
            },
        )
        XposedBridge.hookMethod(
            assemblyM,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!FacebookFeatureState.dlReels) return
                    val call = reelCallLocal.get() ?: return
                    if (call.injected) return
                    val template = call.factoryTemplate ?: return
                    val pt = factoryM.parameterTypes
                    if (template.size != pt.size) return

                    val btnIdx = assemblyM.parameterTypes.indexOfFirst { it.name == "java.util.List" }
                    val mkrIdx = assemblyM.parameterTypes.indexOfFirst { it.name == "java.util.ArrayList" }
                    if (btnIdx < 0 || mkrIdx < 0) return
                    @Suppress("UNCHECKED_CAST")
                    val buttons = param.args.getOrNull(btnIdx) as? MutableCollection<Any?> ?: return
                    @Suppress("UNCHECKED_CAST")
                    val markers = param.args.getOrNull(mkrIdx) as? MutableCollection<Any?> ?: return

                    val ctx = call.scoped?.let { contextField.get(it) as? Context } ?: return
                    val player = playerField.get(call.owner) ?: return
                    val icon = iconField.get(null) ?: return
                    val fnType = pt.firstOrNull { it.name == fn1 } ?: return
                    val unit = runCatching { Class.forName("kotlin.Unit", true, fnType.classLoader).getField("INSTANCE").get(null) }.getOrNull()

                    val handlers = (0..6).map { slot ->
                        java.lang.reflect.Proxy.newProxyInstance(fnType.classLoader, arrayOf(fnType)) { proxy, method, args ->
                            when (method.name) {
                                "invoke" -> {
                                    if (slot == 1) {
                                        FacebookMediaCapture.captureFromObject(player)
                                        if (!FacebookMediaCapture.downloadFromDump(ctx, player.toString())) {
                                            FacebookMediaCapture.downloadLast(ctx)
                                        }
                                    }
                                    unit
                                }
                                "toString" -> "NFReelDownload($slot)"
                                "hashCode" -> System.identityHashCode(proxy)
                                "equals" -> proxy === args?.getOrNull(0)
                                else -> null
                            }
                        }
                    }

                    val primaryCtor = pt[2].getDeclaredConstructor(String::class.java, fnType).apply { isAccessible = true }
                    val labelCtor = pt[argIdx(3)].getDeclaredConstructor(String::class.java, fnType).apply { isAccessible = true }
                    val iconCtor = iconWrapperCls.getDeclaredConstructor(iconField.type).apply { isAccessible = true }

                    val args = template.clone()
                    if (layout.first == 1) args[3] = null
                    args[2] = primaryCtor.newInstance("Download", handlers[0])
                    args[argIdx(3)] = labelCtor.newInstance("Download", handlers[1])
                    args[argIdx(4)] = labelCtor.newInstance("Download", handlers[2])
                    args[argIdx(5)] = iconCtor.newInstance(icon)
                    args[argIdx(6)] = true
                    args[argIdx(7)] = false
                    args[argIdx(8)] = "download_button"
                    args[argIdx(9)] = ""
                    args[argIdx(10)] = null
                    args[argIdx(11)] = handlers[3]
                    args[argIdx(12)] = handlers[4]
                    args[argIdx(13)] = handlers[5]
                    args[argIdx(14)] = handlers[6]
                    args[argIdx(15)] = 0x11
                    args[argIdx(16)] = false
                    args[argIdx(17)] = true
                    args[argIdx(18)] = false

                    val btn = factoryM.invoke(null, *args)
                    val mkr = markerM.invoke(null, icon)
                    if (btn != null && mkr != null) {
                        buttons.add(btn)
                        markers.add(mkr)
                        call.injected = true
                    }
                }
            },
        )
        PatcherLog.state { "Facebook: hooked native Reel Download -> ${sidebarCls.name}#${builderM.name}" }
    }
}

val FacebookNexFusionSettingsPatch = patch(
    name = "NexFusion settings",
    description = "Long press the Facebook logo at the top inside Facebook to open NexFusion settings",
    use = true,
) {
    FacebookBootstrap.install(classLoader, appContext)
}

val FacebookPatches = arrayOf(
    FacebookNexFusionSettingsPatch,
)
