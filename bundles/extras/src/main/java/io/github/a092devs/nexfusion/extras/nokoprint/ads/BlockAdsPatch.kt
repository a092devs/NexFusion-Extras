// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.nokoprint.ads

import android.view.View
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.nokoprint.fingerprints.*
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Modifier

/**
 * Structural DexKit lookup for NokoPrint's ad manager class (formerly `com.nokoprint.m4`),
 * anchored on the unobfuscated AdMob `AdValue` / AppLovin `MaxAd` SDK callback signatures.
 */
private val structuralAdMobCallback = findMethodDirect {
    findMethod {
        matcher {
            paramTypes("java.lang.String", "com.google.android.gms.ads.AdValue")
            returnType = "void"
        }
    }.first()
}

private val structuralAppLovinCallback = findMethodDirect {
    findMethod {
        matcher {
            paramTypes("java.lang.String", "java.lang.String", "com.applovin.mediation.MaxAd")
            returnType = "void"
        }
    }.first()
}

val BlockAdsPatch = patch(
    name = "Block Ads",
    description = "Removes all banner, interstitial, and rewarded advertisements and bypasses Google Play anti-tamper exit checks.",
    use = false,
) {
    // 1. Structural discovery of NokoPrint's ad manager class via AdMob / AppLovin SDK types.
    val adManagerClasses = linkedSetOf<Class<*>>()
    runCatching {
        ::structuralAdMobCallback.method.let { m ->
            adManagerClasses += m.declaringClass
            XposedBridge.hookMethod(m, XC_MethodReplacement.DO_NOTHING)
        }
    }.onFailure { PatcherLog.info(it) { "NokoPrint: structural AdMob callback skipped" } }

    runCatching {
        ::structuralAppLovinCallback.method.let { m ->
            adManagerClasses += m.declaringClass
            XposedBridge.hookMethod(m, XC_MethodReplacement.DO_NOTHING)
        }
    }.onFailure { PatcherLog.info(it) { "NokoPrint: structural AppLovin callback skipped" } }

    for (mgrClass in adManagerClasses) {
        // Hook (boolean): boolean ("isNoAds") and (): boolean ("initMobileAds" / "initAppLovinSdk")
        for (m in mgrClass.declaredMethods) {
            if (Modifier.isStatic(m.modifiers)) continue
            runCatching {
                when {
                    m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType)) ->
                        XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(true))
                    m.returnType == Boolean::class.javaPrimitiveType && m.parameterCount == 0 ->
                        XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(false))
                    m.returnType == Void.TYPE && m.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType)) ->
                        XposedBridge.hookMethod(m, XC_MethodReplacement.DO_NOTHING)
                    m.returnType == Void.TYPE && m.parameterTypes.contentEquals(
                        arrayOf(Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType, String::class.java)
                    ) -> XposedBridge.hookMethod(m, XC_MethodReplacement.DO_NOTHING)
                }
            }
        }
    }

    // 2. Legacy exact fingerprints (only if structural discovery found no ad manager class).
    if (adManagerClasses.isEmpty()) {
        val legacyHooks: List<Pair<String, () -> Unit>> = listOf(
            "m4_g_isNoAds" to { m4_g_isNoAdsMethod.hookMethod(XC_MethodReplacement.returnConstant(true)) },
            "m4_w_bannerDispatcher" to { m4_w_bannerDispatcherMethod.hookMethod(XC_MethodReplacement.returnConstant(null)) },
            "m4_r_adMobRevenue" to { m4_r_adMobRevenueMethod.hookMethod(XC_MethodReplacement.returnConstant(null)) },
            "m4_s_appLovinAdCallback" to { m4_s_appLovinAdCallbackMethod.hookMethod(XC_MethodReplacement.returnConstant(null)) },
            "h4_b_bypassInterstitial" to { h4_b_bypassInterstitialMethod.hookMethod(XC_MethodReplacement.returnConstant(null)) },
            "h4_c_bypassInterstitialDisplay" to { h4_c_bypassInterstitialDisplayMethod.hookMethod(XC_MethodReplacement.returnConstant(null)) },
            "l4_b_bypassRewardedAd" to { l4_b_bypassRewardedAdMethod.hookMethod(XC_MethodReplacement.returnConstant(null)) },
            "licenseClient_checkLicense" to { licenseClient_checkLicenseMethod.hookMethod(XC_MethodReplacement.returnConstant(null)) },
            "m4_i_initMobileAds" to { m4_i_initMobileAdsMethod.hookMethod(XC_MethodReplacement.returnConstant(false)) },
            "m4_k_initAppLovinSdk" to { m4_k_initAppLovinSdkMethod.hookMethod(XC_MethodReplacement.returnConstant(false)) },
            "m4_a_trackAdRevenue" to { m4_a_trackAdRevenueMethod.hookMethod(XC_MethodReplacement.returnConstant(null)) },
        )
        for ((label, register) in legacyHooks) {
            runCatching(register).onFailure { PatcherLog.info(it) { "NokoPrint: $label skipped" } }
        }
    }

    // 3. Version-independent AdMob & AppLovin MAX SDK hooks.
    val sdkNoOpMethods = listOf(
        "com.google.android.gms.ads.MobileAds" to "initialize",
        "com.google.android.gms.ads.interstitial.InterstitialAd" to "load",
        "com.google.android.gms.ads.rewarded.RewardedAd" to "load",
        "com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAd" to "load",
        "com.google.android.gms.ads.appopen.AppOpenAd" to "load",
        "com.google.android.gms.ads.AdLoader" to "loadAd",
        "com.google.android.gms.ads.AdLoader" to "loadAds",
        "com.applovin.sdk.AppLovinSdk" to "initializeSdk",
        "com.applovin.mediation.ads.MaxInterstitialAd" to "loadAd",
        "com.applovin.mediation.ads.MaxInterstitialAd" to "showAd",
        "com.applovin.mediation.ads.MaxRewardedAd" to "loadAd",
        "com.applovin.mediation.ads.MaxRewardedAd" to "showAd",
        "com.applovin.mediation.ads.MaxAppOpenAd" to "loadAd",
        "com.applovin.mediation.ads.MaxAppOpenAd" to "showAd",
    )
    for ((clsName, methodName) in sdkNoOpMethods) {
        runCatching {
            val cls = Class.forName(clsName, false, classLoader)
            XposedBridge.hookAllMethods(cls, methodName, XC_MethodReplacement.DO_NOTHING)
        }
    }

    val sdkBannerViews = listOf(
        "com.google.android.gms.ads.BaseAdView" to "loadAd",
        "com.google.android.gms.ads.AdView" to "loadAd",
        "com.google.android.gms.ads.admanager.AdManagerAdView" to "loadAd",
        "com.applovin.mediation.ads.MaxAdView" to "loadAd",
    )
    val hideBannerHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            (param.thisObject as? View)?.visibility = View.GONE
            param.result = null
        }
    }
    for ((clsName, methodName) in sdkBannerViews) {
        runCatching {
            val cls = Class.forName(clsName, false, classLoader)
            XposedBridge.hookAllMethods(cls, methodName, hideBannerHook)
        }
    }

    PatcherLog.info { "NokoPrint: Block Ads hooks registered" }
}