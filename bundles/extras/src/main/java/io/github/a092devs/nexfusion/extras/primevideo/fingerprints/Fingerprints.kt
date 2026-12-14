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
