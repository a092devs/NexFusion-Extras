// Inspired by hik0w/TiktokPatchXposed (GPL-3.0).
// https://github.com/hik0w/TiktokPatchXposed
// Ported and re-namespaced to io.github.a092devs.nexfusion.extras.tiktok.runtime by a092devs, 2027.

package io.github.a092devs.nexfusion.extras.tiktok

import android.app.Application
import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.extras.tiktok.runtime.NexFusionBridge
import io.github.a092devs.nexfusion.patch

private var tikTokRuntimeStarted = false

private fun PatchExecutor.ensureTikTokRuntime() {
    if (tikTokRuntimeStarted) return
    tikTokRuntimeStarted = true
    runCatching {
        val pkg = appContext.packageName
        val proc = Application.getProcessName() ?: pkg
        val app = appContext as? Application ?: (appContext.applicationContext as? Application)
        NexFusionBridge.load(pkg, proc, classLoader, app)
        PatcherLog.info { "TikTok: NexFusion runtime initialized in $pkg (app=${app != null})" }
    }.onFailure {
        PatcherLog.error(it) { "TikTok: NexFusion runtime failed to initialize" }
    }
}

val TikTokSettingsMenuPatch = patch(
    name = "NexFusion settings menu",
    description = "Adds the NexFusion Settings entry inside Profile -> Menu -> NexFusion Settings with search, Feature status, A/B flag editor, and JSON backup/restore.",
    use = true,
) {
    ensureTikTokRuntime()
}

val TikTokNoAdsFeedPatch = patch(
    name = "No ads & feed filters",
    description = "Removes feed/startup/in-video ads and adds filters for LIVE, People you may know, paid content, AI videos, photo posts, seen videos, and video language.",
    use = true,
) {
    ensureTikTokRuntime()
}

val TikTokDownloadsPatch = patch(
    name = "Downloads & clean links",
    description = "Removes watermarks, unlocks downloads for videos/photos/stories/avatars/comment media/LIVE recordings, strips tracking from links, and enables screenshots everywhere.",
    use = true,
) {
    ensureTikTokRuntime()
}

val TikTokUploadQualityPatch = patch(
    name = "HD & original 4K upload",
    description = "Enables HD uploads with selectable bitrate (12/20/30 Mbit/s) and original-file uploads up to 4K without re-encoding.",
    use = true,
) {
    ensureTikTokRuntime()
}

val TikTokPlaybackPatch = patch(
    name = "Playback & auto-scroll",
    description = "Adds auto-scroll everywhere, custom hold speed, 3x speed, remember speed, exact counts/dates, refresh rate lock, seek on every video, PiP, and best playback quality.",
    use = true,
) {
    ensureTikTokRuntime()
}

val TikTokInterfacePatch = patch(
    name = "Interface, AMOLED & theming",
    description = "Adds AMOLED pure black theme, custom accent color, custom fonts, bar dimming, hide elements, account creation date, message timestamps, and keep unsent messages.",
    use = true,
) {
    ensureTikTokRuntime()
}

val TikTokCommentsPatch = patch(
    name = "Comments & translation",
    description = "Adds comment translation buttons, auto-translate, copy text only, author country flags, @username display, and up to 9 photos per comment.",
    use = true,
) {
    ensureTikTokRuntime()
}

val TikTokPrivacyPatch = patch(
    name = "Privacy & region spoof",
    description = "Adds invisible mode (story/profile/video views), chat privacy (hide typing/online/read), tracker blocking, no forced login, and region/country spoofing.",
    use = true,
) {
    ensureTikTokRuntime()
}

val TikTokAutoStreaksPatch = patch(
    name = "Auto streaks & account tools",
    description = "Keeps existing chat streaks going automatically, unlocks repost with comment / repost own videos, blocks repost on hold, and adds bulk repost removal.",
    use = true,
) {
    ensureTikTokRuntime()
}

val TikTokPatches: Array<Patch> = arrayOf(
    TikTokSettingsMenuPatch,
    TikTokNoAdsFeedPatch,
    TikTokDownloadsPatch,
    TikTokUploadQualityPatch,
    TikTokPlaybackPatch,
    TikTokInterfacePatch,
    TikTokCommentsPatch,
    TikTokPrivacyPatch,
    TikTokAutoStreaksPatch,
)

// TikTok Lite (com.tiktok.lite.go) keeps the lightweight NexFusion Lite patch set.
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
