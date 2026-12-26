// Ported from heval99/Heval-Morphe-Patches (GPL-3.0).
// https://github.com/heval99/Heval-Morphe-Patches
// Copyright (C) 2026 heval99 and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.sofascore

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.view.WindowManager
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreAdSdkStartupMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreAnalyticsEventMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreBet365SignUpLinkMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreCustomTabOpenerMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreFeedUpdateCardMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreGetForceAdsMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreGetForceHideAdsMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreGetHasServerAdsMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreInAppMessagingDataCollectionMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreLoadOrCueVideoMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreLocalInboxMessagesMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreOddsEnabledMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreOddsProvidersDisabledMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascorePerformanceMonitoringEnabledMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreProfileDataHasPremiumMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascorePromotionModalOnViewCreatedMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascorePromotionsEnabledMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreSpainGamblingWarningMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreUserAccountHasPremiumMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreWeeklyAlarmOnReceiveMethod
import io.github.a092devs.nexfusion.extras.sofascore.fingerprints.sofascoreWeeklyChallengeCheckMethod
import io.github.a092devs.nexfusion.patch

private const val EVENT_HEAD_FLAGS_CLASS = "com.sofascore.model.mvvm.model.EventHeadFlags"
private const val EVENT_ACTIVITY_CLASS = "com.sofascore.results.event.EventActivity"

val SofascoreDisableAdsPatch = patch(
    name = "Disable ads",
    description = "Disables Sofascore ads and ad SDK initialization.",
    use = true,
) {
    runCatching {
        ::sofascoreGetForceAdsMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        ::sofascoreGetForceHideAdsMethod.hookMethod(XC_MethodReplacement.returnConstant(true))
        ::sofascoreGetHasServerAdsMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        runCatching {
            ::sofascoreAdSdkStartupMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        }
        PatcherLog.info { "Sofascore: Disable ads hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Disable ads hook failed" }
    }
}

val SofascoreEnablePremiumPatch = patch(
    name = "Enable Premium",
    description = "Unlocks Sofascore client-side Premium features.",
    use = false,
) {
    runCatching {
        val returnTrue = XC_MethodReplacement.returnConstant(java.lang.Boolean.TRUE)
        ::sofascoreUserAccountHasPremiumMethod.hookMethod(returnTrue)
        ::sofascoreProfileDataHasPremiumMethod.hookMethod(returnTrue)
        PatcherLog.info { "Sofascore: Enable Premium hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Enable Premium hook failed" }
    }
}

val SofascoreHideBettingContentPatch = patch(
    name = "Hide betting content",
    description = "Hides betting odds, promotions, and betting sign-up links.",
    use = false,
) {
    runCatching {
        val returnFalse = XC_MethodReplacement.returnConstant(false)
        val returnTrue = XC_MethodReplacement.returnConstant(true)
        ::sofascoreOddsEnabledMethod.hookMethod(returnFalse)
        ::sofascorePromotionsEnabledMethod.hookMethod(returnFalse)
        ::sofascoreOddsProvidersDisabledMethod.hookMethod(returnTrue)
        runCatching {
            ::sofascoreBet365SignUpLinkMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        }
        runCatching {
            val headFlags = XposedHelpers.findClassIfExists(EVENT_HEAD_FLAGS_CLASS, classLoader)
            if (headFlags != null) {
                for (getterName in listOf(
                    "getAdditionalOdds",
                    "getAdditionalOddsComparison",
                    "getRecommendedPrematchOdds",
                )) {
                    headFlags.declaredMethods.firstOrNull {
                        it.name == getterName && it.parameterCount == 0
                    }?.let { m ->
                        XposedBridge.hookMethod(m, returnFalse)
                    }
                }
            }
        }
        PatcherLog.info { "Sofascore: Hide betting content hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Hide betting content hook failed" }
    }
}

val SofascoreHideGamblingWarningPatch = patch(
    name = "Hide gambling warning pop-up",
    description = "Skips the responsible-gambling pop-up when opening a match with odds.",
    use = false,
) {
    runCatching {
        ::sofascoreSpainGamblingWarningMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        PatcherLog.info { "Sofascore: Hide gambling warning hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Hide gambling warning hook failed" }
    }
}

val SofascoreHideAiInsightsPatch = patch(
    name = "Hide AI insights",
    description = "Hides AI-generated match insights on match pages.",
    use = false,
) {
    runCatching {
        val headFlags = XposedHelpers.findClass(EVENT_HEAD_FLAGS_CLASS, classLoader)
        val getter = headFlags.declaredMethods.firstOrNull {
            it.name == "getAiInsights" && it.parameterCount == 0
        } ?: error("EventHeadFlags.getAiInsights not found")
        XposedBridge.hookMethod(getter, XC_MethodReplacement.returnConstant(false))
        PatcherLog.info { "Sofascore: Hide AI insights hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Hide AI insights hook failed" }
    }
}

val SofascoreHidePredictionsPatch = patch(
    name = "Hide predictions and challenges",
    description = "Disables weekly challenge alarm notifications and reminder checks.",
    use = false,
) {
    runCatching {
        ::sofascoreWeeklyAlarmOnReceiveMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        ::sofascoreWeeklyChallengeCheckMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        PatcherLog.info { "Sofascore: Hide predictions hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Hide predictions hook failed" }
    }
}

val SofascoreBlockMarketingNotificationsPatch = patch(
    name = "Block promotional dialogs",
    description = "Dismisses promotional bottom sheets on match detail screens.",
    use = false,
) {
    runCatching {
        ::sofascorePromotionModalOnViewCreatedMethod.hookMethod {
            after { param ->
                val fragment = param.thisObject ?: return@after
                runCatching { XposedHelpers.callMethod(fragment, "dismissAllowingStateLoss") }
            }
        }
        PatcherLog.info { "Sofascore: Block promotional dialogs hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Block promotional dialogs hook failed" }
    }
}

val SofascoreDisableTelemetryPatch = patch(
    name = "Disable telemetry",
    description = "Blocks Sofascore analytics, Firebase In-App Messaging, and performance monitoring.",
    use = false,
) {
    runCatching {
        ::sofascoreAnalyticsEventMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        runCatching {
            ::sofascoreInAppMessagingDataCollectionMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        }
        runCatching {
            ::sofascorePerformanceMonitoringEnabledMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        }
        PatcherLog.info { "Sofascore: Disable telemetry hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Disable telemetry hook failed" }
    }
}

val SofascoreDisableUpdatePromptsPatch = patch(
    name = "Disable update prompts",
    description = "Hides the in-app update card in the feed.",
    use = false,
) {
    runCatching {
        ::sofascoreFeedUpdateCardMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        PatcherLog.info { "Sofascore: Disable update prompts hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Disable update prompts hook failed" }
    }
}

val SofascoreTurnOffVideoAutoplayPatch = patch(
    name = "Turn off video autoplay",
    description = "Cues highlight videos instead of autoplaying them.",
    use = false,
) {
    runCatching {
        ::sofascoreLoadOrCueVideoMethod.hookMethod {
            before { param ->
                if (param.args.size >= 2 && param.args[1] is Boolean) {
                    param.args[1] = false
                }
            }
        }
        PatcherLog.info { "Sofascore: Turn off video autoplay hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Turn off video autoplay hook failed" }
    }
}

val SofascoreKeepScreenOnPatch = patch(
    name = "Keep screen on during matches",
    description = "Keeps the screen awake while a match page is open.",
    use = false,
) {
    runCatching {
        val eventActivity = XposedHelpers.findClass(EVENT_ACTIVITY_CLASS, classLoader)
        XposedHelpers.findAndHookMethod(
            eventActivity,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            },
        )
        XposedHelpers.findAndHookMethod(
            eventActivity,
            "onPause",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? Activity)?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            },
        )
        PatcherLog.info { "Sofascore: Keep screen on hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Keep screen on hook failed" }
    }
}

val SofascoreOpenLinksInBrowserPatch = patch(
    name = "Open links in browser",
    description = "Opens external links in your default browser instead of the in-app browser.",
    use = false,
) {
    runCatching {
        ::sofascoreCustomTabOpenerMethod.hookMethod {
            before { param ->
                val context = param.args.getOrNull(0) as? Context ?: return@before
                val url = param.args.getOrNull(1) as? String ?: return@before
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                    if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching {
                    context.startActivity(intent)
                    param.result = null
                }
            }
        }
        PatcherLog.info { "Sofascore: Open links in browser hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Open links in browser hook failed" }
    }
}

val SofascoreHideInboxTipsPatch = patch(
    name = "Hide inbox tips",
    description = "Stops Sofascore from adding its own tips to your inbox.",
    use = false,
) {
    runCatching {
        val unit = runCatching { classLoader.loadClass("kotlin.Unit").getField("INSTANCE").get(null) }.getOrNull()
        ::sofascoreLocalInboxMessagesMethod.hookMethod(XC_MethodReplacement.returnConstant(unit))
        PatcherLog.info { "Sofascore: Hide inbox tips hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Sofascore: Hide inbox tips hook failed" }
    }
}

val SofascorePatches = arrayOf(
    SofascoreDisableAdsPatch,
    SofascoreEnablePremiumPatch,
    SofascoreHideBettingContentPatch,
    SofascoreHideGamblingWarningPatch,
    SofascoreHideAiInsightsPatch,
    SofascoreHidePredictionsPatch,
    SofascoreBlockMarketingNotificationsPatch,
    SofascoreHideInboxTipsPatch,
    SofascoreDisableTelemetryPatch,
    SofascoreDisableUpdatePromptsPatch,
    SofascoreTurnOffVideoAutoplayPatch,
    SofascoreKeepScreenOnPatch,
    SofascoreOpenLinksInBrowserPatch,
)
