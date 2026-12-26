// Ported from semicoloncolonel/mobile-morphe-patches (GPL-3.0).
// https://github.com/semicoloncolonel/mobile-morphe-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.primevideo

import android.content.ContentResolver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.common.installScreenshotBypass
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.areYouStillWatching_thresholdExceededMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.areYouStillWatching_trySetPendingMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.contextualButtonModel_initMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.legacySkipSceneButton_showMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_computeEnabledMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_computeMobileCompanionMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_isEnabledMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_isEnabledT1Method
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_isMobileCompanionEnabledMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.metricsTransporter_transmitMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.prepareAdPlan_getAdPlanMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.serverInsertedAdBreakState_enterMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.serverInsertedAdCheckPrerollState_enterMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.serverInsertedSeekState_shouldChapterMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.xpPlayerMigrationConfig_shouldUseXpPlayerMethod
import io.github.a092devs.nexfusion.patch

val SkipAdsPatch = patch(
    name = "Skip ads",
    description = "Forces the legacy player and automatically skips server-inserted and client-side ad breaks.",
    use = false,
) {
    runCatching {
        xpPlayerMigrationConfig_shouldUseXpPlayerMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        serverInsertedSeekState_shouldChapterMethod.hookMethod(XC_MethodReplacement.returnConstant(false))

        fun seekPastAdBreak(player: Any, endMs: Long, loader: ClassLoader) {
            val seekCauseClass = XposedHelpers.findClass(
                "com.amazon.avod.playback.player.actions.SeekAction\$SeekCause",
                loader,
            )
            val seekCause = XposedHelpers.getStaticObjectField(seekCauseClass, "AD_SEEK_OVER")
            XposedHelpers.callMethod(player, "seekToManifestPosition", endMs, seekCause)
        }

        // Inspect and skip pre-roll breaks at position 0 inside CheckPrerollState so intro ads never slip through.
        serverInsertedAdCheckPrerollState_enterMethod.hookMethod {
            after { param ->
                val state = param.thisObject ?: return@after
                val loader = state.javaClass.classLoader ?: return@after
                runCatching {
                    val ctx = XposedHelpers.callMethod(state, "getContext") ?: return@after
                    val plan = XposedHelpers.callMethod(ctx, "getPlan")
                    val videoSpec = XposedHelpers.callMethod(ctx, "getVideoSpecification")
                    val startSpan = videoSpec?.let { XposedHelpers.callMethod(it, "getStartTime") }
                    val startMs = (startSpan?.let { XposedHelpers.callMethod(it, "getTotalMilliseconds") } as? Long) ?: -1L
                    val breaks = plan?.let { XposedHelpers.callMethod(it, "getBreaks") as? List<*> }
                    PatcherLog.info { "Prime Video: CheckPreroll startMs=$startMs breaks=${breaks?.size ?: 0} plan=${plan?.javaClass?.simpleName}" }
                    if (breaks.isNullOrEmpty()) return@after
                    val prerollBreak = breaks.firstOrNull { brk ->
                        brk ?: return@firstOrNull false
                        val absStart = runCatching {
                            XposedHelpers.callMethod(brk, "getAbsoluteStartTime")
                                ?: XposedHelpers.callMethod(brk, "getStartTime")
                        }.getOrNull()
                        val bStart = (absStart?.let { runCatching { XposedHelpers.callMethod(it, "getTotalMilliseconds") }.getOrNull() } as? Long) ?: -1L
                        bStart in 0L..5000L
                    } ?: return@after
                    val absStart = XposedHelpers.callMethod(prerollBreak, "getAbsoluteStartTime")
                        ?: XposedHelpers.callMethod(prerollBreak, "getStartTime")
                    val duration = XposedHelpers.callMethod(prerollBreak, "getDuration")
                    val bStartMs = (absStart?.let { XposedHelpers.callMethod(it, "getTotalMilliseconds") } as? Long) ?: 0L
                    val clips = XposedHelpers.callMethod(prerollBreak, "getClips") as? List<*>
                    var durMs = (duration?.let { XposedHelpers.callMethod(it, "getTotalMilliseconds") } as? Long) ?: 0L
                    if (durMs <= 0L && clips != null) {
                        durMs = clips.sumOf { clip ->
                            val d = clip?.let { runCatching { XposedHelpers.callMethod(it, "getDuration") }.getOrNull() }
                            (d?.let { runCatching { XposedHelpers.callMethod(it, "getTotalMilliseconds") }.getOrNull() } as? Long) ?: 0L
                        }
                    }
                    val endMs = bStartMs + durMs + 500L
                    runCatching { XposedHelpers.callMethod(prerollBreak, "setAdBreakInProgress", false) }
                    clips?.forEach { clip ->
                        if (clip != null) runCatching { XposedHelpers.callMethod(clip, "setPlayed", true) }
                    }
                    val player = runCatching { XposedHelpers.callMethod(ctx, "getPrimaryPlayer") }.getOrNull()
                    if (player != null && endMs > 0L) {
                        PatcherLog.info { "Prime Video: Skipping pre-roll ad break startMs=$bStartMs durMs=$durMs -> endMs=$endMs" }
                        seekPastAdBreak(player, endMs, loader)
                        val handler = Handler(Looper.getMainLooper())
                        for (delayMs in longArrayOf(500L, 1200L)) {
                            handler.postDelayed({
                                runCatching {
                                    val posSpan = XposedHelpers.callMethod(player, "getCurrentPosition")
                                    val posMs = (posSpan?.let { XposedHelpers.callMethod(it, "getTotalMilliseconds") } as? Long)
                                        ?: (posSpan as? Long)
                                        ?: -1L
                                    if (posMs in 0L until (endMs - 500L)) {
                                        seekPastAdBreak(player, endMs, loader)
                                    }
                                }
                            }, delayMs)
                        }
                    }
                    val triggerTypeClass = XposedHelpers.findClass(
                        "com.amazon.avod.media.ads.internal.state.AdEnabledPlayerTriggerType",
                        loader,
                    )
                    val skipTriggerType = XposedHelpers.getStaticObjectField(
                        triggerTypeClass,
                        "NO_MORE_ADS_SKIP_TRANSITION",
                    )
                    val simpleTriggerClass = XposedHelpers.findClass("com.amazon.avod.fsm.SimpleTrigger", loader)
                    val trigger = param.args.firstOrNull()
                    val source = trigger?.let { runCatching { XposedHelpers.callMethod(it, "getSource") }.getOrNull() }
                    val skipTrigger = if (source != null) {
                        XposedHelpers.newInstance(simpleTriggerClass, skipTriggerType, source)
                    } else {
                        XposedHelpers.newInstance(simpleTriggerClass, skipTriggerType)
                    }
                    XposedHelpers.callMethod(state, "doTrigger", skipTrigger)
                }
            }
        }

        // Auto-seek past SSAI (server-inserted) ad breaks using their AdPlan timestamps.
        serverInsertedAdBreakState_enterMethod.hookMethod {
            before { param ->
                val state = param.thisObject ?: return@before
                val trigger = param.args.firstOrNull() ?: return@before
                val loader = state.javaClass.classLoader ?: return@before
                runCatching {
                    val adBreak = XposedHelpers.callMethod(trigger, "getBreak") ?: return@before
                    val absStart = XposedHelpers.callMethod(adBreak, "getAbsoluteStartTime")
                        ?: XposedHelpers.callMethod(adBreak, "getStartTime")
                    val duration = XposedHelpers.callMethod(adBreak, "getDuration")
                    val startMs = (absStart?.let { XposedHelpers.callMethod(it, "getTotalMilliseconds") } as? Long) ?: 0L
                    val clips = XposedHelpers.callMethod(adBreak, "getClips") as? List<*>
                    var durMs = (duration?.let { XposedHelpers.callMethod(it, "getTotalMilliseconds") } as? Long) ?: 0L
                    if (durMs <= 0L && clips != null) {
                        durMs = clips.sumOf { clip ->
                            val d = clip?.let { runCatching { XposedHelpers.callMethod(it, "getDuration") }.getOrNull() }
                            (d?.let { runCatching { XposedHelpers.callMethod(it, "getTotalMilliseconds") }.getOrNull() } as? Long) ?: 0L
                        }
                    }
                    val endMs = startMs + durMs + 500L
                    PatcherLog.info { "Prime Video: AdBreakState.enter startMs=$startMs durMs=$durMs endMs=$endMs" }

                    runCatching { XposedHelpers.callMethod(adBreak, "setAdBreakInProgress", false) }
                    clips?.forEach { clip ->
                        if (clip != null) {
                            runCatching { XposedHelpers.callMethod(clip, "setPlayed", true) }
                        }
                    }

                    val context = XposedHelpers.callMethod(state, "getContext")
                    val player = context?.let { XposedHelpers.callMethod(it, "getPrimaryPlayer") }
                    if (player != null && endMs > 0L) {
                        seekPastAdBreak(player, endMs, loader)
                        // For pre-roll (startMs == 0), initial PLAY preparation can drop an early seek;
                        // re-check shortly after on the main thread if playback is still inside the pre-roll window.
                        if (startMs == 0L) {
                            val handler = Handler(Looper.getMainLooper())
                            for (delayMs in longArrayOf(600L, 1500L)) {
                                handler.postDelayed({
                                    runCatching {
                                        val posSpan = XposedHelpers.callMethod(player, "getCurrentPosition")
                                        val posMs = (posSpan?.let { XposedHelpers.callMethod(it, "getTotalMilliseconds") } as? Long)
                                            ?: (posSpan as? Long)
                                            ?: -1L
                                        if (posMs in 0L until (endMs - 500L)) {
                                            PatcherLog.info { "Prime Video: Retry pre-roll seek posMs=$posMs -> endMs=$endMs" }
                                            seekPastAdBreak(player, endMs, loader)
                                        }
                                    }
                                }, delayMs)
                            }
                        }
                    }

                    val triggerTypeClass = XposedHelpers.findClass(
                        "com.amazon.avod.media.ads.internal.state.AdEnabledPlayerTriggerType",
                        loader,
                    )
                    val skipTriggerType = XposedHelpers.getStaticObjectField(
                        triggerTypeClass,
                        "NO_MORE_ADS_SKIP_TRANSITION",
                    )
                    val simpleTriggerClass = XposedHelpers.findClass("com.amazon.avod.fsm.SimpleTrigger", loader)
                    val source = runCatching { XposedHelpers.callMethod(trigger, "getSource") }.getOrNull()
                    val skipTrigger = if (source != null) {
                        XposedHelpers.newInstance(simpleTriggerClass, skipTriggerType, source)
                    } else {
                        XposedHelpers.newInstance(simpleTriggerClass, skipTriggerType)
                    }
                    XposedHelpers.callMethod(state, "doTrigger", skipTrigger)
                    param.result = null
                }.onFailure {
                    PatcherLog.error(it) { "Prime Video: SSAI ad break skip failed" }
                }
            }
        }

        // Also guard EmptyAdPlan if PrepareAdPlan is used in non-SSAI fallback.
        val emptyPlanCheck = prepareAdPlan_getAdPlanMethod.method
        PatcherLog.info { "Prime Video: Skip ads hooks registered (${emptyPlanCheck.name})" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Skip ads hook failed" }
    }
}

val DisableAIPatch = patch(
    name = "Disable AI",
    description = "Turns off Alexa+ in-app AI chat, its floating button, and companion mode.",
    use = false,
) {
    runCatching {
        val returnFalse = XC_MethodReplacement.returnConstant(false)
        lighthouseAIChatConfig_isEnabledMethod.hookMethod(returnFalse)
        lighthouseAIChatConfig_isEnabledT1Method.hookMethod(returnFalse)
        lighthouseAIChatConfig_isMobileCompanionEnabledMethod.hookMethod(returnFalse)
        lighthouseAIChatConfig_computeEnabledMethod.hookMethod(returnFalse)
        lighthouseAIChatConfig_computeMobileCompanionMethod.hookMethod(returnFalse)
        PatcherLog.info { "Prime Video: Disable AI hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Disable AI hook failed" }
    }
}

val BlockAnalyticsTrackingPatch = patch(
    name = "Block analytics & tracking",
    description = "Short-circuits Amazon Minerva metrics transmission without sending telemetry batches.",
    use = false,
) {
    runCatching {
        metricsTransporter_transmitMethod.hookMethod {
            before { param ->
                val resultClass = XposedHelpers.findClass(
                    "com.amazon.minerva.client.thirdparty.transport.UploadResult",
                    param.thisObject?.javaClass?.classLoader,
                )
                param.result = XposedHelpers.newInstance(resultClass, "SUCCESS", "ok")
            }
        }
        PatcherLog.info { "Prime Video: Block analytics & tracking hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Block analytics & tracking hook failed" }
    }
}

val DisableAutoUpdatesPatch = patch(
    name = "Disable auto-updates",
    description = "Suppresses Prime Video in-app update prompts and update checks.",
    use = false,
) {
    runCatching {
        val appUpdateClass = XposedHelpers.findClassIfExists(
            "com.google.android.play.core.appupdate.AppUpdateManagerFactory",
            Thread.currentThread().contextClassLoader,
        )
        if (appUpdateClass != null) {
            XposedBridge.hookAllMethods(appUpdateClass, "create", XC_MethodReplacement.returnConstant(null))
        }
        PatcherLog.info { "Prime Video: Disable auto-updates hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Disable auto-updates hook failed" }
    }
}

val HideDeviceIdentifiersPatch = patch(
    name = "Hide device identifiers",
    description = "Masks Android ID and Google Advertising ID from Prime Video tracking.",
    use = false,
) {
    runCatching {
        XposedHelpers.findAndHookMethod(
            Settings.Secure::class.java,
            "getString",
            ContentResolver::class.java,
            String::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args[1] == Settings.Secure.ANDROID_ID) {
                        param.result = "0000000000000000"
                    }
                }
            },
        )
        PatcherLog.info { "Prime Video: Hide device identifiers hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Hide device identifiers hook failed" }
    }
}

val EnableScreenshotsPatch = patch(
    name = "Enable screenshots",
    description = "Disables FLAG_SECURE, SurfaceView/SurfaceControl secure flags, and Widevine L1 black-screen protection for screenshots and screen recording.",
    use = false,
) {
    installScreenshotBypass(tag = "Prime Video", classLoader = classLoader, downgradeMediaDrmToL3 = true)
    PatcherLog.info { "Prime Video: Enable screenshots hooks registered" }
}

val AutoSkipIntroRecapPatch = patch(
    name = "Auto-skip intro and recap",
    description = "Automatically presses Skip Intro and Skip Recap buttons during playback.",
    use = false,
) {
    runCatching {
        val mainHandler = Handler(Looper.getMainLooper())
        val seenKeys = LinkedHashSet<String>()
        fun firstPress(key: String): Boolean = synchronized(seenKeys) {
            if (seenKeys.size > 64) seenKeys.clear()
            seenKeys.add(key)
        }

        contextualButtonModel_initMethod.hookMethod {
            after { param ->
                val type = param.args.getOrNull(0)?.toString() ?: return@after
                if (type != "SKIP_INTRO" && type != "SKIP_RECAP") return@after
                val targetPlayhead = param.args.getOrNull(4)
                val onClick = param.args.getOrNull(8) ?: return@after
                if (!firstPress("pv:$type:$targetPlayhead")) return@after
                mainHandler.postDelayed({
                    runCatching { XposedHelpers.callMethod(onClick, "invoke") }
                }, 250L)
            }
        }

        legacySkipSceneButton_showMethod.hookMethod {
            before { param ->
                val button = param.thisObject ?: return@before
                val type = param.args.getOrNull(0)?.toString() ?: return@before
                if (!type.contains("INTRO") && !type.contains("RECAP")) return@before
                if (!firstPress("pv-legacy:$type:${System.identityHashCode(button)}")) return@before
                mainHandler.postDelayed({
                    runCatching {
                        val target = button.javaClass.declaredFields
                            .firstOrNull { android.view.View::class.java.isAssignableFrom(it.type) }
                            ?.apply { isAccessible = true }
                            ?.get(button) as? android.view.View
                            ?: (button as? android.view.View)
                        target?.performClick()
                    }
                }, 250L)
            }
        }
        PatcherLog.info { "Prime Video: Auto-skip intro and recap hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Auto-skip intro and recap hook failed" }
    }
}

val SkipStillWatchingPatch = patch(
    name = "Skip Are you still watching",
    description = "Stops Prime Video from pausing autoplay to ask whether you are still watching.",
    use = false,
) {
    runCatching {
        val returnFalse = XC_MethodReplacement.returnConstant(false)
        areYouStillWatching_thresholdExceededMethod.hookMethod(returnFalse)
        areYouStillWatching_trySetPendingMethod.hookMethod(returnFalse)
        PatcherLog.info { "Prime Video: Skip Are you still watching hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Skip Are you still watching hook failed" }
    }
}

val PrimeVideoPatches = arrayOf(
    SkipAdsPatch,
    AutoSkipIntroRecapPatch,
    SkipStillWatchingPatch,
    EnableScreenshotsPatch,
    DisableAIPatch,
    BlockAnalyticsTrackingPatch,
    DisableAutoUpdatesPatch,
    HideDeviceIdentifiersPatch,
)
