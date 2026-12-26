// Ported from awesome-vaibhav-07/Crunchyroll-Evolved (GPL-3.0).
// https://github.com/awesome-vaibhav-07/Crunchyroll-Evolved
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.crunchyroll

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.app.RemoteAction
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.Rational
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.patch
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

internal val crunchyrollFeatureBlocks = LinkedHashMap<String, PatchExecutor.() -> Unit>()

internal fun crunchyrollFeature(
    name: String,
    description: String,
    use: Boolean = false,
    func: PatchExecutor.() -> Unit,
): Patch {
    crunchyrollFeatureBlocks[name] = func
    return patch(name = name, description = description, use = use, func = func)
}

internal object CrunchyrollPrefs {
    private const val PREF_NAME = "nexfusion_crunchyroll_prefs"
    private const val UI_PREFIX = "ui_"
    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context): SharedPreferences {
        return prefs ?: (context.applicationContext ?: context)
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .also { prefs = it }
    }

    fun getBool(context: Context, key: String, default: Boolean = false): Boolean {
        return init(context).getBoolean("$UI_PREFIX$key", default)
    }

    fun putBool(context: Context, key: String, value: Boolean) {
        init(context).edit().putBoolean("$UI_PREFIX$key", value).apply()
    }
}

private object CrunchyrollRuntime {
    private const val ACTION_PIP_REWIND = "io.github.a092devs.nexfusion.CR_PIP_REWIND"
    private const val ACTION_PIP_PLAY_PAUSE = "io.github.a092devs.nexfusion.CR_PIP_PLAY_PAUSE"
    private const val ACTION_PIP_FORWARD = "io.github.a092devs.nexfusion.CR_PIP_FORWARD"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val hooksInstalled = AtomicBoolean(false)
    private val attachedActivities = Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())
    private val pipReceivers = WeakHashMap<Activity, BroadcastReceiver>()

    @Volatile var enablePlayerControls = false
    @Volatile var enableSpeedAspectGestures = false
    @Volatile var enableModSettings = false
    @Volatile var enableLiquidGlassUi = false
    @Volatile var enableRoundedPosters = false
    @Volatile var enableSubtitleCustomization = false
    @Volatile var currentMainActivity: java.lang.ref.WeakReference<Activity> = java.lang.ref.WeakReference(null)
    @Volatile private var pipAssumedPlaying = true
    @Volatile private var isUpdatingPipParams = false

    fun ensureInstalled() {
        if (!hooksInstalled.compareAndSet(false, true)) return

        runCatching {
            XposedBridge.hookAllMethods(
                Activity::class.java,
                "onResume",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        if (activity.javaClass.name.contains("MobileMainActivity", ignoreCase = true)) {
                            currentMainActivity = java.lang.ref.WeakReference(activity)
                        }
                        onActivityReady(activity)
                    }
                },
            )

            XposedBridge.hookAllMethods(
                Activity::class.java,
                "onPause",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        if (activity.javaClass.name.contains("MobileMainActivity", ignoreCase = true)) {
                            CrunchyrollGlassHelpers.hideComposeFloatingNavBar(activity)
                        }
                    }
                },
            )

            XposedBridge.hookAllMethods(
                Activity::class.java,
                "onDestroy",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        pipReceivers.remove(activity)?.let { receiver ->
                            runCatching { activity.unregisterReceiver(receiver) }
                        }
                    }
                },
            )

            XposedBridge.hookAllMethods(
                Activity::class.java,
                "onUserLeaveHint",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!enablePlayerControls) return
                        val activity = param.thisObject as? Activity ?: return
                        if (!isPlayerActivity(activity)) return
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.isInPictureInPictureMode) {
                            val player = findPlayerInActivity(activity) ?: return
                            val playing = if (isPlayerPlaying(player)) true else pipAssumedPlaying
                            if (playing) {
                                enterPip(activity, true)
                            }
                        }
                    }
                },
            )

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val pipOverrideHook = object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!enablePlayerControls || isUpdatingPipParams) return
                        val activity = param.thisObject as? Activity ?: return
                        if (!isPlayerActivity(activity)) return
                        param.args[0] = buildPipParams(activity, pipAssumedPlaying)
                    }
                }
                XposedBridge.hookAllMethods(Activity::class.java, "setPictureInPictureParams", pipOverrideHook)
                XposedBridge.hookAllMethods(Activity::class.java, "enterPictureInPictureMode", pipOverrideHook)
            }
        }.onFailure { PatcherLog.info(it) { "Crunchyroll: Activity lifecycle hooks failed" } }
    }

    private fun isPlayerActivity(activity: Activity): Boolean {
        val name = activity.javaClass.name
        return name.contains("WatchScreen", ignoreCase = true) || name.contains("Player", ignoreCase = true)
    }

    private fun onActivityReady(activity: Activity) {
        val decor = activity.window?.decorView ?: return
        val clsName = activity.javaClass.name
        val isFirstAttach = attachedActivities.add(activity)

        if (enableModSettings && isFirstAttach &&
            (clsName.contains("MobileMainActivity", ignoreCase = true) ||
                clsName.contains("BottomBar", ignoreCase = true))
        ) {
            attachHomeLongPressTrigger(activity)
        }

        if (enableLiquidGlassUi) {
            mainHandler.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                if (clsName.contains("WatchScreen", ignoreCase = true)) {
                    CrunchyrollGlassHelpers.attachWatchScreenGlass(activity)
                }
                if (clsName.contains("ShowPage", ignoreCase = true)) {
                    CrunchyrollGlassHelpers.attachShowPageGlass(activity)
                }
                if (clsName.contains("Settings", ignoreCase = true) || clsName.contains("Account", ignoreCase = true)) {
                    CrunchyrollGlassHelpers.attachProfileGlass(activity) {
                        showCrunchyrollSettingsDialog(activity)
                    }
                }
                if (clsName.contains("BottomBar", ignoreCase = true) || clsName.contains("MobileMainActivity", ignoreCase = true)) {
                    CrunchyrollGlassHelpers.attachFloatingNavBar(activity, decor)
                }
            }
        }
        if ((enableLiquidGlassUi || enableRoundedPosters) && !isPlayerActivity(activity)) {
            mainHandler.post {
                if (activity.isFinishing || activity.isDestroyed) return@post
                CrunchyrollGlassHelpers.attachMainObservers(
                    activity = activity,
                    decor = decor,
                    enableRoundedPosters = enableRoundedPosters,
                    enableFloatingNavBar = enableLiquidGlassUi,
                )
            }
        }

        if (isPlayerActivity(activity)) {
            mainHandler.post {
                if (activity.isFinishing || activity.isDestroyed) return@post

                if (enablePlayerControls && isFirstAttach) {
                    registerPipReceiver(activity)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        runCatching {
                            val playing = findPlayerInActivity(activity)?.let { isPlayerPlaying(it) } ?: true
                            activity.setPictureInPictureParams(buildPipParams(activity, playing))
                        }
                    }
                }

                attachPlayerUiIfPresent(activity, decor, attempt = 0)
            }
        }
    }

    private fun attachPlayerUiIfPresent(activity: Activity, decor: View, attempt: Int) {
        if (activity.isFinishing || activity.isDestroyed) return

        val controls = findPlayerControlsView(decor)
        if (controls != null) {
            CrunchyrollUiEnhancer.setupControls(
                activity = activity,
                controlsLayout = controls,
                enableGlassPlayer = enableLiquidGlassUi,
                enablePip = enablePlayerControls,
                enableSpeedAspect = enableSpeedAspectGestures,
                playerProvider = { findPlayerInActivity(activity) },
                onPipClick = {
                    val playing = findPlayerInActivity(activity)?.let { isPlayerPlaying(it) } ?: true
                    enterPip(activity, playing)
                },
            )
        } else if (attempt < 3) {
            val delay = when (attempt) {
                0 -> 200L
                1 -> 500L
                else -> 1000L
            }
            mainHandler.postDelayed({ attachPlayerUiIfPresent(activity, decor, attempt + 1) }, delay)
        }

        if (enableSpeedAspectGestures) {
            findInternalPlayerView(decor)?.let { playerView ->
                CrunchyrollUiEnhancer.hookPlayerGestures(activity, playerView) {
                    findPlayerInActivity(activity)
                }
            }
        }

        if (enableLiquidGlassUi) {
            CrunchyrollGlassHelpers.styleSkipButtons(decor)
        }
    }

    private fun findPlayerControlsView(root: View): ViewGroup? {
        if (root is ViewGroup) {
            val name = root.javaClass.simpleName
            if (name.contains("PlayerControls", ignoreCase = true) ||
                name.contains("StyledPlayerControlView", ignoreCase = true) ||
                name.contains("PlayerControlView", ignoreCase = true)
            ) {
                return root
            }
            for (i in 0 until root.childCount) {
                findPlayerControlsView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun findInternalPlayerView(root: View): View? {
        if (root.javaClass.name.contains("InternalPlayerViewLayout") ||
            root.javaClass.name.endsWith("PlayerView")
        ) {
            return root
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findInternalPlayerView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun registerPipReceiver(activity: Activity) {
        if (pipReceivers.containsKey(activity)) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                mainHandler.post {
                    val player = findPlayerInActivity(activity)
                    PatcherLog.info { "Crunchyroll: PiP action=$action player=${player?.javaClass?.name}" }
                    when (action) {
                        ACTION_PIP_REWIND -> {
                            if (player == null || !seekPlayerBy(player, -10_000L)) {
                                dispatchMediaKey(activity, android.view.KeyEvent.KEYCODE_MEDIA_REWIND)
                            }
                        }
                        ACTION_PIP_FORWARD -> {
                            if (player == null || !seekPlayerBy(player, 10_000L)) {
                                dispatchMediaKey(activity, android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
                            }
                        }
                        ACTION_PIP_PLAY_PAUSE -> {
                            val nextPlaying = !pipAssumedPlaying
                            pipAssumedPlaying = nextPlaying
                            if (player == null || !setPlayerPlaying(player, nextPlaying)) {
                                dispatchMediaKey(activity, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity.isInPictureInPictureMode) {
                                runCatching {
                                    isUpdatingPipParams = true
                                    try {
                                        activity.setPictureInPictureParams(buildPipParams(activity, nextPlaying))
                                    } finally {
                                        isUpdatingPipParams = false
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(ACTION_PIP_REWIND)
            addAction(ACTION_PIP_PLAY_PAUSE)
            addAction(ACTION_PIP_FORWARD)
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                activity.registerReceiver(receiver, filter)
            }
            pipReceivers[activity] = receiver
        }
    }

    private fun buildPipParams(activity: Activity, isPlaying: Boolean): PictureInPictureParams {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) PendingIntent.FLAG_IMMUTABLE else 0
        val pkg = activity.packageName

        val rewIntent = PendingIntent.getBroadcast(activity, 101, Intent(ACTION_PIP_REWIND).setPackage(pkg), flags)
        val playPauseIntent = PendingIntent.getBroadcast(activity, 102, Intent(ACTION_PIP_PLAY_PAUSE).setPackage(pkg), flags)
        val fwdIntent = PendingIntent.getBroadcast(activity, 103, Intent(ACTION_PIP_FORWARD).setPackage(pkg), flags)

        val actions = listOf(
            RemoteAction(
                Icon.createWithBitmap(CrunchyrollUiEnhancer.createPipRewindBitmap(activity)),
                "Rewind 10s",
                "Rewind 10 seconds",
                rewIntent,
            ),
            RemoteAction(
                Icon.createWithBitmap(CrunchyrollUiEnhancer.createPipPlayPauseBitmap(activity, isPlaying)),
                if (isPlaying) "Pause" else "Play",
                if (isPlaying) "Pause" else "Play",
                playPauseIntent,
            ),
            RemoteAction(
                Icon.createWithBitmap(CrunchyrollUiEnhancer.createPipForwardBitmap(activity)),
                "Forward 10s",
                "Forward 10 seconds",
                fwdIntent,
            ),
        )

        val builder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(16, 9))
            .setActions(actions)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(true)
        }
        return builder.build()
    }

    private fun enterPip(activity: Activity, isPlaying: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        pipAssumedPlaying = isPlaying
        runCatching {
            isUpdatingPipParams = true
            try {
                activity.enterPictureInPictureMode(buildPipParams(activity, isPlaying))
            } finally {
                isUpdatingPipParams = false
            }
        }
    }

    private fun findPlayerInActivity(activity: Activity): Any? {
        val decor = activity.window?.decorView ?: return null
        return findPlayerInView(decor)
    }

    private fun findPlayerInView(view: View?): Any? {
        if (view == null) return null
        runCatching {
            val player = view.javaClass.getMethod("getPlayer").invoke(view)
            if (player != null) return player
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findPlayerInView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun isPlayerPlaying(player: Any): Boolean {
        runCatching {
            val r = player.javaClass.getMethod("isPlaying").invoke(player)
            if (r is Boolean) return r
        }
        runCatching {
            val r = player.javaClass.getMethod("getPlayWhenReady").invoke(player)
            if (r is Boolean) return r
        }
        return false
    }

    private fun setPlayerPlaying(player: Any, play: Boolean): Boolean {
        if (play) {
            if (runCatching { player.javaClass.getMethod("play").invoke(player) }.isSuccess) return true
        } else {
            if (runCatching { player.javaClass.getMethod("pause").invoke(player) }.isSuccess) return true
        }
        if (runCatching {
                player.javaClass.getMethod("setPlayWhenReady", Boolean::class.javaPrimitiveType).invoke(player, play)
            }.isSuccess
        ) {
            return true
        }
        return runCatching {
            player.javaClass.getMethod("L2", Boolean::class.javaPrimitiveType).invoke(player, play)
        }.isSuccess
    }

    private fun seekPlayerBy(player: Any, deltaMs: Long): Boolean {
        val pos = runCatching { player.javaClass.getMethod("getCurrentPosition").invoke(player) as? Long }.getOrNull()
        val dur = runCatching { player.javaClass.getMethod("getDuration").invoke(player) as? Long }.getOrNull() ?: -1L
        if (pos != null) {
            var target = (pos + deltaMs).coerceAtLeast(0L)
            if (dur > 0L) target = target.coerceAtMost(dur)
            if (runCatching {
                    player.javaClass.getMethod("seekTo", Long::class.javaPrimitiveType).invoke(player, target)
                }.isSuccess
            ) {
                return true
            }
        }
        return if (deltaMs < 0) {
            runCatching { player.javaClass.getMethod("seekBack").invoke(player) }.isSuccess
        } else {
            runCatching { player.javaClass.getMethod("seekForward").invoke(player) }.isSuccess
        }
    }

    private fun dispatchMediaKey(context: Context, keyCode: Int) {
        runCatching {
            val am = context.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
            am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode))
            am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, keyCode))
        }
    }

    private fun attachHomeLongPressTrigger(activity: Activity) {
        val window = activity.window ?: return
        val existingCb = window.callback ?: return
        if (existingCb.javaClass.name.contains("Proxy")) return

        val dp = { v: Float -> DialogLayoutHelper.dp(activity, v) }
        val touchSlop = android.view.ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
        var downX = 0f
        var downY = 0f
        var active = false
        var triggered = false

        val longPressRunnable = Runnable {
            if (active && !activity.isFinishing && !activity.isDestroyed) {
                triggered = true
                active = false
                val cancel = MotionEvent.obtain(
                    android.os.SystemClock.uptimeMillis(),
                    android.os.SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_CANCEL,
                    downX,
                    downY,
                    0,
                )
                runCatching { existingCb.dispatchTouchEvent(cancel) }
                cancel.recycle()
                showCrunchyrollSettingsDialog(activity)
            }
        }

        val proxy = java.lang.reflect.Proxy.newProxyInstance(
            Window.Callback::class.java.classLoader,
            arrayOf(Window.Callback::class.java),
        ) { _, method, args ->
            if (method.name == "dispatchTouchEvent" && args != null && args.isNotEmpty()) {
                val event = args[0] as? MotionEvent
                if (event != null) {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            triggered = false
                            active = false
                            if (isTouchInHomeTab(activity, event.rawX, event.rawY, dp(72f))) {
                                downX = event.rawX
                                downY = event.rawY
                                active = true
                                mainHandler.postDelayed(longPressRunnable, 550L)
                            }
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (active) {
                                val dx = kotlin.math.abs(event.rawX - downX)
                                val dy = kotlin.math.abs(event.rawY - downY)
                                if (dx > touchSlop || dy > touchSlop) {
                                    active = false
                                    mainHandler.removeCallbacks(longPressRunnable)
                                }
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            active = false
                            mainHandler.removeCallbacks(longPressRunnable)
                            if (triggered) {
                                triggered = false
                                return@newProxyInstance true
                            }
                        }
                    }
                }
            }
            if (args == null) method.invoke(existingCb) else method.invoke(existingCb, *args)
        } as Window.Callback
        window.callback = proxy
    }

    private fun isTouchInHomeTab(activity: Activity, rawX: Float, rawY: Float, barBandPx: Int): Boolean {
        return runCatching {
            val decor = activity.window?.decorView ?: return@runCatching false
            val dm = activity.resources.displayMetrics
            val navBottom = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                decor.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.navigationBars())?.bottom ?: 0
            } else {
                0
            }
            val bottomZoneTop = dm.heightPixels - navBottom - barBandPx
            rawY >= bottomZoneTop && rawX <= dm.widthPixels * 0.22f
        }.getOrDefault(false)
    }

    private data class OptionItem(
        val key: String,
        val title: String,
        val summary: String,
        val detail: String,
        val defaultOn: Boolean = false,
    )

    private data class SectionSpec(
        val title: String,
        val items: List<OptionItem>,
    )

    fun showCrunchyrollSettingsDialog(activity: Activity) {
        val ctx: Context = activity
        val sp = CrunchyrollPrefs.init(ctx)
        val palette = DialogLayoutHelper.appNativePalette(
            context = ctx,
            bgLight = Color.rgb(18, 18, 20),
            bgDark = Color.rgb(8, 8, 10),
            cardLight = Color.rgb(28, 29, 34),
            cardDark = Color.rgb(22, 23, 27),
            headerLight = Color.rgb(24, 24, 28),
            headerDark = Color.rgb(18, 19, 23),
            textPriLight = Color.WHITE,
            textPriDark = Color.WHITE,
            textSecLight = Color.rgb(176, 178, 184),
            textSecDark = Color.rgb(176, 178, 184),
            accentLight = Color.rgb(244, 117, 33),
            accentDark = Color.rgb(244, 117, 33),
            dividerLight = Color.argb(40, 255, 255, 255),
            dividerDark = Color.argb(40, 255, 255, 255),
        )
        val dp = { v: Float -> DialogLayoutHelper.dp(ctx, v) }
        val typeface = Typeface.DEFAULT

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(ctx, 0.85f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.bgColor)
                cornerRadius = dp(20f).toFloat()
            }
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.headerBg)
                val r = dp(20f).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(20f), dp(18f), dp(20f), dp(14f))
        }
        header.addView(TextView(ctx).apply {
            text = "NexFusion"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(ctx).apply {
            text = "Crunchyroll Settings"
            textSize = 12.5f
            setTextColor(Color.argb(200, 255, 255, 255))
            setPadding(0, dp(2f), 0, 0)
        })
        root.addView(header)

        val searchWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(4f))
        }
        val searchBox = EditText(ctx).apply {
            hint = "Search Crunchyroll options..."
            setHintTextColor(palette.textSecondary)
            setTextColor(palette.textPrimary)
            textSize = 14f
            isSingleLine = true
            background = GradientDrawable().apply {
                setColor(palette.cardColor)
                cornerRadius = dp(12f).toFloat()
                setStroke(1, palette.dividerColor)
            }
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
        }
        searchWrap.addView(io.github.a092devs.nexfusion.extras.shared.SearchClearHelper.wrap(searchBox, palette.textSecondary))
        root.addView(searchWrap)

        val scroll = ScrollView(ctx)
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(6f), dp(14f), dp(14f))
        }
        content.addView(DialogLayoutHelper.createHintBanner(ctx, palette))

        val sections = listOf(
            SectionSpec(
                "Liquid Glass UI",
                listOf(
                    OptionItem("liquid_glass_ui", "Liquid Glass Style", "Full Liquid Glass UI across Crunchyroll", "Applies frosted glass & warm glow across Watch Screen, Show Page, Account/Profile, Floating NavBar, and Skip buttons."),
                    OptionItem("rounded_posters_glow", "Rounded Posters", "Round anime poster corners across feeds", "Applies rounded corners to anime posters across feeds while keeping hero banners intact."),
                ),
            ),
            SectionSpec(
                "UI & Appearance",
                listOf(
                    OptionItem("hide_cast", "Hide Cast", "Hide Chromecast buttons & mini-controller", "Removes Google Cast / Chromecast buttons, player overlays, and mini-controller UI."),
                    OptionItem("hide_feed_promos", "Hide Feed & Show Promos", "Remove promo cards, banners & FABs", "Hides promotional cards, Go Premium buttons, promo FABs, and show-page promo banners."),
                    OptionItem("suppress_modals", "Suppress Modals & Prompts", "Block Braze popups, review & update prompts", "Suppresses Braze in-app overlays, Play review/update prompts, and startup notification prompt."),
                    OptionItem("allow_screenshots", "Allow Screenshots", "Bypass FLAG_SECURE & DRM capture blocks", "Removes FLAG_SECURE and screen capture restrictions across player and reader."),
                    OptionItem("skip_animated_splash", "Skip Animated Splash", "Skip the startup splash animation", "Skips the animated startup splash video and cold-start checkout WebView preloading."),
                ),
            ),
            SectionSpec(
                "Player & PiP",
                listOf(
                    OptionItem("player_controls_pip", "Picture-in-Picture", "Toolbar PiP button & solid PiP actions", "Adds a PiP toolbar button and native PiP with solid Rewind 10s, Play/Pause, and Forward 10s actions."),
                    OptionItem("speed_aspect_gestures", "Speed, Aspect Ratio & Gestures", "0.25x-4x speed, Fit/Fill/Zoom & swipe HUD", "Adds Speed and Aspect Ratio toolbar pills, 2x hold-to-boost, and brightness/volume swipe HUD."),
                    OptionItem("subtitle_customization", "Subtitle Drag & Pinch Resize", "Drag to move, pinch to resize subtitles", "Lets you drag subtitles vertically and pinch-to-resize them directly on the video player."),
                ),
            ),
            SectionSpec(
                "Browse & Discovery",
                listOf(
                    OptionItem("browse_newly_added", "Browse Default Sort: Newly Added", "Default Browse sort to Newly Added", "Defaults Browse & Category sorting to Newly Added instead of Popularity while keeping Popularity selectable."),
                ),
            ),
            SectionSpec(
                "Performance & Privacy",
                listOf(
                    OptionItem("disable_background_services", "Disable Background Services", "Stop background schedulers & receivers", "Disables Google Engage, widget polling, Firebase sessions binding, and DataTransport jobs."),
                    OptionItem("suppress_bloat_workers", "Suppress Bloat Workers", "Short-circuit Engage, Datadog & OneTrust workers", "Forces background bloat workers to return success immediately without network/disk I/O."),
                    OptionItem("disable_telemetry", "Disable Telemetry", "Block Segment, Mux, Braze, Datadog & Crashlytics", "Opts out of Segment, blocks Mux events, zeros Ad ID, and disables Crashlytics/Datadog uploads."),
                    OptionItem("proxy_token_requests", "Proxy Token Requests", "Route /auth/v1/token through SOCKS proxy", "Routes token acquisition and refresh through your configured SOCKS proxy."),
                ),
            ),
        )

        val sectionContainers = mutableListOf<Pair<LinearLayout, List<Pair<OptionItem, LinearLayout>>>>()

        for (rawSection in sections.sortedBy { it.title.lowercase(java.util.Locale.ROOT) }) {
            val section = rawSection.copy(items = rawSection.items.sortedBy { it.title.lowercase(java.util.Locale.ROOT) })
            val secWrap = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8f), 0, dp(4f))
            }
            secWrap.addView(TextView(ctx).apply {
                text = section.title.uppercase(Locale.ROOT)
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(palette.accent)
                setPadding(dp(6f), dp(4f), dp(6f), dp(6f))
            })

            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(palette.cardColor)
                    cornerRadius = dp(14f).toFloat()
                }
            }

            val rowRefs = mutableListOf<Pair<OptionItem, LinearLayout>>()
            section.items.forEachIndexed { idx, opt ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                }
                val textCol = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                textCol.addView(TextView(ctx).apply {
                    text = opt.title
                    textSize = 14.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(palette.textPrimary)
                })
                textCol.addView(TextView(ctx).apply {
                    text = opt.summary
                    textSize = 12f
                    setTextColor(palette.textSecondary)
                    setPadding(0, dp(2f), dp(8f), 0)
                })
                row.addView(textCol)

                val toggle = Switch(ctx).apply {
                    isChecked = CrunchyrollPrefs.getBool(ctx, opt.key, opt.defaultOn)
                    thumbTintList = ColorStateList.valueOf(palette.accent)
                    setOnCheckedChangeListener { _, checked ->
                        sp.edit().putBoolean("ui_${opt.key}", checked).apply()
                    }
                }
                row.addView(toggle)
                row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
                row.setOnLongClickListener {
                    DialogLayoutHelper.showDetailDialog(activity, palette, typeface, opt.title, opt.detail)
                    true
                }

                card.addView(row)
                if (idx < section.items.lastIndex) {
                    card.addView(View(ctx).apply {
                        setBackgroundColor(palette.dividerColor)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    })
                }
                rowRefs.add(opt to row)
            }

            secWrap.addView(card)
            content.addView(secWrap)
            sectionContainers.add(secWrap to rowRefs)
        }

        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                for ((secWrap, rows) in sectionContainers) {
                    var visibleCount = 0
                    for ((opt, row) in rows) {
                        val match = q.isEmpty() ||
                            opt.title.lowercase(Locale.ROOT).contains(q) ||
                            opt.summary.lowercase(Locale.ROOT).contains(q)
                        row.visibility = if (match) View.VISIBLE else View.GONE
                        if (match) visibleCount++
                    }
                    secWrap.visibility = if (visibleCount > 0) View.VISIBLE else View.GONE
                }
            }
        })

        lateinit var dialog: AlertDialog
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(dp(16f), dp(10f), dp(16f), dp(14f))
        }
        footer.addView(TextView(ctx).apply {
            text = "Close"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.textPrimary)
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
            setOnClickListener { dialog.dismiss() }
        })
        footer.addView(TextView(ctx).apply {
            text = "Restart Crunchyroll"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(palette.accent)
                cornerRadius = dp(20f).toFloat()
            }
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            setOnClickListener {
                dialog.dismiss()
                runCatching {
                    val launch = activity.packageManager.getLaunchIntentForPackage(activity.packageName)
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        activity.startActivity(launch)
                    }
                    activity.finishAffinity()
                    exitProcess(0)
                }.onFailure {
                    Toast.makeText(activity, "Please restart Crunchyroll manually.", Toast.LENGTH_SHORT).show()
                }
            }
        })
        root.addView(footer)
        root.addView(TextView(ctx).apply {
            text = "Liquid Glass UI ported from Crunchyroll-Evolved (Awesome Vaibhav)"
            textSize = 11f
            setTextColor(palette.textSecondary)
            gravity = Gravity.CENTER
            setPadding(dp(12f), dp(4f), dp(12f), dp(10f))
        })

        dialog = AlertDialog.Builder(activity).setView(root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, ctx)
    }
}

val CrunchyrollPlayerControls = crunchyrollFeature(
    name = "Player Controls & PiP",
    description = "Adds a toolbar PiP button and native Picture-in-Picture with solid Rewind, Play/Pause, and Forward controls.",
    use = true,
) {
    CrunchyrollRuntime.enablePlayerControls = true
    CrunchyrollRuntime.ensureInstalled()

    runCatching {
        val hooked = AtomicBoolean(false)
        PipConfigFingerprint.hookMethod {
            after { param ->
                val obj = param.thisObject ?: return@after
                for (f in obj.javaClass.declaredFields) {
                    if (f.type == Boolean::class.javaPrimitiveType) {
                        f.isAccessible = true
                        runCatching { f.setBoolean(obj, true) }
                    }
                }
                if (hooked.compareAndSet(false, true)) {
                    for (m in obj.javaClass.declaredMethods) {
                        if (m.returnType == Boolean::class.javaPrimitiveType && m.parameterCount == 0) {
                            runCatching { XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(true)) }
                        }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: PipConfig hook failed" } }

    runCatching {
        PictureInPictureIsEnabledFingerprint.hookMethod {
            before { it.result = true }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: PictureInPictureIsEnabled hook failed" } }
}

val CrunchyrollSpeedAspectGestures = crunchyrollFeature(
    name = "Speed, Aspect Ratio & Gestures",
    description = "Adds Speed (0.25x-4x) and Aspect Ratio (Fit/Fill/Zoom) toolbar pills, 2x hold-to-boost, and brightness/volume swipe HUD.",
    use = true,
) {
    CrunchyrollRuntime.enableSpeedAspectGestures = true
    CrunchyrollRuntime.ensureInstalled()
}

val CrunchyrollSubtitleCustomization = crunchyrollFeature(
    name = "Subtitle Drag & Pinch Resize",
    description = "Drag subtitles vertically and pinch-to-resize them directly on the player.",
    use = true,
) {
    CrunchyrollRuntime.enableSubtitleCustomization = true
    runCatching {
        val subCls = classLoader.loadClass("com.crunchyroll.subtitles.SubtitlesView")
        XposedBridge.hookAllConstructors(
            subCls,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val v = param.thisObject as? View ?: return
                    v.post { CrunchyrollUiEnhancer.registerAndWireSubtitleView(v) }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: SubtitlesView hook failed" } }
}

val CrunchyrollBrowseNewlyAdded = crunchyrollFeature(
    name = "Browse Default Sort: Newly Added",
    description = "Defaults Browse & Category sorting to Newly Added instead of Popularity.",
    use = true,
) {
    runCatching {
        val sortEnumCls = BrowseSortEnumFingerprint.method.declaringClass
        val newlyAdded = sortEnumCls.getField("NewlyAdded").get(null) ?: return@runCatching
        val popularity = sortEnumCls.getField("Popularity").get(null) ?: return@runCatching
        val swapped = AtomicBoolean(false)
        BrowseSortFallbackFingerprint.hookMethod {
            after { param ->
                if (!swapped.compareAndSet(false, true)) return@after
                val obj = param.thisObject ?: return@after
                for (f in obj.javaClass.declaredFields) {
                    if (f.type == sortEnumCls) {
                        f.isAccessible = true
                        if (f.get(obj) === popularity) {
                            f.set(obj, newlyAdded)
                        }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: BrowseNewlyAdded hook failed" } }
}

val CrunchyrollNexFusionSettingsPatch = patch(
    name = "NexFusion settings",
    description = "Long-press the Home button inside Crunchyroll to open NexFusion settings and toggle all UI, Liquid Glass, player, subtitle, speed, PiP, and feed features.",
    use = true,
) {
    CrunchyrollPrefs.init(appContext)
    CrunchyrollRuntime.enableModSettings = true
    CrunchyrollRuntime.enableLiquidGlassUi = CrunchyrollPrefs.getBool(appContext, "liquid_glass_ui", false)
    CrunchyrollRuntime.enableRoundedPosters = CrunchyrollPrefs.getBool(appContext, "rounded_posters_glow", false)
    CrunchyrollRuntime.ensureInstalled()

    if (CrunchyrollRuntime.enableLiquidGlassUi) {
        runCatching {
            MobileBottomNavigationFingerprint.hookMethod {
                before { param ->
                    val activity = CrunchyrollRuntime.currentMainActivity.get() ?: return@before
                    if (activity.isFinishing || activity.isDestroyed) return@before
                    val selectedTab = param.args.getOrNull(0) ?: return@before
                    val onTabSelected = param.args.getOrNull(3) ?: return@before
                    val onProfileLongPress = param.args.getOrNull(4)
                    val tabs = (param.args.getOrNull(6) as? Iterable<*>)?.filterNotNull().orEmpty()
                    if (tabs.isEmpty()) return@before

                    param.result = null
                    activity.runOnUiThread {
                        CrunchyrollGlassHelpers.updateComposeFloatingNavBar(
                            activity = activity,
                            selectedTab = selectedTab,
                            tabs = tabs,
                            onTabSelected = onTabSelected,
                            onProfileLongPress = onProfileLongPress,
                            onHomeLongPress = { CrunchyrollRuntime.showCrunchyrollSettingsDialog(activity) },
                        )
                    }
                }
            }
        }.onFailure { PatcherLog.info(it) { "Crunchyroll: MobileBottomNavigation hook failed" } }
    }

    val enabledPairs = listOf(
        CrunchyrollPrefs.getBool(appContext, "player_controls_pip", false) to CrunchyrollPlayerControls,
        CrunchyrollPrefs.getBool(appContext, "speed_aspect_gestures", false) to CrunchyrollSpeedAspectGestures,
        CrunchyrollPrefs.getBool(appContext, "subtitle_customization", false) to CrunchyrollSubtitleCustomization,
        CrunchyrollPrefs.getBool(appContext, "browse_newly_added", false) to CrunchyrollBrowseNewlyAdded,
        CrunchyrollPrefs.getBool(appContext, "hide_cast", false) to CrunchyrollHideCast,
        CrunchyrollPrefs.getBool(appContext, "hide_feed_promos", false) to CrunchyrollHideFeedPromos,
        CrunchyrollPrefs.getBool(appContext, "suppress_modals", false) to CrunchyrollSuppressModals,
        CrunchyrollPrefs.getBool(appContext, "allow_screenshots", false) to CrunchyrollAllowScreenshots,
        CrunchyrollPrefs.getBool(appContext, "skip_animated_splash", false) to CrunchyrollSkipAnimatedSplash,
        CrunchyrollPrefs.getBool(appContext, "disable_background_services", false) to CrunchyrollDisableBackgroundServices,
        CrunchyrollPrefs.getBool(appContext, "suppress_bloat_workers", false) to CrunchyrollSuppressBloatWorkers,
        CrunchyrollPrefs.getBool(appContext, "disable_telemetry", false) to CrunchyrollDisableTelemetry,
        CrunchyrollPrefs.getBool(appContext, "proxy_token_requests", false) to CrunchyrollProxyTokenRequests,
    )
    for ((enabled, targetPatch) in enabledPairs) {
        if (enabled) {
            runCatching { crunchyrollFeatureBlocks[targetPatch.name]?.invoke(this) }
                .onFailure { PatcherLog.info(it) { "Crunchyroll: failed to apply ${targetPatch.name}" } }
        }
    }
}

val CrunchyrollPatches = arrayOf(
    CrunchyrollNexFusionSettingsPatch,
)
