package io.github.a092devs.nexfusion.extras.adobescan

import android.app.Activity
import android.content.Intent
import android.content.res.Resources
import android.graphics.Typeface
import android.widget.TextView
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_ajoHelper_readyForEventMethod
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_authSignInActivity_onCreateMethod
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_crashlytics_recordExceptionMethod
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_dgpMau_dispatchMauMethod
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_facebookInitProvider_onCreateMethod
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_imsLoginActivity_onCreateMethod
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_inMobi_initMethod
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_inMobi_isInitializedMethod
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_splashActivity_onCreateMethod
import io.github.a092devs.nexfusion.patch

private fun hookClassMethodsSafe(className: String, methodName: String, hook: XC_MethodHook) {
    val cls = XposedHelpers.findClassIfExists(className, Thread.currentThread().contextClassLoader) ?: return
    XposedBridge.hookAllMethods(cls, methodName, hook)
}

val RemoveAdsTrackingPatch = patch(
    name = "Remove Ads and Tracking",
    description = "Disables InMobi ads, Adobe Growth/AJO telemetry, Facebook SDK auto-init, Firebase Performance, and Crashlytics.",
    use = false,
) {
    runCatching {
        val returnFalse = XC_MethodReplacement.returnConstant(false)
        val returnNull = XC_MethodReplacement.returnConstant(null)

        adobeScan_inMobi_isInitializedMethod.hookMethod(returnFalse)
        adobeScan_inMobi_initMethod.hookMethod(returnNull)
        adobeScan_crashlytics_recordExceptionMethod.hookMethod(returnNull)
        adobeScan_dgpMau_dispatchMauMethod.hookMethod(returnNull)
        adobeScan_ajoHelper_readyForEventMethod.hookMethod(returnFalse)
        adobeScan_facebookInitProvider_onCreateMethod.hookMethod(returnFalse)

        // Additional Adobe Growth / AEP / Firebase Perf / Facebook Audience Network guards
        hookClassMethodsSafe("com.adobe.dgp.DGPAEPBridge", "readyForEvent", returnFalse)
        hookClassMethodsSafe("com.adobe.dgp.DGPAEPBridge", "isExtensionRegistered", returnFalse)
        hookClassMethodsSafe("com.adobe.dgp.DGPLog\$Companion", "submitToDunamis", returnNull)
        hookClassMethodsSafe("com.adobe.dgp.DGPLog\$Companion", "sendDunamisEvent", returnNull)
        hookClassMethodsSafe("com.facebook.ads.AudienceNetworkContentProvider", "onCreate", returnFalse)
        hookClassMethodsSafe("com.google.firebase.perf.metrics.AppStartTrace", "onActivityCreated", returnNull)

        PatcherLog.info { "Adobe Scan: Remove Ads and Tracking hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Adobe Scan: Remove Ads and Tracking hook failed" }
    }
}

val RemoveAttributionPatch = patch(
    name = "Remove Attribution",
    description = "Strips Adobe Scan promotional attribution text from shared text intents.",
    use = false,
) {
    runCatching {
        adobeScan_splashActivity_onCreateMethod.hookMethod {
            after { }
        }
        XposedHelpers.findAndHookMethod(
            Intent::class.java,
            "putExtra",
            String::class.java,
            String::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val key = param.args[0] as? String ?: return
                    val value = param.args[1] as? String ?: return
                    if (key == Intent.EXTRA_TEXT && value.contains("Adobe Scan", ignoreCase = true)) {
                        param.args[1] = value
                            .replace(Regex("(?i)Created and shared using Adobe Scan\\.?\\s*"), "")
                            .trim()
                    }
                }
            },
        )
        PatcherLog.info { "Adobe Scan: Remove Attribution hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Adobe Scan: Remove Attribution hook failed" }
    }
}

val RemoveLoginPatch = patch(
    name = "Remove Login",
    description = "Closes Adobe Auth and IMS sign-in gates so Adobe Scan stays in local workspace.",
    use = false,
) {
    runCatching {
        val finishHook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                (param.thisObject as? Activity)?.finish()
            }
        }
        adobeScan_authSignInActivity_onCreateMethod.hookMethod(finishHook)
        adobeScan_imsLoginActivity_onCreateMethod.hookMethod(finishHook)
        PatcherLog.info { "Adobe Scan: Remove Login hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Adobe Scan: Remove Login hook failed" }
    }
}

val UseSystemFontPatch = patch(
    name = "Use System Font",
    description = "Overrides Adobe Clean custom fonts with the device system font.",
    use = false,
) {
    runCatching {
        XposedHelpers.findAndHookMethod(
            Resources::class.java,
            "getFont",
            Int::class.javaPrimitiveType,
            XC_MethodReplacement.returnConstant(Typeface.DEFAULT),
        )
        hookClassMethodsSafe(
            "com.adobe.creativesdk.foundation.internal.utils.CreativeSDKTextView",
            "setTypeface",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.isNotEmpty()) {
                        param.args[0] = Typeface.DEFAULT
                    }
                }
            },
        )
        XposedBridge.hookAllMethods(
            TextView::class.java,
            "setTypeface",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val tf = param.args.firstOrNull() as? Typeface
                    if (tf != null && tf != Typeface.DEFAULT && tf != Typeface.DEFAULT_BOLD) {
                        param.args[0] = Typeface.DEFAULT
                    }
                }
            },
        )
        PatcherLog.info { "Adobe Scan: Use System Font hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Adobe Scan: Use System Font hook failed" }
    }
}

val AdobeScanPatches = arrayOf(
    RemoveAdsTrackingPatch,
    RemoveAttributionPatch,
    RemoveLoginPatch,
    UseSystemFontPatch,
)
