package io.github.a092devs.nexfusion.extras.linkedin

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

internal object LinkedInPrefs {
    private const val PREF_NAME = "nexfusion_linkedin_prefs"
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
}

internal object LinkedInFeatureState {
    // Media & Downloads
    @Volatile var downloadMedia = false
    @Volatile var documentPdfDownload = false

    // Feed & Filtering
    @Volatile var hideFeedAds = false
    @Volatile var hideSuggestedPosts = false
    @Volatile var hidePromotedJobs = false
    @Volatile var hidePremiumUpsells = false
    @Volatile var feedFilters = false
    @Volatile var expandPosts = false
    @Volatile var keepFeed = false
    @Volatile var disableDoubleTapLike = false

    // Messaging & Privacy
    @Volatile var hideSponsoredMessages = false
    @Volatile var ghostNoTypingIndicator = false
    @Volatile var ghostNoReadReceipts = false
    @Volatile var anonymousProfileViewing = false
    @Volatile var blockTracking = false

    // Links & Text
    @Volatile var sanitizeShareLinks = false
    @Volatile var openLinksDirectly = false
    @Volatile var copyText = false

    // Navigation & Viewer
    @Volatile var customizeNavigationBar = false
    @Volatile var hideTabLabels = false
    @Volatile var hideTabBadges = false
    @Volatile var swipeFeeds = false
    @Volatile var viewerTapToHide = false

    fun syncFromPrefs(context: Context) {
        downloadMedia = LinkedInPrefs.getBool(context, "download_media", false)
        documentPdfDownload = LinkedInPrefs.getBool(context, "document_pdf_download", false)

        hideFeedAds = LinkedInPrefs.getBool(context, "hide_feed_ads", false)
        hideSuggestedPosts = LinkedInPrefs.getBool(context, "hide_suggested_posts", false)
        hidePromotedJobs = LinkedInPrefs.getBool(context, "hide_promoted_jobs", false)
        hidePremiumUpsells = LinkedInPrefs.getBool(context, "hide_premium_upsells", false)
        feedFilters = LinkedInPrefs.getBool(context, "feed_filters", false)
        expandPosts = LinkedInPrefs.getBool(context, "expand_posts", false)
        keepFeed = LinkedInPrefs.getBool(context, "keep_feed", false)
        disableDoubleTapLike = LinkedInPrefs.getBool(context, "disable_double_tap_like", false)

        hideSponsoredMessages = LinkedInPrefs.getBool(context, "hide_sponsored_messages", false)
        ghostNoTypingIndicator = LinkedInPrefs.getBool(context, "ghost_no_typing_indicator", false)
        ghostNoReadReceipts = LinkedInPrefs.getBool(context, "ghost_no_read_receipts", false)
        anonymousProfileViewing = LinkedInPrefs.getBool(context, "anonymous_profile_viewing", false)
        blockTracking = LinkedInPrefs.getBool(context, "block_tracking", false)

        sanitizeShareLinks = LinkedInPrefs.getBool(context, "sanitize_share_links", false)
        openLinksDirectly = LinkedInPrefs.getBool(context, "open_links_directly", false)
        copyText = LinkedInPrefs.getBool(context, "copy_text", false)
        CopyPostTextHandler.enabled = copyText

        customizeNavigationBar = LinkedInPrefs.getBool(context, "customize_nav_bar", false)
        hideTabLabels = LinkedInPrefs.getBool(context, "hide_tab_labels", false)
        hideTabBadges = LinkedInPrefs.getBool(context, "hide_tab_badges", false)
        swipeFeeds = LinkedInPrefs.getBool(context, "swipe_feeds", false)
        viewerTapToHide = LinkedInPrefs.getBool(context, "viewer_tap_to_hide", false)
    }
}

internal object LinkedInSettings {
    private val installed = AtomicBoolean(false)
    private val hookedTabs = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun ensureHooked(classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return

        runCatching {
            val barClass = classLoader.loadClass("com.linkedin.android.home.bottomnav.SlimBottomBar")
            val hook = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val bar = param.thisObject as? View ?: return
                    attachHomeLongPressFromBar(bar)
                }
            }
            barClass.declaredMethods
                .filter { it.name == "resizeTabsToCorrectSizes" || it.name == "setItems" }
                .forEach { XposedBridge.hookMethod(it, hook) }
        }.onFailure {
            PatcherLog.info(it) { "NexFusion: LinkedIn SlimBottomBar long-press hook failed" }
        }

        runCatching {
            XposedBridge.hookAllMethods(
                Activity::class.java,
                "onResume",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        val decor = activity.window?.decorView ?: return
                        decor.post {
                            val id = decor.resources.getIdentifier(
                                "bb_slim_bottom_bar_item_container",
                                "id",
                                activity.packageName,
                            )
                            if (id != 0) {
                                val row = decor.findViewById<ViewGroup>(id)
                                if (row != null) attachHomeLongPressToRow(row, activity)
                            }
                        }
                    }
                },
            )
        }
    }

    private fun attachHomeLongPressFromBar(bar: View) {
        val id = bar.resources.getIdentifier("bb_slim_bottom_bar_item_container", "id", bar.context.packageName)
        if (id == 0) return
        val row = bar.findViewById<ViewGroup>(id) ?: return
        val activity = findActivity(bar.context) ?: return
        attachHomeLongPressToRow(row, activity)
    }

    private fun attachHomeLongPressToRow(row: ViewGroup, activity: Activity) {
        if (row.childCount == 0) return
        var homeTab: View? = null
        for (i in 0 until row.childCount) {
            val child = row.getChildAt(i) ?: continue
            val desc = child.contentDescription?.toString()?.lowercase(Locale.ROOT).orEmpty()
            val labelId = row.resources.getIdentifier("slim_notification_badge_label", "id", activity.packageName)
            val labelText = if (labelId != 0) {
                (child.findViewById<View>(labelId) as? TextView)?.text?.toString()?.lowercase(Locale.ROOT).orEmpty()
            } else {
                ""
            }
            if (labelText == "home" || desc.contains("home")) {
                homeTab = child
                break
            }
        }
        val target = homeTab ?: row.getChildAt(0) ?: return
        if (!hookedTabs.add(target)) return

        val listener = View.OnLongClickListener {
            val act = findActivity(it.context) ?: activity
            if (!act.isFinishing && !act.isDestroyed) {
                showSettingsDialog(act)
            }
            true
        }
        target.isLongClickable = true
        target.setOnLongClickListener(listener)
        if (target is ViewGroup) {
            for (i in 0 until target.childCount) {
                val inner = target.getChildAt(i) ?: continue
                if (inner.isClickable) {
                    inner.isLongClickable = true
                    inner.setOnLongClickListener(listener)
                }
            }
        }
    }

    private fun findActivity(context: Context?): Activity? {
        var ctx = context
        while (ctx is ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    private fun resolveAttrColor(context: Context, attr: Int): Int? {
        val tv = TypedValue()
        if (!context.theme.resolveAttribute(attr, tv, true)) return null
        return if (tv.resourceId != 0) {
            runCatching { context.getColor(tv.resourceId) }.getOrNull()
        } else if (tv.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) {
            tv.data
        } else {
            null
        }
    }

    private fun resolveLinkedInPalette(ctx: Context): DialogLayoutHelper.ThemePalette {
        val accentLight = resolveAttrColor(ctx, android.R.attr.colorPrimary) ?: Color.rgb(10, 102, 194)
        val accentDark = resolveAttrColor(ctx, android.R.attr.colorAccent) ?: Color.rgb(112, 181, 249)
        return DialogLayoutHelper.appNativePalette(
            context = ctx,
            bgLight = Color.WHITE,
            bgDark = Color.rgb(24, 24, 28),
            cardLight = Color.rgb(243, 242, 239),
            cardDark = Color.rgb(34, 36, 40),
            headerLight = accentLight,
            headerDark = Color.rgb(34, 36, 40),
            textPriLight = Color.rgb(25, 25, 25),
            textPriDark = Color.rgb(238, 240, 243),
            textSecLight = Color.rgb(102, 102, 102),
            textSecDark = Color.rgb(160, 168, 176),
            accentLight = accentLight,
            accentDark = accentDark,
            dividerLight = Color.rgb(224, 223, 220),
            dividerDark = Color.rgb(48, 54, 61),
        )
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
        val sp = LinkedInPrefs.init(ctx)
        val palette = resolveLinkedInPalette(ctx)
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
        val headerTextColor = if (palette.isDark) palette.textPrimary else Color.WHITE
        val headerSubColor = if (palette.isDark) palette.textSecondary else Color.argb(215, 255, 255, 255)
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
            setTextColor(headerTextColor)
        })
        header.addView(TextView(ctx).apply {
            text = "LinkedIn • Settings"
            textSize = 12.5f
            setTextColor(headerSubColor)
            setPadding(0, dp(2f), 0, 0)
        })
        root.addView(header)

        // Search
        val searchWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14f), dp(10f), dp(14f), dp(4f))
        }
        val searchBox = EditText(ctx).apply {
            hint = "Search LinkedIn options..."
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
                "Media & Downloads",
                listOf(
                    OptionItem("download_media", "Download Media", "Save photos & videos from viewer", "Adds a download button to the full-screen photo and video viewer."),
                    OptionItem("document_pdf_download", "Save Document as PDF", "Save carousels & docs as PDF", "Saves multi-page documents and carousels as a unified PDF in Downloads."),
                ),
            ),
            SectionSpec(
                "Feed & Filtering",
                listOf(
                    OptionItem("hide_feed_ads", "Hide Feed Ads", "Remove promoted posts from feed", "Removes promoted posts from both server-driven and legacy feed lists."),
                    OptionItem("hide_suggested_posts", "Hide Suggested Posts", "Remove Suggested posts", "Removes \"Suggested\" posts from outside your network from the feed."),
                    OptionItem("hide_promoted_jobs", "Hide Promoted Jobs", "Remove promoted job listings", "Removes promoted job listings from the Jobs tab and job search."),
                    OptionItem("hide_premium_upsells", "Hide Premium Upsells", "Remove Premium & AI banners", "Removes Premium and AI upsell cards and banners across profiles and the Me panel."),
                    OptionItem("feed_filters", "Feed Filters", "Hide celebrations, reposts, games & more", "Filters celebrations, job cards, reposts, videos, reaction counts, AI coach prompts, puzzle games, recommendations, and new posts pills."),
                    OptionItem("expand_posts", "Expand Posts", "Auto-expand \"...see more\" text", "Shows posts fully expanded by default without having to tap \"...see more\"."),
                    OptionItem("keep_feed", "Keep Feed on Reopen", "Preserve scroll position on resume", "Keeps your place in the feed when you return to LinkedIn instead of reloading it."),
                    OptionItem("disable_double_tap_like", "Disable Double-Tap Like", "Prevent accidental double-tap likes", "Stops a double tap on a feed post from liking it."),
                ),
            ),
            SectionSpec(
                "Messaging & Privacy",
                listOf(
                    OptionItem("hide_sponsored_messages", "Hide Sponsored Messages", "Remove sponsored InMail", "Removes sponsored InMail conversations from the messaging list."),
                    OptionItem("ghost_no_typing_indicator", "Hide Typing Indicator", "Don't send \"typing...\" state", "Stops LinkedIn from sending the \"typing...\" state to the other person."),
                    OptionItem("ghost_no_read_receipts", "No Read Receipts", "Keep chats unread on other side", "Keeps conversations unread on the other side while you are chatting."),
                    OptionItem("anonymous_profile_viewing", "Anonymous Profile Viewing", "Browse profiles privately", "Visits user profiles without appearing in 'Who viewed your profile'."),
                    OptionItem("block_tracking", "Block Tracking", "Stop analytics events", "Stops most LinkedIn analytics events from being sent."),
                ),
            ),
            SectionSpec(
                "Links & Text",
                listOf(
                    OptionItem("sanitize_share_links", "Sanitize Share Links", "Strip tracking params on copy/share", "Removes tracking parameters from LinkedIn links when they are copied or shared."),
                    OptionItem("open_links_directly", "Open Links Directly", "Skip LinkedIn safety/go warning", "Opens external links without LinkedIn's safety/go warning page."),
                    OptionItem("copy_text", "Copy Text", "Long-press post text to copy all", "Long press a post's text to copy all of it, including the part behind \"...more\"."),
                ),
            ),
            SectionSpec(
                "Navigation & Viewer",
                listOf(
                    OptionItem("customize_nav_bar", "Customize Navigation Bar", "Hide Jobs, Video & News tabs", "Removes extra bottom navigation tabs while keeping at least 3 tabs. Restart recommended."),
                    OptionItem("hide_tab_labels", "Hide Navigation Bar Labels", "Show icons only in bottom bar", "Hides text labels under the bottom navigation icons."),
                    OptionItem("hide_tab_badges", "Hide Navigation Bar Badges", "Hide unread count badges", "Hides notification count badges on the bottom navigation bar."),
                    OptionItem("swipe_feeds", "Swipe Between Feeds", "Swipe left/right for For you / Network", "Swipe left and right on the home feed to switch between For you and Network."),
                    OptionItem("viewer_tap_to_hide", "Tap to Hide in Viewers", "Tap media to toggle controls", "Tap a video or document in full screen to hide captions and buttons."),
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
            secWrap.addView(TextView(ctx).apply {
                text = section.title.uppercase(Locale.ROOT)
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(palette.accent)
                setPadding(dp(6f), dp(4f), dp(6f), dp(6f))
            })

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
                    isChecked = LinkedInPrefs.getBool(ctx, opt.key, false)
                    thumbTintList = ColorStateList.valueOf(palette.accent)
                    setOnCheckedChangeListener { _, checked ->
                        sp.edit().putBoolean("ui_${opt.key}", checked).apply()
                        LinkedInFeatureState.syncFromPrefs(ctx)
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

            secWrap.addView(card)
            content.addView(secWrap)
            sectionContainers.add(secWrap to rowRefs)
        }

        scroll.addView(content)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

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
            text = "Restart LinkedIn"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (palette.isDark) Color.BLACK else Color.WHITE)
            setPadding(dp(18f), dp(10f), dp(18f), dp(10f))
            background = GradientDrawable().apply {
                setColor(palette.accent)
                cornerRadius = dp(18f).toFloat()
            }
            setOnClickListener {
                dialog.dismiss()
                restartApp(activity)
            }
        }
        footer.addView(closeBtn)
        footer.addView(View(ctx).apply { layoutParams = LinearLayout.LayoutParams(dp(8f), 1) })
        footer.addView(restartBtn)
        root.addView(footer)

        dialog = AlertDialog.Builder(activity).setView(root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, ctx)
    }

    private fun restartApp(activity: Activity) {
        val pm = activity.packageManager
        val intent = pm.getLaunchIntentForPackage(activity.packageName)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            activity.startActivity(intent)
        } else {
            Toast.makeText(activity, "Restart LinkedIn manually to apply changes", Toast.LENGTH_SHORT).show()
        }
        activity.finishAffinity()
        exitProcess(0)
    }
}
