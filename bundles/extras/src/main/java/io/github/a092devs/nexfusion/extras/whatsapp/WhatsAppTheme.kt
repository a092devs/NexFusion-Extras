package io.github.a092devs.nexfusion.extras.whatsapp

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import org.luckypray.dexkit.query.enums.StringMatchType
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal object WhatsAppThemeState {
    const val KEY_ENABLED = "custom_theme_enabled"
    const val KEY_FLOATING_BAR = "theme_floating_bar"
    const val KEY_FLOATING_SHAPE = "theme_floating_shape" // pill, squircle, rounded, sharp, custom
    const val KEY_FLOATING_RADIUS = "theme_floating_radius" // dp 0..36
    const val KEY_FLOATING_SIDE_MARGIN = "theme_floating_side_margin" // dp 0..32
    const val KEY_FLOATING_BOTTOM_MARGIN = "theme_floating_bottom_margin" // dp 0..36
    const val KEY_FLOATING_OPACITY = "theme_floating_opacity" // % 0..100
    const val KEY_FLOATING_BORDER_WIDTH = "theme_floating_border_width" // dp 0..4
    const val KEY_FLOATING_PADDING_V = "theme_floating_padding_v" // dp 0..16
    const val KEY_FLOATING_SHADOW = "theme_floating_shadow"
    const val KEY_FLOATING_ICONS_ONLY = "theme_floating_icons_only"
    const val KEY_GLASS_NAV = "theme_glass_nav"
    const val KEY_AMOLED_DARK = "theme_amoled_dark"
    const val KEY_TRANSPARENT_BARS = "theme_transparent_bars"

    const val KEY_ACCENT = "theme_accent_color"
    const val KEY_TOOLBAR = "theme_toolbar_color"
    const val KEY_BG = "theme_bg_color"
    const val KEY_TEXT_PRIMARY = "theme_text_primary_color"
    const val KEY_TEXT_SECONDARY = "theme_text_secondary_color"
    const val KEY_FLOATING_BG = "theme_floating_bg_color"
    const val KEY_FLOATING_BORDER = "theme_floating_border_color"
    const val KEY_NAV_INDICATOR = "theme_nav_indicator_color"
    const val KEY_BUBBLE_OUT = "theme_bubble_outgoing_color"
    const val KEY_BUBBLE_IN = "theme_bubble_incoming_color"
    const val KEY_CHAT_HEADER = "theme_chat_header_color"
    const val KEY_CHAT_HEADER_TEXT = "theme_chat_header_text_color"
    const val KEY_CHAT_BG = "theme_chat_bg_color"
    const val KEY_CHAT_INPUT = "theme_chat_input_color"
    const val KEY_STATUS_BAR = "theme_status_bar_color"
    const val KEY_NAV_BAR = "theme_nav_bar_color"

    @Volatile var enabled = false
    @Volatile var floatingBar = false
    @Volatile var floatingShape = "pill"
    @Volatile var floatingRadiusDp = 28
    @Volatile var floatingSideMarginDp = 12
    @Volatile var floatingBottomMarginDp = 14
    @Volatile var floatingOpacityPct = 85
    @Volatile var floatingBorderWidthDp = 1
    @Volatile var floatingPaddingVDp = 4
    @Volatile var floatingShadow = true
    @Volatile var floatingIconsOnly = false
    @Volatile var glassNavigation = false
    @Volatile var amoledDark = false
    @Volatile var transparentSystemBars = false

    @Volatile var accentColor: Int? = null
    @Volatile var toolbarColor: Int? = null
    @Volatile var backgroundColor: Int? = null
    @Volatile var primaryTextColor: Int? = null
    @Volatile var secondaryTextColor: Int? = null
    @Volatile var floatingBgColor: Int? = null
    @Volatile var floatingBorderColor: Int? = null
    @Volatile var navIndicatorColor: Int? = null
    @Volatile var outgoingBubbleColor: Int? = null
    @Volatile var incomingBubbleColor: Int? = null
    @Volatile var chatHeaderColor: Int? = null
    @Volatile var chatHeaderTextColor: Int? = null
    @Volatile var chatBackgroundColor: Int? = null
    @Volatile var chatInputColor: Int? = null
    @Volatile var statusBarColor: Int? = null
    @Volatile var navBarColor: Int? = null

    fun syncFromPrefs(context: Context) {
        val sp = WhatsAppPrefs.init(context)
        enabled = if (sp.contains(KEY_ENABLED)) sp.getBoolean(KEY_ENABLED, false) else false
        floatingBar = sp.getBoolean(KEY_FLOATING_BAR, false)
        floatingShape = sp.getString(KEY_FLOATING_SHAPE, "pill") ?: "pill"
        floatingRadiusDp = sp.getInt(KEY_FLOATING_RADIUS, 28).coerceIn(0, 36)
        floatingSideMarginDp = sp.getInt(KEY_FLOATING_SIDE_MARGIN, 12).coerceIn(0, 32)
        floatingBottomMarginDp = sp.getInt(KEY_FLOATING_BOTTOM_MARGIN, 14).coerceIn(0, 36)
        floatingOpacityPct = sp.getInt(KEY_FLOATING_OPACITY, 85).coerceIn(0, 100)
        floatingBorderWidthDp = sp.getInt(KEY_FLOATING_BORDER_WIDTH, 1).coerceIn(0, 4)
        floatingPaddingVDp = sp.getInt(KEY_FLOATING_PADDING_V, 4).coerceIn(0, 16)
        floatingShadow = sp.getBoolean(KEY_FLOATING_SHADOW, true)
        floatingIconsOnly = sp.getBoolean(KEY_FLOATING_ICONS_ONLY, false)
        glassNavigation = sp.getBoolean(KEY_GLASS_NAV, false)
        amoledDark = sp.getBoolean(KEY_AMOLED_DARK, false)
        transparentSystemBars = sp.getBoolean(KEY_TRANSPARENT_BARS, false)

        accentColor = parseColorSafe(sp.getString(KEY_ACCENT, null))
        toolbarColor = parseColorSafe(sp.getString(KEY_TOOLBAR, null))
        backgroundColor = parseColorSafe(sp.getString(KEY_BG, null))
        primaryTextColor = parseColorSafe(sp.getString(KEY_TEXT_PRIMARY, null))
        secondaryTextColor = parseColorSafe(sp.getString(KEY_TEXT_SECONDARY, null))
        floatingBgColor = parseColorSafe(sp.getString(KEY_FLOATING_BG, null))
        floatingBorderColor = parseColorSafe(sp.getString(KEY_FLOATING_BORDER, null))
        navIndicatorColor = parseColorSafe(sp.getString(KEY_NAV_INDICATOR, null))
        outgoingBubbleColor = parseColorSafe(sp.getString(KEY_BUBBLE_OUT, null))
        incomingBubbleColor = parseColorSafe(sp.getString(KEY_BUBBLE_IN, null))
        chatHeaderColor = parseColorSafe(sp.getString(KEY_CHAT_HEADER, null))
        chatHeaderTextColor = parseColorSafe(sp.getString(KEY_CHAT_HEADER_TEXT, null))
        chatBackgroundColor = parseColorSafe(sp.getString(KEY_CHAT_BG, null))
        chatInputColor = parseColorSafe(sp.getString(KEY_CHAT_INPUT, null))
        statusBarColor = parseColorSafe(sp.getString(KEY_STATUS_BAR, null))
        navBarColor = parseColorSafe(sp.getString(KEY_NAV_BAR, null))
    }

    fun resetAll(context: Context) {
        val sp = WhatsAppPrefs.init(context)
        sp.edit().apply {
            putBoolean(KEY_ENABLED, false)
            putBoolean(KEY_FLOATING_BAR, false)
            putString(KEY_FLOATING_SHAPE, "pill")
            putInt(KEY_FLOATING_RADIUS, 28)
            putInt(KEY_FLOATING_SIDE_MARGIN, 12)
            putInt(KEY_FLOATING_BOTTOM_MARGIN, 14)
            putInt(KEY_FLOATING_OPACITY, 85)
            putInt(KEY_FLOATING_BORDER_WIDTH, 1)
            putInt(KEY_FLOATING_PADDING_V, 4)
            putBoolean(KEY_FLOATING_SHADOW, true)
            putBoolean(KEY_FLOATING_ICONS_ONLY, false)
            putBoolean(KEY_GLASS_NAV, false)
            putBoolean(KEY_AMOLED_DARK, false)
            putBoolean(KEY_TRANSPARENT_BARS, false)
            remove(KEY_ACCENT)
            remove(KEY_TOOLBAR)
            remove(KEY_BG)
            remove(KEY_TEXT_PRIMARY)
            remove(KEY_TEXT_SECONDARY)
            remove(KEY_FLOATING_BG)
            remove(KEY_FLOATING_BORDER)
            remove(KEY_NAV_INDICATOR)
            remove(KEY_BUBBLE_OUT)
            remove(KEY_BUBBLE_IN)
            remove(KEY_CHAT_HEADER)
            remove(KEY_CHAT_HEADER_TEXT)
            remove(KEY_CHAT_BG)
            remove(KEY_CHAT_INPUT)
            remove(KEY_STATUS_BAR)
            remove(KEY_NAV_BAR)
        }.apply()
        syncFromPrefs(context)
    }

    fun exportThemeJson(context: Context): String {
        syncFromPrefs(context)
        val obj = org.json.JSONObject()
        obj.put("version", 1)
        obj.put(KEY_ENABLED, enabled)
        obj.put(KEY_FLOATING_BAR, floatingBar)
        obj.put(KEY_FLOATING_SHAPE, floatingShape)
        obj.put(KEY_FLOATING_RADIUS, floatingRadiusDp)
        obj.put(KEY_FLOATING_SIDE_MARGIN, floatingSideMarginDp)
        obj.put(KEY_FLOATING_BOTTOM_MARGIN, floatingBottomMarginDp)
        obj.put(KEY_FLOATING_OPACITY, floatingOpacityPct)
        obj.put(KEY_FLOATING_BORDER_WIDTH, floatingBorderWidthDp)
        obj.put(KEY_FLOATING_PADDING_V, floatingPaddingVDp)
        obj.put(KEY_FLOATING_SHADOW, floatingShadow)
        obj.put(KEY_FLOATING_ICONS_ONLY, floatingIconsOnly)
        obj.put(KEY_GLASS_NAV, glassNavigation)
        obj.put(KEY_AMOLED_DARK, amoledDark)
        obj.put(KEY_TRANSPARENT_BARS, transparentSystemBars)

        val colorPairs = listOf(
            KEY_ACCENT to accentColor,
            KEY_TOOLBAR to toolbarColor,
            KEY_BG to backgroundColor,
            KEY_TEXT_PRIMARY to primaryTextColor,
            KEY_TEXT_SECONDARY to secondaryTextColor,
            KEY_FLOATING_BG to floatingBgColor,
            KEY_FLOATING_BORDER to floatingBorderColor,
            KEY_NAV_INDICATOR to navIndicatorColor,
            KEY_BUBBLE_OUT to outgoingBubbleColor,
            KEY_BUBBLE_IN to incomingBubbleColor,
            KEY_CHAT_HEADER to chatHeaderColor,
            KEY_CHAT_HEADER_TEXT to chatHeaderTextColor,
            KEY_CHAT_BG to chatBackgroundColor,
            KEY_CHAT_INPUT to chatInputColor,
            KEY_STATUS_BAR to statusBarColor,
            KEY_NAV_BAR to navBarColor,
        )
        for ((k, c) in colorPairs) {
            if (c != null) obj.put(k, formatHex(c))
        }
        return obj.toString(2)
    }

    fun importThemeJson(context: Context, rawJson: String): Boolean {
        val obj = runCatching { org.json.JSONObject(rawJson.trim()) }.getOrNull() ?: return false
        val sp = WhatsAppPrefs.init(context)
        val ed = sp.edit()
        if (obj.has(KEY_ENABLED)) ed.putBoolean(KEY_ENABLED, obj.optBoolean(KEY_ENABLED, true))
        if (obj.has(KEY_FLOATING_BAR)) ed.putBoolean(KEY_FLOATING_BAR, obj.optBoolean(KEY_FLOATING_BAR, false))
        if (obj.has(KEY_FLOATING_SHAPE)) {
            val s = obj.optString(KEY_FLOATING_SHAPE, "pill")
            if (s in setOf("pill", "squircle", "rounded", "sharp", "custom")) {
                ed.putString(KEY_FLOATING_SHAPE, s)
            }
        }
        if (obj.has(KEY_FLOATING_RADIUS)) ed.putInt(KEY_FLOATING_RADIUS, obj.optInt(KEY_FLOATING_RADIUS, 28).coerceIn(0, 36))
        if (obj.has(KEY_FLOATING_SIDE_MARGIN)) ed.putInt(KEY_FLOATING_SIDE_MARGIN, obj.optInt(KEY_FLOATING_SIDE_MARGIN, 12).coerceIn(0, 32))
        if (obj.has(KEY_FLOATING_BOTTOM_MARGIN)) ed.putInt(KEY_FLOATING_BOTTOM_MARGIN, obj.optInt(KEY_FLOATING_BOTTOM_MARGIN, 14).coerceIn(0, 36))
        if (obj.has(KEY_FLOATING_OPACITY)) ed.putInt(KEY_FLOATING_OPACITY, obj.optInt(KEY_FLOATING_OPACITY, 85).coerceIn(0, 100))
        if (obj.has(KEY_FLOATING_BORDER_WIDTH)) ed.putInt(KEY_FLOATING_BORDER_WIDTH, obj.optInt(KEY_FLOATING_BORDER_WIDTH, 1).coerceIn(0, 4))
        if (obj.has(KEY_FLOATING_PADDING_V)) ed.putInt(KEY_FLOATING_PADDING_V, obj.optInt(KEY_FLOATING_PADDING_V, 4).coerceIn(0, 16))
        if (obj.has(KEY_FLOATING_SHADOW)) ed.putBoolean(KEY_FLOATING_SHADOW, obj.optBoolean(KEY_FLOATING_SHADOW, true))
        if (obj.has(KEY_FLOATING_ICONS_ONLY)) ed.putBoolean(KEY_FLOATING_ICONS_ONLY, obj.optBoolean(KEY_FLOATING_ICONS_ONLY, false))
        if (obj.has(KEY_GLASS_NAV)) ed.putBoolean(KEY_GLASS_NAV, obj.optBoolean(KEY_GLASS_NAV, false))
        if (obj.has(KEY_AMOLED_DARK)) ed.putBoolean(KEY_AMOLED_DARK, obj.optBoolean(KEY_AMOLED_DARK, false))
        if (obj.has(KEY_TRANSPARENT_BARS)) ed.putBoolean(KEY_TRANSPARENT_BARS, obj.optBoolean(KEY_TRANSPARENT_BARS, false))

        val colorKeys = listOf(
            KEY_ACCENT, KEY_TOOLBAR, KEY_BG, KEY_TEXT_PRIMARY, KEY_TEXT_SECONDARY,
            KEY_FLOATING_BG, KEY_FLOATING_BORDER, KEY_NAV_INDICATOR,
            KEY_BUBBLE_OUT, KEY_BUBBLE_IN, KEY_CHAT_HEADER, KEY_CHAT_HEADER_TEXT,
            KEY_CHAT_BG, KEY_CHAT_INPUT, KEY_STATUS_BAR, KEY_NAV_BAR,
        )
        for (k in colorKeys) {
            val parsed = if (obj.has(k)) parseColorSafe(obj.optString(k, null)) else null
            if (parsed != null) ed.putString(k, formatHex(parsed)) else ed.remove(k)
        }
        ed.apply()
        syncFromPrefs(context)
        return true
    }

    fun effectiveRadiusDp(): Int = when (floatingShape) {
        "pill" -> 30
        "squircle" -> 18
        "rounded" -> 12
        "sharp" -> 0
        else -> floatingRadiusDp
    }

    fun parseColorSafe(hex: String?): Int? {
        if (hex.isNullOrBlank()) return null
        val normalized = hex.trim().let { if (it.startsWith("#")) it else "#$it" }
        return runCatching { Color.parseColor(normalized) }.getOrNull()
    }

    fun formatHex(color: Int?): String =
        if (color == null) "Default" else String.format(Locale.ROOT, "#%06X", color and 0xFFFFFF)
}

private val bubbleDrawableMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("balloon_incoming_normal"), StringMatchType.Contains)
            returnType = "android.graphics.drawable.Drawable"
        }
    }
}

internal object WhatsAppThemeHooks {
    private val installed = AtomicBoolean(false)
    // 0=none, 1=accent, 2=surface/background, 3=text_primary, 4=text_secondary
    private val resourceKindCache = ConcurrentHashMap<Int, Int>()
    private val baseBottomPadding = Collections.synchronizedMap(WeakHashMap<ViewGroup, Int>())
    private val paddingGuarded = Collections.synchronizedMap(WeakHashMap<ViewGroup, Boolean>())

    private val excludedAccentTokens = listOf(
        "white", "black", "transparent", "gray", "grey",
        "divider", "shadow", "scrim", "text_primary", "text_secondary", "text_hint",
    )

    private val accentTokens = listOf(
        "wds_emerald", "wds_teal", "emerald", "teal_green",
        "accent", "color_primary", "colorprimary", "coloraccent",
        "fab_", "unread_indicator", "badge_background",
        "primary_button", "brand_primary",
    )

    private val surfaceTokens = listOf(
        "primary_surface", "secondary_surface", "elevated_surface",
        "wds_surface", "window_background", "list_background",
        "conversation_background", "chat_list_background", "chat_background",
        "home_background", "settings_background", "background_default",
        "surface_default", "action_bar_background", "header_background",
    )

    private val excludedSurfaceTokens = listOf(
        "bubble", "button", "text", "icon", "badge", "unread",
        "emerald", "teal", "green", "accent", "transparent", "scrim",
    )

    private val primaryTextTokens = listOf(
        "list_item_title", "primary_text", "text_primary", "wds_text_primary",
    )

    private val secondaryTextTokens = listOf(
        "list_item_subtitle", "secondary_text", "text_secondary", "wds_text_secondary",
    )

    private fun classifyResource(res: Resources, resId: Int): Int {
        if (resId == 0) return 0
        resourceKindCache[resId]?.let { return it }
        val kind = runCatching {
            val name = res.getResourceEntryName(resId).lowercase(Locale.ROOT)
            when {
                primaryTextTokens.any { name.contains(it) } -> 3
                secondaryTextTokens.any { name.contains(it) } -> 4
                excludedSurfaceTokens.none { name.contains(it) } && surfaceTokens.any { name.contains(it) } -> 2
                excludedAccentTokens.none { name.contains(it) } && accentTokens.any { name.contains(it) } -> 1
                else -> 0
            }
        }.getOrDefault(0)
        resourceKindCache[resId] = kind
        return kind
    }

    fun ensureHooked(hook: PatchExecutor, context: Context) {
        WhatsAppThemeState.syncFromPrefs(context)
        if (!installed.compareAndSet(false, true)) return

        // 1. Resource colors (accent, background/AMOLED, primary & secondary text)
        runCatching {
            val resHook = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppThemeState.enabled) return
                    val res = param.thisObject as? Resources ?: return
                    val resId = param.args.getOrNull(0) as? Int ?: return
                    val orig = param.result as? Int ?: return
                    val alpha = orig and 0xFF000000.toInt()
                    when (classifyResource(res, resId)) {
                        1 -> {
                            val accent = WhatsAppThemeState.accentColor ?: return
                            param.result = alpha or (accent and 0x00FFFFFF)
                        }
                        2 -> {
                            val customBg = WhatsAppThemeState.backgroundColor
                            if (customBg != null) {
                                param.result = alpha or (customBg and 0x00FFFFFF)
                            } else if (WhatsAppThemeState.amoledDark) {
                                val isNight = (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                                    Configuration.UI_MODE_NIGHT_YES
                                if (isNight) param.result = alpha
                            }
                        }
                        3 -> {
                            val pt = WhatsAppThemeState.primaryTextColor ?: return
                            param.result = alpha or (pt and 0x00FFFFFF)
                        }
                        4 -> {
                            val st = WhatsAppThemeState.secondaryTextColor ?: return
                            param.result = alpha or (st and 0x00FFFFFF)
                        }
                    }
                }
            }
            XposedBridge.hookAllMethods(Resources::class.java, "getColor", resHook)
        }.onFailure {
            PatcherLog.error(it) { "WhatsApp: Resource color hook failed" }
        }

        // 2. Chat bubble colors
        runCatching {
            with(hook) {
                val methods = ::bubbleDrawableMethods.dexMethodList
                if (methods.isEmpty()) return@runCatching
                val bubbleHook = object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppThemeState.enabled) return
                        val drawable = param.result as? Drawable ?: return
                        val isOutgoing = (param.args.getOrNull(0) as? Int) == 3
                        val targetColor = if (isOutgoing) {
                            WhatsAppThemeState.outgoingBubbleColor
                        } else {
                            WhatsAppThemeState.incomingBubbleColor
                        } ?: return
                        drawable.colorFilter = PorterDuffColorFilter(targetColor, PorterDuff.Mode.SRC_IN)
                    }
                }
                methods.forEach { it.hookMethod(bubbleHook) }
            }
        }.onFailure {
            PatcherLog.info(it) { "WhatsApp: Chat bubble color hook skipped on this build" }
        }

        // 3. Floating bottom bar, glass navigation, toolbar & chat screen view styling
        runCatching {
            val pkg = context.packageName
            val bottomNavId = context.resources.getIdentifier("bottom_nav", "id", pkg)
            val dividerId = context.resources.getIdentifier("bottom_nav_divider", "id", pkg)
            val toolbarId = context.resources.getIdentifier("toolbar", "id", pkg)
            val fabIds = listOf("fab", "fab_second", "extended_mini_fab")
                .mapNotNull { name -> context.resources.getIdentifier(name, "id", pkg).takeIf { it > 0 } }
                .toSet()

            // Chat screen (Conversation) view IDs
            val chatBgIds = listOf("conversation_background", "conversation_background_layout")
                .mapNotNull { name -> context.resources.getIdentifier(name, "id", pkg).takeIf { it > 0 } }
                .toSet()
            val chatInputIds = listOf("input_layout", "footer", "entry_container")
                .mapNotNull { name -> context.resources.getIdentifier(name, "id", pkg).takeIf { it > 0 } }
                .toSet()
            val chatHeaderTextIds = listOf("conversation_contact_name", "conversation_contact_status")
                .mapNotNull { name -> context.resources.getIdentifier(name, "id", pkg).takeIf { it > 0 } }
                .toSet()

            XposedBridge.hookAllMethods(View::class.java, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppThemeState.enabled) return
                    val view = param.thisObject as? View ?: return
                    val id = view.id
                    if (bottomNavId > 0 && id == bottomNavId && view is ViewGroup) {
                        if (WhatsAppThemeState.floatingBar) {
                            view.post { setupFloatingBar(view, dividerId, fabIds) }
                        } else if (WhatsAppThemeState.glassNavigation ||
                            WhatsAppThemeState.floatingBgColor != null ||
                            WhatsAppThemeState.floatingOpacityPct < 100 ||
                            WhatsAppThemeState.navIndicatorColor != null
                        ) {
                            view.post { applyBarStyle(view, isFloating = false) }
                        }
                    } else if (id in fabIds && WhatsAppThemeState.floatingBar && bottomNavId > 0) {
                        view.post { positionFabAboveCurrentBar(view, bottomNavId) }
                    } else if (toolbarId > 0 && id == toolbarId) {
                        view.post { applyToolbarStyle(view) }
                    } else if (id in chatBgIds) {
                        WhatsAppThemeState.chatBackgroundColor?.let { bg ->
                            view.setBackgroundColor(bg)
                        }
                    } else if (id in chatInputIds) {
                        WhatsAppThemeState.chatInputColor?.let { inp ->
                            view.setBackgroundColor(inp)
                        }
                    } else if (id in chatHeaderTextIds && view is TextView) {
                        WhatsAppThemeState.chatHeaderTextColor?.let { tc ->
                            view.setTextColor(tc)
                        }
                    }
                }
            })
        }.onFailure {
            PatcherLog.info(it) { "WhatsApp: Navigation/toolbar/chat theme hook skipped" }
        }

        // 4. Activity window & Conversation header styling
        runCatching {
            XposedBridge.hookAllMethods(Activity::class.java, "onCreate", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppThemeState.enabled) return
                    val activity = param.thisObject as? Activity ?: return
                    applyActivityWindowTheme(activity)
                }
            })
        }.onFailure {
            PatcherLog.info(it) { "WhatsApp: Activity window theme hook skipped" }
        }
    }

    @Suppress("DEPRECATION")
    private fun applyActivityWindowTheme(activity: Activity) {
        val window = activity.window ?: return
        val isConversation = activity.javaClass.simpleName.contains("Conversation", ignoreCase = true)
        val isNight = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bg = if (isConversation) {
            WhatsAppThemeState.chatBackgroundColor
                ?: WhatsAppThemeState.backgroundColor
                ?: if (WhatsAppThemeState.amoledDark && isNight) Color.BLACK else null
        } else {
            WhatsAppThemeState.backgroundColor
                ?: if (WhatsAppThemeState.amoledDark && isNight) Color.BLACK else null
        }
        bg?.let { window.setBackgroundDrawable(ColorDrawable(it)) }

        if (WhatsAppThemeState.transparentSystemBars) {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor = Color.TRANSPARENT
        } else {
            val sb = WhatsAppThemeState.statusBarColor
                ?: (if (isConversation) WhatsAppThemeState.chatHeaderColor else null)
                ?: WhatsAppThemeState.toolbarColor
                ?: if (WhatsAppThemeState.amoledDark && isNight) Color.BLACK else null
            if (sb != null) window.statusBarColor = sb
            val nb = WhatsAppThemeState.navBarColor
                ?: if (WhatsAppThemeState.amoledDark && isNight) Color.BLACK else null
            if (nb != null) window.navigationBarColor = nb
        }
    }

    private fun applyToolbarStyle(toolbar: View) {
        val isConversation = toolbar.context?.javaClass?.simpleName?.contains("Conversation", ignoreCase = true) == true
        val custom = if (isConversation) {
            WhatsAppThemeState.chatHeaderColor ?: WhatsAppThemeState.toolbarColor
        } else {
            WhatsAppThemeState.toolbarColor
        }
        // Only override toolbar background when user explicitly picked a color;
        // otherwise preserve transparent toolbars (e.g. Settings banner).
        if (custom != null) {
            if (WhatsAppThemeState.glassNavigation) {
                toolbar.setBackgroundColor((custom and 0x00FFFFFF) or (0xC0 shl 24))
            } else {
                toolbar.setBackgroundColor(custom)
            }
        }
    }

    private fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    private fun navBarInset(view: View): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return view.rootWindowInsets?.getInsets(WindowInsets.Type.systemBars())?.bottom ?: 0
        }
        @Suppress("DEPRECATION")
        return view.rootWindowInsets?.systemWindowInsetBottom ?: 0
    }

    private fun findRootFrameLayout(start: View): FrameLayout? {
        var cur: View? = start
        var lastFrame: FrameLayout? = null
        while (cur != null) {
            if (cur is FrameLayout) lastFrame = cur
            cur = cur.parent as? View
        }
        return lastFrame
    }

    private fun applyGlassBackdropBlur(view: View, enabled: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        runCatching {
            val renderNode = XposedHelpers.callMethod(view, "getRenderNode") ?: return
            val density = view.resources.displayMetrics.density
            val effect = if (enabled) {
                RenderEffect.createBlurEffect(18f * density, 18f * density, Shader.TileMode.CLAMP)
            } else {
                null
            }
            XposedHelpers.callMethod(renderNode, "setBackdropRenderEffect", effect)
            XposedHelpers.callMethod(renderNode, "setClipToOutline", enabled)
            view.invalidate()
        }
    }

    private fun hideBarLabelsIfRequested(bar: ViewGroup) {
        if (!WhatsAppThemeState.floatingIconsOnly) return
        val menuGroup = (0 until bar.childCount)
            .map { bar.getChildAt(it) }
            .firstOrNull { it is ViewGroup && it.childCount >= 2 } as? ViewGroup ?: bar

        for (i in 0 until menuGroup.childCount) {
            val item = menuGroup.getChildAt(i) as? ViewGroup ?: continue
            item.setPaddingRelative(item.paddingStart, 0, item.paddingEnd, 0)
            if (item is LinearLayout) item.gravity = Gravity.CENTER

            fun walkItem(v: View) {
                val entry = if (v.id != View.NO_ID) {
                    runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull().orEmpty()
                } else ""
                if (v is TextView && (entry.contains("label", ignoreCase = true) || entry.contains("title", ignoreCase = true))) {
                    v.visibility = View.GONE
                    (v.parent as? View)?.let { p ->
                        if (p !== item && p is ViewGroup) {
                            val pEntry = if (p.id != View.NO_ID) {
                                runCatching { p.resources.getResourceEntryName(p.id) }.getOrNull().orEmpty()
                            } else ""
                            if (pEntry.contains("label", ignoreCase = true)) {
                                p.visibility = View.GONE
                            }
                        }
                    }
                    return
                }
                if (entry.contains("icon", ignoreCase = true) || v is android.widget.ImageView) {
                    val lp = v.layoutParams
                    if (lp is FrameLayout.LayoutParams) {
                        lp.gravity = Gravity.CENTER
                        lp.topMargin = 0
                        lp.bottomMargin = 0
                        v.layoutParams = lp
                    } else if (lp is LinearLayout.LayoutParams) {
                        lp.gravity = Gravity.CENTER
                        lp.topMargin = 0
                        lp.bottomMargin = 0
                        v.layoutParams = lp
                    } else if (lp is ViewGroup.MarginLayoutParams) {
                        lp.topMargin = 0
                        lp.bottomMargin = 0
                        v.layoutParams = lp
                    }
                }
                if (v is ViewGroup) {
                    for (j in 0 until v.childCount) walkItem(v.getChildAt(j))
                }
            }
            walkItem(item)
        }
    }

    private fun setupFloatingBar(bar: ViewGroup, dividerId: Int, fabIds: Set<Int>) {
        runCatching {
            val container = bar.parent as? ViewGroup ?: return
            val rootView = findRootFrameLayout(bar) ?: return
            val bottomMarginPx = navBarInset(rootView) + dp(bar.context, WhatsAppThemeState.floatingBottomMarginDp.toFloat())
            if (container.parent !== rootView) {
                (container.parent as? ViewGroup)?.removeView(container)
                val rootParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = Gravity.BOTTOM
                    bottomMargin = bottomMarginPx
                }
                rootView.addView(container, rootParams)
            } else {
                val params = container.layoutParams as? FrameLayout.LayoutParams
                if (params != null) {
                    params.gravity = Gravity.BOTTOM
                    params.bottomMargin = bottomMarginPx
                    container.layoutParams = params
                }
            }

            container.setBackgroundColor(Color.TRANSPARENT)
            (container.parent as? ViewGroup)?.apply {
                clipChildren = false
                clipToPadding = false
            }
            container.clipChildren = false
            container.clipToPadding = false

            if (dividerId > 0) {
                for (i in 0 until container.childCount) {
                    val child = container.getChildAt(i)
                    if (child.id == dividerId) {
                        child.visibility = View.GONE
                        break
                    }
                }
            }

            applyBarStyle(bar, isFloating = true)

            val sideMargin = dp(bar.context, WhatsAppThemeState.floatingSideMarginDp.toFloat())
            val barParams = bar.layoutParams as? ViewGroup.MarginLayoutParams
            if (barParams != null) {
                barParams.width = ViewGroup.LayoutParams.MATCH_PARENT
                barParams.height = ViewGroup.LayoutParams.WRAP_CONTENT
                barParams.setMargins(sideMargin, 0, sideMargin, 0)
                bar.layoutParams = barParams
            }

            stripBottomInset(bar)
            installPaddingGuard(bar)

            container.post {
                val barHeight = container.height
                if (barHeight > 0) {
                    val offset = -(barHeight + dp(bar.context, 8f)).toFloat()
                    for (fabId in fabIds) {
                        rootView.findViewById<View>(fabId)?.let { fab ->
                            fab.translationY = offset
                            fab.bringToFront()
                        }
                    }
                }
            }
        }
    }

    private fun positionFabAboveCurrentBar(fab: View, bottomNavId: Int) {
        val bottomNav = fab.rootView.findViewById<View>(bottomNavId) ?: return
        val container = bottomNav.parent as? ViewGroup ?: return
        if (container.parent !is FrameLayout) return
        val barHeight = container.height
        if (barHeight > 0) {
            fab.translationY = -(barHeight + dp(fab.context, 8f)).toFloat()
            fab.bringToFront()
        }
    }

    private fun applyBarStyle(bar: ViewGroup, isFloating: Boolean) {
        val baseColor = WhatsAppThemeState.floatingBgColor ?: resolveBarColor(bar)
        val opacityFraction = (WhatsAppThemeState.floatingOpacityPct / 100f).coerceIn(0f, 1f)
        val alpha = (opacityFraction * 255f).toInt().coerceIn(0, 255)
        val bgColor = (baseColor and 0x00FFFFFF) or (alpha shl 24)
        val isLight = isLightColor(baseColor)
        val borderWidthPx = dp(bar.context, WhatsAppThemeState.floatingBorderWidthDp.toFloat())
        val strokeAlpha = if (WhatsAppThemeState.glassNavigation) 110 else 65
        val strokeColor = WhatsAppThemeState.floatingBorderColor
            ?: if (WhatsAppThemeState.glassNavigation || !isLight) {
                Color.argb(strokeAlpha, 255, 255, 255)
            } else {
                Color.argb(strokeAlpha, 0, 0, 0)
            }

        // Clear any opaque background on inner menu container so bar transparency shows through
        for (i in 0 until bar.childCount) {
            val child = bar.getChildAt(i)
            if (child is ViewGroup && child.background != null) {
                child.background = null
            }
        }

        val radiusPx = if (isFloating) dp(bar.context, WhatsAppThemeState.effectiveRadiusDp().toFloat()).toFloat() else 0f
        if (WhatsAppThemeState.glassNavigation) {
            val sheenMax = ((if (isLight) 0x60 else 0x2E) * opacityFraction).toInt().coerceIn(0, 255)
            val sheenMin = ((if (isLight) 0x20 else 0x08) * opacityFraction).toInt().coerceIn(0, 255)
            val topSheen = (sheenMax shl 24) or 0x00FFFFFF
            val bottomSheen = (sheenMin shl 24) or 0x00FFFFFF
            val glassDrawable = object : Drawable() {
                private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
                private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = strokeColor
                    strokeWidth = borderWidthPx.toFloat()
                }
                override fun draw(canvas: Canvas) {
                    val r = RectF(0f, 0f, bounds.width().toFloat(), bounds.height().toFloat())
                    bgPaint.color = bgColor
                    canvas.drawRoundRect(r, radiusPx, radiusPx, bgPaint)
                    if (sheenMax > 0) {
                        sheenPaint.shader = LinearGradient(
                            0f, 0f, 0f, r.bottom,
                            topSheen, bottomSheen, Shader.TileMode.CLAMP,
                        )
                        canvas.drawRoundRect(r, radiusPx, radiusPx, sheenPaint)
                    }
                    if (borderWidthPx > 0) {
                        val inset = borderWidthPx / 2f
                        val sr = RectF(inset, inset, r.right - inset, r.bottom - inset)
                        canvas.drawRoundRect(sr, radiusPx, radiusPx, strokePaint)
                    }
                }
                override fun getOutline(outline: Outline) {
                    if (radiusPx > 0f) {
                        outline.setRoundRect(bounds, radiusPx)
                    } else {
                        outline.setRect(bounds)
                    }
                }
                override fun setAlpha(a: Int) { bgPaint.alpha = a; sheenPaint.alpha = a }
                override fun setColorFilter(cf: ColorFilter?) { bgPaint.colorFilter = cf }
                @Deprecated("Deprecated in Java")
                override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
            }
            bar.background = glassDrawable
            applyGlassBackdropBlur(bar, opacityFraction > 0.02f)
        } else {
            bar.background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(bgColor)
                if (borderWidthPx > 0) setStroke(borderWidthPx, strokeColor)
            }
            applyGlassBackdropBlur(bar, false)
        }

        // Optional custom active tab indicator color (uses WhatsApp's native Material indicator)
        WhatsAppThemeState.navIndicatorColor?.let { indColor ->
            runCatching {
                val setter = bar.javaClass.getMethod("setItemActiveIndicatorColor", ColorStateList::class.java)
                setter.invoke(bar, ColorStateList.valueOf(indColor))
            }
        }

        val padV = dp(bar.context, WhatsAppThemeState.floatingPaddingVDp.toFloat())
        if (isFloating) {
            bar.setPaddingRelative(bar.paddingStart, padV, bar.paddingEnd, padV)
            bar.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    if (radiusPx > 0f) {
                        outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
                    } else {
                        outline.setRect(0, 0, view.width, view.height)
                    }
                }
            }
            bar.clipToOutline = radiusPx > 0f
            bar.elevation = if (WhatsAppThemeState.floatingShadow && opacityFraction > 0.05f) {
                dp(bar.context, 8f).toFloat()
            } else {
                0f
            }
        }
        hideBarLabelsIfRequested(bar)
    }

    private fun stripBottomInset(bar: ViewGroup) {
        val padV = dp(bar.context, WhatsAppThemeState.floatingPaddingVDp.toFloat())
        if (bar.paddingTop != padV || bar.paddingBottom != padV) {
            bar.setPaddingRelative(bar.paddingStart, padV, bar.paddingEnd, padV)
        }
    }

    private fun installPaddingGuard(bar: ViewGroup) {
        if (paddingGuarded.put(bar, true) != null) return
        bar.setOnApplyWindowInsetsListener { view, insets ->
            stripBottomInset(view as ViewGroup)
            insets
        }
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            stripBottomInset(bar)
            val params = bar.layoutParams
            if (params != null && params.height != ViewGroup.LayoutParams.WRAP_CONTENT) {
                params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                bar.layoutParams = params
            }
        }
    }

    private fun resolveBarColor(view: View): Int {
        val currentBg = view.background
        if (currentBg is ColorDrawable) return currentBg.color
        return runCatching {
            val tv = TypedValue()
            view.context.theme.resolveAttribute(android.R.attr.colorBackground, tv, true)
            tv.data
        }.getOrDefault(0xFF1F2C34.toInt())
    }

    private fun isLightColor(color: Int): Boolean {
        val r = Color.red(color)
        val g = Color.green(color)
        val b = Color.blue(color)
        return (r * 299 + g * 587 + b * 114) / 1000 > 180
    }
}

internal object WhatsAppThemePicker {
    private val COLOR_SWATCHES = listOf(
        "#1E88E5", "#007AFF", "#7C4DFF", "#8E24AA",
        "#D81B60", "#E53935", "#FB8C00", "#00897B",
        "#00C853", "#263238", "#12181C", "#000000",
    )

    private fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    fun showColorPickerDialog(
        activity: Activity,
        title: String,
        prefKey: String,
        isDark: Boolean,
        accent: Int,
        onPicked: (Int?) -> Unit,
    ) {
        val sp = WhatsAppPrefs.init(activity)
        val bgColor = if (isDark) 0xFF0B141A.toInt() else 0xFFFFFFFF.toInt()
        val cardColor = if (isDark) 0xFF1F2C34.toInt() else 0xFFF0F2F5.toInt()
        val textPrimary = if (isDark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
        val textSecondary = if (isDark) 0xFF8696A0.toInt() else 0xFF667781.toInt()
        val headerBg = if (isDark) 0xFF1F2C34.toInt() else 0xFF008069.toInt()

        lateinit var dialog: AlertDialog

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(activity, 0.80f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(activity, 24f).toFloat()
            }
            clipToOutline = true
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20f), dp(activity, 18f), dp(activity, 20f), dp(activity, 14f))
            setBackgroundColor(headerBg)
        }
        header.addView(TextView(activity).apply {
            text = title
            textSize = 18.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(activity).apply {
            text = "Pick a color swatch or enter any #RRGGBB hex code"
            textSize = 12f
            setTextColor(0xCCFFFFFF.toInt())
        })
        root.addView(header)

        val bodyScroll = ScrollView(activity)
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16f), dp(activity, 14f), dp(activity, 16f), dp(activity, 10f))
        }

        val hexInput = EditText(activity).apply {
            hint = "#RRGGBB (e.g. #1E88E5)"
            setText(sp.getString(prefKey, "") ?: "")
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            isSingleLine = true
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 12f).toFloat()
            }
            setPadding(dp(activity, 14f), dp(activity, 10f), dp(activity, 14f), dp(activity, 10f))
        }
        body.addView(hexInput)

        val grid = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(activity, 12f), 0, dp(activity, 4f))
        }
        COLOR_SWATCHES.chunked(4).forEach { chunk ->
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                setPadding(0, dp(activity, 5f), 0, dp(activity, 5f))
            }
            chunk.forEach { hex ->
                val colorInt = Color.parseColor(hex)
                row.addView(View(activity).apply {
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(colorInt)
                        setStroke(dp(activity, 1.5f), textSecondary)
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(activity, 34f), dp(activity, 34f)).apply {
                        marginStart = dp(activity, 8f)
                        marginEnd = dp(activity, 8f)
                    }
                    setOnClickListener { hexInput.setText(hex) }
                })
            }
            grid.addView(row)
        }
        body.addView(grid)
        bodyScroll.addView(body)
        root.addView(
            bodyScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )

        val btnScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }
        val btnBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(dp(activity, 16f), dp(activity, 8f), dp(activity, 16f), dp(activity, 14f))
        }
        val resetBtn = TextView(activity).apply {
            text = "Reset"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            setPadding(dp(activity, 16f), dp(activity, 10f), dp(activity, 16f), dp(activity, 10f))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 20f).toFloat()
            }
            setOnClickListener {
                sp.edit().remove(prefKey).apply()
                onPicked(null)
                dialog.dismiss()
            }
        }
        val cancelBtn = TextView(activity).apply {
            text = "Cancel"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            setPadding(dp(activity, 16f), dp(activity, 10f), dp(activity, 16f), dp(activity, 10f))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 20f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(activity, 8f) }
            setOnClickListener { dialog.dismiss() }
        }
        val applyBtn = TextView(activity).apply {
            text = "Apply"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(activity, 20f), dp(activity, 10f), dp(activity, 20f), dp(activity, 10f))
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(activity, 20f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(activity, 8f) }
            setOnClickListener {
                val raw = hexInput.text?.toString()?.trim().orEmpty()
                if (raw.isEmpty()) {
                    sp.edit().remove(prefKey).apply()
                    onPicked(null)
                    dialog.dismiss()
                } else {
                    val parsed = WhatsAppThemeState.parseColorSafe(raw)
                    if (parsed == null) {
                        Toast.makeText(activity, "Invalid hex color (use #RRGGBB)", Toast.LENGTH_SHORT).show()
                    } else {
                        val normalized = WhatsAppThemeState.formatHex(parsed)
                        sp.edit().putString(prefKey, normalized).apply()
                        onPicked(parsed)
                        dialog.dismiss()
                    }
                }
            }
        }
        btnBar.addView(resetBtn)
        btnBar.addView(cancelBtn)
        btnBar.addView(applyBtn)
        btnScroll.addView(btnBar)
        root.addView(btnScroll)

        dialog = AlertDialog.Builder(activity).setView(root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, activity)
    }

    fun showImportThemeDialog(
        activity: Activity,
        isDark: Boolean,
        accent: Int,
        onImported: () -> Unit,
    ) {
        val bgColor = if (isDark) 0xFF0B141A.toInt() else 0xFFFFFFFF.toInt()
        val cardColor = if (isDark) 0xFF1F2C34.toInt() else 0xFFF0F2F5.toInt()
        val textPrimary = if (isDark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
        val textSecondary = if (isDark) 0xFF8696A0.toInt() else 0xFF667781.toInt()
        val headerBg = if (isDark) 0xFF1F2C34.toInt() else 0xFF008069.toInt()

        lateinit var dialog: AlertDialog

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(activity, 0.80f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(activity, 24f).toFloat()
            }
            clipToOutline = true
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20f), dp(activity, 18f), dp(activity, 20f), dp(activity, 14f))
            setBackgroundColor(headerBg)
        }
        header.addView(TextView(activity).apply {
            text = "Import theme"
            textSize = 18.5f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(activity).apply {
            text = "Paste exported theme JSON below"
            textSize = 12f
            setTextColor(0xCCFFFFFF.toInt())
        })
        root.addView(header)

        val clipText = runCatching {
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val text = cm?.primaryClip?.getItemAt(0)?.text?.toString()?.trim().orEmpty()
            if (text.startsWith("{") && text.contains("custom_theme_enabled")) text else ""
        }.getOrDefault("")

        val bodyScroll = ScrollView(activity)
        val body = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16f), dp(activity, 14f), dp(activity, 16f), dp(activity, 10f))
        }
        val jsonInput = EditText(activity).apply {
            hint = "{ \"custom_theme_enabled\": true, ... }"
            setText(clipText)
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            minLines = 5
            maxLines = 10
            gravity = Gravity.TOP or Gravity.START
            textSize = 12.5f
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 12f).toFloat()
            }
            setPadding(dp(activity, 14f), dp(activity, 12f), dp(activity, 14f), dp(activity, 12f))
        }
        body.addView(jsonInput)
        bodyScroll.addView(body)
        root.addView(
            bodyScroll,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )

        val btnScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }
        val btnBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(dp(activity, 16f), dp(activity, 8f), dp(activity, 16f), dp(activity, 14f))
        }
        val cancelBtn = TextView(activity).apply {
            text = "Cancel"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            setPadding(dp(activity, 16f), dp(activity, 10f), dp(activity, 16f), dp(activity, 10f))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 20f).toFloat()
            }
            setOnClickListener { dialog.dismiss() }
        }
        val applyBtn = TextView(activity).apply {
            text = "Import"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(activity, 20f), dp(activity, 10f), dp(activity, 20f), dp(activity, 10f))
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(activity, 20f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(activity, 8f) }
            setOnClickListener {
                val raw = jsonInput.text?.toString().orEmpty()
                if (WhatsAppThemeState.importThemeJson(activity, raw)) {
                    onImported()
                    Toast.makeText(activity, "Theme imported", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                } else {
                    Toast.makeText(activity, "Invalid theme JSON", Toast.LENGTH_SHORT).show()
                }
            }
        }
        btnBar.addView(cancelBtn)
        btnBar.addView(applyBtn)
        btnScroll.addView(btnBar)
        root.addView(btnScroll)

        dialog = AlertDialog.Builder(activity).setView(root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, activity)
    }

    fun showThemeSettingsDialog(
        activity: Activity,
        isDark: Boolean,
        accent: Int,
        onRestart: () -> Unit,
    ) {
        val sp = WhatsAppPrefs.init(activity)
        WhatsAppThemeState.syncFromPrefs(activity)

        val bgColor = if (isDark) 0xFF0B141A.toInt() else 0xFFFFFFFF.toInt()
        val cardColor = if (isDark) 0xFF1F2C34.toInt() else 0xFFF0F2F5.toInt()
        val textPrimary = if (isDark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
        val textSecondary = if (isDark) 0xFF8696A0.toInt() else 0xFF667781.toInt()
        val dividerColor = if (isDark) 0xFF2A3942.toInt() else 0xFFE0E4E7.toInt()
        val headerBg = if (isDark) 0xFF1F2C34.toInt() else 0xFF008069.toInt()

        lateinit var dialog: AlertDialog

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(activity, 0.84f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(activity, 24f).toFloat()
            }
            clipToOutline = true
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 20f), dp(activity, 18f), dp(activity, 20f), dp(activity, 14f))
            setBackgroundColor(headerBg)
        }
        header.addView(TextView(activity).apply {
            text = "Theme"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(activity).apply {
            text = "Customize colors, chat screen, and navigation bar"
            textSize = 12.5f
            setTextColor(0xCCFFFFFF.toInt())
        })
        root.addView(header)

        val scroll = ScrollView(activity)
        val list = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 16f), dp(activity, 6f), dp(activity, 16f), dp(activity, 16f))
        }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        fun addSectionCard(title: String): LinearLayout {
            list.addView(TextView(activity).apply {
                text = title.uppercase(Locale.ROOT)
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(accent)
                setPadding(dp(activity, 6f), dp(activity, 14f), dp(activity, 6f), dp(activity, 6f))
            })
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(cardColor)
                    cornerRadius = dp(activity, 14f).toFloat()
                }
                setPadding(dp(activity, 16f), dp(activity, 6f), dp(activity, 16f), dp(activity, 6f))
            }
            list.addView(card)
            return card
        }

        val refreshCallbacks = mutableListOf<() -> Unit>()
        val dependentControls = mutableListOf<View>()
        val dependentRows = mutableListOf<View>()

        fun syncDependentEnabledState(isMasterEnabled: Boolean) {
            dependentControls.forEach { v ->
                v.isEnabled = isMasterEnabled
                v.isClickable = isMasterEnabled
            }
            dependentRows.forEach { v ->
                v.isEnabled = isMasterEnabled
                v.isClickable = isMasterEnabled
                v.alpha = if (isMasterEnabled) 1f else 0.42f
            }
        }

        fun addDivider(card: LinearLayout) {
            card.addView(View(activity).apply {
                setBackgroundColor(dividerColor)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1)
            })
        }

        fun addSwitchRow(
            card: LinearLayout,
            title: String,
            subtitle: String,
            getter: () -> Boolean,
            setter: (Boolean) -> Unit,
            isFirst: Boolean = false,
            isMasterToggle: Boolean = false,
        ) {
            if (!isFirst) addDivider(card)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(activity, 10f), 0, dp(activity, 10f))
            }
            val col = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(activity, 12f)
                }
            }
            col.addView(TextView(activity).apply {
                text = title
                textSize = 14.5f
                setTextColor(textPrimary)
            })
            col.addView(TextView(activity).apply {
                text = subtitle
                textSize = 12f
                setTextColor(textSecondary)
            })
            val sw = Switch(activity).apply {
                isChecked = getter()
                thumbTintList = ColorStateList.valueOf(if (isChecked) accent else textSecondary)
                setOnCheckedChangeListener { _, checked ->
                    setter(checked)
                    thumbTintList = ColorStateList.valueOf(if (checked) accent else textSecondary)
                    if (isMasterToggle) syncDependentEnabledState(checked)
                }
            }
            refreshCallbacks += {
                val v = getter()
                sw.isChecked = v
                sw.thumbTintList = ColorStateList.valueOf(if (v) accent else textSecondary)
            }
            row.addView(col)
            row.addView(sw)
            row.setOnClickListener {
                if (isMasterToggle || WhatsAppThemeState.enabled) sw.toggle()
            }
            if (!isMasterToggle) {
                dependentControls += sw
                dependentRows += row
            }
            card.addView(row)
        }

        fun addSliderRow(
            card: LinearLayout,
            title: String,
            unit: String,
            min: Int,
            max: Int,
            getter: () -> Int,
            setter: (Int) -> Unit,
            isFirst: Boolean = false,
        ) {
            if (!isFirst) addDivider(card)
            val wrap = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(0, dp(activity, 10f), 0, dp(activity, 10f))
            }
            val top = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            top.addView(TextView(activity).apply {
                text = title
                textSize = 14.5f
                setTextColor(textPrimary)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            val valueLabel = TextView(activity).apply {
                text = "${getter()}$unit"
                textSize = 13f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(accent)
            }
            top.addView(valueLabel)
            wrap.addView(top)

            val seek = SeekBar(activity).apply {
                this.max = max - min
                progress = (getter() - min).coerceIn(0, max - min)
                progressTintList = ColorStateList.valueOf(accent)
                thumbTintList = ColorStateList.valueOf(accent)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                        val v = min + p
                        valueLabel.text = "$v$unit"
                        if (fromUser) setter(v)
                    }
                    override fun onStartTrackingTouch(sb: SeekBar?) = Unit
                    override fun onStopTrackingTouch(sb: SeekBar?) = Unit
                })
            }
            refreshCallbacks += {
                val v = getter().coerceIn(min, max)
                seek.progress = v - min
                valueLabel.text = "$v$unit"
            }
            wrap.addView(seek)
            dependentControls += seek
            dependentRows += wrap
            card.addView(wrap)
        }

        fun addColorEntry(
            card: LinearLayout,
            title: String,
            prefKey: String,
            getter: () -> Int?,
            setter: (Int?) -> Unit,
            isFirst: Boolean = false,
        ) {
            if (!isFirst) addDivider(card)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(activity, 11f), 0, dp(activity, 11f))
            }
            val textCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(activity, 12f)
                }
            }
            val sub = TextView(activity).apply {
                text = WhatsAppThemeState.formatHex(getter())
                textSize = 12f
                setTextColor(textSecondary)
            }
            textCol.addView(TextView(activity).apply {
                text = title
                textSize = 14.5f
                setTextColor(textPrimary)
            })
            textCol.addView(sub)
            val swatch = View(activity).apply {
                val c = getter()
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(c ?: accent)
                    setStroke(dp(activity, 1.5f), textSecondary)
                }
                alpha = if (c != null) 1f else 0.35f
                layoutParams = LinearLayout.LayoutParams(dp(activity, 28f), dp(activity, 28f))
            }
            val refresh = {
                val c = getter()
                sub.text = WhatsAppThemeState.formatHex(c)
                (swatch.background as? GradientDrawable)?.setColor(c ?: accent)
                swatch.alpha = if (c != null) 1f else 0.35f
            }
            refreshCallbacks += refresh
            row.addView(textCol)
            row.addView(swatch)
            row.setOnClickListener {
                if (!WhatsAppThemeState.enabled) return@setOnClickListener
                showColorPickerDialog(activity, title, prefKey, isDark, accent) { chosen ->
                    setter(chosen)
                    refreshCallbacks.forEach { it() }
                }
            }
            dependentRows += row
            card.addView(row)
        }

        // 1. General
        val generalThemeCard = addSectionCard("General")
        addSwitchRow(
            generalThemeCard,
            "Custom theme",
            "Turn on custom colors, chat styling, and bar layout",
            { WhatsAppThemeState.enabled },
            {
                sp.edit().putBoolean(WhatsAppThemeState.KEY_ENABLED, it).apply()
                WhatsAppThemeState.enabled = it
            },
            isFirst = true,
            isMasterToggle = true,
        )
        addSwitchRow(
            generalThemeCard,
            "AMOLED black",
            "Pure black backgrounds when dark mode is on",
            { WhatsAppThemeState.amoledDark },
            {
                sp.edit().putBoolean(WhatsAppThemeState.KEY_AMOLED_DARK, it).apply()
                WhatsAppThemeState.amoledDark = it
            },
        )
        addSwitchRow(
            generalThemeCard,
            "Transparent system bars",
            "Blend status and navigation bars",
            { WhatsAppThemeState.transparentSystemBars },
            {
                sp.edit().putBoolean(WhatsAppThemeState.KEY_TRANSPARENT_BARS, it).apply()
                WhatsAppThemeState.transparentSystemBars = it
            },
        )

        fun addActionRow(card: LinearLayout, title: String, subtitle: String, onClick: () -> Unit) {
            addDivider(card)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(activity, 11f), 0, dp(activity, 11f))
            }
            val textCol = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(activity, 12f)
                }
            }
            textCol.addView(TextView(activity).apply {
                text = title
                textSize = 14.5f
                setTextColor(textPrimary)
            })
            textCol.addView(TextView(activity).apply {
                text = subtitle
                textSize = 12f
                setTextColor(textSecondary)
            })
            row.addView(textCol)
            row.addView(TextView(activity).apply {
                text = "›"
                textSize = 18f
                setTextColor(accent)
            })
            row.setOnClickListener { onClick() }
            card.addView(row)
        }

        addActionRow(generalThemeCard, "Export theme", "Copy your current theme settings as JSON") {
            val json = WhatsAppThemeState.exportThemeJson(activity)
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("NexFusion WhatsApp Theme", json))
            Toast.makeText(activity, "Theme copied to clipboard", Toast.LENGTH_SHORT).show()
        }
        addActionRow(generalThemeCard, "Import theme", "Paste an exported theme JSON to apply it") {
            showImportThemeDialog(activity, isDark, accent) {
                refreshCallbacks.forEach { it() }
                syncDependentEnabledState(WhatsAppThemeState.enabled)
            }
        }

        // 2. Navigation Bar
        val navCard = addSectionCard("Navigation Bar")
        addSwitchRow(
            navCard,
            "Floating bar",
            "Detach the bottom bar and float it above the screen",
            { WhatsAppThemeState.floatingBar },
            {
                sp.edit().putBoolean(WhatsAppThemeState.KEY_FLOATING_BAR, it).apply()
                WhatsAppThemeState.floatingBar = it
            },
            isFirst = true,
        )
        addSwitchRow(
            navCard,
            "Glass effect",
            "Frosted translucent background with subtle border",
            { WhatsAppThemeState.glassNavigation },
            {
                sp.edit().putBoolean(WhatsAppThemeState.KEY_GLASS_NAV, it).apply()
                WhatsAppThemeState.glassNavigation = it
            },
        )
        addSwitchRow(
            navCard,
            "Drop shadow",
            "Show shadow under the floating bar",
            { WhatsAppThemeState.floatingShadow },
            {
                sp.edit().putBoolean(WhatsAppThemeState.KEY_FLOATING_SHADOW, it).apply()
                WhatsAppThemeState.floatingShadow = it
            },
        )
        addSwitchRow(
            navCard,
            "Hide labels",
            "Show icons only in the bottom bar",
            { WhatsAppThemeState.floatingIconsOnly },
            {
                sp.edit().putBoolean(WhatsAppThemeState.KEY_FLOATING_ICONS_ONLY, it).apply()
                WhatsAppThemeState.floatingIconsOnly = it
            },
        )

        // Shape selector row
        addDivider(navCard)
        val shapeWrap = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(activity, 10f), 0, dp(activity, 10f))
        }
        shapeWrap.addView(TextView(activity).apply {
            text = "Shape"
            textSize = 14.5f
            setTextColor(textPrimary)
            setPadding(0, 0, 0, dp(activity, 8f))
        })
        val shapeScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
        }
        val shapeRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.START
        }
        val shapes = listOf("pill" to "Pill", "squircle" to "Squircle", "rounded" to "Rounded", "sharp" to "Square", "custom" to "Custom")
        val shapeButtons = mutableListOf<Pair<String, TextView>>()
        fun styleShapeButtons() {
            shapeButtons.forEach { (id, btn) ->
                val selected = WhatsAppThemeState.floatingShape == id
                btn.background = GradientDrawable().apply {
                    setColor(if (selected) accent else bgColor)
                    cornerRadius = dp(activity, 14f).toFloat()
                    setStroke(dp(activity, 1f), if (selected) accent else dividerColor)
                }
                btn.setTextColor(if (selected) Color.WHITE else textPrimary)
            }
        }
        shapes.forEach { (id, label) ->
            val btn = TextView(activity).apply {
                text = label
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                setPadding(dp(activity, 10f), dp(activity, 6f), dp(activity, 10f), dp(activity, 6f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginEnd = dp(activity, 6f) }
                setOnClickListener {
                    if (!WhatsAppThemeState.enabled) return@setOnClickListener
                    sp.edit().putString(WhatsAppThemeState.KEY_FLOATING_SHAPE, id).apply()
                    WhatsAppThemeState.floatingShape = id
                    val mappedRadius = when (id) {
                        "pill" -> 30
                        "squircle" -> 18
                        "rounded" -> 12
                        "sharp" -> 0
                        else -> WhatsAppThemeState.floatingRadiusDp
                    }
                    sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_RADIUS, mappedRadius).apply()
                    WhatsAppThemeState.floatingRadiusDp = mappedRadius
                    styleShapeButtons()
                    refreshCallbacks.forEach { cb -> cb() }
                }
            }
            dependentControls += btn
            shapeButtons += id to btn
            shapeRow.addView(btn)
        }
        styleShapeButtons()
        refreshCallbacks += { styleShapeButtons() }
        shapeScroll.addView(shapeRow)
        shapeWrap.addView(shapeScroll)
        dependentRows += shapeWrap
        navCard.addView(shapeWrap)

        addSliderRow(
            navCard,
            "Corner roundness",
            "dp",
            0,
            36,
            { WhatsAppThemeState.floatingRadiusDp },
            {
                sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_RADIUS, it)
                    .putString(WhatsAppThemeState.KEY_FLOATING_SHAPE, "custom").apply()
                WhatsAppThemeState.floatingRadiusDp = it
                WhatsAppThemeState.floatingShape = "custom"
                styleShapeButtons()
            },
        )
        addSliderRow(
            navCard,
            "Side spacing",
            "dp",
            0,
            32,
            { WhatsAppThemeState.floatingSideMarginDp },
            {
                sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_SIDE_MARGIN, it).apply()
                WhatsAppThemeState.floatingSideMarginDp = it
            },
        )
        addSliderRow(
            navCard,
            "Bottom spacing",
            "dp",
            0,
            36,
            { WhatsAppThemeState.floatingBottomMarginDp },
            {
                sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_BOTTOM_MARGIN, it).apply()
                WhatsAppThemeState.floatingBottomMarginDp = it
            },
        )
        addSliderRow(
            navCard,
            "Opacity",
            "%",
            0,
            100,
            { WhatsAppThemeState.floatingOpacityPct },
            {
                sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_OPACITY, it).apply()
                WhatsAppThemeState.floatingOpacityPct = it
            },
        )
        addSliderRow(
            navCard,
            "Border thickness",
            "dp",
            0,
            4,
            { WhatsAppThemeState.floatingBorderWidthDp },
            {
                sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_BORDER_WIDTH, it).apply()
                WhatsAppThemeState.floatingBorderWidthDp = it
            },
        )
        addSliderRow(
            navCard,
            "Height padding",
            "dp",
            0,
            16,
            { WhatsAppThemeState.floatingPaddingVDp },
            {
                sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_PADDING_V, it).apply()
                WhatsAppThemeState.floatingPaddingVDp = it
            },
        )

        // 3. Chat Screen (Private & Group)
        val chatCard = addSectionCard("Chat Screen")
        addColorEntry(chatCard, "Top bar", WhatsAppThemeState.KEY_CHAT_HEADER, { WhatsAppThemeState.chatHeaderColor }, { WhatsAppThemeState.chatHeaderColor = it }, isFirst = true)
        addColorEntry(chatCard, "Top bar text", WhatsAppThemeState.KEY_CHAT_HEADER_TEXT, { WhatsAppThemeState.chatHeaderTextColor }, { WhatsAppThemeState.chatHeaderTextColor = it })
        addColorEntry(chatCard, "Chat wallpaper", WhatsAppThemeState.KEY_CHAT_BG, { WhatsAppThemeState.chatBackgroundColor }, { WhatsAppThemeState.chatBackgroundColor = it })
        addColorEntry(chatCard, "Message input bar", WhatsAppThemeState.KEY_CHAT_INPUT, { WhatsAppThemeState.chatInputColor }, { WhatsAppThemeState.chatInputColor = it })
        addColorEntry(chatCard, "Sent bubble", WhatsAppThemeState.KEY_BUBBLE_OUT, { WhatsAppThemeState.outgoingBubbleColor }, { WhatsAppThemeState.outgoingBubbleColor = it })
        addColorEntry(chatCard, "Received bubble", WhatsAppThemeState.KEY_BUBBLE_IN, { WhatsAppThemeState.incomingBubbleColor }, { WhatsAppThemeState.incomingBubbleColor = it })

        // 4. App Colors
        val colorsCard = addSectionCard("App Colors")
        addColorEntry(colorsCard, "Accent", WhatsAppThemeState.KEY_ACCENT, { WhatsAppThemeState.accentColor }, { WhatsAppThemeState.accentColor = it }, isFirst = true)
        addColorEntry(colorsCard, "Home top bar", WhatsAppThemeState.KEY_TOOLBAR, { WhatsAppThemeState.toolbarColor }, { WhatsAppThemeState.toolbarColor = it })
        addColorEntry(colorsCard, "Background", WhatsAppThemeState.KEY_BG, { WhatsAppThemeState.backgroundColor }, { WhatsAppThemeState.backgroundColor = it })
        addColorEntry(colorsCard, "Primary text", WhatsAppThemeState.KEY_TEXT_PRIMARY, { WhatsAppThemeState.primaryTextColor }, { WhatsAppThemeState.primaryTextColor = it })
        addColorEntry(colorsCard, "Secondary text", WhatsAppThemeState.KEY_TEXT_SECONDARY, { WhatsAppThemeState.secondaryTextColor }, { WhatsAppThemeState.secondaryTextColor = it })
        addColorEntry(colorsCard, "Status bar", WhatsAppThemeState.KEY_STATUS_BAR, { WhatsAppThemeState.statusBarColor }, { WhatsAppThemeState.statusBarColor = it })
        addColorEntry(colorsCard, "System nav bar", WhatsAppThemeState.KEY_NAV_BAR, { WhatsAppThemeState.navBarColor }, { WhatsAppThemeState.navBarColor = it })

        // 5. Bar Colors
        val barColorsCard = addSectionCard("Bar Colors")
        addColorEntry(barColorsCard, "Bar background", WhatsAppThemeState.KEY_FLOATING_BG, { WhatsAppThemeState.floatingBgColor }, { WhatsAppThemeState.floatingBgColor = it }, isFirst = true)
        addColorEntry(barColorsCard, "Bar border", WhatsAppThemeState.KEY_FLOATING_BORDER, { WhatsAppThemeState.floatingBorderColor }, { WhatsAppThemeState.floatingBorderColor = it })
        addColorEntry(barColorsCard, "Active tab highlight", WhatsAppThemeState.KEY_NAV_INDICATOR, { WhatsAppThemeState.navIndicatorColor }, { WhatsAppThemeState.navIndicatorColor = it })

        syncDependentEnabledState(WhatsAppThemeState.enabled)

        // Bottom pill button bar (exact NexFusion style, horizontally scrollable on narrow screens)
        val btnScroll = HorizontalScrollView(activity).apply {
            isHorizontalScrollBarEnabled = false
            isFillViewport = true
        }
        val btnBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(dp(activity, 16f), dp(activity, 10f), dp(activity, 16f), dp(activity, 14f))
        }
        val resetAllBtn = TextView(activity).apply {
            text = "Reset"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            setPadding(dp(activity, 16f), dp(activity, 10f), dp(activity, 16f), dp(activity, 10f))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 20f).toFloat()
            }
            setOnClickListener {
                WhatsAppThemeState.resetAll(activity)
                refreshCallbacks.forEach { it() }
                syncDependentEnabledState(false)
                Toast.makeText(activity, "Theme reset", Toast.LENGTH_SHORT).show()
            }
        }
        val closeBtn = TextView(activity).apply {
            text = "Close"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            setPadding(dp(activity, 18f), dp(activity, 10f), dp(activity, 18f), dp(activity, 10f))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(activity, 20f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(activity, 8f) }
            setOnClickListener { dialog.dismiss() }
        }
        val restartBtn = TextView(activity).apply {
            text = "Restart"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(activity, 18f), dp(activity, 10f), dp(activity, 18f), dp(activity, 10f))
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(activity, 20f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(activity, 8f) }
            setOnClickListener {
                Toast.makeText(activity, "Restarting WhatsApp…", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                onRestart()
            }
        }
        btnBar.addView(resetAllBtn)
        btnBar.addView(closeBtn)
        btnBar.addView(restartBtn)
        btnScroll.addView(btnBar)
        root.addView(btnScroll)

        dialog = AlertDialog.Builder(activity).setView(root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, activity)
    }
}
