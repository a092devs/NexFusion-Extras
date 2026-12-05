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

private fun io.github.a092devs.nexfusion.PatchExecutor.hookEachSafely(
    tag: String,
    replacement: XC_MethodReplacement,
    vararg fps: io.github.a092devs.nexfusion.morphe.Fingerprint,
) {
    var ok = 0
    for (fp in fps) {
        runCatching {
            fp.hookMethod(replacement)
            ok++
        }.onFailure {
            PatcherLog.info(it) { "CapCut: $tag fingerprint skipped (${fp.javaClass.simpleName})" }
        }
    }
    PatcherLog.info { "CapCut: $tag hooked $ok/${fps.size} targets" }
}

val UnlockPremiumPatch = patch(
    name = "Unlock Premium",
    description = "Unlocks CapCut VIP/Pro subscription gates across editor and cloud services.",
    use = false,
) {
    val returnTrue = XC_MethodReplacement.returnConstant(true)
    hookEachSafely(
        "Unlock Premium",
        returnTrue,
        capcut_subscribeImpl_isVipMethod,
        capcut_payVipImpl_isVipMethod,
        capcut_userVipInfo_isVipUserMethod,
        capcut_userVipInfo_getFlagMethod,
        capcut_userDetailInfo_isVipUserMethod,
        capcut_userDetailInfo_getFlagMethod,
        capcut_vipUserServiceImpl_isVipMethod,
        capcut_subscribeCloudImpl_isVipMethod,
    )
}

val RemoveWatermarkPatch = patch(
    name = "Remove Watermark",
    description = "Allows CapCut export without watermark or default outro.",
    use = false,
) {
    val returnTrue = XC_MethodReplacement.returnConstant(true)
    hookEachSafely(
        "Remove Watermark",
        returnTrue,
        capcut_watermark_C4Method,
        capcut_watermark_P0Method,
        capcut_watermark_D4Method,
        capcut_watermark_A2Method,
        capcut_editConfig_kMethod,
    )
    // Fallback for newer CapCut builds (e.g. 20.5.0) where WatermarkBusinessFunction methods are re-obfuscated.
    runCatching {
        val wmCls = classLoader.loadClass("com.vega.subscription.biz.function.WatermarkBusinessFunction")
        wmCls.declaredMethods
            .filter { it.returnType == java.lang.Boolean.TYPE && it.parameterTypes.size <= 1 }
            .forEach { method -> XposedBridge.hookMethod(method, returnTrue) }
    }.onFailure { PatcherLog.info(it) { "CapCut: WatermarkBusinessFunction fallback skipped" } }
}

val BypassSignatureCheckPatch = patch(
    name = "Bypass Signature Check",
    description = "Disables CapCut Godzilla hook detection and APK error toast.",
    use = false,
) {
    hookEachSafely("GodzillaHook", XC_MethodReplacement.returnConstant(false), capcut_godzillaHookedTag_aMethod)
    hookEachSafely("JniToast", XC_MethodReplacement.returnConstant(null), capcut_jniToast_showApkErrorMethod)
}

val NeutralizePlayBillingPatch = patch(
    name = "Neutralize Play Billing",
    description = "Prevents CapCut from connecting to Google Play Billing.",
    use = false,
) {
    hookEachSafely("BillingStart", XC_MethodReplacement.returnConstant(null), capcut_billingClientImpl_startConnectionMethod)
    hookEachSafely("BillingReady", XC_MethodReplacement.returnConstant(false), capcut_billingClientImpl_isReadyMethod)
    runCatching {
        val billingCls = classLoader.loadClass("com.android.billingclient.api.BillingClientImpl")
        XposedBridge.hookAllMethods(billingCls, "startConnection", XC_MethodReplacement.returnConstant(null))
        XposedBridge.hookAllMethods(billingCls, "isReady", XC_MethodReplacement.returnConstant(false))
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
