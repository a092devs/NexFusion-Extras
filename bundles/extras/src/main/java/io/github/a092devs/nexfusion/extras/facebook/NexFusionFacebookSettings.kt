package io.github.a092devs.nexfusion.extras.facebook

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.Window
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-app NexFusion settings UI for Facebook, styled to match Facebook's native Light/Dark UI
 * (Facebook Blue #1877F2, card surfaces #FFFFFF / #242526, window #F0F2F5 / #18191A).
 * Opened by long-pressing the Facebook logo / Home tab or Menu tab.
 */
internal object NexFusionFacebookSettings {
    private const val PREF_FILE = "nexfusion_fb_runtime_toggles"
    private const val FB_BLUE = 0xFF1877F2.toInt()

    data class ToggleEntry(
        val key: String,
        val title: String,
        val description: String,
        val category: String,
        val onChanged: ((Boolean) -> Unit)? = null,
    )

    private val entries = CopyOnWriteArrayList<ToggleEntry>()
    private val hookInstalled = AtomicBoolean(false)

    @Volatile
    private var appRef: Application? = null

    fun registerToggle(
        key: String,
        title: String,
        description: String,
        category: String = "General",
        onChanged: ((Boolean) -> Unit)? = null,
    ) {
        if (entries.none { it.key == key }) {
            entries.add(ToggleEntry(key, title, description, category, onChanged))
        }
    }

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_FILE, Context.MODE_PRIVATE)

    fun isEnabled(context: Context?, key: String, default: Boolean = true): Boolean {
        val ctx = context ?: appRef ?: return default
        return prefs(ctx).getBoolean(key, default)
    }

    fun setEnabled(context: Context, key: String, enabled: Boolean) {
        prefs(context).edit().putBoolean(key, enabled).apply()
        entries.firstOrNull { it.key == key }?.onChanged?.invoke(enabled)
    }

    fun ensureEntryPointHook(context: Context? = null) {
        if (context != null && appRef == null) {
            appRef = context as? Application ?: context.applicationContext as? Application
        }
        if (!hookInstalled.compareAndSet(false, true)) return

        runCatching {
            val handler = Handler(Looper.getMainLooper())
            var pendingHold: Runnable? = null
            var downX = 0f
            var downY = 0f

            val dispatchTouch = Activity::class.java.getDeclaredMethod(
                "dispatchTouchEvent",
                MotionEvent::class.java,
            ).apply { isAccessible = true }

            XposedBridge.hookMethod(
                dispatchTouch,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        if (appRef == null) appRef = activity.application
                        val ev = param.args.firstOrNull() as? MotionEvent ?: return
                        when (ev.actionMasked) {
                            MotionEvent.ACTION_DOWN -> {
                                pendingHold?.let { handler.removeCallbacks(it) }
                                pendingHold = null
                                val decor = activity.window?.decorView ?: return
                                val hit = findMatchingTargetAt(decor, ev.rawX, ev.rawY) ?: return
                                downX = ev.rawX
                                downY = ev.rawY
                                val hold = Runnable {
                                    pendingHold = null
                                    if (!activity.isFinishing && !activity.isDestroyed) {
                                        hit.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                                        showSettingsDialog(activity)
                                    }
                                }
                                pendingHold = hold
                                handler.postDelayed(hold, ViewConfiguration.getLongPressTimeout().toLong().coerceAtLeast(450L))
                            }
                            MotionEvent.ACTION_MOVE -> {
                                val slop = ViewConfiguration.get(activity).scaledTouchSlop
                                if (kotlin.math.abs(ev.rawX - downX) > slop || kotlin.math.abs(ev.rawY - downY) > slop) {
                                    pendingHold?.let { handler.removeCallbacks(it) }
                                    pendingHold = null
                                }
                            }
                            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                pendingHold?.let { handler.removeCallbacks(it) }
                                pendingHold = null
                            }
                        }
                    }
                },
            )
        }.onFailure {
            PatcherLog.info(it) { "Facebook: NexFusion settings entry hook skipped" }
        }
    }

    private fun findMatchingTargetAt(root: View, rawX: Float, rawY: Float): View? {
        val targets = listOf("facebook", "home", "menu", "bookmarks", "news feed", "profile")
        val loc = IntArray(2)
        fun dfs(view: View, depth: Int): View? {
            if (depth > 40 || view.visibility != View.VISIBLE) return null
            view.getLocationOnScreen(loc)
            val l = loc[0]
            val t = loc[1]
            val r = l + view.width
            val b = t + view.height
            if (rawX < l || rawX > r || rawY < t || rawY > b) return null
            if (view is ViewGroup) {
                for (i in view.childCount - 1 downTo 0) {
                    val childMatch = dfs(view.getChildAt(i), depth + 1)
                    if (childMatch != null) return childMatch
                }
            }
            val desc = view.contentDescription?.toString()?.lowercase().orEmpty()
            if (desc.isNotEmpty() && targets.any { desc.contains(it) }) {
                return view
            }
            return null
        }
        return dfs(root, 0)
    }

    @SuppressLint("SetTextI18n")
    fun showSettingsDialog(activity: Activity) {
        val isDark = (activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        val surfaceBg = if (isDark) 0xFF18191A.toInt() else Color.WHITE
        val cardBg = if (isDark) 0xFF242526.toInt() else 0xFFF0F2F5.toInt()
        val rippleColor = if (isDark) 0x33FFFFFF else 0x1A000000
        val textPrimary = if (isDark) 0xFFE4E6EB.toInt() else 0xFF050505.toInt()
        val textSecondary = if (isDark) 0xFFB0B3B8.toInt() else 0xFF65676B.toInt()
        val dividerColor = if (isDark) 0xFF3E4042.toInt() else 0xFFE4E6EB.toInt()

        fun dp(v: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            v.toFloat(),
            activity.resources.displayMetrics,
        ).toInt()

        val dialog = Dialog(activity)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setCancelable(true)
        dialog.setCanceledOnTouchOutside(true)

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(activity, 0.80f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(surfaceBg)
                cornerRadius = dp(20).toFloat()
            }
            setPadding(dp(20), dp(20), dp(20), dp(16))
        }

        val header = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), 0, dp(4), dp(12))
        }
        val titleCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        titleCol.addView(TextView(activity).apply {
            text = "NexFusion • Facebook Settings"
            textSize = 18f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        titleCol.addView(TextView(activity).apply {
            text = "Long-press Facebook logo, Menu, or Home anytime to open"
            textSize = 12f
            setTextColor(textSecondary)
            setPadding(0, dp(2), 0, 0)
        })
        header.addView(titleCol)

        val restartBtn = TextView(activity).apply {
            text = "Restart"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = RippleDrawable(
                ColorStateList.valueOf(0x33FFFFFF),
                GradientDrawable().apply {
                    setColor(FB_BLUE)
                    cornerRadius = dp(12).toFloat()
                },
                null,
            )
            setPadding(dp(12), dp(7), dp(12), dp(7))
            setOnClickListener {
                Toast.makeText(activity, "Restarting Facebook…", Toast.LENGTH_SHORT).show()
                Handler(Looper.getMainLooper()).postDelayed({
                    val launch = activity.packageManager.getLaunchIntentForPackage(activity.packageName)
                    if (launch != null) {
                        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        activity.startActivity(launch)
                    }
                    android.os.Process.killProcess(android.os.Process.myPid())
                }, 250L)
            }
        }
        header.addView(restartBtn)
        root.addView(header)

        val scroll = ScrollView(activity).apply {
            isVerticalScrollBarEnabled = false
        }
        val content = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
        }

        val grouped = entries.groupBy { it.category }
        if (grouped.isEmpty()) {
            val emptyCard = LinearLayout(activity).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(cardBg)
                    cornerRadius = dp(14).toFloat()
                }
                setPadding(dp(16), dp(16), dp(16), dp(16))
            }
            emptyCard.addView(TextView(activity).apply {
                text = "No configurable patches active"
                textSize = 15f
                setTextColor(textPrimary)
            })
            emptyCard.addView(TextView(activity).apply {
                text = "Enable Facebook patches in NexFusion Manager to manage them here."
                textSize = 12f
                setTextColor(textSecondary)
                setPadding(0, dp(2), 0, 0)
            })
            content.addView(emptyCard)
        } else {
            grouped.entries.forEachIndexed { secIdx, (category, items) ->
                content.addView(TextView(activity).apply {
                    text = category.uppercase()
                    textSize = 11f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(FB_BLUE)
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

                items.forEachIndexed { idx, entry ->
                    val rowBg = RippleDrawable(
                        ColorStateList.valueOf(rippleColor),
                        ColorDrawable(Color.TRANSPARENT),
                        ColorDrawable(Color.WHITE),
                    )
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
                        layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    textCol.addView(TextView(activity).apply {
                        text = entry.title
                        textSize = 15f
                        setTextColor(textPrimary)
                    })
                    textCol.addView(TextView(activity).apply {
                        text = entry.description
                        textSize = 12f
                        setTextColor(textSecondary)
                        setPadding(0, dp(2), 0, 0)
                    })
                    row.addView(textCol)

                    val toggle = Switch(activity).apply {
                        isChecked = isEnabled(activity, entry.key, default = true)
                        setPadding(dp(10), 0, 0, 0)
                        thumbTintList = ColorStateList(
                            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                            intArrayOf(FB_BLUE, if (isDark) 0xFFB0B0B0.toInt() else 0xFFFAFAFA.toInt()),
                        )
                        trackTintList = ColorStateList(
                            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                            intArrayOf(Color.argb(120, Color.red(FB_BLUE), Color.green(FB_BLUE), Color.blue(FB_BLUE)), dividerColor),
                        )
                        setOnCheckedChangeListener { _, checked ->
                            setEnabled(activity, entry.key, checked)
                        }
                    }
                    row.addView(toggle)
                    row.setOnClickListener { toggle.isChecked = !toggle.isChecked }
                    groupCard.addView(row)

                    if (idx < items.lastIndex) {
                        groupCard.addView(View(activity).apply {
                            setBackgroundColor(dividerColor)
                            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply {
                                marginStart = dp(14)
                                marginEnd = dp(14)
                            }
                        })
                    }
                }
                content.addView(groupCard)
            }
        }

        scroll.addView(content)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
        )

        val closeBtn = TextView(activity).apply {
            text = "Close"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textSecondary)
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(10))
            background = RippleDrawable(
                ColorStateList.valueOf(rippleColor),
                null,
                GradientDrawable().apply {
                    setColor(Color.WHITE)
                    cornerRadius = dp(12).toFloat()
                },
            )
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(
            closeBtn,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(10)
            },
        )

        dialog.setContentView(root)
        dialog.window?.apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setLayout((activity.resources.displayMetrics.widthPixels * 0.90f).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        dialog.show()
    }
}
