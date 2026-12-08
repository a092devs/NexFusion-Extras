package io.github.a092devs.nexfusion.extras.telegram

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

internal object TelegramPrefs {
    private const val PREF_NAME = "nexfusion_telegram_prefs"
    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context): SharedPreferences {
        return prefs ?: (context.applicationContext ?: context)
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .also { prefs = it }
    }

    fun getBool(context: Context, key: String, default: Boolean): Boolean {
        val sp = init(context)
        return if (sp.contains(key)) sp.getBoolean(key, default) else default
    }

    fun markPatchEnabled(context: Context, key: String) {
        val sp = init(context)
        if (!sp.contains(key)) {
            sp.edit().putBoolean(key, true).apply()
        }
    }
}

internal object TelegramFeatureState {
    @Volatile var localPremium = false
    @Volatile var disableSponsored = false
    @Volatile var allowContentSaving = false
    @Volatile var enableSavingStories = false
    @Volatile var allowScreenshots = false
    @Volatile var hideSeenPrivate = false
    @Volatile var hideSeenGroups = false
    @Volatile var hideTyping = false
    @Volatile var hideStoryViews = false
    @Volatile var hideOnline = false
    @Volatile var hidePhoneNumber = false
    @Volatile var antiDelete = false
    @Volatile var antiDisappearing = false
    @Volatile var preventSecretMedia = false
    @Volatile var noScreenshotNotify = false
    @Volatile var boostDownload = false
    @Volatile var boostUpload = false
    @Volatile var showSeconds = false
    @Volatile var hideUpdatePrompts = false
    @Volatile var enableNewsFeed = false

    fun syncFromPrefs(context: Context) {
        localPremium = TelegramPrefs.getBool(context, "tg_local_premium", localPremium)
        disableSponsored = TelegramPrefs.getBool(context, "tg_disable_sponsored", disableSponsored)
        allowContentSaving = TelegramPrefs.getBool(context, "tg_allow_content_saving", allowContentSaving)
        enableSavingStories = TelegramPrefs.getBool(context, "tg_enable_saving_stories", enableSavingStories)
        allowScreenshots = TelegramPrefs.getBool(context, "tg_allow_screenshots", allowScreenshots)
        hideSeenPrivate = TelegramPrefs.getBool(context, "tg_hide_seen_private", hideSeenPrivate)
        hideSeenGroups = TelegramPrefs.getBool(context, "tg_hide_seen_groups", hideSeenGroups)
        hideTyping = TelegramPrefs.getBool(context, "tg_hide_typing", hideTyping)
        hideStoryViews = TelegramPrefs.getBool(context, "tg_hide_story_views", hideStoryViews)
        hideOnline = TelegramPrefs.getBool(context, "tg_hide_online", hideOnline)
        hidePhoneNumber = TelegramPrefs.getBool(context, "tg_hide_phone_number", hidePhoneNumber)
        antiDelete = TelegramPrefs.getBool(context, "tg_anti_delete", antiDelete)
        antiDisappearing = TelegramPrefs.getBool(context, "tg_anti_disappearing", antiDisappearing)
        preventSecretMedia = TelegramPrefs.getBool(context, "tg_prevent_secret_media", preventSecretMedia)
        noScreenshotNotify = TelegramPrefs.getBool(context, "tg_no_screenshot_notify", noScreenshotNotify)
        boostDownload = TelegramPrefs.getBool(context, "tg_boost_download", boostDownload)
        boostUpload = TelegramPrefs.getBool(context, "tg_boost_upload", boostUpload)
        showSeconds = TelegramPrefs.getBool(context, "tg_show_seconds", showSeconds)
        hideUpdatePrompts = TelegramPrefs.getBool(context, "tg_hide_update_prompts", hideUpdatePrompts)
        enableNewsFeed = TelegramPrefs.getBool(context, "tg_enable_news_feed", enableNewsFeed)
    }
}

internal object TelegramSettingsInjector {
    private const val MENU_ITEM_ID = 0x7F902001
    private val installed = AtomicBoolean(false)
    private val hookedClickClasses = java.util.Collections.synchronizedSet(HashSet<String>())
    private val rightContainerToDialogs = java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<Any, java.lang.ref.WeakReference<Any>>()
    )

    private fun updateBadgeVisibility(fragment: Any) {
        runCatching {
            val actionBar = XposedHelpers.getObjectField(fragment, "actionBar") ?: return
            val menu = runCatching { XposedHelpers.callMethod(actionBar, "getMenu") }.getOrNull()
                ?: runCatching { XposedHelpers.callMethod(actionBar, "createMenu") }.getOrNull()
                ?: return
            val item = runCatching { XposedHelpers.callMethod(menu, "getItem", MENU_ITEM_ID) }.getOrNull() as? View
                ?: return

            val rightProgress = runCatching {
                (XposedHelpers.callMethod(fragment, "getRightSlidingProgress") as? Float) ?: 0f
            }.getOrDefault(0f)
            val rightContainer = runCatching {
                XposedHelpers.getObjectField(fragment, "rightSlidingDialogContainer")
            }.getOrNull()
            val hasRightFragment = rightContainer != null && runCatching {
                XposedHelpers.callMethod(rightContainer, "hasFragment") as? Boolean == true
            }.getOrDefault(false)
            val rightOpenedProgress = if (rightContainer != null) {
                runCatching { XposedHelpers.getFloatField(rightContainer, "openedProgress") }.getOrDefault(0f)
            } else {
                0f
            }
            val searching = runCatching { XposedHelpers.getBooleanField(fragment, "searching") }.getOrDefault(false)
            val searchIsShowed = runCatching { XposedHelpers.getBooleanField(fragment, "searchIsShowed") }.getOrDefault(false)
            val actionModeShowed = runCatching {
                XposedHelpers.callMethod(actionBar, "isActionModeShowed") as? Boolean == true
            }.getOrDefault(false)

            val shouldHide = rightProgress > 0.01f ||
                rightOpenedProgress > 0.01f ||
                hasRightFragment ||
                searching ||
                searchIsShowed ||
                actionModeShowed

            item.visibility = if (shouldHide) View.GONE else View.VISIBLE
            item.alpha = if (shouldHide) 0f else 1f
            item.isEnabled = !shouldHide
            item.isClickable = !shouldHide
        }
    }

    fun ensureHooked(classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return

        runCatching {
            val dialogsCls = XposedHelpers.findClassIfExists("org.telegram.ui.DialogsActivity", classLoader)
                ?: return@runCatching

            XposedBridge.hookAllMethods(dialogsCls, "createView", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val fragment = param.thisObject ?: return
                    if (fragment.javaClass.name != "org.telegram.ui.DialogsActivity") return
                    val dialogsType = runCatching { XposedHelpers.getIntField(fragment, "dialogsType") }.getOrDefault(0)
                    val onlySelect = runCatching { XposedHelpers.getBooleanField(fragment, "onlySelect") }.getOrDefault(false)
                    val folderId = runCatching { XposedHelpers.getIntField(fragment, "folderId") }.getOrDefault(0)
                    if (dialogsType != 0 || onlySelect || folderId != 0) return
                    val args = runCatching { XposedHelpers.callMethod(fragment, "getArguments") as? android.os.Bundle }.getOrNull()
                    if (args != null && (
                            args.getLong("chat_id", 0L) != 0L ||
                            args.getLong("chatId", 0L) != 0L ||
                            args.getLong("dialog_id", 0L) != 0L ||
                            args.getBoolean("forum", false) ||
                            args.getBoolean("is_forum", false)
                        )
                    ) return
                    val isForum = runCatching { XposedHelpers.getBooleanField(fragment, "isForum") }.getOrDefault(false)
                    val chatId = runCatching { XposedHelpers.getLongField(fragment, "chatId") }.getOrDefault(0L)
                    if (isForum || chatId != 0L) return
                    val ctx = param.args.firstOrNull() as? Context ?: return
                    runCatching {
                        val rightContainer = runCatching {
                            XposedHelpers.getObjectField(fragment, "rightSlidingDialogContainer")
                        }.getOrNull()
                        if (rightContainer != null) {
                            rightContainerToDialogs[rightContainer] = java.lang.ref.WeakReference(fragment)
                        }
                        val actionBar = XposedHelpers.getObjectField(fragment, "actionBar") ?: return
                        val menu = XposedHelpers.callMethod(actionBar, "createMenu") ?: return
                        val existing = runCatching { XposedHelpers.callMethod(menu, "getItem", MENU_ITEM_ID) }.getOrNull()
                        if (existing == null) {
                            val icon = createNexFusionBadgeDrawable(ctx)
                            val item = XposedHelpers.callMethod(menu, "addItem", MENU_ITEM_ID, icon)
                            runCatching {
                                XposedHelpers.callMethod(item, "setContentDescription", "NexFusion Settings")
                            }
                        }
                        updateBadgeVisibility(fragment)
                        val clickListener = runCatching {
                            XposedHelpers.getObjectField(actionBar, "actionBarMenuOnItemClick")
                        }.getOrNull()
                        if (clickListener != null && hookedClickClasses.add(clickListener.javaClass.name)) {
                            XposedBridge.hookAllMethods(
                                clickListener.javaClass,
                                "onItemClick",
                                object : XC_MethodHook() {
                                    override fun beforeHookedMethod(p: MethodHookParam) {
                                        val id = p.args.firstOrNull() as? Int ?: return
                                        if (id == MENU_ITEM_ID) {
                                            val activity = runCatching {
                                                XposedHelpers.callMethod(fragment, "getParentActivity") as? Activity
                                            }.getOrNull() ?: (ctx as? Activity)
                                            if (activity != null) {
                                                showSettingsDialog(activity)
                                            }
                                            p.result = null
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
            })

            for (methodName in listOf("checkUi_menuItems", "setSlideTransitionProgress", "onSlideProgress", "onResume")) {
                runCatching {
                    XposedBridge.hookAllMethods(dialogsCls, methodName, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val fragment = param.thisObject ?: return
                            if (fragment.javaClass.name == "org.telegram.ui.DialogsActivity") {
                                updateBadgeVisibility(fragment)
                            }
                        }
                    })
                }
            }

            runCatching {
                val rightCls = XposedHelpers.findClassIfExists(
                    "org.telegram.ui.RightSlidingDialogContainer",
                    classLoader,
                )
                if (rightCls != null) {
                    val containerHook = object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val container = param.thisObject ?: return
                            val dialogsFragment = rightContainerToDialogs[container]?.get() ?: return
                            updateBadgeVisibility(dialogsFragment)
                        }
                    }
                    for (methodName in listOf("setOpenProgress", "updateOpenAnimationProgress", "presentFragment", "openAnimationStarted", "openAnimationFinished")) {
                        runCatching { XposedBridge.hookAllMethods(rightCls, methodName, containerHook) }
                    }
                }
            }

            PatcherLog.info { "Telegram: NexFusion settings injector registered" }
        }.onFailure {
            installed.set(false)
            PatcherLog.error(it) { "Telegram: Settings injector failed" }
        }
    }

    private fun createNexFusionBadgeDrawable(ctx: Context): Drawable {
        val sizePx = dp(ctx, 22f)
        return object : Drawable() {
            private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = dp(ctx, 1.8f).toFloat()
            }
            private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = dp(ctx, 12.5f).toFloat()
                typeface = Typeface.DEFAULT_BOLD
                textAlign = Paint.Align.CENTER
            }

            override fun getIntrinsicWidth(): Int = sizePx
            override fun getIntrinsicHeight(): Int = sizePx

            override fun draw(canvas: Canvas) {
                val b = bounds
                val pad = dp(ctx, 2f).toFloat()
                val rect = android.graphics.RectF(
                    b.left + pad,
                    b.top + pad,
                    b.right - pad,
                    b.bottom - pad,
                )
                val r = dp(ctx, 6f).toFloat()
                canvas.drawRoundRect(rect, r, r, borderPaint)
                val fm = textPaint.fontMetrics
                val ty = b.exactCenterY() - (fm.ascent + fm.descent) / 2f
                canvas.drawText("N", b.exactCenterX(), ty, textPaint)
            }

            override fun setAlpha(alpha: Int) {
                borderPaint.alpha = alpha
                textPaint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: ColorFilter?) {
                borderPaint.colorFilter = colorFilter
                textPaint.colorFilter = colorFilter
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
        }
    }

    private fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    fun showSettingsDialog(activity: Activity) {
        val ctx = activity
        val sp = TelegramPrefs.init(ctx)
        TelegramFeatureState.syncFromPrefs(ctx)

        val isDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (isDark) 0xFF0E1621.toInt() else 0xFFFFFFFF.toInt()
        val cardColor = if (isDark) 0xFF17212B.toInt() else 0xFFF0F2F5.toInt()
        val textPrimary = if (isDark) 0xFFF5F5F5.toInt() else 0xFF111B21.toInt()
        val textSecondary = if (isDark) 0xFF8A9AA9.toInt() else 0xFF54656F.toInt()
        val accent = 0xFF2AABEE.toInt()
        val headerBg = if (isDark) 0xFF17212B.toInt() else 0xFF2AABEE.toInt()
        val dividerColor = if (isDark) 0xFF242F3D.toInt() else 0xFFE0E4E7.toInt()

        lateinit var dialog: AlertDialog

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(ctx, 0.82f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(ctx, 24f).toFloat()
            }
            clipToOutline = true
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 20f), dp(ctx, 18f), dp(ctx, 20f), dp(ctx, 14f))
            setBackgroundColor(headerBg)
        }
        header.addView(TextView(ctx).apply {
            text = "NexFusion"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(ctx).apply {
            text = "Telegram Tweaks, Ghost Mode & Recovery"
            textSize = 12.5f
            setTextColor(0xCCFFFFFF.toInt())
        })
        root.addView(header)

        val searchWrap = LinearLayout(ctx).apply {
            setPadding(dp(ctx, 16f), dp(ctx, 12f), dp(ctx, 16f), dp(ctx, 4f))
        }
        val searchBox = EditText(ctx).apply {
            hint = "Search features…"
            textSize = 14f
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            isSingleLine = true
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(ctx, 12f).toFloat()
            }
            setPadding(dp(ctx, 14f), dp(ctx, 10f), dp(ctx, 14f), dp(ctx, 10f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        searchWrap.addView(searchBox)
        root.addView(searchWrap)

        val scroll = ScrollView(ctx)
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16f), dp(ctx, 6f), dp(ctx, 16f), dp(ctx, 16f))
        }
        scroll.addView(list)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )

        data class SectionEntry(
            val headerView: TextView,
            val card: LinearLayout,
            val rows: MutableList<Triple<View, View?, String>> = mutableListOf(),
        )
        val sections = mutableListOf<SectionEntry>()
        val cardToSection = mutableMapOf<LinearLayout, SectionEntry>()

        fun addSection(title: String): LinearLayout {
            val headerView = TextView(ctx).apply {
                text = title.uppercase(Locale.ROOT)
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(accent)
                setPadding(dp(ctx, 6f), dp(ctx, 14f), dp(ctx, 6f), dp(ctx, 6f))
            }
            list.addView(headerView)
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(cardColor)
                    cornerRadius = dp(ctx, 14f).toFloat()
                }
                setPadding(dp(ctx, 16f), dp(ctx, 6f), dp(ctx, 16f), dp(ctx, 6f))
            }
            list.addView(card)
            val sec = SectionEntry(headerView, card)
            sections += sec
            cardToSection[card] = sec
            return card
        }

        fun addRow(
            card: LinearLayout,
            key: String,
            title: String,
            subtitle: String,
            current: Boolean,
            isFirst: Boolean = false,
            onChange: (Boolean) -> Unit,
        ) {
            var divider: View? = null
            if (!isFirst) {
                divider = View(ctx).apply {
                    setBackgroundColor(dividerColor)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                }
                card.addView(divider)
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(ctx, 10f), 0, dp(ctx, 10f))
            }
            val textCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(ctx, 12f)
                }
            }
            textCol.addView(TextView(ctx).apply {
                text = title
                textSize = 14.5f
                setTextColor(textPrimary)
            })
            textCol.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 12f
                setTextColor(textSecondary)
            })
            val sw = Switch(ctx).apply {
                isChecked = if (sp.contains(key)) sp.getBoolean(key, current) else current
                thumbTintList = ColorStateList.valueOf(if (isChecked) accent else textSecondary)
                setOnCheckedChangeListener { _, checked ->
                    sp.edit().putBoolean(key, checked).apply()
                    thumbTintList = ColorStateList.valueOf(if (checked) accent else textSecondary)
                    onChange(checked)
                }
            }
            row.addView(textCol)
            row.addView(sw)
            row.setOnClickListener { sw.toggle() }
            card.addView(row)
            cardToSection[card]?.rows?.add(Triple(row, divider, "$title $subtitle $key".lowercase(Locale.ROOT)))
        }

        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                for (sec in sections) {
                    var anyVisible = false
                    var firstVisible = true
                    for ((row, div, searchable) in sec.rows) {
                        val match = q.isEmpty() || searchable.contains(q)
                        row.visibility = if (match) View.VISIBLE else View.GONE
                        if (div != null) {
                            div.visibility = if (match && !firstVisible) View.VISIBLE else View.GONE
                        }
                        if (match) {
                            anyVisible = true
                            firstVisible = false
                        }
                    }
                    sec.headerView.visibility = if (anyVisible) View.VISIBLE else View.GONE
                    sec.card.visibility = if (anyVisible) View.VISIBLE else View.GONE
                }
            }
        })

        val privacyCard = addSection("Ghost Mode & Privacy")
        addRow(privacyCard, "tg_hide_seen_private", "Hide seen status (Private)", "Don't send read receipts in private & encrypted chats", TelegramFeatureState.hideSeenPrivate, isFirst = true) {
            TelegramFeatureState.hideSeenPrivate = it
        }
        addRow(privacyCard, "tg_hide_seen_groups", "Hide seen status (Groups & Channels)", "Don't send read receipts in groups, discussions & channels", TelegramFeatureState.hideSeenGroups) {
            TelegramFeatureState.hideSeenGroups = it
        }
        addRow(privacyCard, "tg_hide_typing", "Hide typing & recording", "Prevent sending typing and voice/video recording status", TelegramFeatureState.hideTyping) {
            TelegramFeatureState.hideTyping = it
        }
        addRow(privacyCard, "tg_hide_online", "Hide online status", "Always report account status as offline", TelegramFeatureState.hideOnline) {
            TelegramFeatureState.hideOnline = it
        }
        addRow(privacyCard, "tg_hide_story_views", "Hide story views", "Watch stories without sending view receipts", TelegramFeatureState.hideStoryViews) {
            TelegramFeatureState.hideStoryViews = it
        }
        addRow(privacyCard, "tg_hide_phone_number", "Hide phone number", "Mask your phone number in drawer and settings (restart)", TelegramFeatureState.hidePhoneNumber) {
            TelegramFeatureState.hidePhoneNumber = it
        }

        val recoveryCard = addSection("Message Recovery & Protection")
        addRow(recoveryCard, "tg_anti_delete", "Anti-delete messages", "Prevent deleted messages from disappearing locally", TelegramFeatureState.antiDelete, isFirst = true) {
            TelegramFeatureState.antiDelete = it
        }
        addRow(recoveryCard, "tg_anti_disappearing", "Anti-disappearing messages & media", "Keep expiring TTL messages and view-once media locally", TelegramFeatureState.antiDisappearing) {
            TelegramFeatureState.antiDisappearing = it
        }
        addRow(recoveryCard, "tg_prevent_secret_media", "Prevent secret media self-destruct", "Keep disappearing photos and videos openable", TelegramFeatureState.preventSecretMedia) {
            TelegramFeatureState.preventSecretMedia = it
        }
        addRow(recoveryCard, "tg_no_screenshot_notify", "Disable screenshot notifications", "Never notify contacts when taking screenshots in secret chats", TelegramFeatureState.noScreenshotNotify) {
            TelegramFeatureState.noScreenshotNotify = it
        }
        addRow(recoveryCard, "tg_allow_content_saving", "Allow content saving", "Save and forward media from protected chats & channels", TelegramFeatureState.allowContentSaving) {
            TelegramFeatureState.allowContentSaving = it
        }
        addRow(recoveryCard, "tg_enable_saving_stories", "Enable saving stories", "Allow saving and screenshotting Telegram stories", TelegramFeatureState.enableSavingStories) {
            TelegramFeatureState.enableSavingStories = it
        }
        addRow(recoveryCard, "tg_allow_screenshots", "Allow screenshots everywhere", "Remove FLAG_SECURE restrictions across Telegram (restart)", TelegramFeatureState.allowScreenshots) {
            TelegramFeatureState.allowScreenshots = it
        }

        val premiumSpeedCard = addSection("Premium, Ads & Speed")
        addRow(premiumSpeedCard, "tg_local_premium", "Local Telegram Premium", "Unlock client-side Telegram Premium UI & local perks", TelegramFeatureState.localPremium, isFirst = true) {
            TelegramFeatureState.localPremium = it
        }
        addRow(premiumSpeedCard, "tg_disable_sponsored", "Disable sponsored messages", "Hide sponsored ad messages in channels", TelegramFeatureState.disableSponsored) {
            TelegramFeatureState.disableSponsored = it
        }
        addRow(premiumSpeedCard, "tg_boost_download", "Boost download speed", "Increase FileLoadOperation chunk size & parallel requests", TelegramFeatureState.boostDownload) {
            TelegramFeatureState.boostDownload = it
        }
        addRow(premiumSpeedCard, "tg_boost_upload", "Boost upload speed", "Increase FileUploadOperation chunk size & connections", TelegramFeatureState.boostUpload) {
            TelegramFeatureState.boostUpload = it
        }

        val uiCard = addSection("Interface & Misc")
        addRow(uiCard, "tg_show_seconds", "Show seconds in timestamps", "Display HH:mm:ss seconds in message timestamps (restart)", TelegramFeatureState.showSeconds, isFirst = true) {
            TelegramFeatureState.showSeconds = it
        }
        addRow(uiCard, "tg_hide_update_prompts", "Hide app update prompts", "Suppress in-app update checks and banners", TelegramFeatureState.hideUpdatePrompts) {
            TelegramFeatureState.hideUpdatePrompts = it
        }
        addRow(uiCard, "tg_enable_news_feed", "Enable News Feed tab", "Unlock the News Feed tab on supported Telegram builds", TelegramFeatureState.enableNewsFeed) {
            TelegramFeatureState.enableNewsFeed = it
        }

        val btnScroll = HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }
        val btnBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(dp(ctx, 16f), dp(ctx, 10f), dp(ctx, 16f), dp(ctx, 14f))
        }
        val closeBtn = TextView(ctx).apply {
            text = "Close"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 20f), dp(ctx, 10f), dp(ctx, 20f), dp(ctx, 10f))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(ctx, 20f).toFloat()
            }
            setOnClickListener { dialog.dismiss() }
        }
        val restartBtn = TextView(ctx).apply {
            text = "Restart App"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 20f), dp(ctx, 10f), dp(ctx, 20f), dp(ctx, 10f))
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(ctx, 20f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(ctx, 10f) }
            setOnClickListener {
                Toast.makeText(ctx, "Restarting…", Toast.LENGTH_SHORT).show()
                val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    ctx.startActivity(launch)
                }
                activity.finishAffinity()
                exitProcess(0)
            }
        }
        btnBar.addView(closeBtn)
        btnBar.addView(restartBtn)
        btnScroll.addView(btnBar)
        root.addView(btnScroll)

        dialog = AlertDialog.Builder(ctx).setView(root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, ctx)
    }
}
