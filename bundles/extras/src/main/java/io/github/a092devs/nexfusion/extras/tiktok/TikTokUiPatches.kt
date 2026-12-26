// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.tiktok

import android.app.Activity
import android.content.res.AssetManager
import com.kveld9.morphe.extension.tiktok.TikTokAuthorRegionHook
import com.kveld9.morphe.extension.tiktok.TikTokClearDisplayHook
import com.kveld9.morphe.extension.tiktok.TikTokCountsHook
import com.kveld9.morphe.extension.tiktok.TikTokFontHook
import com.kveld9.morphe.extension.tiktok.TikTokPopupHook
import com.kveld9.morphe.extension.tiktok.TikTokRefreshRateHook
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.patch

val FeedInterfaceDeclutterPatch = patch(
    name = "Declutter Feed Interface",
    description = "Hides clutter, badges, and promotional overlays in the feed UI.",
    use = false,
) {
    runCatching {
        Fingerprint(returnType = "V", strings = listOf("bottom_banner_container")).hookMethod {
            before { param ->
                if ((param.method as? java.lang.reflect.Method)?.returnType == Void.TYPE &&
                    TikTokPopupHook.shouldSuppressPopLayer(param.thisObject)
                ) {
                    param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: FeedDeclutter.Banner skipped" } }
}

val ShowExactCountsPatch = patch(
    name = "Show Exact Counts",
    description = "Displays exact like, comment, and share numbers instead of abbreviated counts.",
    use = false,
) {
    runCatching {
        Fingerprint(
            returnType = "Ljava/lang/String;",
            parameters = listOf("J"),
            strings = listOf("0.0", "K", "M"),
        ).hookMethod {
            before { param ->
                val count = param.args.firstOrNull() as? Long ?: return@before
                if (count >= 1000L) {
                    param.result = TikTokCountsHook.exact(count)
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: ShowExactCounts skipped" } }
}

val ShowAuthorRegionPatch = patch(
    name = "Show Author Region",
    description = "Shows the video author's account region.",
    use = false,
) {
    hookAllByName(
        "com.ss.android.ugc.aweme.feed.model.Aweme",
        "getAuthor",
        onAfter = { param ->
            param.thisObject?.let { TikTokAuthorRegionHook.applyAuthorRegion(it) }
        },
    )
}

val RememberClearDisplayPatch = patch(
    name = "Remember Clear Display",
    description = "Remembers your Clear Display mode state across videos.",
    use = false,
) {
    runCatching {
        Fingerprint(
            returnType = "V",
            strings = listOf("clear_mode_toggle"),
        ).hookMethod {
            after { TikTokClearDisplayHook.onClearModeCall(null, "toggle") }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: RememberClearDisplay skipped" } }
}

val PopupsAndPromptsSuppressorPatch = patch(
    name = "Suppress Popups & Prompts",
    description = "Hides rating prompts, update dialogs, and promotional popups.",
    use = false,
) {
    runCatching {
        Fingerprint(
            returnType = "Z",
            strings = listOf("should_show_rating_dialog"),
        ).hookMethod {
            before { param -> param.result = false }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: SuppressPopups skipped" } }
}

val DisablePushNotificationsPatch = patch(
    name = "Disable Push Notifications",
    description = "Suppresses background push notification registration.",
    use = false,
) {
    hookAllByNameConst("com.ss.android.ugc.awemepushlib.interaction.PushService", "init", null)
}

val DisableQuicPatch = patch(
    name = "Disable QUIC",
    description = "Disables QUIC protocol in Cronet for better proxy/VPN compatibility.",
    use = false,
) {
    hookAllByNameConst("org.chromium.CronetClient", "isQuicEnabled", false)
}

val PlaybackDisplayGovernorPatch = patch(
    name = "High Refresh Rate Playback",
    description = "Keeps high refresh rate enabled during video playback.",
    use = false,
) {
    TikTokRefreshRateHook.targetRefreshRate = 0f
    runCatching {
        Fingerprint(strings = listOf("fps_override")).hookMethod {
            before { param ->
                val activity = param.thisObject as? Activity ?: return@before
                TikTokRefreshRateHook.applyToWindow(activity)
            }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: HighRefreshRate skipped" } }
}

val SystemFontPatch = patch(
    name = "Use System Font",
    description = "Uses your device system font instead of TikTok's bundled fonts.",
    use = false,
) {
    hookAllByName(
        "android.graphics.Typeface",
        "createFromAsset",
        onBefore = { param ->
            val assets = param.args.getOrNull(0) as? AssetManager ?: return@hookAllByName
            val path = param.args.getOrNull(1) as? String ?: return@hookAllByName
            TikTokFontHook.interceptAssetTypeface(assets, path)?.let { param.result = it }
        },
    )
}

val BlockCoinRewardsPatch = patch(
    name = "Hide Coin & Rewards",
    description = "Hides TikTok coin/rewards tasks and floating widgets.",
    use = false,
) {
    runCatching {
        Fingerprint(
            returnType = "Z",
            strings = listOf("coin_reward_enabled"),
        ).hookMethod {
            before { param -> param.result = false }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: BlockCoinRewards skipped" } }
}
