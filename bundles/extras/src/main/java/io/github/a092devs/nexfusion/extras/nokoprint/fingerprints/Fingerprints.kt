// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.nokoprint.fingerprints

import io.github.a092devs.nexfusion.morphe.Fingerprint

// Block Ads fingerprints
object m4_g_isNoAdsMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/m4;",
    name = "g",
    parameters = listOf("Z"),
    returnType = "Z",
)

object m4_w_bannerDispatcherMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/m4;",
    name = "w",
    parameters = listOf("Z"),
    returnType = "V",
)

object m4_r_adMobRevenueMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/m4;",
    name = "r",
    parameters = listOf("Ljava/lang/String;", "Lcom/google/android/gms/ads/AdValue;"),
    returnType = "V",
)

object m4_s_appLovinAdCallbackMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/m4;",
    name = "s",
    parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;", "Lcom/applovin/mediation/MaxAd;"),
    returnType = "V",
)

object h4_b_bypassInterstitialMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/h4;",
    name = "b",
    parameters = listOf("Lcom/google/android/material/carousel/d;", "Lcom/nokoprint/m4;", "Ljava/util/Hashtable;"),
    returnType = "V",
)

object h4_c_bypassInterstitialDisplayMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/h4;",
    name = "c",
    parameters = listOf("Lcom/nokoprint/m4;", "Lcom/nokoprint/m;"),
    returnType = "V",
)

object l4_b_bypassRewardedAdMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/l4;",
    name = "b",
    parameters = listOf("Lcom/nokoprint/m4;", "Ljava/util/Hashtable;", "Landroidx/compose/runtime/b1;"),
    returnType = "V",
)

object licenseClient_checkLicenseMethod : Fingerprint(
    definingClass = "Lcom/pairip/licensecheck/LicenseClient;",
    name = "checkLicense",
    parameters = listOf("Landroid/content/Context;"),
    returnType = "V",
)

object m4_i_initMobileAdsMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/m4;",
    name = "i",
    parameters = emptyList(),
    returnType = "Z",
)

object m4_k_initAppLovinSdkMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/m4;",
    name = "k",
    parameters = emptyList(),
    returnType = "Z",
)

object m4_a_trackAdRevenueMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/m4;",
    name = "a",
    parameters = listOf("J", "Z", "Ljava/lang/String;"),
    returnType = "V",
)

// Block Trackers fingerprints
object firebaseAnalytics_logEventMethod : Fingerprint(
    definingClass = "Lcom/google/firebase/analytics/FirebaseAnalytics;",
    name = "a",
    parameters = listOf("Landroid/os/Bundle;", "Ljava/lang/String;"),
    returnType = "V",
)

object appMeasurement_logEventInternalMethod : Fingerprint(
    definingClass = "Lcom/google/android/gms/measurement/AppMeasurement;",
    name = "logEventInternal",
    parameters = listOf("Ljava/lang/String;", "Ljava/lang/String;", "Landroid/os/Bundle;"),
    returnType = "V",
)

object nokoprintApp_v_crashlyticsReportMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/App;",
    name = "v",
    parameters = listOf("Ljava/lang/Exception;"),
    returnType = "V",
)

object nokoprintApp_w_crashlyticsLogMethod : Fingerprint(
    definingClass = "Lcom/nokoprint/App;",
    name = "w",
    parameters = listOf("Ljava/lang/String;", "Ljava/lang/Throwable;"),
    returnType = "V",
)

object tikTokBusinessSdk_initializeSdkMethod : Fingerprint(
    definingClass = "Lcom/tiktok/TikTokBusinessSdk;",
    name = "initializeSdk",
    parameters = listOf("Lcom/tiktok/TikTokBusinessSdk\$TTConfig;"),
    returnType = "V",
)

object tikTokBusinessSdk_startTrackMethod : Fingerprint(
    definingClass = "Lcom/tiktok/TikTokBusinessSdk;",
    name = "startTrack",
    parameters = emptyList(),
    returnType = "V",
)

object zzez_zzL_method : Fingerprint(
    definingClass = "Lcom/google/android/gms/internal/measurement/zzez;",
    name = "zzL",
    parameters = listOf("Landroid/os/Bundle;"),
    returnType = "V",
)

// Stop Background Sync fingerprints
object workManagerInitializer_createMethod : Fingerprint(
    definingClass = "Landroidx/work/WorkManagerInitializer;",
    name = "create",
    parameters = listOf("Landroid/content/Context;"),
    returnType = "Ljava/lang/Object;",
)

// Skip Welcome Screen fingerprints
object activityHome_a_method : Fingerprint(
    definingClass = "Lcom/nokoprint/ActivityHome;",
    name = "a",
    parameters = listOf("Z"),
    returnType = "V",
)

// Remove Extra Files fingerprints
object assetManager_openMethod : Fingerprint(
    definingClass = "Landroid/content/res/AssetManager;",
    name = "open",
    parameters = listOf("Ljava/lang/String;"),
    returnType = "Ljava/io/InputStream;",
)

// Printer-Compatible Connections fingerprints
object networkSecurityPolicy_isCleartextTrafficPermittedMethod : Fingerprint(
    definingClass = "Landroid/security/NetworkSecurityPolicy;",
    name = "isCleartextTrafficPermitted",
    parameters = listOf("Ljava/lang/String;"),
    returnType = "Z",
)