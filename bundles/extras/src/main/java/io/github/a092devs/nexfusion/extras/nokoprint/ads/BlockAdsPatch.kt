package io.github.a092devs.nexfusion.extras.nokoprint.ads

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.patch
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.extras.nokoprint.fingerprints.*

val BlockAdsPatch = patch(
    name = "Block Ads",
    description = "Removes all banner, interstitial, and rewarded advertisements and bypasses Google Play anti-tamper exit checks.",
    use = false,
) {
    runCatching {
        m4_g_isNoAdsMethod.hookMethod(XC_MethodReplacement.returnConstant(true))
        m4_w_bannerDispatcherMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        m4_r_adMobRevenueMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        m4_s_appLovinAdCallbackMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        h4_b_bypassInterstitialMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        h4_c_bypassInterstitialDisplayMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        l4_b_bypassRewardedAdMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        licenseClient_checkLicenseMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        m4_i_initMobileAdsMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        m4_k_initAppLovinSdkMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        m4_a_trackAdRevenueMethod.hookMethod(XC_MethodReplacement.returnConstant(null))

        PatcherLog.info { "NokoPrint: Block Ads hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "NokoPrint: Block Ads hook failed" }
    }
}