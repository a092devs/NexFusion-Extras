// Theme Coordinator, Liquid Glass, and UI presets inspired by cq61tech/WhatsPosed (GPL-3.0).
// https://github.com/cq61tech/WhatsPosed
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.whatsapp

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.res.AssetManager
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
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.DrawableWrapper
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.NinePatchDrawable
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.StateListDrawable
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
    const val KEY_ACTIVE_THEME = "active_ui_theme" // default, ios27, miuix, material_expressive, skeuoui, custom
    const val KEY_IOS27_OLED_CANVAS = "ios27_oled_canvas"
    const val KEY_IOS27_TRANSLUCENT_HEADER = "ios27_translucent_header"
    const val KEY_IOS27_GLASS_CHAT = "liquid_glass_chat"
    const val KEY_IOS27_GLASS_OVERLAYS = "ios27_glass_overlays"
    const val KEY_IOS27_BUBBLES = "ios27_bubbles"
    const val KEY_IOS27_HIDE_EXTRA_ICONS = "ios27_hide_extra_icons"
    const val KEY_MONET_DYNAMIC = "theme_monet_dynamic"
    const val KEY_SKEUO_BEVEL = "theme_skeuo_bevel"
    const val KEY_FLOATING_BAR = "theme_floating_bar"
    const val KEY_FLOATING_SHAPE = "theme_floating_shape" // pill, squircle, rounded, sharp, custom
    const val KEY_FLOATING_RADIUS = "theme_floating_radius" // dp 0..36
    const val KEY_FLOATING_SIDE_MARGIN = "theme_floating_side_margin" // dp 0..32
    const val KEY_FLOATING_BOTTOM_MARGIN = "theme_floating_bottom_margin" // dp 0..36
    const val KEY_FLOATING_OPACITY = "theme_floating_opacity" // % 0..100
    const val KEY_FLOATING_BORDER_WIDTH = "theme_floating_border_width" // dp 0..4
    const val KEY_FLOATING_PADDING_V = "theme_floating_padding_v" // dp 0..16
    const val KEY_FLOATING_PADDING_H = "theme_floating_padding_h" // dp 0..24
    const val KEY_FLOATING_BAR_HEIGHT = "theme_floating_bar_height" // dp 0=auto, 44..96
    const val KEY_FLOATING_ICON_SIZE = "theme_floating_icon_size" // dp 18..32
    const val KEY_FLOATING_TEXT_SIZE = "theme_floating_text_size" // sp 9..15
    const val KEY_FLOATING_SHADOW = "theme_floating_shadow"
    const val KEY_FLOATING_ICONS_ONLY = "theme_floating_icons_only"
    const val KEY_FLOATING_HAPTICS = "theme_floating_haptics"
    const val KEY_THEME_PRESET = "theme_preset" // default, custom, ios, miuix, material, monet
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
    const val KEY_NAV_SELECTED = "theme_nav_selected_color"
    const val KEY_NAV_UNSELECTED = "theme_nav_unselected_color"
    const val KEY_BUBBLE_OUT = "theme_bubble_outgoing_color"
    const val KEY_BUBBLE_IN = "theme_bubble_incoming_color"
    const val KEY_CHAT_HEADER = "theme_chat_header_color"
    const val KEY_CHAT_HEADER_TEXT = "theme_chat_header_text_color"
    const val KEY_CHAT_BG = "theme_chat_bg_color"
    const val KEY_CHAT_INPUT = "theme_chat_input_color"
    const val KEY_STATUS_BAR = "theme_status_bar_color"
    const val KEY_NAV_BAR = "theme_nav_bar_color"

    @Volatile var enabled = false
    @Volatile var activeTheme = "default"
    @Volatile var ios27OledCanvas = true
    @Volatile var ios27TranslucentHeader = true
    @Volatile var ios27GlassChat = true
    @Volatile var ios27GlassOverlays = true
    @Volatile var ios27Bubbles = true
    @Volatile var ios27HideExtraIcons = false
    @Volatile var monetDynamic = true
    @Volatile var skeuoBevel = true
    @Volatile var floatingBar = false
    @Volatile var floatingShape = "pill"
    @Volatile var floatingRadiusDp = 28
    @Volatile var floatingSideMarginDp = 12
    @Volatile var floatingBottomMarginDp = 14
    @Volatile var floatingOpacityPct = 85
    @Volatile var floatingBorderWidthDp = 1
    @Volatile var floatingPaddingVDp = 4
    @Volatile var floatingPaddingHDp = 4
    @Volatile var floatingBarHeightDp = 0 // 0 = auto (wrap content)
    @Volatile var floatingIconSizeDp = 0 // 0 = WhatsApp default
    @Volatile var floatingTextSizeSp = 0 // 0 = WhatsApp default
    @Volatile var floatingShadow = true
    @Volatile var floatingIconsOnly = false
    @Volatile var floatingHaptics = false
    @Volatile var themePreset = "default"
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
    @Volatile var navSelectedColor: Int? = null
    @Volatile var navUnselectedColor: Int? = null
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
        val savedActive = sp.getString(KEY_ACTIVE_THEME, null)
        val legacyPreset = sp.getString(KEY_THEME_PRESET, "default") ?: "default"
        val legacyEnabled = sp.getBoolean(KEY_ENABLED, false)
        activeTheme = when {
            !savedActive.isNullOrBlank() -> savedActive
            !legacyEnabled -> "default"
            legacyPreset == "ios" || legacyPreset == "ios_stock" -> "ios27"
            legacyPreset == "miuix" -> "miuix"
            legacyPreset == "material" || legacyPreset == "monet" -> "material_expressive"
            legacyPreset == "skeuoui" -> "skeuoui"
            else -> "custom"
        }
        enabled = activeTheme != "default" || legacyEnabled
        ios27OledCanvas = sp.getBoolean(KEY_IOS27_OLED_CANVAS, true)
        ios27TranslucentHeader = sp.getBoolean(KEY_IOS27_TRANSLUCENT_HEADER, true)
        ios27GlassChat = sp.getBoolean(KEY_IOS27_GLASS_CHAT, true)
        ios27GlassOverlays = sp.getBoolean(KEY_IOS27_GLASS_OVERLAYS, true)
        ios27Bubbles = sp.getBoolean(KEY_IOS27_BUBBLES, true)
        ios27HideExtraIcons = sp.getBoolean(KEY_IOS27_HIDE_EXTRA_ICONS, false)
        monetDynamic = sp.getBoolean(KEY_MONET_DYNAMIC, true)
        skeuoBevel = sp.getBoolean(KEY_SKEUO_BEVEL, true)
        floatingBar = sp.getBoolean(KEY_FLOATING_BAR, false)
        floatingShape = sp.getString(KEY_FLOATING_SHAPE, "pill") ?: "pill"
        floatingRadiusDp = sp.getInt(KEY_FLOATING_RADIUS, 36).coerceIn(0, 60)
        floatingSideMarginDp = sp.getInt(KEY_FLOATING_SIDE_MARGIN, 12).coerceIn(0, 48)
        floatingBottomMarginDp = sp.getInt(KEY_FLOATING_BOTTOM_MARGIN, 14).coerceIn(0, 48)
        floatingOpacityPct = sp.getInt(KEY_FLOATING_OPACITY, 85).coerceIn(0, 100)
        floatingBorderWidthDp = sp.getInt(KEY_FLOATING_BORDER_WIDTH, 1).coerceIn(0, 4)
        floatingPaddingVDp = sp.getInt(KEY_FLOATING_PADDING_V, 4).coerceIn(0, 24)
        floatingPaddingHDp = sp.getInt(KEY_FLOATING_PADDING_H, 4).coerceIn(0, 32)
        floatingBarHeightDp = sp.getInt(KEY_FLOATING_BAR_HEIGHT, 0).let { if (it == 0) 0 else it.coerceIn(44, 96) }
        floatingIconSizeDp = sp.getInt(KEY_FLOATING_ICON_SIZE, 0).let { if (it == 0) 0 else it.coerceIn(18, 34) }
        floatingTextSizeSp = sp.getInt(KEY_FLOATING_TEXT_SIZE, 0).let { if (it == 0) 0 else it.coerceIn(9, 15) }
        floatingShadow = sp.getBoolean(KEY_FLOATING_SHADOW, true)
        floatingIconsOnly = sp.getBoolean(KEY_FLOATING_ICONS_ONLY, false)
        floatingHaptics = sp.getBoolean(KEY_FLOATING_HAPTICS, false)
        themePreset = sp.getString(KEY_THEME_PRESET, "default") ?: "default"
        glassNavigation = sp.getBoolean(KEY_GLASS_NAV, false)
        amoledDark = sp.getBoolean(KEY_AMOLED_DARK, false)
        transparentSystemBars = sp.getBoolean(KEY_TRANSPARENT_BARS, false)
        enabled = activeTheme != "default" || legacyEnabled || amoledDark || transparentSystemBars

        accentColor = parseColorSafe(sp.getString(KEY_ACCENT, null))
        toolbarColor = parseColorSafe(sp.getString(KEY_TOOLBAR, null))
        backgroundColor = parseColorSafe(sp.getString(KEY_BG, null))
        primaryTextColor = parseColorSafe(sp.getString(KEY_TEXT_PRIMARY, null))
        secondaryTextColor = parseColorSafe(sp.getString(KEY_TEXT_SECONDARY, null))
        floatingBgColor = parseColorSafe(sp.getString(KEY_FLOATING_BG, null))
        floatingBorderColor = parseColorSafe(sp.getString(KEY_FLOATING_BORDER, null))
        navIndicatorColor = parseColorSafe(sp.getString(KEY_NAV_INDICATOR, null))
        navSelectedColor = parseColorSafe(sp.getString(KEY_NAV_SELECTED, null))
        navUnselectedColor = parseColorSafe(sp.getString(KEY_NAV_UNSELECTED, null))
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
            putString(KEY_ACTIVE_THEME, "default")
            putBoolean(KEY_IOS27_OLED_CANVAS, true)
            putBoolean(KEY_IOS27_TRANSLUCENT_HEADER, true)
            putBoolean(KEY_IOS27_GLASS_CHAT, true)
            putBoolean(KEY_IOS27_GLASS_OVERLAYS, true)
            putBoolean(KEY_IOS27_BUBBLES, true)
            putBoolean(KEY_IOS27_HIDE_EXTRA_ICONS, false)
            putBoolean(KEY_MONET_DYNAMIC, true)
            putBoolean(KEY_SKEUO_BEVEL, true)
            putBoolean(KEY_FLOATING_BAR, false)
            putString(KEY_FLOATING_SHAPE, "pill")
            putInt(KEY_FLOATING_RADIUS, 28)
            putInt(KEY_FLOATING_SIDE_MARGIN, 12)
            putInt(KEY_FLOATING_BOTTOM_MARGIN, 14)
            putInt(KEY_FLOATING_OPACITY, 85)
            putInt(KEY_FLOATING_BORDER_WIDTH, 1)
            putInt(KEY_FLOATING_PADDING_V, 4)
            putInt(KEY_FLOATING_BAR_HEIGHT, 0)
            putBoolean(KEY_FLOATING_SHADOW, true)
            putBoolean(KEY_FLOATING_ICONS_ONLY, false)
            putString(KEY_THEME_PRESET, "default")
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
        obj.put("version", 2)
        obj.put(KEY_ENABLED, enabled)
        obj.put(KEY_ACTIVE_THEME, activeTheme)
        obj.put(KEY_IOS27_OLED_CANVAS, ios27OledCanvas)
        obj.put(KEY_IOS27_TRANSLUCENT_HEADER, ios27TranslucentHeader)
        obj.put(KEY_IOS27_GLASS_CHAT, ios27GlassChat)
        obj.put(KEY_IOS27_GLASS_OVERLAYS, ios27GlassOverlays)
        obj.put(KEY_IOS27_BUBBLES, ios27Bubbles)
        obj.put(KEY_IOS27_HIDE_EXTRA_ICONS, ios27HideExtraIcons)
        obj.put(KEY_MONET_DYNAMIC, monetDynamic)
        obj.put(KEY_SKEUO_BEVEL, skeuoBevel)
        obj.put(KEY_FLOATING_BAR, floatingBar)
        obj.put(KEY_FLOATING_SHAPE, floatingShape)
        obj.put(KEY_FLOATING_RADIUS, floatingRadiusDp)
        obj.put(KEY_FLOATING_SIDE_MARGIN, floatingSideMarginDp)
        obj.put(KEY_FLOATING_BOTTOM_MARGIN, floatingBottomMarginDp)
        obj.put(KEY_FLOATING_OPACITY, floatingOpacityPct)
        obj.put(KEY_FLOATING_BORDER_WIDTH, floatingBorderWidthDp)
        obj.put(KEY_FLOATING_PADDING_V, floatingPaddingVDp)
        obj.put(KEY_FLOATING_PADDING_H, floatingPaddingHDp)
        obj.put(KEY_FLOATING_BAR_HEIGHT, floatingBarHeightDp)
        obj.put(KEY_FLOATING_ICON_SIZE, floatingIconSizeDp)
        obj.put(KEY_FLOATING_TEXT_SIZE, floatingTextSizeSp)
        obj.put(KEY_FLOATING_SHADOW, floatingShadow)
        obj.put(KEY_FLOATING_ICONS_ONLY, floatingIconsOnly)
        obj.put(KEY_FLOATING_HAPTICS, floatingHaptics)
        obj.put(KEY_THEME_PRESET, themePreset)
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
            KEY_NAV_SELECTED to navSelectedColor,
            KEY_NAV_UNSELECTED to navUnselectedColor,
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
        if (obj.has(KEY_ACTIVE_THEME)) ed.putString(KEY_ACTIVE_THEME, obj.optString(KEY_ACTIVE_THEME, "custom"))
        if (obj.has(KEY_IOS27_OLED_CANVAS)) ed.putBoolean(KEY_IOS27_OLED_CANVAS, obj.optBoolean(KEY_IOS27_OLED_CANVAS, true))
        if (obj.has(KEY_IOS27_TRANSLUCENT_HEADER)) ed.putBoolean(KEY_IOS27_TRANSLUCENT_HEADER, obj.optBoolean(KEY_IOS27_TRANSLUCENT_HEADER, true))
        if (obj.has(KEY_IOS27_GLASS_CHAT)) ed.putBoolean(KEY_IOS27_GLASS_CHAT, obj.optBoolean(KEY_IOS27_GLASS_CHAT, true))
        if (obj.has(KEY_IOS27_GLASS_OVERLAYS)) ed.putBoolean(KEY_IOS27_GLASS_OVERLAYS, obj.optBoolean(KEY_IOS27_GLASS_OVERLAYS, true))
        if (obj.has(KEY_IOS27_BUBBLES)) ed.putBoolean(KEY_IOS27_BUBBLES, obj.optBoolean(KEY_IOS27_BUBBLES, true))
        if (obj.has(KEY_IOS27_HIDE_EXTRA_ICONS)) ed.putBoolean(KEY_IOS27_HIDE_EXTRA_ICONS, obj.optBoolean(KEY_IOS27_HIDE_EXTRA_ICONS, false))
        if (obj.has(KEY_MONET_DYNAMIC)) ed.putBoolean(KEY_MONET_DYNAMIC, obj.optBoolean(KEY_MONET_DYNAMIC, true))
        if (obj.has(KEY_SKEUO_BEVEL)) ed.putBoolean(KEY_SKEUO_BEVEL, obj.optBoolean(KEY_SKEUO_BEVEL, true))
        if (obj.has(KEY_FLOATING_BAR)) ed.putBoolean(KEY_FLOATING_BAR, obj.optBoolean(KEY_FLOATING_BAR, false))
        if (obj.has(KEY_FLOATING_SHAPE)) {
            val s = obj.optString(KEY_FLOATING_SHAPE, "pill")
            if (s in setOf("pill", "squircle", "rounded", "sharp", "custom")) {
                ed.putString(KEY_FLOATING_SHAPE, s)
            }
        }
        if (obj.has(KEY_FLOATING_RADIUS)) ed.putInt(KEY_FLOATING_RADIUS, obj.optInt(KEY_FLOATING_RADIUS, 36).coerceIn(0, 60))
        if (obj.has(KEY_FLOATING_SIDE_MARGIN)) ed.putInt(KEY_FLOATING_SIDE_MARGIN, obj.optInt(KEY_FLOATING_SIDE_MARGIN, 12).coerceIn(0, 48))
        if (obj.has(KEY_FLOATING_BOTTOM_MARGIN)) ed.putInt(KEY_FLOATING_BOTTOM_MARGIN, obj.optInt(KEY_FLOATING_BOTTOM_MARGIN, 14).coerceIn(0, 48))
        if (obj.has(KEY_FLOATING_OPACITY)) ed.putInt(KEY_FLOATING_OPACITY, obj.optInt(KEY_FLOATING_OPACITY, 85).coerceIn(0, 100))
        if (obj.has(KEY_FLOATING_BORDER_WIDTH)) ed.putInt(KEY_FLOATING_BORDER_WIDTH, obj.optInt(KEY_FLOATING_BORDER_WIDTH, 1).coerceIn(0, 4))
        if (obj.has(KEY_FLOATING_PADDING_V)) ed.putInt(KEY_FLOATING_PADDING_V, obj.optInt(KEY_FLOATING_PADDING_V, 4).coerceIn(0, 24))
        if (obj.has(KEY_FLOATING_BAR_HEIGHT)) {
            val h = obj.optInt(KEY_FLOATING_BAR_HEIGHT, 0)
            ed.putInt(KEY_FLOATING_BAR_HEIGHT, if (h == 0) 0 else h.coerceIn(44, 96))
        }
        if (obj.has(KEY_FLOATING_PADDING_H)) ed.putInt(KEY_FLOATING_PADDING_H, obj.optInt(KEY_FLOATING_PADDING_H, 4).coerceIn(0, 32))
        if (obj.has(KEY_FLOATING_ICON_SIZE)) ed.putInt(KEY_FLOATING_ICON_SIZE, obj.optInt(KEY_FLOATING_ICON_SIZE, 0).let { if (it <= 0) 0 else it.coerceIn(18, 34) })
        if (obj.has(KEY_FLOATING_TEXT_SIZE)) ed.putInt(KEY_FLOATING_TEXT_SIZE, obj.optInt(KEY_FLOATING_TEXT_SIZE, 0).let { if (it <= 0) 0 else it.coerceIn(9, 15) })
        if (obj.has(KEY_FLOATING_SHADOW)) ed.putBoolean(KEY_FLOATING_SHADOW, obj.optBoolean(KEY_FLOATING_SHADOW, true))
        if (obj.has(KEY_FLOATING_ICONS_ONLY)) ed.putBoolean(KEY_FLOATING_ICONS_ONLY, obj.optBoolean(KEY_FLOATING_ICONS_ONLY, false))
        if (obj.has(KEY_FLOATING_HAPTICS)) ed.putBoolean(KEY_FLOATING_HAPTICS, obj.optBoolean(KEY_FLOATING_HAPTICS, false))
        if (obj.has(KEY_THEME_PRESET)) ed.putString(KEY_THEME_PRESET, obj.optString(KEY_THEME_PRESET, "custom"))
        if (obj.has(KEY_GLASS_NAV)) ed.putBoolean(KEY_GLASS_NAV, obj.optBoolean(KEY_GLASS_NAV, false))
        if (obj.has(KEY_AMOLED_DARK)) ed.putBoolean(KEY_AMOLED_DARK, obj.optBoolean(KEY_AMOLED_DARK, false))
        if (obj.has(KEY_TRANSPARENT_BARS)) ed.putBoolean(KEY_TRANSPARENT_BARS, obj.optBoolean(KEY_TRANSPARENT_BARS, false))

        val colorKeys = listOf(
            KEY_ACCENT, KEY_TOOLBAR, KEY_BG, KEY_TEXT_PRIMARY, KEY_TEXT_SECONDARY,
            KEY_FLOATING_BG, KEY_FLOATING_BORDER, KEY_NAV_INDICATOR, KEY_NAV_SELECTED, KEY_NAV_UNSELECTED,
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
        "pill" -> 42
        "squircle" -> 22
        "rounded" -> 14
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

    fun activeThemeDisplayName(id: String = activeTheme): String = when (id) {
        "ios27" -> "iOS 27 (Liquid Glass)"
        "miuix" -> "MIUIX (HyperOS)"
        "material_expressive" -> "Material Expressive"
        "skeuoui" -> "SkeuoUI"
        "custom" -> "Custom"
        else -> "Default (Native)"
    }

    fun resolveMonetAccent(context: Context): Int? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
        return runCatching {
            val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES
            val resId = if (isNight) {
                android.R.color.system_accent1_200
            } else {
                android.R.color.system_accent1_500
            }
            context.getColor(resId)
        }.getOrNull()
    }

    fun ensureCustomIfDefault(context: Context) {
        if (activeTheme == "default") {
            activeTheme = "custom"
            enabled = true
            themePreset = "custom"
            WhatsAppPrefs.init(context).edit()
                .putString(KEY_ACTIVE_THEME, "custom")
                .putString(KEY_THEME_PRESET, "custom")
                .putBoolean(KEY_ENABLED, true)
                .apply()
        } else if (!enabled) {
            enabled = true
            WhatsAppPrefs.init(context).edit().putBoolean(KEY_ENABLED, true).apply()
        }
    }

    fun applyActiveTheme(context: Context, themeId: String) {
        val sp = WhatsAppPrefs.init(context)
        val ed = sp.edit()
        ed.putString(KEY_ACTIVE_THEME, themeId)
        ed.putBoolean(KEY_ENABLED, themeId != "default")
        when (themeId) {
            "default" -> {
                ed.putString(KEY_THEME_PRESET, "default")
                    .putBoolean(KEY_FLOATING_BAR, false)
                    .putBoolean(KEY_GLASS_NAV, false)
                    .putBoolean(KEY_AMOLED_DARK, false)
                    .putBoolean(KEY_TRANSPARENT_BARS, false)
                    .putBoolean(KEY_FLOATING_ICONS_ONLY, false)
                    .remove(KEY_ACCENT).remove(KEY_TOOLBAR).remove(KEY_BG)
                    .remove(KEY_TEXT_PRIMARY).remove(KEY_TEXT_SECONDARY)
                    .remove(KEY_FLOATING_BG).remove(KEY_FLOATING_BORDER)
                    .remove(KEY_NAV_INDICATOR).remove(KEY_NAV_SELECTED).remove(KEY_NAV_UNSELECTED)
                    .remove(KEY_BUBBLE_OUT).remove(KEY_BUBBLE_IN)
                    .remove(KEY_CHAT_HEADER).remove(KEY_CHAT_HEADER_TEXT)
                    .remove(KEY_CHAT_BG).remove(KEY_CHAT_INPUT)
                    .remove(KEY_STATUS_BAR).remove(KEY_NAV_BAR)
            }
            "ios27" -> {
                val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val oled = sp.getBoolean(KEY_IOS27_OLED_CANVAS, true)
                val iosBlue = if (isNight) "#0A84FF" else "#007AFF"
                ed.putString(KEY_THEME_PRESET, "ios")
                    .putBoolean(KEY_FLOATING_BAR, true)
                    .putBoolean(KEY_GLASS_NAV, true)
                    .putString(KEY_FLOATING_SHAPE, "pill")
                    .putInt(KEY_FLOATING_RADIUS, 42)
                    .putInt(KEY_FLOATING_OPACITY, 76)
                    .putInt(KEY_FLOATING_BORDER_WIDTH, 1)
                    .putBoolean(KEY_TRANSPARENT_BARS, true)
                    .putBoolean(KEY_AMOLED_DARK, oled)
                    .putString(KEY_ACCENT, iosBlue)
                    .putString(KEY_NAV_SELECTED, iosBlue)
                    .remove(KEY_FLOATING_BG)
                    .remove(KEY_FLOATING_BORDER)
                    .remove(KEY_NAV_INDICATOR)
                    .remove(KEY_TOOLBAR)
                    .remove(KEY_BG)
            }
            "miuix" -> {
                val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                ed.putString(KEY_THEME_PRESET, "miuix")
                    .putBoolean(KEY_FLOATING_BAR, true)
                    .putBoolean(KEY_GLASS_NAV, false)
                    .putBoolean(KEY_AMOLED_DARK, false)
                    .putString(KEY_FLOATING_SHAPE, "pill")
                    .putInt(KEY_FLOATING_RADIUS, 42)
                    .putInt(KEY_FLOATING_OPACITY, 92)
                    .putInt(KEY_FLOATING_BORDER_WIDTH, 1)
                    .putBoolean(KEY_TRANSPARENT_BARS, true)
                    .putString(KEY_ACCENT, "#0D84FF")
                    .putString(KEY_NAV_SELECTED, "#0D84FF")
                    .putString(KEY_FLOATING_BG, if (isNight) "#1C1F26" else "#F4F6FA")
                    .putString(KEY_NAV_INDICATOR, if (isNight) "#2E0D84FF" else "#220D84FF")
                    .remove(KEY_FLOATING_BORDER)
                    .remove(KEY_TOOLBAR)
                    .remove(KEY_BG)
            }
            "material_expressive" -> {
                val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                val monet = if (sp.getBoolean(KEY_MONET_DYNAMIC, true)) resolveMonetAccent(context) else null
                ed.putString(KEY_THEME_PRESET, "material")
                    .putBoolean(KEY_FLOATING_BAR, true)
                    .putBoolean(KEY_GLASS_NAV, false)
                    .putBoolean(KEY_AMOLED_DARK, false)
                    .putString(KEY_FLOATING_SHAPE, "squircle")
                    .putInt(KEY_FLOATING_RADIUS, 26)
                    .putInt(KEY_FLOATING_OPACITY, 95)
                    .putInt(KEY_FLOATING_BORDER_WIDTH, 0)
                    .putBoolean(KEY_TRANSPARENT_BARS, true)
                    .remove(KEY_FLOATING_BG)
                    .remove(KEY_FLOATING_BORDER)
                    .remove(KEY_TOOLBAR)
                    .remove(KEY_BG)
                if (monet != null) {
                    val hex = formatHex(monet)
                    val indAlpha = if (isNight) 0x38 else 0x26
                    val indHex = String.format(Locale.ROOT, "#%08X", (monet and 0x00FFFFFF) or (indAlpha shl 24))
                    ed.putString(KEY_ACCENT, hex)
                        .putString(KEY_NAV_SELECTED, hex)
                        .putString(KEY_NAV_INDICATOR, indHex)
                }
            }
            "skeuoui" -> {
                val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                    Configuration.UI_MODE_NIGHT_YES
                ed.putString(KEY_THEME_PRESET, "skeuoui")
                    .putBoolean(KEY_FLOATING_BAR, true)
                    .putBoolean(KEY_GLASS_NAV, false)
                    .putString(KEY_FLOATING_SHAPE, "squircle")
                    .putInt(KEY_FLOATING_RADIUS, 20)
                    .putInt(KEY_FLOATING_OPACITY, 96)
                    .putInt(KEY_FLOATING_BORDER_WIDTH, 2)
                    .putBoolean(KEY_TRANSPARENT_BARS, true)
                    .putString(KEY_FLOATING_BG, if (isNight) "#222730" else "#EAEFF5")
                    .putString(KEY_FLOATING_BORDER, if (isNight) "#44FFFFFF" else "#40000000")
                    .putString(KEY_NAV_INDICATOR, if (isNight) "#30FFFFFF" else "#1E000000")
                    .remove(KEY_ACCENT)
                    .remove(KEY_NAV_SELECTED)
            }
            "custom" -> {
                ed.putString(KEY_THEME_PRESET, "custom")
            }
        }
        ed.apply()
        syncFromPrefs(context)
    }

    fun resolveDialogPalette(context: Context): io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper.ThemePalette {
        syncFromPrefs(context)
        val base = io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper.appNativePalette(
            context = context,
            bgLight = 0xFFFFFFFF.toInt(), bgDark = 0xFF0B141A.toInt(),
            cardLight = 0xFFF0F2F5.toInt(), cardDark = 0xFF1F2C34.toInt(),
            headerLight = 0xFF008069.toInt(), headerDark = 0xFF1F2C34.toInt(),
            textPriLight = 0xFF111B21.toInt(), textPriDark = 0xFFE9EDEF.toInt(),
            textSecLight = 0xFF667781.toInt(), textSecDark = 0xFF8696A0.toInt(),
            accentLight = 0xFF008069.toInt(), accentDark = 0xFF25D366.toInt(),
            dividerLight = 0xFFE0E4E7.toInt(), dividerDark = 0xFF2A3942.toInt(),
        )
        if (!enabled) return base
        val dynAccent = accentColor ?: base.accent
        val dynBg = backgroundColor ?: if (amoledDark && base.isDark) Color.BLACK else base.bgColor
        val dynCard = if (dynBg == Color.BLACK) 0xFF14161A.toInt() else base.cardColor
        val dynHeader = toolbarColor ?: if (base.isDark) dynCard else dynAccent
        val dynTextPri = primaryTextColor ?: base.textPrimary
        val dynTextSec = secondaryTextColor ?: base.textSecondary
        return base.copy(
            bgColor = dynBg,
            cardColor = dynCard,
            headerBg = dynHeader,
            textPrimary = dynTextPri,
            textSecondary = dynTextSec,
            accent = dynAccent,
        )
    }
}

private val bubbleDrawableMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("balloon_incoming_normal"), StringMatchType.Contains)
            returnType = "android.graphics.drawable.Drawable"
        }
    }
}

private val bubbleDirectionDrawableMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("Unreachable code: direction="), StringMatchType.Contains)
            returnType = "android.graphics.drawable.Drawable"
        }
    }
}

internal object WhatsAppColorMapper {
    // WhatsApp bright brand green / accent RGBs (24-bit, alpha-independent)
    private val brightAccentRgbs = hashSetOf(
        0x00A884, 0x1DA457, 0x21C063, 0x1DAA61, 0x25D366,
    )

    // WhatsApp darker green accent containers (chips, badges, tonal buttons, dark accents)
    // Derived from accentColor preserving original luminance so foreground text remains readable.
    private val darkSurfaceAccentRgbs = hashSetOf(
        0x1B864B, 0x144D37, 0x1B8755, 0x15603E, 0x103529,
    )

    // WhatsApp dark canvas & surface RGBs
    private val darkCanvasRgbs = hashSetOf(
        0x0B141A, 0x111B21, 0x0A1014, 0x10161A, 0x12181C,
    )
    private val darkElevatedRgbs = hashSetOf(
        0x20272B, 0x202C33, 0x1F2C34, 0x182229,
    )

    // WhatsApp dark-mode primary text RGBs (only applied in night mode so light surfaces aren't recolored)
    private val darkPrimaryTextRgbs = hashSetOf(
        0xEAEDEE, 0xE9EDEF,
    )

    @Volatile private var cachedKey: String = ""
    private val resolvedCache = ConcurrentHashMap<Int, Int>()

    fun clearCache() {
        cachedKey = ""
        resolvedCache.clear()
    }

    private fun currentConfigKey(isNight: Boolean): String = buildString {
        append(if (WhatsAppThemeState.enabled) '1' else '0')
        append(if (isNight) 'N' else 'D')
        append(if (WhatsAppThemeState.amoledDark) 'A' else '0')
        append(WhatsAppThemeState.accentColor ?: 0)
        append(':').append(WhatsAppThemeState.toolbarColor ?: 0)
        append(':').append(WhatsAppThemeState.backgroundColor ?: 0)
        append(':').append(WhatsAppThemeState.primaryTextColor ?: 0)
        append(':').append(WhatsAppThemeState.secondaryTextColor ?: 0)
    }

    fun mapColor(color: Int, isNight: Boolean): Int {
        if (!WhatsAppThemeState.enabled || color == 0) return color
        val key = currentConfigKey(isNight)
        if (key != cachedKey) {
            cachedKey = key
            resolvedCache.clear()
        }
        resolvedCache[color]?.let { return it }

        val alpha = color and 0xFF000000.toInt()
        val rgb = color and 0x00FFFFFF
        val mapped = when {
            rgb in brightAccentRgbs -> {
                val accent = WhatsAppThemeState.accentColor
                if (accent == null) color else alpha or (accent and 0x00FFFFFF)
            }
            rgb in darkSurfaceAccentRgbs -> {
                val accent = WhatsAppThemeState.accentColor
                if (accent == null) color else alpha or (deriveAccentShade(accent, color) and 0x00FFFFFF)
            }
            rgb in darkCanvasRgbs && isNight -> {
                val customBg = WhatsAppThemeState.backgroundColor
                when {
                    customBg != null -> alpha or (customBg and 0x00FFFFFF)
                    WhatsAppThemeState.amoledDark -> alpha // pure #000000 with original alpha
                    else -> color
                }
            }
            rgb in darkElevatedRgbs && isNight -> {
                val customBg = WhatsAppThemeState.backgroundColor
                when {
                    customBg != null -> alpha or (liftDarkColor(customBg, 0x0E) and 0x00FFFFFF)
                    WhatsAppThemeState.amoledDark -> alpha or 0x0C0C0C
                    else -> color
                }
            }
            rgb in darkPrimaryTextRgbs && isNight -> {
                val pt = WhatsAppThemeState.primaryTextColor
                if (pt != null) alpha or (pt and 0x00FFFFFF) else color
            }
            else -> color
        }
        resolvedCache[color] = mapped
        return mapped
    }

    private fun deriveAccentShade(accent: Int, origColor: Int): Int {
        val accentHsv = FloatArray(3)
        val origHsv = FloatArray(3)
        Color.colorToHSV(accent, accentHsv)
        Color.colorToHSV(origColor, origHsv)
        accentHsv[2] = origHsv[2]
        return Color.HSVToColor(accentHsv)
    }

    private fun liftDarkColor(color: Int, delta: Int): Int {
        val r = (Color.red(color) + delta).coerceIn(0, 255)
        val g = (Color.green(color) + delta).coerceIn(0, 255)
        val b = (Color.blue(color) + delta).coerceIn(0, 255)
        return Color.rgb(r, g, b)
    }

    fun recolorDrawable(drawable: Drawable?, isNight: Boolean) {
        if (drawable == null || !WhatsAppThemeState.enabled) return
        when (drawable) {
            is ColorDrawable -> {
                val orig = drawable.color
                val mapped = mapColor(orig, isNight)
                if (mapped != orig) drawable.color = mapped
            }
            is GradientDrawable -> {
                val colors = drawable.colors
                if (colors != null) {
                    var changed = false
                    for (i in colors.indices) {
                        val mapped = mapColor(colors[i], isNight)
                        if (mapped != colors[i]) {
                            colors[i] = mapped
                            changed = true
                        }
                    }
                    if (changed) drawable.colors = colors
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    drawable.color?.let { csl ->
                        recolorColorStateList(csl, isNight)
                    }
                }
            }
            is ShapeDrawable -> {
                val orig = drawable.paint.color
                val mapped = mapColor(orig, isNight)
                if (mapped != orig) drawable.paint.color = mapped
            }
            is DrawableWrapper -> recolorDrawable(drawable.drawable, isNight)
            is LayerDrawable -> {
                for (i in 0 until drawable.numberOfLayers) {
                    recolorDrawable(drawable.getDrawable(i), isNight)
                }
            }
            is StateListDrawable -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    for (i in 0 until drawable.stateCount) {
                        recolorDrawable(drawable.getStateDrawable(i), isNight)
                    }
                }
            }
            is InsetDrawable -> recolorDrawable(drawable.drawable, isNight)
            is NinePatchDrawable -> {
                val field = runCatching {
                    NinePatchDrawable::class.java.getDeclaredField("mTintFilter").apply { isAccessible = true }
                }.getOrNull()
                val filter = runCatching { field?.get(drawable) as? PorterDuffColorFilter }.getOrNull()
                if (filter != null) {
                    val colorField = runCatching {
                        PorterDuffColorFilter::class.java.getDeclaredField("mColor").apply { isAccessible = true }
                    }.getOrNull()
                    val orig = runCatching { colorField?.getInt(filter) }.getOrNull()
                    if (orig != null) {
                        val mapped = mapColor(orig, isNight)
                        if (mapped != orig) drawable.setTintList(ColorStateList.valueOf(mapped))
                    }
                }
            }
        }
    }

    fun recolorColorStateList(csl: ColorStateList, isNight: Boolean) {
        val mColorsField = runCatching {
            ColorStateList::class.java.getDeclaredField("mColors").apply { isAccessible = true }
        }.getOrNull() ?: return
        val mColors = runCatching { mColorsField.get(csl) as? IntArray }.getOrNull() ?: return
        for (i in mColors.indices) {
            mColors[i] = mapColor(mColors[i], isNight)
        }
    }
}

internal object WhatsAppThemeHooks {
    private val installed = AtomicBoolean(false)
    // 0=none, 1=accent, 2=surface/background, 3=text_primary, 4=text_secondary
    private val resourceKindCache = ConcurrentHashMap<Int, Int>()
    private val baseBottomPadding = Collections.synchronizedMap(WeakHashMap<ViewGroup, Int>())
    private val processedDrawables = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())
    private val liveNavBars = Collections.newSetFromMap(WeakHashMap<ViewGroup, Boolean>())
    private const val TAG_BAR_GUARD = 0x4E465442 // 'NFTB'
    @Volatile private var currentActivityIsConversation = false
    @Volatile private var lastKnownNightMode = false

    private val excludedAccentTokens = listOf(
        "white", "black", "transparent", "gray", "grey",
        "divider", "shadow", "scrim", "text_primary", "text_secondary", "text_hint",
        "surface", "background", "bubble",
    )

    private val accentTokens = listOf(
        "wds_emerald", "wds_teal", "emerald", "teal_green",
        "accent", "coloraccent",
        "fab_", "unread_indicator", "badge_background",
        "primary_button", "brand_primary",
    )

    private val toolbarTokens = listOf(
        "action_bar_background", "header_background", "toolbar_background",
    )

    private val chatBgTokens = listOf(
        "conversation_background", "chat_background",
    )

    private val surfaceTokens = listOf(
        "primary_surface", "secondary_surface", "elevated_surface",
        "wds_surface", "window_background", "list_background",
        "chat_list_background", "home_background", "settings_background",
        "background_default", "surface_default",
    )

    private val excludedSurfaceTokens = listOf(
        "bubble", "button", "text", "icon", "badge", "unread",
        "emerald", "teal", "green", "accent", "transparent", "scrim",
        "action_bar", "header", "toolbar", "conversation", "chat_background",
    )

    private val primaryTextTokens = listOf(
        "list_item_title", "primary_text", "text_primary", "wds_text_primary",
    )

    private val secondaryTextTokens = listOf(
        "list_item_subtitle", "secondary_text", "text_secondary", "wds_text_secondary",
    )

    // 0=none, 1=accent, 2=surface/background, 3=text_primary, 4=text_secondary, 5=toolbar, 6=chat_bg
    private fun classifyResource(res: Resources, resId: Int): Int {
        if (resId == 0) return 0
        resourceKindCache[resId]?.let { return it }
        val kind = runCatching {
            val name = res.getResourceEntryName(resId).lowercase(Locale.ROOT)
            when {
                primaryTextTokens.any { name.contains(it) } -> 3
                secondaryTextTokens.any { name.contains(it) } -> 4
                toolbarTokens.any { name.contains(it) } -> 5
                chatBgTokens.any { name.contains(it) } -> 6
                excludedSurfaceTokens.none { name.contains(it) } && surfaceTokens.any { name.contains(it) } -> 2
                excludedAccentTokens.none { name.contains(it) } && accentTokens.any { name.contains(it) } -> 1
                else -> 0
            }
        }.getOrDefault(0)
        resourceKindCache[resId] = kind
        return kind
    }

    private val paddingGuarded = Collections.synchronizedMap(WeakHashMap<ViewGroup, Boolean>())

    fun ensureHooked(hook: PatchExecutor, context: Context) {
        WhatsAppThemeState.syncFromPrefs(context)
        if (!installed.compareAndSet(false, true)) return
        lastKnownNightMode = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        // 1. Resource colors (name-based + WhatsPosed-style AssetManager/ResourcesImpl/Paint value-based)
        runCatching {
            val resHook = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppThemeState.enabled) return
                    val res = param.thisObject as? Resources ?: return
                    val resId = param.args.getOrNull(0) as? Int ?: return
                    val orig = param.result as? Int ?: return
                    val isNight = (res.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
                    lastKnownNightMode = isNight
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
                            } else if (WhatsAppThemeState.amoledDark && isNight) {
                                param.result = alpha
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
                        5 -> {
                            val tb = if (currentActivityIsConversation) {
                                WhatsAppThemeState.chatHeaderColor
                            } else {
                                WhatsAppThemeState.toolbarColor
                            } ?: return
                            param.result = alpha or (tb and 0x00FFFFFF)
                        }
                        6 -> {
                            val cbg = WhatsAppThemeState.chatBackgroundColor ?: return
                            param.result = alpha or (cbg and 0x00FFFFFF)
                        }
                        else -> {
                            val mapped = WhatsAppColorMapper.mapColor(orig, isNight)
                            if (mapped != orig) param.result = mapped
                        }
                    }
                }
            }
            XposedBridge.hookAllMethods(Resources::class.java, "getColor", resHook)
        }.onFailure {
            PatcherLog.error(it) { "WhatsApp: Resource color hook failed" }
        }

        // 1b. AssetManager.getResourceValue + ResourcesImpl.loadDrawable / loadColorStateList + Paint.setColor
        runCatching {
            XposedBridge.hookAllMethods(AssetManager::class.java, "getResourceValue", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppThemeState.enabled) return
                    val tv = param.args.getOrNull(2) as? TypedValue ?: return
                    if (tv.type in TypedValue.TYPE_FIRST_INT..TypedValue.TYPE_LAST_INT && tv.data != 0) {
                        val mapped = WhatsAppColorMapper.mapColor(tv.data, lastKnownNightMode)
                        if (mapped != tv.data) tv.data = mapped
                    }
                }
            })

            val resImplClass = runCatching {
                Class.forName("android.content.res.ResourcesImpl", false, context.classLoader)
            }.getOrNull()
            if (resImplClass != null) {
                XposedBridge.hookAllMethods(resImplClass, "loadDrawable", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppThemeState.enabled) return
                        val drawable = param.result as? Drawable ?: return
                        if (processedDrawables.put(drawable, true) != null) return
                        WhatsAppColorMapper.recolorDrawable(drawable, lastKnownNightMode)
                    }
                })
                XposedBridge.hookAllMethods(resImplClass, "loadColorStateList", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppThemeState.enabled) return
                        val csl = param.result as? ColorStateList ?: return
                        if (processedDrawables.put(csl, true) != null) return
                        WhatsAppColorMapper.recolorColorStateList(csl, lastKnownNightMode)
                    }
                })
            }

            XposedBridge.hookAllMethods(Paint::class.java, "setColor", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppThemeState.enabled || currentActivityIsConversation) return
                    val orig = param.args.getOrNull(0) as? Int ?: return
                    val mapped = WhatsAppColorMapper.mapColor(orig, lastKnownNightMode)
                    if (mapped != orig) param.args[0] = mapped
                }
            })
        }.onFailure {
            PatcherLog.info(it) { "WhatsApp: Extended color hooks partially skipped" }
        }

        // 2. Chat bubble colors (balloon_incoming_normal + WhatsPosed direction drawable hook)
        runCatching {
            val bubbleHookPos0 = object : XC_MethodHook() {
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
            with(hook) {
                ::bubbleDrawableMethods.dexMethodList.forEach { it.hookMethod(bubbleHookPos0) }
                ::bubbleDirectionDrawableMethods.dexMethodList.forEach { it.hookMethod(bubbleHookPos0) }
            }
            Unit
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
                            WhatsAppThemeState.navIndicatorColor != null ||
                            WhatsAppThemeState.navSelectedColor != null ||
                            WhatsAppThemeState.navUnselectedColor != null ||
                            WhatsAppThemeState.accentColor != null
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
                            val bgDrawable = view.background
                            if (bgDrawable != null) {
                                val mutated = bgDrawable.mutate()
                                mutated.colorFilter = PorterDuffColorFilter(inp, PorterDuff.Mode.SRC_IN)
                                view.background = mutated
                            } else {
                                view.setBackgroundColor(inp)
                            }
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
                    val activity = param.thisObject as? Activity ?: return
                    currentActivityIsConversation = activity.javaClass.simpleName.contains("Conversation", ignoreCase = true)
                    lastKnownNightMode = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
                    if (!WhatsAppThemeState.enabled) return
                    applyActivityWindowTheme(activity)
                }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    currentActivityIsConversation = activity.javaClass.simpleName.contains("Conversation", ignoreCase = true)
                    lastKnownNightMode = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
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

    private tailrec fun resolveActivity(ctx: Context?): Activity? = when (ctx) {
        is Activity -> ctx
        is android.content.ContextWrapper -> resolveActivity(ctx.baseContext)
        else -> null
    }

    private fun applyToolbarStyle(toolbar: View) {
        val activity = resolveActivity(toolbar.context)
        val isConversation = activity?.javaClass?.simpleName?.contains("Conversation", ignoreCase = true)
            ?: currentActivityIsConversation
        val custom = if (isConversation) {
            WhatsAppThemeState.chatHeaderColor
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
        if (isConversation && toolbar is ViewGroup) {
            WhatsAppThemeState.chatHeaderTextColor?.let { tc ->
                fun tintTexts(vg: ViewGroup) {
                    for (i in 0 until vg.childCount) {
                        val child = vg.getChildAt(i)
                        if (child is TextView) child.setTextColor(tc)
                        else if (child is ViewGroup) tintTexts(child)
                    }
                }
                tintTexts(toolbar)
            }
        }
    }

    fun invalidateCachesAndRefresh(activity: Activity?) {
        WhatsAppColorMapper.clearCache()
        processedDrawables.clear()
        if (activity != null && WhatsAppThemeState.enabled) {
            applyActivityWindowTheme(activity)
            val toolbarId = activity.resources.getIdentifier("toolbar", "id", activity.packageName)
            if (toolbarId > 0) {
                activity.findViewById<View>(toolbarId)?.let { applyToolbarStyle(it) }
            }
        }
        refreshLiveBars()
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

    private const val TAG_BLUR_VIEW = 0x4E464256 // 'NFBV'

    private class BackdropBlurView(context: Context) : View(context) {
        private var captureBitmap: android.graphics.Bitmap? = null
        private var captureCanvas: Canvas? = null
        private var isCapturing = false
        private var blurFraction = 0f
        private var cornerRadiusPx = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        private val clipPath = android.graphics.Path()
        private val rectF = RectF()
        private val dstRect = Rect()
        private val barLoc = IntArray(2)
        private val rootLoc = IntArray(2)
        private var weakTargetRef: java.lang.ref.WeakReference<View>? = null
        private var weakContainerRef: java.lang.ref.WeakReference<View>? = null
        private var preDrawAttached = false

        private val preDrawListener = android.view.ViewTreeObserver.OnPreDrawListener {
            if (isAttachedToWindow && visibility == VISIBLE && blurFraction > 0.01f && !isCapturing) {
                syncBoundsToTarget()
                invalidate()
            }
            true
        }

        private fun syncBoundsToTarget() {
            val targetBar = weakTargetRef?.get() ?: return
            val root = findRootFrameLayout(targetBar) ?: return
            if (targetBar.width <= 0 || targetBar.height <= 0) return
            targetBar.getLocationInWindow(barLoc)
            root.getLocationInWindow(rootLoc)
            val tx = (barLoc[0] - rootLoc[0]).toFloat()
            val ty = (barLoc[1] - rootLoc[1]).toFloat()
            if (translationX != tx) translationX = tx
            if (translationY != ty) translationY = ty
            val lp = layoutParams
            if (lp != null && (lp.width != targetBar.width || lp.height != targetBar.height)) {
                lp.width = targetBar.width
                lp.height = targetBar.height
                layoutParams = lp
                invalidateOutline()
            }
        }

        fun configure(targetBar: View, container: View, fraction: Float, radiusPx: Float) {
            weakTargetRef = java.lang.ref.WeakReference(targetBar)
            weakContainerRef = java.lang.ref.WeakReference(container)
            blurFraction = fraction.coerceIn(0f, 1f)
            cornerRadiusPx = radiusPx
            if (blurFraction <= 0.01f) {
                visibility = GONE
                return
            }
            visibility = VISIBLE
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val rad = if (cornerRadiusPx > 0f) cornerRadiusPx.coerceAtMost(view.height * 0.5f) else 0f
                    if (rad > 0f) {
                        outline.setRoundRect(0, 0, view.width, view.height, rad)
                    } else {
                        outline.setRect(0, 0, view.width, view.height)
                    }
                }
            }
            clipToOutline = true
            if (Build.VERSION.SDK_INT >= 31) {
                val blurPx = (16f * resources.displayMetrics.density * (0.4f + 0.6f * blurFraction)).coerceAtLeast(1f)
                runCatching {
                    val effect = android.graphics.RenderEffect.createBlurEffect(
                        blurPx / 4f,
                        blurPx / 4f,
                        Shader.TileMode.CLAMP,
                    )
                    setRenderEffect(effect)
                }
            }
            if (!preDrawAttached && isAttachedToWindow) {
                viewTreeObserver.addOnPreDrawListener(preDrawListener)
                preDrawAttached = true
            }
            syncBoundsToTarget()
            invalidateOutline()
            invalidate()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (!preDrawAttached) {
                viewTreeObserver.addOnPreDrawListener(preDrawListener)
                preDrawAttached = true
            }
        }

        override fun onDetachedFromWindow() {
            if (preDrawAttached) {
                runCatching { viewTreeObserver.removeOnPreDrawListener(preDrawListener) }
                preDrawAttached = false
            }
            captureBitmap?.recycle()
            captureBitmap = null
            captureCanvas = null
            super.onDetachedFromWindow()
        }

        override fun onDraw(canvas: Canvas) {
            if (isCapturing || blurFraction <= 0.01f || width <= 0 || height <= 0) return
            val targetBar = weakTargetRef?.get() ?: return
            val container = weakContainerRef?.get() ?: return
            val root = findRootFrameLayout(targetBar) ?: return
            val scale = 0.25f
            val bw = (width * scale).toInt().coerceAtLeast(1)
            val bh = (height * scale).toInt().coerceAtLeast(1)
            if (captureBitmap == null || captureBitmap!!.width != bw || captureBitmap!!.height != bh) {
                captureBitmap?.recycle()
                captureBitmap = android.graphics.Bitmap.createBitmap(bw, bh, android.graphics.Bitmap.Config.ARGB_8888)
                captureCanvas = Canvas(captureBitmap!!)
            }
            val bmp = captureBitmap ?: return
            val capCanvas = captureCanvas ?: return

            targetBar.getLocationInWindow(barLoc)
            root.getLocationInWindow(rootLoc)
            val dx = (barLoc[0] - rootLoc[0]).toFloat()
            val dy = (barLoc[1] - rootLoc[1]).toFloat()

            isCapturing = true
            val prevAlpha = container.alpha
            val selfAlpha = alpha
            try {
                container.alpha = 0f
                alpha = 0f
                bmp.eraseColor(Color.TRANSPARENT)
                val save = capCanvas.save()
                capCanvas.scale(scale, scale)
                capCanvas.translate(-dx, -dy)
                root.draw(capCanvas)
                capCanvas.restoreToCount(save)
            } catch (_: Throwable) {
            } finally {
                alpha = selfAlpha
                container.alpha = prevAlpha
                isCapturing = false
            }

            rectF.set(0f, 0f, width.toFloat(), height.toFloat())
            clipPath.reset()
            if (cornerRadiusPx > 0f) {
                clipPath.addRoundRect(rectF, cornerRadiusPx, cornerRadiusPx, android.graphics.Path.Direction.CW)
            } else {
                clipPath.addRect(rectF, android.graphics.Path.Direction.CW)
            }
            val saveClip = canvas.save()
            canvas.clipPath(clipPath)
            dstRect.set(0, 0, width, height)
            canvas.drawBitmap(bmp, null, dstRect, paint)
            canvas.restoreToCount(saveClip)
        }
    }

    private fun applyGlassBackdropBlur(view: View, blurFraction: Float, radiusPx: Float = 0f) {
        view.clipToOutline = blurFraction > 0.01f
        val container = view.parent as? ViewGroup
        val rootView = findRootFrameLayout(view)
        if (container != null && rootView != null) {
            var blurView = rootView.getTag(TAG_BLUR_VIEW) as? BackdropBlurView
            if (blurFraction > 0.01f) {
                if (blurView == null || blurView.parent !== rootView) {
                    (blurView?.parent as? ViewGroup)?.removeView(blurView)
                    if (blurView == null) {
                        blurView = BackdropBlurView(view.context)
                    }
                    rootView.setTag(TAG_BLUR_VIEW, blurView)
                    val containerIdx = rootView.indexOfChild(container).let { if (it >= 0) it else rootView.childCount }
                    val w = view.width.takeIf { it > 0 } ?: 1
                    val h = view.height.takeIf { it > 0 } ?: 1
                    rootView.addView(blurView, containerIdx, FrameLayout.LayoutParams(w, h))
                }
                val effectiveR = if (radiusPx > 0f) radiusPx else dp(view.context, WhatsAppThemeState.effectiveRadiusDp().toFloat()).toFloat()
                blurView.configure(view, container, blurFraction, effectiveR)
            } else {
                blurView?.configure(view, container, 0f, 0f)
            }
        }
        view.invalidate()
    }

    private fun hideBarLabelsIfRequested(bar: ViewGroup) {
        if (!WhatsAppThemeState.floatingIconsOnly) return
        runCatching {
            bar.javaClass.getMethod("setLabelVisibilityMode", Int::class.javaPrimitiveType)
                .invoke(bar, 2) // NavigationBarView.LABEL_VISIBILITY_UNLABELED
        }

        val menuGroup = (0 until bar.childCount)
            .map { bar.getChildAt(it) }
            .firstOrNull { it is ViewGroup && it.childCount >= 2 } as? ViewGroup ?: bar

        for (i in 0 until menuGroup.childCount) {
            val item = menuGroup.getChildAt(i) as? ViewGroup ?: continue
            if (item.paddingTop != 0 || item.paddingBottom != 0) {
                item.setPaddingRelative(item.paddingStart, 0, item.paddingEnd, 0)
            }
            if (item is LinearLayout && item.gravity != Gravity.CENTER) item.gravity = Gravity.CENTER

            fun walkItem(v: View) {
                val entry = if (v.id != View.NO_ID) {
                    runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull().orEmpty()
                } else ""
                if (v is TextView && (entry.contains("label", ignoreCase = true) || entry.contains("title", ignoreCase = true))) {
                    if (v.visibility != View.GONE) v.visibility = View.GONE
                    (v.parent as? View)?.let { p ->
                        if (p !== item && p is ViewGroup) {
                            val pEntry = if (p.id != View.NO_ID) {
                                runCatching { p.resources.getResourceEntryName(p.id) }.getOrNull().orEmpty()
                            } else ""
                            if (pEntry.contains("label", ignoreCase = true) && p.visibility != View.GONE) {
                                p.visibility = View.GONE
                            }
                        }
                    }
                    return
                }
                if (entry.contains("icon", ignoreCase = true) || v is android.widget.ImageView) {
                    val lp = v.layoutParams
                    var changed = false
                    if (lp is FrameLayout.LayoutParams && (lp.gravity != Gravity.CENTER || lp.topMargin != 0 || lp.bottomMargin != 0)) {
                        lp.gravity = Gravity.CENTER
                        lp.topMargin = 0
                        lp.bottomMargin = 0
                        changed = true
                    } else if (lp is LinearLayout.LayoutParams && (lp.gravity != Gravity.CENTER || lp.topMargin != 0 || lp.bottomMargin != 0)) {
                        lp.gravity = Gravity.CENTER
                        lp.topMargin = 0
                        lp.bottomMargin = 0
                        changed = true
                    } else if (lp is ViewGroup.MarginLayoutParams && (lp.topMargin != 0 || lp.bottomMargin != 0)) {
                        lp.topMargin = 0
                        lp.bottomMargin = 0
                        changed = true
                    }
                    if (changed) v.layoutParams = lp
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
            val sideMargin = dp(bar.context, WhatsAppThemeState.floatingSideMarginDp.toFloat())
            val dm = bar.context.resources.displayMetrics
            val rootW = rootView.width.takeIf { it > 0 } ?: dm.widthPixels
            val rootH = rootView.height.takeIf { it > 0 } ?: dm.heightPixels
            val isLandscape = rootW > rootH
            val availW = (rootW - sideMargin * 2).coerceAtLeast(1)
            val targetContainerW = if (isLandscape) (availW * 0.72f).toInt().coerceAtLeast(1) else ViewGroup.LayoutParams.MATCH_PARENT
            val targetGravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            if (container.parent !== rootView) {
                (container.parent as? ViewGroup)?.removeView(container)
                val rootParams = FrameLayout.LayoutParams(
                    targetContainerW,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = targetGravity
                    bottomMargin = bottomMarginPx
                }
                rootView.addView(container, rootParams)
            } else {
                val params = container.layoutParams as? FrameLayout.LayoutParams
                if (params != null) {
                    params.width = targetContainerW
                    params.height = ViewGroup.LayoutParams.WRAP_CONTENT
                    params.gravity = targetGravity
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

            val effectiveSideMargin = if (targetContainerW == ViewGroup.LayoutParams.MATCH_PARENT) sideMargin else 0
            val barParams = bar.layoutParams as? ViewGroup.MarginLayoutParams
            if (barParams != null) {
                barParams.width = ViewGroup.LayoutParams.MATCH_PARENT
                barParams.height = if (WhatsAppThemeState.floatingBarHeightDp > 0) {
                    dp(bar.context, WhatsAppThemeState.floatingBarHeightDp.toFloat())
                } else {
                    ViewGroup.LayoutParams.WRAP_CONTENT
                }
                barParams.setMargins(effectiveSideMargin, 0, effectiveSideMargin, 0)
                bar.layoutParams = barParams
            }

            stripBottomInset(bar)
            installPaddingGuard(bar)

            val useLiquidDock = WhatsAppThemeState.glassNavigation &&
                (WhatsAppThemeState.activeTheme == "ios27" || WhatsAppThemeState.activeTheme == "custom")
            if (useLiquidDock) {
                val baseColor = WhatsAppThemeState.floatingBgColor ?: resolveBarColor(bar)
                WhatsAppLiquidDock.attach(
                    rootView = rootView,
                    container = container,
                    bar = bar,
                    isLight = isLightColor(baseColor),
                    tintColor = baseColor or (0xFF shl 24),
                    accentColor = WhatsAppThemeState.navIndicatorColor ?: WhatsAppThemeState.accentColor,
                )
            }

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
        WhatsAppSeparateGroups.ensureGroupTabIcon(bar)
        val baseColor = WhatsAppThemeState.floatingBgColor ?: resolveBarColor(bar)
        val opacityFraction = (WhatsAppThemeState.floatingOpacityPct / 100f).coerceIn(0f, 1f)
        val alpha = (opacityFraction * 255f).toInt().coerceIn(0, 255)
        val bgColor = (baseColor and 0x00FFFFFF) or (alpha shl 24)
        val isLight = isLightColor(baseColor)
        val borderWidthPx = dp(bar.context, WhatsAppThemeState.floatingBorderWidthDp.toFloat())
        val baseStrokeAlpha = if (WhatsAppThemeState.glassNavigation) 110 else 65
        val strokeAlpha = if (opacityFraction <= 0.01f) {
            0
        } else {
            (baseStrokeAlpha * (0.25f + 0.75f * opacityFraction)).toInt().coerceIn(0, 255)
        }
        val strokeColor = WhatsAppThemeState.floatingBorderColor
            ?: if (WhatsAppThemeState.glassNavigation || !isLight) {
                Color.argb(strokeAlpha, 255, 255, 255)
            } else {
                Color.argb(strokeAlpha, 0, 0, 0)
            }

        // Clear any opaque background & tint on bar and inner menu container so bar transparency shows through
        bar.backgroundTintList = null
        for (i in 0 until bar.childCount) {
            val child = bar.getChildAt(i)
            child.backgroundTintList = null
            if (child is ViewGroup && child.background != null) {
                child.background = null
            }
        }
        val parentView = bar.parent as? ViewGroup
        if (parentView != null) {
            val parentName = runCatching { parentView.resources.getResourceEntryName(parentView.id) }.getOrNull().orEmpty()
            if (parentName.contains("nav_phoenix") || parentName.contains("bottom_nav") || parentName.contains("navigation")) {
                parentView.background = null
                parentView.backgroundTintList = null
            }
        }

        val isPill = isFloating && WhatsAppThemeState.floatingShape == "pill"
        val radiusPx = if (isFloating) dp(bar.context, WhatsAppThemeState.effectiveRadiusDp().toFloat()).toFloat() else 0f
        fun resolveRadius(height: Float): Float = if (isPill && height > 0f) height * 0.5f else radiusPx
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
                    val rad = resolveRadius(r.height())
                    bgPaint.color = bgColor
                    canvas.drawRoundRect(r, rad, rad, bgPaint)
                    if (sheenMax > 0) {
                        sheenPaint.shader = LinearGradient(
                            0f, 0f, 0f, r.bottom,
                            topSheen, bottomSheen, Shader.TileMode.CLAMP,
                        )
                        canvas.drawRoundRect(r, rad, rad, sheenPaint)
                    }
                    if (borderWidthPx > 0) {
                        val inset = borderWidthPx / 2f
                        val sr = RectF(inset, inset, r.right - inset, r.bottom - inset)
                        canvas.drawRoundRect(sr, rad, rad, strokePaint)
                    }
                }
                override fun getOutline(outline: Outline) {
                    val rad = resolveRadius(bounds.height().toFloat())
                    if (rad > 0f) {
                        outline.setRoundRect(bounds, rad)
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
            val effBlurRad = resolveRadius(bar.height.toFloat().takeIf { it > 0f } ?: dp(bar.context, 64f).toFloat())
            applyGlassBackdropBlur(bar, opacityFraction, effBlurRad)
        } else if (WhatsAppThemeState.activeTheme == "skeuoui" && isFloating) {
            val topTint = blendColor(bgColor, Color.WHITE, if (isLight) 0.35f else 0.12f)
            val botTint = blendColor(bgColor, Color.BLACK, if (isLight) 0.10f else 0.22f)
            val gd = object : GradientDrawable(Orientation.TOP_BOTTOM, intArrayOf(topTint, bgColor, botTint)) {
                override fun onBoundsChange(r: Rect) {
                    super.onBoundsChange(r)
                    cornerRadius = resolveRadius(r.height().toFloat())
                }
            }.apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                if (borderWidthPx > 0) setStroke(borderWidthPx, strokeColor)
            }
            bar.background = gd
            applyGlassBackdropBlur(bar, 0f)
        } else {
            val gd = object : GradientDrawable() {
                override fun onBoundsChange(r: Rect) {
                    super.onBoundsChange(r)
                    cornerRadius = resolveRadius(r.height().toFloat())
                }
            }.apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(bgColor)
                if (borderWidthPx > 0) setStroke(borderWidthPx, strokeColor)
            }
            bar.background = gd
            applyGlassBackdropBlur(bar, 0f)
        }

        // Active tab pill styling: iOS liquid glass pill when glassNavigation is on,
        // or custom active indicator color when specified
        if (WhatsAppThemeState.glassNavigation) {
            applyFluidGlassTabPills(bar, isLight)
        } else {
            WhatsAppThemeState.navIndicatorColor?.let { indColor ->
                runCatching {
                    val setter = bar.javaClass.getMethod("setItemActiveIndicatorColor", ColorStateList::class.java)
                    setter.invoke(bar, ColorStateList.valueOf(indColor))
                }
            }
        }

        val padV = dp(bar.context, WhatsAppThemeState.floatingPaddingVDp.toFloat())
        val padH = dp(bar.context, WhatsAppThemeState.floatingPaddingHDp.toFloat())
        if (isFloating) {
            bar.setPaddingRelative(padH, padV, padH, padV)
            bar.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    val rad = resolveRadius(view.height.toFloat())
                    if (rad > 0f) {
                        outline.setRoundRect(0, 0, view.width, view.height, rad)
                    } else {
                        outline.setRect(0, 0, view.width, view.height)
                    }
                }
            }
            bar.clipToOutline = isPill || radiusPx > 0f
            bar.elevation = if (WhatsAppThemeState.floatingShadow && opacityFraction > 0.05f) {
                dp(bar.context, 8f).toFloat()
            } else {
                0f
            }
        }
        applyBarItemTypographyAndSize(bar, isLight)
        hideBarLabelsIfRequested(bar)
    }

    private fun applyBarItemTypographyAndSize(bar: ViewGroup, isLight: Boolean) {
        if (WhatsAppThemeState.floatingIconSizeDp > 0) {
            val iconPx = dp(bar.context, WhatsAppThemeState.floatingIconSizeDp.toFloat())
            runCatching {
                bar.javaClass.getMethod("setItemIconSize", Int::class.javaPrimitiveType).invoke(bar, iconPx)
            }
        }
        val sel = WhatsAppThemeState.navSelectedColor ?: WhatsAppThemeState.accentColor
        val unsel = WhatsAppThemeState.navUnselectedColor
        if (sel != null || unsel != null) {
            val active = sel ?: if (isLight) Color.BLACK else Color.WHITE
            val inactive = unsel ?: if (isLight) 0xA822262E.toInt() else 0xB8E4E9F2.toInt()
            val csl = ColorStateList(
                arrayOf(
                    intArrayOf(android.R.attr.state_selected),
                    intArrayOf(android.R.attr.state_checked),
                    intArrayOf(),
                ),
                intArrayOf(active, active, inactive),
            )
            runCatching {
                bar.javaClass.getMethod("setItemIconTintList", ColorStateList::class.java).invoke(bar, csl)
                bar.javaClass.getMethod("setItemTextColor", ColorStateList::class.java).invoke(bar, csl)
            }
            applyTabItemTintDirect(bar, csl)
        }
        if (WhatsAppThemeState.floatingTextSizeSp > 0) {
            val textSp = WhatsAppThemeState.floatingTextSizeSp.toFloat()
            fun walk(v: View) {
                if (v is TextView) {
                    v.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
                } else if (v is ViewGroup) {
                    for (i in 0 until v.childCount) walk(v.getChildAt(i))
                }
            }
            walk(bar)
        }
        synchronized(liveNavBars) { liveNavBars.add(bar) }
        val appliedBg = bar.background
        bar.setTag(TAG_BAR_GUARD, appliedBg)
        if (bar.getTag(TAG_BAR_GUARD + 1) == null) {
            bar.setTag(TAG_BAR_GUARD + 1, true)
            bar.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (!WhatsAppThemeState.enabled || v !is ViewGroup) return@addOnLayoutChangeListener
                val expected = v.getTag(TAG_BAR_GUARD)
                if (expected != null && v.background !== expected) {
                    v.post { applyBarStyle(v, isFloating = WhatsAppThemeState.floatingBar) }
                }
            }
        }
    }

    fun refreshLiveBars() {
        val snapshot = synchronized(liveNavBars) { liveNavBars.toList() }
        for (bar in snapshot) {
            bar.post {
                if (WhatsAppThemeState.enabled) {
                    applyBarStyle(bar, isFloating = WhatsAppThemeState.floatingBar)
                }
            }
        }
    }

    private fun applyTabItemTintDirect(root: ViewGroup, csl: ColorStateList) {
        fun walk(v: View) {
            when (v) {
                is android.widget.ImageView -> {
                    v.imageTintList = csl
                    v.drawable?.let { d ->
                        val m = d.mutate()
                        m.setTintList(csl)
                        if (m !== d) v.setImageDrawable(m)
                    }
                }
                is TextView -> {
                    v.setTextColor(csl)
                }
                is ViewGroup -> {
                    for (i in 0 until v.childCount) walk(v.getChildAt(i))
                }
            }
        }
        walk(root)
    }

    private fun applyFluidGlassTabPills(bar: ViewGroup, isLight: Boolean) {
        runCatching {
            bar.javaClass.getMethod("setItemActiveIndicatorEnabled", Boolean::class.javaPrimitiveType)
                .invoke(bar, false)
        }
        runCatching {
            bar.javaClass.getMethod("setItemActiveIndicatorColor", ColorStateList::class.java)
                .invoke(bar, ColorStateList.valueOf(Color.TRANSPARENT))
        }
        val activeColor = WhatsAppThemeState.navSelectedColor
            ?: WhatsAppThemeState.accentColor
            ?: if (isLight) Color.BLACK else Color.WHITE
        val inactiveColor = WhatsAppThemeState.navUnselectedColor
            ?: if (isLight) 0xA822262E.toInt() else 0xB8E4E9F2.toInt()
        val csl = ColorStateList(
            arrayOf(
                intArrayOf(android.R.attr.state_selected),
                intArrayOf(android.R.attr.state_checked),
                intArrayOf(),
            ),
            intArrayOf(activeColor, activeColor, inactiveColor),
        )
        runCatching {
            bar.javaClass.getMethod("setItemIconTintList", ColorStateList::class.java).invoke(bar, csl)
            bar.javaClass.getMethod("setItemTextColor", ColorStateList::class.java).invoke(bar, csl)
        }
        applyTabItemTintDirect(bar, csl)

        val menuGroup = (0 until bar.childCount)
            .map { bar.getChildAt(it) }
            .firstOrNull { it is ViewGroup && it.childCount >= 2 } as? ViewGroup ?: bar
        // When LiquidDock is active, it renders the single continuous gliding pill,
        // so clear static tab backgrounds and ripples to avoid disconnected highlights.
        if (WhatsAppThemeState.floatingBar) {
            fun clearTabIndicatorBackgrounds(v: View, isRootTab: Boolean) {
                if (isRootTab || (v !is TextView && v !is android.widget.ImageView)) {
                    v.background = null
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        v.foreground = null
                    }
                } else if (v is View && v !is TextView) {
                    // Material3 active indicator view has no drawable on ImageView or uses background drawable
                    val bg = v.background
                    if (bg is GradientDrawable || bg is android.graphics.drawable.ShapeDrawable) {
                        v.background = null
                    }
                }
                if (v is ViewGroup) {
                    for (j in 0 until v.childCount) {
                        clearTabIndicatorBackgrounds(v.getChildAt(j), false)
                    }
                }
            }
            for (i in 0 until menuGroup.childCount) {
                clearTabIndicatorBackgrounds(menuGroup.getChildAt(i), true)
            }
            return
        }
        val pillFill = WhatsAppThemeState.navIndicatorColor
            ?: if (isLight) Color.argb(46, 255, 255, 255) else Color.argb(42, 255, 255, 255)
        val pillStroke = if (isLight) Color.argb(90, 255, 255, 255) else Color.argb(65, 255, 255, 255)
        val insetH = dp(bar.context, 3f)
        val insetV = dp(bar.context, 2f)
        val strokePx = dp(bar.context, 1f).coerceAtLeast(1)
        for (i in 0 until menuGroup.childCount) {
            val tab = menuGroup.getChildAt(i)
            val activeShape = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 10000f
                setColor(pillFill)
                setStroke(strokePx, pillStroke)
            }
            val activeInset = InsetDrawable(activeShape, insetH, insetV, insetH, insetV)
            val sld = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_selected), activeInset)
                addState(intArrayOf(android.R.attr.state_checked), activeInset)
                addState(intArrayOf(), ColorDrawable(Color.TRANSPARENT))
            }
            tab.background = sld
        }
    }

    private fun stripBottomInset(bar: ViewGroup) {
        val padV = dp(bar.context, WhatsAppThemeState.floatingPaddingVDp.toFloat())
        val padH = dp(bar.context, WhatsAppThemeState.floatingPaddingHDp.toFloat())
        if (bar.paddingTop != padV || bar.paddingBottom != padV || bar.paddingStart != padH || bar.paddingEnd != padH) {
            bar.setPaddingRelative(padH, padV, padH, padV)
        }
    }

    private fun installPaddingGuard(bar: ViewGroup) {
        if (paddingGuarded.put(bar, true) != null) return
        val originalMinHeight = bar.minimumHeight.takeIf { it > 0 } ?: dp(bar.context, 64f)
        bar.setOnApplyWindowInsetsListener { view, insets ->
            stripBottomInset(view as ViewGroup)
            hideBarLabelsIfRequested(view)
            WhatsAppLiquidDock.syncLayout(view)
            insets
        }
        bar.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            stripBottomInset(bar)
            val container = bar.parent as? ViewGroup
            val rootView = findRootFrameLayout(bar)
            if (container != null && rootView != null) {
                val sideMargin = dp(bar.context, WhatsAppThemeState.floatingSideMarginDp.toFloat())
                val dm = bar.context.resources.displayMetrics
                val rootW = rootView.width.takeIf { it > 0 } ?: dm.widthPixels
                val rootH = rootView.height.takeIf { it > 0 } ?: dm.heightPixels
                val isLandscape = rootW > rootH
                val availW = (rootW - sideMargin * 2).coerceAtLeast(1)
                val targetContainerW = if (isLandscape) (availW * 0.72f).toInt().coerceAtLeast(1) else ViewGroup.LayoutParams.MATCH_PARENT
                val cParams = container.layoutParams as? FrameLayout.LayoutParams
                if (cParams != null && cParams.width != targetContainerW) {
                    cParams.width = targetContainerW
                    cParams.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    container.layoutParams = cParams
                }
                val effMargin = if (targetContainerW == ViewGroup.LayoutParams.MATCH_PARENT) sideMargin else 0
                val bParams = bar.layoutParams as? ViewGroup.MarginLayoutParams
                if (bParams != null && (bParams.leftMargin != effMargin || bParams.rightMargin != effMargin)) {
                    bParams.setMargins(effMargin, 0, effMargin, 0)
                    bar.layoutParams = bParams
                }
            }
            val params = bar.layoutParams
            val customH = if (WhatsAppThemeState.floatingBar && WhatsAppThemeState.floatingBarHeightDp > 0) {
                dp(bar.context, WhatsAppThemeState.floatingBarHeightDp.toFloat())
            } else {
                0
            }
            val desiredMinH = if (customH > 0) customH else originalMinHeight
            if (bar.minimumHeight != desiredMinH) {
                bar.minimumHeight = desiredMinH
            }
            val targetH = if (customH > 0) customH else ViewGroup.LayoutParams.WRAP_CONTENT
            if (params != null && params.height != targetH) {
                params.height = targetH
                bar.layoutParams = params
            }
            bar.invalidateOutline()
            hideBarLabelsIfRequested(bar)
            WhatsAppLiquidDock.syncLayout(bar)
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

    private fun blendColor(c1: Int, c2: Int, ratio: Float): Int {
        val r = ratio.coerceIn(0f, 1f)
        val ir = 1f - r
        val a = Color.alpha(c1)
        val red = (Color.red(c1) * ir + Color.red(c2) * r).toInt().coerceIn(0, 255)
        val green = (Color.green(c1) * ir + Color.green(c2) * r).toInt().coerceIn(0, 255)
        val blue = (Color.blue(c1) * ir + Color.blue(c2) * r).toInt().coerceIn(0, 255)
        return Color.argb(a, red, green, blue)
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

        val palette = DialogLayoutHelper.appNativePalette(
            context = activity,
            bgLight = 0xFFFFFFFF.toInt(),
            bgDark = 0xFF0B141A.toInt(),
            cardLight = 0xFFF2F4F7.toInt(),
            cardDark = 0xFF1F2C34.toInt(),
            headerLight = 0xFFF2F4F7.toInt(),
            headerDark = 0xFF1F2C34.toInt(),
            textPriLight = 0xFF111B21.toInt(),
            textPriDark = 0xFFE9EDEF.toInt(),
            textSecLight = 0xFF667781.toInt(),
            textSecDark = 0xFF8696A0.toInt(),
            accentLight = accent,
            accentDark = accent,
            dividerLight = 0x1F000000,
            dividerDark = 0x24FFFFFF,
        )
        val bgColor = palette.bgColor
        val cardColor = palette.cardColor
        val textPrimary = palette.textPrimary
        val textSecondary = palette.textSecondary
        val dividerColor = palette.dividerColor
        val headerBg = palette.headerBg

        lateinit var dialog: AlertDialog

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(activity, 0.86f).apply {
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
            text = "Appearance & Theme"
            textSize = DialogLayoutHelper.resolveThemeTextSizeSp(activity, android.R.attr.textAppearanceLarge, 19f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        header.addView(TextView(activity).apply {
            text = "Presets, navigation bar, chat & app colors"
            textSize = DialogLayoutHelper.resolveThemeTextSizeSp(activity, android.R.attr.textAppearanceSmall, 12f)
            setTextColor(textSecondary)
        })
        root.addView(header)

        fun updateLivePreview() {
            WhatsAppThemeHooks.refreshLiveBars()
        }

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

        fun syncDependentEnabledState(@Suppress("UNUSED_PARAMETER") isMasterEnabled: Boolean) {
            // Keep all options enabled and customizable even when Default theme is selected;
            // modifying a customization automatically promotes Default -> Custom.
            dependentControls.forEach { v ->
                v.isEnabled = true
                v.isClickable = true
            }
            dependentRows.forEach { v ->
                v.isEnabled = true
                v.isClickable = true
                v.alpha = 1f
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
                    updateLivePreview()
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
                sw.toggle()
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
                        if (fromUser) {
                            setter(v)
                            updateLivePreview()
                        }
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
                showColorPickerDialog(activity, title, prefKey, isDark, accent) { chosen ->
                    WhatsAppThemeState.ensureCustomIfDefault(activity)
                    setter(chosen)
                    WhatsAppThemeHooks.invalidateCachesAndRefresh(activity)
                    refreshCallbacks.forEach { it() }
                }
            }
            dependentRows += row
            card.addView(row)
        }

        fun addActionRow(
            card: LinearLayout,
            title: String,
            subtitleProvider: () -> String,
            isFirst: Boolean = false,
            requiresEnabled: Boolean = false,
            onClick: () -> Unit,
        ): TextView {
            if (!isFirst) addDivider(card)
            val row = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(activity, 12f), 0, dp(activity, 12f))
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
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(textPrimary)
            })
            val subView = TextView(activity).apply {
                text = subtitleProvider()
                textSize = 12f
                setTextColor(textSecondary)
            }
            textCol.addView(subView)
            row.addView(textCol)
            row.addView(TextView(activity).apply {
                text = "›"
                textSize = 20f
                setTextColor(accent)
            })
            refreshCallbacks += { subView.text = subtitleProvider() }
            row.setOnClickListener {
                onClick()
            }
            if (requiresEnabled) dependentRows += row
            card.addView(row)
            return subView
        }

        fun showThemedSubmenuDialog(
            subTitle: String,
            subDesc: String,
            buildContent: (LinearLayout, MutableList<() -> Unit>, () -> Unit) -> Unit,
        ) {
            val subRoot = DialogLayoutHelper.createMaxHeightLinearLayout(activity, 0.82f).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = dp(activity, 22f).toFloat()
                    setStroke(dp(activity, 1f).coerceAtLeast(1), dividerColor)
                }
                clipToOutline = true
            }
            val subHeader = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(activity, 20f), dp(activity, 16f), dp(activity, 20f), dp(activity, 12f))
                setBackgroundColor(headerBg)
            }
            subHeader.addView(TextView(activity).apply {
                text = subTitle
                textSize = DialogLayoutHelper.resolveThemeTextSizeSp(activity, android.R.attr.textAppearanceMedium, 17f)
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(textPrimary)
            })
            subHeader.addView(TextView(activity).apply {
                text = subDesc
                textSize = DialogLayoutHelper.resolveThemeTextSizeSp(activity, android.R.attr.textAppearanceSmall, 12f)
                setTextColor(textSecondary)
            })
            subRoot.addView(subHeader)

            val subScroll = ScrollView(activity)
            val subList = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(activity, 16f), dp(activity, 8f), dp(activity, 16f), dp(activity, 12f))
            }
            subScroll.addView(subList)
            subRoot.addView(subScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            lateinit var subDlg: AlertDialog
            val subRefresh = mutableListOf<() -> Unit>()
            buildContent(subList, subRefresh) { subDlg.dismiss() }

            val doneBar = LinearLayout(activity).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(dp(activity, 16f), dp(activity, 8f), dp(activity, 16f), dp(activity, 14f))
            }
            doneBar.addView(
                DialogLayoutHelper.createBackPillButton(activity, palette) { subDlg.dismiss() }.apply {
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply { marginEnd = dp(activity, 8f) }
                },
            )
            doneBar.addView(TextView(activity).apply {
                text = "Done"
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Color.WHITE)
                setPadding(dp(activity, 20f), dp(activity, 9f), dp(activity, 20f), dp(activity, 9f))
                background = GradientDrawable().apply {
                    setColor(accent)
                    cornerRadius = dp(activity, 20f).toFloat()
                }
                setOnClickListener { subDlg.dismiss() }
            })
            subRoot.addView(doneBar)

            subDlg = AlertDialog.Builder(activity).setView(subRoot).create()
            subDlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            subDlg.show()
            DialogLayoutHelper.applyResponsiveWindowWidth(subDlg.window, activity)
        }

        fun addSubCard(parent: LinearLayout, title: String? = null): LinearLayout {
            if (!title.isNullOrBlank()) {
                parent.addView(TextView(activity).apply {
                    text = title.uppercase(Locale.ROOT)
                    textSize = 11.5f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(accent)
                    setPadding(dp(activity, 6f), dp(activity, 10f), dp(activity, 6f), dp(activity, 6f))
                })
            }
            val card = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(cardColor)
                    cornerRadius = dp(activity, 14f).toFloat()
                }
                setPadding(dp(activity, 16f), dp(activity, 6f), dp(activity, 16f), dp(activity, 6f))
            }
            parent.addView(card)
            return card
        }

        fun showThemeSelectorSubmenu() {
            val themes = listOf(
                Triple("default", "Default (Native)", "Clean WhatsApp appearance without theme overrides"),
                Triple("ios27", "iOS 27 (Liquid Glass)", "Frosted translucent headers, spring-physics glass dock, and iOS bubbles"),
                Triple("miuix", "MIUIX (HyperOS)", "Soft rounded HyperOS surfaces with frosted pill navigation"),
                Triple("material_expressive", "Material Expressive", "Material 3 expressive pill dock with dynamic Monet accent"),
                Triple("skeuoui", "SkeuoUI", "Tactile elevated surfaces with subtle beveled borders"),
                Triple("custom", "Custom", "Full manual control over every color and navigation bar dimension"),
            )
            showThemedSubmenuDialog("Select UI Theme", "Conflict-free theme preset (only one theme active at a time)") { subList, _, dismissSub ->
                val card = addSubCard(subList)
                themes.forEachIndexed { idx, (id, title, desc) ->
                    if (idx > 0) addDivider(card)
                    val selected = WhatsAppThemeState.activeTheme == id
                    val row = LinearLayout(activity).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(0, dp(activity, 11f), 0, dp(activity, 11f))
                    }
                    val rb = android.widget.RadioButton(activity).apply {
                        isChecked = selected
                        isClickable = false
                        isFocusable = false
                        buttonTintList = ColorStateList.valueOf(if (selected) accent else textSecondary)
                    }
                    val col = LinearLayout(activity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                            marginStart = dp(activity, 8f)
                        }
                    }
                    col.addView(TextView(activity).apply {
                        text = title
                        textSize = 14.5f
                        setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                        setTextColor(if (selected) accent else textPrimary)
                    })
                    col.addView(TextView(activity).apply {
                        text = desc
                        textSize = 12f
                        setTextColor(textSecondary)
                    })
                    row.addView(rb)
                    row.addView(col)
                    row.setOnClickListener {
                        WhatsAppThemeState.applyActiveTheme(activity, id)
                        syncDependentEnabledState(WhatsAppThemeState.enabled)
                        refreshCallbacks.forEach { it() }
                        dismissSub()
                    }
                    card.addView(row)
                }
            }
        }

        fun showActiveThemeOptionsSubmenu() {
            val active = WhatsAppThemeState.activeTheme
            if (active == "default") {
                showThemeSelectorSubmenu()
                return
            }
            showThemedSubmenuDialog(
                "Customize ${WhatsAppThemeState.activeThemeDisplayName(active)}",
                "Fine-tune options specific to this theme",
            ) { subList, _, _ ->
                val card = addSubCard(subList)
                when (active) {
                    "ios27" -> {
                        addSwitchRow(card, "OLED black canvas", "Pure black surfaces in dark mode", { WhatsAppThemeState.ios27OledCanvas }, {
                            sp.edit().putBoolean(WhatsAppThemeState.KEY_IOS27_OLED_CANVAS, it).putBoolean(WhatsAppThemeState.KEY_AMOLED_DARK, it).apply()
                            WhatsAppThemeState.ios27OledCanvas = it
                            WhatsAppThemeState.amoledDark = it
                            refreshCallbacks.forEach { cb -> cb() }
                        }, isFirst = true)
                        addSwitchRow(card, "Translucent header", "Frosted glass effect on top app bars", { WhatsAppThemeState.ios27TranslucentHeader }, {
                            sp.edit().putBoolean(WhatsAppThemeState.KEY_IOS27_TRANSLUCENT_HEADER, it).apply()
                            WhatsAppThemeState.ios27TranslucentHeader = it
                        })
                        addSwitchRow(card, "Liquid glass chat", "Translucent glass input bar inside chats", { WhatsAppThemeState.ios27GlassChat }, {
                            sp.edit().putBoolean(WhatsAppThemeState.KEY_IOS27_GLASS_CHAT, it).apply()
                            WhatsAppThemeState.ios27GlassChat = it
                        })
                        addSwitchRow(card, "Glass overlays", "Frosted style for popups and menus", { WhatsAppThemeState.ios27GlassOverlays }, {
                            sp.edit().putBoolean(WhatsAppThemeState.KEY_IOS27_GLASS_OVERLAYS, it).apply()
                            WhatsAppThemeState.ios27GlassOverlays = it
                        })
                        addSwitchRow(card, "iOS chat bubbles", "Rounded iOS-style message bubble geometry", { WhatsAppThemeState.ios27Bubbles }, {
                            sp.edit().putBoolean(WhatsAppThemeState.KEY_IOS27_BUBBLES, it).apply()
                            WhatsAppThemeState.ios27Bubbles = it
                        })
                        addSwitchRow(card, "Hide extra header icons", "Minimalist iOS-style top toolbar", { WhatsAppThemeState.ios27HideExtraIcons }, {
                            sp.edit().putBoolean(WhatsAppThemeState.KEY_IOS27_HIDE_EXTRA_ICONS, it).apply()
                            WhatsAppThemeState.ios27HideExtraIcons = it
                        })
                    }
                    "material_expressive" -> {
                        addSwitchRow(card, "Dynamic Monet accent", "Follow system wallpaper Material You colors (Android 12+)", { WhatsAppThemeState.monetDynamic }, {
                            sp.edit().putBoolean(WhatsAppThemeState.KEY_MONET_DYNAMIC, it).apply()
                            WhatsAppThemeState.monetDynamic = it
                            if (it) {
                                WhatsAppThemeState.resolveMonetAccent(activity)?.let { m ->
                                    val hex = WhatsAppThemeState.formatHex(m)
                                    sp.edit().putString(WhatsAppThemeState.KEY_ACCENT, hex).putString(WhatsAppThemeState.KEY_NAV_SELECTED, hex).apply()
                                    WhatsAppThemeState.accentColor = m
                                    WhatsAppThemeState.navSelectedColor = m
                                }
                            }
                            refreshCallbacks.forEach { cb -> cb() }
                        }, isFirst = true)
                    }
                    "skeuoui" -> {
                        addSwitchRow(card, "Beveled borders", "Tactile highlight borders on bars and cards", { WhatsAppThemeState.skeuoBevel }, {
                            sp.edit().putBoolean(WhatsAppThemeState.KEY_SKEUO_BEVEL, it).apply()
                            WhatsAppThemeState.skeuoBevel = it
                        }, isFirst = true)
                    }
                    else -> {
                        addSwitchRow(card, "Glass navigation", "Frosted translucent bottom navigation bar", { WhatsAppThemeState.glassNavigation }, {
                            sp.edit().putBoolean(WhatsAppThemeState.KEY_GLASS_NAV, it).apply()
                            WhatsAppThemeState.glassNavigation = it
                            WhatsAppThemeHooks.refreshLiveBars()
                        }, isFirst = true)
                    }
                }
            }
        }

        fun showNavBarEditorSubmenu() {
            showThemedSubmenuDialog("Navigation Bar Editor", "Floating dock geometry, glass effect, and tab colors") { subList, subRefresh, _ ->
                val navCard = addSubCard(subList, "Behavior & Style")
                addSwitchRow(navCard, "Floating bar", "Detach the bottom bar and float it above the screen", { WhatsAppThemeState.floatingBar }, {
                    sp.edit().putBoolean(WhatsAppThemeState.KEY_FLOATING_BAR, it).apply()
                    WhatsAppThemeState.floatingBar = it
                    WhatsAppThemeHooks.refreshLiveBars()
                }, isFirst = true)
                addSwitchRow(navCard, "Glass effect", "Frosted translucent background with subtle border", { WhatsAppThemeState.glassNavigation }, {
                    sp.edit().putBoolean(WhatsAppThemeState.KEY_GLASS_NAV, it).apply()
                    WhatsAppThemeState.glassNavigation = it
                    WhatsAppThemeHooks.refreshLiveBars()
                })
                addSwitchRow(navCard, "Drop shadow", "Soft elevation shadow under the floating bar", { WhatsAppThemeState.floatingShadow }, {
                    sp.edit().putBoolean(WhatsAppThemeState.KEY_FLOATING_SHADOW, it).apply()
                    WhatsAppThemeState.floatingShadow = it
                })
                addSwitchRow(navCard, "Haptic feedback", "Subtle vibration when sliding or tapping tabs", { WhatsAppThemeState.floatingHaptics }, {
                    sp.edit().putBoolean(WhatsAppThemeState.KEY_FLOATING_HAPTICS, it).apply()
                    WhatsAppThemeState.floatingHaptics = it
                })
                addSwitchRow(navCard, "Hide labels", "Show icons only in the bottom bar", { WhatsAppThemeState.floatingIconsOnly }, {
                    sp.edit().putBoolean(WhatsAppThemeState.KEY_FLOATING_ICONS_ONLY, it).apply()
                    WhatsAppThemeState.floatingIconsOnly = it
                })

                val geomCard = addSubCard(subList, "Dimensions & Shape")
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
                val shapeScroll = HorizontalScrollView(activity).apply { isHorizontalScrollBarEnabled = false }
                val shapeRow = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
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
                            sp.edit().putString(WhatsAppThemeState.KEY_FLOATING_SHAPE, id).apply()
                            WhatsAppThemeState.floatingShape = id
                            val mappedRadius = when (id) {
                                "pill" -> 42
                                "squircle" -> 22
                                "rounded" -> 14
                                "sharp" -> 0
                                else -> WhatsAppThemeState.floatingRadiusDp
                            }
                            sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_RADIUS, mappedRadius).apply()
                            WhatsAppThemeState.floatingRadiusDp = mappedRadius
                            styleShapeButtons()
                            subRefresh.forEach { cb -> cb() }
                            updateLivePreview()
                        }
                    }
                    shapeButtons += id to btn
                    shapeRow.addView(btn)
                }
                styleShapeButtons()
                subRefresh += { styleShapeButtons() }
                shapeScroll.addView(shapeRow)
                shapeWrap.addView(shapeScroll)
                geomCard.addView(shapeWrap)

                addSliderRow(geomCard, "Corner roundness", "dp", 0, 60, { WhatsAppThemeState.floatingRadiusDp }, {
                    sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_RADIUS, it).putString(WhatsAppThemeState.KEY_FLOATING_SHAPE, "custom").apply()
                    WhatsAppThemeState.floatingRadiusDp = it
                    WhatsAppThemeState.floatingShape = "custom"
                    styleShapeButtons()
                })
                addSliderRow(geomCard, "Side spacing", "dp", 0, 48, { WhatsAppThemeState.floatingSideMarginDp }, {
                    sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_SIDE_MARGIN, it).apply()
                    WhatsAppThemeState.floatingSideMarginDp = it
                })
                addSliderRow(geomCard, "Bottom spacing", "dp", 0, 48, { WhatsAppThemeState.floatingBottomMarginDp }, {
                    sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_BOTTOM_MARGIN, it).apply()
                    WhatsAppThemeState.floatingBottomMarginDp = it
                    WhatsAppThemeHooks.refreshLiveBars()
                })
                addSliderRow(geomCard, "Opacity", "%", 0, 100, { WhatsAppThemeState.floatingOpacityPct }, {
                    sp.edit().putInt(WhatsAppThemeState.KEY_FLOATING_OPACITY, it).apply()
                    WhatsAppThemeState.floatingOpacityPct = it
                    WhatsAppThemeHooks.refreshLiveBars()
                })
                addColorEntry(geomCard, "Selected tab color", WhatsAppThemeState.KEY_NAV_SELECTED, { WhatsAppThemeState.navSelectedColor }, { WhatsAppThemeState.navSelectedColor = it })
                addColorEntry(geomCard, "Unselected tab color", WhatsAppThemeState.KEY_NAV_UNSELECTED, { WhatsAppThemeState.navUnselectedColor }, { WhatsAppThemeState.navUnselectedColor = it })
            }
        }

        fun showColorsEditorSubmenu() {
            showThemedSubmenuDialog("Colors & Chat Styling", "Customize app surfaces, chat screen, and bar colors") { subList, _, _ ->
                val chatCard = addSubCard(subList, "Chat Screen")
                addColorEntry(chatCard, "Top bar", WhatsAppThemeState.KEY_CHAT_HEADER, { WhatsAppThemeState.chatHeaderColor }, { WhatsAppThemeState.chatHeaderColor = it }, isFirst = true)
                addColorEntry(chatCard, "Top bar text", WhatsAppThemeState.KEY_CHAT_HEADER_TEXT, { WhatsAppThemeState.chatHeaderTextColor }, { WhatsAppThemeState.chatHeaderTextColor = it })
                addColorEntry(chatCard, "Chat wallpaper", WhatsAppThemeState.KEY_CHAT_BG, { WhatsAppThemeState.chatBackgroundColor }, { WhatsAppThemeState.chatBackgroundColor = it })
                addColorEntry(chatCard, "Message input bar", WhatsAppThemeState.KEY_CHAT_INPUT, { WhatsAppThemeState.chatInputColor }, { WhatsAppThemeState.chatInputColor = it })
                addColorEntry(chatCard, "Sent bubble", WhatsAppThemeState.KEY_BUBBLE_OUT, { WhatsAppThemeState.outgoingBubbleColor }, { WhatsAppThemeState.outgoingBubbleColor = it })
                addColorEntry(chatCard, "Received bubble", WhatsAppThemeState.KEY_BUBBLE_IN, { WhatsAppThemeState.incomingBubbleColor }, { WhatsAppThemeState.incomingBubbleColor = it })
                addActionRow(chatCard, "Reset bubbles to default", { "Restore native WhatsApp sent & received bubbles" }) {
                    sp.edit().remove(WhatsAppThemeState.KEY_BUBBLE_OUT).remove(WhatsAppThemeState.KEY_BUBBLE_IN).apply()
                    WhatsAppThemeState.outgoingBubbleColor = null
                    WhatsAppThemeState.incomingBubbleColor = null
                    refreshCallbacks.forEach { it() }
                }

                val colorsCard = addSubCard(subList, "App Colors")
                addColorEntry(colorsCard, "Accent", WhatsAppThemeState.KEY_ACCENT, { WhatsAppThemeState.accentColor }, { WhatsAppThemeState.accentColor = it }, isFirst = true)
                addColorEntry(colorsCard, "Home top bar", WhatsAppThemeState.KEY_TOOLBAR, { WhatsAppThemeState.toolbarColor }, { WhatsAppThemeState.toolbarColor = it })
                addColorEntry(colorsCard, "Background", WhatsAppThemeState.KEY_BG, { WhatsAppThemeState.backgroundColor }, { WhatsAppThemeState.backgroundColor = it })
                addColorEntry(colorsCard, "Primary text", WhatsAppThemeState.KEY_TEXT_PRIMARY, { WhatsAppThemeState.primaryTextColor }, { WhatsAppThemeState.primaryTextColor = it })
                addColorEntry(colorsCard, "Secondary text", WhatsAppThemeState.KEY_TEXT_SECONDARY, { WhatsAppThemeState.secondaryTextColor }, { WhatsAppThemeState.secondaryTextColor = it })
                addColorEntry(colorsCard, "Status bar", WhatsAppThemeState.KEY_STATUS_BAR, { WhatsAppThemeState.statusBarColor }, { WhatsAppThemeState.statusBarColor = it })
                addColorEntry(colorsCard, "System nav bar", WhatsAppThemeState.KEY_NAV_BAR, { WhatsAppThemeState.navBarColor }, { WhatsAppThemeState.navBarColor = it })

                val barColorsCard = addSubCard(subList, "Bar Colors")
                addColorEntry(barColorsCard, "Bar background", WhatsAppThemeState.KEY_FLOATING_BG, { WhatsAppThemeState.floatingBgColor }, { WhatsAppThemeState.floatingBgColor = it }, isFirst = true)
                addColorEntry(barColorsCard, "Bar border", WhatsAppThemeState.KEY_FLOATING_BORDER, { WhatsAppThemeState.floatingBorderColor }, { WhatsAppThemeState.floatingBorderColor = it })
                addColorEntry(barColorsCard, "Active tab highlight", WhatsAppThemeState.KEY_NAV_INDICATOR, { WhatsAppThemeState.navIndicatorColor }, { WhatsAppThemeState.navIndicatorColor = it })
            }
        }

        // 1. Theme Center (Conflict-Free ThemeCoordinator)
        val centerCard = addSectionCard("Theme Center")
        addActionRow(
            centerCard,
            "Active theme",
            { WhatsAppThemeState.activeThemeDisplayName() },
            isFirst = true,
        ) {
            showThemeSelectorSubmenu()
        }
        addActionRow(
            centerCard,
            "Customize active theme",
            {
                if (WhatsAppThemeState.activeTheme == "default") {
                    "Tap to customize (switches to Custom automatically)"
                } else {
                    "Options for ${WhatsAppThemeState.activeThemeDisplayName()}"
                }
            },
            requiresEnabled = false,
        ) {
            showActiveThemeOptionsSubmenu()
        }
        addSwitchRow(
            centerCard,
            "AMOLED black",
            "Standalone pure black backgrounds in dark mode",
            { WhatsAppThemeState.amoledDark },
            {
                sp.edit().putBoolean(WhatsAppThemeState.KEY_AMOLED_DARK, it).apply()
                WhatsAppThemeState.amoledDark = it
                WhatsAppThemeState.enabled = WhatsAppThemeState.activeTheme != "default" ||
                    WhatsAppThemeState.amoledDark ||
                    WhatsAppThemeState.transparentSystemBars
                WhatsAppThemeHooks.invalidateCachesAndRefresh(activity)
            },
            isMasterToggle = true,
        )
        addSwitchRow(
            centerCard,
            "Transparent system bars",
            "Blend status and navigation bars",
            { WhatsAppThemeState.transparentSystemBars },
            {
                sp.edit().putBoolean(WhatsAppThemeState.KEY_TRANSPARENT_BARS, it).apply()
                WhatsAppThemeState.transparentSystemBars = it
                WhatsAppThemeState.enabled = WhatsAppThemeState.activeTheme != "default" ||
                    WhatsAppThemeState.amoledDark ||
                    WhatsAppThemeState.transparentSystemBars
                WhatsAppThemeHooks.invalidateCachesAndRefresh(activity)
            },
            isMasterToggle = true,
        )

        // 2. Editors (Submenus)
        val editorsCard = addSectionCard("Editors")
        addActionRow(
            editorsCard,
            "Navigation bar editor",
            {
                if (WhatsAppThemeState.floatingBar) {
                    "Floating · ${WhatsAppThemeState.floatingShape.replaceFirstChar { it.uppercase() }} · ${WhatsAppThemeState.floatingOpacityPct}% opacity"
                } else {
                    "Standard bar · Tap to enable floating dock"
                }
            },
            isFirst = true,
            requiresEnabled = false,
        ) {
            WhatsAppThemeState.ensureCustomIfDefault(activity)
            refreshCallbacks.forEach { it() }
            showNavBarEditorSubmenu()
        }
        addActionRow(
            editorsCard,
            "Colors & chat styling",
            { "App palette, chat header, bubbles & input bar" },
            requiresEnabled = false,
        ) {
            showColorsEditorSubmenu()
        }

        // 3. Backup & Portability
        val backupCard = addSectionCard("Backup")
        addActionRow(backupCard, "Export theme", { "Copy your current theme settings as JSON" }, isFirst = true) {
            val json = WhatsAppThemeState.exportThemeJson(activity)
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("NexFusion WhatsApp Theme", json))
            Toast.makeText(activity, "Theme copied to clipboard", Toast.LENGTH_SHORT).show()
        }
        addActionRow(backupCard, "Import theme", { "Paste an exported theme JSON to apply it" }) {
            showImportThemeDialog(activity, isDark, accent) {
                refreshCallbacks.forEach { it() }
                syncDependentEnabledState(WhatsAppThemeState.enabled)
                updateLivePreview()
            }
        }

        refreshCallbacks += { updateLivePreview() }
        updateLivePreview()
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
