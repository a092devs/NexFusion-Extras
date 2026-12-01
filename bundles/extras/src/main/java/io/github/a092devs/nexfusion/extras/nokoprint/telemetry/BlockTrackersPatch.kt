package io.github.a092devs.nexfusion.extras.nokoprint.telemetry

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.patch
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.extras.nokoprint.fingerprints.*

val BlockTrackersPatch = patch(
    name = "Block Trackers",
    description = "Blocks analytics and ad tracking including Firebase, Google Analytics, TikTok, and Crashlytics.",
    use = false,
) {
    runCatching {
        firebaseAnalytics_logEventMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        appMeasurement_logEventInternalMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        nokoprintApp_v_crashlyticsReportMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        nokoprintApp_w_crashlyticsLogMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        tikTokBusinessSdk_initializeSdkMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        tikTokBusinessSdk_startTrackMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        zzez_zzL_method.hookMethod(XC_MethodReplacement.returnConstant(null))

        PatcherLog.info { "NokoPrint: Block Trackers hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "NokoPrint: Block Trackers hook failed" }
    }
}