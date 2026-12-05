package io.github.a092devs.nexfusion.extras.whatsapp

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.patches.R
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

internal object WhatsAppPrefs {
    private const val PREF_NAME = "nexfusion_whatsapp_prefs"
    @Volatile private var prefs: SharedPreferences? = null

    fun init(context: Context): SharedPreferences {
        return prefs ?: context.applicationContext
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

internal object WhatsAppSettingsInjector {
    private val installed = AtomicBoolean(false)
    @Volatile
    private var bundleApkPath: String? = null

    fun ensureHooked(classLoader: ClassLoader, apkPath: String? = null) {
        if (!apkPath.isNullOrBlank()) bundleApkPath = apkPath
        if (!installed.compareAndSet(false, true)) return
        runCatching {
            val homeClass = XposedHelpers.findClassIfExists(
                "com.whatsapp.home.ui.HomeActivity",
                classLoader,
            ) ?: XposedHelpers.findClassIfExists("com.whatsapp.HomeActivity", classLoader)
            if (homeClass != null) {
                XposedBridge.hookAllMethods(homeClass, "onCreateOptionsMenu", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        val menu = param.args.firstOrNull() as? Menu ?: return
                        if (menu.findItem(0x7F901001) != null) return
                        val item = menu.add(0, 0x7F901001, 9999, "NexFusion")
                        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        item.setOnMenuItemClickListener {
                            showSettingsDialog(activity)
                            true
                        }
                    }
                })
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: Settings injection failed" } }
    }

    private fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    fun showSettingsDialog(activity: Activity) {
        val ctx = activity
        val sp = WhatsAppPrefs.init(ctx)
        val localizedRes = runCatching {
            val path = bundleApkPath ?: return@runCatching null
            val am = android.content.res.AssetManager::class.java.getDeclaredConstructor().newInstance()
            val addAssetPath = android.content.res.AssetManager::class.java.getMethod("addAssetPath", String::class.java)
            addAssetPath.invoke(am, path)
            @Suppress("DEPRECATION")
            Resources(am, ctx.resources.displayMetrics, ctx.resources.configuration)
        }.getOrNull()
        fun str(id: Int, fallback: String): String =
            runCatching { localizedRes?.getString(id) }.getOrNull() ?: fallback

        val isDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (isDark) 0xFF0B141A.toInt() else 0xFFFFFFFF.toInt()
        val cardColor = if (isDark) 0xFF1F2C34.toInt() else 0xFFF0F2F5.toInt()
        val textPrimary = if (isDark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
        val textSecondary = if (isDark) 0xFF8696A0.toInt() else 0xFF667781.toInt()
        val accent = if (isDark) 0xFF25D366.toInt() else 0xFF008069.toInt()
        val dividerColor = if (isDark) 0xFF2A3942.toInt() else 0xFFE0E4E7.toInt()

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(ctx, 0.80f).apply {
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
            setBackgroundColor(if (isDark) 0xFF1F2C34.toInt() else 0xFF008069.toInt())
        }
        header.addView(TextView(ctx).apply {
            text = "NexFusion"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(ctx).apply {
            text = str(R.string.wa_settings_subtitle, "WhatsApp Tweaks & Privacy")
            textSize = 12.5f
            setTextColor(0xCCFFFFFF.toInt())
        })
        root.addView(header)

        val searchWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 16f), dp(ctx, 12f), dp(ctx, 16f), dp(ctx, 4f))
        }
        val searchBox = android.widget.EditText(ctx).apply {
            hint = str(R.string.wa_search_hint, "Search toggles…")
            textSize = 14f
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            isSingleLine = true
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(ctx, 12f).toFloat()
            }
            setPadding(dp(ctx, 14f), dp(ctx, 10f), dp(ctx, 14f), dp(ctx, 10f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        searchWrap.addView(searchBox)
        root.addView(searchWrap)

        val scroll = ScrollView(ctx)
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16f), dp(ctx, 6f), dp(ctx, 16f), dp(ctx, 16f))
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        data class SectionEntry(val headerView: TextView, val card: LinearLayout, val rows: MutableList<Triple<View, View?, String>> = mutableListOf())
        val sections = mutableListOf<SectionEntry>()
        val cardToSection = mutableMapOf<LinearLayout, SectionEntry>()

        fun addSection(title: String): LinearLayout {
            val headerView = TextView(ctx).apply {
                text = title.uppercase()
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

        searchBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                for (sec in sections) {
                    var visibleCount = 0
                    for ((row, divider, text) in sec.rows) {
                        val match = q.isEmpty() || text.contains(q)
                        row.visibility = if (match) View.VISIBLE else View.GONE
                        divider?.visibility = if (match && visibleCount > 0) View.VISIBLE else View.GONE
                        if (match) visibleCount++
                    }
                    val secVis = if (visibleCount > 0) View.VISIBLE else View.GONE
                    sec.headerView.visibility = secVis
                    sec.card.visibility = secVis
                }
            }
        })

        val themeLauncherCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(ctx, 14f).toFloat()
            }
            setPadding(dp(ctx, 16f), dp(ctx, 14f), dp(ctx, 16f), dp(ctx, 14f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(ctx, 8f)
                bottomMargin = dp(ctx, 4f)
            }
        }
        val themeTextCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        themeTextCol.addView(TextView(ctx).apply {
            text = "Theme"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        val themeStatusText = TextView(ctx).apply {
            WhatsAppThemeState.syncFromPrefs(ctx)
            text = if (WhatsAppThemeState.enabled) {
                "On · Colors, chat screen, and navigation bar"
            } else {
                "Off · Tap to customize colors and navigation bar"
            }
            textSize = 12f
            setTextColor(textSecondary)
        }
        themeTextCol.addView(themeStatusText)
        themeLauncherCard.addView(themeTextCol)
        themeLauncherCard.addView(TextView(ctx).apply {
            text = "›"
            textSize = 20f
            setTextColor(accent)
            setPadding(dp(ctx, 8f), 0, 0, 0)
        })
        themeLauncherCard.setOnClickListener {
            WhatsAppThemePicker.showThemeSettingsDialog(activity, isDark, accent) {
                val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    ctx.startActivity(launch)
                }
                android.os.Process.killProcess(android.os.Process.myPid())
                exitProcess(0)
            }
        }
        list.addView(themeLauncherCard)

        val generalCard = addSection(str(R.string.wa_section_general, "Chats & General"))
        addRow(generalCard, "anti_ban_spoofer", str(R.string.wa_title_anti_ban_spoofer, "Anti-ban & bootloader spoofer"), str(R.string.wa_desc_anti_ban_spoofer, "Hide root, ADB, emulator & unlocked bootloader"), WhatsAppFeatureFlags.antiBanSpoofer, isFirst = true) {
            WhatsAppFeatureFlags.antiBanSpoofer = it
        }
        addRow(generalCard, "anti_revoke", str(R.string.wa_title_anti_revoke, "Anti-revoke messages"), str(R.string.wa_desc_anti_revoke, "Prevent senders from deleting messages"), WhatsAppFeatureFlags.antiRevoke) {
            WhatsAppFeatureFlags.antiRevoke = it
        }
        addRow(generalCard, "anti_revoke_status", str(R.string.wa_title_anti_revoke_status, "Anti-revoke statuses"), str(R.string.wa_desc_anti_revoke_status, "Prevent senders from deleting statuses"), WhatsAppFeatureFlags.antiRevokeStatus) {
            WhatsAppFeatureFlags.antiRevokeStatus = it
        }
        addRow(generalCard, "block_ads", str(R.string.wa_title_block_ads, "Block status & updates ads"), str(R.string.wa_desc_block_ads, "Hide sponsored ads in Status and Updates tab"), WhatsAppFeatureFlags.blockAds) {
            WhatsAppFeatureFlags.blockAds = it
        }
        addRow(generalCard, "delete_anytime", str(R.string.wa_title_delete_anytime, "Delete for everyone anytime"), str(R.string.wa_desc_delete_anytime, "Remove the time limit for deleting messages"), WhatsAppFeatureFlags.deleteAnytime) {
            WhatsAppFeatureFlags.deleteAnytime = it
        }
        addRow(generalCard, "show_edit_history", str(R.string.wa_title_show_edit_history, "Edit history"), str(R.string.wa_desc_show_edit_history, "View previous versions of edited messages"), WhatsAppFeatureFlags.showEditHistory) {
            WhatsAppFeatureFlags.showEditHistory = it
        }
        addRow(generalCard, "no_show_more", str(R.string.wa_title_no_show_more, "Expand long messages"), str(R.string.wa_desc_no_show_more, "Automatically expand truncated Read more messages"), WhatsAppFeatureFlags.noShowMore) {
            WhatsAppFeatureFlags.noShowMore = it
        }
        addRow(generalCard, "hide_channels", str(R.string.wa_title_hide_channels, "Hide channels"), str(R.string.wa_desc_hide_channels, "Hide channel recommendations and sections in Updates"), WhatsAppFeatureFlags.hideChannels) {
            WhatsAppFeatureFlags.hideChannels = it
        }
        addRow(generalCard, "hide_forward_tag", str(R.string.wa_title_hide_forward_tag, "Hide forward tag"), str(R.string.wa_desc_hide_forward_tag, "Hide forwarded label when forwarding messages"), WhatsAppFeatureFlags.hideForwardTag) {
            WhatsAppFeatureFlags.hideForwardTag = it
        }
        addRow(generalCard, "status_no_auto_skip", str(R.string.wa_title_status_no_auto_skip, "Keep status on screen"), str(R.string.wa_desc_status_no_auto_skip, "Keep status on screen until you tap or swipe"), WhatsAppFeatureFlags.statusNoAutoSkip) {
            WhatsAppFeatureFlags.statusNoAutoSkip = it
        }
        addRow(generalCard, "remove_forward_limit", str(R.string.wa_title_remove_forward_limit, "Remove forward limit"), str(R.string.wa_desc_remove_forward_limit, "Forward messages to more chats at once"), WhatsAppFeatureFlags.removeForwardLimit) {
            WhatsAppFeatureFlags.removeForwardLimit = it
        }
        addRow(generalCard, "show_last_seen_online", str(R.string.wa_title_show_last_seen_online, "Show last seen & online"), str(R.string.wa_desc_show_last_seen_online, "Display last seen and online status on chat list"), WhatsAppFeatureFlags.showLastSeenOnline) {
            WhatsAppFeatureFlags.showLastSeenOnline = it
        }
        addRow(generalCard, "spoof_play_store", str(R.string.wa_title_spoof_play_store, "Spoof Play Store installer"), str(R.string.wa_desc_spoof_play_store, "Report Google Play Store as installer source. Use at your own risk — may lead to ban"), WhatsAppFeatureFlags.spoofPlayStore) {
            WhatsAppFeatureFlags.spoofPlayStore = it
        }
        addRow(generalCard, "translate_messages", str(R.string.wa_title_translate_messages, "Translate chat & messages"), str(R.string.wa_desc_translate_messages, "Translate chats and selected messages"), WhatsAppFeatureFlags.translateMessages) {
            WhatsAppFeatureFlags.translateMessages = it
        }
        addRow(generalCard, "unlimited_pinned_chats", str(R.string.wa_title_unlimited_pinned_chats, "Unlimited pinned chats"), str(R.string.wa_desc_unlimited_pinned_chats, "Pin more than 3 chats in the chat list"), WhatsAppFeatureFlags.unlimitedPinnedChats) {
            WhatsAppFeatureFlags.unlimitedPinnedChats = it
        }

        val mediaCard = addSection(str(R.string.wa_section_media, "Media & Downloads"))
        addRow(mediaCard, "audio_to_sticker", str(R.string.wa_title_audio_to_sticker, "Add audio to sticker"), str(R.string.wa_desc_audio_to_sticker, "Enable WhatsApp hidden audio sticker creation & playback"), WhatsAppFeatureFlags.audioToSticker, isFirst = true) {
            WhatsAppFeatureFlags.audioToSticker = it
            syncAudioToStickerProps(null)
        }
        addRow(mediaCard, "download_profile", str(R.string.wa_title_download_profile, "Download profile photo"), str(R.string.wa_desc_download_profile, "Save contact and group avatars"), WhatsAppFeatureFlags.downloadProfile) {
            WhatsAppFeatureFlags.downloadProfile = it
        }
        addRow(mediaCard, "download_status", str(R.string.wa_title_download_status, "Download status"), str(R.string.wa_desc_download_status, "Save photo and video statuses"), WhatsAppFeatureFlags.downloadStatus) {
            WhatsAppFeatureFlags.downloadStatus = it
        }
        addRow(mediaCard, "download_view_once", str(R.string.wa_title_download_view_once, "Download view once"), str(R.string.wa_desc_download_view_once, "Save view-once photos and videos"), WhatsAppFeatureFlags.downloadViewOnce) {
            WhatsAppFeatureFlags.downloadViewOnce = it
        }
        addRow(mediaCard, "hd_media_quality", str(R.string.wa_title_hd_media_quality, "HD media quality"), str(R.string.wa_desc_hd_media_quality, "Send photos and videos in higher quality"), WhatsAppFeatureFlags.hdMediaQuality) {
            WhatsAppFeatureFlags.hdMediaQuality = it
        }
        addRow(mediaCard, "media_preview", str(R.string.wa_title_media_preview, "Media preview"), str(R.string.wa_desc_media_preview, "Preview un-downloaded media beside the chat bubble"), WhatsAppFeatureFlags.mediaPreview) {
            WhatsAppFeatureFlags.mediaPreview = it
        }

        val privacyCard = addSection(str(R.string.wa_section_privacy, "Privacy"))
        addRow(privacyCard, "anti_disappearing", str(R.string.wa_title_anti_disappearing, "Anti-disappearing messages"), str(R.string.wa_desc_anti_disappearing, "Prevent disappearing messages from expiring"), WhatsAppFeatureFlags.antiDisappearing, isFirst = true) {
            WhatsAppFeatureFlags.antiDisappearing = it
        }
        addRow(privacyCard, "block_calls", str(R.string.wa_title_block_calls, "Block incoming calls"), str(R.string.wa_desc_block_calls, "Block incoming WhatsApp voice & video calls"), WhatsAppFeatureFlags.blockCalls) {
            WhatsAppFeatureFlags.blockCalls = it
        }
        addRow(privacyCard, "blue_on_reply", str(R.string.wa_title_blue_on_reply, "Blue ticks on reply"), str(R.string.wa_desc_blue_on_reply, "Keep read receipts hidden until you send a reply"), WhatsAppPrivacyState.blueOnReply) {
            WhatsAppPrivacyState.blueOnReply = it
        }
        addRow(privacyCard, "disable_view_once", str(R.string.wa_title_disable_view_once, "Disable view once"), str(R.string.wa_desc_disable_view_once, "Open view-once media multiple times"), WhatsAppFeatureFlags.disableViewOnce) {
            WhatsAppFeatureFlags.disableViewOnce = it
        }
        addRow(privacyCard, "dnd_mode", str(R.string.wa_title_dnd_mode, "DND mode"), str(R.string.wa_desc_dnd_mode, "Block background WhatsApp network sync"), WhatsAppFeatureFlags.dndMode) {
            WhatsAppFeatureFlags.dndMode = it
        }
        addRow(privacyCard, "freeze_last_seen", str(R.string.wa_title_freeze_last_seen, "Freeze last seen"), str(R.string.wa_desc_freeze_last_seen, "Stops presence updates (may make chat last seen stale)"), WhatsAppPrivacyState.freezeLastSeen) {
            WhatsAppPrivacyState.freezeLastSeen = it
        }
        addRow(privacyCard, "ghost_mode", str(R.string.wa_title_ghost_mode, "Ghost mode"), str(R.string.wa_desc_ghost_mode, "Hide typing, read ticks, status views & delivery ticks"), WhatsAppPrivacyState.ghostMode) {
            WhatsAppPrivacyState.ghostMode = it
        }
        addRow(privacyCard, "hide_delivered", str(R.string.wa_title_hide_delivered, "Hide delivered ticks"), str(R.string.wa_desc_hide_delivered, "Suppress outgoing delivery receipts"), WhatsAppPrivacyState.hideDelivered) {
            WhatsAppPrivacyState.hideDelivered = it
        }
        addRow(privacyCard, "hide_played", str(R.string.wa_title_hide_played, "Hide played receipts"), str(R.string.wa_desc_hide_played, "Listen to voice notes without sending played ticks"), WhatsAppFeatureFlags.hidePlayed) {
            WhatsAppFeatureFlags.hidePlayed = it
        }
        addRow(privacyCard, "hide_read", str(R.string.wa_title_hide_read, "Hide read receipts"), str(R.string.wa_desc_hide_read, "Read messages without sending blue ticks"), WhatsAppPrivacyState.hideRead) {
            WhatsAppPrivacyState.hideRead = it
        }
        addRow(privacyCard, "hide_status_view", str(R.string.wa_title_hide_status_view, "Hide status view"), str(R.string.wa_desc_hide_status_view, "Watch statuses silently"), WhatsAppPrivacyState.hideStatusView) {
            WhatsAppPrivacyState.hideStatusView = it
        }
        addRow(privacyCard, "hide_typing", str(R.string.wa_title_hide_typing, "Hide typing & recording"), str(R.string.wa_desc_hide_typing, "Hide composing and voice recording status"), WhatsAppPrivacyState.hideTyping) {
            WhatsAppPrivacyState.hideTyping = it
        }

        lateinit var dialog: AlertDialog
        val btnBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 18f), dp(ctx, 12f), dp(ctx, 18f), dp(ctx, 18f))
            setBackgroundColor(bgColor)
        }
        val closeBtn = TextView(ctx).apply {
            text = str(R.string.wa_btn_close, "Close")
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
            text = str(R.string.wa_btn_restart, "Restart WhatsApp")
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
                Toast.makeText(ctx, str(R.string.wa_toast_restarting, "Restarting WhatsApp…"), Toast.LENGTH_SHORT).show()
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
        root.addView(btnBar)

        dialog = AlertDialog.Builder(ctx).setView(root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, ctx)
    }
}
