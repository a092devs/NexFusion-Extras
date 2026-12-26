// Ported from vippium/brokenn-patches (GPL-3.0).
// https://github.com/vippium/brokenn-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.jiohotstar.fingerprints

import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.methodCall
import io.github.a092devs.nexfusion.morphe.string

object myPageData_getIsSubscribedMethod : Fingerprint(
    definingClass = "Lcom/hotstar/ui/model/pagedata/MyPageData;",
    name = "getIsSubscribed",
    returnType = "Z",
)

object downloadInfo_getIsPremiumMethod : Fingerprint(
    definingClass = "Lcom/hotstar/ui/model/feature/download/DownloadInfo;",
    name = "getIsPremium",
    returnType = "Z",
)

object watchLiveAdsViewModel_initMethod : Fingerprint(
    definingClass = "Lcom/hotstar/ads/watch/WatchLiveAdsViewModel;",
    name = "b",
    returnType = "V",
)

object sgaiPrefetcher_getAdMethod : Fingerprint(
    returnType = "Ljava/lang/Object;",
    strings = listOf("SGAI_Prefetcher", "getAd: "),
)

object liveAdsManager_processMethod : Fingerprint(
    returnType = "Ljava/lang/Object;",
    strings = listOf("LiveAdsManager", "Removed stale ad at %d"),
)

object abConfig_getUseSecureViewMethod : Fingerprint(
    definingClass = "Lcom/hotstar/player/models/config/ABConfig;",
    name = "getUseSecureView",
    returnType = "Z",
)

object hdr_isDolbyVisionSupportedMethod : Fingerprint(
    returnType = "Z",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    parameters = listOf("Landroid/content/Context;", "Z", "I", "Z"),
    strings = listOf("dv", "bklst"),
)

object jiohotstar_signatureCheckMethod : Fingerprint(
    returnType = "Ljava/lang/String;",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    filters = listOf(
        string("MD5"),
        methodCall(definingClass = "Landroid/util/Base64;", name = "encodeToString"),
        methodCall(definingClass = "Lcom/hotstar/secrets/Secrets;", name = "getSignFromJNI"),
    ),
)
