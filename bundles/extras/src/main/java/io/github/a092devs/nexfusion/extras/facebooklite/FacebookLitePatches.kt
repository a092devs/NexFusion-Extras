// Ported from israfilbd/facebook-lite-morphe (GPL-3.0).
// https://github.com/israfilbd/facebook-lite-morphe (facebook-lite-morphe v1.7.2, Facebook Lite 544.0.0.11.106)
// Modified by NexFusion Extras port: the Morphe patch-time rewrites (attachBaseContext call injection,
// X.155 / X.0eI class shadowing, manifest edits) are replaced by runtime hooks.
//
// The upstream patches "Clone install" and "Install beside Meta's apps" only make sense for an APK
// repackaged and re-signed by Morphe (package, provider authorities and signing permissions change);
// NexFusion patches the stock, stock-signed app in place, so those two do not apply. "Picture in
// picture" needs android:supportsPictureInPicture on MainActivity, which cannot be added at runtime.
// These three are not included. Every other upstream patch is ported below.

package io.github.a092devs.nexfusion.extras.facebooklite

import app.fblite.extension.UseSystemFontPatch
import app.fblite.extension.feedfont.OriginalRasterizer
import app.fblite.extension.hideads544.HideSponsoredPostsPatch
import app.fblite.extension.settings.MorpheSettings
import app.fblite.extension.settings.PatchedFeatures
import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.patch

/** Fills Host in and starts the class watcher. Works on any Facebook Lite build. */
private fun PatchExecutor.prepareFacebookLite() {
    FacebookLiteRuntime.ensure(classLoader, appContext)
}

/**
 * Same as [prepareFacebookLite], and refuses other app versions: the hooks below use class and
 * member names that are specific to 544.0.0.11.106 (upstream's requireSupportedFacebookLite).
 */
private fun PatchExecutor.prepareFacebookLiteStrict(): Boolean {
    FacebookLiteRuntime.ensure(classLoader, appContext)
    val found = FacebookLiteRuntime.versionName(appContext)
    if (found != FacebookLiteRuntime.SUPPORTED_VERSION) {
        io.github.a092devs.nexfusion.PatcherLog.error {
            "Facebook Lite: supports only ${FacebookLiteRuntime.SUPPORTED_VERSION}, not ${found ?: "unknown"}"
        }
        return false
    }
    return true
}

/**
 * Internal base patch: registers the activity lifecycle watcher used by the video features.
 * It has no name, so NexFusion runs it automatically when a video feature below depends on it.
 */
internal val fbLiteVideoFeaturesBase = patch {
    if (!prepareFacebookLiteStrict()) return@patch
    // Upstream's video patches (and the hide-ads patch) depend on the Morphe settings patch for
    // their sub-switches (double tap and auto next reel default off), so pull the settings in too.
    dependsOn(FbLiteSettings)
    FacebookLiteRuntime.installVideoFeatures(appContext)
}

private fun videoFeaturePatch(name: String, description: String, vararg keys: String): Patch =
    patch(name = name, description = description, use = true) {
        dependsOn(fbLiteVideoFeaturesBase)
        if (!prepareFacebookLiteStrict()) return@patch
        keys.forEach { PatchedFeatures.mark(it) }
    }

/**
 * Runtime counterpart of upstream's "Morphe settings": gives the application a base context with
 * the chosen font scale, registers the settings triggers (launcher shortcut and Home/Menu tab
 * long-press), and opens the NexFusion settings dialog. The original settings switches are
 * honoured by the extension code through MorpheSettings.
 */
val FbLiteSettings = patch(
    name = "NexFusion settings",
    description = "Adds NexFusion settings (font size, video player, ads and debug log), opened from the app " +
        "icon's long-press shortcut or by long-pressing Home / Menu.",
    use = true,
) {
    prepareFacebookLite()
    FacebookLiteRuntime.installSettings(appContext)
}

/**
 * Upstream shadows the props decoder X.155 (secondary superpack dex) with a class in the primary
 * dex to run SponsoredPosts.afterDecode after every decoded container. Here X.155.A02 is hooked
 * instead; SponsoredReels and AdVideos are the same code as upstream.
 */
val FbLiteHideSponsoredPosts = patch(
    name = "Hide sponsored posts",
    description = "Hides sponsored posts in the news feed, and skips sponsored reels and reel video ads.",
    use = true,
) {
    if (!prepareFacebookLiteStrict()) return@patch
    dependsOn(FbLiteSettings)
    HideSponsoredPostsPatch.init(appContext, appContext)
    PatchedFeatures.mark(MorpheSettings.REELS_HIDE_ADS)
    PatchedFeatures.mark(MorpheSettings.STORIES_HIDE_ADS)
    FacebookLiteRuntime.hookPropsDecoder()
    // The "Skip sponsored stories" switch is carried out by the shared video scanner, which in
    // upstream was always present through the default-on video patches. Install it from here too
    // so skipping still works when every video feature patch is disabled.
    FacebookLiteRuntime.installVideoFeatures(appContext)
}

/**
 * Upstream disables the in-app browser activities in AndroidManifest.xml so the app falls back to
 * the system browser. The runtime port rewrites startActivity() calls that target those browser
 * activities (with an http/https URL) into a plain ACTION_VIEW intent.
 */
val FbLiteDisableInAppBrowser = patch(
    name = "Disable in-app browser",
    description = "Opens links in the phone's default browser instead of Facebook Lite's built-in browser.",
    use = true,
) {
    prepareFacebookLite()
    FacebookLiteRuntime.installExternalBrowserHooks()
}

/**
 * Upstream blocks the downloaded Meta font files in getFilesDir(); same code. The blocking folds
 * font files into .blocked directories on disk, so the internal cleanup patch below restores them
 * in every launch where this patch is not selected.
 */
val FbLiteUseSystemFont = patch(
    name = "Use system font",
    description = "Blocks the downloaded Meta fonts (Optimistic, Instagram Sans, emoji, ...) so the app falls back to the system font.",
    use = false,
) {
    prepareFacebookLite()
    FacebookLiteRuntime.markFontBlockActive()
    UseSystemFontPatch.blockDownloadedFonts(appContext)
}

/**
 * Internal cleanup patch (always runs): after the startup patch phases finish (the check is posted
 * to the main looper), removes the .blocked font folders when the "Use system font" patch did not
 * run in this process, so deselecting the patch re-enables font downloads without clearing app data.
 */
internal val fbLiteFontCleanup = patch {
    FacebookLiteRuntime.scheduleFontCleanup(appContext)
}

/**
 * Upstream shadows the glyph rasterizer X.0eI (secondary dex) with a system-font renderer that
 * draws server glyph boxes with the device's system font. The runtime port hooks X.0eI's
 * constructor and A03 with the same renderer (app.fblite.extension.feedfont.SystemRasterizer);
 * icons and unsupported glyphs still go to the original rasterizer loaded from the secondary dex.
 */
val FbLiteUseSystemFontInFeed = patch(
    name = "Use system font in feed",
    description = "Draws feed text with the system font instead of the font the server sends.",
    use = false,
) {
    if (!prepareFacebookLiteStrict()) return@patch
    OriginalRasterizer.setDataDir(appContext.applicationInfo.dataDir)
    FacebookLiteRuntime.hookFeedFont()
}

// ---- Video features (upstream extensions/extension, injected at attachBaseContext start) --------

val FbLiteShortVideoControls = videoFeaturePatch(
    name = "Seek bar for short videos",
    description = "Adds a seek bar and the back and forward 10 second buttons to reels and videos " +
        "when the app's own controls are not showing. Switched in NexFusion settings.",
    MorpheSettings.SHORT_VIDEO_CONTROLS,
)

val FbLiteDoubleTapSeek = videoFeaturePatch(
    name = "Double tap to seek",
    description = "Double tap the left or right side of a reel or video to go back or forward 10 seconds. " +
        "Switched in NexFusion settings.",
    MorpheSettings.DOUBLE_TAP_SEEK,
)

val FbLiteProfileWhenNoReels = videoFeaturePatch(
    name = "Open profile when no reels",
    description = "When a creator's Reels page says \"No reels yet\", opens their main profile for you " +
        "(3 dot menu > View main profile). Switched in NexFusion settings.",
    MorpheSettings.PROFILE_WHEN_NO_REELS,
)

val FbLiteSkipCreatorReelsPage = videoFeaturePatch(
    name = "Skip creator's Reels page",
    description = "When a creator's Reels page opens (tapping their name in a reel), always opens their main profile " +
        "and its Reels tab, even when the page has reels. Switched in NexFusion settings.",
    MorpheSettings.PROFILE_ALWAYS,
)

val FbLiteVideoDownload = videoFeaturePatch(
    name = "Video download and auto next reel",
    description = "Adds a button to download the playing video in HD or SD (you choose the quality), and moves to " +
        "the next reel when one ends. These are switched in NexFusion settings.",
    MorpheSettings.VIDEO_DOWNLOAD,
    MorpheSettings.ASK_DOWNLOAD_QUALITY,
    MorpheSettings.AUTO_NEXT_REEL,
)

val FacebookLitePatches: Array<Patch> = arrayOf(
    FbLiteSettings,
    FbLiteHideSponsoredPosts,
    FbLiteDisableInAppBrowser,
    FbLiteUseSystemFont,
    FbLiteUseSystemFontInFeed,
    FbLiteShortVideoControls,
    FbLiteDoubleTapSeek,
    FbLiteProfileWhenNoReels,
    FbLiteSkipCreatorReelsPage,
    FbLiteVideoDownload,
    fbLiteFontCleanup,
)
