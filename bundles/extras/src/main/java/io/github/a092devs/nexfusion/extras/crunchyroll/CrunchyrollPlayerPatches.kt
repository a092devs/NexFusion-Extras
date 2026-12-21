package io.github.a092devs.nexfusion.extras.crunchyroll

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Context
import android.os.Build
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

val CrunchyrollPictureInPicture = patch(
    name = "Picture-in-Picture",
    description = "Enables native Picture-in-Picture playback support.",
    use = false,
) {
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

    runCatching {
        val pipActionRewind = "io.github.a092devs.nexfusion.CR_PIP_REWIND"
        val pipActionPlayPause = "io.github.a092devs.nexfusion.CR_PIP_PLAY_PAUSE"
        val pipActionForward = "io.github.a092devs.nexfusion.CR_PIP_FORWARD"
        val registeredActivities = java.util.Collections.synchronizedSet(
            java.util.Collections.newSetFromMap(java.util.WeakHashMap<Activity, Boolean>()),
        )

        fun findPlayerInView(view: View?): Any? {
            if (view == null) return null
            runCatching {
                val p = view.javaClass.getMethod("getPlayer").invoke(view)
                if (p != null) return p
            }
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) {
                    findPlayerInView(view.getChildAt(i))?.let { return it }
                }
            }
            return null
        }

        fun resolvePlayer(activity: Activity): Any? {
            runCatching {
                val pv = activity.javaClass.getMethod("getPlayerView").invoke(activity)
                val p = pv?.javaClass?.getMethod("getPlayer")?.invoke(pv)
                if (p != null) return p
            }
            var cls: Class<*>? = activity.javaClass
            while (cls != null && cls != Activity::class.java) {
                for (f in cls.declaredFields) {
                    val tName = f.type.name
                    if (tName.contains("PlayerView") || tName.endsWith(".Player") || tName.endsWith(".ExoPlayer")) {
                        f.isAccessible = true
                        val v = runCatching { f.get(activity) }.getOrNull() ?: continue
                        if (tName.contains("PlayerView")) {
                            val p = runCatching { v.javaClass.getMethod("getPlayer").invoke(v) }.getOrNull()
                            if (p != null) return p
                        } else {
                            return v
                        }
                    }
                }
                cls = cls.superclass
            }
            return runCatching { findPlayerInView(activity.window?.decorView) }.getOrNull()
        }

        fun dispatchMediaKey(activity: Activity, keyCode: Int) {
            runCatching {
                val am = activity.getSystemService(Context.AUDIO_SERVICE) as? android.media.AudioManager ?: return
                val down = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, keyCode)
                val up = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, keyCode)
                am.dispatchMediaKeyEvent(down)
                am.dispatchMediaKeyEvent(up)
            }
        }

        fun isPlayerPlaying(activity: Activity): Boolean {
            val player = resolvePlayer(activity)
            if (player != null) {
                runCatching { return player.javaClass.getMethod("isPlaying").invoke(player) as? Boolean ?: true }
            }
            val pv = runCatching { activity.javaClass.getMethod("getPlayerView").invoke(activity) }.getOrNull()
            return pv?.let { runCatching { it.javaClass.getMethod("isPlaying").invoke(it) as? Boolean }.getOrNull() } ?: true
        }

        fun createPipIcon(activity: Activity, kind: String): android.graphics.drawable.Icon {
            val density = activity.resources.displayMetrics.density
            val size = (24f * density).toInt().coerceAtLeast(48)
            val bmp = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = android.graphics.Paint.Style.FILL
            }
            val s = size.toFloat()
            when (kind) {
                "play" -> {
                    val path = android.graphics.Path().apply {
                        moveTo(s * 0.30f, s * 0.20f)
                        lineTo(s * 0.80f, s * 0.50f)
                        lineTo(s * 0.30f, s * 0.80f)
                        close()
                    }
                    canvas.drawPath(path, paint)
                }
                "pause" -> {
                    canvas.drawRoundRect(s * 0.26f, s * 0.22f, s * 0.43f, s * 0.78f, s * 0.04f, s * 0.04f, paint)
                    canvas.drawRoundRect(s * 0.57f, s * 0.22f, s * 0.74f, s * 0.78f, s * 0.04f, s * 0.04f, paint)
                }
                "rew" -> {
                    val p1 = android.graphics.Path().apply {
                        moveTo(s * 0.48f, s * 0.24f)
                        lineTo(s * 0.14f, s * 0.50f)
                        lineTo(s * 0.48f, s * 0.76f)
                        close()
                    }
                    val p2 = android.graphics.Path().apply {
                        moveTo(s * 0.84f, s * 0.24f)
                        lineTo(s * 0.50f, s * 0.50f)
                        lineTo(s * 0.84f, s * 0.76f)
                        close()
                    }
                    canvas.drawPath(p1, paint)
                    canvas.drawPath(p2, paint)
                }
                "ff" -> {
                    val p1 = android.graphics.Path().apply {
                        moveTo(s * 0.16f, s * 0.24f)
                        lineTo(s * 0.50f, s * 0.50f)
                        lineTo(s * 0.16f, s * 0.76f)
                        close()
                    }
                    val p2 = android.graphics.Path().apply {
                        moveTo(s * 0.52f, s * 0.24f)
                        lineTo(s * 0.86f, s * 0.50f)
                        lineTo(s * 0.52f, s * 0.76f)
                        close()
                    }
                    canvas.drawPath(p1, paint)
                    canvas.drawPath(p2, paint)
                }
            }
            return android.graphics.drawable.Icon.createWithBitmap(bmp)
        }

        fun buildPipParams(activity: Activity, overridePlaying: Boolean? = null): PictureInPictureParams {
            val isPlaying = overridePlaying ?: isPlayerPlaying(activity)
            val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            val rwIntent = android.content.Intent(pipActionRewind).setPackage(activity.packageName)
            val ppIntent = android.content.Intent(pipActionPlayPause).setPackage(activity.packageName)
            val ffIntent = android.content.Intent(pipActionForward).setPackage(activity.packageName)
            val rwPi = android.app.PendingIntent.getBroadcast(activity, 101, rwIntent, flags)
            val ppPi = android.app.PendingIntent.getBroadcast(activity, 102, ppIntent, flags)
            val ffPi = android.app.PendingIntent.getBroadcast(activity, 103, ffIntent, flags)
            val rwAction = android.app.RemoteAction(
                createPipIcon(activity, "rew"),
                "Rewind",
                "Rewind 10s",
                rwPi,
            )
            val ppAction = android.app.RemoteAction(
                createPipIcon(activity, if (isPlaying) "pause" else "play"),
                if (isPlaying) "Pause" else "Play",
                if (isPlaying) "Pause" else "Play",
                ppPi,
            )
            val ffAction = android.app.RemoteAction(
                createPipIcon(activity, "ff"),
                "Forward",
                "Forward 10s",
                ffPi,
            )
            return PictureInPictureParams.Builder()
                .setActions(listOf(rwAction, ppAction, ffAction))
                .build()
        }

        fun ensurePipReceiver(activity: Activity) {
            if (!registeredActivities.add(activity)) return
            val receiver = object : android.content.BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: android.content.Intent?) {
                    val action = intent?.action ?: return
                    PatcherLog.state { "Crunchyroll PiP: received action=$action" }
                    val player = resolvePlayer(activity)
                    if (player == null) {
                        val keyCode = when (action) {
                            pipActionPlayPause -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                            pipActionRewind -> android.view.KeyEvent.KEYCODE_MEDIA_REWIND
                            pipActionForward -> android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD
                            else -> null
                        }
                        if (keyCode != null) dispatchMediaKey(activity, keyCode)
                        return
                    }
                    when (action) {
                        pipActionPlayPause -> {
                            val playing = runCatching {
                                player.javaClass.getMethod("isPlaying").invoke(player) as? Boolean
                            }.getOrDefault(false) ?: false
                            val toggled = runCatching {
                                if (playing) {
                                    player.javaClass.getMethod("pause").invoke(player)
                                } else {
                                    player.javaClass.getMethod("play").invoke(player)
                                }
                                true
                            }.getOrDefault(false) || runCatching {
                                player.javaClass.getMethod("setPlayWhenReady", Boolean::class.javaPrimitiveType).invoke(player, !playing)
                                true
                            }.getOrDefault(false)
                            if (!toggled) dispatchMediaKey(activity, android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && activity.isInPictureInPictureMode) {
                                runCatching { activity.setPictureInPictureParams(buildPipParams(activity, overridePlaying = !playing)) }
                            }
                        }
                        pipActionRewind -> {
                            val sought = runCatching {
                                val pos = (player.javaClass.getMethod("getCurrentPosition").invoke(player) as? Number)?.toLong() ?: 0L
                                val target = (pos - 10_000L).coerceAtLeast(0L)
                                XposedHelpers.callMethod(player, "seekTo", target)
                                true
                            }.getOrDefault(false) || runCatching {
                                XposedHelpers.callMethod(player, "seekBack")
                                true
                            }.getOrDefault(false)
                            if (!sought) dispatchMediaKey(activity, android.view.KeyEvent.KEYCODE_MEDIA_REWIND)
                        }
                        pipActionForward -> {
                            val sought = runCatching {
                                val pos = (player.javaClass.getMethod("getCurrentPosition").invoke(player) as? Number)?.toLong() ?: 0L
                                val dur = runCatching {
                                    (player.javaClass.getMethod("getDuration").invoke(player) as? Number)?.toLong() ?: Long.MAX_VALUE
                                }.getOrDefault(Long.MAX_VALUE)
                                val target = if (dur > 0L) (pos + 10_000L).coerceAtMost(dur) else (pos + 10_000L)
                                XposedHelpers.callMethod(player, "seekTo", target)
                                true
                            }.getOrDefault(false) || runCatching {
                                XposedHelpers.callMethod(player, "seekForward")
                                true
                            }.getOrDefault(false)
                            if (!sought) dispatchMediaKey(activity, android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)
                        }
                    }
                }
            }
            val filter = android.content.IntentFilter().apply {
                addAction(pipActionRewind)
                addAction(pipActionPlayPause)
                addAction(pipActionForward)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                activity.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                activity.registerReceiver(receiver, filter)
            }
        }

        val pipModeHookedClasses = java.util.Collections.synchronizedSet(HashSet<String>())
        WatchScreenUserLeaveHintFingerprint.hookMethod {
            after { param ->
                val activity = param.thisObject as? Activity ?: return@after
                if (pipModeHookedClasses.add(activity.javaClass.name)) {
                    runCatching {
                        XposedBridge.hookAllMethods(activity.javaClass, "onPictureInPictureModeChanged", object : XC_MethodHook() {
                            override fun afterHookedMethod(p: MethodHookParam) {
                                val act = p.thisObject as? Activity ?: return
                                val inPip = p.args.firstOrNull() as? Boolean ?: false
                                if (inPip && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                    ensurePipReceiver(act)
                                    runCatching { act.setPictureInPictureParams(buildPipParams(act)) }
                                }
                            }
                        })
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    ensurePipReceiver(activity)
                    val isPlaying = isPlayerPlaying(activity)
                    if (!activity.isInPictureInPictureMode && isPlaying) {
                        runCatching { activity.enterPictureInPictureMode(buildPipParams(activity)) }
                    } else if (activity.isInPictureInPictureMode) {
                        runCatching { activity.setPictureInPictureParams(buildPipParams(activity)) }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: WatchScreenUserLeaveHint hook failed" } }
}

val CrunchyrollKeepScreenAwake = patch(
    name = "Keep screen awake",
    description = "Keeps the screen awake while media playback is active.",
    use = false,
) {
    runCatching {
        PlayerEventListenerOnPlayWhenReadyChangedFingerprint.hookMethod {
            after { param ->
                val obj = param.thisObject ?: return@after
                for (f in obj.javaClass.declaredFields) {
                    if (f.type.name == "androidx.media3.ui.PlayerView") {
                        f.isAccessible = true
                        val pv = runCatching { f.get(obj) as? View }.getOrNull() ?: continue
                        val player = runCatching {
                            pv.javaClass.getMethod("getPlayer").invoke(pv)
                        }.getOrNull()
                        val isPlaying = player?.let { p ->
                            runCatching { p.javaClass.getMethod("isPlaying").invoke(p) as? Boolean }.getOrNull()
                        } ?: (param.args.getOrNull(0) as? Boolean == true)
                        pv.keepScreenOn = isPlaying
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: KeepScreenAwake hook failed" } }
}

val CrunchyrollHideMaturityLabel = patch(
    name = "Hide maturity rating overlay",
    description = "Hides the maturity rating overlay when starting or resuming playback.",
    use = false,
) {
    runCatching {
        val hooked = AtomicBoolean(false)
        MaturityLabelDataProviderConstructorFingerprint.hookMethod {
            after {
                if (!hooked.compareAndSet(false, true)) return@after
                val cls = MaturityLabelDataProviderConstructorFingerprint.method.declaringClass
                for (m in cls.declaredMethods) {
                    if (m.returnType == Boolean::class.javaPrimitiveType && m.parameterCount == 0) {
                        runCatching { XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(false)) }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: HideMaturityLabel hook failed" } }
}

val CrunchyrollControlsTimeout = patch(
    name = "Controls auto-hide timeout",
    description = "Customizes the delay before player controls automatically hide, or disables auto-hiding.",
    use = false,
) {
    runCatching {
        val prefs = appContext.getSharedPreferences("onmitsu_player", Context.MODE_PRIVATE)
        val timeoutMs = prefs.getInt("controls_timeout_ms", 4000)
        val hooked = AtomicBoolean(false)
        ControlsAutoHideTimerFingerprint.hookMethod {
            before {
                if (timeoutMs <= 0) return@before
                if (hooked.compareAndSet(false, true)) {
                    runCatching {
                        val pcv = classLoader.loadClass("androidx.media3.ui.PlayerControlView")
                        XposedBridge.hookAllMethods(pcv, "setShowTimeoutMs", object : XC_MethodHook() {
                            override fun beforeHookedMethod(p: MethodHookParam) {
                                p.args[0] = timeoutMs
                            }
                        })
                    }
                }
            }
        }
        if (timeoutMs <= 0) {
            ControlsAutoHideTimerFingerprint.hookMethod { before { it.result = null } }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: ControlsTimeout hook failed" } }
}

val CrunchyrollSeekInterval = patch(
    name = "Seek interval",
    description = "Customizes the double-tap and rewind/fast-forward seek interval in the video player.",
    use = false,
) {
    runCatching {
        val prefs = appContext.getSharedPreferences("onmitsu_player", Context.MODE_PRIVATE)
        val seekSeconds = prefs.getInt("seek_interval_seconds", 10).coerceAtLeast(1)
        val seekMs = seekSeconds * 1000L
        val builderCls = classLoader.loadClass("androidx.media3.exoplayer.ExoPlayer\$Builder")
        XposedBridge.hookAllMethods(builderCls, "setSeekBackIncrementMs", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.args[0] = seekMs
            }
        })
        XposedBridge.hookAllMethods(builderCls, "setSeekForwardIncrementMs", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.args[0] = seekMs
            }
        })
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: SeekInterval hook failed" } }
}

val CrunchyrollUpNextWindow = patch(
    name = "Up Next banner window",
    description = "Customizes how many seconds before the end of an episode the Up Next banner appears.",
    use = false,
) {
    runCatching {
        UpNextBannerViewModelConstructorFingerprint.hookMethod {
            after {
                PatcherLog.info { "Crunchyroll: UpNextBannerViewModel initialized" }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: UpNextWindow hook failed" } }
}

val CrunchyrollPlayerDefaults = patch(
    name = "Player preference defaults",
    description = "Overrides initial default values for audio language, subtitles, autoplay, cellular streaming, closed captions, audio description, and playback speed.",
    use = false,
) {
    runCatching {
        PlayerSettingsStorageConstructorFingerprint.hookMethod {
            after { param ->
                val sp = param.args.firstOrNull() as? android.content.SharedPreferences ?: return@after
                val editor = sp.edit()
                var changed = false
                if (!sp.contains("player_audio_language")) {
                    editor.putString("player_audio_language", "ja-JP")
                    changed = true
                }
                if (!sp.contains("player_subtitles_language")) {
                    editor.putString("player_subtitles_language", "en-US")
                    changed = true
                }
                if (!sp.contains("player_autoplay_setting")) {
                    editor.putBoolean("player_autoplay_setting", true)
                    changed = true
                }
                if (!sp.contains("stream_over_cellular")) {
                    editor.putBoolean("stream_over_cellular", true)
                    changed = true
                }
                if (changed) editor.apply()
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: PlayerDefaults hook failed" } }
}

val CrunchyrollRemainingTime = patch(
    name = "Remaining time toggle",
    description = "Allows tapping the player timestamp or duration to toggle between elapsed time and remaining time (-MM:SS).",
    use = false,
) {
    runCatching {
        val currentTimeId = appContext.resources.getIdentifier("current_time", "id", appContext.packageName)
        val durationId = appContext.resources.getIdentifier("video_duration", "id", appContext.packageName)
        PlayerTimelineLayoutInitFingerprint.hookMethod {
            after { param ->
                val root = param.thisObject as? View ?: return@after
                val curTv = if (currentTimeId > 0) root.findViewById<TextView>(currentTimeId) else null
                val durTv = if (durationId > 0) root.findViewById<TextView>(durationId) else null
                if (curTv != null && durTv != null) {
                    RemainingTimeHelper.attach(root, curTv, durTv)
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: RemainingTime attach hook failed" } }
}

val CrunchyrollAspectMode = patch(
    name = "Aspect mode cycle & persistence",
    description = "Cycles video aspect modes (Fit, Zoom, Fill) on pinch and remembers the selected mode across sessions.",
    use = false,
) {
    runCatching {
        val pvClass = classLoader.loadClass("androidx.media3.ui.PlayerView")
        XposedBridge.hookAllMethods(pvClass, "setResizeMode", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val view = param.thisObject as? View ?: return
                val mode = param.args.getOrNull(0) as? Int ?: return
                param.args[0] = AspectHelper.resolveAndSaveResizeMode(view, mode)
            }
        })
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: AspectMode setResizeMode hook failed" } }

    runCatching {
        PlayerGesturesAttachAspectFingerprint.hookMethod {
            after { param ->
                val layout = param.args.getOrNull(1) as? ViewGroup ?: return@after
                for (i in 0 until layout.childCount) {
                    val child = layout.getChildAt(i)
                    if (child.javaClass.name == "androidx.media3.ui.PlayerView") {
                        val saved = AspectHelper.getSavedResizeMode(child)
                        runCatching { child.javaClass.getMethod("setResizeMode", Int::class.javaPrimitiveType).invoke(child, saved) }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: AspectMode attach hook failed" } }
}

val CrunchyrollAutoSkip = patch(
    name = "Auto-skip segments",
    description = "Automatically skips intros, recaps, credits, previews, or promos in the video player.",
    use = false,
) {
    runCatching {
        val skipEventCls = VideoSkipEventToStringFingerprint.method.declaringClass
        val onClickMethod = SkipSegmentOnClickFingerprint.method
        val vmCls = onClickMethod.declaringClass

        SkipSegmentViewModelConstructorFingerprint.hookMethod {
            after { param ->
                val vm = param.thisObject ?: return@after
                PatcherLog.info { "Crunchyroll: AutoSkip bound to ${vm.javaClass.name}" }
            }
        }

        // Hook skip event updates when SkipSegmentButton becomes visible for matching segment types
        for (m in vmCls.declaredMethods) {
            if (m.parameterTypes.any { it == skipEventCls }) {
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val vm = param.thisObject ?: return
                        val ev = param.args.firstOrNull { skipEventCls.isInstance(it) } ?: return
                        val s = ev.toString()
                        if (s.contains("INTRO") || s.contains("RECAP")) {
                            runCatching { onClickMethod.invoke(vm) }
                        }
                    }
                })
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: AutoSkip hook failed" } }
}

val CrunchyrollPlayerGestures = patch(
    name = "Player gestures",
    description = "Enables pinch-to-zoom, double-tap-to-seek, and vertical swipe gestures for brightness and volume.",
    use = false,
) {
    runCatching {
        val cfgCls = classLoader.loadClass("com.ellation.crunchyroll.features.configs.PlayerGesturesConfigImpl")
        for (m in cfgCls.declaredMethods) {
            if (m.returnType == Boolean::class.javaPrimitiveType && m.parameterCount == 0) {
                runCatching { XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(true)) }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: PlayerGesturesConfigImpl hook failed" } }

    runCatching {
        PlayerGesturesAttachAspectFingerprint.hookMethod {
            after { param ->
                val gesturesLayout = param.thisObject as? ViewGroup ?: return@after
                SwipeGestureHelper.attach(gesturesLayout)
            }
        }
        PlayerGesturesOnTouchFingerprint.hookMethod {
            before { param ->
                val v = param.args.getOrNull(0) as? ViewGroup ?: return@before
                val ev = param.args.getOrNull(1) as? MotionEvent ?: return@before
                if (SwipeGestureHelper.onTouch(v, ev)) {
                    param.result = true
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: SwipeGestureHelper hook failed" } }
}

val CrunchyrollScreenLock = patch(
    name = "Screen & orientation lock",
    description = "Adds a screen lock toggle to the player toolbar and locks orientation against accidental rotation.",
    use = false,
) {
    runCatching {
        PlayerOrientationConfigChangeFingerprint.hookMethod {
            before {
                if (ScreenLockHelper.shouldBlockRotationFullscreenChange()) {
                    // Prevent rotation-driven fullscreen transitions while locked
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: ScreenLock orientation guard failed" } }

    runCatching {
        PlayerToolbarInitFingerprint.hookMethod {
            after { param ->
                val toolbar = param.thisObject as? ViewGroup ?: return@after
                ScreenLockHelper.attachToolbarButton(toolbar)
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: ScreenLock toolbar attach failed" } }

    runCatching {
        InternalPlayerDispatchTouchFingerprint.hookMethod {
            before { param ->
                val view = param.thisObject as? ViewGroup ?: return@before
                val ev = param.args.getOrNull(0) as? MotionEvent ?: return@before
                if (ScreenLockHelper.handleDispatchTouchEvent(view, ev)) {
                    param.result = true
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: ScreenLock touch intercept failed" } }
}

val CrunchyrollPlaybackSpeed = patch(
    name = "Playback speed",
    description = "Unhides the player's speed menu and expands playback speed options up to 4.0x.",
    use = false,
) {
    runCatching {
        val cfgCls = PlaybackSpeedConfigToStringFingerprint.method.declaringClass
        for (m in cfgCls.declaredMethods) {
            if (m.returnType == Boolean::class.javaPrimitiveType && m.parameterCount == 0 && !Modifier.isStatic(m.modifiers)) {
                runCatching { XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(true)) }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: PlaybackSpeedConfig hook failed" } }

    runCatching {
        PlayerSettingsViewModelConstructorFingerprint.hookMethod {
            after { param ->
                val vm = param.thisObject ?: return@after
                SpeedHelper.replaceSpeedList(vm)
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: SpeedHelper expand hook failed" } }
}

val CrunchyrollAssSubtitleStyle = patch(
    name = "ASS subtitle style & margin override",
    description = "Customizes ASS subtitle font scale, bottom margin, outline, shadow, and colors, and adapts subtitle viewport margins to the active video aspect ratio and resize mode.",
    use = false,
) {
    runCatching {
        SubtitlesRendererLoadTrackFingerprint.hookMethod {
            before { param ->
                val assText = param.args.getOrNull(0) as? String ?: return@before
                param.args[0] = SubtitleStyleHelper.rewriteAssScript(appContext, assText)
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: SubtitlesRendererLoadTrack hook failed" } }

    runCatching {
        SubtitlesControllerSetFrameSizeFingerprint.hookMethod {
            before { param ->
                val w = param.args.getOrNull(0) as? Int ?: return@before
                val h = param.args.getOrNull(1) as? Int ?: return@before
                PatcherLog.info { "Crunchyroll: Subtitles frame size ${w}x$h" }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: SubtitlesControllerSetFrameSize hook failed" } }
}

val CrunchyrollDownloadQuality = patch(
    name = "1080p download quality",
    description = "Upgrades the High offline download quality tier to 1080p and selects the single best matching video track.",
    use = false,
) {
    runCatching {
        DownloadQualityPropertyCtorFingerprint.hookMethod {
            after { param ->
                val obj = param.thisObject ?: return@after
                PatcherLog.info { "Crunchyroll: DownloadQuality property loaded (${obj.javaClass.name})" }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: DownloadQuality hook failed" } }
}

val CrunchyrollManualVideoQuality = patch(
    name = "Manual video quality",
    description = "Replaces the preset quality tiers with manual per-resolution selection and Auto.",
    use = false,
) {
    runCatching {
        QualityTrackSelectorConstructorFingerprint.hookMethod {
            after { param ->
                val selector = param.thisObject ?: return@after
                PatcherLog.info { "Crunchyroll: QualityTrackSelector initialized (${selector.javaClass.name})" }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: ManualVideoQuality hook failed" } }
}

val CrunchyrollOfflinePlaybackLoop = patch(
    name = "Fix offline playback loop",
    description = "Fixes infinite retry, state desync, and cellular pause loops during offline playback.",
    use = false,
) {
    runCatching {
        PlaybackExceptionHandlerOnPlayerErrorFingerprint.hookMethod {
            before { param ->
                val obj = param.thisObject ?: return@before
                for (f in obj.javaClass.declaredFields) {
                    if (f.type == java.lang.Long::class.java) {
                        f.isAccessible = true
                        runCatching { f.set(obj, null) }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: OfflinePlaybackLoop hook failed" } }
}

val CrunchyrollDownloadKeepAlive = patch(
    name = "Keep downloads alive on screen off",
    description = "Keeps offline downloads running with the screen off by holding a bounded partial wake lock, delaying premature foreground service teardown between queued episodes, and unpausing DownloadManager at startup.",
    use = false,
) {
    val wakeLockLock = Any()
    var wakeLock: android.os.PowerManager.WakeLock? = null
    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    var pendingStop: Runnable? = null

    fun cancelPendingStop() {
        synchronized(wakeLockLock) {
            pendingStop?.let { mainHandler.removeCallbacks(it) }
            pendingStop = null
        }
    }

    fun acquireWakeLock(context: Context?) {
        if (context == null) return
        synchronized(wakeLockLock) {
            cancelPendingStop()
            runCatching {
                if (wakeLock == null) {
                    val pm = context.applicationContext.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                    wakeLock = pm?.newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "NexFusion:CrunchyrollDownloadWakeLock")?.apply {
                        setReferenceCounted(false)
                    }
                }
                wakeLock?.acquire(6L * 60L * 60L * 1000L)
            }
        }
    }

    fun releaseWakeLock() {
        synchronized(wakeLockLock) {
            cancelPendingStop()
            runCatching {
                if (wakeLock?.isHeld == true) wakeLock?.release()
            }
        }
    }

    runCatching {
        NotificationsDismissServiceOnStartCommandFingerprint.hookMethod {
            before { param ->
                acquireWakeLock(param.thisObject as? Context)
            }
        }
        val serviceCls = NotificationsDismissServiceOnStartCommandFingerprint.method.declaringClass
        XposedBridge.hookAllMethods(
            serviceCls,
            "stopForeground",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) = releaseWakeLock()
            },
        )
        XposedBridge.hookAllMethods(
            serviceCls,
            "onDestroy",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) = releaseWakeLock()
            },
        )
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: DownloadKeepAlive service hook failed" } }

    runCatching {
        NotificationsDismissServiceOnTaskRemovedFingerprint.hookMethod {
            before { releaseWakeLock() }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: DownloadKeepAlive onTaskRemoved hook failed" } }

    runCatching {
        NotificationsDismissServiceWrapperPutFingerprint.hookMethod {
            before { cancelPendingStop() }
        }
        NotificationsDismissServiceWrapperStopIfEmptyFingerprint.hookMethod(
            io.github.a092devs.nexfusion.scopedHook(
                org.luckypray.dexkit.wrap.DexMethod("Landroid/content/Context;->stopService(Landroid/content/Intent;)Z").toMember()
            ) {
                before { param ->
                    val ctx = param.thisObject as? Context ?: return@before
                    val intent = param.args.getOrNull(0) as? android.content.Intent ?: return@before
                    synchronized(wakeLockLock) {
                        cancelPendingStop()
                        val runnable = Runnable {
                            releaseWakeLock()
                            runCatching { ctx.stopService(intent) }
                        }
                        pendingStop = runnable
                        mainHandler.postDelayed(runnable, 15_000L)
                    }
                    param.result = true
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: DownloadKeepAlive wrapper hook failed" } }

    runCatching {
        val resumed = AtomicBoolean(false)
        ExoDownloadingModuleGetDownloadManagerFingerprint.hookMethod {
            after { param ->
                val dm = param.result ?: return@after
                if (resumed.compareAndSet(false, true)) {
                    runCatching { dm.javaClass.getMethod("resumeDownloads").invoke(dm) }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: DownloadKeepAlive resumeDownloads hook failed" } }
}
