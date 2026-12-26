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
import android.widget.FrameLayout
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
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

internal object TelegramPrefs {
    private const val PREF_NAME = "nexfusion_telegram_prefs"
    private const val UI_PREFIX = "ui_"
    @Volatile private var prefs: SharedPreferences? = null
    private val managerEnabledPatches = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun init(context: Context): SharedPreferences {
        return prefs ?: (context.applicationContext ?: context)
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .also { prefs = it }
    }

    fun getBool(context: Context, key: String, default: Boolean): Boolean {
        val sp = init(context)
        val uiKey = "$UI_PREFIX$key"
        return if (sp.contains(uiKey)) sp.getBoolean(uiKey, default) else managerEnabledPatches.contains(key)
    }

    fun markPatchEnabled(context: Context, key: String) {
        managerEnabledPatches.add(key)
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
    @Volatile var editHistory = false
    @Volatile var preventSecretMedia = false
    @Volatile var noScreenshotNotify = false
    @Volatile var boostDownload = false
    @Volatile var boostUpload = false
    @Volatile var showSeconds = false
    @Volatile var hideUpdatePrompts = false
    @Volatile var enableNewsFeed = false
    @Volatile var hideStories = false
    @Volatile var disableProxySponsor = false
    @Volatile var unlimitedPins = false
    @Volatile var disableDoubleTapReaction = false
    @Volatile var disableNumberRounding = false
    @Volatile var revealSpoilers = false
    @Volatile var showMessageId = false
    @Volatile var showProfileIdDc = false
    @Volatile var showRegistrationDate = false
    @Volatile var forceTranslateButton = true
    @Volatile var translateAllChats = false
    @Volatile var disableAppLogging = false
    @Volatile var fixTlError = false
    @Volatile var markReadAfterSend = false
    @Volatile var disableChannelSwipeBack = false
    @Volatile var disableProfileSwipeBack = false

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
        editHistory = TelegramPrefs.getBool(context, "tg_edit_history", editHistory)
        preventSecretMedia = TelegramPrefs.getBool(context, "tg_prevent_secret_media", preventSecretMedia)
        noScreenshotNotify = TelegramPrefs.getBool(context, "tg_no_screenshot_notify", noScreenshotNotify)
        boostDownload = TelegramPrefs.getBool(context, "tg_boost_download", boostDownload)
        boostUpload = TelegramPrefs.getBool(context, "tg_boost_upload", boostUpload)
        showSeconds = TelegramPrefs.getBool(context, "tg_show_seconds", showSeconds)
        hideUpdatePrompts = TelegramPrefs.getBool(context, "tg_hide_update_prompts", hideUpdatePrompts)
        enableNewsFeed = TelegramPrefs.getBool(context, "tg_enable_news_feed", enableNewsFeed)
        hideStories = TelegramPrefs.getBool(context, "tg_hide_stories", hideStories)
        disableProxySponsor = TelegramPrefs.getBool(context, "tg_disable_proxy_sponsor", disableProxySponsor)
        unlimitedPins = TelegramPrefs.getBool(context, "tg_unlimited_pins", unlimitedPins)
        disableDoubleTapReaction = TelegramPrefs.getBool(context, "tg_disable_double_tap_reaction", disableDoubleTapReaction)
        disableNumberRounding = TelegramPrefs.getBool(context, "tg_disable_number_rounding", disableNumberRounding)
        revealSpoilers = TelegramPrefs.getBool(context, "tg_reveal_spoilers", revealSpoilers)
        showMessageId = TelegramPrefs.getBool(context, "tg_show_message_id", showMessageId)
        showProfileIdDc = TelegramPrefs.getBool(context, "tg_show_profile_id_dc", showProfileIdDc)
        showRegistrationDate = TelegramPrefs.getBool(context, "tg_show_registration_date", showRegistrationDate)
        forceTranslateButton = TelegramPrefs.getBool(context, "tg_force_translate_button", forceTranslateButton)
        translateAllChats = TelegramPrefs.getBool(context, "tg_translate_all_chats", translateAllChats)
        disableAppLogging = TelegramPrefs.getBool(context, "tg_disable_app_logging", disableAppLogging)
        fixTlError = TelegramPrefs.getBool(context, "tg_fix_tl_error", fixTlError)
        markReadAfterSend = TelegramPrefs.getBool(context, "tg_mark_read_after_send", markReadAfterSend)
        disableChannelSwipeBack = TelegramPrefs.getBool(context, "tg_disable_channel_swipe_back", disableChannelSwipeBack)
        disableProfileSwipeBack = TelegramPrefs.getBool(context, "tg_disable_profile_swipe_back", disableProfileSwipeBack)
    }
}

internal object TelegramSettingsInjector {
    private const val MENU_ITEM_ID = 0x7F902001
    private val installed = AtomicBoolean(false)
    private val hookedClickClasses = java.util.Collections.synchronizedSet(HashSet<String>())
    private val trackedActionBars = java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<Any, String>()
    )
    private val trackedOverflowMenus = java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<Any, Boolean>()
    )
    private val trackedItemOptions = java.util.Collections.synchronizedMap(
        java.util.WeakHashMap<Any, Activity?>()
    )
    private val injectedItemOptions = java.util.Collections.synchronizedSet(
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<Any, Boolean>())
    )
    private val dialogsShowItemOptionsDepth = ThreadLocal<Int>()

    private fun resolveActivity(context: Context?): Activity? {
        var ctx = context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return ctx as? Activity
    }

    private fun findAncestorActionBar(view: View?, actionBarCls: Class<*>?): Any? {
        var cur: Any? = view
        while (cur is View) {
            if ((actionBarCls != null && actionBarCls.isInstance(cur)) ||
                cur.javaClass.name == "org.telegram.ui.ActionBar.ActionBar"
            ) {
                return cur
            }
            cur = cur.parent
        }
        return null
    }

    private fun isTrackedOverflowItem(item: Any, actionBarCls: Class<*>?): Boolean {
        if (trackedOverflowMenus.containsKey(item)) return true
        val ab = findAncestorActionBar(item as? View, actionBarCls) ?: return false
        return trackedActionBars.containsKey(ab) && runCatching {
            XposedHelpers.callMethod(item, "hasSubMenu") as? Boolean == true
        }.getOrDefault(false)
    }

    private fun findOverflowMenuItem(menu: Any): Any? {
        val vg = menu as? android.view.ViewGroup ?: return null
        for (i in vg.childCount - 1 downTo 0) {
            val child = vg.getChildAt(i) ?: continue
            val hasSubMenu = runCatching {
                XposedHelpers.callMethod(child, "hasSubMenu") as? Boolean == true
            }.getOrDefault(false)
            val desc = child.contentDescription?.toString() ?: ""
            if (hasSubMenu && (desc.contains("More", ignoreCase = true) || desc.contains("Options", ignoreCase = true))) {
                return child
            }
        }
        for (i in vg.childCount - 1 downTo 0) {
            val child = vg.getChildAt(i) ?: continue
            val hasSubMenu = runCatching {
                XposedHelpers.callMethod(child, "hasSubMenu") as? Boolean == true
            }.getOrDefault(false)
            if (hasSubMenu) return child
        }
        return null
    }

    private fun hasInjectedSubItem(overflowItem: Any): Boolean {
        val hasSub = runCatching {
            XposedHelpers.callMethod(overflowItem, "hasSubItem", MENU_ITEM_ID) as? Boolean
        }.getOrNull()
        if (hasSub != null) return hasSub
        val popupLayout = runCatching {
            XposedHelpers.callMethod(overflowItem, "getPopupLayout") as? android.view.ViewGroup
        }.getOrNull()
        return popupLayout?.findViewWithTag<View>(MENU_ITEM_ID) != null
    }

    private fun alignSubItemWithSibling(subItem: View, parent: android.view.ViewGroup?) {
        if (parent == null || subItem !is android.view.ViewGroup) return
        var sibling: android.view.ViewGroup? = null
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (child !== subItem && child is android.view.ViewGroup && child.javaClass == subItem.javaClass && child.childCount >= 2) {
                sibling = child
                break
            }
        }
        val ref = sibling ?: return
        subItem.setPaddingRelative(ref.paddingStart, ref.paddingTop, ref.paddingEnd, ref.paddingBottom)
        for (i in 0 until minOf(subItem.childCount, ref.childCount)) {
            val targetChild = subItem.getChildAt(i)
            val refChild = ref.getChildAt(i)
            targetChild.setPaddingRelative(refChild.paddingStart, refChild.paddingTop, refChild.paddingEnd, refChild.paddingBottom)
            val refLp = refChild.layoutParams as? android.view.ViewGroup.MarginLayoutParams
            val targetLp = targetChild.layoutParams as? android.view.ViewGroup.MarginLayoutParams
            if (refLp != null && targetLp != null) {
                targetLp.marginStart = refLp.marginStart
                targetLp.marginEnd = refLp.marginEnd
                targetLp.width = refLp.width
                targetLp.height = refLp.height
                targetChild.layoutParams = targetLp
            }
        }
    }

    private fun applyMenuIcon(subItem: Any, ctx: Context) {
        val nativeIconRes = listOf("msg_settings", "msg_settings_solar", "outline_settings")
            .firstNotNullOfOrNull { name -> ctx.resources.getIdentifier(name, "drawable", ctx.packageName).takeIf { it != 0 } } ?: 0
        if (nativeIconRes != 0) {
            val appliedNative = runCatching {
                XposedHelpers.callMethod(subItem, "setTextAndIcon", "NexFusion", nativeIconRes)
                true
            }.getOrDefault(false) || runCatching {
                XposedHelpers.callMethod(subItem, "setIcon", nativeIconRes)
                true
            }.getOrDefault(false)
            if (appliedNative) {
                (subItem as? View)?.let { v -> alignSubItemWithSibling(v, v.parent as? android.view.ViewGroup) }
                return
            }
        }
        val icon = createMenuIconDrawable(ctx)
        val applied = runCatching {
            XposedHelpers.callMethod(subItem, "setTextAndIcon", "NexFusion", 0, icon)
            true
        }.getOrDefault(false) || runCatching {
            XposedHelpers.callMethod(subItem, "setIcon", icon)
            true
        }.getOrDefault(false)
        if (!applied && subItem is android.view.ViewGroup) {
            for (i in 0 until subItem.childCount) {
                val child = subItem.getChildAt(i)
                if (child is android.widget.ImageView) {
                    child.setImageDrawable(icon)
                    child.visibility = View.VISIBLE
                    break
                }
            }
        }
        (subItem as? View)?.let { v -> alignSubItemWithSibling(v, v.parent as? android.view.ViewGroup) }
    }

    private fun ensureSubMenuItem(overflowItem: Any) {
        runCatching {
            if (!hasInjectedSubItem(overflowItem)) {
                val subItem = XposedHelpers.callMethod(overflowItem, "addSubItem", MENU_ITEM_ID, 0, "NexFusion")
                (subItem as? View)?.tag = MENU_ITEM_ID
                val ctx = (subItem as? View)?.context ?: (overflowItem as? View)?.context
                if (subItem != null && ctx != null) {
                    applyMenuIcon(subItem, ctx)
                }
            }
        }.onFailure {
            PatcherLog.error(it) { "Telegram: ensureSubMenuItem failed" }
        }
    }

    private fun attachToFragment(fragment: Any) {
        val className = fragment.javaClass.name
        val cl = fragment.javaClass.classLoader
        val isDialogs = className == "org.telegram.ui.DialogsActivity" ||
            (cl != null && XposedHelpers.findClassIfExists("org.telegram.ui.DialogsActivity", cl)?.isInstance(fragment) == true)
        val isTopics = className == "org.telegram.ui.TopicsFragment" ||
            (cl != null && XposedHelpers.findClassIfExists("org.telegram.ui.TopicsFragment", cl)?.isInstance(fragment) == true)
        val isSettings = className == "org.telegram.ui.SettingsActivity" ||
            (cl != null && XposedHelpers.findClassIfExists("org.telegram.ui.SettingsActivity", cl)?.isInstance(fragment) == true)
        val isMainTabs = className == "org.telegram.ui.MainTabsActivity" ||
            (cl != null && XposedHelpers.findClassIfExists("org.telegram.ui.MainTabsActivity", cl)?.isInstance(fragment) == true)
        if (!isDialogs && !isTopics && !isSettings && !isMainTabs) return
        if (isDialogs) {
            val onlySelect = runCatching { XposedHelpers.getBooleanField(fragment, "onlySelect") }.getOrDefault(false)
            if (onlySelect) return
        }

        runCatching {
            val actionBar = XposedHelpers.getObjectField(fragment, "actionBar") ?: return
            trackedActionBars[actionBar] = className
            val menu = runCatching { XposedHelpers.getObjectField(actionBar, "menu") }.getOrNull()
                ?: runCatching { XposedHelpers.callMethod(actionBar, "getMenu") }.getOrNull()
                ?: runCatching { XposedHelpers.callMethod(actionBar, "createMenu") }.getOrNull()
            if (menu != null) {
                val overflowItem = findOverflowMenuItem(menu)
                if (overflowItem != null) {
                    trackedOverflowMenus[overflowItem] = true
                    val hasLazy = runCatching {
                        val lazy = XposedHelpers.getObjectField(overflowItem, "lazyItems") as? java.util.Collection<*>
                        lazy != null && !lazy.isEmpty()
                    }.getOrDefault(false)
                    if (!hasLazy) {
                        ensureSubMenuItem(overflowItem)
                    }
                }
            }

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
                                }.getOrNull() ?: resolveActivity((actionBar as? View)?.context)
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

    fun ensureHooked(classLoader: ClassLoader) {
        if (!installed.compareAndSet(false, true)) return

        runCatching {
            val fragmentHook = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val fragment = param.thisObject ?: return
                    attachToFragment(fragment)
                }
            }

            for (fragName in listOf(
                "org.telegram.ui.DialogsActivity",
                "org.telegram.ui.TopicsFragment",
                "org.telegram.ui.SettingsActivity",
                "org.telegram.ui.MainTabsActivity",
            )) {
                val cls = XposedHelpers.findClassIfExists(fragName, classLoader) ?: continue
                for (m in listOf("createActionBar", "createView", "onResume", "checkUi_menuItems")) {
                    runCatching { XposedBridge.hookAllMethods(cls, m, fragmentHook) }
                }
            }

            val dialogsCls = XposedHelpers.findClassIfExists("org.telegram.ui.DialogsActivity", classLoader)
            if (dialogsCls != null) {
                runCatching {
                    XposedBridge.hookAllMethods(dialogsCls, "showItemOptions", object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            dialogsShowItemOptionsDepth.set((dialogsShowItemOptionsDepth.get() ?: 0) + 1)
                        }

                        override fun afterHookedMethod(param: MethodHookParam) {
                            val next = (dialogsShowItemOptionsDepth.get() ?: 1) - 1
                            if (next <= 0) dialogsShowItemOptionsDepth.remove()
                            else dialogsShowItemOptionsDepth.set(next)
                        }
                    })
                }
            }

            val actionBarCls = XposedHelpers.findClassIfExists(
                "org.telegram.ui.ActionBar.ActionBar",
                classLoader,
            )

            val itemOptionsCls = XposedHelpers.findClassIfExists(
                "org.telegram.ui.Components.ItemOptions",
                classLoader,
            )
            if (itemOptionsCls != null) {
                runCatching {
                    XposedBridge.hookAllMethods(itemOptionsCls, "makeOptions", object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val itemOptions = param.result ?: return
                            val dialogsCls = XposedHelpers.findClassIfExists("org.telegram.ui.DialogsActivity", classLoader)
                            val topicsCls = XposedHelpers.findClassIfExists("org.telegram.ui.TopicsFragment", classLoader)
                            val settingsCls = XposedHelpers.findClassIfExists("org.telegram.ui.SettingsActivity", classLoader)
                            val mainTabsCls = XposedHelpers.findClassIfExists("org.telegram.ui.MainTabsActivity", classLoader)
                            val fragArg = param.args.firstOrNull {
                                it != null && (
                                    dialogsCls?.isInstance(it) == true ||
                                        topicsCls?.isInstance(it) == true ||
                                        settingsCls?.isInstance(it) == true ||
                                        mainTabsCls?.isInstance(it) == true
                                    )
                            }
                            val anchorView = param.args.lastOrNull { it is View } as? View
                            val isActionBarItem = anchorView?.javaClass?.name == "org.telegram.ui.ActionBar.ActionBarMenuItem" ||
                                findAncestorActionBar(anchorView, actionBarCls) != null
                            val inShowItemOptions = (dialogsShowItemOptionsDepth.get() ?: 0) > 0
                            if (fragArg == null && !inShowItemOptions && !isActionBarItem) return
                            if (fragArg != null && dialogsCls?.isInstance(fragArg) == true) {
                                val onlySelect = runCatching {
                                    XposedHelpers.getBooleanField(fragArg, "onlySelect")
                                }.getOrDefault(false)
                                if (onlySelect) return
                            }
                            if (!inShowItemOptions && !isActionBarItem) return

                            val activity = runCatching {
                                fragArg?.let { XposedHelpers.callMethod(it, "getParentActivity") as? Activity }
                            }.getOrNull() ?: resolveActivity(anchorView?.context)
                            trackedItemOptions[itemOptions] = activity
                        }
                    })
                }
                runCatching {
                    XposedBridge.hookAllMethods(itemOptionsCls, "show", object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val itemOptions = param.thisObject ?: return
                            if (!trackedItemOptions.containsKey(itemOptions)) return
                            if (!injectedItemOptions.add(itemOptions)) return
                            val activity = trackedItemOptions[itemOptions]
                                ?: resolveActivity(
                                    runCatching { XposedHelpers.callMethod(itemOptions, "getContext") as? Context }.getOrNull(),
                                )
                                ?: return
                            val action = Runnable { showSettingsDialog(activity) }
                            val nativeIconRes = listOf("msg_settings", "msg_settings_solar", "outline_settings")
                                .firstNotNullOfOrNull { name -> activity.resources.getIdentifier(name, "drawable", activity.packageName).takeIf { it != 0 } } ?: 0
                            val added = if (nativeIconRes != 0) {
                                runCatching {
                                    XposedHelpers.callMethod(itemOptions, "add", nativeIconRes, "NexFusion", action)
                                    true
                                }.getOrDefault(false)
                            } else false
                            if (!added) {
                                val icon = createMenuIconDrawable(activity)
                                runCatching {
                                    XposedHelpers.callMethod(itemOptions, "add", icon, "NexFusion", action)
                                }.recoverCatching {
                                    XposedHelpers.callMethod(itemOptions, "add", "NexFusion", action)
                                }.onFailure {
                                    PatcherLog.error(it) { "Telegram: ItemOptions.add failed" }
                                }
                            }
                            runCatching {
                                val layout = XposedHelpers.callMethod(itemOptions, "getLayout") as? android.view.ViewGroup
                                    ?: (XposedHelpers.getObjectField(itemOptions, "layout") as? android.view.ViewGroup)
                                if (layout != null && layout.childCount >= 2) {
                                    alignSubItemWithSibling(layout.getChildAt(layout.childCount - 1), layout)
                                }
                            }
                        }
                    })
                }
            }

            val menuItemCls = XposedHelpers.findClassIfExists(
                "org.telegram.ui.ActionBar.ActionBarMenuItem",
                classLoader,
            )
            if (menuItemCls != null) {
                for (m in listOf("layoutLazyItems", "prepareSubMenu")) {
                    runCatching {
                        XposedBridge.hookAllMethods(menuItemCls, m, object : XC_MethodHook() {
                            override fun afterHookedMethod(param: MethodHookParam) {
                                val item = param.thisObject ?: return
                                if (isTrackedOverflowItem(item, actionBarCls)) {
                                    trackedOverflowMenus[item] = true
                                    ensureSubMenuItem(item)
                                }
                            }
                        })
                    }
                }
                for (m in listOf("toggleSubMenu", "toggleSubMenuInOverlay")) {
                    runCatching {
                        XposedBridge.hookAllMethods(menuItemCls, m, object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                val item = param.thisObject ?: return
                                if (isTrackedOverflowItem(item, actionBarCls)) {
                                    trackedOverflowMenus[item] = true
                                    val hasLazy = runCatching {
                                        val lazy = XposedHelpers.getObjectField(item, "lazyItems") as? java.util.Collection<*>
                                        lazy != null && !lazy.isEmpty()
                                    }.getOrDefault(false)
                                    if (!hasLazy) {
                                        ensureSubMenuItem(item)
                                    }
                                }
                            }
                            override fun afterHookedMethod(param: MethodHookParam) {
                                val item = param.thisObject ?: return
                                if (isTrackedOverflowItem(item, actionBarCls)) {
                                    trackedOverflowMenus[item] = true
                                    ensureSubMenuItem(item)
                                }
                            }
                        })
                    }
                }
            }

            val menuCls = XposedHelpers.findClassIfExists(
                "org.telegram.ui.ActionBar.ActionBarMenu",
                classLoader,
            )
            if (menuCls != null) {
                XposedBridge.hookAllMethods(menuCls, "onItemClick", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val id = param.args.firstOrNull() as? Int ?: return
                        if (id == MENU_ITEM_ID) {
                            val activity = resolveActivity((param.thisObject as? View)?.context)
                            if (activity != null) {
                                showSettingsDialog(activity)
                            }
                            param.result = null
                        }
                    }
                })
            }

            val hasNativeSettings = XposedHelpers.findClassIfExists("org.telegram.ui.SettingsActivity", classLoader) != null &&
                XposedHelpers.findClassIfExists("org.telegram.ui.ActionBar.ActionBarMenuItem", classLoader) != null
            PatcherLog.info { "Telegram: NexFusion settings injector registered (nativeMenu=$hasNativeSettings)" }
            if (!hasNativeSettings) {
                installOverflowPopupFallback()
            }
        }.onFailure {
            installed.set(false)
            PatcherLog.error(it) { "Telegram: Settings injector failed" }
        }
    }

    /**
     * R8-proof three-dots overflow menu injector for obfuscated Telegram builds
     * (such as Telegram Web 13.4+). Hooks PopupWindow display calls and appends a
     * native-styled "NexFusion" item directly inside the overflow menu.
     */
    private fun installOverflowPopupFallback() {
        val rowTag = "nexfusion_tg_overflow_row"
        val mainMenuHints = setOf(
            "new group", "new channel", "new secret chat", "saved messages",
            "settings", "contacts", "calls", "edit name", "log out",
            "my profile", "edit info", "set username", "set profile photo",
        )

        fun findMenuListAndSampleRow(root: View): Pair<LinearLayout, View>? {
            val queue = ArrayDeque<View>()
            queue.add(root)
            var visited = 0
            while (queue.isNotEmpty() && visited < 250) {
                val v = queue.removeFirst()
                visited++
                if (v is LinearLayout && v.orientation == LinearLayout.VERTICAL && v.childCount >= 2) {
                    var matchedHint = false
                    var sampleRow: View? = null
                    for (i in 0 until v.childCount) {
                        val child = v.getChildAt(i) ?: continue
                        if (child.tag == rowTag) return null // Already injected
                        if (child is TextView) {
                            val t = child.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                            if (t in mainMenuHints) matchedHint = true
                            if (sampleRow == null && child.visibility == View.VISIBLE && t.isNotEmpty()) {
                                sampleRow = child
                            }
                        } else if (child is android.view.ViewGroup) {
                            val innerQueue = ArrayDeque<View>()
                            innerQueue.add(child)
                            while (innerQueue.isNotEmpty()) {
                                val iv = innerQueue.removeFirst()
                                if (iv is TextView) {
                                    val t = iv.text?.toString()?.trim()?.lowercase(Locale.ROOT).orEmpty()
                                    if (t in mainMenuHints) matchedHint = true
                                    if (sampleRow == null && child.visibility == View.VISIBLE && t.isNotEmpty()) {
                                        sampleRow = child
                                    }
                                } else if (iv is android.view.ViewGroup) {
                                    for (j in 0 until iv.childCount) innerQueue.add(iv.getChildAt(j))
                                }
                            }
                        }
                    }
                    if (matchedHint && sampleRow != null) {
                        return v to sampleRow
                    }
                }
                if (v is android.view.ViewGroup) {
                    for (i in 0 until v.childCount) queue.add(v.getChildAt(i))
                }
            }
            return null
        }

        fun findSampleImageView(v: View): android.widget.ImageView? {
            if (v is android.widget.ImageView && v.visibility == View.VISIBLE) return v
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) {
                    findSampleImageView(v.getChildAt(i))?.let { return it }
                }
            }
            return null
        }

        fun findSampleTextView(v: View): TextView? {
            if (v is TextView) return v
            if (v is android.view.ViewGroup) {
                for (i in 0 until v.childCount) {
                    findSampleTextView(v.getChildAt(i))?.let { return it }
                }
            }
            return null
        }

        fun injectIntoPopup(popup: android.widget.PopupWindow, anchor: View?) {
            val contentView = popup.contentView ?: return
            if (contentView.findViewWithTag<View>(rowTag) != null) return
            val (menuList, sampleRow) = findMenuListAndSampleRow(contentView) ?: return
            val ctx = contentView.context ?: return
            val density = ctx.resources.displayMetrics.density
            val sampleTv = findSampleTextView(sampleRow)
            val sampleIv = findSampleImageView(sampleRow)
            val textColor = sampleTv?.currentTextColor ?: 0xFFFFFFFF.toInt()
            val textSizePx = sampleTv?.textSize ?: (15f * density)

            val minRowHeight = sampleRow.height.takeIf { it > 0 }
                ?: sampleRow.minimumHeight.takeIf { it > 0 }
                ?: (textSizePx * 3f).toInt()
            val row = FrameLayout(ctx).apply {
                tag = rowTag
                isClickable = true
                isFocusable = true
                minimumHeight = minRowHeight
                val tvAttr = TypedValue()
                if (ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tvAttr, true)) {
                    setBackgroundResource(tvAttr.resourceId)
                }
            }
            val iconW = sampleIv?.width?.takeIf { it > 0 }
                ?: sampleIv?.drawable?.intrinsicWidth?.takeIf { it > 0 }
                ?: (textSizePx * 1.4f).toInt()
            val iconH = sampleIv?.height?.takeIf { it > 0 } ?: iconW
            val iconX = sampleIv?.left?.takeIf { it > 0 } ?: sampleRow.paddingStart
            val textX = if (sampleTv != null && sampleTv.left + sampleTv.paddingLeft > iconX) {
                sampleTv.left + sampleTv.paddingLeft
            } else {
                iconX + iconW + sampleRow.paddingStart
            }
            val iconView = android.widget.ImageView(ctx).apply {
                setImageDrawable(createMenuIconDrawable(ctx))
                scaleType = sampleIv?.scaleType ?: android.widget.ImageView.ScaleType.CENTER_INSIDE
                layoutParams = FrameLayout.LayoutParams(
                    iconW,
                    iconH,
                    Gravity.CENTER_VERTICAL or Gravity.START,
                ).apply {
                    marginStart = iconX
                }
            }
            val labelView = TextView(ctx).apply {
                text = "NexFusion"
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_PX, textSizePx)
                sampleTv?.typeface?.let { typeface = it }
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.CENTER_VERTICAL or Gravity.START,
                ).apply {
                    marginStart = textX
                }
            }
            row.addView(iconView)
            row.addView(labelView)
            row.setOnClickListener {
                runCatching { popup.dismiss() }
                val activity = resolveActivity(anchor?.context) ?: resolveActivity(ctx)
                if (activity != null) {
                    showSettingsDialog(activity)
                }
            }
            menuList.addView(row)
        }

        val hook = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val popup = param.thisObject as? android.widget.PopupWindow ?: return
                val anchor = param.args.firstOrNull() as? View
                popup.contentView?.post {
                    runCatching { injectIntoPopup(popup, anchor) }
                }
            }
        }
        runCatching {
            XposedBridge.hookAllMethods(android.widget.PopupWindow::class.java, "showAsDropDown", hook)
            XposedBridge.hookAllMethods(android.widget.PopupWindow::class.java, "showAtLocation", hook)
            PatcherLog.info { "Telegram: R8 fallback three-dots overflow menu injector registered" }
        }.onFailure {
            PatcherLog.error(it) { "Telegram: Failed to register overflow popup fallback" }
        }
    }

    private fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    private fun createMenuIconDrawable(ctx: Context): android.graphics.drawable.Drawable {
        val size = dp(ctx, 24f)
        val stroke = dp(ctx, 1.85f).toFloat().coerceAtLeast(2f)
        val pad = dp(ctx, 3.2f).toFloat()
        val innerPad = dp(ctx, 7.2f).toFloat()
        val corner = dp(ctx, 4.5f).toFloat()
        val isDark = (ctx.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        val defaultIconColor = if (isDark) android.graphics.Color.WHITE else 0xFF222222.toInt()
        val resolvedIconColor = runCatching {
            val themeCls = XposedHelpers.findClassIfExists("org.telegram.ui.ActionBar.Theme", ctx.classLoader)
            val key = themeCls?.getField("key_actionBarDefaultSubmenuItemIcon")?.get(null) as? Int
            if (key != null) {
                XposedHelpers.callStaticMethod(themeCls, "getColor", key) as? Int
            } else null
        }.getOrNull() ?: defaultIconColor
        return object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = resolvedIconColor
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = android.graphics.Paint.Cap.ROUND
                strokeJoin = android.graphics.Paint.Join.ROUND
            }
            private val path = android.graphics.Path()
            private val rect = android.graphics.RectF()

            override fun getIntrinsicWidth(): Int = size
            override fun getIntrinsicHeight(): Int = size

            override fun draw(canvas: android.graphics.Canvas) {
                val b = bounds
                val w = b.width().toFloat().takeIf { it > 0f } ?: size.toFloat()
                val h = b.height().toFloat().takeIf { it > 0f } ?: size.toFloat()
                val sx = w / size.toFloat()
                val sy = h / size.toFloat()
                canvas.save()
                canvas.translate(b.left.toFloat(), b.top.toFloat())
                canvas.scale(sx, sy)

                rect.set(pad, pad, size - pad, size - pad)
                canvas.drawRoundRect(rect, corner, corner, paint)

                path.reset()
                path.moveTo(innerPad, size - innerPad)
                path.lineTo(innerPad, innerPad)
                path.lineTo(size - innerPad, size - innerPad)
                path.lineTo(size - innerPad, innerPad)
                canvas.drawPath(path, paint)

                canvas.restore()
            }

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
                paint.colorFilter = colorFilter
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }
    }

    fun showSettingsDialog(activity: Activity) {
        val ctx = activity
        val sp = TelegramPrefs.init(ctx)
        TelegramFeatureState.syncFromPrefs(ctx)

        val palette = DialogLayoutHelper.appNativePalette(
            context = ctx,
            bgLight = 0xFFFFFFFF.toInt(), bgDark = 0xFF0E1621.toInt(),
            cardLight = 0xFFF0F2F5.toInt(), cardDark = 0xFF17212B.toInt(),
            headerLight = 0xFF2AABEE.toInt(), headerDark = 0xFF17212B.toInt(),
            textPriLight = 0xFF111B21.toInt(), textPriDark = 0xFFF5F5F5.toInt(),
            textSecLight = 0xFF54656F.toInt(), textSecDark = 0xFF8A9AA9.toInt(),
            accentLight = 0xFF2AABEE.toInt(), accentDark = 0xFF2AABEE.toInt(),
            dividerLight = 0xFFE0E4E7.toInt(), dividerDark = 0xFF242F3D.toInt(),
        )
        val bgColor = palette.bgColor
        val cardColor = palette.cardColor
        val textPrimary = palette.textPrimary
        val textSecondary = palette.textSecondary
        val accent = palette.accent
        val headerBg = palette.headerBg
        val dividerColor = palette.dividerColor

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
        searchWrap.addView(io.github.a092devs.nexfusion.extras.shared.SearchClearHelper.wrap(searchBox, textSecondary))
        root.addView(searchWrap)

        val scroll = ScrollView(ctx)
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16f), dp(ctx, 6f), dp(ctx, 16f), dp(ctx, 16f))
        }
        list.addView(DialogLayoutHelper.createHintBanner(ctx, palette))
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
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 1f).coerceAtLeast(1))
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
                    marginEnd = dp(ctx, 10f)
                }
            }
            val titleTv = TextView(ctx).apply {
                text = title
                textSize = DialogLayoutHelper.resolveThemeTextSizeSp(ctx, android.R.attr.textAppearanceListItem, 14.5f)
                setTextColor(textPrimary)
            }
            textCol.addView(titleTv)
            textCol.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 12f
                setTextColor(textSecondary)
            })
            val uiKey = "ui_$key"
            val sw = Switch(ctx).apply {
                isChecked = if (sp.contains(uiKey)) sp.getBoolean(uiKey, current) else current
                thumbTintList = ColorStateList.valueOf(if (isChecked) accent else textSecondary)
                setOnCheckedChangeListener { _, checked ->
                    sp.edit().putBoolean(uiKey, checked).apply()
                    thumbTintList = ColorStateList.valueOf(if (checked) accent else textSecondary)
                    onChange(checked)
                }
            }
            row.addView(textCol)
            row.addView(sw)
            row.setOnClickListener { sw.toggle() }
            row.setOnLongClickListener {
                DialogLayoutHelper.showDetailDialog(
                    activity = activity,
                    palette = palette,
                    typeface = Typeface.DEFAULT,
                    title = title,
                    detail = subtitle,
                )
                true
            }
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
        addRow(privacyCard, "tg_mark_read_after_send", "Mark read after send", "Automatically send read receipts when you reply in a chat", TelegramFeatureState.markReadAfterSend) {
            TelegramFeatureState.markReadAfterSend = it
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
        addRow(recoveryCard, "tg_edit_history", "Edit history", "View previous message edits and diffs from the message menu", TelegramFeatureState.editHistory) {
            TelegramFeatureState.editHistory = it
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
        addRow(uiCard, "tg_hide_stories", "Hide Stories bar", "Hide the Stories carousel at the top of the chat list", TelegramFeatureState.hideStories) {
            TelegramFeatureState.hideStories = it
        }
        addRow(uiCard, "tg_disable_proxy_sponsor", "Hide proxy sponsor channel", "Remove the proxy sponsor channel from the top of chats", TelegramFeatureState.disableProxySponsor) {
            TelegramFeatureState.disableProxySponsor = it
        }
        addRow(uiCard, "tg_disable_number_rounding", "Disable number rounding", "Show exact numbers instead of 5.3K abbreviations", TelegramFeatureState.disableNumberRounding) {
            TelegramFeatureState.disableNumberRounding = it
        }
        addRow(uiCard, "tg_reveal_spoilers", "Auto-reveal spoilers", "Automatically reveal spoiler-masked text and media", TelegramFeatureState.revealSpoilers) {
            TelegramFeatureState.revealSpoilers = it
        }
        addRow(uiCard, "tg_show_message_id", "Show message ID", "Display each message's #ID inline next to its timestamp", TelegramFeatureState.showMessageId) {
            TelegramFeatureState.showMessageId = it
        }
        addRow(uiCard, "tg_show_profile_id_dc", "Show ID and DC in profile", "Display User/Channel/Group ID and Data Center (DC) in profiles", TelegramFeatureState.showProfileIdDc) {
            TelegramFeatureState.showProfileIdDc = it
        }
        addRow(uiCard, "tg_show_registration_date", "Show registration date (estimated)", "Display estimated account creation date in user profiles", TelegramFeatureState.showRegistrationDate) {
            TelegramFeatureState.showRegistrationDate = it
        }
        addRow(uiCard, "tg_force_translate_button", "Always show Translate button", "Force Translate option in message context menus without Premium", TelegramFeatureState.forceTranslateButton) {
            TelegramFeatureState.forceTranslateButton = it
        }
        addRow(uiCard, "tg_translate_all_chats", "Translate all chats", "Enable full chat translation bar in all chats without Premium", TelegramFeatureState.translateAllChats) {
            TelegramFeatureState.translateAllChats = it
        }
        addRow(uiCard, "tg_disable_app_logging", "Disable app logging", "Stop Telegram from writing debug and network log files", TelegramFeatureState.disableAppLogging) {
            TelegramFeatureState.disableAppLogging = it
        }
        addRow(uiCard, "tg_fix_tl_error", "Fix TL scheme parse errors", "Suppress TL scheme parse error popups", TelegramFeatureState.fixTlError) {
            TelegramFeatureState.fixTlError = it
        }
        addRow(uiCard, "tg_unlimited_pins", "Unlimited pinned chats", "Pin up to 999 chats and folder dialogs locally", TelegramFeatureState.unlimitedPins) {
            TelegramFeatureState.unlimitedPins = it
        }
        addRow(uiCard, "tg_disable_double_tap_reaction", "Disable double-tap reaction", "Prevent accidental reactions when double-tapping messages", TelegramFeatureState.disableDoubleTapReaction) {
            TelegramFeatureState.disableDoubleTapReaction = it
        }
        addRow(uiCard, "tg_disable_channel_swipe_back", "Disable channel swipe back", "Disable swipe-back gesture in channels", TelegramFeatureState.disableChannelSwipeBack) {
            TelegramFeatureState.disableChannelSwipeBack = it
        }
        addRow(uiCard, "tg_disable_profile_swipe_back", "Disable profile swipe back", "Disable swipe-back gesture in profile screens", TelegramFeatureState.disableProfileSwipeBack) {
            TelegramFeatureState.disableProfileSwipeBack = it
        }

        sections.sortBy { it.headerView.text.toString().lowercase(Locale.ROOT) }
        for (sec in sections) {
            list.removeView(sec.headerView)
            list.removeView(sec.card)
            list.addView(sec.headerView)
            list.addView(sec.card)
            val sortedRows = sec.rows.sortedBy { it.third }
            sec.rows.clear()
            sec.card.removeAllViews()
            sortedRows.forEachIndexed { idx, (row, _, searchable) ->
                val div = if (idx > 0) {
                    View(ctx).apply {
                        setBackgroundColor(dividerColor)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 1f).coerceAtLeast(1))
                    }.also { sec.card.addView(it) }
                } else null
                sec.card.addView(row)
                sec.rows.add(Triple(row, div, searchable))
            }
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
