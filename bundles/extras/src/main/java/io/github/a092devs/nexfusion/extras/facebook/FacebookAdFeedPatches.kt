package io.github.a092devs.nexfusion.extras.facebook

import app.morphe.extension.facebook.ads.AudienceNetwork
import app.morphe.extension.facebook.ads.MarketplaceAdFilter
import app.morphe.extension.facebook.ads.ProfileAdFilter
import app.morphe.extension.facebook.ads.ReelsAdFilter
import app.morphe.extension.facebook.feed.FeedFilter
import app.morphe.extension.facebook.settings.Settings
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import io.github.a092devs.nexfusion.patch
import org.luckypray.dexkit.query.enums.StringMatchType
import java.util.concurrent.atomic.AtomicBoolean

private val fb_addNewEdgeMethods = findMethodListDirect {
    findMethod {
        matcher {
            name = "addNewEdgeToCollection"
            returnType = "boolean"
        }
    }
}

private val fb_feedUnitGetters = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass = "com.facebook.graphql.model.GraphQLFeedUnitEdge"
            paramCount = 0
            usingStrings(listOf("inflateFeedUnit"), StringMatchType.Contains)
        }
    }
}

private val fbFeedFilterHooked = AtomicBoolean(false)

internal fun PatchExecutor.ensureFacebookFeedFilterHook() {
    if (!fbFeedFilterHooked.compareAndSet(false, true)) return
    runCatching {
        val edgeCls = XposedHelpers.findClass("com.facebook.graphql.model.GraphQLFeedUnitEdge", classLoader)
        val catGetter = edgeCls.declaredMethods.firstOrNull {
            it.parameterCount == 0 && it.returnType.name == "com.crossapp.graphql.facebook.enums.GraphQLFeedStoryCategory"
        }?.apply { isAccessible = true }
        val unitGetterName = ::fb_feedUnitGetters.dexMethodList.firstOrNull()?.name
        val unitGetter = (if (unitGetterName != null) {
            edgeCls.declaredMethods.firstOrNull { it.name == unitGetterName && it.parameterCount == 0 }
        } else null) ?: edgeCls.declaredMethods.firstOrNull {
            it.parameterCount == 0 && it.returnType.name == "com.facebook.graphql.model.FeedUnit"
        }
        unitGetter?.isAccessible = true

        val seenClasses = HashSet<String>()
        var hooked = 0
        for (dm in ::fb_addNewEdgeMethods.dexMethodList) {
            if (!seenClasses.add(dm.declaredClassName)) continue
            val mgrCls = runCatching { classLoader.loadClass(dm.declaredClassName) }.getOrNull() ?: continue
            for (m in mgrCls.declaredMethods) {
                if (m.returnType != Boolean::class.javaPrimitiveType) continue
                if (m.parameterTypes.none { it == edgeCls }) continue
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val edge = param.args.firstOrNull { edgeCls.isInstance(it) } ?: return
                            val cat = catGetter?.invoke(edge)
                            val unit = unitGetter?.invoke(edge)
                            if (FeedFilter.hideEdge(cat, unit)) {
                                param.result = false
                            }
                        }
                    },
                )
                hooked++
            }
        }
        PatcherLog.info { "Facebook: FeedFilter chokepoint hooked on $hooked method(s)" }
    }.onFailure {
        PatcherLog.info(it) { "Facebook: FeedFilter chokepoint failed" }
    }
}

internal fun PatchExecutor.ensureFacebookContext() {
    if (app.morphe.extension.shared.Utils.getContext() == null) {
        runCatching { app.morphe.extension.shared.Utils.setContext(appContext) }
            .onFailure { PatcherLog.info(it) { "Facebook: Utils.setContext failed" } }
    }
}

internal fun PatchExecutor.hookAllConst(className: String, methodName: String, value: Any?): Int = runCatching {
    val clazz = XposedHelpers.findClass(className, classLoader)
    var count = 0
    for (m in clazz.declaredMethods) {
        if (m.name == methodName) {
            XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(value))
            count++
        }
    }
    count
}.getOrElse {
    PatcherLog.info(it) { "Facebook: hookAllConst skipped ($className.$methodName)" }
    0
}

internal fun PatchExecutor.hookAll(
    className: String,
    methodName: String,
    onBefore: ((XC_MethodHook.MethodHookParam) -> Unit)? = null,
    onAfter: ((XC_MethodHook.MethodHookParam) -> Unit)? = null,
): Int = runCatching {
    val clazz = XposedHelpers.findClass(className, classLoader)
    var count = 0
    for (m in clazz.declaredMethods) {
        if (m.name == methodName) {
            XposedBridge.hookMethod(
                m,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        onBefore?.invoke(param)
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        onAfter?.invoke(param)
                    }
                },
            )
            count++
        }
    }
    count
}.getOrElse {
    PatcherLog.info(it) { "Facebook: hookAll skipped ($className.$methodName)" }
    0
}

val HideSponsoredPostsPatch = patch(
    name = "Hide sponsored posts",
    description = "Removes sponsored and promoted posts from the Facebook news feed.",
    use = true,
) {
    ensureFacebookContext()
    ensureFacebookFeedFilterHook()
    Settings.HIDE_SPONSORED_POSTS.save(true)
    Settings.HIDE_PROMOTED_POSTS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_sponsored_posts",
        "Hide sponsored posts",
        "Removes sponsored and promoted posts from the news feed.",
        "Ads & Feed",
    ) { enabled ->
        Settings.HIDE_SPONSORED_POSTS.save(enabled)
        Settings.HIDE_PROMOTED_POSTS.save(enabled)
    }
}

val HideSponsoredReelsPatch = patch(
    name = "Hide sponsored reels",
    description = "Removes ads and product banners from Facebook Reels and Watch.",
    use = true,
) {
    ensureFacebookContext()
    Settings.HIDE_SPONSORED_REELS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_sponsored_reels",
        "Hide sponsored reels",
        "Removes ads and product banners from Reels and Watch.",
        "Ads & Feed",
    ) { Settings.HIDE_SPONSORED_REELS.save(it) }
    runCatching {
        Fingerprint(strings = listOf("VideoHomeInsertAds")).hookMethod {
            before { if (ReelsAdFilter.holdPoolAd()) it.result = null }
        }
    }.onFailure { PatcherLog.info(it) { "Facebook: HideSponsoredReels hook skipped" } }
}

val HideSponsoredStoriesPatch = patch(
    name = "Hide sponsored stories",
    description = "Removes ad cards from the Facebook story viewer.",
    use = true,
) {
    ensureFacebookContext()
    Settings.HIDE_SPONSORED_STORIES.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_sponsored_stories",
        "Hide sponsored stories",
        "Removes ad cards from the story viewer.",
        "Ads & Feed",
    ) { Settings.HIDE_SPONSORED_STORIES.save(it) }
}

val HideSponsoredMarketplaceListingsPatch = patch(
    name = "Hide sponsored Marketplace listings",
    description = "Removes ads and boosted listings from Marketplace feed and search.",
    use = true,
) {
    ensureFacebookContext()
    Settings.HIDE_SPONSORED_MARKETPLACE_LISTINGS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_sponsored_marketplace",
        "Hide sponsored Marketplace",
        "Removes ads and boosted listings from Marketplace.",
        "Ads & Feed",
    ) { Settings.HIDE_SPONSORED_MARKETPLACE_LISTINGS.save(it) }
    runCatching {
        Fingerprint(strings = listOf("MarketplaceSearch")).hookMethod {
            before { if (MarketplaceAdFilter.hidesVideoAd()) it.result = null }
        }
    }.onFailure { PatcherLog.info(it) { "Facebook: HideSponsoredMarketplace hook skipped" } }
}

val HideSponsoredSearchResultsPatch = patch(
    name = "Hide sponsored search results",
    description = "Removes ads from Facebook search results.",
    use = true,
) {
    ensureFacebookContext()
    Settings.HIDE_SPONSORED_SEARCH_RESULTS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_sponsored_search",
        "Hide sponsored search",
        "Removes ads from Facebook search results.",
        "Ads & Feed",
    ) { Settings.HIDE_SPONSORED_SEARCH_RESULTS.save(it) }
}

val HideSponsoredProfilePostsPatch = patch(
    name = "Hide sponsored profile posts",
    description = "Removes ads between posts on profiles and Pages.",
    use = true,
) {
    ensureFacebookContext()
    Settings.HIDE_SPONSORED_PROFILE_POSTS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_sponsored_profile",
        "Hide sponsored profile posts",
        "Removes ads between posts on profiles and Pages.",
        "Ads & Feed",
    ) { Settings.HIDE_SPONSORED_PROFILE_POSTS.save(it) }
}

val DisableAudienceNetworkPatch = patch(
    name = "Disable Audience Network",
    description = "Stops Facebook Audience Network from serving ads inside other apps.",
    use = true,
) {
    ensureFacebookContext()
    AudienceNetwork.keepOff(appContext)
    hookAllConst("com.facebook.ads.AudienceNetworkAds", "isInitialized", false)
    hookAllConst("com.facebook.ads.AudienceNetworkAds", "initialize", null)
}

val BlockAdPrefetchPatch = patch(
    name = "Block background ad prefetch",
    description = "Stops Facebook background jobs that download and rank ads.",
    use = true,
) {
    ensureFacebookContext()
    Settings.MARKETPLACE_SKIP_FEED_PREFETCH.save(true)
    NexFusionFacebookSettings.registerToggle(
        "block_ad_prefetch",
        "Block ad prefetch",
        "Stops background jobs that download and rank ads.",
        "Ads & Feed",
    ) { Settings.MARKETPLACE_SKIP_FEED_PREFETCH.save(it) }
    runCatching {
        Fingerprint(strings = listOf("MarketplaceAd")).hookMethod {
            before { if (MarketplaceAdFilter.holdsPrefetch("")) it.result = true }
        }
    }.onFailure { PatcherLog.info(it) { "Facebook: BlockAdPrefetch hook skipped" } }
}

val BlockInstantGamesAdsPatch = patch(
    name = "Block Instant Games ads",
    description = "Blocks ads inside Facebook Instant Games.",
    use = true,
) {
    ensureFacebookContext()
    Settings.BLOCK_GAME_ADS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "block_games_ads",
        "Block Instant Games ads",
        "Blocks ads inside Facebook Instant Games.",
        "Ads & Feed",
    ) { Settings.BLOCK_GAME_ADS.save(it) }
}

val BlockAdTelemetryPatch = patch(
    name = "Block ad telemetry",
    description = "Stops Facebook ad screenshot monitoring and app install tracking.",
    use = true,
) {
    ensureFacebookContext()
    Settings.HOLD_ANALYTICS_UPLOADS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "block_ad_telemetry",
        "Block ad telemetry",
        "Stops ad screenshot monitoring and install tracking.",
        "Privacy & UI",
    ) { Settings.HOLD_ANALYTICS_UPLOADS.save(it) }
}

val HideAffiliateLinksPatch = patch(
    name = "Hide affiliate product links",
    description = "Removes affiliate shopping cards from reels, feed posts, and comments.",
    use = true,
) {
    ensureFacebookContext()
    Settings.HIDE_AFFILIATE_LINKS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_affiliate_links",
        "Hide affiliate links",
        "Removes affiliate shopping cards from reels and posts.",
        "Ads & Feed",
    ) { Settings.HIDE_AFFILIATE_LINKS.save(it) }
}

val HideSuggestedPostsPatch = patch(
    name = "Hide suggested and promoted posts",
    description = "Removes Suggested for you, People You May Know, and suggested group cards from the feed.",
    use = false,
) {
    ensureFacebookContext()
    ensureFacebookFeedFilterHook()
    Settings.HIDE_SUGGESTED_POSTS.save(true)
    Settings.HIDE_SUGGESTED_FOR_YOU.save(true)
    Settings.HIDE_PEOPLE_YOU_MAY_KNOW.save(true)
    Settings.HIDE_SUGGESTED_GROUPS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_suggested_posts",
        "Hide suggested posts",
        "Removes Suggested for you and PYMK cards from the feed.",
        "Ads & Feed",
    ) { enabled ->
        Settings.HIDE_SUGGESTED_POSTS.save(enabled)
        Settings.HIDE_SUGGESTED_FOR_YOU.save(enabled)
        Settings.HIDE_PEOPLE_YOU_MAY_KNOW.save(enabled)
        Settings.HIDE_SUGGESTED_GROUPS.save(enabled)
    }
}

val HideFeedReelsPatch = patch(
    name = "Hide Reels in the feed",
    description = "Removes Reels rows between posts in the Home feed.",
    use = false,
) {
    ensureFacebookContext()
    ensureFacebookFeedFilterHook()
    Settings.HIDE_FEED_REELS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_feed_reels",
        "Hide Reels in feed",
        "Removes Reels rows between posts in the Home feed.",
        "Ads & Feed",
    ) { Settings.HIDE_FEED_REELS.save(it) }
}

val HideStoriesTrayPatch = patch(
    name = "Hide Stories tray",
    description = "Hides the stories row at the top of the Home feed.",
    use = false,
) {
    ensureFacebookContext()
    Settings.HIDE_TOP_STORIES_TRAY.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_stories_tray",
        "Hide Stories tray",
        "Hides the stories row at the top of the Home feed.",
        "Stories",
    ) { Settings.HIDE_TOP_STORIES_TRAY.save(it) }
}

val HideAiDetectedPostsPatch = patch(
    name = "Hide AI-detected posts",
    description = "Filters posts and reels labeled or detected as AI-generated.",
    use = false,
) {
    ensureFacebookContext()
    ensureFacebookFeedFilterHook()
    Settings.HIDE_AI_DETECTED_POSTS.save(true)
    Settings.HIDE_AI_LABELLED_POSTS.save(true)
    Settings.HIDE_META_AI_FEED_UNITS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_ai_posts",
        "Hide AI-detected posts",
        "Filters AI-generated posts, reels, and Meta AI feed units.",
        "Ads & Feed",
    ) { enabled ->
        Settings.HIDE_AI_DETECTED_POSTS.save(enabled)
        Settings.HIDE_AI_LABELLED_POSTS.save(enabled)
        Settings.HIDE_META_AI_FEED_UNITS.save(enabled)
    }
}

val BlockReturnRefreshPatch = patch(
    name = "Block background-return feed refresh",
    description = "Keeps your place in the feed when returning to Facebook.",
    use = false,
) {
    ensureFacebookContext()
    Settings.BLOCK_RETURN_REFRESH.save(true)
    NexFusionFacebookSettings.registerToggle(
        "block_return_refresh",
        "Block feed auto-refresh",
        "Keeps your place in the feed when returning to Facebook.",
        "Ads & Feed",
    ) { Settings.BLOCK_RETURN_REFRESH.save(it) }
}

val HideSeenPostsPatch = patch(
    name = "Hide seen posts",
    description = "Filters posts you have already scrolled past from future feed loads.",
    use = false,
) {
    ensureFacebookContext()
    ensureFacebookFeedFilterHook()
    Settings.HIDE_SEEN_POSTS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_seen_posts",
        "Hide seen posts",
        "Keeps already-seen posts out of the feed.",
        "Ads & Feed",
    ) { Settings.HIDE_SEEN_POSTS.save(it) }
}

val ShowFullPostTextPatch = patch(
    name = "Show full post text",
    description = "Expands long posts and reel captions automatically without tapping See more.",
    use = false,
) {
    ensureFacebookContext()
    Settings.SHOW_FULL_POST_TEXT.save(true)
    NexFusionFacebookSettings.registerToggle(
        "show_full_post_text",
        "Show full post text",
        "Expands long posts automatically without See more.",
        "Ads & Feed",
    ) { Settings.SHOW_FULL_POST_TEXT.save(it) }
}

val TurnOffAutoTranslationPatch = patch(
    name = "Turn off auto-translation",
    description = "Shows posts, comments, and captions in their original language.",
    use = false,
) {
    ensureFacebookContext()
    Settings.TURN_OFF_AUTO_TRANSLATION.save(true)
    NexFusionFacebookSettings.registerToggle(
        "turn_off_auto_translation",
        "Turn off auto-translation",
        "Shows posts and comments in their original language.",
        "Ads & Feed",
    ) { Settings.TURN_OFF_AUTO_TRANSLATION.save(it) }
}
