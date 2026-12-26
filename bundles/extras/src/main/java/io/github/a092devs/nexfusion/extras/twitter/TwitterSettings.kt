package io.github.a092devs.nexfusion.extras.twitter

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

internal object TwitterPrefs {
    private const val PREF_NAME = "nexfusion_twitter_prefs"
    private const val UI_PREFIX = "ui_"
    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context): SharedPreferences {
        return prefs ?: (context.applicationContext ?: context)
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .also { prefs = it }
    }

    fun getBool(context: Context, key: String, default: Boolean = false): Boolean {
        return init(context).getBoolean("$UI_PREFIX$key", default)
    }

    fun putBool(context: Context, key: String, value: Boolean) {
        init(context).edit().putBoolean("$UI_PREFIX$key", value).apply()
    }

    fun getString(context: Context, key: String, default: String): String {
        return init(context).getString("$UI_PREFIX$key", default) ?: default
    }

    fun putString(context: Context, key: String, value: String) {
        init(context).edit().putString("$UI_PREFIX$key", value).apply()
    }
}

internal object TwitterFeatureState {
    // Ads & Upsells
    @Volatile var removeAds = false
    @Volatile var removePremiumUpsell = false
    @Volatile var hideDiscoverMore = false
    @Volatile var hideWhoToFollow = false
    @Volatile var hideVideosForYou = false
    @Volatile var hideAiPosts = false

    // Timeline & Feed
    @Volatile var disableAutoRefresh = false
    @Volatile var hideNewPostsPill = false
    @Volatile var hideTimelineTabs = false
    @Volatile var hideSpacesBar = false
    @Volatile var hidePostDividers = false
    @Volatile var hideTimelineBookmarks = false
    @Volatile var removeViewCount = false
    @Volatile var hidePostMetrics = false
    @Volatile var hideCommunityNotes = false
    @Volatile var hidePromoteButton = false
    @Volatile var hideLiveThreads = false
    @Volatile var hideBanner = false
    @Volatile var hideNudgeButton = false
    @Volatile var showPollResults = false
    @Volatile var sortRepliesRecent = false

    // Media & Downloads
    @Volatile var unlockVideoDownloads = false
    @Volatile var forceHdVideos = false
    @Volatile var controlVideoAutoScroll = false
    @Volatile var disableImmersivePlayer = false
    @Volatile var enableForcePip = false
    @Volatile var showSensitiveMedia = false
    @Volatile var disableBlur = false

    // Links & Sharing
    @Volatile var sanitizeShareLinks = false
    @Volatile var customSharingDomain = false
    @Volatile var sharingDomainValue = "fxtwitter.com"

    // UI & Customization
    @Volatile var hideGrok = false
    @Volatile var hideComposeButton = false
    @Volatile var hideFabMenuButtons = false
    @Volatile var hideNavbarBadges = false
    @Volatile var disableChirpFont = false
    @Volatile var unlockColorCustomization = false
    @Volatile var selectableText = false
    @Volatile var defaultMediaTabPhotos = false
    @Volatile var restoreLegacyFollowerLists = false
    @Volatile var hidePostDetailAuthorActions = false

    // Privacy & Misc
    @Volatile var blockTelemetry = false
    @Volatile var blockUpdateScreen = false
    @Volatile var dmDebloat = false
    @Volatile var pauseSearchSuggestions = false
    @Volatile var enableUndoPosts = false
    @Volatile var qualityOfLifeFlags = false
    @Volatile var forceTranslate = false

    fun syncFromPrefs(context: Context) {
        removeAds = TwitterPrefs.getBool(context, "remove_ads")
        removePremiumUpsell = TwitterPrefs.getBool(context, "remove_premium_upsell")
        hideDiscoverMore = TwitterPrefs.getBool(context, "hide_discover_more")
        hideWhoToFollow = TwitterPrefs.getBool(context, "hide_who_to_follow")
        hideVideosForYou = TwitterPrefs.getBool(context, "hide_videos_for_you")
        hideAiPosts = TwitterPrefs.getBool(context, "hide_ai_posts")

        disableAutoRefresh = TwitterPrefs.getBool(context, "disable_auto_refresh")
        hideNewPostsPill = TwitterPrefs.getBool(context, "hide_new_posts_pill")
        hideTimelineTabs = TwitterPrefs.getBool(context, "hide_timeline_tabs")
        hideSpacesBar = TwitterPrefs.getBool(context, "hide_spaces_bar")
        hidePostDividers = TwitterPrefs.getBool(context, "hide_post_dividers")
        hideTimelineBookmarks = TwitterPrefs.getBool(context, "hide_timeline_bookmarks")
        removeViewCount = TwitterPrefs.getBool(context, "remove_view_count")
        hidePostMetrics = TwitterPrefs.getBool(context, "hide_post_metrics")
        hideCommunityNotes = TwitterPrefs.getBool(context, "hide_community_notes")
        hidePromoteButton = TwitterPrefs.getBool(context, "hide_promote_button")
        hideLiveThreads = TwitterPrefs.getBool(context, "hide_live_threads")
        hideBanner = TwitterPrefs.getBool(context, "hide_banner")
        hideNudgeButton = TwitterPrefs.getBool(context, "hide_nudge_button")
        showPollResults = TwitterPrefs.getBool(context, "show_poll_results")
        sortRepliesRecent = TwitterPrefs.getBool(context, "sort_replies_recent")

        unlockVideoDownloads = TwitterPrefs.getBool(context, "unlock_video_downloads")
        forceHdVideos = TwitterPrefs.getBool(context, "force_hd_videos")
        controlVideoAutoScroll = TwitterPrefs.getBool(context, "control_video_auto_scroll")
        disableImmersivePlayer = TwitterPrefs.getBool(context, "disable_immersive_player")
        enableForcePip = TwitterPrefs.getBool(context, "enable_force_pip")
        showSensitiveMedia = TwitterPrefs.getBool(context, "show_sensitive_media")
        disableBlur = TwitterPrefs.getBool(context, "disable_blur")

        sanitizeShareLinks = TwitterPrefs.getBool(context, "sanitize_share_links")
        customSharingDomain = TwitterPrefs.getBool(context, "custom_sharing_domain")
        sharingDomainValue = TwitterPrefs.getString(context, "sharing_domain_value", "fxtwitter.com")
            .trim()
            .removePrefix("https://")
            .removePrefix("http://")
            .trimEnd('/')
            .ifEmpty { "fxtwitter.com" }

        hideGrok = TwitterPrefs.getBool(context, "hide_grok")
        hideComposeButton = TwitterPrefs.getBool(context, "hide_compose_button")
        hideFabMenuButtons = TwitterPrefs.getBool(context, "hide_fab_menu_buttons")
        hideNavbarBadges = TwitterPrefs.getBool(context, "hide_navbar_badges")
        disableChirpFont = TwitterPrefs.getBool(context, "disable_chirp_font")
        unlockColorCustomization = TwitterPrefs.getBool(context, "unlock_color_customization")
        selectableText = TwitterPrefs.getBool(context, "selectable_text")
        defaultMediaTabPhotos = TwitterPrefs.getBool(context, "default_media_tab_photos")
        restoreLegacyFollowerLists = TwitterPrefs.getBool(context, "restore_legacy_follower_lists")
        hidePostDetailAuthorActions = TwitterPrefs.getBool(context, "hide_post_detail_author_actions")

        blockTelemetry = TwitterPrefs.getBool(context, "block_telemetry")
        blockUpdateScreen = TwitterPrefs.getBool(context, "block_update_screen")
        dmDebloat = TwitterPrefs.getBool(context, "dm_debloat")
        pauseSearchSuggestions = TwitterPrefs.getBool(context, "pause_search_suggestions")
        enableUndoPosts = TwitterPrefs.getBool(context, "enable_undo_posts")
        qualityOfLifeFlags = TwitterPrefs.getBool(context, "quality_of_life_flags")
        forceTranslate = TwitterPrefs.getBool(context, "force_translate")
    }
}

internal object TwitterSettingsInjector {
    private const val MENU_ITEM_ID = 0x7F902001
    private val installed = AtomicBoolean(false)
    private val hookedActivities = Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())

    fun ensureHooked(classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return

        runCatching {
            val menuHook = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val menu = param.args.firstOrNull() as? Menu ?: return
                    attachMenuItem(activity, menu)
                }
            }
            XposedBridge.hookAllMethods(Activity::class.java, "onCreateOptionsMenu", menuHook)
            XposedBridge.hookAllMethods(Activity::class.java, "onPrepareOptionsMenu", menuHook)

            XposedBridge.hookAllMethods(
                Activity::class.java,
                "onResume",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        if (!hookedActivities.add(activity)) return
                        val decor = activity.window?.decorView ?: return
                        decor.post {
                            injectToolbarMenuItem(activity, decor)
                            if (activity.javaClass.name.contains("MainActivity", ignoreCase = true)) {
                                attachTopBarLongPressTrigger(activity)
                            }
                        }
                    }
                },
            )

            val prefFragCls = XposedHelpers.findClassIfExists(
                "androidx.preference.PreferenceFragmentCompat",
                classLoader,
            )
            if (prefFragCls != null) {
                XposedBridge.hookAllMethods(
                    prefFragCls,
                    "onViewCreated",
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val fragment = param.thisObject ?: return
                            val activity = runCatching {
                                fragment.javaClass.getMethod("getActivity").invoke(fragment) as? Activity
                            }.getOrNull() ?: return
                            val screen = runCatching {
                                fragment.javaClass.getMethod("getPreferenceScreen").invoke(fragment)
                            }.getOrNull() ?: return
                            val findPref = runCatching {
                                screen.javaClass.getMethod("findPreference", CharSequence::class.java)
                                    .invoke(screen, "nexfusion_twitter_settings")
                            }.getOrNull()
                            if (findPref != null) return

                            val prefCls = XposedHelpers.findClassIfExists(
                                "androidx.preference.Preference",
                                classLoader,
                            ) ?: return
                            val pref = runCatching {
                                prefCls.getConstructor(Context::class.java).newInstance(activity)
                            }.getOrNull() ?: return
                            runCatching {
                                prefCls.getMethod("setKey", String::class.java)
                                    .invoke(pref, "nexfusion_twitter_settings")
                                prefCls.getMethod("setTitle", CharSequence::class.java)
                                    .invoke(pref, "NexFusion")
                                prefCls.getMethod("setSummary", CharSequence::class.java)
                                    .invoke(pref, "Configure X (Twitter) patches & tweaks")
                                prefCls.getMethod("setOrder", Int::class.javaPrimitiveType)
                                    .invoke(pref, -1000)
                                val listenerCls = prefCls.declaredClasses.firstOrNull {
                                    it.simpleName == "OnPreferenceClickListener"
                                } ?: XposedHelpers.findClassIfExists(
                                    "androidx.preference.Preference\$OnPreferenceClickListener",
                                    classLoader,
                                )
                                if (listenerCls != null) {
                                    val proxy = java.lang.reflect.Proxy.newProxyInstance(
                                        classLoader,
                                        arrayOf(listenerCls),
                                    ) { _, _, _ ->
                                        showSettingsDialog(activity)
                                        true
                                    }
                                    prefCls.getMethod("setOnPreferenceClickListener", listenerCls)
                                        .invoke(pref, proxy)
                                }
                                screen.javaClass.getMethod("addPreference", prefCls)
                                    .invoke(screen, pref)
                            }
                        }
                    },
                )
            }
        }.onFailure { PatcherLog.error(it) { "X: NexFusion settings injection failed" } }
    }

    private fun attachTopBarLongPressTrigger(activity: Activity) {
        val window = activity.window ?: return
        val existingCb = window.callback ?: return
        if (existingCb.javaClass.name.contains("Proxy")) return

        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val dp = { v: Float -> DialogLayoutHelper.dp(activity, v) }
        val touchSlop = android.view.ViewConfiguration.get(activity).scaledTouchSlop.toFloat()

        var downX = 0f
        var downY = 0f
        var active = false
        var triggered = false
        val longPressRunnable = Runnable {
            if (active && !activity.isFinishing && !activity.isDestroyed) {
                triggered = true
                active = false
                val cancel = MotionEvent.obtain(
                    android.os.SystemClock.uptimeMillis(),
                    android.os.SystemClock.uptimeMillis(),
                    MotionEvent.ACTION_CANCEL,
                    downX,
                    downY,
                    0,
                )
                runCatching { existingCb.dispatchTouchEvent(cancel) }
                cancel.recycle()
                showSettingsDialog(activity)
            }
        }

        val proxy = java.lang.reflect.Proxy.newProxyInstance(
            Window.Callback::class.java.classLoader,
            arrayOf(Window.Callback::class.java),
        ) { _, method, args ->
            if (method.name == "dispatchTouchEvent" && args != null && args.isNotEmpty()) {
                val event = args[0] as? MotionEvent
                if (event != null) {
                    when (event.actionMasked) {
                        MotionEvent.ACTION_DOWN -> {
                            triggered = false
                            active = false
                            if (isTouchInProfileIcon(activity, event.rawX, event.rawY, dp(12f))) {
                                downX = event.rawX
                                downY = event.rawY
                                active = true
                                mainHandler.postDelayed(longPressRunnable, 550L)
                            }
                        }
                        MotionEvent.ACTION_MOVE -> {
                            if (active) {
                                val dx = kotlin.math.abs(event.rawX - downX)
                                val dy = kotlin.math.abs(event.rawY - downY)
                                if (dx > touchSlop || dy > touchSlop) {
                                    active = false
                                    mainHandler.removeCallbacks(longPressRunnable)
                                }
                            }
                        }
                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                            active = false
                            mainHandler.removeCallbacks(longPressRunnable)
                            if (triggered) {
                                triggered = false
                                return@newProxyInstance true
                            }
                        }
                    }
                }
            }
            if (args == null) method.invoke(existingCb) else method.invoke(existingCb, *args)
        } as Window.Callback
        window.callback = proxy
    }

    private fun isTouchInProfileIcon(activity: Activity, rawX: Float, rawY: Float, extraPadPx: Int): Boolean {
        return runCatching {
            val decor = activity.window?.decorView ?: return@runCatching false
            val dm = activity.resources.displayMetrics
            val statusTop = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                decor.rootWindowInsets?.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars())?.top ?: 0
            } else {
                0
            }
            val tv = TypedValue()
            val actionBarH = if (activity.theme.resolveAttribute(android.R.attr.actionBarSize, tv, true)) {
                TypedValue.complexToDimensionPixelSize(tv.data, dm)
            } else {
                DialogLayoutHelper.dp(activity, 56f)
            }
            rawY >= statusTop && rawY <= statusTop + actionBarH + extraPadPx && rawX <= dm.widthPixels * 0.25f
        }.getOrDefault(false)
    }

    private fun attachMenuItem(activity: Activity, menu: Menu) {
        if (menu.findItem(MENU_ITEM_ID) != null) return
        val item = menu.add(0, MENU_ITEM_ID, 9999, "NexFusion")
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        item.setOnMenuItemClickListener {
            showSettingsDialog(activity)
            true
        }
    }

    private fun injectToolbarMenuItem(activity: Activity, view: View) {
        val clsName = view.javaClass.name
        if (clsName == "androidx.appcompat.widget.Toolbar" || clsName == "android.widget.Toolbar") {
            val menu = runCatching { view.javaClass.getMethod("getMenu").invoke(view) as? Menu }.getOrNull()
            if (menu != null) {
                attachMenuItem(activity, menu)
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                injectToolbarMenuItem(activity, view.getChildAt(i))
            }
        }
    }

    private data class OptionItem(
        val key: String,
        val title: String,
        val summary: String,
        val detail: String,
    )

    private data class SectionSpec(
        val title: String,
        val items: List<OptionItem>,
    )

    fun showSettingsDialog(activity: Activity) {
        val ctx: Context = activity
        val sp = TwitterPrefs.init(ctx)
        val palette = DialogLayoutHelper.appNativePalette(
            context = ctx,
            bgLight = Color.WHITE,
            bgDark = Color.BLACK,
            cardLight = Color.rgb(247, 249, 249),
            cardDark = Color.rgb(22, 24, 28),
            headerLight = Color.rgb(15, 20, 25),
            headerDark = Color.rgb(22, 24, 28),
            textPriLight = Color.rgb(15, 20, 25),
            textPriDark = Color.rgb(231, 233, 234),
            textSecLight = Color.rgb(83, 100, 113),
            textSecDark = Color.rgb(113, 118, 123),
            accentLight = Color.rgb(29, 155, 240),
            accentDark = Color.rgb(29, 155, 240),
            dividerLight = Color.rgb(239, 243, 244),
            dividerDark = Color.rgb(47, 51, 54),
        )
        val dp = { v: Float -> DialogLayoutHelper.dp(ctx, v) }
        val typeface = Typeface.DEFAULT

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(ctx, 0.85f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.bgColor)
                cornerRadius = dp(20f).toFloat()
            }
        }

        // Header
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.headerBg)
                val r = dp(20f).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(20f), dp(18f), dp(20f), dp(14f))
        }
        header.addView(TextView(ctx).apply {
            text = "NexFusion"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(ctx).apply {
            text = "X (Twitter) • Settings"
            textSize = 12.5f
            setTextColor(Color.argb(210, 255, 255, 255))
            setPadding(0, dp(2f), 0, 0)
        })
        root.addView(header)

        val searchWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(4f))
        }
        val searchBox = EditText(ctx).apply {
            hint = "Search X options..."
            setHintTextColor(palette.textSecondary)
            setTextColor(palette.textPrimary)
            textSize = 14f
            isSingleLine = true
            background = GradientDrawable().apply {
                setColor(palette.cardColor)
                cornerRadius = dp(12f).toFloat()
                setStroke(1, palette.dividerColor)
            }
            setPadding(dp(12f), dp(9f), dp(12f), dp(9f))
        }
        searchWrap.addView(io.github.a092devs.nexfusion.extras.shared.SearchClearHelper.wrap(searchBox, palette.textSecondary))
        root.addView(searchWrap)

        // Scrollable options list
        val scroll = ScrollView(ctx)
        val content = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(14f))
        }
        content.addView(DialogLayoutHelper.createHintBanner(ctx, palette))

        val sections = listOf(
            SectionSpec(
                "Ads & Upsells",
                listOf(
                    OptionItem("remove_ads", "Remove Ads", "Hide promoted posts, trends & ads", "Suppresses promoted posts, trends, and timeline ad entries."),
                    OptionItem("remove_premium_upsell", "Remove Premium Upsell", "Hide Premium & verified prompts", "Removes Premium subscription cards, pills, and upsells across profile, drawer, and composer."),
                    OptionItem("hide_discover_more", "Hide Discover More", "Hide Discover More feed module", "Removes 'Discover more' recommendation shelves."),
                    OptionItem("hide_who_to_follow", "Hide Who to Follow", "Hide Who to Follow suggestions", "Removes 'Who to follow' recommendation modules in timelines."),
                    OptionItem("hide_videos_for_you", "Hide Videos for You", "Hide Videos for You cards", "Suppresses 'Videos for you' timeline carousels."),
                    OptionItem("hide_ai_posts", "Hide AI-Generated Posts", "Hide AI-generated labels/cards", "Suppresses AI-generated post modules where flagged."),
                ),
            ),
            SectionSpec(
                "Timeline & Feed",
                listOf(
                    OptionItem("disable_auto_refresh", "Disable Auto Refresh", "Keep timeline scroll position", "Stops automatic timeline refresh on launch/resume."),
                    OptionItem("hide_new_posts_pill", "Hide New Posts Pill", "Hide floating 'New posts' pill", "Prevents the new-posts pill from popping up over the feed."),
                    OptionItem("hide_timeline_tabs", "Hide Timeline Tabs Bar", "Hide For You / Following bar", "Hides the top timeline switcher tab bar."),
                    OptionItem("hide_spaces_bar", "Hide Spaces Bar", "Hide live audio Spaces bar", "Removes the Spaces bar from the top of the home feed."),
                    OptionItem("hide_post_dividers", "Hide Post Dividers", "Hide thin lines between posts", "Removes horizontal dividers between timeline posts."),
                    OptionItem("hide_timeline_bookmarks", "Hide Timeline Bookmarks", "Hide bookmark button on posts", "Hides the bookmark icon in inline timeline action bars."),
                    OptionItem("remove_view_count", "Remove View Count", "Hide post view counts", "Removes view count numbers from posts."),
                    OptionItem("hide_post_metrics", "Hide Post Metrics", "Hide reply/repost/like counts", "Hides engagement metric counts on timeline posts."),
                    OptionItem("hide_community_notes", "Hide Community Notes", "Hide Birdwatch/Community Notes", "Suppresses Community Notes banners and prompts."),
                    OptionItem("hide_promote_button", "Hide Promote Button", "Hide Quick Promote on posts", "Hides the Promote button and Quick Promote tray."),
                    OptionItem("hide_live_threads", "Hide Live Threads", "Hide live thread banners", "Suppresses live thread cards and banners."),
                    OptionItem("hide_banner", "Hide Feed Banners", "Hide promotional feed banners", "Hides inline feed banners and prompts."),
                    OptionItem("hide_nudge_button", "Hide Nudge Buttons", "Hide reply nudge prompts", "Hides compose/reply nudge prompts."),
                    OptionItem("show_poll_results", "Show Poll Results", "View poll results without voting", "Reveals poll percentages before casting a vote."),
                    OptionItem("sort_replies_recent", "Sort Replies by Recent", "Default reply sort to Recent", "Switches default reply sorting from Relevance to Recency."),
                ),
            ),
            SectionSpec(
                "Media & Downloads",
                listOf(
                    OptionItem("unlock_video_downloads", "Unlock Video Downloads", "Download videos/GIFs without Premium", "Enables the native video/GIF download option for all accounts."),
                    OptionItem("force_hd_videos", "Force HD Videos", "Prefer highest video quality", "Enables HD video playback flags by default."),
                    OptionItem("control_video_auto_scroll", "Disable Video Auto-Scroll", "Stop auto-advancing immersive videos", "Prevents immersive video feed from auto-scrolling to the next clip."),
                    OptionItem("disable_immersive_player", "Disable Immersive Player", "Use classic video player", "Disables the TikTok-style immersive video player."),
                    OptionItem("enable_force_pip", "Enable Force PiP", "Allow Picture-in-Picture playback", "Enables Picture-in-Picture mode for video playback."),
                    OptionItem("show_sensitive_media", "Show Sensitive Media", "Bypass sensitive media warnings", "Automatically reveals sensitive media warnings in timelines."),
                    OptionItem("disable_blur", "Disable Media Blur", "Remove blur on sensitive/NSFW media", "Disables client-side media blur overlays."),
                ),
            ),
            SectionSpec(
                "Links & Sharing",
                listOf(
                    OptionItem("sanitize_share_links", "Sanitize Share Links", "Strip ?s= &t= tracking params", "Removes tracking parameters when copying or sharing links."),
                    OptionItem("custom_sharing_domain", "Custom Sharing Domain", "Rewrite x.com links for embeds", "Rewrites shared x.com/twitter.com links to your chosen embed domain (e.g. fxtwitter.com)."),
                ),
            ),
            SectionSpec(
                "UI & Customization",
                listOf(
                    OptionItem("hide_grok", "Hide Grok AI", "Hide Grok tab, drawer & buttons", "Disables Grok AI feature flags and hides Grok UI entries."),
                    OptionItem("hide_compose_button", "Hide Compose Button", "Hide floating '+' compose button", "Hides the floating post composer button on the home timeline."),
                    OptionItem("hide_fab_menu_buttons", "Hide FAB Menu Buttons", "Hide extra compose FAB options", "Hides secondary FAB menu buttons (Spaces, Photos, etc.)."),
                    OptionItem("hide_navbar_badges", "Hide Nav Bar Badges", "Hide unread dot/number badges", "Clears notification/unread badges on bottom navigation bar tabs."),
                    OptionItem("disable_chirp_font", "Disable Chirp Font", "Use system default font", "Disables X's custom Chirp typeface."),
                    OptionItem("unlock_color_customization", "Unlock Color Customization", "Unlock Premium app accent colors", "Unlocks custom app icon & theme accent colors."),
                    OptionItem("selectable_text", "Selectable Profile Text", "Make profile name & bio copyable", "Allows long-pressing to select and copy profile names and bios."),
                    OptionItem("default_media_tab_photos", "Default Media Tab: Photos", "Open Photos instead of Videos tab", "Defaults profile Media tab selection to Photos."),
                    OptionItem("restore_legacy_follower_lists", "Restore Legacy Follower Lists", "Use classic followers/following UI", "Restores legacy follower list presentation."),
                    OptionItem("hide_post_detail_author_actions", "Hide Author Follow/DM Actions", "Hide follow/DM pills in post detail", "Removes author follow and message action pills in focal post view."),
                ),
            ),
            SectionSpec(
                "Privacy & Misc",
                listOf(
                    OptionItem("block_telemetry", "Block Telemetry & Trackers", "Blackhole Braze, Sentry & Analytics", "Redirects Braze, Sentry, DoubleClick, and Crashlytics endpoints to 0.0.0.0."),
                    OptionItem("block_update_screen", "Block Update Screen", "Suppress outdated app prompts", "Blocks forced update dialogs and outdated app screens."),
                    OptionItem("dm_debloat", "DM Debloat", "Hide extra DM call/feature clutter", "Simplifies Direct Messages UI by hiding call/upsell clutter."),
                    OptionItem("pause_search_suggestions", "Pause Search Suggestions", "Stop typeahead search suggestions", "Suppresses automatic search suggestions while typing."),
                    OptionItem("enable_undo_posts", "Enable Undo Posts", "Unlock undo-send timer locally", "Enables the Premium Undo Post feature flag locally."),
                    OptionItem("quality_of_life_flags", "Quality of Life Flags", "Unlock bookmark folders, reader & more", "Enables Bookmark Folders, Highlights, and Reader Mode flags."),
                    OptionItem("force_translate", "Force Enable Translate", "Show Translate option on posts", "Enables post translation flags across timelines."),
                ),
            ),
        )

        val sectionContainers = mutableListOf<Pair<LinearLayout, List<Pair<OptionItem, LinearLayout>>>>()

        for (rawSection in sections.sortedBy { it.title.lowercase(Locale.ROOT) }) {
            val section = rawSection.copy(items = rawSection.items.sortedBy { it.title.lowercase(Locale.ROOT) })
            val secWrap = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(8f), 0, dp(4f))
            }
            val secTitle = TextView(ctx).apply {
                text = section.title.uppercase(Locale.ROOT)
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(palette.accent)
                setPadding(dp(6f), dp(4f), dp(6f), dp(6f))
            }
            secWrap.addView(secTitle)

            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(palette.cardColor)
                    cornerRadius = dp(14f).toFloat()
                }
            }

            val rowRefs = mutableListOf<Pair<OptionItem, LinearLayout>>()
            section.items.forEachIndexed { idx, opt ->
                val row = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
                }
                val textCol = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
                textCol.addView(TextView(ctx).apply {
                    text = opt.title
                    textSize = 14.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(palette.textPrimary)
                })
                textCol.addView(TextView(ctx).apply {
                    text = opt.summary
                    textSize = 12f
                    setTextColor(palette.textSecondary)
                    setPadding(0, dp(2f), dp(8f), 0)
                })
                row.addView(textCol)

                val toggle = Switch(ctx).apply {
                    isChecked = TwitterPrefs.getBool(ctx, opt.key, false)
                    thumbTintList = ColorStateList.valueOf(palette.accent)
                    setOnCheckedChangeListener { _, checked ->
                        sp.edit().putBoolean("ui_${opt.key}", checked).apply()
                        TwitterFeatureState.syncFromPrefs(ctx)
                    }
                }
                row.addView(toggle)
                row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
                row.setOnLongClickListener {
                    DialogLayoutHelper.showDetailDialog(activity, palette, typeface, opt.title, opt.detail)
                    true
                }

                card.addView(row)
                if (idx < section.items.lastIndex) {
                    card.addView(View(ctx).apply {
                        setBackgroundColor(palette.dividerColor)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                    })
                }
                rowRefs.add(opt to row)
            }

            // Add editable domain field under Links & Sharing
            if (section.title == "Links & Sharing") {
                card.addView(View(ctx).apply {
                    setBackgroundColor(palette.dividerColor)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                })
                val domainRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14f), dp(10f), dp(14f), dp(12f))
                }
                domainRow.addView(TextView(ctx).apply {
                    text = "Sharing Domain Host"
                    textSize = 13f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(palette.textPrimary)
                    setPadding(0, 0, 0, dp(6f))
                })
                val domainInput = EditText(ctx).apply {
                    setText(TwitterPrefs.getString(ctx, "sharing_domain_value", "fxtwitter.com"))
                    hint = "fxtwitter.com"
                    setTextColor(palette.textPrimary)
                    setHintTextColor(palette.textSecondary)
                    textSize = 13.5f
                    isSingleLine = true
                    background = GradientDrawable().apply {
                        setColor(palette.bgColor)
                        cornerRadius = dp(10f).toFloat()
                        setStroke(1, palette.dividerColor)
                    }
                    setPadding(dp(10f), dp(8f), dp(10f), dp(8f))
                    addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            TwitterPrefs.putString(ctx, "sharing_domain_value", s?.toString().orEmpty())
                            TwitterFeatureState.syncFromPrefs(ctx)
                        }
                    })
                }
                domainRow.addView(domainInput)
                card.addView(domainRow)
            }

            secWrap.addView(card)
            content.addView(secWrap)
            sectionContainers.add(secWrap to rowRefs)
        }

        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        // Live search filtering
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                for ((secWrap, rows) in sectionContainers) {
                    var visibleCount = 0
                    for ((opt, row) in rows) {
                        val match = q.isEmpty() ||
                            opt.title.lowercase(Locale.ROOT).contains(q) ||
                            opt.summary.lowercase(Locale.ROOT).contains(q)
                        row.visibility = if (match) View.VISIBLE else View.GONE
                        if (match) visibleCount++
                    }
                    secWrap.visibility = if (visibleCount > 0) View.VISIBLE else View.GONE
                }
            }
        })

        // Footer buttons
        lateinit var dialog: AlertDialog
        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(dp(16f), dp(10f), dp(16f), dp(14f))
        }
        val closeBtn = TextView(ctx).apply {
            text = "Close"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.textPrimary)
            setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
            setOnClickListener { dialog.dismiss() }
        }
        val restartBtn = TextView(ctx).apply {
            text = "Restart X"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(palette.accent)
                cornerRadius = dp(20f).toFloat()
            }
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            setOnClickListener {
                dialog.dismiss()
                restartApp(activity)
            }
        }
        footer.addView(closeBtn)
        footer.addView(restartBtn)
        root.addView(footer)

        dialog = AlertDialog.Builder(activity).setView(root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, ctx)
    }

    private fun restartApp(activity: Activity) {
        runCatching {
            val pm = activity.packageManager
            val intent = pm.getLaunchIntentForPackage(activity.packageName)
            if (intent != null) {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                activity.startActivity(intent)
            }
            activity.finishAffinity()
            exitProcess(0)
        }.onFailure {
            Toast.makeText(activity, "Please restart X manually to apply changes.", Toast.LENGTH_SHORT).show()
        }
    }
}

internal fun PatchExecutor.installExtraPikoHooks() {
    if (TwitterFeatureState.hideNavbarBadges) {
        runCatching {
            val navTabClasses = listOf(
                "com.twitter.ui.navigation.BottomNavView",
                "com.twitter.ui.navigation.BadgeableTabView",
                "com.x.navigation.TabItemView",
            )
            for (clsName in navTabClasses) {
                val cls = XposedHelpers.findClassIfExists(clsName, classLoader) ?: continue
                XposedBridge.hookAllMethods(
                    cls,
                    "setBadgeNumber",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (param.args.isNotEmpty() && param.args[0] is Int) {
                                param.args[0] = 0
                            }
                        }
                    },
                )
            }
        }.onFailure { PatcherLog.info(it) { "X: hideNavbarBadges hook skipped" } }
    }

    if (TwitterFeatureState.selectableText) {
        runCatching {
            XposedBridge.hookAllMethods(
                TextView::class.java,
                "onAttachedToWindow",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val tv = param.thisObject as? TextView ?: return
                        val idName = runCatching {
                            if (tv.id != View.NO_ID) tv.resources.getResourceEntryName(tv.id) else ""
                        }.getOrDefault("")
                        if (idName == "user_name" || idName == "user_bio" || idName == "profile_description") {
                            tv.setTextIsSelectable(true)
                        }
                    }
                },
            )
        }.onFailure { PatcherLog.info(it) { "X: selectableText hook skipped" } }
    }

    if (TwitterFeatureState.forceHdVideos) {
        enableTwitterFlags(
            "android_video_hd_playback_enabled",
            "media_force_hd_enabled",
            "video_playback_force_hd_enabled",
        )
    }

    if (TwitterFeatureState.forceTranslate) {
        enableTwitterFlags(
            "tweet_translation_enabled",
            "android_tweet_translation_enabled",
            "graphql_tweet_translation_enabled",
        )
    }

    if (TwitterFeatureState.hideCommunityNotes) {
        neutralizeTwitterFlags(
            "birdwatch_consumption_enabled",
            "birdwatch_pivot_enabled",
            "community_notes_enabled",
        )
    }

    if (TwitterFeatureState.hidePromoteButton) {
        neutralizeTwitterFlags(
            "promote_button_enabled",
            "quick_promote_enabled",
            "android_quick_promote_enabled",
        )
    }

    if (TwitterFeatureState.hideLiveThreads) {
        neutralizeTwitterFlags(
            "live_event_timeline_enabled",
            "timeline_live_banner_enabled",
        )
    }

    if (TwitterFeatureState.hideBanner) {
        neutralizeTwitterFlags(
            "home_timeline_banner_enabled",
            "prompt_banner_enabled",
        )
    }

    if (TwitterFeatureState.hideNudgeButton) {
        neutralizeTwitterFlags(
            "nudges_enabled",
            "reply_nudge_enabled",
        )
    }

    if (TwitterFeatureState.hidePostMetrics) {
        neutralizeTwitterFlags(
            "unified_cards_metrics_enabled",
            "show_inline_post_metrics_enabled",
        )
    }
}
