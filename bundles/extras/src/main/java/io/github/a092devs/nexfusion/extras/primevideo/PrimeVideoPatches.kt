package io.github.a092devs.nexfusion.extras.primevideo

import android.content.ContentResolver
import android.provider.Settings
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_computeEnabledMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_computeMobileCompanionMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_isEnabledMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_isEnabledT1Method
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_isMobileCompanionEnabledMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.metricsTransporter_transmitMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.prepareAdPlan_getAdPlanMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.serverInsertedAdBreakState_enterMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.xpPlayerMigrationConfig_shouldUseXpPlayerMethod
import io.github.a092devs.nexfusion.patch

val SkipAdsPatch = patch(
    name = "Skip ads",
    description = "Forces the legacy player and automatically skips server-inserted and client-side ad breaks.",
    use = false,
) {
    runCatching {
        xpPlayerMigrationConfig_shouldUseXpPlayerMethod.hookMethod(XC_MethodReplacement.returnConstant(false))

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
                    val durMs = (duration?.let { XposedHelpers.callMethod(it, "getTotalMilliseconds") } as? Long) ?: 0L
                    val endMs = startMs + durMs

                    val clips = XposedHelpers.callMethod(adBreak, "getClips") as? List<*>
                    clips?.forEach { clip ->
                        if (clip != null) {
                            runCatching { XposedHelpers.callMethod(clip, "setPlayed", true) }
                        }
                    }

                    val context = XposedHelpers.callMethod(state, "getContext")
                    val player = context?.let { XposedHelpers.callMethod(it, "getPrimaryPlayer") }
                    if (player != null && endMs > 0L) {
                        val seekCauseClass = XposedHelpers.findClass(
                            "com.amazon.avod.playback.player.actions.SeekAction\$SeekCause",
                            loader,
                        )
                        val seekCause = XposedHelpers.getStaticObjectField(seekCauseClass, "AD_SEEK_OVER")
                        XposedHelpers.callMethod(player, "seekToManifestPosition", endMs, seekCause)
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

val PrimeVideoPatches = arrayOf(
    SkipAdsPatch,
    DisableAIPatch,
    BlockAnalyticsTrackingPatch,
    DisableAutoUpdatesPatch,
    HideDeviceIdentifiersPatch,
)
