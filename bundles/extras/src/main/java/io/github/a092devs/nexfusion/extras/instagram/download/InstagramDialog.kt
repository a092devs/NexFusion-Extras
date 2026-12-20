package io.github.a092devs.nexfusion.extras.instagram.download

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Context
import android.content.DialogInterface
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import java.lang.reflect.Field
import java.lang.reflect.Method

// Ported from crimera/piko (GPL-3.0) via this repository's Piko bundle (see NOTICE).

/**
 * Shows a menu in Instagram's own dialog, like Piko's download options, or in a modern
 * theme-aware NexFusion card dialog when rich layout is requested or the native builder is unavailable.
 */
internal class InstagramDialog(
    private val build: Method?,
    private val title: Field?,
    private val cancelable: Method?,
    private val canceledOnTouchOutside: Method?,
    private val negativeButton: Method?,
    private val menuBottomCorners: Field?,
    private val log: (String) -> Unit,
) {
    data class RichOption(
        val label: String,
        val subtitle: String? = null,
        val accent: Boolean = false,
        val checked: Boolean? = null,
        val onCheckedChange: ((Boolean) -> Unit)? = null,
        val onClick: () -> Unit = {},
    )

    data class RichSection(
        val title: String,
        val items: List<RichOption>,
    )

    private val builderClass = build?.declaringClass
    private val constructor = builderClass?.runCatching { getDeclaredConstructor(Context::class.java) }?.getOrNull()
    private val menu = builderClass?.declaredMethods?.singleOrNull { method ->
        method.returnType == Void.TYPE && method.parameterTypes.contentEquals(
            arrayOf(DialogInterface.OnClickListener::class.java, Array<CharSequence>::class.java)
        )
    }

    init {
        listOfNotNull(build, cancelable, canceledOnTouchOutside, negativeButton, menu, constructor, title, menuBottomCorners)
            .forEach { it.isAccessible = true }
    }

    fun show(activity: Activity, title: String, options: List<Pair<String, () -> Unit>>) {
        val labels = options.map { it.first }.toTypedArray<CharSequence>()
        val onClick = DialogInterface.OnClickListener { _, which ->
            runAction(activity, options[which].first, options[which].second)
        }
        val dialog = runCatching { native(activity, title, labels, onClick) }
            .onFailure { log("Instagram's dialog failed, showing a theme-aware plain one: $it") }
            .getOrNull()
            ?: run {
                val isDark = isDarkMode(activity)
                val themeRes = if (isDark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert
                AlertDialog.Builder(activity, themeRes)
                    .setTitle(title)
                    .setItems(labels, onClick)
                    .setNegativeButton(CLOSE) { dialog, _ -> dialog.dismiss() }
                    .create()
            }
        dialog.show()
    }

    fun showRich(
        activity: Activity,
        titleText: String,
        subtitleText: String?,
        sections: List<RichSection>,
        onDismiss: (() -> Unit)? = null,
    ) {
        val palette = DialogLayoutHelper.appNativePalette(
            context = activity,
            bgLight = 0xFFFFFFFF.toInt(), bgDark = 0xFF18191B.toInt(),
            cardLight = 0xFFF3F4F6.toInt(), cardDark = 0xFF24262A.toInt(),
            headerLight = 0xFF0095F6.toInt(), headerDark = 0xFF24262A.toInt(),
            textPriLight = 0xFF111827.toInt(), textPriDark = 0xFFF5F5F7.toInt(),
            textSecLight = 0xFF6B7280.toInt(), textSecDark = 0xFFA1A7B3.toInt(),
            accentLight = 0xFF0095F6.toInt(), accentDark = 0xFF0095F6.toInt(),
            dividerLight = 0xFFE5E7EB.toInt(), dividerDark = 0xFF2F3237.toInt(),
        )
        val isDark = palette.isDark
        val surfaceBg = palette.bgColor
        val cardBg = palette.cardColor
        val rippleColor = if (isDark) Color.argb(51, 255, 255, 255) else Color.argb(26, 0, 0, 0)
        val titleColor = palette.textPrimary
        val subColor = palette.textSecondary
        val sectionColor = palette.textSecondary
        val accentColor = palette.accent
        val dividerColor = palette.dividerColor

        fun dp(v: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            v.toFloat(),
            activity.resources.displayMetrics,
        ).toInt()

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(activity, 0.85f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(surfaceBg)
                cornerRadius = dp(24).toFloat()
            }
            clipToOutline = true
        }

        // Edge-to-edge NexFusion header (matches WhatsApp & Telegram)
        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(18), dp(20), dp(14))
            setBackgroundColor(palette.headerBg)
        }
        header.addView(TextView(activity).apply {
            text = titleText
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        if (!subtitleText.isNullOrBlank()) {
            header.addView(TextView(activity).apply {
                text = subtitleText
                textSize = 12.5f
                setTextColor(0xCCFFFFFF.toInt())
                setPadding(0, dp(2), 0, 0)
            })
        }
        root.addView(header)

        // Scrollable sections
        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(16))
        }
        content.addView(DialogLayoutHelper.createHintBanner(activity, palette))

        for ((secIdx, sec) in sections.withIndex()) {
            if (sec.items.isEmpty()) continue
            content.addView(TextView(activity).apply {
                text = sec.title.uppercase()
                textSize = 11f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(sectionColor)
                letterSpacing = 0.06f
                setPadding(dp(6), if (secIdx == 0) dp(2) else dp(12), dp(6), dp(6))
            })

            val groupCard = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(cardBg)
                    cornerRadius = dp(14).toFloat()
                }
                clipToOutline = true
            }

            sec.items.forEachIndexed { idx, item ->
                val rowBg = RippleDrawable(
                    ColorStateList.valueOf(rippleColor),
                    ColorDrawable(Color.TRANSPARENT),
                    ColorDrawable(Color.WHITE),
                )
                val isToggle = item.checked != null && item.onCheckedChange != null
                val row = LinearLayout(activity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    background = rowBg
                    isClickable = true
                    isFocusable = true
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                }
                val textCol = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        0,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
                }
                val infoDetail = item.subtitle?.takeIf { it.isNotBlank() }
                val titleView = TextView(activity).apply {
                    text = item.label
                    textSize = 15f
                    if (item.accent) setTypeface(typeface, Typeface.BOLD)
                    setTextColor(if (item.accent) accentColor else titleColor)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    )
                }
                textCol.addView(titleView)
                if (!item.subtitle.isNullOrBlank()) {
                    textCol.addView(TextView(activity).apply {
                        text = item.subtitle
                        textSize = 12f
                        setTextColor(subColor)
                        setPadding(0, dp(2), 0, 0)
                    })
                }
                row.addView(textCol)
                if (infoDetail != null) {
                    row.setOnLongClickListener {
                        DialogLayoutHelper.showDetailDialog(
                            activity = activity,
                            palette = palette,
                            typeface = android.graphics.Typeface.DEFAULT,
                            title = item.label,
                            detail = infoDetail,
                            closeLabel = CLOSE,
                        )
                        true
                    }
                }
                if (isToggle) {
                    val toggle = Switch(activity).apply {
                        isChecked = item.checked == true
                        setPadding(dp(10), 0, 0, 0)
                        thumbTintList = ColorStateList(
                            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                            intArrayOf(accentColor, subColor),
                        )
                        trackTintList = ColorStateList(
                            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                            intArrayOf(Color.argb(120, Color.red(accentColor), Color.green(accentColor), Color.blue(accentColor)), dividerColor),
                        )
                        setOnCheckedChangeListener { _, isChecked ->
                            runAction(activity, item.label) {
                                item.onCheckedChange?.invoke(isChecked)
                            }
                        }
                    }
                    row.addView(toggle)
                    row.setOnClickListener {
                        toggle.isChecked = !toggle.isChecked
                    }
                } else {
                    row.setOnClickListener {
                        dialog.dismiss()
                        runAction(activity, item.label, item.onClick)
                    }
                }
                groupCard.addView(row)
                if (idx < sec.items.lastIndex) {
                    groupCard.addView(View(activity).apply {
                        setBackgroundColor(dividerColor)
                        layoutParams = LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            dp(1).coerceAtLeast(1),
                        ).apply {
                            marginStart = dp(14)
                            marginEnd = dp(14)
                        }
                    })
                }
            }
            content.addView(groupCard)
        }
        scroll.addView(content)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f,
            ),
        )

        // Bottom pill button bar (matches WhatsApp & Telegram: Close + Restart Instagram)
        val btnBar = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dp(18), dp(12), dp(18), dp(18))
            setBackgroundColor(surfaceBg)
        }
        val closeBtn = TextView(activity).apply {
            text = CLOSE
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(titleColor)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = RippleDrawable(
                ColorStateList.valueOf(rippleColor),
                GradientDrawable().apply {
                    setColor(cardBg)
                    cornerRadius = dp(20).toFloat()
                },
                GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(20).toFloat()
                },
            )
            setOnClickListener { dialog.dismiss() }
        }
        val restartBtn = TextView(activity).apply {
            text = "Restart Instagram"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(20), dp(10), dp(20), dp(10))
            background = RippleDrawable(
                ColorStateList.valueOf(rippleColor),
                GradientDrawable().apply {
                    setColor(accentColor)
                    cornerRadius = dp(20).toFloat()
                },
                GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(20).toFloat()
                },
            )
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(10) }
            setOnClickListener {
                val launch = activity.packageManager.getLaunchIntentForPackage(activity.packageName)
                if (launch != null) {
                    launch.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    activity.startActivity(launch)
                }
                activity.finishAffinity()
                kotlin.system.exitProcess(0)
            }
        }
        btnBar.addView(closeBtn)
        btnBar.addView(restartBtn)
        root.addView(btnBar)

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            DialogLayoutHelper.applyResponsiveWindowWidth(this, activity)
        }
        if (onDismiss != null) {
            dialog.setOnDismissListener { onDismiss() }
        }
        dialog.show()
    }

    fun showConfirm(
        activity: Activity,
        titleText: String,
        subtitleText: String?,
        confirmText: String,
        cancelText: String = "Cancel",
        onConfirm: () -> Unit,
        onDismiss: (() -> Unit)? = null,
    ) {
        val isDark = isDarkMode(activity)
        val surfaceBg = if (isDark) Color.parseColor("#18191B") else Color.parseColor("#FFFFFF")
        val cancelBg = if (isDark) Color.parseColor("#24262A") else Color.parseColor("#F3F4F6")
        val rippleColor = if (isDark) Color.parseColor("#33FFFFFF") else Color.parseColor("#1A000000")
        val titleColor = if (isDark) Color.parseColor("#F5F5F7") else Color.parseColor("#111827")
        val subColor = if (isDark) Color.parseColor("#A1A7B3") else Color.parseColor("#6B7280")
        val accentColor = Color.parseColor("#0095F6")

        fun dp(v: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            v.toFloat(),
            activity.resources.displayMetrics,
        ).toInt()

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(activity, 0.80f).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(18))
            background = GradientDrawable().apply {
                setColor(surfaceBg)
                cornerRadius = dp(20).toFloat()
            }
        }

        root.addView(TextView(activity).apply {
            text = titleText
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(titleColor)
        })

        if (!subtitleText.isNullOrBlank()) {
            root.addView(TextView(activity).apply {
                text = subtitleText
                textSize = 13f
                setTextColor(subColor)
                setPadding(0, dp(4), 0, 0)
            })
        }

        val btnRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(18)
            }
        }

        fun makeButton(label: String, bgColor: Int, fgColor: Int, onTap: () -> Unit): TextView =
            TextView(activity).apply {
                text = label
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(fgColor)
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(12), dp(12), dp(12))
                isClickable = true
                isFocusable = true
                val shape = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = dp(12).toFloat()
                }
                background = RippleDrawable(
                    ColorStateList.valueOf(rippleColor),
                    shape,
                    shape,
                )
                setOnClickListener { onTap() }
            }

        btnRow.addView(
            makeButton(cancelText, cancelBg, titleColor) { dialog.dismiss() },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(6)
            },
        )
        btnRow.addView(
            makeButton(confirmText, accentColor, Color.WHITE) {
                dialog.dismiss()
                runAction(activity, confirmText, onConfirm)
            },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(6)
            },
        )

        root.addView(btnRow)
        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            val width = (activity.resources.displayMetrics.widthPixels * 0.86f).toInt()
            setLayout(width, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        if (onDismiss != null) {
            dialog.setOnDismissListener { onDismiss() }
        }
        dialog.show()
    }

    private fun runAction(activity: Activity, label: String, action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            log("$label failed: ${e.stackTraceToString().take(1500)}")
            Toast.makeText(activity, "$label failed", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isDarkMode(activity: Activity): Boolean =
        (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    private fun native(
        activity: Activity,
        titleText: String,
        labels: Array<CharSequence>,
        onClick: DialogInterface.OnClickListener,
    ): Dialog? {
        if (build == null || constructor == null || menu == null) return null
        val builder = constructor.newInstance(activity)
        title?.set(builder, titleText)
        menu.invoke(builder, onClick, labels)
        negativeButton?.invoke(builder, DialogInterface.OnClickListener { dialog, _ -> dialog.dismiss() }, CLOSE)
        cancelable?.invoke(builder, true)
        canceledOnTouchOutside?.invoke(builder, true)
        val dialog = build.invoke(builder) as Dialog
        if (negativeButton != null) clearMenuBottomCorners(dialog)
        return dialog
    }

    /**
     * The builder rounds the last menu row even when the close button follows it.
     */
    private fun clearMenuBottomCorners(dialog: Dialog) {
        val field = menuBottomCorners ?: return
        runCatching {
            val adapter = dialog.findViewById<ListView>(android.R.id.list)?.adapter ?: return
            if (field.declaringClass.isInstance(adapter)) field.setBoolean(adapter, false)
        }.onFailure { log("could not clear the menu corners: $it") }
    }

    private companion object {
        const val CLOSE = "Close"
    }
}
