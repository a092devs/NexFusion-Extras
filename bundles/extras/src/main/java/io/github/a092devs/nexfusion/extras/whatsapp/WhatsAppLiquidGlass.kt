package io.github.a092devs.nexfusion.extras.whatsapp

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.widget.FrameLayout
import androidx.annotation.RequiresApi
import java.lang.reflect.InvocationHandler
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Interactive iOS-style Liquid Glass dock controller and spring-physics magnifying lens,
 * inspired by WhatsPosed's FloatingBottomBar.
 *
 * Renders ONE continuous pill/lens at all times:
 * - At rest / on tap: smoothly springs to the selected tab.
 * - On drag: zooms in, stretches with velocity, refracts (API 33+), and tracks your finger.
 */
internal object WhatsAppLiquidDock {
    private val controllers = WeakHashMap<ViewGroup, LiquidGlassController>()
    private val hookedActivities = WeakHashMap<Activity, LiquidGlassController>()

    fun attach(
        rootView: FrameLayout,
        container: ViewGroup,
        bar: ViewGroup,
        isLight: Boolean,
        tintColor: Int,
        accentColor: Int?,
    ) {
        val controller = controllers.getOrPut(bar) {
            LiquidGlassController(rootView, container, bar, isLight, tintColor, accentColor)
        }
        controller.updateStyle(isLight, tintColor, accentColor)
        controller.attach()
        installTouchHub(bar, controller)
    }

    fun syncLayout(bar: ViewGroup) {
        controllers[bar]?.syncLayout()
    }

    private fun installTouchHub(bar: ViewGroup, controller: LiquidGlassController) {
        val activity = findActivity(bar.context) ?: return
        val existing = hookedActivities[activity]
        if (existing != null) {
            hookedActivities[activity] = controller
            return
        }
        val window = activity.window ?: return
        val original = window.callback ?: return
        hookedActivities[activity] = controller

        val handler = InvocationHandler { _, method, args ->
            if (method.name == "dispatchTouchEvent" && args != null && args.isNotEmpty()) {
                val ev = args[0] as? MotionEvent
                if (ev != null) {
                    val active = hookedActivities[activity]
                    if (active != null && active.onDispatchTouchEvent(ev, original)) {
                        return@InvocationHandler true
                    }
                }
            }
            try {
                method.invoke(original, *(args ?: emptyArray()))
            } catch (e: InvocationTargetException) {
                throw e.targetException
            }
        }
        val proxy = Proxy.newProxyInstance(
            original.javaClass.classLoader,
            arrayOf(Window.Callback::class.java),
            handler,
        ) as Window.Callback
        window.callback = proxy
    }

    private fun findActivity(context: Context): Activity? {
        var c: Context? = context
        while (c is ContextWrapper) {
            if (c is Activity) return c
            c = c.baseContext
        }
        return null
    }
}

private object LiquidAgsl {
    private const val LENS_SHADER = """
        uniform shader content;
        uniform float2 center;
        uniform float2 halfSize;
        uniform float radius;
        uniform float2 texSize;
        uniform float refractPx;
        uniform float dispersion;
        uniform float magnify;
        uniform float bezel;
        uniform float isDark;
        uniform float strength;
        uniform float velTilt;

        float sdRoundedBox(float2 p, float2 b, float r) {
            float2 q = abs(p) - b + float2(r);
            return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
        }

        half4 main(float2 fragCoord) {
            float2 p = fragCoord - center;
            float d = sdRoundedBox(p, halfSize, radius);
            if (d > 2.0) {
                return half4(0.0, 0.0, 0.0, 0.0);
            }
            float alpha = (1.0 - smoothstep(-1.0, 0.8, d)) * strength;
            float edgeDist = max(-d, 0.0);

            float2 grad = float2(
                sdRoundedBox(p + float2(1.0, 0.0), halfSize, radius) - sdRoundedBox(p - float2(1.0, 0.0), halfSize, radius),
                sdRoundedBox(p + float2(0.0, 1.0), halfSize, radius) - sdRoundedBox(p - float2(0.0, 1.0), halfSize, radius)
            );
            float2 n = grad / max(length(grad), 0.0001);

            float rim = 1.0 - smoothstep(0.0, max(bezel, 1.0), edgeDist);
            float rimCurve = rim * rim;

            float2 magOffset = -p * (magnify * strength);
            float2 refractOffset = -n * (rimCurve * refractPx * strength);
            float2 baseCoord = fragCoord + magOffset + refractOffset;

            float2 disp = n * (rimCurve * dispersion * strength);
            float2 lo = float2(1.0, 1.0);
            float2 hi = max(texSize - float2(1.0, 1.0), lo);

            half4 cR = content.eval(clamp(baseCoord - disp, lo, hi));
            half4 cG = content.eval(clamp(baseCoord, lo, hi));
            half4 cB = content.eval(clamp(baseCoord + disp, lo, hi));
            half3 rgb = half3(cR.r, cG.g, cB.b);

            float2 light1 = normalize(float2(-0.34 + velTilt * 0.45, -0.94));
            float2 light2 = normalize(float2(0.34 - velTilt * 0.45, 0.94));
            float rimBand = 1.0 - smoothstep(0.0, max(bezel * 0.50, 2.0), edgeDist);
            float spec1 = pow(max(dot(-n, light1), 0.0), 1.9) * rimBand;
            float spec2 = pow(max(dot(-n, light2), 0.0), 2.5) * rimBand * 0.62;
            float crispEdge = 1.0 - smoothstep(0.0, 2.6, edgeDist);

            float normY = clamp((p.y + halfSize.y) / max(halfSize.y * 2.0, 1.0), 0.0, 1.0);
            float topSheen = pow(1.0 - normY, 2.2) * (isDark > 0.5 ? 0.14 : 0.22);

            half3 tint = isDark > 0.5 ? half3(0.88, 0.95, 1.0) : half3(1.0, 1.0, 1.0);
            float tintMix = (isDark > 0.5 ? 0.06 : 0.12) * strength;
            rgb = mix(rgb, tint, half(tintMix));

            half h = half((spec1 * 0.68 + spec2 * 0.40 + crispEdge * (isDark > 0.5 ? 0.42 : 0.52) + topSheen) * strength);
            rgb = clamp(rgb + half3(h, h, h), half3(0.0, 0.0, 0.0), half3(1.0, 1.0, 1.0));
            return half4(rgb * half(alpha), half(alpha));
        }
    """

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun createLensShader(): RuntimeShader = RuntimeShader(LENS_SHADER)

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun updateLensShader(
        shader: Any,
        content: BitmapShader,
        cx: Float,
        cy: Float,
        halfW: Float,
        halfH: Float,
        radius: Float,
        texW: Float,
        texH: Float,
        density: Float,
        dark: Boolean,
        strength: Float,
        velTilt: Float,
    ): Shader {
        val rs = shader as RuntimeShader
        rs.setInputShader("content", content)
        rs.setFloatUniform("center", cx, cy)
        rs.setFloatUniform("halfSize", halfW, halfH)
        rs.setFloatUniform("radius", min(radius, min(halfW, halfH)))
        rs.setFloatUniform("texSize", texW, texH)
        rs.setFloatUniform("refractPx", 22f * density)
        rs.setFloatUniform("dispersion", 3.4f * density)
        rs.setFloatUniform("magnify", 0.16f)
        rs.setFloatUniform("bezel", 24f * density)
        rs.setFloatUniform("isDark", if (dark) 1f else 0f)
        rs.setFloatUniform("strength", strength)
        rs.setFloatUniform("velTilt", velTilt.coerceIn(-1f, 1f))
        return rs
    }
}

private class LiquidGlassController(
    private val rootView: FrameLayout,
    private val container: ViewGroup,
    private val bar: ViewGroup,
    light: Boolean,
    tintColor: Int,
    accentColor: Int?,
) {
    private val handler = Handler(Looper.getMainLooper())
    private val touchSlop = ViewConfiguration.get(bar.context).scaledTouchSlop.toFloat()
    private var tracking = false
    private var dragging = false
    private var dispatchingSynthetic = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastHoveredIdx = -1
    private var cachedTabs: List<View> = emptyList()
    private var lastCallback: Window.Callback? = null

    val overlayView = LiquidLensView(
        context = bar.context,
        rootView = rootView,
        container = container,
        bar = bar,
        light = light,
        tintColor = tintColor,
        accentColor = accentColor,
    )

    private val holdRunnable = Runnable {
        if (tracking && !dragging) {
            enterDragMode(lastRawX, lastCallback)
        }
    }

    fun updateStyle(isLight: Boolean, tintColor: Int, accentColor: Int?) {
        overlayView.updateStyle(isLight, tintColor, accentColor)
    }

    fun attach() {
        if (overlayView.parent !== rootView) {
            (overlayView.parent as? ViewGroup)?.removeView(overlayView)
            rootView.addView(
                overlayView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM,
                ),
            )
        }
        overlayView.bringToFront()
        syncLayout()
    }

    fun syncLayout() {
        bar.post {
            if (!bar.isAttachedToWindow || bar.width <= 0 || bar.height <= 0) return@post
            val tabs = findTabViews(bar)
            cachedTabs = tabs
            overlayView.syncBounds(tabs, findSelectedIndex(tabs))
            overlayView.bringToFront()
        }
    }

    fun onDispatchTouchEvent(ev: MotionEvent, original: Window.Callback): Boolean {
        if (dispatchingSynthetic) return false
        if (!bar.isAttachedToWindow || bar.visibility != View.VISIBLE ||
            container.visibility != View.VISIBLE || container.translationY > 12f
        ) {
            return false
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                handler.removeCallbacks(holdRunnable)
                dragging = false
                tracking = isInsideBar(ev)
                if (tracking) {
                    lastCallback = original
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    lastRawX = ev.rawX
                    cachedTabs = findTabViews(bar)
                    if (cachedTabs.size >= 2) {
                        overlayView.syncBounds(cachedTabs, findSelectedIndex(cachedTabs))
                        handler.postDelayed(holdRunnable, 115L)
                    } else {
                        tracking = false
                    }
                }
                return false
            }

            MotionEvent.ACTION_MOVE -> {
                if (!tracking) return false
                lastRawX = ev.rawX
                val dx = ev.rawX - downRawX
                val dy = ev.rawY - downRawY
                if (!dragging) {
                    if (abs(dy) > touchSlop * 1.4f && abs(dy) > abs(dx) * 1.3f) {
                        handler.removeCallbacks(holdRunnable)
                        tracking = false
                        return false
                    }
                    if (abs(dx) > touchSlop * 0.50f && abs(dx) > abs(dy)) {
                        handler.removeCallbacks(holdRunnable)
                        enterDragMode(ev.rawX, original)
                    }
                }
                if (dragging) {
                    val hoverIdx = overlayView.onDragMove(ev.rawX)
                    if (hoverIdx != lastHoveredIdx && hoverIdx in cachedTabs.indices) {
                        lastHoveredIdx = hoverIdx
                        if (WhatsAppThemeState.floatingHaptics) {
                            @Suppress("DEPRECATION")
                            bar.performHapticFeedback(
                                HapticFeedbackConstants.CLOCK_TICK,
                                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
                            )
                        }
                    }
                    return true
                }
                return false
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(holdRunnable)
                if (!tracking) return false
                tracking = false
                lastCallback = null
                if (dragging) {
                    dragging = false
                    val targetIdx = overlayView.onDragEnd(ev.rawX)
                    if (ev.actionMasked == MotionEvent.ACTION_UP && targetIdx in cachedTabs.indices) {
                        cachedTabs[targetIdx].performClick()
                        bar.postDelayed({
                            val tabs = findTabViews(bar)
                            cachedTabs = tabs
                            overlayView.syncBounds(tabs, findSelectedIndex(tabs))
                        }, 85L)
                    }
                    return true
                }
                // Normal tap: sync bounds after click so pill glides to newly selected tab
                bar.postDelayed({
                    val tabs = findTabViews(bar)
                    cachedTabs = tabs
                    overlayView.syncBounds(tabs, findSelectedIndex(tabs))
                }, 40L)
                return false
            }
        }
        return false
    }

    private fun enterDragMode(rawX: Float, original: Window.Callback?) {
        if (dragging || cachedTabs.size < 2) return
        dragging = true
        lastHoveredIdx = overlayView.onDragStart(rawX)
        if (WhatsAppThemeState.floatingHaptics) {
            @Suppress("DEPRECATION")
            bar.performHapticFeedback(
                HapticFeedbackConstants.LONG_PRESS,
                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING,
            )
        }
        if (original != null) {
            val now = SystemClock.uptimeMillis()
            val cancel = MotionEvent.obtain(now, now, MotionEvent.ACTION_CANCEL, rawX, downRawY, 0)
            dispatchingSynthetic = true
            try {
                original.dispatchTouchEvent(cancel)
            } catch (_: Throwable) {
            } finally {
                dispatchingSynthetic = false
                cancel.recycle()
            }
        }
    }

    private fun isInsideBar(e: MotionEvent): Boolean {
        val loc = IntArray(2)
        bar.getLocationOnScreen(loc)
        val pad = bar.resources.displayMetrics.density * 6f
        return e.rawX >= loc[0] - pad && e.rawX <= loc[0] + bar.width + pad &&
            e.rawY >= loc[1] - pad && e.rawY <= loc[1] + bar.height + pad
    }

    private fun findTabViews(root: ViewGroup): List<View> {
        val menuGroup = if (root.childCount == 1 && root.getChildAt(0) is ViewGroup) {
            root.getChildAt(0) as ViewGroup
        } else {
            findHorizontalMenuGroup(root) ?: root
        }
        val list = mutableListOf<View>()
        for (i in 0 until menuGroup.childCount) {
            val c = menuGroup.getChildAt(i)
            if (c.visibility == View.VISIBLE && c.width > 0) {
                list.add(c)
            }
        }
        list.sortBy { it.left }
        return list
    }

    private fun findHorizontalMenuGroup(group: ViewGroup): ViewGroup? {
        var visibleCount = 0
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (c.visibility == View.VISIBLE && c.width > 0) visibleCount++
        }
        if (visibleCount in 2..6) {
            val first = group.getChildAt(0)
            val second = group.getChildAt(1)
            if (abs(second.left - first.left) > abs(second.top - first.top)) {
                return group
            }
        }
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i) as? ViewGroup ?: continue
            val found = findHorizontalMenuGroup(c)
            if (found != null) return found
        }
        return null
    }

    private fun findSelectedIndex(tabs: List<View>): Int {
        tabs.forEachIndexed { idx, v ->
            if (v.isSelected || hasSelectedDescendant(v)) return idx
        }
        return 0
    }

    private fun hasSelectedDescendant(v: View): Boolean {
        if (v.isSelected) return true
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) {
                if (hasSelectedDescendant(v.getChildAt(i))) return true
            }
        }
        return false
    }
}

private class LiquidLensView(
    context: Context,
    private val rootView: FrameLayout,
    private val container: ViewGroup,
    private val bar: ViewGroup,
    private var light: Boolean,
    private var tintColor: Int,
    private var accentColor: Int?,
) : View(context) {

    private val density = context.resources.displayMetrics.density
    private var padV = (bar.height * 0.40f).toInt().coerceAtLeast((16f * density).toInt())

    private val barWinLoc = IntArray(2)
    private val overlayWinLoc = IntArray(2)
    private val rootWinLoc = IntArray(2)
    private val tabCenters = mutableListOf<Float>()
    private val tabWidths = mutableListOf<Float>()
    private var tabHeight = 0f
    private var barCenterY = 0f
    private var barLeftX = 0f
    private var barRightX = 0f
    private var initialized = false
    private var lastActiveIdx = -1

    private var curX = 0f
    private var velX = 0f
    private var targetX = 0f

    private var curW = 0f
    private var velW = 0f
    private var targetW = 0f

    private var dragProgress = 0f
    private var velDrag = 0f
    private var targetDrag = 0f

    private var stretch = 0f
    private var velStretch = 0f
    private var tilt = 0f
    private var lastPointerX = 0f
    private var lastPointerTimeMs = 0L
    private var pointerVelX = 0f

    private var isDragging = false
    private var animating = false
    private var lastFrameNanos = 0L

    private var snapshotBmp: Bitmap? = null
    private var snapshotShader: BitmapShader? = null
    private val shaderMatrix = Matrix()
    private var agslShader: Any? = null

    private val lensPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val restingFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val restingStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val fallbackFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fallbackStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val drawRect = RectF()
    private val frameRunner = Runnable { stepFrame() }

    init {
        isClickable = false
        isFocusable = false
        setWillNotDraw(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            agslShader = runCatching { LiquidAgsl.createLensShader() }.getOrNull()
        }
    }

    fun updateStyle(isLight: Boolean, tintColor: Int, accentColor: Int?) {
        this.light = isLight
        this.tintColor = tintColor
        this.accentColor = accentColor
        invalidate()
    }

    fun syncBounds(tabs: List<View>, activeIdx: Int) {
        if (bar.width <= 0 || bar.height <= 0) return

        val containerMargin = (container.layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
        padV = (bar.height * 0.40f).toInt().coerceAtLeast((16f * density).toInt())
        val desiredH = bar.height + padV * 2
        val desiredBottom = containerMargin - padV

        val lp = layoutParams as? FrameLayout.LayoutParams
        if (lp != null && (lp.gravity != Gravity.BOTTOM ||
                lp.width != FrameLayout.LayoutParams.MATCH_PARENT ||
                lp.height != desiredH ||
                lp.bottomMargin != desiredBottom)
        ) {
            lp.gravity = Gravity.BOTTOM
            lp.width = FrameLayout.LayoutParams.MATCH_PARENT
            lp.height = desiredH
            lp.bottomMargin = desiredBottom
            layoutParams = lp
        }
        if (abs(translationY - container.translationY) > 0.5f && !isDragging) {
            translationY = container.translationY
        }

        rootView.getLocationInWindow(rootWinLoc)
        bar.getLocationInWindow(barWinLoc)
        getLocationInWindow(overlayWinLoc)

        tabCenters.clear()
        tabWidths.clear()
        val tabLoc = IntArray(2)
        val insetV = bar.height * 0.08f
        tabHeight = (bar.height - insetV * 2f).coerceAtLeast(bar.height * 0.72f)
        val innerGapH = (bar.width * 0.015f).coerceAtLeast(2f * density)
        val slotW = (bar.width.toFloat() / tabs.size.coerceAtLeast(1))
        val maxSlotW = (slotW - innerGapH * 2f).coerceAtLeast(1f)
        val minPillW = (tabHeight * 1.05f).coerceAtMost(maxSlotW)
        val maxPillW = (tabHeight * 2.2f).coerceIn(minPillW, maxSlotW)
        val uniformTabW = (tabs.maxOfOrNull { it.width } ?: 0).toFloat()
        val pillW = (uniformTabW - innerGapH * 2f).coerceIn(minPillW, maxPillW)
        for (t in tabs) {
            t.getLocationInWindow(tabLoc)
            val cx = (tabLoc[0] - overlayWinLoc[0]) + t.width * 0.5f
            tabCenters.add(cx)
            tabWidths.add(pillW)
        }
        val barLeftInOverlay = (barWinLoc[0] - overlayWinLoc[0]).toFloat()
        barLeftX = barLeftInOverlay
        barRightX = barLeftInOverlay + bar.width
        val barTopInOverlay = (barWinLoc[1] - overlayWinLoc[1]).toFloat()
        barCenterY = if (barTopInOverlay >= 0f && barTopInOverlay + bar.height <= desiredH + 2f) {
            barTopInOverlay + bar.height * 0.5f
        } else {
            desiredH * 0.5f
        }

        val clampedIdx = activeIdx.coerceIn(0, (tabCenters.size - 1).coerceAtLeast(0))
        if (tabCenters.isNotEmpty()) {
            if (!initialized) {
                initialized = true
                lastActiveIdx = clampedIdx
                curX = tabCenters[clampedIdx]
                targetX = curX
                curW = tabWidths[clampedIdx]
                targetW = curW
                invalidate()
            } else if (!isDragging) {
                targetX = tabCenters[clampedIdx]
                targetW = tabWidths[clampedIdx]
                if (lastActiveIdx != clampedIdx) {
                    lastActiveIdx = clampedIdx
                    startPhysics()
                } else if (abs(targetX - curX) > 1.5f || abs(targetW - curW) > 1.5f) {
                    curX = targetX
                    curW = targetW
                    invalidate()
                }
            }
        }
    }

    private fun rawXToLocal(rawX: Float): Float {
        getLocationOnScreen(overlayWinLoc)
        val desired = rawX - overlayWinLoc[0]
        val minX = if (tabCenters.isNotEmpty()) tabCenters.first() else 48f * density
        val maxX = if (tabCenters.isNotEmpty()) tabCenters.last() else (width - 48f * density)
        return desired.coerceIn(minX, maxX)
    }

    private fun nearestTabIndex(localX: Float): Int {
        if (tabCenters.isEmpty()) return 0
        var best = 0
        var bestDist = Float.MAX_VALUE
        for (i in tabCenters.indices) {
            val d = abs(tabCenters[i] - localX)
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    fun onDragStart(rawX: Float): Int {
        isDragging = true
        val localX = rawXToLocal(rawX)
        val idx = nearestTabIndex(localX)
        targetX = localX
        if (idx in tabWidths.indices) {
            targetW = tabWidths[idx]
        }
        stretch = 0f
        velStretch = 0f
        pointerVelX = 0f
        lastPointerX = localX
        lastPointerTimeMs = SystemClock.uptimeMillis()
        targetDrag = 1f
        captureSnapshot()
        startPhysics()
        return idx
    }

    fun onDragMove(rawX: Float): Int {
        val localX = rawXToLocal(rawX)
        val nowMs = SystemClock.uptimeMillis()
        val dtSec = ((nowMs - lastPointerTimeMs).coerceAtLeast(4L)) / 1000f
        val instVel = ((localX - lastPointerX) / dtSec).coerceIn(-6000f * density, 6000f * density)
        pointerVelX = pointerVelX * 0.45f + instVel * 0.55f
        lastPointerX = localX
        lastPointerTimeMs = nowMs

        targetX = localX
        val idx = nearestTabIndex(localX)
        if (idx in tabWidths.indices) targetW = tabWidths[idx]
        startPhysics()
        return idx
    }

    fun onDragEnd(rawX: Float): Int {
        isDragging = false
        targetDrag = 0f
        val projected = rawXToLocal(rawX) + (velX * 0.045f)
        val idx = nearestTabIndex(projected)
        if (idx in tabCenters.indices) {
            lastActiveIdx = idx
            targetX = tabCenters[idx]
            targetW = tabWidths[idx]
        }
        pointerVelX = 0f
        startPhysics()
        return idx
    }

    private fun startPhysics() {
        if (animating) return
        animating = true
        lastFrameNanos = System.nanoTime()
        postOnAnimation(frameRunner)
    }

    private fun stepFrame() {
        if (!animating || !isAttachedToWindow) {
            animating = false
            return
        }
        val now = System.nanoTime()
        val dt = ((now - lastFrameNanos) / 1_000_000_000f).coerceIn(0.004f, 0.032f)
        lastFrameNanos = now

        pointerVelX *= 0.86f

        val xStiff = if (isDragging) 340f else 280f
        val xDamp = if (isDragging) 21f else 19f
        val ax = (targetX - curX) * xStiff - velX * xDamp
        velX += ax * dt
        curX += velX * dt

        val aw = (targetW - curW) * 320f - velW * 22f
        velW += aw * dt
        curW += velW * dt

        val dStiff = if (isDragging) 420f else 320f
        val dDamp = if (isDragging) 22f else 24f
        val ad = (targetDrag - dragProgress) * dStiff - velDrag * dDamp
        velDrag += ad * dt
        dragProgress = (dragProgress + velDrag * dt).coerceIn(0f, 1.18f)

        val combinedVel = if (isDragging) {
            if (abs(pointerVelX) > abs(velX)) pointerVelX else velX
        } else {
            velX
        }
        stretch = 0f
        velStretch = 0f

        val targetTilt = (combinedVel / (density * 700f)).coerceIn(-1f, 1f)
        tilt += (targetTilt - tilt) * (dt * 14f).coerceAtMost(1f)

        invalidate()

        val settled = !isDragging &&
            abs(targetX - curX) < 0.4f && abs(velX) < 0.8f &&
            dragProgress <= 0.008f && abs(velDrag) < 0.05f &&
            abs(stretch) < 0.008f && abs(velStretch) < 0.05f

        if (settled) {
            curX = targetX
            curW = targetW
            dragProgress = 0f
            velDrag = 0f
            stretch = 0f
            velStretch = 0f
            velX = 0f
            velW = 0f
            tilt = 0f
            animating = false
            invalidate()
        } else {
            postOnAnimation(frameRunner)
        }
    }

    private fun captureSnapshot() {
        try {
            val w = width
            val h = height
            if (w <= 0 || h <= 0 || !isAttachedToWindow) return
            val bmp = snapshotBmp?.takeIf { it.width == w && it.height == h }
                ?: Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { snapshotBmp = it }
            val c = Canvas(bmp)
            c.drawColor(tintColor)

            getLocationInWindow(overlayWinLoc)
            rootView.getLocationInWindow(rootWinLoc)
            bar.getLocationInWindow(barWinLoc)

            val rootDx = (rootWinLoc[0] - overlayWinLoc[0]).toFloat()
            val rootDy = (rootWinLoc[1] - overlayWinLoc[1]).toFloat()

            c.save()
            c.translate(rootDx, rootDy)
            for (i in 0 until rootView.childCount) {
                val child = rootView.getChildAt(i)
                if (child === this || child === container || child.visibility != View.VISIBLE) continue
                c.save()
                c.translate(child.left + child.translationX, child.top + child.translationY)
                runCatching { child.draw(c) }
                c.restore()
            }
            c.restore()

            val barDx = (barWinLoc[0] - overlayWinLoc[0]).toFloat()
            val barDy = (barWinLoc[1] - overlayWinLoc[1]).toFloat()
            c.save()
            c.translate(barDx, barDy)
            runCatching { bar.draw(c) }
            c.restore()

            snapshotShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        } catch (_: Throwable) {
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!initialized || width <= 0 || height <= 0 || curW <= 0f) return
        val cy = if (barCenterY > 0f) barCenterY else height * 0.5f
        val p = dragProgress.coerceIn(0f, 1.18f)

        val edgePad = bar.height * 0.06f
        fun clampCenter(centerX: Float, halfW: Float): Float {
            if (barRightX <= barLeftX) return centerX
            val minC = barLeftX + edgePad + halfW
            val maxC = barRightX - edgePad - halfW
            return if (minC <= maxC) centerX.coerceIn(minC, maxC) else centerX
        }

        // Draw resting/gliding translucent pill when not zoomed into drag lens
        val restingAlpha = (1f - p.coerceIn(0f, 1f)).coerceIn(0f, 1f)
        if (restingAlpha > 0.02f) {
            val maxBarW = if (barRightX > barLeftX) (barRightX - barLeftX - edgePad * 2f).coerceAtLeast(1f) else curW
            val rw = curW.coerceAtMost(maxBarW)
            val rh = tabHeight.coerceAtMost((bar.height - bar.height * 0.12f).coerceAtLeast(1f))
            val rRadius = rh * 0.5f
            val rCx = clampCenter(curX, rw * 0.5f)
            drawRect.set(rCx - rw * 0.5f, cy - rh * 0.5f, rCx + rw * 0.5f, cy + rh * 0.5f)
            val basePill = accentColor?.let { (it and 0x00FFFFFF) or (0x2E shl 24) }
                ?: if (light) Color.argb(38, 0, 0, 0) else Color.argb(40, 255, 255, 255)
            val a = ((Color.alpha(basePill)) * restingAlpha).toInt().coerceIn(0, 255)
            restingFillPaint.color = (basePill and 0x00FFFFFF) or (a shl 24)
            canvas.drawRoundRect(drawRect, rRadius, rRadius, restingFillPaint)
            restingStrokePaint.color = Color.argb(((if (light) 55 else 65) * restingAlpha).toInt(), 255, 255, 255)
            canvas.drawRoundRect(drawRect, rRadius, rRadius, restingStrokePaint)
        }

        if (p <= 0.008f) return

        val alphaStrength = p.coerceIn(0f, 1f)
        val popScale = 0.88f + 0.14f * p
        val w = curW * popScale
        val h = (tabHeight * popScale).coerceAtMost(bar.height * 1.08f)
        val halfW = w * 0.5f
        val halfH = h * 0.5f
        val radius = halfH
        val lCx = clampCenter(curX, halfW)

        drawRect.set(lCx - halfW, cy - halfH, lCx + halfW, cy + halfH)

        shadowPaint.color = Color.argb((42 * alphaStrength).toInt(), 0, 0, 0)
        shadowPaint.setShadowLayer(
            14f * density * alphaStrength,
            0f,
            4f * density * alphaStrength,
            Color.argb((96 * alphaStrength).toInt(), 0, 0, 0),
        )
        canvas.drawRoundRect(drawRect, radius, radius, shadowPaint)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canvas.isHardwareAccelerated) {
            val bmp = snapshotBmp
            val bShader = snapshotShader
            val rs = agslShader
            if (bmp != null && bShader != null && rs != null) {
                shaderMatrix.reset()
                if (bmp.width != width || bmp.height != height) {
                    shaderMatrix.setScale(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
                }
                bShader.setLocalMatrix(shaderMatrix)
                lensPaint.shader = LiquidAgsl.updateLensShader(
                    shader = rs,
                    content = bShader,
                    cx = lCx,
                    cy = cy,
                    halfW = halfW,
                    halfH = halfH,
                    radius = radius,
                    texW = width.toFloat(),
                    texH = height.toFloat(),
                    density = density,
                    dark = !light,
                    strength = alphaStrength,
                    velTilt = tilt,
                )
                lensPaint.alpha = 255
                canvas.drawRoundRect(drawRect, radius, radius, lensPaint)
                return
            }
        }

        fallbackFillPaint.color = Color.argb(((if (light) 54 else 46) * alphaStrength).toInt(), 255, 255, 255)
        canvas.drawRoundRect(drawRect, radius, radius, fallbackFillPaint)
        fallbackStrokePaint.shader = LinearGradient(
            drawRect.left, drawRect.top, drawRect.left, drawRect.bottom,
            intArrayOf(
                Color.argb((190 * alphaStrength).toInt(), 255, 255, 255),
                Color.argb((55 * alphaStrength).toInt(), 255, 255, 255),
            ),
            null,
            Shader.TileMode.CLAMP,
        )
        val inset = fallbackStrokePaint.strokeWidth * 0.5f
        canvas.drawRoundRect(
            drawRect.left + inset, drawRect.top + inset,
            drawRect.right - inset, drawRect.bottom - inset,
            radius, radius, fallbackStrokePaint,
        )
    }
}
