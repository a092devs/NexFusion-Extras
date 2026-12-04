package io.github.a092devs.nexfusion.extras.common

import android.content.Context
import android.os.Build
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.LinearLayout

internal object DialogLayoutHelper {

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
        window?.setLayout(
            responsiveDialogWidth(context),
            WindowManager.LayoutParams.WRAP_CONTENT,
        )
    }

    fun createMaxHeightLinearLayout(
        context: Context,
        maxHeightRatio: Float = 0.80f,
    ): LinearLayout = object : LinearLayout(context) {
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
