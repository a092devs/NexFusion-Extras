// Ported from awesome-vaibhav-07/Crunchyroll-Evolved (GPL-3.0).
// https://github.com/awesome-vaibhav-07/Crunchyroll-Evolved
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.crunchyroll

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.CompoundButton
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.util.Collections
import java.util.WeakHashMap

/**
 * Runtime Liquid Glass UI stylers for Crunchyroll, ported from Crunchyroll-Evolved
 * (credit: Awesome Vaibhav) and adapted for NexFusion's runtime hook architecture.
 */
internal object CrunchyrollGlassHelpers {
    private const val BRAND_ORANGE = 0xFFF47521.toInt()
    private val styledViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val wiredRoots = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()
    fun dpf(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    private fun wrapRipple(content: Drawable, radiusPx: Float): Drawable {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            val mask = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx
                setColor(Color.WHITE)
            }
            RippleDrawable(ColorStateList.valueOf(0x2AFFFFFF), content, mask)
        } else {
            content
        }
    }

    private fun applyRoundOutline(view: View, radiusPx: Float) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    if (v.width > 0 && v.height > 0) {
                        outline.setRoundRect(0, 0, v.width, v.height, radiusPx)
                    }
                }
            }
            view.clipToOutline = true
        }
    }

    /**
     * Luminous dark glass card with subtle warm-orange top/bottom glow rim
     * matching the Crunchyroll-Evolved Watch Screen & Show Page design.
     */
    private class WarmGlassGlowDrawable(
        ctx: Context,
        private val radius: Float,
        private val isPill: Boolean = false,
    ) : Drawable() {
        private val strokeW = dpf(ctx, 0.95f)
        private val glowW = dpf(ctx, if (isPill) 2.4f else 3.2f)
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = strokeW
        }
        private val topGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = glowW
        }
        private val bottomGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = glowW
        }
        private val rect = RectF()
        private val rimRect = RectF()

        override fun onBoundsChange(b: Rect) {
            super.onBoundsChange(b)
            if (b.width() <= 0 || b.height() <= 0) return
            val h = b.height().toFloat()
            rect.set(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat())
            val half = strokeW * 0.5f
            rimRect.set(b.left + half, b.top + half, b.right - half, b.bottom - half)

            fillPaint.shader = LinearGradient(
                0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                intArrayOf(
                    if (isPill) 0xD60C0E14.toInt() else 0xD40A0B0F.toInt(),
                    if (isPill) 0xE207080C.toInt() else 0xE006070A.toInt(),
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            rimPaint.shader = LinearGradient(
                0f, b.top.toFloat(), 0f, b.bottom.toFloat(),
                intArrayOf(0x9EF47521.toInt(), 0x30FFFFFF, 0x24FFFFFF, 0x86F47521.toInt()),
                floatArrayOf(0f, 0.22f, 0.78f, 1f),
                Shader.TileMode.CLAMP,
            )
            topGlowPaint.shader = LinearGradient(
                b.left.toFloat(), b.top.toFloat(), b.left.toFloat(), b.top + h * 0.30f,
                intArrayOf(0x3EFF6E24, 0x00FF6E24),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
            bottomGlowPaint.shader = LinearGradient(
                b.left.toFloat(), b.bottom.toFloat(), b.left.toFloat(), b.bottom - h * 0.30f,
                intArrayOf(0x32FF6E24, 0x00FF6E24),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        override fun draw(canvas: Canvas) {
            if (rect.width() <= 0 || rect.height() <= 0) return
            canvas.drawRoundRect(rect, radius, radius, fillPaint)
            canvas.drawRoundRect(rimRect, radius, radius, topGlowPaint)
            canvas.drawRoundRect(rimRect, radius, radius, bottomGlowPaint)
            canvas.drawRoundRect(rimRect, radius, radius, rimPaint)
        }

        override fun setAlpha(alpha: Int) {
            fillPaint.alpha = alpha
            rimPaint.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            fillPaint.colorFilter = colorFilter
            rimPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    private fun applyGlowCard(ctx: Context, v: View, radiusDp: Float = 18f, hMarginDp: Float = 12f, vMarginDp: Float = 4f, hPadDp: Float = 14f, vPadDp: Float = 10f) {
        if (!styledViews.add(v)) return
        val r = dpf(ctx, radiusDp)
        v.background = wrapRipple(WarmGlassGlowDrawable(ctx, r, false), r)
        applyRoundOutline(v, r)
        (v.layoutParams as? ViewGroup.MarginLayoutParams)?.let { mlp ->
            val hm = dp(ctx, hMarginDp)
            val vm = dp(ctx, vMarginDp)
            if (mlp.leftMargin != hm || mlp.rightMargin != hm || mlp.topMargin != vm || mlp.bottomMargin != vm) {
                mlp.leftMargin = hm
                mlp.rightMargin = hm
                mlp.topMargin = vm
                mlp.bottomMargin = vm
                v.layoutParams = mlp
            }
        }
        v.setPadding(dp(ctx, hPadDp), dp(ctx, vPadDp), dp(ctx, hPadDp), dp(ctx, vPadDp))
    }

    private fun applyGlowPill(ctx: Context, v: View, radiusDp: Float = 24f) {
        if (!styledViews.add(v)) return
        val r = dpf(ctx, radiusDp)
        v.background = wrapRipple(WarmGlassGlowDrawable(ctx, r, true), r)
        applyRoundOutline(v, r)
    }

    private fun clearInnerDarkBackgrounds(view: View) {
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                val c = view.getChildAt(i)
                if (c.background is ColorDrawable) {
                    c.setBackgroundColor(Color.TRANSPARENT)
                }
                clearInnerDarkBackgrounds(c)
            }
        }
    }

    // =========================================================
    // 1. Watch Screen Portrait Glass Details
    // =========================================================
    fun attachWatchScreenGlass(activity: Activity) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        activity.window?.setBackgroundDrawable(ColorDrawable(0xFF030305.toInt()))
        content.post { applyWatchScreenTheme(activity, content) }
        if (wiredRoots.add(content)) {
            var passCount = 0
            content.viewTreeObserver.addOnGlobalLayoutListener {
                if (passCount < 40) {
                    passCount++
                    applyWatchScreenTheme(activity, content)
                }
            }
        }
    }

    private fun applyWatchScreenTheme(ctx: Context, root: ViewGroup) {
        findViewByClassToken(root, "WatchScreenLayout")?.setBackgroundColor(0xFF030305.toInt())
        (findViewByClassToken(root, "WatchScreenSummaryLayout") as? ViewGroup)?.let { summary ->
            summary.setBackgroundColor(Color.TRANSPARENT)
            val inner = if (summary.childCount > 0 && summary.getChildAt(0) is ViewGroup) {
                summary.getChildAt(0) as ViewGroup
            } else {
                summary
            }
            inner.setBackgroundColor(Color.TRANSPARENT)
            for (i in 0 until inner.childCount) {
                val c = inner.getChildAt(i)
                if (c.visibility == View.VISIBLE && c is ViewGroup && c.javaClass.name.contains("ConstraintLayout")) {
                    applyGlowCard(ctx, c, 18f, 12f, 4f, 14f, 10f)
                    clearInnerDarkBackgrounds(c)
                    break
                }
            }
        }
        styleContentAdvisoryCard(ctx, root)
        (findViewByClassToken(root, "WatchScreenAssetsLayout") as? ViewGroup)?.let { assets ->
            styleAssetsSubtree(ctx, assets)
        }
    }

    private fun styleAssetsSubtree(ctx: Context, root: View) {
        val name = root.javaClass.name
        if (name.contains("AllAssetsButton", ignoreCase = true)) {
            applyGlowPill(ctx, root, 24f)
            root.setPadding(dp(ctx, 20f), dp(ctx, 10f), dp(ctx, 20f), dp(ctx, 10f))
            return
        }
        if (root is ViewGroup && name.contains("RecyclerView", ignoreCase = true)) {
            for (i in 0 until root.childCount) {
                val card = root.getChildAt(i)
                if (card.visibility == View.VISIBLE && card is ViewGroup && hasImageAndText(card)) {
                    applyGlowCard(ctx, card, 18f, 12f, 4f, 12f, 10f)
                    clearInnerDarkBackgrounds(card)
                }
            }
            return
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                styleAssetsSubtree(ctx, root.getChildAt(i))
            }
        }
    }

    private fun countVisibleTextViews(root: View): Int {
        if (root.visibility != View.VISIBLE) return 0
        if (root is TextView) return if (!root.text.isNullOrBlank()) 1 else 0
        var total = 0
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                total += countVisibleTextViews(root.getChildAt(i))
            }
        }
        return total
    }

    private fun styleContentAdvisoryCard(ctx: Context, root: View) {
        if (root is TextView && root.visibility == View.VISIBLE &&
            root.text?.toString()?.trim().equals("Content Advisory", ignoreCase = true)
        ) {
            var cur: View? = root
            var best: ViewGroup? = null
            while (cur?.parent is ViewGroup) {
                val p = cur.parent as ViewGroup
                val name = p.javaClass.name
                if (name.endsWith("WatchScreenLayout") ||
                    name.contains("WatchScreenSummary") ||
                    name.contains("WatchScreenAssets") ||
                    name.contains("ScrollView") ||
                    p.id == android.R.id.content
                ) {
                    break
                }
                val tvCount = countVisibleTextViews(p)
                if (name.contains("ContentRating", ignoreCase = true) || tvCount in 2..6) {
                    best = p
                    if (name.contains("ContentRating", ignoreCase = true)) break
                }
                cur = p
            }
            best?.let {
                applyGlowCard(ctx, it, 18f, 12f, 6f, 14f, 10f)
                clearInnerDarkBackgrounds(it)
            }
            return
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                styleContentAdvisoryCard(ctx, root.getChildAt(i))
            }
        }
    }

    // =========================================================
    // 2. Show Page, Episodes, Season Picker & Music Glass
    // =========================================================
    fun attachShowPageGlass(activity: Activity) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        activity.window?.setBackgroundDrawable(ColorDrawable(Color.BLACK))
        content.post { applyShowPageTheme(activity, content) }
        if (wiredRoots.add(content)) {
            var passes = 0
            content.viewTreeObserver.addOnGlobalLayoutListener {
                if (passes < 40) {
                    passes++
                    applyShowPageTheme(activity, content)
                }
            }
        }
    }

    private val SEASON_TEXT_REGEX = Regex("""^(?:Season|Part|Cour|Arc)\s+\d+.*""", RegexOption.IGNORE_CASE)

    private fun applyShowPageTheme(ctx: Context, root: View) {
        if (root is ViewGroup) {
            val name = root.javaClass.name
            if (name.contains("ShowPageSeasonPicker", ignoreCase = true) ||
                name.contains("FeaturedMusicLayout", ignoreCase = true) ||
                name.contains("EpisodeCard", ignoreCase = true)
            ) {
                applyGlowCard(ctx, root, 18f, 12f, 4f, 14f, 10f)
                clearInnerDarkBackgrounds(root)
            } else if (name.contains("RecyclerView", ignoreCase = true)) {
                for (i in 0 until root.childCount) {
                    val item = root.getChildAt(i)
                    if (item.visibility == View.VISIBLE && item is ViewGroup && item.height >= dp(ctx, 72f)) {
                        if (hasImageAndText(item)) {
                            applyGlowCard(ctx, item, 18f, 12f, 4f, 12f, 10f)
                            clearInnerDarkBackgrounds(item)
                        }
                    }
                }
                return
            }
            for (i in 0 until root.childCount) {
                applyShowPageTheme(ctx, root.getChildAt(i))
            }
        } else if (root is TextView && root.visibility == View.VISIBLE) {
            val t = root.text?.toString()?.trim().orEmpty()
            if (SEASON_TEXT_REGEX.matches(t)) {
                val target = (root.parent as? ViewGroup)?.takeIf { it.isClickable } ?: root
                applyGlowPill(ctx, target, 24f)
                target.setPadding(dp(ctx, 14f), dp(ctx, 8f), dp(ctx, 14f), dp(ctx, 8f))
            }
        }
    }

    private fun hasImageAndText(vg: ViewGroup): Boolean {
        var hasImg = false
        var hasTxt = false
        fun scan(v: View) {
            if (hasImg && hasTxt) return
            when (v) {
                is ImageView -> if (v.visibility == View.VISIBLE) hasImg = true
                is TextView -> if (v.visibility == View.VISIBLE && !v.text.isNullOrBlank()) hasTxt = true
                is ViewGroup -> for (i in 0 until v.childCount) scan(v.getChildAt(i))
            }
        }
        scan(vg)
        return hasImg && hasTxt
    }

    // =========================================================
    // 3. Account / Profile Glass Cards & Switches
    // =========================================================
    fun attachProfileGlass(activity: Activity, onOpenNexFusionSettings: () -> Unit) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        activity.window?.setBackgroundDrawable(ColorDrawable(0xFF080808.toInt()))
        content.post {
            val rv = findRecyclerView(content) ?: return@post
            rv.setBackgroundColor(Color.TRANSPARENT)
            rv.clipToPadding = false
            if (rv.paddingBottom < dp(activity, 96f)) {
                rv.setPadding(0, rv.paddingTop, 0, dp(activity, 96f))
            }
            if (wiredRoots.add(rv)) {
                rv.viewTreeObserver.addOnPreDrawListener {
                    for (i in 0 until rv.childCount) {
                        styleProfileRow(activity, rv.getChildAt(i), onOpenNexFusionSettings)
                    }
                    true
                }
            }
            for (i in 0 until rv.childCount) {
                styleProfileRow(activity, rv.getChildAt(i), onOpenNexFusionSettings)
            }
        }
    }

    private fun styleProfileRow(ctx: Context, item: View, onOpenNexFusionSettings: () -> Unit) {
        if (!styledViews.add(item)) return
        val texts = ArrayList<TextView>()
        val switches = ArrayList<CompoundButton>()
        val images = ArrayList<ImageView>()
        collectProfileViews(item, images, texts, switches)
        if (texts.isEmpty()) return

        val firstText = texts[0].text?.toString()?.trim().orEmpty()
        if (firstText.startsWith("Version ") || firstText.contains("Terms") || firstText.contains("Privacy")) {
            return
        }
        val isLargeAvatar = images.any {
            it.visibility == View.VISIBLE && maxOf(it.width, it.layoutParams?.width ?: 0) >= dp(ctx, 44f)
        }
        if (isLargeAvatar && switches.isEmpty()) {
            return
        }
        if (switches.isEmpty() && images.none { it.visibility == View.VISIBLE } && texts.size == 1 && firstText != "Log Out") {
            texts[0].setTextColor(0xFFA8AEB8.toInt())
            texts[0].setTypeface(Typeface.DEFAULT_BOLD)
            texts[0].setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            return
        }

        val r = dpf(ctx, 20f)
        val bg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0x28FFFFFF, 0x14FFFFFF),
        ).apply {
            cornerRadius = r
            setStroke(dp(ctx, 1f).coerceAtLeast(1), 0x33FFFFFF)
        }
        item.background = wrapRipple(bg, r)
        applyRoundOutline(item, r)
        (item.layoutParams as? ViewGroup.MarginLayoutParams)?.let { mlp ->
            val hm = dp(ctx, 14f)
            val vm = dp(ctx, 4.5f)
            mlp.leftMargin = hm
            mlp.rightMargin = hm
            mlp.topMargin = vm
            mlp.bottomMargin = vm
            item.layoutParams = mlp
        }
        item.setPadding(dp(ctx, 16f), dp(ctx, 12f), dp(ctx, 16f), dp(ctx, 12f))
        item.minimumHeight = dp(ctx, 54f)

        for (i in texts.indices) {
            texts[i].setTextColor(if (i == 0) 0xFFF6F7FA.toInt() else 0xFFA4AAB6.toInt())
        }
        for (sw in switches) {
            if (sw is android.widget.Switch) {
                sw.thumbTintList = ColorStateList.valueOf(if (sw.isChecked) BRAND_ORANGE else 0xFFEAECEF.toInt())
                sw.trackTintList = ColorStateList.valueOf(if (sw.isChecked) 0x66F47521 else 0x33FFFFFF)
            }
        }
        if (firstText.contains("App Version", ignoreCase = true) || firstText == "Log Out") {
            item.setOnLongClickListener {
                onOpenNexFusionSettings()
                true
            }
        }
    }

    private fun collectProfileViews(
        v: View,
        images: MutableList<ImageView>,
        texts: MutableList<TextView>,
        switches: MutableList<CompoundButton>,
    ) {
        when (v) {
            is CompoundButton -> switches.add(v)
            is ImageView -> images.add(v)
            is TextView -> texts.add(v)
            is ViewGroup -> {
                for (i in 0 until v.childCount) {
                    collectProfileViews(v.getChildAt(i), images, texts, switches)
                }
            }
        }
    }

    // =========================================================
    // 4. Floating Liquid Glass NavBar & Search
    // =========================================================
    fun attachFloatingNavBar(activity: Activity, root: View) {
        val bar = findViewByClassToken(root, "BottomNavigationBarLayout") ?: return
        if (!styledViews.add(bar)) return
        val r = dpf(activity, 28f)
        val dockBg = GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(0xD814161D.toInt(), 0xE60B0C10.toInt()),
        ).apply {
            cornerRadius = r
            setStroke(dp(activity, 1f).coerceAtLeast(1), 0x38FFFFFF)
        }
        bar.background = dockBg
        applyRoundOutline(bar, r)
        (bar.layoutParams as? ViewGroup.MarginLayoutParams)?.let { mlp ->
            val hm = dp(activity, 12f)
            mlp.leftMargin = hm
            mlp.rightMargin = hm
            mlp.bottomMargin = dp(activity, 10f)
            bar.layoutParams = mlp
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            bar.elevation = dpf(activity, 8f)
        }
    }

    fun hidePromoViews(root: View) {
        if (root is TextView && root.visibility == View.VISIBLE) {
            val t = root.text?.toString()?.trim().orEmpty()
            if (t.equals("Go Premium", ignoreCase = true) ||
                t.contains("Free Trial", ignoreCase = true) ||
                t.equals("Trending Anime in India", ignoreCase = true)
            ) {
                val target = (root.parent as? ViewGroup)?.takeIf { it.childCount <= 3 } ?: root
                target.visibility = View.GONE
            }
        } else if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                hidePromoViews(root.getChildAt(i))
            }
        }
    }

    // =========================================================
    // 5. 18dp Rounded Posters & Dynamic Feed Observer
    // =========================================================
    fun attachMainObservers(
        activity: Activity,
        decor: View,
        enableRoundedPosters: Boolean,
        enableFloatingNavBar: Boolean,
    ) {
        if (!wiredRoots.add(decor)) return
        var lastRunMs = 0L
        val pass = Runnable {
            if (activity.isFinishing || activity.isDestroyed) return@Runnable
            if (enableFloatingNavBar) attachFloatingNavBar(activity, decor)
            if (enableRoundedPosters) styleRoundedPosters(activity, decor)
        }
        decor.viewTreeObserver.addOnGlobalLayoutListener {
            val now = android.os.SystemClock.uptimeMillis()
            if (now - lastRunMs >= 400L) {
                lastRunMs = now
                decor.post(pass)
            }
        }
        decor.post(pass)
    }

    fun styleRoundedPosters(ctx: Context, root: View) {
        if (root is ImageView) {
            val w = maxOf(root.width, root.measuredWidth)
            val h = maxOf(root.height, root.measuredHeight)
            val screenW = ctx.resources.displayMetrics.widthPixels
            if (w in dp(ctx, 72f)..(screenW * 62 / 100) && h >= dp(ctx, 72f)) {
                val cls = root.javaClass.name
                if (!cls.contains("Avatar", ignoreCase = true) && !cls.contains("Player", ignoreCase = true)) {
                    if (styledViews.add(root)) {
                        applyRoundOutline(root, dpf(ctx, 18f))
                    }
                }
            }
        }
        if (root is ViewGroup) {
            val name = root.javaClass.name
            if (name.contains("PlayerViewLayout") || name.contains("PlayerControls")) return
            for (i in 0 until root.childCount) {
                styleRoundedPosters(ctx, root.getChildAt(i))
            }
        }
    }

    // =========================================================
    // 6. Skip Intro / Credits Translucent Glass
    // =========================================================
    fun styleSkipButtons(root: View) {
        if (root is TextView && styledViews.add(root)) {
            val text = root.text?.toString()?.trim()?.lowercase().orEmpty()
            if (text == "skip intro" || text == "skip credits" ||
                text == "skip recap" || text == "skip preview"
            ) {
                val ctx = root.context
                root.background = GradientDrawable().apply {
                    setColor(0x8023252B.toInt())
                    cornerRadius = dpf(ctx, 24f)
                    setStroke(dp(ctx, 1f).coerceAtLeast(1), 0x40FFFFFF)
                }
                root.setTextColor(Color.WHITE)
                applyRoundOutline(root, dpf(ctx, 24f))
            }
        }
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                styleSkipButtons(root.getChildAt(i))
            }
        }
    }

    private fun findViewByClassToken(root: View, token: String): View? {
        if (root.javaClass.name.contains(token, ignoreCase = true)) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findViewByClassToken(root.getChildAt(i), token)?.let { return it }
            }
        }
        return null
    }

    private fun findRecyclerView(root: View): ViewGroup? {
        if (root is ViewGroup && root.javaClass.name.contains("RecyclerView", ignoreCase = true)) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findRecyclerView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    // =========================================================
    // 7. Compose Floating Liquid Glass NavBar (MobileMainActivity)
    // =========================================================
    private const val TAG_COMPOSE_NAVBAR = "nf_cr_compose_floating_navbar"

    fun updateComposeFloatingNavBar(
        activity: Activity,
        selectedTab: Any,
        tabs: List<Any>,
        onTabSelected: Any,
        onProfileLongPress: Any?,
        onHomeLongPress: (() -> Unit)? = null,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        val ctx = activity

        var pill = content.findViewWithTag<LinearLayout>(TAG_COMPOSE_NAVBAR)
        if (pill == null) {
            pill = LinearLayout(ctx).apply {
                tag = TAG_COMPOSE_NAVBAR
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 8f), dp(ctx, 6f), dp(ctx, 8f), dp(ctx, 6f))
                background = GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    intArrayOf(0xCE14161D.toInt(), 0xE6090A0F.toInt()),
                ).apply {
                    cornerRadius = dpf(ctx, 31f)
                    setStroke(dp(ctx, 1f).coerceAtLeast(1), 0x42FFFFFF)
                }
                elevation = dpf(ctx, 12f)
                applyRoundOutline(this, dpf(ctx, 31f))
            }
            val navBottomInset = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                runCatching {
                    activity.window.decorView.rootWindowInsets
                        ?.getInsets(WindowInsets.Type.navigationBars())?.bottom ?: 0
                }.getOrDefault(0)
            } else {
                0
            }
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(ctx, 62f),
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply {
                leftMargin = dp(ctx, 16f)
                rightMargin = dp(ctx, 16f)
                bottomMargin = navBottomInset + dp(ctx, 10f)
            }
            content.addView(pill, lp)
        }

        pill.visibility = View.VISIBLE
        pill.bringToFront()
        pill.removeAllViews()

        val selectedName = selectedTab.toString()
        val invokeTabMethod = runCatching {
            onTabSelected.javaClass.methods.firstOrNull { it.name == "invoke" && it.parameterCount == 1 }
        }.getOrNull()
        val invokeLongPressMethod = onProfileLongPress?.let { cb ->
            runCatching {
                cb.javaClass.methods.firstOrNull { it.name == "invoke" && it.parameterCount == 0 }
            }.getOrNull()
        }

        for (tab in tabs) {
            val isSelected = tab === selectedTab || tab.toString() == selectedName
            val iconRes = runCatching { tab.javaClass.getMethod("getIconRes").invoke(tab) as? Int }.getOrNull() ?: 0
            val labelRes = runCatching { tab.javaClass.getMethod("getLabelRes").invoke(tab) as? Int }.getOrNull() ?: 0
            val route = runCatching { tab.javaClass.getMethod("getRoute").invoke(tab) as? String }.getOrNull().orEmpty()
            val label = if (labelRes != 0) runCatching { ctx.getString(labelRes) }.getOrNull().orEmpty() else tab.toString()

            val item = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isClickable = true
                isFocusable = true
                setPadding(dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f))
                background = if (isSelected) {
                    wrapRipple(
                        GradientDrawable().apply {
                            setColor(0x30F47521)
                            cornerRadius = dpf(ctx, 24f)
                            setStroke(dp(ctx, 1f).coerceAtLeast(1), 0x66F47521)
                        },
                        dpf(ctx, 24f),
                    )
                } else {
                    wrapRipple(ColorDrawable(Color.TRANSPARENT), dpf(ctx, 24f))
                }
                setOnClickListener {
                    runCatching { invokeTabMethod?.invoke(onTabSelected, tab) }
                }
                setOnLongClickListener {
                    when {
                        route.contains("home", ignoreCase = true) && onHomeLongPress != null -> {
                            onHomeLongPress()
                            true
                        }
                        (route.contains("account", ignoreCase = true) || route.contains("profile", ignoreCase = true)) &&
                            invokeLongPressMethod != null -> {
                            runCatching { invokeLongPressMethod.invoke(onProfileLongPress) }
                            true
                        }
                        else -> false
                    }
                }
            }

            if (iconRes != 0) {
                item.addView(ImageView(ctx).apply {
                    runCatching { setImageResource(iconRes) }
                    imageTintList = ColorStateList.valueOf(if (isSelected) BRAND_ORANGE else 0xD8FFFFFF.toInt())
                    layoutParams = LinearLayout.LayoutParams(dp(ctx, 22f), dp(ctx, 22f))
                })
            }
            if (label.isNotEmpty()) {
                item.addView(TextView(ctx).apply {
                    text = label
                    textSize = 10.5f
                    maxLines = 1
                    setSingleLine(true)
                    setTextColor(if (isSelected) BRAND_ORANGE else 0xB8FFFFFF.toInt())
                    setTypeface(null, if (isSelected) Typeface.BOLD else Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    setPadding(0, dp(ctx, 2f), 0, 0)
                })
            }

            pill.addView(
                item,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
            )
        }
    }

    fun hideComposeFloatingNavBar(activity: Activity) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        content.findViewWithTag<View>(TAG_COMPOSE_NAVBAR)?.visibility = View.GONE
    }
}
