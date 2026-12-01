package io.github.a092devs.nexfusion.extras.truecaller

import android.view.View
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_adsAllowedMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_adsV2PlacementEnabledMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_appStartTrackerEnableMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_featureAvailableMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_featureStatusIncludedMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_forcedUpdateTypeMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_interstitialAdsEnabledMethod
import io.github.a092devs.nexfusion.extras.truecaller.fingerprints.truecaller_isPremiumMethod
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
        truecaller_featureStatusIncludedMethod.hookMethod(returnTrue)
        truecaller_featureAvailableMethod.hookMethod(returnTrue)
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

val TruecallerPatches = arrayOf(
    EnablePremiumPatch,
    DisableAdsPatch,
    DisableTelemetryPatch,
    DisableUpdatePromptsPatch,
    DisableCallButtonHapticsPatch,
)
