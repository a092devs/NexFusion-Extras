package io.github.a092devs.nexfusion.extras.capcut

import android.app.Activity
import android.app.Application
import android.content.Context
import android.net.Uri
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_billingClientImpl_isReadyMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_billingClientImpl_startConnectionMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_businessManager_AMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_businessManager_BMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_businessManager_TMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_businessManager_vMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_businessManager_xMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_businessManager_yMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_chromium_checkIsVpnOnMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_crackingDialogRenderMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_crackingVerdictPersistMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_cutSamePurchase_O6Method
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_cutSamePurchase_Q6Method
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_cutSamePurchase_R6Method
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_cutSamePurchase_T6Method
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_cutSamePurchase_U6Method
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_deviceUtils_isWifiProxyMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_editConfig_kMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_geoBlock_getCertBlocksMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_geoBlock_getDockBlocksMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_geoBlock_getEntranceBlocksMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_geoBlock_getPageBlocksMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_geoBlock_getSchemeBlocksMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_godzillaHookedTag_aMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_googleBillingService_isSupportGooglePayMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_googleIapExternalServiceProvider_isSupportGooglePayMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_injectSignatureBlMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_jniToast_showApkErrorMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_networkUtils_gMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_payVipImpl_isVipMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_pglSignatureCheckMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_pglSignatureValidateMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_subscribeCloudImpl_isVipMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_subscribeImpl_isVipMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_ultraHd_cMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_ultraHd_dMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_ultraHd_eMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_ultraHd_jMethod
import io.github.a092devs.nexfusion.extras.capcut.fingerprints.capcut_ultraHd_pMethod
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
import java.util.UUID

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
        capcut_businessManager_BMethod,
        capcut_businessManager_yMethod,
        capcut_businessManager_xMethod,
        capcut_businessManager_vMethod,
        capcut_businessManager_AMethod,
        capcut_businessManager_TMethod,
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
    description = "Disables CapCut Godzilla hook detection, signature checks, cracking dialogs, and APK error toast.",
    use = false,
) {
    hookEachSafely("GodzillaHook", XC_MethodReplacement.returnConstant(false), capcut_godzillaHookedTag_aMethod)
    hookEachSafely("PglSigCheck", XC_MethodReplacement.returnConstant(true), capcut_pglSignatureCheckMethod)
    hookEachSafely(
        "SignatureNoOp",
        XC_MethodReplacement.returnConstant(null),
        capcut_jniToast_showApkErrorMethod,
        capcut_pglSignatureValidateMethod,
        capcut_crackingVerdictPersistMethod,
        capcut_crackingDialogRenderMethod,
        capcut_injectSignatureBlMethod,
    )
}

val NeutralizePlayBillingPatch = patch(
    name = "Neutralize Play Billing",
    description = "Prevents CapCut from connecting to Google Play Billing.",
    use = false,
) {
    hookEachSafely("BillingStart", XC_MethodReplacement.returnConstant(null), capcut_billingClientImpl_startConnectionMethod)
    hookEachSafely("BillingReady", XC_MethodReplacement.returnConstant(false), capcut_billingClientImpl_isReadyMethod)
    hookEachSafely(
        "GooglePayDisabled",
        XC_MethodReplacement.returnConstant(false),
        capcut_googleBillingService_isSupportGooglePayMethod,
        capcut_googleIapExternalServiceProvider_isSupportGooglePayMethod,
    )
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

val UnlockUltraHdExportPatch = patch(
    name = "Unlock Ultra HD Export",
    description = "Forces CapCut Ultra HD / high-resolution export gates to unlocked so 4K export options stay available.",
    use = false,
) {
    hookEachSafely(
        "Unlock Ultra HD Export",
        XC_MethodReplacement.returnConstant(true),
        capcut_ultraHd_cMethod,
        capcut_ultraHd_dMethod,
        capcut_ultraHd_eMethod,
        capcut_ultraHd_jMethod,
        capcut_ultraHd_pMethod,
    )
}

val UnlockPremiumTemplatesPatch = patch(
    name = "Unlock Premium Templates",
    description = "Marks premium template styles as available so locked template features stay usable.",
    use = false,
) {
    hookEachSafely(
        "Premium Templates Enable",
        XC_MethodReplacement.returnConstant(true),
        capcut_cutSamePurchase_O6Method,
        capcut_cutSamePurchase_R6Method,
        capcut_cutSamePurchase_Q6Method,
    )
    hookEachSafely(
        "Premium Templates DisablePaid",
        XC_MethodReplacement.returnConstant(false),
        capcut_cutSamePurchase_T6Method,
        capcut_cutSamePurchase_U6Method,
    )
}

val BypassGeoBlockPatch = patch(
    name = "Bypass GeoBlock Region Restriction",
    description = "Forces CapCut GeoBlock config lists (cert, dock, entrance, page, scheme) to empty so region-blocked surfaces stay enabled.",
    use = false,
) {
    hookEachSafely(
        "Bypass GeoBlock",
        XC_MethodReplacement.returnConstant(emptyList<Any>()),
        capcut_geoBlock_getCertBlocksMethod,
        capcut_geoBlock_getDockBlocksMethod,
        capcut_geoBlock_getEntranceBlocksMethod,
        capcut_geoBlock_getPageBlocksMethod,
        capcut_geoBlock_getSchemeBlocksMethod,
    )
}

val BypassEffectsRegionPatch = patch(
    name = "Bypass Effects Region Restriction",
    description = "Restores effects, transitions, and templates blocked by the region check.",
    use = false,
) {
    fun getOrCreateEffectDeviceId(ctx: Context?): String {
        val appCtx = ctx ?: runCatching {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Application
        }.getOrNull()
        val prefs = appCtx?.getSharedPreferences("morphe_capcut_effects", Context.MODE_PRIVATE)
        val existing = prefs?.getString("effect_device_id", null)
        if (!existing.isNullOrEmpty()) return existing
        val generated = UUID.randomUUID().toString()
        prefs?.edit()?.putString("effect_device_id", generated)?.apply()
        return generated
    }

    runCatching {
        val builderCls = classLoader.loadClass("com.ss.android.ugc.effectmanager.EffectConfiguration\$Builder")
        XposedBridge.hookAllMethods(builderCls, "platform", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (param.args.isNotEmpty()) param.args[0] = "windows"
            }
        })
        XposedBridge.hookAllMethods(builderCls, "deviceId", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (param.args.isNotEmpty()) {
                    val ctx = runCatching { XposedHelpers.getObjectField(param.thisObject, "context") as? Context }.getOrNull()
                    param.args[0] = getOrCreateEffectDeviceId(ctx)
                }
            }
        })
    }.onFailure { PatcherLog.info(it) { "CapCut: EffectConfiguration\$Builder hook skipped" } }

    runCatching {
        val cfgCls = classLoader.loadClass("com.ss.android.ugc.effectmanager.EffectConfiguration")
        XposedBridge.hookAllMethods(cfgCls, "setDeviceId", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (param.args.isNotEmpty()) {
                    param.args[0] = getOrCreateEffectDeviceId(null)
                }
            }
        })
    }.onFailure { PatcherLog.info(it) { "CapCut: EffectConfiguration hook skipped" } }
}

val BypassUnsafeModalPatch = patch(
    name = "Skip Unsafe-Package Warning",
    description = "Redirects the unsafe-package warning to the template portal instead of blocking the app.",
    use = false,
) {
    val redirectHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            val activity = param.thisObject as? Activity ?: return
            val intent = activity.intent ?: return
            val dataStr = intent.data?.toString() ?: return
            if (dataStr.contains("unsafe_pkg_modal")) {
                intent.data = Uri.parse("capcut://lynxview?channel=image_lynx_template_portal&bundle=template.js")
            }
        }
    }
    listOf(
        "com.vega.launcher.precondition.DeeplinkActivity",
        "com.vega.main.LynxActivity",
    ).forEach { clsName ->
        runCatching {
            val cls = classLoader.loadClass(clsName)
            XposedBridge.hookAllMethods(cls, "onCreate", redirectHook)
        }.onFailure { PatcherLog.info(it) { "CapCut: Skip Unsafe-Package hook skipped for $clsName" } }
    }
}

val VpnProxyCompatibilityPatch = patch(
    name = "VPN & Proxy Compatibility",
    description = "Keeps region-restricted effects and tools working when the device connects through a VPN or an HTTP proxy.",
    use = false,
) {
    hookEachSafely(
        "VPN & Proxy Compatibility",
        XC_MethodReplacement.returnConstant(false),
        capcut_networkUtils_gMethod,
        capcut_deviceUtils_isWifiProxyMethod,
        capcut_chromium_checkIsVpnOnMethod,
    )
}

val CapCutPatches = arrayOf(
    UnlockPremiumPatch,
    RemoveWatermarkPatch,
    BypassSignatureCheckPatch,
    NeutralizePlayBillingPatch,
    BlockTelemetryTrackersPatch,
    UnlockUltraHdExportPatch,
    UnlockPremiumTemplatesPatch,
    BypassEffectsRegionPatch,
    BypassGeoBlockPatch,
    BypassUnsafeModalPatch,
    VpnProxyCompatibilityPatch,
)
