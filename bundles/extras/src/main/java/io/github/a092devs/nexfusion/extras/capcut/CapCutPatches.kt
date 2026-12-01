package io.github.a092devs.nexfusion.extras.capcut

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_billingClientImpl_isReadyMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_billingClientImpl_startConnectionMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_editConfig_kMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_godzillaHookedTag_aMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_jniToast_showApkErrorMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_payVipImpl_isVipMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_subscribeCloudImpl_isVipMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_subscribeImpl_isVipMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_userDetailInfo_getFlagMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_userDetailInfo_isVipUserMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_userVipInfo_getFlagMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_userVipInfo_isVipUserMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_vipUserServiceImpl_isVipMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_watermark_A2Method
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_watermark_C4Method
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_watermark_D4Method
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_watermark_P0Method
import io.github.a092devs.nexfusion.patch

val UnlockPremiumPatch = patch(
    name = "Unlock Premium",
    description = "Unlocks CapCut VIP/Pro subscription gates across editor and cloud services.",
    use = false,
) {
    runCatching {
        val returnTrue = XC_MethodReplacement.returnConstant(true)
        capcut_subscribeImpl_isVipMethod.hookMethod(returnTrue)
        capcut_payVipImpl_isVipMethod.hookMethod(returnTrue)
        capcut_userVipInfo_isVipUserMethod.hookMethod(returnTrue)
        capcut_userVipInfo_getFlagMethod.hookMethod(returnTrue)
        capcut_userDetailInfo_isVipUserMethod.hookMethod(returnTrue)
        capcut_userDetailInfo_getFlagMethod.hookMethod(returnTrue)
        capcut_vipUserServiceImpl_isVipMethod.hookMethod(returnTrue)
        capcut_subscribeCloudImpl_isVipMethod.hookMethod(returnTrue)
        PatcherLog.info { "CapCut: Unlock Premium hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "CapCut: Unlock Premium hook failed" }
    }
}

val RemoveWatermarkPatch = patch(
    name = "Remove Watermark",
    description = "Allows CapCut export without watermark or default outro.",
    use = false,
) {
    runCatching {
        val returnTrue = XC_MethodReplacement.returnConstant(true)
        capcut_watermark_C4Method.hookMethod(returnTrue)
        capcut_watermark_P0Method.hookMethod(returnTrue)
        capcut_watermark_D4Method.hookMethod(returnTrue)
        capcut_watermark_A2Method.hookMethod(returnTrue)
        capcut_editConfig_kMethod.hookMethod(returnTrue)
        PatcherLog.info { "CapCut: Remove Watermark hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "CapCut: Remove Watermark hook failed" }
    }
}

val BypassSignatureCheckPatch = patch(
    name = "Bypass Signature Check",
    description = "Disables CapCut Godzilla hook detection and APK error toast.",
    use = false,
) {
    runCatching {
        capcut_godzillaHookedTag_aMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        capcut_jniToast_showApkErrorMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        PatcherLog.info { "CapCut: Bypass Signature Check hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "CapCut: Bypass Signature Check hook failed" }
    }
}

val NeutralizePlayBillingPatch = patch(
    name = "Neutralize Play Billing",
    description = "Prevents CapCut from connecting to Google Play Billing.",
    use = false,
) {
    runCatching {
        capcut_billingClientImpl_startConnectionMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        capcut_billingClientImpl_isReadyMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        PatcherLog.info { "CapCut: Neutralize Play Billing hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "CapCut: Neutralize Play Billing hook failed" }
    }
}

val BlockTelemetryTrackersPatch = patch(
    name = "Block Telemetry & Trackers",
    description = "Disables CapCut AppLog, Firebase Analytics, and Crashlytics telemetry.",
    use = false,
) {
    runCatching {
        val cl = Thread.currentThread().contextClassLoader
        val returnNull = XC_MethodReplacement.returnConstant(null)
        listOf(
            "com.bytedance.applog.AppLog" to "onEventV3",
            "com.google.firebase.analytics.FirebaseAnalytics" to "logEvent",
            "com.google.firebase.crashlytics.FirebaseCrashlytics" to "recordException",
        ).forEach { (clsName, method) ->
            XposedHelpers.findClassIfExists(clsName, cl)?.let { cls ->
                XposedBridge.hookAllMethods(cls, method, returnNull)
            }
        }
        PatcherLog.info { "CapCut: Block Telemetry & Trackers hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "CapCut: Block Telemetry & Trackers hook failed" }
    }
}

val CapCutPatches = arrayOf(
    UnlockPremiumPatch,
    RemoveWatermarkPatch,
    BypassSignatureCheckPatch,
    NeutralizePlayBillingPatch,
    BlockTelemetryTrackersPatch,
)
