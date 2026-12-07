package io.github.a092devs.nexfusion.extras.facebook

import app.morphe.extension.facebook.download.MediaDownload
import app.morphe.extension.facebook.media.TapToSeek
import app.morphe.extension.facebook.settings.Settings
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.patch

val DownloadPhotoPatch = patch(
    name = "Download any photo",
    description = "Shows Save photo on every Facebook photo and saves in highest quality.",
    use = true,
) {
    ensureFacebookContext()
    Settings.DOWNLOAD_PHOTOS.save(true)
    Settings.POST_MENU_PHOTO_SAVE.save(true)
    NexFusionFacebookSettings.registerToggle(
        "download_photos",
        "Download any photo",
        "Shows Save photo on every photo and saves in high quality.",
        "Media & Reels",
    ) { enabled ->
        Settings.DOWNLOAD_PHOTOS.save(enabled)
        Settings.POST_MENU_PHOTO_SAVE.save(enabled)
    }
}

val DownloadVideoPatch = patch(
    name = "Download any video",
    description = "Adds Download to phone to the menu of Facebook videos.",
    use = true,
) {
    ensureFacebookContext()
    Settings.DOWNLOAD_VIDEOS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "download_videos",
        "Download any video",
        "Adds Download to phone to the menu of videos.",
        "Media & Reels",
    ) { Settings.DOWNLOAD_VIDEOS.save(it) }
}

val DownloadReelPatch = patch(
    name = "Download any reel",
    description = "Adds a Download button beside every Facebook reel and in its More menu.",
    use = true,
) {
    ensureFacebookContext()
    Settings.DOWNLOAD_REELS.save(true)
    Settings.SHOW_REEL_DOWNLOAD_BUTTON.save(true)
    NexFusionFacebookSettings.registerToggle(
        "download_reels",
        "Download any reel",
        "Adds a Download button beside every reel.",
        "Media & Reels",
    ) { enabled ->
        Settings.DOWNLOAD_REELS.save(enabled)
        Settings.SHOW_REEL_DOWNLOAD_BUTTON.save(enabled)
    }
}

val DownloadStoryPatch = patch(
    name = "Download any story",
    description = "Adds Save to the menu of any Facebook story, including stories with music.",
    use = true,
) {
    ensureFacebookContext()
    Settings.DOWNLOAD_STORIES.save(true)
    Settings.SAVE_STORY_PHOTOS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "download_stories",
        "Download any story",
        "Adds Save to the menu of any story.",
        "Stories",
    ) { enabled ->
        Settings.DOWNLOAD_STORIES.save(enabled)
        Settings.SAVE_STORY_PHOTOS.save(enabled)
    }
    runCatching {
        Fingerprint(strings = listOf("story_viewer_menu")).hookMethod {
            after { if (MediaDownload.offersSave((it.result as? Boolean) ?: false)) it.result = true }
        }
    }.onFailure { PatcherLog.info(it) { "Facebook: DownloadStory hook skipped" } }
}

val SaveFilesToDownloadsPatch = patch(
    name = "Save files to Downloads",
    description = "Saves PDFs and documents downloaded from posts into your phone's Downloads folder.",
    use = true,
) {
    ensureFacebookContext()
    Settings.SAVE_FILES_TO_DOWNLOADS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "save_files_downloads",
        "Save files to Downloads",
        "Saves downloaded post files into your Downloads folder.",
        "Media & Reels",
    ) { Settings.SAVE_FILES_TO_DOWNLOADS.save(it) }
}

val KeepProgressBarPatch = patch(
    name = "Keep the progress bar",
    description = "Keeps every reel's progress bar full size and scrubbable with timestamps.",
    use = false,
) {
    ensureFacebookContext()
    Settings.STORY_PROGRESS_BAR.save(true)
    NexFusionFacebookSettings.registerToggle(
        "keep_progress_bar",
        "Keep progress bar",
        "Keeps reel and story progress bars full size and scrubbable.",
        "Media & Reels",
    ) { Settings.STORY_PROGRESS_BAR.save(it) }
    runCatching {
        Fingerprint(strings = listOf("TapToSeek")).hookMethod {
            before {
                if (TapToSeek.takesTouch(it.thisObject as? android.widget.SeekBar, it.args.firstOrNull() as? android.view.MotionEvent)) {
                    it.result = true
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Facebook: KeepProgressBar hook skipped" } }
}

val DontSendReelWatchHistoryPatch = patch(
    name = "Don't send reel watch history",
    description = "Stops sending Facebook which reels and videos you watched.",
    use = false,
) {
    ensureFacebookContext()
    Settings.DONT_SEND_REEL_WATCH_HISTORY.save(true)
    NexFusionFacebookSettings.registerToggle(
        "dont_send_reel_history",
        "Don't send reel watch history",
        "Stops sending Facebook your reel watch history.",
        "Media & Reels",
    ) { Settings.DONT_SEND_REEL_WATCH_HISTORY.save(it) }
}

val ViewStoriesAnonymouslyPatch = patch(
    name = "View stories anonymously",
    description = "Keeps you off the viewer list of Facebook stories you watch.",
    use = false,
) {
    ensureFacebookContext()
    Settings.VIEW_STORIES_ANONYMOUSLY.save(true)
    NexFusionFacebookSettings.registerToggle(
        "view_stories_anon",
        "View stories anonymously",
        "Keeps you off the viewer list of stories you watch.",
        "Stories",
    ) { Settings.VIEW_STORIES_ANONYMOUSLY.save(it) }
}

val BlockStoryAutoAdvancePatch = patch(
    name = "Stop Story auto-advance",
    description = "Keeps each story on screen until you tap or swipe.",
    use = false,
) {
    ensureFacebookContext()
    Settings.BLOCK_STORY_AUTO_ADVANCE.save(true)
    NexFusionFacebookSettings.registerToggle(
        "block_story_auto_advance",
        "Stop Story auto-advance",
        "Keeps each story on screen until you tap or swipe.",
        "Stories",
    ) { Settings.BLOCK_STORY_AUTO_ADVANCE.save(it) }
}

val StoryViewerCleanupPatch = patch(
    name = "Clean up the story viewer",
    description = "Hides song credits, effect credits, Subscribe and Follow buttons in stories.",
    use = false,
) {
    ensureFacebookContext()
    Settings.HIDE_STORY_CREDITS.save(true)
    Settings.HIDE_STORY_SUBSCRIBE.save(true)
    Settings.HIDE_STORY_FOLLOW.save(true)
    NexFusionFacebookSettings.registerToggle(
        "story_viewer_cleanup",
        "Clean up story viewer",
        "Hides credits, Subscribe and Follow clutter in stories.",
        "Stories",
    ) { enabled ->
        Settings.HIDE_STORY_CREDITS.save(enabled)
        Settings.HIDE_STORY_SUBSCRIBE.save(enabled)
        Settings.HIDE_STORY_FOLLOW.save(enabled)
    }
}

val HideStoryRingsPatch = patch(
    name = "Hide story rings",
    description = "Removes story and LIVE rings around profile pictures in feed and comments.",
    use = false,
) {
    ensureFacebookContext()
    Settings.HIDE_FEED_STORY_RINGS.save(true)
    Settings.HIDE_COMMENT_STORY_RINGS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_story_rings",
        "Hide story rings",
        "Removes story rings around profile pictures.",
        "Stories",
    ) { enabled ->
        Settings.HIDE_FEED_STORY_RINGS.save(enabled)
        Settings.HIDE_COMMENT_STORY_RINGS.save(enabled)
    }
}

val HideSuggestedStoriesPatch = patch(
    name = "Hide suggested stories",
    description = "Removes stories Facebook suggests from people and Pages you don't follow.",
    use = false,
) {
    ensureFacebookContext()
    Settings.HIDE_SUGGESTED_STORIES.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_suggested_stories",
        "Hide suggested stories",
        "Removes suggested stories from unfollowed accounts.",
        "Stories",
    ) { Settings.HIDE_SUGGESTED_STORIES.save(it) }
}

val LongerStoryMusicPatch = patch(
    name = "Longer music on photo stories",
    description = "Allows songs on photo stories to play for up to 30 seconds instead of 15.",
    use = false,
) {
    ensureFacebookContext()
    Settings.LONGER_STORY_MUSIC.save(true)
    NexFusionFacebookSettings.registerToggle(
        "longer_story_music",
        "Longer story music",
        "Plays photo story music for up to 30 seconds.",
        "Stories",
    ) { Settings.LONGER_STORY_MUSIC.save(it) }
}

val UploadStoriesInHdPatch = patch(
    name = "Upload Stories in HD",
    description = "Uploads Story videos using high quality instead of standard compression.",
    use = false,
) {
    ensureFacebookContext()
    Settings.UPLOAD_STORIES_IN_HD.save(true)
    NexFusionFacebookSettings.registerToggle(
        "upload_stories_hd",
        "Upload Stories in HD",
        "Uploads Story videos in high quality.",
        "Stories",
    ) { Settings.UPLOAD_STORIES_IN_HD.save(it) }
}

val TurnOffDoubleTapLikePatch = patch(
    name = "Turn off double tap to like",
    description = "Prevents accidental likes when double-tapping a reel, video, or photo.",
    use = false,
) {
    ensureFacebookContext()
    Settings.TURN_OFF_DOUBLE_TAP_LIKE.save(true)
    NexFusionFacebookSettings.registerToggle(
        "turn_off_double_tap_like",
        "Disable double-tap like",
        "Prevents accidental likes on double-tap.",
        "Media & Reels",
    ) { Settings.TURN_OFF_DOUBLE_TAP_LIKE.save(it) }
}
