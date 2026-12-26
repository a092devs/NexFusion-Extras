// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// https://github.com/kveld9/kveld-extra-morphe-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.tiktok

import io.github.a092devs.nexfusion.Patch

val TikTokPatches: Array<Patch> = arrayOf(
    DownloadWithoutWatermarkPatch,
    FeedAdBlockerPatch,
    FeedAdsContentFilterPatch,
    RegionBypassPatch,
    CleanShareUrlPatch,
    MandatoryLoginBypassPatch,
    BypassScreenCapturePatch,
    ShowSeekbarPatch,
    PlaybackSpeedPatch,
    StopVideoLoopingPatch,
    AutoPauseFirstVideoPatch,
    ForceAutoScrollPatch,
    VideoFitPatch,
    CustomOfflineVideosLimitPatch,
    FeedInterfaceDeclutterPatch,
    ShowExactCountsPatch,
    ShowAuthorRegionPatch,
    RememberClearDisplayPatch,
    PopupsAndPromptsSuppressorPatch,
    DisableHistoryRecordingPatch,
    UnifiedTelemetryTrackerSilencerPatch,
    DisablePushNotificationsPatch,
    DisableQuicPatch,
    PlaybackDisplayGovernorPatch,
    SystemFontPatch,
    BlockCoinRewardsPatch,
)

val TikTokLitePatches: Array<Patch> = arrayOf(
    DownloadWithoutWatermarkPatch,
    FeedAdBlockerPatch,
    FeedAdsContentFilterPatch,
    RegionBypassPatch,
    CleanShareUrlPatch,
    MandatoryLoginBypassPatch,
    ShowSeekbarPatch,
    PlaybackSpeedPatch,
    StopVideoLoopingPatch,
    AutoPauseFirstVideoPatch,
    ForceAutoScrollPatch,
    VideoFitPatch,
    PopupsAndPromptsSuppressorPatch,
    DisableHistoryRecordingPatch,
    UnifiedTelemetryTrackerSilencerPatch,
    DisablePushNotificationsPatch,
    DisableQuicPatch,
    BlockCoinRewardsPatch,
)
