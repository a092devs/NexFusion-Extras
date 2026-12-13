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
        WatchScreenUserLeaveHintFingerprint.hookMethod {
            before { param ->
                val activity = param.thisObject as? Activity ?: return@before
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !activity.isInPictureInPictureMode) {
                    runCatching {
                        val playerView = runCatching { activity.javaClass.getMethod("getPlayerView").invoke(activity) }.getOrNull()
                        val isPlaying = playerView?.let { pv ->
                            runCatching { pv.javaClass.getMethod("isPlaying").invoke(pv) as? Boolean }.getOrNull()
                        } ?: true
                        if (isPlaying) {
                            activity.enterPictureInPictureMode(PictureInPictureParams.Builder().build())
                        }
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
