package io.github.a092devs.nexfusion.extras.twitter

import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodHook.MethodHookParam
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.HookDsl
import io.github.a092devs.nexfusion.IHook
import io.github.a092devs.nexfusion.IHookCallback
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import io.github.a092devs.nexfusion.patch
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method

// Ported from crimera/piko & kveld9/kveld-extra-morphe-patches (GPL-3.0).

val TwitterRemoveAds = patch(
    name = "Remove Ads",
    description = "Removes promoted posts, trends, and ads from timeline feeds.",
    use = false,
) {
    neutralizeTwitterFlags("ssp_ads_dsp_client_context_enabled")
    installTwitterAdSuppressor()
}

val TwitterUnlockVideoDownloads = patch(
    name = "Unlock Video Downloads",
    description = "Lets you save videos and GIFs with the app's built-in download option without Premium.",
    use = false,
) {
    enableTwitterFlags(
        "allow_video_downloads",
        "allow_download_status",
        "allow_download",
    )
    installVideoDownloadUnlock()
}

val TwitterBlockUpdateScreen = patch(
    name = "Block Update Screen",
    description = "Blocks the outdated app screen and suppresses in-app update prompts on launch.",
    use = false,
) {
    installUpdateScreenBlock()
}

val TwitterBlockTelemetry = patch(
    name = "Block Telemetry & Trackers",
    description = "Redirects Braze, Sentry, Google Ads, Crashlytics and Firebase Analytics endpoints " +
        "to a blackhole address and drops Firebase Performance traces.",
    use = false,
) {
    installTelemetryFilters()
}

val TwitterRemovePremiumUpsell = patch(
    name = "Remove Premium Upsell",
    description = "Removes Premium subscription prompts and verification upsell surfaces across the app.",
    use = false,
) {
    neutralizeTwitterFlags(
        "subscriptions_enabled",
        "subscriptions_upsells_premium_home_nav_enabled",
        "subscriptions_upsells_premium_home_nav_offer_enabled",
        "subscriptions_upsells_get_verified_profile",
        "subscriptions_upsells_get_verified_drawer_card_enabled",
        "subscriptions_upsells_get_verified_drawer_card_discount_enabled",
        "subscriptions_upsells_get_verified_drawer_pill_enabled",
        "subscriptions_upsells_get_verified_profile_card",
        "subscriptions_upsells_get_verified_profile_discount_own_enabled",
        "subscriptions_upsells_get_verified_profile_discount_visitor_enabled",
        "subscriptions_upsells_get_verified_profile_rotation_enabled",
        "subscriptions_upsells_verified_profile_visitor_upsell_enabled",
        "subscriptions_upsells_verified_profile_visitor_upsell_redesign_enabled",
        "subscriptions_upsells_articles_post_composer_promo_variant_enabled",
        "subscriptions_upsells_bookmark_folders_enabled",
        "subscriptions_upsells_highlights_enabled",
        "subscriptions_upsells_quick_display_settings",
        "subscriptions_upsells_home_nav_upgrade_cadence_enabled",
        "subscriptions_upsells_drawer_discount_enabled",
        "subscriptions_upsells_drawer_offer_pill_enabled",
        "subscriptions_upsells_4k_video_upload_composer_enabled",
        "subscriptions_upsells_full_hd_video_upload_composer_enabled",
        "subscriptions_upsells_full_hd_video_upload_discount_enabled",
        "subscriptions_upsells_long_video_upload_composer_enabled",
    )
    installProfileUpsellDisabler()
}

val TwitterControlVideoAutoScroll = patch(
    name = "Control Video Auto Scroll",
    description = "Prevents automatic scrolling to the next video in immersive view.",
    use = false,
) {
    installAutoScrollDisabler()
}

val TwitterDmDebloat = patch(
    name = "DM Debloat",
    description = "Hides call buttons in direct message conversations (disables outgoing DM calls).",
    use = false,
) {
    installDmCallButtonHider()
}

val TwitterPauseSearchSuggestions = patch(
    name = "Pause Search Suggestions",
    description = "Stops persisting search suggestions locally without breaking search.",
    use = false,
) {
    installSearchSuggestionsPauser()
}

val TwitterShowSensitiveMedia = patch(
    name = "Show Sensitive Media",
    description = "Displays sensitive media directly without requiring tap to reveal.",
    use = false,
) {
    installSensitiveMediaDisabler()
}

val TwitterRemoveViewCount = patch(
    name = "Remove View Count",
    description = "Removes public tweet view counters across timelines and tweet detail views.",
    use = false,
) {
    neutralizeTwitterFlags("view_counts_public_visibility_enabled")
}

val TwitterHideTimelineBookmarks = patch(
    name = "Hide Timeline Bookmarks",
    description = "Hides the inline bookmark button from tweet action bars in the timeline.",
    use = false,
) {
    neutralizeTwitterFlags("bookmarks_in_timelines_enabled")
}

val TwitterDisableImmersivePlayer = patch(
    name = "Disable Immersive Player",
    description = "Disables the full-screen vertical swipe video player in explore and timelines.",
    use = false,
) {
    neutralizeTwitterFlags("explore_relaunch_enable_immersive_player_across_twitter")
}

private fun IHook.hookTwitterShareLinks(transform: (String) -> String) {
    runCatching {
        val clipboardManagerCls = classLoader.loadClass("android.content.ClipboardManager")
        for (m in clipboardManagerCls.declaredMethods) {
            if (m.name == "setPrimaryClip") {
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val clip = param.args.firstOrNull() as? android.content.ClipData ?: return
                        if (clip.itemCount > 0) {
                            val text = clip.getItemAt(0)?.text?.toString() ?: return
                            if (text.contains("twitter.com") || text.contains("x.com")) {
                                val updated = transform(text)
                                if (updated != text) {
                                    param.args[0] = android.content.ClipData.newPlainText(
                                        clip.description?.label,
                                        updated,
                                    )
                                }
                            }
                        }
                    }
                })
            }
        }
    }
    runCatching {
        val intentCls = android.content.Intent::class.java
        for (m in intentCls.declaredMethods) {
            if (m.name == "putExtra" &&
                m.parameterTypes.getOrNull(0) == String::class.java &&
                (m.parameterTypes.getOrNull(1) == String::class.java ||
                    m.parameterTypes.getOrNull(1) == CharSequence::class.java)
            ) {
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val key = param.args[0] as? String ?: return
                        if (key == android.content.Intent.EXTRA_TEXT) {
                            val text = param.args[1]?.toString() ?: return
                            if (text.contains("twitter.com") || text.contains("x.com")) {
                                val updated = transform(text)
                                if (updated != text) {
                                    param.args[1] = updated
                                }
                            }
                        }
                    }
                })
            }
        }
    }
}

val TwitterSanitizeShareLinks = patch(
    name = "Sanitize share links",
    description = "Removes tracking query parameters (such as ?s=... and &t=...) when sharing tweets or copying links.",
    use = false,
) {
    hookTwitterShareLinks { text ->
        text.replace(Regex("[?&](s|t|ref_src|ref_url|mx)=[a-zA-Z0-9_-]+"), "")
            .replace("?&", "?")
            .trimEnd('?', '&')
    }
}

val TwitterDisableAutoRefresh = patch(
    name = "Disable timeline auto-refresh",
    description = "Stops the home timeline from refreshing and jumping to the top automatically, and preserves timeline position on startup.",
    use = false,
) {
    neutralizeTwitterFlags(
        "timeline_auto_refresh_enabled",
        "home_timeline_auto_refresh_policy_enabled",
        "android_timeline_auto_refresh_enabled",
        "timeline_auto_refresh_interval",
        "enable_auto_refresh",
        "reschedule_auto_refresh_on_app_foreground",
    )
    enableTwitterFlags("pause_auto_refresh_on_app_background")
    zeroTwitterIntFlags(
        "android_xlite_home_timeline_start_trim_entries_to_keep",
        "android_xlite_home_timeline_start_trim_min_entries",
    )
}

val TwitterHideGrok = patch(
    name = "Hide Grok",
    description = "Hides Grok tab, drawer entry, and related AI shortcuts.",
    use = false,
) {
    enableHideAllGrokFlags()
    neutralizeTwitterFlags(
        "grok_enabled",
        "grok_tab_enabled",
        "grok_drawer_enabled",
        "grok_button_enabled",
        "grok_share_sheet_enabled",
        "grok_chat_enabled",
        "grok_lite_for_x_premium",
        "grok_lite_synthetic_enabled",
        "grok_modelselector_enabled",
        "grok_bot_upsell",
        "grok_feed_enabled",
        "grok_summarize_enabled",
        "grok_post_analysis_enabled",
        "grok_analyze_post_enabled",
        "android_grok_tab_enabled",
        "android_grok_drawer_enabled",
        "android_grok_analyze_button_enabled",
    )
    installGrokViewHider()
}

private fun IHook.installGrokViewHider() {
    runCatching {
        val attachedRoots = java.util.Collections.newSetFromMap(java.util.WeakHashMap<android.view.View, Boolean>())
        fun hideGrokViews(view: android.view.View) {
            if (view.visibility == android.view.View.GONE) return
            val desc = view.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
            if (desc == "grok" || desc.contains("explain this post with grok") || desc.contains("grok")) {
                view.visibility = android.view.View.GONE
                val parent = view.parent as? android.view.ViewGroup
                if (parent != null && parent.childCount <= 2 && parent.isClickable) {
                    parent.visibility = android.view.View.GONE
                }
                return
            }
            if (view is android.view.ViewGroup) {
                for (i in 0 until view.childCount) {
                    hideGrokViews(view.getChildAt(i))
                }
            }
        }
        val onResume = android.app.Activity::class.java.getDeclaredMethod("onResume").apply { isAccessible = true }
        XposedBridge.hookMethod(
            onResume,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? android.app.Activity ?: return
                    val decor = activity.window?.decorView ?: return
                    decor.post { hideGrokViews(decor) }
                    if (attachedRoots.add(decor)) {
                        decor.viewTreeObserver.addOnGlobalLayoutListener {
                            hideGrokViews(decor)
                        }
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "NexFusion: Grok view hider hook skipped" } }
}

val TwitterCustomSharingDomain = patch(
    name = "Custom sharing domain",
    description = "Rewrites shared x.com and twitter.com links to fxtwitter.com for rich video and photo embeds in Discord and Telegram.",
    use = false,
) {
    hookTwitterShareLinks { text ->
        text.replace("https://twitter.com", "https://fxtwitter.com")
            .replace("https://www.twitter.com", "https://fxtwitter.com")
            .replace("https://x.com", "https://fxtwitter.com")
            .replace("https://www.x.com", "https://fxtwitter.com")
    }
}

val TwitterPatches = arrayOf(
    TwitterRemoveAds,
    TwitterUnlockVideoDownloads,
    TwitterBlockUpdateScreen,
    TwitterBlockTelemetry,
    TwitterRemovePremiumUpsell,
    TwitterControlVideoAutoScroll,
    TwitterDmDebloat,
    TwitterPauseSearchSuggestions,
    TwitterShowSensitiveMedia,
    TwitterRemoveViewCount,
    TwitterHideTimelineBookmarks,
    TwitterDisableImmersivePlayer,
    TwitterSanitizeShareLinks,
    TwitterDisableAutoRefresh,
    TwitterHideGrok,
    TwitterCustomSharingDomain,
)

// ---- Remove Ads ---------------------------------------------------------------------------------

/** X 12.38+'s unified presenter funnel descriptor. */
private const val PRESENTER_FUNNEL_DESCRIPTOR_12_38 =
    "Lcom/x/urt/b;->a:(ILcom/x/models/timelines/items/o0;Lcom/x/navigation/no;" +
        "Lcom/x/repositories/urt/w1;Lcom/x/urt/y0;)Lcom/x/presenter/a;"

/** X 12.37.2's unified presenter funnel descriptor. */
private const val PRESENTER_FUNNEL_DESCRIPTOR_12_37 =
    "Lcom/x/urt/b;->a:(ILcom/x/models/timelines/items/o0;Lcom/x/navigation/go;" +
        "Lcom/x/repositories/urt/u1;Lcom/x/urt/t0;)Lcom/x/presenter/a;"

/** X 12.35's unified presenter funnel; every feed resolves item presenters through it. */
private const val PRESENTER_FUNNEL_DESCRIPTOR =
    "Lcom/x/urt/b;->a:(ILcom/x/models/timelines/items/o0;Lcom/x/navigation/in;" +
        "Lcom/x/repositories/urt/r1;Lcom/x/urt/x0;)Lcom/x/presenter/a;"

/** The Quick Promote tray composable the upstream patch drops. */
private const val QUICK_PROMOTE_DESCRIPTOR =
    "Lcom/x/urt/items/post/quickpromote/b;->a:(Lkotlin/jvm/functions/Function0;" +
        "Lkotlin/jvm/functions/Function0;Lcom/x/quickpromote/j0;Landroidx/compose/runtime/Composer;I)V"

/** The Google Mobile Ads initializer coroutine the upstream patch fails early. */
private const val MOBILE_ADS_INIT_DESCRIPTOR =
    "Lcom/x/googlessp/init/b;->a:(Lkotlin/coroutines/jvm/internal/ContinuationImpl;)Ljava/lang/Object;"

private val twitter_presenterFunnelMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { className("com.x.urt.", StringMatchType.StartsWith) }
            returnType = "com.x.presenter.a"
            paramCount = 5
        }
    }
}

private val twitter_quickPromoteMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { className("com.x.urt.items.post.quickpromote.", StringMatchType.StartsWith) }
            name = "a"
            paramCount = 5
        }
    }
}

private val twitter_googleSspInitMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { className("com.x.googlessp.init.", StringMatchType.StartsWith) }
            name = "a"
            returnType = "java.lang.Object"
            paramCount = 1
        }
    }
}

private fun PatchExecutor.installTwitterAdSuppressor() {
    val filter = TwitterAdFilter(classLoader)
    val missing = filter.missingProbeClasses()
    if (missing.isNotEmpty()) {
        PatcherLog.info { "NexFusion: X promoted-item probes not found in this build: ${missing.joinToString()}" }
    }

    // 1. JSON-layer ad filtering (stable across releases, immune to obfuscated presenter shifts)
    val jsonEntryClasses = listOf(
        "com.twitter.model.json.timeline.urt.JsonTimelineEntry\$\$JsonObjectMapper",
        "com.twitter.model.json.timeline.urt.JsonTimelineModuleItem\$\$JsonObjectMapper"
    )
    for (jsonCls in jsonEntryClasses) {
        hookMethodsIfExists(jsonCls, "parse", "JSON timeline entry filter") {
            after = { param ->
                runCatching {
                    val result = param.result ?: return@runCatching
                    val entryId = runCatching {
                        XposedHelpers.getObjectField(result, "a") as? String
                    }.getOrNull() ?: runCatching {
                        XposedHelpers.callMethod(result, "c") as? String
                    }.getOrNull()
                    if (entryId != null) {
                        val isAd = entryId.contains("promoted", ignoreCase = true) ||
                                entryId.contains("rtb", ignoreCase = true) ||
                                entryId.startsWith("superhero", ignoreCase = true) ||
                                entryId.startsWith("eventsummary", ignoreCase = true) ||
                                entryId.startsWith("main-event-", ignoreCase = true) ||
                                entryId.startsWith("pivot", ignoreCase = true)
                        if (isAd) {
                            param.result = null
                        }
                    }
                }
            }
        }
    }

    // 2. UI-layer presenter funnel filtering
    val adSuppressorBlock: HookDsl<IHookCallback>.() -> Unit = {
        before = { param ->
            runCatching {
                val item = param.args.getOrNull(1)
                if (item != null && filter.isPromoted(item)) {
                    val presenter = filter.emptyPresenter()
                    if (presenter != null) {
                        val method = param.method
                        if (method !is Method || method.returnType.isInstance(presenter)) {
                            param.result = presenter
                        }
                    }
                }
            }
        }
    }
    var hookedFunnel = 0
    runCatching {
        for (dm in ::twitter_presenterFunnelMethods.dexMethodList) {
            dm.hookMethod(adSuppressorBlock)
            hookedFunnel++
        }
    }
    if (hookedFunnel == 0) {
        hookedFunnel = hookMethodsIfExists(
            "com.x.urt.g", "a", "presenter funnel (12.46+)",
            shape = { it.size == 5 && it[0] == java.lang.Integer.TYPE },
            block = adSuppressorBlock,
        )
    }
    if (hookedFunnel == 0) {
        hookedFunnel = hookMethodsIfExists(
            "com.x.urt.b", "a", "presenter funnel",
            shape = { it.size == 5 && it[0] == java.lang.Integer.TYPE },
            block = adSuppressorBlock,
        )
    }
    if (hookedFunnel == 0) {
        val presenterType = runCatching { classLoader.loadClass("com.x.presenter.a") }.getOrNull()
        if (presenterType != null) {
            for (ch in 'a'..'z') {
                val clsName = "com.x.urt.$ch"
                val cls = runCatching { classLoader.loadClass(clsName) }.getOrNull() ?: continue
                val matches = cls.declaredMethods.filter { m ->
                    m.parameterTypes.size == 5 &&
                        m.parameterTypes[0] == java.lang.Integer.TYPE &&
                        presenterType.isAssignableFrom(m.returnType)
                }
                if (matches.isNotEmpty()) {
                    matches.map { it.name }.distinct().forEach { mName ->
                        hookedFunnel += hookMethodsIfExists(
                            clsName, mName, "presenter funnel (dynamic)",
                            shape = { it.size == 5 && it[0] == java.lang.Integer.TYPE },
                            block = adSuppressorBlock,
                        )
                    }
                    break
                }
            }
        }
    }
    if (hookedFunnel == 0) {
        hookCatching(PRESENTER_FUNNEL_DESCRIPTOR_12_38, adSuppressorBlock)
        hookCatching(PRESENTER_FUNNEL_DESCRIPTOR_12_37, adSuppressorBlock)
        hookCatching(PRESENTER_FUNNEL_DESCRIPTOR, adSuppressorBlock)
    }
    var hookedQuickPromote = 0
    runCatching {
        for (dm in ::twitter_quickPromoteMethods.dexMethodList) {
            dm.hookMethod { before = { param -> param.result = null } }
            hookedQuickPromote++
        }
    }
    hookedQuickPromote += hookMethodsIfExists("com.x.urt.items.post.quickpromote.b", "a", "quick promote tray") {
        before = { param -> param.result = null }
    }
    if (hookedQuickPromote == 0) {
        hookCatching(QUICK_PROMOTE_DESCRIPTOR) {
            before = { param -> param.result = null }
        }
    }
    var hookedGoogleSsp = 0
    runCatching {
        for (dm in ::twitter_googleSspInitMethods.dexMethodList) {
            dm.hookMethod { before = { param -> param.result = java.lang.Boolean.FALSE } }
            hookedGoogleSsp++
        }
    }
    hookedGoogleSsp += hookMethodsIfExists("com.x.googlessp.init.b", "a", "mobile ads init") {
        before = { param -> param.result = java.lang.Boolean.FALSE }
    }
    if (hookedGoogleSsp == 0) {
        hookCatching(MOBILE_ADS_INIT_DESCRIPTOR) {
            before = { param -> param.result = java.lang.Boolean.FALSE }
        }
    }
}

// ---- Unlock Video Downloads ---------------------------------------------------------------------

private val twitter_mediaDownloadCallers = findMethodListDirect {
    findMethod {
        matcher {
            invokeMethods {
                add {
                    declaredClass = "com.x.media.download.d"
                    name = "c"
                }
            }
        }
    }
}

private val twitter_subscriptionBoolMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { className("com.x.subscriptions.", StringMatchType.StartsWith) }
            returnType = "boolean"
            paramCount = 0
        }
    }
}

private val twitter_downloadableToStringMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { className("com.x.models.", StringMatchType.StartsWith) }
            name = "toString"
            usingStrings(listOf("isDownloadable"), StringMatchType.Contains)
        }
    }
}

private val twitter_fileDownloaderMethods = findMethodListDirect {
    findMethod {
        matcher {
            returnType = "boolean"
            usingStrings(listOf("mediaEntity", "url"), StringMatchType.Contains)
        }
    }
}

private val twitter_mediaOptionsMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("media_options_sheet"), StringMatchType.Contains)
        }
    }
}

private val twitter_allMediaDownloadMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { className("com.x.media.download.", StringMatchType.StartsWith) }
        }
    }
}

private val twitter_downloadStringMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("download_video"), StringMatchType.Contains)
        }
    }
}

private fun PatchExecutor.installVideoDownloadUnlock() {
    // Enable media downloader feature flags and JsonMediaEntity allowDownloadStatus
    runCatching {
        XposedHelpers.findClassIfExists(
            "com.twitter.model.json.core.JsonMediaEntity\$\$JsonObjectMapper",
            classLoader,
        )?.let { mapperCls ->
            XposedBridge.hookAllMethods(mapperCls, "parse", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val res = param.result ?: return
                    runCatching { XposedHelpers.setBooleanField(res, "allowDownloadStatus", true) }
                }
            })
        }
    }

    runCatching {
        for (dm in ::twitter_fileDownloaderMethods.dexMethodList) {
            dm.hookMethod {
                before { param -> param.result = true }
            }
        }
    }

    runCatching {
        for (dm in ::twitter_mediaOptionsMethods.dexMethodList) {
            dm.hookMethod {
                before { TwitterDownloadGate.enterSite() }
                after { TwitterDownloadGate.exitSite() }
            }
        }
    }

    runCatching {
        for (dm in ::twitter_mediaDownloadCallers.dexMethodList) {
            dm.hookMethod {
                before { TwitterDownloadGate.enterSite() }
                after { TwitterDownloadGate.exitSite() }
            }
        }
    }

    runCatching {
        for (dm in ::twitter_allMediaDownloadMethods.dexMethodList) {
            dm.hookMethod {
                before { TwitterDownloadGate.enterSite() }
                after { TwitterDownloadGate.exitSite() }
            }
        }
    }

    runCatching {
        for (dm in ::twitter_downloadStringMethods.dexMethodList) {
            dm.hookMethod {
                before { TwitterDownloadGate.enterSite() }
                after { TwitterDownloadGate.exitSite() }
            }
        }
    }

    // Upstream forces the Premium check to true inside download call sites;
    // the gate marks those methods, so the override only applies while a download surface builds.
    val siteBlock: HookDsl<IHookCallback>.() -> Unit = {
        before = { TwitterDownloadGate.enterSite() }
        after = { TwitterDownloadGate.exitSite() }
    }
    hookMethodsIfExists(
        "com.x.media.n", "b", "media viewer download",
        shape = { it.size == 1 && it[0].name.startsWith("com.x.models.") }, block = siteBlock,
    )
    hookMethodsIfExists(
        "com.x.urt.items.post.k5", "invoke", "post menu download",
        shape = { it.isEmpty() }, block = siteBlock,
    )
    // 12.37+: video tab download method 'f'
    hookMethodsIfExists(
        "com.x.video.tab.d0", "f", "video tab download 12.37+",
        shape = { it.size == 1 && it[0].name.startsWith("com.x.video.tab.") }, block = siteBlock,
    )
    // 12.35: video tab download method 'e'
    hookMethodsIfExists(
        "com.x.video.tab.d0", "e", "video tab download",
        shape = { it.size == 1 && it[0].name.startsWith("com.x.video.tab.") }, block = siteBlock,
    )
    hookMethodsIfExists(
        "com.x.media.download.d", "c", "media download dispatch",
        block = siteBlock,
    )

    var hookedSubscriptions = 0
    runCatching {
        for (dm in ::twitter_subscriptionBoolMethods.dexMethodList) {
            dm.hookMethod {
                after = { param ->
                    if (param.result == false && TwitterDownloadGate.isInsideSite()) param.result = true
                }
            }
            hookedSubscriptions++
        }
    }
    if (hookedSubscriptions == 0) {
        // X 12.35 subscription check
        hookCatching("Lcom/x/subscriptions/q;->g:()Z") {
            after = { param ->
                if (param.result == false && TwitterDownloadGate.isInsideSite()) param.result = true
            }
        }
        // X 12.37+ subscription check (overriding boolean accessors while inside download flow)
        for (subClass in listOf("com.x.subscriptions.p", "com.x.subscriptions.r", "com.x.subscriptions.s", "com.x.subscriptions.t", "com.x.subscriptions.a0")) {
            for (methodName in listOf("c", "f", "g", "h", "i", "l", "m", "n", "o", "p", "q")) {
                hookMethodsIfExists(
                    subClass,
                    methodName,
                    "subscriptions premium check ($subClass.$methodName)",
                    shape = { it.isEmpty() },
                ) {
                    after = { param ->
                        if (param.result == false && TwitterDownloadGate.isInsideSite()) param.result = true
                    }
                }
            }
        }
    }

    // Legacy / shared MediaEntity downloadability flag
    hookAllConstructorsIfExists("com.twitter.model.core.entity.MediaEntity", "MediaEntity isDownloadable") {
        after = { param ->
            val media = param.thisObject
            if (media != null) {
                runCatching { XposedHelpers.setBooleanField(media, "allowDownloadStatus", true) }
            }
        }
    }

    // Force isDownloadable on com.x.models.* media classes resolved dynamically via DexKit
    val hookedModelClasses = HashSet<String>()
    runCatching {
        for (dm in ::twitter_downloadableToStringMethods.dexMethodList) {
            val clsName = dm.declaredClassName
            if (!hookedModelClasses.add(clsName)) continue
            val cls = runCatching { classLoader.loadClass(clsName) }.getOrNull() ?: continue
            val targetField = when {
                cls.declaredFields.any { it.name == "j" && it.type == Boolean::class.javaPrimitiveType } -> "j"
                cls.declaredFields.any { it.name == "g" && it.type == Boolean::class.javaPrimitiveType } -> "g"
                else -> null
            }
            if (targetField != null) {
                installDownloadableFlag(clsName, targetField, clsName.substringAfterLast('.'))
            }
        }
    }
    if (hookedModelClasses.isEmpty()) {
        // X 12.48+:
        installDownloadableFlag("com.x.models.y4", "j", "video (12.48+)")
        installDownloadableFlag("com.x.models.v4", "g", "video meta (12.48+)")
        installDownloadableFlag("com.x.models.s4", "g", "GIF (12.48+)")
        // X 12.37+:
        installDownloadableFlag("com.x.models.v4", "j", "video")
        installDownloadableFlag("com.x.models.p4", "g", "GIF")
        installDownloadableFlag("com.x.models.s4", "g", "video meta")
        // X 12.35 - 12.38:
        installDownloadableFlag("com.x.models.w4", "j", "video (legacy)")
        installDownloadableFlag("com.x.models.q4", "g", "GIF (legacy)")
        installDownloadableFlag("com.x.models.t4", "g", "video meta (legacy)")
    }
}

private fun IHook.installDownloadableFlag(className: String, fieldName: String, label: String) {
    var warned = false
    hookAllConstructorsIfExists(className, "$label isDownloadable") {
        after = { param ->
            val media = param.thisObject
            if (media != null) {
                runCatching { XposedHelpers.setBooleanField(media, fieldName, true) }
                    .onFailure { error ->
                        if (!warned) {
                            warned = true
                            PatcherLog.info(error) { "NexFusion: could not force the $label isDownloadable flag" }
                        }
                    }
            }
        }
    }
}

// ---- Block Update Screen ------------------------------------------------------------------------

/** The outdated-screen gate returning Unit when updates are allowed. */
private const val BLOCKING_UPDATE_DESCRIPTOR =
    "Lcom/apollo/n;->invokeSuspend:(Ljava/lang/Object;)Ljava/lang/Object;"

/** The in-app update prompt call the upstream patch turns into a no-op. */
private const val IN_APP_UPDATE_DESCRIPTOR = "Lcom/x/android/appupdate/f;->a:(Lcom/x/android/appupdate/o;)V"

private fun IHook.installUpdateScreenBlock() {
    val unit = appUnit()
    if (unit == null) {
        PatcherLog.info { "NexFusion: kotlin.Unit unavailable; the outdated app screen cannot be stubbed" }
    } else if (runCatching { classLoader.loadClass("com.apollo.n") }.isSuccess) {
        hookCatching(BLOCKING_UPDATE_DESCRIPTOR) {
            before = { param -> param.result = unit }
        }
    }
    hookMethodsIfExists("com.x.android.appupdate.f", "a", "in-app update legacy") {
        before = { param -> param.result = null }
    }
    hookMethodsIfExists("com.x.android.appupdate.l", "a", "in-app update 12.37+") {
        before = { param -> param.result = null }
    }
    hookMethodsIfExists("com.x.android.appupdate.h", "f", "in-app update 12.48+") {
        before = { param -> param.result = null }
    }
    hookMethodsIfExists("com.x.android.appupdate.h", "g", "in-app update prompt 12.48+") {
        before = { param -> param.result = null }
    }
    hookMethodsIfExists("com.x.android.appupdate.h", "i", "in-app update check 12.48+") {
        before = { param -> param.result = null }
    }
}

// ---- Remove Premium Upsell ----------------------------------------------------------------------

private fun IHook.installProfileUpsellDisabler() {
    // Upstream pins the two trailing boolean constructor parameters of the profile upsell holder
    // (com.x.profile.upsell.k, ctor (ZZZ)V); the (IZ)V synthetic funnels into it.
    hookAllConstructorsIfExists("com.x.profile.upsell.k", "profile upsell") {
        before = { param ->
            val types = param.parameterTypes
            if (types.size == 3 && types.all { it == Boolean::class.javaPrimitiveType }) {
                param.args[1] = false
                param.args[2] = false
            }
        }
    }
}

// ---- Control Video Auto Scroll ------------------------------------------------------------------

private fun IHook.installAutoScrollDisabler() {
    // PersistentVideoSettings (com.x.media.playback.settings.persistent.h): c is isAutoAdvanceEnabled (args[2]).
    hookAllConstructorsIfExists("com.x.media.playback.settings.persistent.h", "video auto scroll") {
        before = { param ->
            val types = param.parameterTypes
            if (types.size >= 4 && (0 until 4).all { types[it] == Boolean::class.javaPrimitiveType }) {
                param.args[2] = false
            }
        }
    }
}

// ---- DM Debloat ---------------------------------------------------------------------------------

private val twitter_dmCallButtonMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { className("com.x.dm.chat.composables.", StringMatchType.StartsWith) }
            name = "d"
            paramCount = 7
        }
    }
}

private fun PatchExecutor.installDmCallButtonHider() {
    var hooked = 0
    runCatching {
        for (dm in ::twitter_dmCallButtonMethods.dexMethodList) {
            val p0 = dm.paramTypeNames.getOrNull(0) ?: continue
            val p1 = dm.paramTypeNames.getOrNull(1) ?: continue
            if (p0.startsWith("com.x.dms.components.chat.") && p1 == "boolean") {
                dm.hookMethod {
                    before { param -> param.args[1] = false }
                }
                hooked++
            }
        }
    }
    if (hooked == 0) {
        hookMethodsIfExists(
            "com.x.dm.chat.composables.r0",
            "d",
            "DM call buttons",
            shape = {
                it.size == 7 && it[0].name == "com.x.dms.components.chat.v4" &&
                    it[1] == Boolean::class.javaPrimitiveType
            },
        ) {
            before = { param -> param.args[1] = false }
        }
    }
}

// ---- Pause Search Suggestions -------------------------------------------------------------------

private const val SEARCH_PERSIST_DESCRIPTOR =
    "Lcom/x/repositories/search/p;->c:(Lcom/x/models/search/r;" +
        "Lkotlin/coroutines/jvm/internal/SuspendLambda;)Ljava/lang/Object;"

private val searchPersistMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass {
                className("com.x.repositories.search.", StringMatchType.StartsWith)
                usingStrings("search_recent_v3")
            }
            name = "c"
            returnType = "java.lang.Object"
            paramCount = 2
        }
    }
}

private fun PatchExecutor.installSearchSuggestionsPauser() {
    // Upstream returns kotlin.Unit at method entry of the persist call, so search still completes
    // without writing the suggestion store.
    val unit = appUnit()
    if (unit == null) {
        PatcherLog.info { "NexFusion: kotlin.Unit unavailable; search suggestions cannot be paused" }
        return
    }
    val hookedDynamic = runCatching {
        val methods = ::searchPersistMethods.dexMethodList
        if (methods.isEmpty()) return@runCatching false
        methods.forEach { dm ->
            dm.hookMethod(object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.result = unit
                }
            })
        }
        true
    }.getOrDefault(false)
    if (!hookedDynamic) {
        hookCatching(SEARCH_PERSIST_DESCRIPTOR) {
            before = { param -> param.result = unit }
        }
    }
}

// ---- Show Sensitive Media -----------------------------------------------------------------------

/** X 12.35's media visibility wrapper; its blur field (a) is left null by the upstream patch. */
private const val BLUR_WRAPPER_CLASS = "com.x.models.interstitial.h"

/** The blur interstitial type the wrapper stores in field a. */
private const val BLUR_INTERSTITIAL_CLASS = "com.x.models.interstitial.e"

private fun IHook.installSensitiveMediaDisabler() {
    // X 12.48+: com.x.models.interstitial.i wraps com.x.models.interstitial.f
    hookAllConstructorsIfExists("com.x.models.interstitial.i", "sensitive media blur (12.48+)") {
        before = { param ->
            val types = param.parameterTypes
            for (index in param.args.indices) {
                if (types.getOrNull(index)?.name == "com.x.models.interstitial.f") param.args[index] = null
            }
        }
    }
    // X 12.35: com.x.models.interstitial.h wraps com.x.models.interstitial.e
    hookAllConstructorsIfExists(BLUR_WRAPPER_CLASS, "sensitive media blur") {
        before = { param ->
            val types = param.parameterTypes
            for (index in param.args.indices) {
                if (types.getOrNull(index)?.name == BLUR_INTERSTITIAL_CLASS) param.args[index] = null
            }
        }
    }

    // Compose sensitive-media presenter: null out blur in MediaVisibilityResults constructors and getter hooks
    hookAllConstructorsIfExists("com.x.models.interstitial.MediaVisibilityResults", "MediaVisibilityResults blur") {
        before = { param ->
            for (i in param.args.indices) {
                param.args[i] = null
            }
        }
    }
    try {
        val visibilityClass = classLoader.loadClass("com.x.models.interstitial.MediaVisibilityResults")
        for (m in visibilityClass.declaredMethods) {
            if (m.name == "getBlurImageInterstitial" || (m.name.startsWith("get") && m.returnType.name.contains("BlurImageInterstitial"))) {
                XposedBridge.hookMethod(m, object : XC_MethodReplacement() {
                    override fun replaceHookedMethod(param: MethodHookParam): Any? = null
                })
            }
        }
    } catch (_: Throwable) {}
}

