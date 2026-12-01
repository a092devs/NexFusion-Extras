package io.github.a092devs.nexfusion.extras.truecaller.fingerprints

import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.Opcode
import io.github.a092devs.nexfusion.morphe.fieldAccess
import io.github.a092devs.nexfusion.morphe.string

object truecaller_premiumTierMethod : Fingerprint(
    returnType = "Lcom/truecaller/premium/data/tier/PremiumTierType;",
    parameters = emptyList(),
    filters = listOf(string("premiumLevel")),
)

object truecaller_isPremiumMethod : Fingerprint(
    classFingerprint = truecaller_premiumTierMethod,
    returnType = "Z",
    parameters = emptyList(),
    filters = listOf(string("isPremiumExpired")),
)

object truecaller_featureStatusIncludedMethod : Fingerprint(
    returnType = "Z",
    accessFlags = listOf(AccessFlags.STATIC),
    parameters = listOf("Lcom/truecaller/premium/data/feature/PremiumFeatureStatus;"),
    filters = listOf(
        fieldAccess(
            opcode = Opcode.SGET_OBJECT,
            definingClass = "Lcom/truecaller/premium/data/feature/PremiumFeatureStatus;",
            name = "INCLUDED",
        ),
    ),
)

object truecaller_featureAvailableMethod : Fingerprint(
    returnType = "Z",
    parameters = listOf("Lcom/truecaller/premium/data/feature/PremiumFeature;", "Z"),
    filters = listOf(string("disabledPremiumFeatures")),
)

object truecaller_adsAllowedMethod : Fingerprint(
    returnType = "Z",
    parameters = emptyList(),
    strings = listOf("qaForceAds", "adsDisabledUntil"),
)

object truecaller_interstitialAdsEnabledMethod : Fingerprint(
    returnType = "Z",
    parameters = emptyList(),
    filters = listOf(string("featureInterstitialAd")),
)

object truecaller_adsV2PlacementEnabledMethod : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Lcom/truecaller/ads/api/model/ad/AdPlacement;", "L"),
    filters = listOf(string("featureAdsV2OnClList")),
)

object truecaller_appStartTrackerEnableMethod : Fingerprint(
    definingClass = "Lcom/truecaller/analytics/technical/AppStartTracker;",
    name = "enableTracking",
    parameters = emptyList(),
    returnType = "V",
)

object truecaller_updateManagerFutureMethod : Fingerprint(
    returnType = "Ljava/util/concurrent/CompletableFuture;",
    parameters = listOf("Landroid/app/Activity;", "Lcom/truecaller/inappupdate/UpdateTrigger;"),
)

object truecaller_forcedUpdateTypeMethod : Fingerprint(
    returnType = "Lcom/truecaller/forcedupdate/UpdateType;",
    parameters = emptyList(),
    strings = listOf("forcedUpdate_updateType", "forcedUpdate_appVersion"),
)
