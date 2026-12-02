package io.github.a092devs.nexfusion.extras.whatsapp

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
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

    fun ensureHooked(classLoader: ClassLoader) {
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
        val lang = ctx.resources.configuration.locales.let {
            if (it.isEmpty) Locale.getDefault().language else it[0].language
        }
        val isZh = lang.equals("zh", ignoreCase = true)
        fun tr(en: String, zh: String): String = if (isZh) zh else en

        val isDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (isDark) 0xFF0B141A.toInt() else 0xFFFFFFFF.toInt()
        val cardColor = if (isDark) 0xFF1F2C34.toInt() else 0xFFF0F2F5.toInt()
        val textPrimary = if (isDark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
        val textSecondary = if (isDark) 0xFF8696A0.toInt() else 0xFF667781.toInt()
        val accent = if (isDark) 0xFF25D366.toInt() else 0xFF008069.toInt()
        val dividerColor = if (isDark) 0xFF2A3942.toInt() else 0xFFE0E4E7.toInt()

        val root = LinearLayout(ctx).apply {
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
            text = tr("WhatsApp Tweaks & Privacy", "WhatsApp 增强与隐私设置")
            textSize = 12.5f
            setTextColor(0xCCFFFFFF.toInt())
        })
        root.addView(header)

        val scroll = ScrollView(ctx)
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16f), dp(ctx, 10f), dp(ctx, 16f), dp(ctx, 16f))
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        fun addSection(title: String): LinearLayout {
            list.addView(TextView(ctx).apply {
                text = title.uppercase()
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(accent)
                setPadding(dp(ctx, 6f), dp(ctx, 14f), dp(ctx, 6f), dp(ctx, 6f))
            })
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(cardColor)
                    cornerRadius = dp(ctx, 14f).toFloat()
                }
                setPadding(dp(ctx, 16f), dp(ctx, 6f), dp(ctx, 16f), dp(ctx, 6f))
            }
            list.addView(card)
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
            if (!isFirst) {
                card.addView(View(ctx).apply {
                    setBackgroundColor(dividerColor)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
                })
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
        }

        val generalCard = addSection(tr("Chats & General", "聊天与通用"))
        addRow(generalCard, "anti_ban_spoofer", tr("Anti-ban & bootloader spoofer", "防封号与 Bootloader 伪装"), tr("Hide root, ADB, emulator & unlocked bootloader", "隐藏 Root、ADB、模拟器及解锁状态"), WhatsAppFeatureFlags.antiBanSpoofer, isFirst = true) {
            WhatsAppFeatureFlags.antiBanSpoofer = it
        }
        addRow(generalCard, "anti_revoke", tr("Anti-revoke messages", "消息防撤回"), tr("Prevent senders from deleting messages", "阻止发送方为您撤回消息"), WhatsAppFeatureFlags.antiRevoke) {
            WhatsAppFeatureFlags.antiRevoke = it
        }
        addRow(generalCard, "anti_revoke_status", tr("Anti-revoke statuses", "动态防撤回"), tr("Prevent senders from deleting statuses", "阻止发布者为您撤回动态"), WhatsAppFeatureFlags.antiRevokeStatus) {
            WhatsAppFeatureFlags.antiRevokeStatus = it
        }
        addRow(generalCard, "block_ads", tr("Block status & updates ads", "屏蔽动态与更新广告"), tr("Hide sponsored ads in Status and Updates tab", "隐藏动态和更新标签页中的赞助广告"), WhatsAppFeatureFlags.blockAds) {
            WhatsAppFeatureFlags.blockAds = it
        }
        addRow(generalCard, "delete_anytime", tr("Delete for everyone anytime", "随时为所有人撤回"), tr("Remove the time limit for deleting messages", "移除为所有人删除消息的时间限制"), WhatsAppFeatureFlags.deleteAnytime) {
            WhatsAppFeatureFlags.deleteAnytime = it
        }
        addRow(generalCard, "show_edit_history", tr("Edit history", "消息编辑历史"), tr("View previous versions of edited messages", "查看已编辑消息的历史版本"), WhatsAppFeatureFlags.showEditHistory) {
            WhatsAppFeatureFlags.showEditHistory = it
        }
        addRow(generalCard, "no_show_more", tr("Expand long messages", "自动展开长消息"), tr("Automatically expand truncated Read more messages", "自动展开被折叠的“阅读更多”长消息"), WhatsAppFeatureFlags.noShowMore) {
            WhatsAppFeatureFlags.noShowMore = it
        }
        addRow(generalCard, "hide_channels", tr("Hide channels", "隐藏频道"), tr("Hide channel recommendations and sections in Updates", "隐藏更新标签页中的频道推荐与版块"), WhatsAppFeatureFlags.hideChannels) {
            WhatsAppFeatureFlags.hideChannels = it
        }
        addRow(generalCard, "hide_forward_tag", tr("Hide forward tag", "隐藏转发标签"), tr("Hide forwarded label when forwarding messages", "转发消息时隐藏已转发标记"), WhatsAppFeatureFlags.hideForwardTag) {
            WhatsAppFeatureFlags.hideForwardTag = it
        }
        addRow(generalCard, "status_no_auto_skip", tr("Keep status on screen", "阻止动态自动跳过"), tr("Keep status on screen until you tap or swipe", "将动态停留在屏幕上直到您手动点击或滑动"), WhatsAppFeatureFlags.statusNoAutoSkip) {
            WhatsAppFeatureFlags.statusNoAutoSkip = it
        }
        addRow(generalCard, "remove_forward_limit", tr("Remove forward limit", "移除转发人数限制"), tr("Forward messages to more chats at once", "解除同时转发给多个联系人的限制"), WhatsAppFeatureFlags.removeForwardLimit) {
            WhatsAppFeatureFlags.removeForwardLimit = it
        }
        addRow(generalCard, "show_last_seen_online", tr("Show last seen & online", "显示最后上线与在线状态"), tr("Display last seen and online status on chat list", "在聊天列表显示联系人的最后上线时间与在线状态"), WhatsAppFeatureFlags.showLastSeenOnline) {
            WhatsAppFeatureFlags.showLastSeenOnline = it
        }
        addRow(generalCard, "spoof_play_store", tr("Spoof Play Store installer", "伪装 Play 商店安装来源"), tr("Report Google Play Store as installer source. Use at your own risk — may lead to ban", "将安装来源伪装为 Google Play 商店。使用风险自负，可能导致封号"), WhatsAppFeatureFlags.spoofPlayStore) {
            WhatsAppFeatureFlags.spoofPlayStore = it
        }
        addRow(generalCard, "translate_messages", tr("Translate chat & messages", "翻译聊天与消息"), tr("Translate chats and selected messages", "翻译对话与选中的消息"), WhatsAppFeatureFlags.translateMessages) {
            WhatsAppFeatureFlags.translateMessages = it
        }
        addRow(generalCard, "unlimited_pinned_chats", tr("Unlimited pinned chats", "无限置顶聊天"), tr("Pin more than 3 chats in the chat list", "允许置顶超过 3 个对话"), WhatsAppFeatureFlags.unlimitedPinnedChats) {
            WhatsAppFeatureFlags.unlimitedPinnedChats = it
        }

        val mediaCard = addSection(tr("Media & Downloads", "媒体与下载"))
        addRow(mediaCard, "download_profile", tr("Download profile photo", "下载头像"), tr("Save contact and group avatars", "保存联系人与群组头像"), WhatsAppFeatureFlags.downloadProfile, isFirst = true) {
            WhatsAppFeatureFlags.downloadProfile = it
        }
        addRow(mediaCard, "download_status", tr("Download status", "下载好友动态"), tr("Save photo and video statuses", "保存图片和视频动态"), WhatsAppFeatureFlags.downloadStatus) {
            WhatsAppFeatureFlags.downloadStatus = it
        }
        addRow(mediaCard, "download_view_once", tr("Download view once", "下载单次查看媒体"), tr("Save view-once photos and videos", "保存单次查看照片和视频"), WhatsAppFeatureFlags.downloadViewOnce) {
            WhatsAppFeatureFlags.downloadViewOnce = it
        }
        addRow(mediaCard, "hd_media_quality", tr("HD media quality", "高清媒体画质"), tr("Send photos and videos in higher quality", "以更高清晰度发送图片和视频"), WhatsAppFeatureFlags.hdMediaQuality) {
            WhatsAppFeatureFlags.hdMediaQuality = it
        }
        addRow(mediaCard, "media_preview", tr("Media preview", "媒体预览"), tr("Preview un-downloaded media beside the chat bubble", "在聊天气泡旁私密预览未下载媒体"), WhatsAppFeatureFlags.mediaPreview) {
            WhatsAppFeatureFlags.mediaPreview = it
        }

        val privacyCard = addSection(tr("Privacy", "隐私"))
        addRow(privacyCard, "anti_disappearing", tr("Anti-disappearing messages", "防阅后即焚消息"), tr("Prevent disappearing messages from expiring", "阻止限时消息过期消失"), WhatsAppFeatureFlags.antiDisappearing, isFirst = true) {
            WhatsAppFeatureFlags.antiDisappearing = it
        }
        addRow(privacyCard, "block_calls", tr("Block incoming calls", "拦截来电"), tr("Block incoming WhatsApp voice & video calls", "自动拦截 WhatsApp 语音和视频来电"), WhatsAppFeatureFlags.blockCalls) {
            WhatsAppFeatureFlags.blockCalls = it
        }
        addRow(privacyCard, "blue_on_reply", tr("Blue ticks on reply", "回复后发送已读回执"), tr("Keep read receipts hidden until you send a reply", "隐藏已读回执，直到您在该对话中回复消息"), WhatsAppPrivacyState.blueOnReply) {
            WhatsAppPrivacyState.blueOnReply = it
        }
        addRow(privacyCard, "disable_view_once", tr("Disable view once", "禁用单次查看"), tr("Open view-once media multiple times", "反复打开阅后即焚媒体"), WhatsAppFeatureFlags.disableViewOnce) {
            WhatsAppFeatureFlags.disableViewOnce = it
        }
        addRow(privacyCard, "dnd_mode", tr("DND mode", "勿扰模式"), tr("Block background WhatsApp network sync", "阻止 WhatsApp 后台消息连接"), WhatsAppFeatureFlags.dndMode) {
            WhatsAppFeatureFlags.dndMode = it
        }
        addRow(privacyCard, "freeze_last_seen", tr("Freeze last seen", "冻结最后上线时间"), tr("Stops presence updates (may make chat last seen stale)", "阻止发送在线状态更新（可能导致聊天最后上线时间不刷新）"), WhatsAppPrivacyState.freezeLastSeen) {
            WhatsAppPrivacyState.freezeLastSeen = it
        }
        addRow(privacyCard, "ghost_mode", tr("Ghost mode", "幽灵模式"), tr("Hide typing, read ticks, status views & delivery ticks", "隐藏正在输入、已读回执、动态查看和已送达标记"), WhatsAppPrivacyState.ghostMode) {
            WhatsAppPrivacyState.ghostMode = it
        }
        addRow(privacyCard, "hide_delivered", tr("Hide delivered ticks", "隐藏已送达标记"), tr("Suppress outgoing delivery receipts", "拦截发出的送达回执"), WhatsAppPrivacyState.hideDelivered) {
            WhatsAppPrivacyState.hideDelivered = it
        }
        addRow(privacyCard, "hide_played", tr("Hide played receipts", "隐藏语音已播放回执"), tr("Listen to voice notes without sending played ticks", "收听语音消息时不发送蓝色麦克风已播放标记"), WhatsAppFeatureFlags.hidePlayed) {
            WhatsAppFeatureFlags.hidePlayed = it
        }
        addRow(privacyCard, "hide_read", tr("Hide read receipts", "隐藏已读回执"), tr("Read messages without sending blue ticks", "阅读消息时不发送蓝色已读双勾"), WhatsAppPrivacyState.hideRead) {
            WhatsAppPrivacyState.hideRead = it
        }
        addRow(privacyCard, "hide_status_view", tr("Hide status view", "隐藏动态查看记录"), tr("Watch statuses silently", "静默观看好友动态"), WhatsAppPrivacyState.hideStatusView) {
            WhatsAppPrivacyState.hideStatusView = it
        }
        addRow(privacyCard, "hide_typing", tr("Hide typing & recording", "隐藏正在输入与录制"), tr("Hide composing and voice recording status", "隐藏正在输入和语音录制提示"), WhatsAppPrivacyState.hideTyping) {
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
            text = tr("Close", "关闭")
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
            text = tr("Restart WhatsApp", "重启 WhatsApp")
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
                Toast.makeText(ctx, tr("Restarting WhatsApp...", "正在重启 WhatsApp..."), Toast.LENGTH_SHORT).show()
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
        val dm = ctx.resources.displayMetrics
        val dialogW = minOf(dm.widthPixels - dp(ctx, 32f), dp(ctx, 480f))
        val dialogH = (dm.heightPixels * 0.80f).toInt()
        dialog.window?.setLayout(dialogW, dialogH)
    }
}
