package io.github.a092devs.nexfusion.extras.facebooklite

import android.app.Activity
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import android.widget.TextView
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * Floating in-app entry point for the NexFusion patch menu.
 *
 * The upstream Morphe settings screen was reached from a launcher long-press shortcut. The port
 * keeps that shortcut and the Home/Menu long-press heuristic, and adds a small draggable "NF"
 * button on MainActivity so the patch menu is always reachable from inside the app.
 */
internal object FacebookLiteOverlay {
    private const val PREFS = "nexfusion_fblite_ui"
    private const val PREF_TOP = "fab_top"
    private const val VIEW_TAG = "nexfusion_settings_fab"

    private val attached = Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())

    fun attach(activity: Activity) {
        if (activity.javaClass.name != FacebookLiteRuntime.MAIN_ACTIVITY) return
        if (!FacebookLiteRuntime.isSettingsInstalled()) return
        if (!attached.add(activity)) return
        val content = activity.findViewById<FrameLayout>(android.R.id.content) ?: return
        val metrics = activity.resources.displayMetrics
        fun dp(v: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, metrics).toInt()

        val size = dp(42f)
        val margin = dp(8f)
        val restAlpha = 0.80f
        val button = TextView(activity).apply {
            tag = VIEW_TAG
            text = "NF"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#1877F2"))
                setStroke(dp(1.5f), Color.WHITE)
            }
            elevation = dp(6f).toFloat()
            alpha = restAlpha
            contentDescription = "NexFusion patches menu"
            isClickable = true
            isFocusable = true
        }

        val prefs = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val defaultTop = (metrics.heightPixels * 0.62f).toInt().coerceAtLeast(dp(48f))
        val params = FrameLayout.LayoutParams(size, size).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = prefs.getInt(PREF_TOP, defaultTop)
            rightMargin = margin
        }

        val touchSlop = ViewConfiguration.get(activity).scaledTouchSlop
        var downRawY = 0f
        var startTop = 0
        var dragging = false
        button.setOnTouchListener { view, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawY = event.rawY
                    startTop = (view.layoutParams as FrameLayout.LayoutParams).topMargin
                    dragging = false
                    view.alpha = 1f
                    true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dy = event.rawY - downRawY
                    if (!dragging && abs(dy) > touchSlop) dragging = true
                    if (dragging) {
                        val parentHeight = (view.parent as? View)?.height ?: metrics.heightPixels
                        val maxTop = (parentHeight - view.height - margin).coerceAtLeast(dp(24f))
                        val newTop = (startTop + dy.toInt()).coerceIn(margin, maxTop)
                        val lp = view.layoutParams as FrameLayout.LayoutParams
                        lp.topMargin = newTop
                        view.layoutParams = lp
                    }
                    true
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    view.alpha = restAlpha
                    if (!dragging && event.actionMasked == MotionEvent.ACTION_UP) {
                        view.performClick()
                    } else if (dragging) {
                        val top = (view.layoutParams as FrameLayout.LayoutParams).topMargin
                        prefs.edit().putInt(PREF_TOP, top).apply()
                    }
                    true
                }

                else -> false
            }
        }
        button.setOnClickListener { FacebookLiteSettings.show(activity) }

        content.post {
            if (content.findViewWithTag<View>(VIEW_TAG) == null) content.addView(button, params)
        }
    }
}
