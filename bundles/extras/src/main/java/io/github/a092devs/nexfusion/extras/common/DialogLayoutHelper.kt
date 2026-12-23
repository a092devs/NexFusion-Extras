package io.github.a092devs.nexfusion.extras.common

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

internal object DialogLayoutHelper {

    data class ThemePalette(
        val isDark: Boolean,
        val bgColor: Int,
        val cardColor: Int,
        val headerBg: Int,
        val textPrimary: Int,
        val textSecondary: Int,
        val accent: Int,
        val dividerColor: Int,
    )

    private fun resolveThemeAttrColor(context: Context, attr: Int): Int? {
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

    fun appNativePalette(
        context: Context,
        bgLight: Int,
        bgDark: Int,
        cardLight: Int,
        cardDark: Int,
        headerLight: Int,
        headerDark: Int,
        textPriLight: Int,
        textPriDark: Int,
        textSecLight: Int,
        textSecDark: Int,
        accentLight: Int,
        accentDark: Int,
        dividerLight: Int,
        dividerDark: Int,
    ): ThemePalette {
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        return ThemePalette(
            isDark = isDark,
            bgColor = if (isDark) bgDark else bgLight,
            cardColor = if (isDark) cardDark else cardLight,
            headerBg = if (isDark) headerDark else headerLight,
            textPrimary = if (isDark) textPriDark else textPriLight,
            textSecondary = if (isDark) textSecDark else textSecLight,
            accent = if (isDark) accentDark else accentLight,
            dividerColor = if (isDark) dividerDark else dividerLight,
        )
    }

    fun resolveThemePalette(
        context: Context,
        fallbackAccentLight: Int,
        fallbackAccentDark: Int,
    ): ThemePalette {
        val isDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val bg = context.getColor(if (isDark) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_10)
            val card = context.getColor(if (isDark) android.R.color.system_neutral1_800 else android.R.color.system_neutral1_50)
            val accent = context.getColor(if (isDark) android.R.color.system_accent1_200 else android.R.color.system_accent1_600)
            val header = if (isDark) card else accent
            val textPrimary = context.getColor(if (isDark) android.R.color.system_neutral1_50 else android.R.color.system_neutral1_900)
            val textSecondary = context.getColor(if (isDark) android.R.color.system_neutral2_300 else android.R.color.system_neutral2_600)
            val divider = context.getColor(if (isDark) android.R.color.system_neutral2_700 else android.R.color.system_neutral2_200)
            return ThemePalette(isDark, bg, card, header, textPrimary, textSecondary, accent, divider)
        }

        val bg = resolveThemeAttrColor(context, android.R.attr.colorBackground)
            ?: if (isDark) Color.rgb(18, 20, 23) else Color.WHITE
        val textPrimary = resolveThemeAttrColor(context, android.R.attr.textColorPrimary)
            ?: if (isDark) Color.rgb(238, 240, 243) else Color.rgb(20, 24, 28)
        val textSecondary = resolveThemeAttrColor(context, android.R.attr.textColorSecondary)
            ?: if (isDark) Color.rgb(160, 168, 176) else Color.rgb(96, 104, 112)
        val accent = resolveThemeAttrColor(context, android.R.attr.colorAccent)
            ?: if (isDark) fallbackAccentDark else fallbackAccentLight
        val card = if (isDark) Color.rgb(30, 34, 40) else Color.rgb(242, 244, 247)
        val header = if (isDark) card else accent
        val divider = if (isDark) Color.argb(48, 255, 255, 255) else Color.argb(32, 0, 0, 0)
        return ThemePalette(isDark, bg, card, header, textPrimary, textSecondary, accent, divider)
    }

    fun dp(context: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics).toInt()

    fun spToPx(context: Context, sp: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, sp, context.resources.displayMetrics).toInt()

    fun resolveThemeTextSizeSp(context: Context, textAppearanceAttr: Int, fallbackSp: Float): Float {
        val tv = TypedValue()
        if (!context.theme.resolveAttribute(textAppearanceAttr, tv, true)) return fallbackSp
        val ta = context.obtainStyledAttributes(tv.resourceId, intArrayOf(android.R.attr.textSize))
        return try {
            val px = ta.getDimension(0, -1f)
            if (px > 0f) {
                val scaledDensity = context.resources.displayMetrics.scaledDensity.coerceAtLeast(1f)
                px / scaledDensity
            } else {
                fallbackSp
            }
        } finally {
            ta.recycle()
        }
    }

    fun createHintBanner(
        context: Context,
        palette: ThemePalette,
        text: String = "Tip: Long-press any option to view details.",
    ): TextView = TextView(context).apply {
        this.text = text
        textSize = resolveThemeTextSizeSp(context, android.R.attr.textAppearanceSmall, 12f) * 0.92f
        setTextColor(palette.textSecondary)
        alpha = 0.85f
        setPadding(dp(context, 4f), dp(context, 2f), dp(context, 4f), dp(context, 6f))
    }

    fun showDetailDialog(
        activity: Activity,
        palette: ThemePalette,
        typeface: Typeface,
        title: String,
        detail: String,
        closeLabel: String = "Got it",
    ) {
        val ctx: Context = activity
        val root = createMaxHeightLinearLayout(ctx, 0.72f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.bgColor)
                cornerRadius = dp(ctx, 20f).toFloat()
            }
            setPadding(dp(ctx, 20f), dp(ctx, 18f), dp(ctx, 20f), dp(ctx, 18f))
        }
        root.addView(TextView(ctx).apply {
            text = title
            textSize = 17f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(palette.textPrimary)
            setPadding(0, 0, 0, dp(ctx, 10f))
        })
        val scroll = ScrollView(ctx)
        val bodyCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.cardColor)
                cornerRadius = dp(ctx, 14f).toFloat()
            }
            setPadding(dp(ctx, 16f), dp(ctx, 14f), dp(ctx, 16f), dp(ctx, 14f))
        }
        bodyCard.addView(TextView(ctx).apply {
            text = detail
            textSize = 13.5f
            setLineSpacing(dp(ctx, 3f).toFloat(), 1.0f)
            setTextColor(palette.textSecondary)
        })
        scroll.addView(bodyCard)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        lateinit var infoDialog: AlertDialog
        val okWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(ctx, 14f), 0, 0)
        }
        val okBtn = TextView(ctx).apply {
            text = closeLabel
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(if (palette.isDark) Color.BLACK else Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 20f), dp(ctx, 10f), dp(ctx, 20f), dp(ctx, 10f))
            background = GradientDrawable().apply {
                setColor(palette.accent)
                cornerRadius = dp(ctx, 20f).toFloat()
            }
            setOnClickListener { infoDialog.dismiss() }
        }
        okWrap.addView(okBtn)
        root.addView(okWrap)

        infoDialog = AlertDialog.Builder(activity).setView(root).create()
        infoDialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        infoDialog.show()
        applyResponsiveWindowWidth(infoDialog.window, ctx)
    }

    fun usableViewportSize(context: Context): Pair<Int, Int> {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val wm = context.getSystemService(WindowManager::class.java)
            if (wm != null) {
                val metrics = wm.currentWindowMetrics
                val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout(),
                )
                val w = (metrics.bounds.width() - insets.left - insets.right).coerceAtLeast(1)
                val h = (metrics.bounds.height() - insets.top - insets.bottom).coerceAtLeast(1)
                return w to h
            }
        }
        val dm = context.resources.displayMetrics
        return dm.widthPixels to dm.heightPixels
    }

    fun responsiveDialogWidth(context: Context): Int {
        val (availW, _) = usableViewportSize(context)
        val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
        val availWidthDp = availW / density
        val ratio = when {
            availWidthDp < 600f -> 0.90f
            availWidthDp < 840f -> 0.72f
            else -> 0.55f
        }
        return (availW * ratio).toInt()
    }

    fun responsiveDialogMaxHeight(context: Context, ratio: Float = 0.80f): Int {
        val (_, availH) = usableViewportSize(context)
        return (availH * ratio).toInt()
    }

    fun applyResponsiveWindowWidth(window: Window?, context: Context) {
        if (window == null) return
        window.setLayout(
            responsiveDialogWidth(context),
            WindowManager.LayoutParams.WRAP_CONTENT,
        )
        val decor = window.decorView ?: return
        val tagKey = 0x4E465257
        if (decor.getTag(tagKey) != null) return
        decor.setTag(tagKey, usableViewportSize(context))
        decor.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val currentSize = usableViewportSize(context)
            val prevSize = v.getTag(tagKey) as? Pair<*, *>
            if (prevSize != currentSize) {
                v.setTag(tagKey, currentSize)
                v.post {
                    runCatching {
                        window.setLayout(
                            responsiveDialogWidth(context),
                            WindowManager.LayoutParams.WRAP_CONTENT,
                        )
                        v.requestLayout()
                    }
                }
            }
        }
    }

    fun createMaxHeightLinearLayout(
        context: Context,
        maxHeightRatio: Float = 0.80f,
    ): LinearLayout = object : LinearLayout(context) {
        override fun onConfigurationChanged(newConfig: Configuration?) {
            super.onConfigurationChanged(newConfig)
            requestLayout()
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxH = responsiveDialogMaxHeight(context, maxHeightRatio)
            val mode = MeasureSpec.getMode(heightMeasureSpec)
            val size = MeasureSpec.getSize(heightMeasureSpec)
            val cappedSpec = if (mode == MeasureSpec.UNSPECIFIED || size > maxH) {
                MeasureSpec.makeMeasureSpec(maxH, MeasureSpec.AT_MOST)
            } else {
                heightMeasureSpec
            }
            super.onMeasure(widthMeasureSpec, cappedSpec)
        }
    }
}
