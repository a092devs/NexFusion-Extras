package io.github.a092devs.nexfusion.extras.crunchyroll

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import java.util.Collections
import java.util.Locale
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

/**
 * Clean, from-scratch runtime UI & player enhancer for Crunchyroll.
 * Injects Speed, Aspect Ratio, and PiP controls directly into Crunchyroll's native PlayerToolbar
 * so everything hides/shows in sync with native controls without overlapping bars or polling loops.
 */
internal object CrunchyrollUiEnhancer {
    private const val BRAND_ORANGE = 0xFFF47521.toInt()
    private const val PILL_BG = 0x44000000

    private val SPEED_OPTIONS = floatArrayOf(0.25f, 0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 2.5f, 3.0f, 4.0f)
    private val ASPECT_MODES = intArrayOf(0, 3, 0, 3, 4) // FIT, FILL, 100%, STRETCH, ZOOM
    private val ASPECT_LABELS = arrayOf("Fit", "Fill", "100%", "Stretch", "Zoom")

    private val mainHandler = Handler(Looper.getMainLooper())
    private val styledControls = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val hookedPlayerViewClasses = Collections.synchronizedSet(HashSet<String>())
    private val wiredSubViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    fun registerAndWireSubtitleView(subView: View) {
        if (!wiredSubViews.add(subView)) return
        val ctx = subView.context ?: return
        val sp = CrunchyrollPrefs.init(ctx)
        val savedScale = sp.getFloat("sub_scale", 1.0f).coerceIn(0.6f, 2.2f)
        val savedTransY = sp.getFloat("sub_trans_y_dp", 0f)
        subView.scaleX = savedScale
        subView.scaleY = savedScale
        subView.translationY = dpf(ctx, savedTransY)

        var startY = 0f
        var startTransY = 0f
        var startDist = 0f
        var startScale = 1.0f
        var dragging = false
        var pinching = false
        val touchSlop = ViewConfiguration.get(ctx).scaledTouchSlop

        subView.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startY = ev.rawY
                    startTransY = v.translationY
                    dragging = false
                    pinching = false
                    false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (ev.pointerCount >= 2) {
                        val dx = ev.getX(0) - ev.getX(1)
                        val dy = ev.getY(0) - ev.getY(1)
                        startDist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                        startScale = v.scaleX
                        pinching = startDist > 10f
                        true
                    } else false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (pinching && ev.pointerCount >= 2 && startDist > 10f) {
                        val dx = ev.getX(0) - ev.getX(1)
                        val dy = ev.getY(0) - ev.getY(1)
                        val dist = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat()
                        val nextScale = (startScale * (dist / startDist)).coerceIn(0.6f, 2.2f)
                        v.scaleX = nextScale
                        v.scaleY = nextScale
                        true
                    } else if (ev.pointerCount == 1) {
                        val dy = ev.rawY - startY
                        if (!dragging && abs(dy) > touchSlop) dragging = true
                        if (dragging) {
                            v.translationY = (startTransY + dy).coerceIn(-dpf(ctx, 220f), dpf(ctx, 120f))
                            true
                        } else false
                    } else false
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging || pinching) {
                        val density = ctx.resources.displayMetrics.density.coerceAtLeast(1f)
                        sp.edit()
                            .putFloat("sub_scale", v.scaleX)
                            .putFloat("sub_trans_y_dp", v.translationY / density)
                            .apply()
                        dragging = false
                        pinching = false
                        true
                    } else false
                }
                else -> false
            }
        }
    }

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()
    fun dpf(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    fun setupControls(
        activity: Activity,
        controlsLayout: ViewGroup,
        enableGlassPlayer: Boolean,
        enablePip: Boolean,
        enableSpeedAspect: Boolean,
        playerProvider: () -> Any?,
        onPipClick: () -> Unit,
    ) {
        if (!styledControls.add(controlsLayout)) return

        runCatching {
            val aField = controlsLayout.javaClass.getDeclaredField("a").apply { isAccessible = true }
            val bindingJ = aField.get(controlsLayout) ?: return@runCatching
            val jCls = bindingJ.javaClass

            val toolbar = runCatching { jCls.getField("e").get(bindingJ) as? ViewGroup }.getOrNull() ?: return@runCatching
            val targetRow = findToolbarRow(toolbar) ?: toolbar

            if (enableGlassPlayer) {
                // Ported from Crunchyroll-Evolved: hide center overlay controls so video stays unobstructed
                val bindingI = runCatching { jCls.getField("b").get(bindingJ) }.getOrNull()
                if (bindingI != null) {
                    val iCls = bindingI.javaClass
                    val centerContainer = runCatching { iCls.getField("a").get(bindingI) as? View }.getOrNull()
                    val playBtn = runCatching { iCls.getField("b").get(bindingI) as? View }.getOrNull()
                    val rewBtn = runCatching { iCls.getField("c").get(bindingI) as? View }.getOrNull()
                    val ffwdBtn = runCatching { iCls.getField("d").get(bindingI) as? View }.getOrNull()
                    centerContainer?.visibility = View.GONE
                    playBtn?.visibility = View.GONE
                    rewBtn?.visibility = View.GONE
                    ffwdBtn?.visibility = View.GONE
                    centerContainer?.viewTreeObserver?.addOnPreDrawListener {
                        if (centerContainer.visibility != View.GONE) centerContainer.visibility = View.GONE
                        if (playBtn != null && playBtn.visibility != View.GONE) playBtn.visibility = View.GONE
                        if (rewBtn != null && rewBtn.visibility != View.GONE) rewBtn.visibility = View.GONE
                        if (ffwdBtn != null && ffwdBtn.visibility != View.GONE) ffwdBtn.visibility = View.GONE
                        true
                    }
                }

                // Add centered modern Rewind / Play-Pause / Forward overlay + sleek Glass Bottom Control Bar (Lock, Speed, Aspect, Subtitles)
                val timelineView = runCatching { jCls.getField("d").get(bindingJ) as? View }.getOrNull()
                val timelineParent = (timelineView?.parent as? ViewGroup) ?: controlsLayout
                val playBtnProvider: () -> View? = {
                    runCatching {
                        val bI = jCls.getField("b").get(bindingJ)
                        bI?.javaClass?.getField("b")?.get(bI) as? View
                    }.getOrNull()
                }
                val rewBtnProvider: () -> View? = {
                    runCatching {
                        val bI = jCls.getField("b").get(bindingJ)
                        bI?.javaClass?.getField("d")?.get(bI) as? View
                    }.getOrNull()
                }
                val ffwdBtnProvider: () -> View? = {
                    runCatching {
                        val bI = jCls.getField("b").get(bindingJ)
                        bI?.javaClass?.getField("c")?.get(bI) as? View
                    }.getOrNull()
                }
                addCenterPlaybackOverlay(
                    activity = activity,
                    controlsLayout = controlsLayout,
                    toolbarRow = targetRow,
                    timelineView = timelineView,
                    playBtnProvider = playBtnProvider,
                    rewBtnProvider = rewBtnProvider,
                    ffwdBtnProvider = ffwdBtnProvider,
                    playerProvider = playerProvider,
                )
                addGlassBottomBar(activity, timelineParent, timelineView, targetRow, controlsLayout, playerProvider = playerProvider)
                if (enablePip) {
                    addPipButton(activity, targetRow, onPipClick)
                }
                if (enableSpeedAspect) {
                    restoreSavedSpeedAndAspect(activity, controlsLayout, playerProvider)
                }
            } else {
                if (enableSpeedAspect) {
                    addSpeedPill(activity, targetRow, playerProvider)
                    addAspectPill(activity, targetRow, controlsLayout)
                    addSubtitlePill(activity, targetRow)
                    addLockPill(activity, targetRow, controlsLayout)
                    restoreSavedSpeedAndAspect(activity, controlsLayout, playerProvider)
                }
                if (enablePip) {
                    addPipButton(activity, targetRow, onPipClick)
                }
            }
        }
    }

    private fun performSeek(
        btnProvider: () -> View?,
        playerProvider: () -> Any?,
        deltaMs: Long,
    ) {
        val nativeClicked = runCatching { btnProvider()?.performClick() == true }.getOrDefault(false)
        if (nativeClicked) return
        val p = playerProvider() ?: return
        val pos = runCatching { p.javaClass.getMethod("getCurrentPosition").invoke(p) as? Long }.getOrNull()
        if (pos != null) {
            val dur = runCatching { p.javaClass.getMethod("getDuration").invoke(p) as? Long }.getOrNull() ?: -1L
            var target = (pos + deltaMs).coerceAtLeast(0L)
            if (dur > 0L) target = target.coerceAtMost(dur)
            if (runCatching { p.javaClass.getMethod("seekTo", Long::class.javaPrimitiveType).invoke(p, target) }.isSuccess) {
                return
            }
        }
        val methodName = if (deltaMs < 0L) "seekBack" else "seekForward"
        runCatching { p.javaClass.getMethod(methodName).invoke(p) }
    }

    private fun addCenterPlaybackOverlay(
        activity: Activity,
        controlsLayout: ViewGroup,
        toolbarRow: View?,
        timelineView: View?,
        playBtnProvider: () -> View?,
        rewBtnProvider: () -> View?,
        ffwdBtnProvider: () -> View?,
        playerProvider: () -> Any?,
    ) {
        if (controlsLayout.findViewWithTag<View>("nf_cr_center_controls") != null) return
        val row = LinearLayout(activity).apply {
            tag = "nf_cr_center_controls"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }

        val seekSize = dp(activity, 50f)
        val seekPad = dp(activity, 11f)
        fun makeSeekBtn(desc: String, bmp: Bitmap, onClick: () -> Unit): ImageView {
            return ImageView(activity).apply {
                contentDescription = desc
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(seekPad, seekPad, seekPad, seekPad)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0x66121318.toInt())
                    setStroke(dp(activity, 1f), 0x33FFFFFF.toInt())
                }
                setImageBitmap(bmp)
                setOnClickListener { onClick() }
                layoutParams = LinearLayout.LayoutParams(seekSize, seekSize)
            }
        }

        row.addView(makeSeekBtn("Rewind 10s", createPipRewindBitmap(activity)) {
            performSeek(rewBtnProvider, playerProvider, -10_000L)
        })

        var assumedPlaying = playerProvider()?.let { p ->
            runCatching { p.javaClass.getMethod("isPlaying").invoke(p) as? Boolean }.getOrNull()
        } ?: true
        val ppSize = dp(activity, 62f)
        val ppPad = dp(activity, 15f)
        val ppBtn = ImageView(activity).apply {
            contentDescription = "Play / Pause"
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(ppPad, ppPad, ppPad, ppPad)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(BRAND_ORANGE)
                setStroke(dp(activity, 1.5f), 0x44FFFFFF.toInt())
            }
            setImageBitmap(createPipPlayPauseBitmap(activity, assumedPlaying))
            layoutParams = LinearLayout.LayoutParams(ppSize, ppSize).apply {
                marginStart = dp(activity, 26f)
                marginEnd = dp(activity, 26f)
            }
            setOnClickListener {
                val nativeClicked = runCatching { playBtnProvider()?.performClick() == true }.getOrDefault(false)
                val p = playerProvider()
                if (!nativeClicked && p != null) {
                    runCatching {
                        val playing = p.javaClass.getMethod("isPlaying").invoke(p) as? Boolean ?: assumedPlaying
                        p.javaClass.getMethod("setPlayWhenReady", Boolean::class.javaPrimitiveType).invoke(p, !playing)
                        assumedPlaying = !playing
                    }
                } else {
                    assumedPlaying = p?.let {
                        runCatching { it.javaClass.getMethod("isPlaying").invoke(it) as? Boolean }.getOrNull()
                    } ?: !assumedPlaying
                }
                setImageBitmap(createPipPlayPauseBitmap(activity, assumedPlaying))
            }
        }
        row.addView(ppBtn)

        row.addView(makeSeekBtn("Forward 10s", createPipForwardBitmap(activity)) {
            performSeek(ffwdBtnProvider, playerProvider, 10_000L)
        })

        val pkg = activity.packageName
        val toolbarById = controlsLayout.resources.getIdentifier("player_toolbar", "id", pkg)
            .takeIf { it != 0 }?.let { controlsLayout.findViewById<View>(it) } ?: toolbarRow
        val timelineById = controlsLayout.resources.getIdentifier("timeline", "id", pkg)
            .takeIf { it != 0 }?.let { controlsLayout.findViewById<View>(it) } ?: timelineView
        val syncCenterVisibility = {
            val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity.isInPictureInPictureMode
            val toolbarVis = toolbarById != null && toolbarById.visibility == View.VISIBLE && toolbarById.alpha > 0.05f
            val timelineVis = timelineById != null && timelineById.visibility == View.VISIBLE && timelineById.alpha > 0.05f
            val shouldShow = !inPip && (toolbarVis || timelineVis)
            val targetVis = if (shouldShow) View.VISIBLE else View.GONE
            if (row.visibility != targetVis) row.visibility = targetVis
            val refAlpha = when {
                toolbarVis -> toolbarById!!.alpha
                timelineVis -> timelineById!!.alpha
                else -> 0f
            }
            val targetAlpha = if (shouldShow) refAlpha else 0f
            if (row.alpha != targetAlpha) row.alpha = targetAlpha
            if (shouldShow) {
                val realPlaying = playerProvider()?.let { p ->
                    runCatching { p.javaClass.getMethod("isPlaying").invoke(p) as? Boolean }.getOrNull()
                }
                if (realPlaying != null && realPlaying != assumedPlaying) {
                    assumedPlaying = realPlaying
                    ppBtn.setImageBitmap(createPipPlayPauseBitmap(activity, assumedPlaying))
                }
            }
        }
        syncCenterVisibility()
        controlsLayout.viewTreeObserver.addOnPreDrawListener {
            syncCenterVisibility()
            true
        }

        if (controlsLayout is android.widget.RelativeLayout) {
            val rlp = android.widget.RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                addRule(android.widget.RelativeLayout.CENTER_IN_PARENT)
            }
            controlsLayout.addView(row, rlp)
            return
        }
        if (controlsLayout.javaClass.name.contains("ConstraintLayout")) {
            val added = runCatching {
                val clpCls = controlsLayout.javaClass.classLoader.loadClass("androidx.constraintlayout.widget.ConstraintLayout\$LayoutParams")
                val ctor = clpCls.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                val clp = ctor.newInstance(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT) as ViewGroup.MarginLayoutParams
                clpCls.getField("topToTop").setInt(clp, 0)
                clpCls.getField("bottomToBottom").setInt(clp, 0)
                clpCls.getField("startToStart").setInt(clp, 0)
                clpCls.getField("endToEnd").setInt(clp, 0)
                controlsLayout.addView(row, clp)
                true
            }.getOrDefault(false)
            if (added) return
        }
        controlsLayout.addView(
            row,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            ),
        )
    }

    private fun addGlassBottomBar(
        activity: Activity,
        container: ViewGroup,
        timelineView: View?,
        toolbarRow: View?,
        controlsLayout: ViewGroup,
        playerProvider: () -> Any?,
    ) {
        if (container.findViewWithTag<View>("nf_cr_glass_bottom_bar") != null) return
        val bar = LinearLayout(activity).apply {
            tag = "nf_cr_glass_bottom_bar"
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(activity, 10f), dp(activity, 4f), dp(activity, 10f), dp(activity, 6f))
        }

        fun makeIconBtn(desc: String, bmp: Bitmap, onClick: (ImageView) -> Unit): ImageView {
            val size = dp(activity, 38f)
            val pad = dp(activity, 7f)
            return ImageView(activity).apply {
                contentDescription = desc
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(pad, pad, pad, pad)
                setImageBitmap(bmp)
                setOnClickListener { onClick(this) }
                layoutParams = LinearLayout.LayoutParams(0, size, 1f)
            }
        }

        // 1. Lock
        bar.addView(makeIconBtn("Lock", createLockBitmap(activity)) {
            lockScreenWithUnlockPill(activity, controlsLayout)
        })
        // 2. Speedometer
        val speedBtn = makeIconBtn("Playback Speed", createSpeedBitmap(activity)) { btn ->
            val dummy = TextView(activity)
            showSpeedDialog(activity, dummy, playerProvider)
        }
        bar.addView(speedBtn)
        // 3. Aspect Ratio (dynamic icon per mode)
        val initialAspectIdx = CrunchyrollPrefs.init(activity).getInt("ui_aspect_idx", 0).coerceIn(0, ASPECT_MODES.lastIndex)
        bar.addView(makeIconBtn("Aspect Ratio", createAspectBitmap(activity, initialAspectIdx)) { btn ->
            val cur = CrunchyrollPrefs.init(activity).getInt("ui_aspect_idx", 0)
            val next = (cur + 1) % ASPECT_MODES.size
            CrunchyrollPrefs.init(activity).edit().putInt("ui_aspect_idx", next).apply()
            btn.setImageBitmap(createAspectBitmap(activity, next))
            applyAspectResizeMode(activity, controlsLayout, ASPECT_MODES[next])
            showOrUpdateHud(activity, null, "Aspect: ${ASPECT_LABELS[next]}")?.let { hud ->
                mainHandler.postDelayed({ hud.visibility = View.GONE }, 900L)
            }
        })
        // 4. Subtitles
        bar.addView(makeIconBtn("Subtitles", createSubBitmap(activity)) {
            showSubtitleDialog(activity)
        })

        val pkg = activity.packageName
        val toolbarById = controlsLayout.resources.getIdentifier("player_toolbar", "id", pkg)
            .takeIf { it != 0 }?.let { controlsLayout.findViewById<View>(it) } ?: toolbarRow
        val timelineById = controlsLayout.resources.getIdentifier("timeline", "id", pkg)
            .takeIf { it != 0 }?.let { controlsLayout.findViewById<View>(it) } ?: timelineView
        val syncVisibility = {
            val inPip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activity.isInPictureInPictureMode
            val toolbarVis = toolbarById != null && toolbarById.visibility == View.VISIBLE && toolbarById.alpha > 0.05f
            val timelineVis = timelineById != null && timelineById.visibility == View.VISIBLE && timelineById.alpha > 0.05f
            val shouldShow = !inPip && (toolbarVis || timelineVis)
            val targetVis = if (shouldShow) View.VISIBLE else View.GONE
            if (bar.visibility != targetVis) bar.visibility = targetVis
            val refAlpha = when {
                toolbarVis -> toolbarById!!.alpha
                timelineVis -> timelineById!!.alpha
                else -> 0f
            }
            val targetAlpha = if (shouldShow) refAlpha else 0f
            if (bar.alpha != targetAlpha) bar.alpha = targetAlpha
        }
        syncVisibility()
        container.viewTreeObserver.addOnPreDrawListener {
            syncVisibility()
            true
        }

        if (container is android.widget.RelativeLayout) {
            bar.id = View.generateViewId()
            val rlp = android.widget.RelativeLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                addRule(android.widget.RelativeLayout.ALIGN_PARENT_BOTTOM)
                bottomMargin = dp(activity, 8f)
                marginStart = dp(activity, 12f)
                marginEnd = dp(activity, 12f)
            }
            container.addView(bar, rlp)
            if (timelineView != null && timelineView.parent === container) {
                val tLp = timelineView.layoutParams as? android.widget.RelativeLayout.LayoutParams
                if (tLp != null) {
                    tLp.removeRule(android.widget.RelativeLayout.ALIGN_PARENT_BOTTOM)
                    tLp.addRule(android.widget.RelativeLayout.ABOVE, bar.id)
                    tLp.bottomMargin = dp(activity, 2f)
                    timelineView.layoutParams = tLp
                }
            }
            return
        }

        if (container.javaClass.name.contains("ConstraintLayout")) {
            val added = runCatching {
                val clpCls = container.javaClass.classLoader.loadClass("androidx.constraintlayout.widget.ConstraintLayout\$LayoutParams")
                val ctor = clpCls.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
                val clp = ctor.newInstance(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT) as ViewGroup.MarginLayoutParams
                clpCls.getField("bottomToBottom").setInt(clp, 0)
                clpCls.getField("startToStart").setInt(clp, 0)
                clpCls.getField("endToEnd").setInt(clp, 0)
                clp.bottomMargin = dp(activity, 6f)
                bar.id = View.generateViewId()
                container.addView(bar, clp)
                if (timelineView != null && timelineView.parent === container && clpCls.isInstance(timelineView.layoutParams)) {
                    val tLp = timelineView.layoutParams as ViewGroup.MarginLayoutParams
                    clpCls.getField("bottomToBottom").setInt(tLp, -1)
                    clpCls.getField("bottomToTop").setInt(tLp, bar.id)
                    tLp.bottomMargin = dp(activity, 2f)
                    timelineView.layoutParams = tLp
                }
                true
            }.getOrDefault(false)
            if (added) return
        }

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ).apply {
            bottomMargin = dp(activity, 6f)
        }
        container.addView(bar, lp)
    }

    private fun createLockBitmap(ctx: Context): Bitmap {
        val s = dp(ctx, 24f).coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dpf(ctx, 1.7f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        c.drawArc(RectF(s * 0.31f, s * 0.14f, s * 0.69f, s * 0.50f), 180f, 180f, false, stroke)
        c.drawRoundRect(RectF(s * 0.21f, s * 0.42f, s * 0.79f, s * 0.86f), dpf(ctx, 3.5f), dpf(ctx, 3.5f), stroke)
        c.drawCircle(s * 0.50f, s * 0.64f, s * 0.065f, fill)
        return bmp
    }

    private fun createSpeedBitmap(ctx: Context): Bitmap {
        val s = dp(ctx, 24f).coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dpf(ctx, 1.7f)
            strokeCap = Paint.Cap.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        // Gauge arc (220 deg sweep like Material Speedometer)
        c.drawArc(RectF(s * 0.14f, s * 0.20f, s * 0.86f, s * 0.92f), 160f, 220f, false, stroke)
        // Small tick marks at top-left, top, top-right
        c.drawLine(s * 0.26f, s * 0.36f, s * 0.31f, s * 0.41f, stroke)
        c.drawLine(s * 0.50f, s * 0.23f, s * 0.50f, s * 0.30f, stroke)
        c.drawLine(s * 0.74f, s * 0.36f, s * 0.69f, s * 0.41f, stroke)
        // Needle + hub
        c.drawLine(s * 0.50f, s * 0.64f, s * 0.67f, s * 0.42f, stroke)
        c.drawCircle(s * 0.50f, s * 0.64f, s * 0.075f, fill)
        return bmp
    }

    private fun createAspectBitmap(ctx: Context, modeIdx: Int = 0): Bitmap {
        val s = dp(ctx, 22f).coerceAtLeast(22)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dpf(ctx, 1.7f)
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val r = dpf(ctx, 2.5f)
        when (modeIdx % ASPECT_MODES.size) {
            1 -> { // Fill: screen frame + outward diagonal arrows
                c.drawRoundRect(RectF(s * 0.14f, s * 0.22f, s * 0.86f, s * 0.78f), r, r, p)
                c.drawLine(s * 0.42f, s * 0.44f, s * 0.26f, s * 0.32f, p)
                c.drawLine(s * 0.26f, s * 0.32f, s * 0.36f, s * 0.32f, p)
                c.drawLine(s * 0.26f, s * 0.32f, s * 0.26f, s * 0.42f, p)
                c.drawLine(s * 0.58f, s * 0.56f, s * 0.74f, s * 0.68f, p)
                c.drawLine(s * 0.74f, s * 0.68f, s * 0.64f, s * 0.68f, p)
                c.drawLine(s * 0.74f, s * 0.68f, s * 0.74f, s * 0.58f, p)
            }
            2 -> { // 100%: screen frame + centered inner box
                c.drawRoundRect(RectF(s * 0.14f, s * 0.22f, s * 0.86f, s * 0.78f), r, r, p)
                c.drawRoundRect(RectF(s * 0.34f, s * 0.38f, s * 0.66f, s * 0.62f), dpf(ctx, 1.2f), dpf(ctx, 1.2f), p)
            }
            3 -> { // Stretch: screen frame + horizontal outward arrows
                c.drawRoundRect(RectF(s * 0.14f, s * 0.22f, s * 0.86f, s * 0.78f), r, r, p)
                c.drawLine(s * 0.26f, s * 0.50f, s * 0.74f, s * 0.50f, p)
                c.drawLine(s * 0.26f, s * 0.50f, s * 0.35f, s * 0.41f, p)
                c.drawLine(s * 0.26f, s * 0.50f, s * 0.35f, s * 0.59f, p)
                c.drawLine(s * 0.74f, s * 0.50f, s * 0.65f, s * 0.41f, p)
                c.drawLine(s * 0.74f, s * 0.50f, s * 0.65f, s * 0.59f, p)
            }
            4 -> { // Zoom: open corner brackets + outward corner expansion
                val l = s * 0.14f; val t = s * 0.22f; val ri = s * 0.86f; val b = s * 0.78f; val k = s * 0.18f
                c.drawLine(l, t + k, l, t, p); c.drawLine(l, t, l + k, t, p)
                c.drawLine(ri - k, t, ri, t, p); c.drawLine(ri, t, ri, t + k, p)
                c.drawLine(l, b - k, l, b, p); c.drawLine(l, b, l + k, b, p)
                c.drawLine(ri - k, b, ri, b, p); c.drawLine(ri, b, ri, b - k, p)
                c.drawRoundRect(RectF(s * 0.30f, s * 0.36f, s * 0.70f, s * 0.64f), dpf(ctx, 1.5f), dpf(ctx, 1.5f), p)
            }
            else -> { // Fit (0): screen frame + inward-pointing fit arrows
                c.drawRoundRect(RectF(s * 0.14f, s * 0.22f, s * 0.86f, s * 0.78f), r, r, p)
                c.drawLine(s * 0.26f, s * 0.32f, s * 0.42f, s * 0.44f, p)
                c.drawLine(s * 0.42f, s * 0.44f, s * 0.32f, s * 0.44f, p)
                c.drawLine(s * 0.42f, s * 0.44f, s * 0.42f, s * 0.34f, p)
                c.drawLine(s * 0.74f, s * 0.68f, s * 0.58f, s * 0.56f, p)
                c.drawLine(s * 0.58f, s * 0.56f, s * 0.68f, s * 0.56f, p)
                c.drawLine(s * 0.58f, s * 0.56f, s * 0.58f, s * 0.66f, p)
            }
        }
        return bmp
    }

    private fun createSubBitmap(ctx: Context): Bitmap {
        val s = dp(ctx, 24f).coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dpf(ctx, 1.7f)
            strokeJoin = Paint.Join.ROUND
        }
        c.drawRoundRect(RectF(s * 0.12f, s * 0.22f, s * 0.88f, s * 0.78f), dpf(ctx, 3.5f), dpf(ctx, 3.5f), p)
        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            textSize = s * 0.34f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val fm = tp.fontMetrics
        val ty = s / 2f - (fm.ascent + fm.descent) / 2f
        c.drawText("CC", s / 2f, ty, tp)
        return bmp
    }

    private fun makePillBg(ctx: Context): GradientDrawable = GradientDrawable().apply {
        setColor(PILL_BG)
        cornerRadius = dpf(ctx, 14f)
    }

    private fun addSpeedPill(
        activity: Activity,
        row: ViewGroup,
        playerProvider: () -> Any?,
    ) {
        if (row.findViewWithTag<View>("nf_cr_speed_pill") != null) return
        val saved = CrunchyrollPrefs.init(activity).getFloat("ui_playback_speed", 1.0f)
        val pill = TextView(activity).apply {
            tag = "nf_cr_speed_pill"
            text = formatSpeed(saved)
            textSize = 11.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = makePillBg(activity)
            clipToOutline = true
            setPadding(dp(activity, 9f), dp(activity, 5f), dp(activity, 9f), dp(activity, 5f))
            setOnClickListener {
                showSpeedDialog(activity, this, playerProvider)
            }
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginEnd = dp(activity, 6f)
        }
        val idx = (row.childCount - 1).coerceAtLeast(0)
        row.addView(pill, idx, lp)
    }

    private fun addAspectPill(
        activity: Activity,
        row: ViewGroup,
        anchor: View,
    ) {
        if (row.findViewWithTag<View>("nf_cr_aspect_pill") != null) return
        val savedIdx = CrunchyrollPrefs.init(activity).getInt("ui_aspect_idx", 0).coerceIn(0, ASPECT_MODES.lastIndex)
        val pill = TextView(activity).apply {
            tag = "nf_cr_aspect_pill"
            text = ASPECT_LABELS[savedIdx]
            textSize = 11.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = makePillBg(activity)
            clipToOutline = true
            setPadding(dp(activity, 9f), dp(activity, 5f), dp(activity, 9f), dp(activity, 5f))
            setOnClickListener {
                val cur = CrunchyrollPrefs.init(activity).getInt("ui_aspect_idx", 0)
                val next = (cur + 1) % ASPECT_MODES.size
                CrunchyrollPrefs.init(activity).edit().putInt("ui_aspect_idx", next).apply()
                text = ASPECT_LABELS[next]
                applyAspectResizeMode(activity, anchor, ASPECT_MODES[next])
            }
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginEnd = dp(activity, 6f)
        }
        val idx = (row.childCount - 1).coerceAtLeast(0)
        row.addView(pill, idx, lp)
    }

    private fun addSubtitlePill(activity: Activity, row: ViewGroup) {
        if (row.findViewWithTag<View>("nf_cr_sub_pill") != null) return
        val pill = TextView(activity).apply {
            tag = "nf_cr_sub_pill"
            text = "Sub"
            textSize = 11.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = makePillBg(activity)
            clipToOutline = true
            setPadding(dp(activity, 9f), dp(activity, 5f), dp(activity, 9f), dp(activity, 5f))
            setOnClickListener { showSubtitleDialog(activity) }
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginEnd = dp(activity, 6f)
        }
        val idx = (row.childCount - 1).coerceAtLeast(0)
        row.addView(pill, idx, lp)
    }

    private fun addLockPill(activity: Activity, row: ViewGroup, controlsLayout: ViewGroup) {
        if (row.findViewWithTag<View>("nf_cr_lock_pill") != null) return
        val pill = TextView(activity).apply {
            tag = "nf_cr_lock_pill"
            text = "Lock"
            textSize = 11.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = makePillBg(activity)
            clipToOutline = true
            setPadding(dp(activity, 9f), dp(activity, 5f), dp(activity, 9f), dp(activity, 5f))
            setOnClickListener { lockScreenWithUnlockPill(activity, controlsLayout) }
        }
        val lp = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginEnd = dp(activity, 6f)
        }
        val idx = (row.childCount - 1).coerceAtLeast(0)
        row.addView(pill, idx, lp)
    }

    private fun lockScreenWithUnlockPill(activity: Activity, controlsLayout: ViewGroup) {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) as? FrameLayout ?: return
        if (content.findViewWithTag<View>("nf_cr_unlock_overlay") != null) return

        val prevOrient = activity.requestedOrientation
        activity.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LOCKED
        controlsLayout.visibility = View.INVISIBLE

        val blocker = FrameLayout(activity).apply {
            tag = "nf_cr_unlock_overlay"
            isClickable = true
            isFocusable = true
        }
        val unlockPill = TextView(activity).apply {
            text = "Screen Locked • Tap to Unlock"
            textSize = 12.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(0xCC181A20.toInt())
                cornerRadius = dpf(activity, 20f)
                setStroke(dp(activity, 1f).coerceAtLeast(1), BRAND_ORANGE)
            }
            setPadding(dp(activity, 16f), dp(activity, 9f), dp(activity, 16f), dp(activity, 9f))
            setOnClickListener {
                content.removeView(blocker)
                controlsLayout.visibility = View.VISIBLE
                activity.requestedOrientation = prevOrient
            }
        }
        blocker.addView(
            unlockPill,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL,
            ).apply { bottomMargin = dp(activity, 28f) },
        )
        content.addView(
            blocker,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    private fun showSubtitleDialog(activity: Activity) {
        val ctx: Context = activity
        val sp = CrunchyrollPrefs.init(ctx)
        var scale = sp.getFloat("ui_sub_scale", 1.0f).coerceIn(0.7f, 1.6f)
        var liftDp = sp.getFloat("ui_sub_lift_dp", 0f).coerceIn(0f, 64f)

        val panel = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(Color.rgb(18, 18, 22))
                cornerRadius = dpf(ctx, 18f)
            }
            setPadding(dp(ctx, 18f), dp(ctx, 16f), dp(ctx, 18f), dp(ctx, 16f))
        }
        panel.addView(TextView(ctx).apply {
            text = "Subtitle Style"
            textSize = 16.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            setPadding(0, 0, 0, dp(ctx, 10f))
        })

        val scaleLabel = TextView(ctx).apply {
            text = "Scale: ${String.format(Locale.US, "%.2fx", scale)}"
            textSize = 13f
            setTextColor(Color.WHITE)
        }
        panel.addView(scaleLabel)
        panel.addView(SeekBar(ctx).apply {
            max = 90
            progress = ((scale - 0.7f) * 100f).toInt().coerceIn(0, 90)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    scale = 0.7f + (p / 100f)
                    scaleLabel.text = "Scale: ${String.format(Locale.US, "%.2fx", scale)}"
                    sp.edit().putFloat("ui_sub_scale", scale).apply()
                    applySubtitlesTransform(activity, scale, liftDp)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        val liftLabel = TextView(ctx).apply {
            text = "Bottom Lift: ${liftDp.toInt()}dp"
            textSize = 13f
            setTextColor(Color.WHITE)
            setPadding(0, dp(ctx, 10f), 0, 0)
        }
        panel.addView(liftLabel)
        panel.addView(SeekBar(ctx).apply {
            max = 64
            progress = liftDp.toInt().coerceIn(0, 64)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    liftDp = p.toFloat()
                    liftLabel.text = "Bottom Lift: ${p}dp"
                    sp.edit().putFloat("ui_sub_lift_dp", liftDp).apply()
                    applySubtitlesTransform(activity, scale, liftDp)
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })

        val dlg = AlertDialog.Builder(activity).setView(panel).create()
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dlg.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dlg.window, ctx)
    }

    private fun applySubtitlesTransform(activity: Activity, scale: Float, liftDp: Float) {
        val decor = activity.window?.decorView ?: return
        findSubtitlesView(decor)?.let { sub ->
            sub.scaleX = scale
            sub.scaleY = scale
            sub.translationY = -dpf(activity, liftDp)
        }
    }

    private fun findSubtitlesView(v: View?): View? {
        if (v == null) return null
        if (v.javaClass.name.contains("SubtitlesView", ignoreCase = true) ||
            v.javaClass.name.contains("SubtitleView", ignoreCase = true)
        ) {
            return v
        }
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                findSubtitlesView(v.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun addPipButton(
        activity: Activity,
        row: ViewGroup,
        onPipClick: () -> Unit,
    ) {
        if (row.findViewWithTag<View>("nf_cr_pip_btn") != null) return
        val size = dp(activity, 34f)
        val pad = dp(activity, 7f)
        val btn = ImageView(activity).apply {
            tag = "nf_cr_pip_btn"
            contentDescription = "Picture-in-Picture"
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(pad, pad, pad, pad)
            setImageBitmap(createPipToolbarBitmap(activity))
            background = makePillBg(activity)
            clipToOutline = true
            setOnClickListener { onPipClick() }
        }
        val lp = LinearLayout.LayoutParams(size, size).apply {
            gravity = Gravity.CENTER_VERTICAL
            marginEnd = dp(activity, 6f)
        }
        val idx = (row.childCount - 1).coerceAtLeast(0)
        row.addView(btn, idx, lp)
    }

    private fun showSpeedDialog(activity: Activity, pill: TextView, playerProvider: () -> Any?) {
        val ctx: Context = activity
        val palette = DialogLayoutHelper.appNativePalette(
            context = ctx,
            bgLight = Color.rgb(18, 18, 20),
            bgDark = Color.rgb(12, 13, 16),
            cardLight = Color.rgb(28, 29, 34),
            cardDark = Color.rgb(24, 25, 30),
            headerLight = Color.rgb(24, 24, 28),
            headerDark = Color.rgb(20, 21, 25),
            textPriLight = Color.WHITE,
            textPriDark = Color.WHITE,
            textSecLight = Color.rgb(176, 178, 184),
            textSecDark = Color.rgb(176, 178, 184),
            accentLight = BRAND_ORANGE,
            accentDark = BRAND_ORANGE,
            dividerLight = Color.argb(40, 255, 255, 255),
            dividerDark = Color.argb(40, 255, 255, 255),
        )
        val labels = SPEED_OPTIONS.map { formatSpeed(it) }.toTypedArray()
        lateinit var dlg: AlertDialog
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(palette.bgColor)
                cornerRadius = dpf(ctx, 18f)
            }
            setPadding(dp(ctx, 16f), dp(ctx, 14f), dp(ctx, 16f), dp(ctx, 14f))
        }
        list.addView(TextView(ctx).apply {
            text = "Playback Speed"
            textSize = 16f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(ctx, 4f), 0, 0, dp(ctx, 8f))
        })
        val current = CrunchyrollPrefs.init(ctx).getFloat("ui_playback_speed", 1.0f)
        SPEED_OPTIONS.forEachIndexed { idx, spd ->
            val selected = abs(spd - current) < 0.01f
            list.addView(TextView(ctx).apply {
                text = labels[idx]
                textSize = 14.5f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(if (selected) BRAND_ORANGE else Color.WHITE)
                setPadding(dp(ctx, 12f), dp(ctx, 10f), dp(ctx, 12f), dp(ctx, 10f))
                setOnClickListener {
                    CrunchyrollPrefs.init(ctx).edit().putFloat("ui_playback_speed", spd).apply()
                    pill.text = labels[idx]
                    applyPlaybackSpeed(playerProvider(), spd)
                    dlg.dismiss()
                }
            })
        }
        dlg = AlertDialog.Builder(activity).setView(list).create()
        dlg.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dlg.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dlg.window, ctx)
    }

    private fun restoreSavedSpeedAndAspect(activity: Activity, anchor: View, playerProvider: () -> Any?) {
        val sp = CrunchyrollPrefs.init(activity)
        val savedSpeed = sp.getFloat("ui_playback_speed", 1.0f)
        val savedAspect = sp.getInt("ui_aspect_idx", 0).coerceIn(0, ASPECT_MODES.lastIndex)
        val savedSubScale = sp.getFloat("ui_sub_scale", 1.0f)
        val savedSubLift = sp.getFloat("ui_sub_lift_dp", 0f)
        mainHandler.postDelayed({
            if (!activity.isFinishing && !activity.isDestroyed) {
                if (abs(savedSpeed - 1.0f) > 0.01f) applyPlaybackSpeed(playerProvider(), savedSpeed)
                if (savedAspect != 0) applyAspectResizeMode(activity, anchor, ASPECT_MODES[savedAspect])
                if (abs(savedSubScale - 1.0f) > 0.01f || savedSubLift > 0f) {
                    applySubtitlesTransform(activity, savedSubScale, savedSubLift)
                }
            }
        }, 450L)
    }

    fun applyPlaybackSpeed(player: Any?, speed: Float) {
        if (player == null) return
        runCatching {
            player.javaClass.getMethod("setPlaybackSpeed", Float::class.javaPrimitiveType).invoke(player, speed)
        }
    }

    private fun applyAspectResizeMode(activity: Activity, anchor: View, resizeMode: Int) {
        val frame = findAspectRatioFrame(activity.window?.decorView ?: anchor) ?: return
        runCatching {
            frame.javaClass.getMethod("setResizeMode", Int::class.javaPrimitiveType).invoke(frame, resizeMode)
        }
    }

    private fun findAspectRatioFrame(v: View?): View? {
        if (v == null) return null
        if (v.javaClass.name.endsWith("AspectRatioFrameLayout")) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                findAspectRatioFrame(v.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    fun hookPlayerGestures(
        activity: Activity,
        playerView: View,
        playerProvider: () -> Any?,
    ) {
        val cls = playerView.javaClass
        if (!hookedPlayerViewClasses.add(cls.name)) return

        val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop.toFloat()
        var downX = 0f
        var downY = 0f
        var startY = 0f
        var mode = 0 // 0=none, 1=brightness, 2=volume, 3=boost2x
        var startBrightness = 0.5f
        var startVol = 0
        var maxVol = 15
        var hudView: TextView? = null

        val boostRunnable = Runnable {
            mode = 3
            applyPlaybackSpeed(playerProvider(), 2.0f)
            hudView = showOrUpdateHud(activity, hudView, "2.0x Speed")
        }

        val doubleTapDetector = GestureDetector(
            activity,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDoubleTap(e: MotionEvent): Boolean {
                    val p = playerProvider() ?: return false
                    val pvWidth = activity.window?.decorView?.width?.takeIf { it > 0 } ?: return false
                    val third = pvWidth / 3f
                    when {
                        e.rawX < third -> {
                            seekPlayerRelative(p, -10_000L)
                            hudView = showOrUpdateHud(activity, hudView, "-10s")
                        }
                        e.rawX > third * 2f -> {
                            seekPlayerRelative(p, 10_000L)
                            hudView = showOrUpdateHud(activity, hudView, "+10s")
                        }
                        else -> {
                            val playing = runCatching { p.javaClass.getMethod("isPlaying").invoke(p) as? Boolean }.getOrNull() ?: false
                            runCatching {
                                if (playing) p.javaClass.getMethod("pause").invoke(p)
                                else p.javaClass.getMethod("play").invoke(p)
                            }
                            hudView = showOrUpdateHud(activity, hudView, if (playing) "Paused" else "Playing")
                        }
                    }
                    hudView?.let { h -> mainHandler.postDelayed({ h.visibility = View.GONE }, 700L) }
                    return true
                }
            },
        )

        runCatching {
            XposedBridge.hookAllMethods(
                cls,
                "onTouchEvent",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val v = param.thisObject as? View ?: return
                        val ev = param.args.firstOrNull() as? MotionEvent ?: return
                        val act = v.context as? Activity ?: activity
                        if (doubleTapDetector.onTouchEvent(ev)) {
                            mainHandler.removeCallbacks(boostRunnable)
                            param.result = true
                            return
                        }
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                downX = ev.x
                                downY = ev.y
                                startY = ev.y
                                mode = 0
                                val am = act.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                maxVol = am?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
                                startVol = am?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 0
                                val lp = act.window?.attributes
                                startBrightness = if (lp != null && lp.screenBrightness >= 0f) lp.screenBrightness else 0.5f
                                mainHandler.postDelayed(boostRunnable, 500L)
                            }
                            MotionEvent.ACTION_MOVE -> {
                                val dx = abs(ev.x - downX)
                                val dy = abs(ev.y - downY)
                                if (mode == 0 && (dx > touchSlop || dy > touchSlop)) {
                                    mainHandler.removeCallbacks(boostRunnable)
                                    if (dy > dx * 1.4f && v.width > 0) {
                                        val third = v.width / 3f
                                        mode = when {
                                            downX < third -> 1
                                            downX > third * 2f -> 2
                                            else -> 0
                                        }
                                    }
                                }
                                if (mode == 1 && v.height > 0) {
                                    val delta = (startY - ev.y) / (v.height * 0.65f)
                                    val nextB = (startBrightness + delta).coerceIn(0.02f, 1.0f)
                                    act.window?.let { w ->
                                        val lp = w.attributes
                                        lp.screenBrightness = nextB
                                        w.attributes = lp
                                    }
                                    hudView = showOrUpdateHud(act, hudView, "Brightness ${(nextB * 100).toInt()}%")
                                    param.result = true
                                } else if (mode == 2 && v.height > 0) {
                                    val delta = (startY - ev.y) / (v.height * 0.65f)
                                    val nextV = (startVol + (delta * maxVol)).toInt().coerceIn(0, maxVol)
                                    val am = act.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                    am?.setStreamVolume(AudioManager.STREAM_MUSIC, nextV, 0)
                                    val pct = ((nextV.toFloat() / maxVol) * 100).toInt()
                                    hudView = showOrUpdateHud(act, hudView, "Volume $pct%")
                                    param.result = true
                                }
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                mainHandler.removeCallbacks(boostRunnable)
                                if (mode == 3) {
                                    val saved = CrunchyrollPrefs.init(act).getFloat("ui_playback_speed", 1.0f)
                                    applyPlaybackSpeed(playerProvider(), saved)
                                }
                                if (mode != 0) {
                                    val h = hudView
                                    if (h != null) mainHandler.postDelayed({ h.visibility = View.GONE }, 700L)
                                    if (mode == 1 || mode == 2) param.result = true
                                }
                                mode = 0
                            }
                        }
                    }
                },
            )
        }
    }

    private fun seekPlayerRelative(player: Any, deltaMs: Long) {
        val pos = runCatching { player.javaClass.getMethod("getCurrentPosition").invoke(player) as? Long }.getOrNull() ?: return
        val dur = runCatching { player.javaClass.getMethod("getDuration").invoke(player) as? Long }.getOrNull() ?: -1L
        var target = (pos + deltaMs).coerceAtLeast(0L)
        if (dur > 0L) target = target.coerceAtMost(dur)
        runCatching { player.javaClass.getMethod("seekTo", Long::class.javaPrimitiveType).invoke(player, target) }
    }

    private fun showOrUpdateHud(activity: Activity, existing: TextView?, text: String): TextView? {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) as? FrameLayout ?: return existing
        val tv = existing ?: (content.findViewWithTag("nf_cr_gesture_hud") ?: TextView(activity).apply {
            tag = "nf_cr_gesture_hud"
            textSize = 13.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(0xB3181A20.toInt())
                cornerRadius = dpf(activity, 18f)
                setStroke(dp(activity, 1f).coerceAtLeast(1), 0x40FFFFFF)
            }
            setPadding(dp(activity, 16f), dp(activity, 8f), dp(activity, 16f), dp(activity, 8f))
            val lp = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            ).apply {
                topMargin = dp(activity, 48f)
            }
            content.addView(this, lp)
        })
        tv.visibility = View.VISIBLE
        tv.text = text
        return tv
    }

    private fun findToolbarRow(root: ViewGroup): ViewGroup? {
        if (root is LinearLayout && root.orientation == LinearLayout.HORIZONTAL && root.childCount >= 2) {
            return root
        }
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i)
            if (child is ViewGroup) {
                findToolbarRow(child)?.let { return it }
            }
        }
        return null
    }

    private fun formatSpeed(speed: Float): String {
        val s = String.format(Locale.US, "%.2f", speed).trimEnd('0').trimEnd('.')
        return "${s}x"
    }

    // ---- Crisp Solid-Filled PiP Bitmaps ----

    fun createPipRewindBitmap(ctx: Context): Bitmap {
        val size = dp(ctx, 24f).coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        val h = size * 0.54f
        val top = (size - h) / 2f
        val midY = size / 2f
        val w = size * 0.36f
        val l1 = size * 0.14f
        val l2 = size * 0.50f
        c.drawPath(Path().apply {
            moveTo(l1 + w, top); lineTo(l1, midY); lineTo(l1 + w, top + h); close()
            moveTo(l2 + w, top); lineTo(l2, midY); lineTo(l2 + w, top + h); close()
        }, p)
        return bmp
    }

    fun createPipForwardBitmap(ctx: Context): Bitmap {
        val size = dp(ctx, 24f).coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        val h = size * 0.54f
        val top = (size - h) / 2f
        val midY = size / 2f
        val w = size * 0.36f
        val l1 = size * 0.14f
        val l2 = size * 0.50f
        c.drawPath(Path().apply {
            moveTo(l1, top); lineTo(l1 + w, midY); lineTo(l1, top + h); close()
            moveTo(l2, top); lineTo(l2 + w, midY); lineTo(l2, top + h); close()
        }, p)
        return bmp
    }

    fun createPipPlayPauseBitmap(ctx: Context, isPlaying: Boolean): Bitmap {
        val size = dp(ctx, 24f).coerceAtLeast(24)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
        val h = size * 0.62f
        val top = (size - h) / 2f
        if (isPlaying) {
            val bw = size * 0.16f
            val gap = size * 0.18f
            val l1 = size / 2f - gap / 2f - bw
            val l2 = size / 2f + gap / 2f
            val r = size * 0.06f
            c.drawRoundRect(RectF(l1, top, l1 + bw, top + h), r, r, p)
            c.drawRoundRect(RectF(l2, top, l2 + bw, top + h), r, r, p)
        } else {
            val tw = size * 0.52f
            val left = (size - tw) / 2f + size * 0.04f
            c.drawPath(Path().apply {
                moveTo(left, top); lineTo(left + tw, size / 2f); lineTo(left, top + h); close()
            }, p)
        }
        return bmp
    }

    private fun createPipToolbarBitmap(ctx: Context): Bitmap {
        val size = dp(ctx, 22f).coerceAtLeast(22)
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = dpf(ctx, 1.8f)
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = BRAND_ORANGE
            style = Paint.Style.FILL
        }
        val pad = size * 0.14f
        val r = dpf(ctx, 2.5f)
        c.drawRoundRect(RectF(pad, pad * 1.3f, size - pad, size - pad * 1.3f), r, r, stroke)
        c.drawRoundRect(RectF(size * 0.48f, size * 0.48f, size - pad * 1.4f, size - pad * 1.7f), r * 0.7f, r * 0.7f, fill)
        return bmp
    }
}
