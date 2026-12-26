// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.tiktok

import com.kveld9.morphe.extension.tiktok.TikTokContentFilterHook
import com.kveld9.morphe.extension.tiktok.TikTokFeedAdFilter
import com.kveld9.morphe.extension.tiktok.TikTokLoginHook
import com.kveld9.morphe.extension.tiktok.TikTokPrivacyHook
import com.kveld9.morphe.extension.tiktok.TikTokShareHostHook
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.common.installScreenshotBypass
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.patch

val FeedAdBlockerPatch = patch(
    name = "Feed Ad Blocker",
    description = "Removes commercial advertisements, brand promotions, and promotional audio from For You, Following, and Search feeds.",
    use = false,
) {
    var count = 0
    if (isTikTokLite()) {
        count += hookAllByName(
            "com.ss.android.ugc.aweme.minilite.feed.FeedFragment",
            "C2",
            onBefore = { param ->
                param.args.firstOrNull()?.let { TikTokFeedAdFilter.filterAdsInList(it) }
            },
        )
        listOf(
            "com.ss.android.ugc.aweme.minilite.feed.data.bean.FeedItemList" to "getItems",
            "com.ss.android.ugc.aweme.minilite.feed.data.bean.FeedItemList" to "getAwemeList",
            "com.ss.android.ugc.aweme.main.homepage.fragment.data.model.FeedItemList" to "getItems",
            "com.ss.android.ugc.aweme.main.homepage.fragment.data.model.FeedItemList" to "getAwemeList",
        ).forEach { (cls, method) ->
            count += hookAllByName(
                cls,
                method,
                onAfter = { param ->
                    param.result?.let { TikTokFeedAdFilter.filterAdsInList(it) }
                },
            )
        }
    } else {
        count += hookAllByName(
            "com.ss.android.ugc.aweme.feed.FeedApiService",
            "fetchFeedList",
            onAfter = { param ->
                param.result?.let { TikTokFeedAdFilter.filterAdsInFeedItemList(it) }
            },
        )
        count += hookAllByName(
            "com.ss.android.ugc.aweme.feed.model.FeedItemList",
            "getItems",
            onAfter = { param ->
                param.result?.let { TikTokFeedAdFilter.filterAdsInList(it) }
            },
        )
        count += hookAllByName(
            "com.ss.android.ugc.aweme.follow.presenter.FollowFeedList",
            "getItems",
            onAfter = { param ->
                param.result?.let { TikTokFeedAdFilter.filterAdsInFollowFeedList(it) }
            },
        )
        listOf(
            "com.ss.android.ugc.aweme.search.common.model.ContinuousLoadingAwemeList" to "LIZJ",
            "com.ss.android.ugc.aweme.discover.mixfeed.DynamicPatch" to "getAwemeList",
            "com.ss.android.ugc.aweme.search.pages.result.topsearch.core.model.SearchMix" to "getAwemeList",
            "com.ss.android.ugc.aweme.detail.vm.BaseDetailShareVM" to "getAwemeList",
        ).forEach { (cls, method) ->
            count += hookAllByName(
                cls,
                method,
                onAfter = { param ->
                    param.result?.let { TikTokFeedAdFilter.filterAdsInList(it) }
                },
            )
        }
    }
    PatcherLog.info { "TikTok: FeedAdBlocker hooked $count targets" }
}

val FeedAdsContentFilterPatch = patch(
    name = "Feed Content Filter",
    description = "Filters sponsored posts, livestreams, TikTok Shop promos, and AI content from feeds.",
    use = false,
) {
    TikTokContentFilterHook.hideStories = true
    hookAllByName(
        if (isTikTokLite()) "com.ss.android.ugc.aweme.minilite.feed.data.bean.FeedItemList"
        else "com.ss.android.ugc.aweme.feed.model.FeedItemList",
        "getItems",
        onAfter = { param ->
            param.result?.let { TikTokContentFilterHook.filterContentInList(it) }
        },
    )
}

val RegionBypassPatch = patch(
    name = "SIM & Region Bypass",
    description = "Spoofs SIM and network country codes to unlock regional content.",
    use = false,
) {
    val region = "ch"
    hookAllByNameConst("android.telephony.TelephonyManager", "getSimCountryIso", region)
    hookAllByNameConst("android.telephony.TelephonyManager", "getNetworkCountryIso", region)
    runCatching {
        Fingerprint(
            returnType = "Ljava/lang/String;",
            strings = listOf("TelephonyManager_getSimCountryIso"),
        ).hookMethod {
            before { param -> param.result = region }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: RegionBypass.SimCountry skipped" } }
    runCatching {
        Fingerprint(
            returnType = "Ljava/lang/String;",
            strings = listOf("TelephonyManager_getNetworkCountryIso"),
        ).hookMethod {
            before { param -> param.result = region }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: RegionBypass.NetCountry skipped" } }
}

val CleanShareUrlPatch = patch(
    name = "Clean Share Links",
    description = "Removes tracking parameters from shared TikTok links.",
    use = false,
) {
    if (isTikTokLite()) {
        runCatching {
            Fingerprint(
                strings = listOf("https://www.tiktok.com/tiktoklite"),
                parameters = emptyList(),
                returnType = "Ljava/lang/String;",
            ).hookMethod {
                before { param -> param.result = "" }
            }
        }.onFailure { PatcherLog.info(it) { "TikTok: CleanShareUrl.LitePromo skipped" } }
        runCatching {
            Fingerprint(
                strings = listOf("share_convert_loading_duration", "checksum_invitation_scene"),
                returnType = "Ljava/lang/String;",
            ).hookMethod {
                after { param ->
                    val url = param.result as? String ?: return@after
                    param.result = TikTokShareHostHook.sanitizeShareUrlWithHost(url)
                }
            }
        }.onFailure { PatcherLog.info(it) { "TikTok: CleanShareUrl.LiteGen skipped" } }
    } else {
        hookAllByName(
            "com.ss.android.ugc.aweme.feed.model.Aweme",
            "getShareUrl",
            onAfter = { param ->
                val url = param.result as? String ?: return@hookAllByName
                param.result = TikTokShareHostHook.sanitizeShareUrlWithHost(url)
            },
        )
    }
}

val MandatoryLoginBypassPatch = patch(
    name = "Bypass Mandatory Login",
    description = "Lets you browse videos and feeds without logging in.",
    use = false,
) {
    if (isTikTokLite()) {
        val liteCls = "com.ss.android.ugc.aweme.mini_account_impl.MandatoryLoginService"
        runCatching {
            val clazz = XposedHelpers.findClassIfExists(liteCls, classLoader)
            if (clazz != null) {
                for (m in clazz.declaredMethods) {
                    if (m.name in listOf("LCC", "L", "LC")) {
                        when (m.returnType) {
                            Boolean::class.javaPrimitiveType -> XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(false))
                            Void.TYPE -> XposedBridge.hookMethod(m, XC_MethodReplacement.DO_NOTHING)
                        }
                    }
                }
            }
        }
    } else {
        val svcCls = "com.ss.android.ugc.aweme.services.MandatoryLoginService"
        hookAllByNameConst(svcCls, "shouldShowForcedLogin", false)
        hookAllByNameConst(svcCls, "enableForcedLogin", false)
        hookAllByNameConst(svcCls, "shouldShowLoginTabFirst", false)
        hookAllByName(
            svcCls,
            "tryShowMandatoryLoginPage",
            onBefore = { param ->
                TikTokLoginHook.notifyLoginResult(param.args.lastOrNull())
                param.result = null
            },
        )
        hookAllByNameConst(
            "com.ss.android.ugc.aweme.account.guestmode.GuestModeServiceImpl",
            "isGuestMode",
            true,
        )
    }
}

val BypassScreenCapturePatch = patch(
    name = "Allow Screenshots",
    description = "Removes screenshot and screen recording restrictions.",
    use = false,
) {
    installScreenshotBypass(tag = "TikTok", classLoader = classLoader, downgradeMediaDrmToL3 = false)
    listOf(
        "com.ss.android.ugc.aweme.legoImp.task.ScreenShotTaskHolder\$BootFinish",
        "com.ss.android.ugc.aweme.legoImp.task.ScreenShotFeedbackTaskHolder\$BootFinish",
        "com.ss.android.ugc.aweme.legoImpl.task.ScreenShotTask",
        "com.ss.android.ugc.aweme.legoImpl.task.ScreenShotFeedbackTask",
        "com.ss.android.ugc.aweme.legoImp.task.ScreenRecordingMonitorInitTask",
        "com.ss.android.ugc.aweme.im.sharepanel.impl.screenshotshare.InternalShareScreenshotTask",
        "com.ss.android.ugc.aweme.im.sharepanel.impl.screenshotshare.InternalShareScreenshotTaskHolder\$BootFinish",
    ).forEach { cls ->
        hookAllByNameConst(cls, "run", null)
    }
    hookAllByNameConst("com.ss.android.ugc.aweme.feedback.screenshot.ScreenShotFeedbackService", "onShot", false)
}

val DisableHistoryRecordingPatch = patch(
    name = "Disable Watch History",
    description = "Prevents TikTok from recording your video watch history.",
    use = false,
) {
    runCatching {
        Fingerprint(returnType = "V", strings = listOf("aweme/v1/history/write")).hookMethod {
            before { param ->
                if ((param.method as? java.lang.reflect.Method)?.returnType == Void.TYPE) {
                    param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "TikTok: DisableHistory.Record skipped" } }
}

val UnifiedTelemetryTrackerSilencerPatch = patch(
    name = "Disable Telemetry & Trackers",
    description = "Silences analytics, crash telemetry, and tracking uploads.",
    use = false,
) {
    hookAllByNameConst("com.ss.android.common.applog.AppLog", "onEvent", null)
    hookAllByNameConst("com.ss.android.ugc.aweme.common.MobClick", "onEvent", null)
}
