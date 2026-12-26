// Ported from heval99/Heval-Morphe-Patches (GPL-3.0).
// https://github.com/heval99/Heval-Morphe-Patches
// Copyright (C) 2026 heval99 and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.truecaller

import android.app.Activity
import android.view.View
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_adsAllowedMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_adsV2PlacementEnabledMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_afterCallFullScreenMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_afterCallPopupMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_appStartTrackerEnableMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_bottomBarTabsMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_contactUploadListMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_featureAvailableMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_featureStatusIncludedMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_forcedUpdateTypeMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_inGracePeriodMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_interstitialAdsEnabledMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_isPremiumMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_noAdsFeatureMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_premiumExpiresMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_premiumScopeMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_premiumTierMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_productKindMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_queueSearchReportMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_reportSenderMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_shouldSendProfileViewMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_shouldShowAdsMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_typingSenderMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_updateManagerFutureMethod
import java.util.concurrent.CompletableFuture
import io.github.a092devs.nexfusion.patch

val EnablePremiumPatch = patch(
    name = "Enable Premium",
    description = "Unlocks Truecaller client-side premium features and entitlement checks.",
    use = false,
) {
    runCatching {
        val returnTrue = XC_MethodReplacement.returnConstant(true)
        truecaller_isPremiumMethod.hookMethod(returnTrue)
        truecaller_inGracePeriodMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        truecaller_premiumTierMethod.hookMethod {
            before { param ->
                val tierClass = truecaller_premiumTierMethod.method.returnType
                param.result = XposedHelpers.getStaticObjectField(tierClass, "GOLD")
            }
        }
        truecaller_premiumScopeMethod.hookMethod {
            before { param ->
                val scopeClass = truecaller_premiumScopeMethod.method.returnType
                param.result = XposedHelpers.getStaticObjectField(scopeClass, "PAID_PREMIUM")
            }
        }
        truecaller_productKindMethod.hookMethod {
            before { param ->
                val kindClass = truecaller_productKindMethod.method.returnType
                param.result = XposedHelpers.getStaticObjectField(kindClass, "SUBSCRIPTION_GOLD")
            }
        }
        truecaller_premiumExpiresMethod.hookMethod(
            XC_MethodReplacement.returnConstant(System.currentTimeMillis() + 31_536_000_000L),
        )
        truecaller_featureStatusIncludedMethod.hookMethod(returnTrue)
        runCatching {
            truecaller_bottomBarTabsMethod.hookMethod {
                after { param ->
                    val tabs = param.result as? List<*> ?: return@after
                    if (tabs.size < 3) return@after
                    val kept = tabs.filterNot { tab ->
                        val getter = tab?.javaClass?.methods?.firstOrNull { m ->
                            m.parameterCount == 0 &&
                                m.returnType.name == "com.truecaller.bottombar.BottomBarButtonType"
                        }
                        val buttonType = runCatching { getter?.invoke(tab) as? Enum<*> }.getOrNull()
                        buttonType?.name == "PREMIUM"
                    }
                    if (kept.size >= 2) {
                        param.result = kept
                    }
                }
            }
        }
        val featureHook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val featureName = (param.args.firstOrNull() as? Enum<*>)?.name
                if (featureName == "CALL_ASSISTANT" || featureName == "FAMILY_SHARING") {
                    return
                }
                param.result = true
            }
        }
        truecaller_featureAvailableMethod.hookMethod(featureHook)
        val featureClass = truecaller_featureAvailableMethod.method.declaringClass
        featureClass.declaredMethods.forEach { method ->
            if (method.returnType == Boolean::class.javaPrimitiveType) {
                val params = method.parameterTypes
                if (params.isEmpty()) {
                    XposedBridge.hookMethod(method, returnTrue)
                } else if (params.size == 1 && params[0].name == "com.truecaller.premium.data.feature.PremiumFeature") {
                    XposedBridge.hookMethod(method, featureHook)
                }
            }
        }
        PatcherLog.info { "Truecaller: Enable Premium hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Enable Premium hook failed" }
    }
}

val DisableAdsPatch = patch(
    name = "Disable ads",
    description = "Disables Truecaller banner, interstitial, and Ads V2 placements.",
    use = false,
) {
    runCatching {
        val returnFalse = XC_MethodReplacement.returnConstant(false)
        truecaller_adsAllowedMethod.hookMethod(returnFalse)
        truecaller_interstitialAdsEnabledMethod.hookMethod(returnFalse)
        truecaller_adsV2PlacementEnabledMethod.hookMethod(XC_MethodReplacement.returnConstant(java.lang.Boolean.FALSE))
        truecaller_shouldShowAdsMethod.hookMethod(XC_MethodReplacement.returnConstant(java.lang.Boolean.FALSE))
        truecaller_noAdsFeatureMethod.hookMethod(XC_MethodReplacement.returnConstant(true))
        PatcherLog.info { "Truecaller: Disable ads hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Disable ads hook failed" }
    }
}

val DisableTelemetryPatch = patch(
    name = "Disable telemetry",
    description = "Prevents Truecaller AppStartTracker telemetry initialization.",
    use = false,
) {
    runCatching {
        truecaller_appStartTrackerEnableMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        PatcherLog.info { "Truecaller: Disable telemetry hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Disable telemetry hook failed" }
    }
}

val DisableUpdatePromptsPatch = patch(
    name = "Disable update prompts",
    description = "Suppresses Truecaller Play Core and forced in-app update prompts.",
    use = false,
) {
    runCatching {
        truecaller_updateManagerFutureMethod.hookMethod(
            XC_MethodReplacement.returnConstant(CompletableFuture.completedFuture(false)),
        )
        truecaller_forcedUpdateTypeMethod.hookMethod {
            before { param ->
                val enumClass = XposedHelpers.findClass(
                    "com.truecaller.forcedupdate.UpdateType",
                    param.thisObject?.javaClass?.classLoader,
                )
                param.result = XposedHelpers.getStaticObjectField(enumClass, "NONE")
            }
        }
        PatcherLog.info { "Truecaller: Disable update prompts hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Disable update prompts hook failed" }
    }
}

val DisableCallButtonHapticsPatch = patch(
    name = "Disable call button haptics",
    description = "Disables haptic vibration feedback on Truecaller buttons.",
    use = false,
) {
    runCatching {
        XposedBridge.hookAllMethods(
            View::class.java,
            "performHapticFeedback",
            XC_MethodReplacement.returnConstant(false),
        )
        PatcherLog.info { "Truecaller: Disable call button haptics hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Disable call button haptics hook failed" }
    }
}

val HideAfterCallScreenPatch = patch(
    name = "Hide after-call screen",
    description = "Prevents Truecaller from showing the fullscreen or popup after-call screen when calls end.",
    use = false,
) {
    runCatching {
        val finishHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.finish()
            }
        }
        truecaller_afterCallFullScreenMethod.hookMethod(finishHook)
        truecaller_afterCallPopupMethod.hookMethod(finishHook)
        PatcherLog.info { "Truecaller: Hide after-call screen hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Hide after-call screen hook failed" }
    }
}

val AnonymousProfileViewingPatch = patch(
    name = "Anonymous profile viewing",
    description = "Prevents Truecaller from notifying users when you view their profile or search their number.",
    use = false,
) {
    runCatching {
        truecaller_shouldSendProfileViewMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        truecaller_queueSearchReportMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        PatcherLog.info { "Truecaller: Anonymous profile viewing hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Anonymous profile viewing hook failed" }
    }
}

val StopContactUploadPatch = patch(
    name = "Stop contact upload",
    description = "Returns an empty list before uploading phonebook contacts to Truecaller servers.",
    use = false,
) {
    runCatching {
        truecaller_contactUploadListMethod.hookMethod {
            before { param ->
                param.result = ArrayList<Any>()
            }
        }
        PatcherLog.info { "Truecaller: Stop contact upload hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Stop contact upload hook failed" }
    }
}

val HideTypingStatusPatch = patch(
    name = "Hide typing status",
    description = "Stops Truecaller chats from showing others that you are typing.",
    use = false,
) {
    runCatching {
        truecaller_typingSenderMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        PatcherLog.info { "Truecaller: Hide typing status hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Hide typing status hook failed" }
    }
}

val PrivateReadReceiptsPatch = patch(
    name = "Private read receipts",
    description = "Stops sending read receipts in Truecaller chats while still showing when others read yours.",
    use = false,
) {
    runCatching {
        truecaller_reportSenderMethod.hookMethod {
            before { param ->
                val reportType = param.args.getOrNull(0) as? Enum<*> ?: return@before
                if (reportType.name == "RECEIVED") return@before
                val sendResultClass = XposedHelpers.findClass(
                    "com.truecaller.messaging.transport.im.SendResult",
                    param.thisObject?.javaClass?.classLoader ?: classLoader,
                )
                param.result = XposedHelpers.getStaticObjectField(sendResultClass, "SUCCESS")
            }
        }
        PatcherLog.info { "Truecaller: Private read receipts hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Truecaller: Private read receipts hook failed" }
    }
}

val TruecallerPatches = arrayOf(
    EnablePremiumPatch,
    DisableAdsPatch,
    HideAfterCallScreenPatch,
    AnonymousProfileViewingPatch,
    HideTypingStatusPatch,
    PrivateReadReceiptsPatch,
    StopContactUploadPatch,
    DisableTelemetryPatch,
    DisableUpdatePromptsPatch,
    DisableCallButtonHapticsPatch,
)
