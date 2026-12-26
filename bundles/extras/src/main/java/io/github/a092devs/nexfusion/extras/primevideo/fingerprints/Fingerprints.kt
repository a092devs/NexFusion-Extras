// Ported from semicoloncolonel/mobile-morphe-patches (GPL-3.0).
// https://github.com/semicoloncolonel/mobile-morphe-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.primevideo.fingerprints

import io.github.a092devs.nexfusion.morphe.Fingerprint

object prepareAdPlan_getAdPlanMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/playback/session/workflow/tasks/PrepareAdPlan;",
    name = "getAdPlan",
    returnType = "Lcom/amazon/avod/media/ads/AdPlan;",
)

object serverInsertedAdCheckPrerollState_enterMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/media/ads/internal/adplaybackstatemachine/ServerInsertedAdCheckPrerollState;",
    name = "enter",
    parameters = listOf("Lcom/amazon/avod/fsm/Trigger;"),
    returnType = "V",
)

object serverInsertedAdBreakState_enterMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/media/ads/internal/state/ServerInsertedAdBreakState;",
    name = "enter",
    parameters = listOf("Lcom/amazon/avod/fsm/Trigger;"),
    returnType = "V",
)

object serverInsertedSeekState_shouldChapterMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/media/ads/internal/state/ServerInsertedSeekState;",
    name = "shouldChapter",
    parameters = listOf("Lcom/amazon/avod/media/ads/AdBreak;", "Lcom/amazon/avod/media/TimeSpan;"),
    returnType = "Z",
)

object xpPlayerMigrationConfig_shouldUseXpPlayerMethod : Fingerprint(
    definingClass = "Lcom/amazon/video/xp/configs/XPPlayerMigrationConfig;",
    name = "shouldUseXpPlayer",
    returnType = "Z",
)

object lighthouseAIChatConfig_isEnabledMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/config/LighthouseAIChatConfig;",
    name = "isLighthouseAIChatEnabled",
    parameters = emptyList(),
    returnType = "Z",
)

object lighthouseAIChatConfig_isEnabledT1Method : Fingerprint(
    definingClass = "Lcom/amazon/avod/config/LighthouseAIChatConfig;",
    name = "isLighthouseAIChatEnabledT1",
    parameters = emptyList(),
    returnType = "Z",
)

object lighthouseAIChatConfig_isMobileCompanionEnabledMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/config/LighthouseAIChatConfig;",
    name = "isMobileCompanionEnabled",
    parameters = emptyList(),
    returnType = "Z",
)

object lighthouseAIChatConfig_computeEnabledMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/config/LighthouseAIChatConfig;",
    name = "computeLighthouseAIChatEnabled",
    parameters = listOf("Ljava/lang/Boolean;"),
    returnType = "Z",
)

object lighthouseAIChatConfig_computeMobileCompanionMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/config/LighthouseAIChatConfig;",
    name = "computeMobileCompanionEnabled",
    parameters = listOf("Ljava/lang/Boolean;"),
    returnType = "Z",
)

object metricsTransporter_transmitMethod : Fingerprint(
    definingClass = "Lcom/amazon/minerva/client/thirdparty/transport/MetricsTransporter;",
    name = "transmit",
    parameters = listOf("Lcom/amazon/minerva/client/thirdparty/transport/SerializedBatch;"),
    returnType = "Lcom/amazon/minerva/client/thirdparty/transport/UploadResult;",
)

object areYouStillWatching_thresholdExceededMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/aavpui/feature/areyoustillwatching/AreYouStillWatchingInteractionTracker;",
    name = "checkAndResetIfThresholdExceeded",
    parameters = emptyList(),
    returnType = "Z",
)

object areYouStillWatching_trySetPendingMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/aavpui/feature/areyoustillwatching/AreYouStillWatchingInteractionTracker\$Companion;",
    name = "trySetPending",
    parameters = emptyList(),
    returnType = "Z",
)

object contextualButtonModel_initMethod : Fingerprint(
    definingClass = "Lcom/amazon/video/sdk/chrome/playbackfeature/v2/context/controllers/contexualbuttons/model/ContextualButtonModel;",
    name = "<init>",
    returnType = "V",
    parameters = listOf(
        "Lcom/amazon/video/sdk/chrome/playbackfeature/v2/context/controllers/contexualbuttons/model/ContextualButtonType;",
        "Z",
        "Z",
        "Lkotlin/jvm/functions/Function0;",
        "Ljava/lang/Long;",
        "Ljava/lang/String;",
        "Ljava/lang/String;",
        "Ljava/lang/Integer;",
        "Lkotlin/jvm/functions/Function0;",
    ),
)

object legacySkipSceneButton_showMethod : Fingerprint(
    definingClass = "Lcom/amazon/avod/playbackclient/skipscene/SkipSceneButton;",
    name = "show",
    parameters = listOf("Lcom/amazon/atvtransitiontimecodeservice/types/ElementType;"),
    returnType = "V",
)
