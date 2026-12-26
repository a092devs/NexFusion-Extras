// Ported from heval99/Heval-Morphe-Patches (GPL-3.0).
// https://github.com/heval99/Heval-Morphe-Patches
// Copyright (C) 2026 heval99 and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.truecaller.fingerprints

import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.Opcode
import io.github.a092devs.nexfusion.morphe.fieldAccess
import io.github.a092devs.nexfusion.morphe.opcode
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
    filters = listOf(string("isPremiumExpired"), opcode(Opcode.XOR_INT_2ADDR)),
)

object truecaller_inGracePeriodMethod : Fingerprint(
    classFingerprint = truecaller_premiumTierMethod,
    returnType = "Z",
    parameters = emptyList(),
    filters = listOf(string("isInGracePeriod")),
)

object truecaller_premiumScopeMethod : Fingerprint(
    classFingerprint = truecaller_premiumTierMethod,
    returnType = "Lcom/truecaller/premium/data/PremiumScope;",
    parameters = emptyList(),
    filters = listOf(string("premiumScope")),
)

object truecaller_productKindMethod : Fingerprint(
    classFingerprint = truecaller_premiumTierMethod,
    returnType = "Lcom/truecaller/premium/data/ProductKind;",
    parameters = emptyList(),
    filters = listOf(string("premiumKind")),
)

object truecaller_premiumExpiresMethod : Fingerprint(
    classFingerprint = truecaller_premiumTierMethod,
    returnType = "J",
    parameters = emptyList(),
    filters = listOf(string("premiumExpiresTimestamp")),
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

object truecaller_shouldShowAdsMethod : Fingerprint(
    classFingerprint = truecaller_featureAvailableMethod,
    returnType = "Ljava/lang/Boolean;",
    parameters = emptyList(),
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

object truecaller_noAdsFeatureMethod : Fingerprint(
    classFingerprint = truecaller_featureAvailableMethod,
    returnType = "Z",
    parameters = emptyList(),
    filters = listOf(
        fieldAccess(
            definingClass = "Lcom/truecaller/premium/data/feature/PremiumFeature;",
            name = "NO_ADS",
        ),
    ),
)

object truecaller_afterCallFullScreenMethod : Fingerprint(
    definingClass = "Lcom/truecaller/acs/ui/fullscreen/AfterCallScreenActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

object truecaller_afterCallPopupMethod : Fingerprint(
    definingClass = "Lcom/truecaller/acs/ui/popup/AfterCallPopupActivity;",
    name = "onCreate",
    returnType = "V",
    parameters = listOf("Landroid/os/Bundle;"),
)

object truecaller_shouldSendProfileViewMethod : Fingerprint(
    returnType = "Z",
    parameters = listOf("Ljava/lang/String;", "I", "Z", "Z"),
    strings = listOf("OUTGOING", "tc_id = ? AND type = ?"),
)

object truecaller_queueSearchReportMethod : Fingerprint(
    returnType = "V",
    strings = listOf("ExtraSearchTerm", "ExtraIsInPhonebookContact", "ExactSearchLoggerWorker"),
)

object truecaller_contactUploadListMethod : Fingerprint(
    returnType = "Ljava/util/ArrayList;",
    parameters = listOf("Landroid/database/Cursor;"),
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    strings = listOf("aggregated_contact_id", "tc_id"),
)

object truecaller_bottomBarTabsMethod : Fingerprint(
    returnType = "Ljava/util/List;",
    parameters = listOf(
        "Z",
        "Lcom/truecaller/familyprotect/api/model/Family\$MemberRole;",
        "I",
        "I",
        "I",
        "Z",
    ),
)

object truecaller_typingSenderMethod : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf(
        "L",
        "Z",
        "Lcom/truecaller/api/services/messenger/v1/models/input/InputUserTypingKind;",
        "L",
    ),
)

object truecaller_reportSenderMethod : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.FINAL),
    returnType = "Lcom/truecaller/messaging/transport/im/SendResult;",
    parameters = listOf(
        "Lcom/truecaller/api/services/messenger/v1/models/input/InputReportType;",
        "Ljava/lang/String;",
        "Ljava/lang/Long;",
        "L",
    ),
)
