// Ported from lokesh-sparrow/loki-patches (GPL-3.0).
// https://github.com/lokesh-sparrow/loki-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.idm.fingerprints

import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint

object myApp_isShowBannerMethod : Fingerprint(
    definingClass = "Lacr/browser/lightning/activity/MyAppCompatActivity;",
    name = "isShowBanner",
    parameters = emptyList(),
    returnType = "Z",
)

object myApp_loadBannerAdMethod : Fingerprint(
    definingClass = "Lacr/browser/lightning/activity/MyAppCompatActivity;",
    name = "loadBannerAd",
    parameters = emptyList(),
    returnType = "V",
)

object myApp_isShowConsentAndInitializeAdsMethod : Fingerprint(
    definingClass = "Lacr/browser/lightning/activity/MyAppCompatActivity;",
    name = "isShowConsentAndInitializeAds",
    parameters = emptyList(),
    returnType = "Z",
)

object myApp_initializeConsentAndAdsMethod : Fingerprint(
    definingClass = "Lacr/browser/lightning/activity/MyAppCompatActivity;",
    name = "initializeConsentAndAds",
    parameters = listOf("Ljava/lang/Runnable;"),
    returnType = "Z",
)

object myApp_initializeAdsAndRunMethod : Fingerprint(
    definingClass = "Lacr/browser/lightning/activity/MyAppCompatActivity;",
    name = "initializeAdsAndRun",
    parameters = listOf("Ljava/lang/Runnable;"),
    returnType = "V",
)

object myApp_startBannerManagerMethod : Fingerprint(
    definingClass = "Lacr/browser/lightning/activity/MyAppCompatActivity;",
    name = "startBannerManager",
    parameters = emptyList(),
    returnType = "V",
)

object myApp_showBannerAdMethod : Fingerprint(
    definingClass = "Lacr/browser/lightning/activity/MyAppCompatActivity;",
    name = "showBannerAd",
    parameters = emptyList(),
    returnType = "V",
)

object myApp_showBannerAdIfNecessaryMethod : Fingerprint(
    definingClass = "Lacr/browser/lightning/activity/MyAppCompatActivity;",
    name = "showBannerAdIfNecessary",
    parameters = emptyList(),
    returnType = "V",
)

object browser_isShowBannerMethod : Fingerprint(
    definingClass = "Lacr/browser/lightning/activity/BrowserActivity;",
    name = "isShowBanner",
    parameters = emptyList(),
    returnType = "Z",
)

// Appodeal ad facade (from loki-patches)
object appodeal_initializeSimpleMethod : Fingerprint(
    definingClass = "Lcom/appodeal/ads/Appodeal;",
    parameters = listOf("Landroid/content/Context;", "Ljava/lang/String;", "I"),
    returnType = "V",
)

object appodeal_initializeWithCallbackMethod : Fingerprint(
    definingClass = "Lcom/appodeal/ads/Appodeal;",
    parameters = listOf("Landroid/content/Context;", "Ljava/lang/String;", "I", "Lcom/appodeal/ads/initializing/ApdInitializationCallback;"),
    returnType = "V",
)

object appodeal_showSimpleMethod : Fingerprint(
    definingClass = "Lcom/appodeal/ads/Appodeal;",
    parameters = listOf("Landroid/app/Activity;", "I"),
    returnType = "Z",
)

object appodeal_showWithPlacementMethod : Fingerprint(
    definingClass = "Lcom/appodeal/ads/Appodeal;",
    parameters = listOf("Landroid/app/Activity;", "I", "Ljava/lang/String;"),
    returnType = "Z",
)

// 1DM+ promotion banner & MainActivity promo views (from loki-patches)
object idm_defaultBannerMethod : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    parameters = emptyList(),
    returnType = "Lcom/aspsine/multithreaddownload/core/BannerInfo;",
    strings = listOf("utm_source=1DM&utm_medium=App&utm_campaign=DefaultBanner"),
)

object idm_mainActivityOnCreateMethod : Fingerprint(
    definingClass = "Lidm/internet/download/manager/MainActivity;",
    name = "onCreate",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)
