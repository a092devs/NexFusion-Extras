// Ported from ginDoki19/GinArena-patch and lokesh-sparrow/loki-patches (GPL-3.0).
// https://github.com/ginDoki19/GinArena-patch
// https://github.com/lokesh-sparrow/loki-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.idm

import android.app.Activity
import android.view.View
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.idm.fingerprints.appodeal_initializeSimpleMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.appodeal_initializeWithCallbackMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.appodeal_showSimpleMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.appodeal_showWithPlacementMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.browser_isShowBannerMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.idm_defaultBannerMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.idm_mainActivityOnCreateMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.myApp_initializeAdsAndRunMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.myApp_initializeConsentAndAdsMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.myApp_isShowBannerMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.myApp_isShowConsentAndInitializeAdsMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.myApp_loadBannerAdMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.myApp_showBannerAdIfNecessaryMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.myApp_showBannerAdMethod
import io.github.a092devs.nexfusion.extras.idm.fingerprints.myApp_startBannerManagerMethod
import io.github.a092devs.nexfusion.patch

val RemoveAdsPromotionsPatch = patch(
    name = "Remove ads and promotions",
    description = "Disables 1DM banner, interstitial, Appodeal SDK, and consent/ad-initialization gates.",
    use = false,
) {
    runCatching {
        val returnFalse = XC_MethodReplacement.returnConstant(false)
        val returnNull = XC_MethodReplacement.returnConstant(null)

        myApp_isShowBannerMethod.hookMethod(returnFalse)
        browser_isShowBannerMethod.hookMethod(returnFalse)
        myApp_isShowConsentAndInitializeAdsMethod.hookMethod(returnFalse)
        myApp_loadBannerAdMethod.hookMethod(returnNull)
        myApp_startBannerManagerMethod.hookMethod(returnNull)
        myApp_showBannerAdMethod.hookMethod(returnNull)
        myApp_showBannerAdIfNecessaryMethod.hookMethod(returnNull)

        appodeal_initializeSimpleMethod.hookMethod(returnNull)
        appodeal_initializeWithCallbackMethod.hookMethod(returnNull)
        appodeal_showSimpleMethod.hookMethod(returnFalse)
        appodeal_showWithPlacementMethod.hookMethod(returnFalse)

        myApp_initializeConsentAndAdsMethod.hookMethod {
            before { param ->
                (param.args.getOrNull(0) as? Runnable)?.run()
                param.result = false
            }
        }
        myApp_initializeAdsAndRunMethod.hookMethod {
            before { param ->
                (param.args.getOrNull(0) as? Runnable)?.run()
                param.result = null
            }
        }

        PatcherLog.info { "1DM: Remove ads and promotions hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "1DM: Remove ads and promotions hook failed" }
    }
}

private val PROMO_VIEW_IDS = listOf(
    "install_shoppers_search",
    "offer_vpnLL",
    "defaultBannerViewNew",
    "nav_upgrade",
)

val Remove1dmPlusPromotionsPatch = patch(
    name = "Remove 1DM+ promotions",
    description = "Removes the Install 1DM+ banner, Install Shoppers Search button, offer strip, and upgrade drawer row.",
    use = false,
) {
    runCatching {
        idm_defaultBannerMethod.hookMethod(XC_MethodReplacement.returnConstant(null))

        val hiddenIds = mutableSetOf<Int>()
        idm_mainActivityOnCreateMethod.hookMethod {
            after { param ->
                val activity = param.thisObject as? Activity ?: return@after
                val res = activity.resources
                val pkg = activity.packageName
                for (name in PROMO_VIEW_IDS) {
                    val id = res.getIdentifier(name, "id", pkg)
                    if (id == 0) continue
                    hiddenIds.add(id)
                    activity.findViewById<View>(id)?.apply {
                        visibility = View.GONE
                        layoutParams = layoutParams?.apply {
                            width = 0
                            height = 0
                        }
                    }
                }
            }
        }

        XposedHelpers.findAndHookMethod(
            View::class.java,
            "setVisibility",
            Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    if (view.id in hiddenIds && (param.args[0] as? Int) != View.GONE) {
                        param.args[0] = View.GONE
                    }
                }
            },
        )

        PatcherLog.info { "1DM: Remove 1DM+ promotions hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "1DM: Remove 1DM+ promotions hook failed" }
    }
}

val RenameToIdmPlusPatch = patch(
    name = "Rename to IDM+",
    description = "Replaces 1DM titles with IDM+ inside the app UI.",
    use = false,
) {
    runCatching {
        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "setTitle",
            CharSequence::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val title = param.args[0]?.toString() ?: return
                    if (title.contains("1DM")) {
                        param.args[0] = title.replace("1DM+", "IDM+").replace("1DM", "IDM+")
                    }
                }
            },
        )
        PatcherLog.info { "1DM: Rename to IDM+ hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "1DM: Rename to IDM+ hook failed" }
    }
}

val IDMPatches = arrayOf(
    RemoveAdsPromotionsPatch,
    Remove1dmPlusPromotionsPatch,
    RenameToIdmPlusPatch,
)
