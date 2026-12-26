// Ported from ihatenodejs/aidans-patches (GPL-3.0).
// https://github.com/ihatenodejs/aidans-patches
// Modified by a092devs for NexFusion Extras, December 2026.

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
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_serviceCheckMethods
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_splashActivity_onCreateMethod
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_subscriptionCheckMethods
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_tierEnumClass
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_tierGetterMethods
import io.github.a092devs.nexfusion.extras.adobescan.fingerprints.adobeScan_timerNullSafeMethods
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Modifier

private fun hookClassMethodsSafe(classLoader: ClassLoader, className: String, methodName: String, hook: XC_MethodHook) {
    val cls = XposedHelpers.findClassIfExists(className, classLoader) ?: return
    XposedBridge.hookAllMethods(cls, methodName, hook)
}

val RemoveAdsTrackingPatch = patch(
    name = "Remove Ads and Tracking",
    description = "Disables InMobi ads, Adobe Growth/AJO telemetry, Facebook SDK auto-init, Firebase Performance, and Crashlytics.",
    use = false,
) {
    val returnFalse = XC_MethodReplacement.returnConstant(false)
    val returnNull = XC_MethodReplacement.returnConstant(null)

    runCatching { adobeScan_inMobi_isInitializedMethod.hookMethod(returnFalse) }
    runCatching { adobeScan_inMobi_initMethod.hookMethod(returnNull) }
    runCatching { adobeScan_crashlytics_recordExceptionMethod.hookMethod(returnNull) }
    runCatching { adobeScan_dgpMau_dispatchMauMethod.hookMethod(returnNull) }
    runCatching { adobeScan_ajoHelper_readyForEventMethod.hookMethod(returnFalse) }
    runCatching { adobeScan_facebookInitProvider_onCreateMethod.hookMethod(returnFalse) }

    // Additional Adobe Growth / AEP / Facebook Audience Network guards (do not skip AppStartTrace.onActivityCreated to avoid Timer NPE)
    runCatching { hookClassMethodsSafe(classLoader, "com.adobe.dgp.DGPAEPBridge", "readyForEvent", returnFalse) }
    runCatching { hookClassMethodsSafe(classLoader, "com.adobe.dgp.DGPAEPBridge", "isExtensionRegistered", returnFalse) }
    runCatching { hookClassMethodsSafe(classLoader, "com.adobe.dgp.DGPLog\$Companion", "submitToDunamis", returnNull) }
    runCatching { hookClassMethodsSafe(classLoader, "com.adobe.dgp.DGPLog\$Companion", "sendDunamisEvent", returnNull) }
    runCatching { hookClassMethodsSafe(classLoader, "com.facebook.ads.AudienceNetworkContentProvider", "onCreate", returnFalse) }

    // Null-safe guard for obfuscated Firebase Performance Timer.b(Timer) to prevent startup NPE
    runCatching {
        ::adobeScan_timerNullSafeMethods.dexMethodList.forEach { method ->
            method.hookMethod {
                before { param ->
                    if (param.args.getOrNull(0) == null) {
                        param.result = 0L
                    }
                }
            }
        }
    }

    PatcherLog.info { "Adobe Scan: Remove Ads and Tracking hooks registered" }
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
            classLoader,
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

val UnlockPremiumPatch = patch(
    name = "Unlock Premium",
    description = "Unlocks Adobe Scan Premium tier, subscription checks, and PDF tool entitlements (inspired by aidans-patches).",
    use = true,
) {
    // Guard against Firebase Perf Timer NPE if present
    runCatching {
        ::adobeScan_timerNullSafeMethods.dexMethodList.forEach { method ->
            method.hookMethod {
                before { param ->
                    if (param.args.getOrNull(0) == null) {
                        param.result = 0L
                    }
                }
            }
        }
    }

    runCatching {
        val tierCls = ::adobeScan_tierEnumClass.clazz
        val scanPremiumConst = tierCls.enumConstants?.firstOrNull {
            (it as? Enum<*>)?.name == "SCAN_PREMIUM"
        }
        val hookedClasses = HashSet<Class<*>>()

        ::adobeScan_tierGetterMethods.dexMethodList.forEach { dexMethod ->
            runCatching {
                dexMethod.hookMethod {
                    after { param ->
                        if (scanPremiumConst != null) {
                            param.result = scanPremiumConst
                        }
                    }
                }
                val cls = dexMethod.toMember().declaringClass
                if (hookedClasses.add(cls)) {
                    cls.declaredMethods.forEach { m ->
                        if (!Modifier.isStatic(m.modifiers) &&
                            m.parameterCount == 0 &&
                            m.returnType == Boolean::class.javaPrimitiveType
                        ) {
                            XposedBridge.hookMethod(
                                m,
                                object : XC_MethodHook() {
                                    override fun beforeHookedMethod(param: MethodHookParam) {
                                        param.result = true
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
        PatcherLog.info { "Adobe Scan: Tier & entitlement hooks registered (${hookedClasses.size} classes)" }
    }.onFailure {
        PatcherLog.error(it) { "Adobe Scan: Tier/entitlement unlock failed" }
    }

    runCatching {
        val premiumSubNames = setOf(
            "SCAN_PREMIUM_SUBSCRIPTION",
            "ADOBE_SCAN_PLUS",
            "ACROBAT_PREMIUM_SUBSCRIPTION"
        )
        ::adobeScan_subscriptionCheckMethods.dexMethodList.forEach { dexMethod ->
            runCatching {
                dexMethod.hookMethod {
                    before { param ->
                        val arg = param.args.getOrNull(0) as? Enum<*> ?: return@before
                        if (arg.name in premiumSubNames) {
                            param.result = true
                        }
                    }
                }
            }
        }
    }.onFailure {
        PatcherLog.error(it) { "Adobe Scan: Subscription check unlock failed" }
    }

    runCatching {
        ::adobeScan_serviceCheckMethods.dexMethodList.forEach { dexMethod ->
            runCatching {
                dexMethod.hookMethod {
                    before { param ->
                        param.result = true
                    }
                }
            }
        }
    }.onFailure {
        PatcherLog.error(it) { "Adobe Scan: Service check unlock failed" }
    }
}

val AdobeScanPatches = arrayOf(
    UnlockPremiumPatch,
    RemoveAdsTrackingPatch,
    RemoveAttributionPatch,
    RemoveLoginPatch,
    UseSystemFontPatch,
)
