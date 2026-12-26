// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.tiktok

import com.kveld9.morphe.extension.tiktok.TikTokAutoPauseHook
import com.kveld9.morphe.extension.tiktok.TikTokMediaHook
import com.kveld9.morphe.extension.tiktok.TikTokOfflineVideosHook
import com.kveld9.morphe.extension.tiktok.TikTokSeekbarHook
import com.kveld9.morphe.extension.tiktok.TikTokSpeedHook
import com.kveld9.morphe.extension.tiktok.TikTokVideoFitHook
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.Opcode
import io.github.a092devs.nexfusion.morphe.methodCall
import io.github.a092devs.nexfusion.patch

val DownloadWithoutWatermarkPatch = patch(
    name = "Download Without Watermark",
    description = "Unlocks downloading on restricted videos and saves videos and images without watermarks.",
    use = false,
) {
    TikTokMediaHook.forceWatermarkFreeDownload = true
    TikTokMediaHook.downloadQuality = "high"

    var count = 0
    val awemeClass = if (isTikTokLite()) {
        "com.ss.android.ugc.aweme.minilite.feed.model.Aweme"
    } else {
        "com.ss.android.ugc.aweme.feed.model.Aweme"
    }

    count += hookAllByNameConst(awemeClass, "isPreventDownload", false)
    count += hookAllByNameConst(awemeClass, "getDownloadWithoutWatermark", true)
    count += hookAllByNameConst(awemeClass, "needTTSWatermarkWhenDownload", false)
    count += hookAllByNameConst(awemeClass, "getIsCommentPostVideo", false)

    count += hookAllByNameConst("com.ss.android.ugc.aweme.feed.model.ACLCommonShare", "getCode", 0)
    count += hookAllByNameConst("com.ss.android.ugc.aweme.feed.model.ACLCommonShare", "getShowType", 2)
    count += hookAllByNameConst("com.ss.android.ugc.aweme.feed.model.ACLCommonShare", "getMute", false)
    count += hookAllByNameConst("com.ss.android.ugc.aweme.feed.model.ACLCommonShare", "getTranscode", 1)

    count += hookAllByName(
        awemeClass,
        "getVideo",
        onAfter = { param ->
            val video = param.result ?: return@hookAllByName
            TikTokMediaHook.patchVideoObject(video, param.thisObject)
        },
    )

    val videoClass = if (isTikTokLite()) {
        "com.ss.android.ugc.aweme.minilite.feed.model.Video"
    } else {
        "com.ss.android.ugc.aweme.feed.model.Video"
    }
    count += hookAllByName(
        videoClass,
        "getDownloadNoWatermarkAddr",
        onAfter = { param ->
            param.result = TikTokMediaHook.getWatermarkFreeDownloadUrl(param.result, param.thisObject)
        },
    )
    count += hookAllByName(
        videoClass,
        "getDownloadAddr",
        onAfter = { param ->
            param.result = TikTokMediaHook.getWatermarkFreeDownloadUrl(param.result, param.thisObject)
        },
    )

    listOf(
        "com.ss.android.ugc.trill.download.protocol.watermark.AwemeVideoWaterMarkAbilityProtocol",
        "com.ss.android.ugc.aweme.share.base.download.configuration.protocol.WaterMarkAbilityProtocol",
    ).forEach { cls ->
        listOf("LJIIIZ", "LJIIJ", "LJIIIIZZ", "LJII").forEach { m ->
            count += hookAllByNameConst(cls, m, false)
        }
    }

    count += hookAllByName(
        "com.ss.android.ugc.aweme.watermark.WaterMarkServiceImpl",
        "waterMark",
        onBefore = { param ->
            val arg = param.args.firstOrNull()
            if (TikTokMediaHook.handleWatermark(arg)) {
                param.result = null
            }
        },
    )

    PatcherLog.info { "TikTok: DownloadWithoutWatermark hooked $count targets" }
}

val ShowSeekbarPatch = patch(
    name = "Show Seekbar",
    description = "Restores the video progress seekbar and scrubbing controls.",
    use = false,
) {
    val isLite = isTikTokLite()
    val awemeClass = if (isLite) {
        "com.ss.android.ugc.aweme.minilite.feed.model.Aweme"
    } else {
        "com.ss.android.ugc.aweme.feed.model.Aweme"
    }
    val showProgressVal = if (isLite) 2 else 1

    hookAllByName(
        awemeClass,
        "getVideoControl",
        onAfter = { param ->
            val vc = param.result ?: return@hookAllByName
            val aweme = param.thisObject ?: return@hookAllByName
            runCatching {
                val isLive = runCatching { aweme.javaClass.getMethod("isLive").invoke(aweme) as? Boolean }.getOrNull() == true
                if (isLive) return@hookAllByName
                val video = runCatching { aweme.javaClass.getMethod("getVideo").invoke(aweme) }.getOrNull()
                if (video == null) return@hookAllByName
                vc.javaClass.getDeclaredField("showProgressBar").apply { isAccessible = true }.setInt(vc, showProgressVal)
            }
        },
    )

    if (!isLite) {
        runCatching {
            Fingerprint(strings = listOf("seekbar show type change, change to:")).hookMethod {
                before { param ->
                    val idx = param.args.indexOfFirst { it is Int }
                    if (idx >= 0) {
                        param.args[idx] = TikTokSeekbarHook.sanitizeSeekbarShowType(param.args[idx] as Int)
                    }
                }
            }
        }.onFailure { PatcherLog.info(it) { "TikTok: ShowSeekbar.setSeekBarShowType skipped" } }
    }
}

val PlaybackSpeedPatch = patch(
    name = "Remember Playback Speed",
    description = "Keeps your chosen playback speed across videos and restarts.",
    use = false,
) {
    if (isTikTokLite()) {
        hookAllByName(
            "com.ss.ttvideoengine.TTVideoEngine",
            "setPlaySpeed",
            onBefore = { param ->
                val speed = param.args.firstOrNull() as? Float ?: return@hookAllByName
                param.args[0] = TikTokSpeedHook.resolvePlayerSpeed(speed)
            },
        )
    } else {
        runCatching {
            Fingerprint(
                parameters = listOf("F"),
                returnType = "V",
                strings = listOf("click_speed_button"),
            ).hookMethod {
                before { param ->
                    val speed = param.args.firstOrNull() as? Float ?: return@before
                    TikTokSpeedHook.onSpeedSelected(speed)
                }
            }
        }.onFailure { PatcherLog.info(it) { "TikTok: PlaybackSpeed.rememberSpeed skipped" } }
    }
}

val StopVideoLoopingPatch = patch(
    name = "Stop Video Looping",
    description = "Stops videos at the end instead of replaying them in an infinite loop.",
    use = false,
) {
    if (isTikTokLite()) {
        hookAllByName(
            "com.ss.ttvideoengine.TTVideoEngineImpl",
            "setLooping",
            onBefore = { param -> if (param.args.isNotEmpty() && param.args[0] is Boolean) param.args[0] = false },
        )
        runCatching {
            Fingerprint(
                definingClass = "Lcom/ss/ttvideoengine/TTVideoEngineImpl;",
                parameters = listOf("Z"),
                returnType = "V",
                strings = listOf("set looping value:"),
            ).hookMethod {
                before { param -> if (param.args.isNotEmpty()) param.args[0] = false }
            }
        }.onFailure { PatcherLog.info(it) { "TikTok: StopVideoLooping.Lite skipped" } }
    } else {
        hookAllByName(
            "com.ss.ttvideoengine.TTVideoEngine",
            "setLooping",
            onBefore = { param -> if (param.args.isNotEmpty() && param.args[0] is Boolean) param.args[0] = false },
        )
    }
}

val AutoPauseFirstVideoPatch = patch(
    name = "Auto-Pause First Video",
    description = "Pauses the first video when the feed opens.",
    use = false,
) {
    hookAllByName(
        "com.ss.android.ugc.aweme.feed.panel.BaseListFragmentPanel",
        "onResume",
        onAfter = { TikTokAutoPauseHook.reset() },
    )
}

val ForceAutoScrollPatch = patch(
    name = "Force Auto Scroll",
    description = "Unlocks automatic scrolling to the next video.",
    use = false,
) {
    runCatching {
        Fingerprint(
            returnType = "Z",
            strings = listOf("auto_scroll"),
        ).hookMethod {
            before { param -> param.result = true }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: ForceAutoScroll skipped" } }
}

val VideoFitPatch = patch(
    name = "Video Fit Mode",
    description = "Lets you customize how videos are scaled to fit the screen.",
    use = false,
) {
    TikTokVideoFitHook.fitMode = "fit"
    runCatching {
        Fingerprint(
            strings = listOf("VideoAdaptionResult"),
        ).hookMethod {
            after { param ->
                param.result = TikTokVideoFitHook.fitted(param.result)
            }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: VideoFit skipped" } }
}

val CustomOfflineVideosLimitPatch = patch(
    name = "Custom Offline Videos Limit",
    description = "Increases the maximum number of videos cached for offline viewing.",
    use = false,
) {
    TikTokOfflineVideosHook.targetLimit = 500
    runCatching {
        Fingerprint(
            returnType = "I",
            strings = listOf("offline_video_max_count"),
        ).hookMethod {
            before { param -> param.result = TikTokOfflineVideosHook.targetLimit }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: OfflineVideosLimit skipped" } }
}
