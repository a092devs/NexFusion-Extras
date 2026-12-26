package io.github.a092devs.nexfusion.extras.shared

import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Wraps an [EditText] inside a [FrameLayout] with a trailing clear ("✕") button
 * that appears only while the search box contains text.
 */
internal object SearchClearHelper {
    fun wrap(searchBox: EditText, iconColor: Int): View {
        val ctx = searchBox.context
        val d = ctx.resources.displayMetrics.density
        fun dp(v: Float) = (v * d).toInt()

        val container = FrameLayout(ctx).apply {
            layoutParams = searchBox.layoutParams ?: ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        searchBox.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
        )
        searchBox.setPadding(
            searchBox.paddingLeft,
            searchBox.paddingTop,
            maxOf(searchBox.paddingRight, dp(38f)),
            searchBox.paddingBottom,
        )
        val clearBtn = TextView(ctx).apply {
            text = "✕"
            textSize = 15f
            setTextColor(iconColor)
            gravity = Gravity.CENTER
            visibility = if (searchBox.text.isNullOrEmpty()) View.GONE else View.VISIBLE
            setPadding(dp(10f), dp(6f), dp(12f), dp(6f))
            setOnClickListener { searchBox.setText("") }
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.MATCH_PARENT,
                Gravity.END or Gravity.CENTER_VERTICAL,
            )
        }
        searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                clearBtn.visibility = if (s.isNullOrEmpty()) View.GONE else View.VISIBLE
            }
            override fun afterTextChanged(s: Editable?) {}
        })
        container.addView(searchBox)
        container.addView(clearBtn)
        return container
    }
}
