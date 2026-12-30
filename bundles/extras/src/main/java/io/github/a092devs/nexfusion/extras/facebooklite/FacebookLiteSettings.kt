package io.github.a092devs.nexfusion.extras.facebooklite

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import app.fblite.extension.settings.MorpheLog
import app.fblite.extension.settings.MorpheSettings
import app.fblite.extension.settings.PatchedFeatures
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import io.github.a092devs.nexfusion.extras.common.SafeModeGuard
import java.lang.ref.WeakReference
import kotlin.system.exitProcess

/**
 * In-app NexFusion settings dialog for Facebook Lite, the runtime counterpart of the upstream
 * "Morphe settings" screen (which is a manifest activity opened from a static shortcut).
 *
 * It is opened from the launcher long-press shortcut (pushed dynamically by [FacebookLiteRuntime])
 * or by long-pressing a Home / Menu style tab. Video and ads switches only appear when the
 * matching NexFusion patch is enabled, like upstream's PatchedFeatures gating.
 */
internal object FacebookLiteSettings {
    private var activeDialogRef: WeakReference<AlertDialog>? = null
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    fun show(context: Context) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { show(context) }
            return
        }
        val prev = activeDialogRef?.get()
        if (prev != null && prev.isShowing) return
        val ctx = context as? Activity ?: return

        val isDark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val bgColor = if (isDark) Color.parseColor("#18191A") else Color.parseColor("#F0F2F5")
        val cardColor = if (isDark) Color.parseColor("#242526") else Color.WHITE
        val textColor = if (isDark) Color.parseColor("#E4E6EB") else Color.parseColor("#050505")
        val subColor = if (isDark) Color.parseColor("#B0B3B8") else Color.parseColor("#65676B")
        val accentColor = Color.parseColor("#1877F2")
        val chipColor = if (isDark) Color.parseColor("#2A2B2D") else Color.parseColor("#E4E6EB")
        val tintColor = if (isDark) Color.parseColor("#24324F") else Color.parseColor("#E7EFFE")
        val dividerColor = if (isDark) Color.parseColor("#303030") else Color.parseColor("#E4E6EB")

        fun dp(v: Int): Int = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            v.toFloat(),
            ctx.resources.displayMetrics,
        ).toInt()

        val prefs = ctx.getSharedPreferences(MorpheSettings.PREFERENCES, Context.MODE_PRIVATE)
        val versionName = runCatching {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName
        }.getOrNull()

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgColor)
            setPadding(dp(16), dp(16), dp(16), dp(12))
        }

        root.addView(TextView(ctx).apply {
            text = "NexFusion patches"
            setTextColor(textColor)
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
        })
        root.addView(TextView(ctx).apply {
            text = if (versionName != null) "Facebook Lite $versionName" else "Facebook Lite"
            setTextColor(subColor)
            textSize = 12f
            setPadding(0, dp(2), 0, dp(10))
        })

        val scroll = ScrollView(ctx).apply { isVerticalScrollBarEnabled = false }
        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f),
        )

        fun makeCard(): LinearLayout = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(14).toFloat()
            }
            setPadding(dp(14), dp(4), dp(14), dp(4))
        }

        fun addHeader(title: String) {
            list.addView(TextView(ctx).apply {
                text = title
                setTextColor(accentColor)
                textSize = 12f
                setTypeface(null, Typeface.BOLD)
                letterSpacing = 0.08f
                setPadding(dp(4), dp(12), dp(4), dp(4))
            })
        }

        fun addCard(card: LinearLayout) {
            list.addView(
                card,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ),
            )
        }

        fun addDivider(card: LinearLayout) {
            card.addView(
                View(ctx).apply { setBackgroundColor(dividerColor) },
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1)),
            )
        }

        /** Adds a switch row when its patch is enabled. Returns the switch, or null when left out. */
        fun addToggle(
            card: LinearLayout,
            key: String,
            title: String,
            description: String,
            onChange: (Boolean) -> Unit = {},
        ): Switch? {
            if (!PatchedFeatures.allowed(key)) return null
            if (card.childCount > 0) addDivider(card)
            val current = prefs.getBoolean(key, MorpheSettings.defaultValue(key))
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(10), 0, dp(10))
            }
            val textCol = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            textCol.addView(TextView(ctx).apply {
                text = title
                setTextColor(textColor)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            })
            textCol.addView(TextView(ctx).apply {
                text = description
                setTextColor(subColor)
                textSize = 11.5f
            })
            row.addView(textCol, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            val toggle = Switch(ctx).apply { isChecked = current }
            toggle.setOnCheckedChangeListener { _, checked ->
                val old = prefs.getBoolean(key, MorpheSettings.defaultValue(key))
                prefs.edit().putBoolean(key, checked).apply()
                runCatching {
                    SafeModeGuard.recordToggleChange(
                        context = ctx,
                        namespace = "facebooklite",
                        prefKey = key,
                        oldValue = old,
                        newValue = checked,
                        label = title,
                    )
                }
                onChange(checked)
            }
            row.addView(toggle)
            row.setOnClickListener { toggle.toggle() }
            card.addView(row)
            return toggle
        }

        // ---- Appearance: font scale -------------------------------------------------------------
        addHeader("APPEARANCE")
        val fontCard = makeCard()
        var percent = MorpheSettings.fontScalePercent(ctx)
        val preview = TextView(ctx).apply {
            text = "Feed text will look like this."
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * percent / 100f)
        }
        val valueLabel = TextView(ctx).apply {
            text = "$percent%"
            setTextColor(accentColor)
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(tintColor)
                cornerRadius = dp(12).toFloat()
            }
        }
        val fontTitleRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(12), dp(2), dp(2))
        }
        fontTitleRow.addView(LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            addView(TextView(ctx).apply {
                text = "Font size"
                setTextColor(textColor)
                textSize = 14f
                setTypeface(null, Typeface.BOLD)
            })
            addView(TextView(ctx).apply {
                text = "Scales Facebook Lite's text relative to the system font size. The app lays itself out for it on restart."
                setTextColor(subColor)
                textSize = 11.5f
            })
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        fontTitleRow.addView(valueLabel)
        fontCard.addView(fontTitleRow)

        fontCard.addView(preview, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { setMargins(dp(4), dp(6), dp(4), dp(2)) })

        val seek = SeekBar(ctx).apply {
            max = (MorpheSettings.MAX_PERCENT - MorpheSettings.MIN_PERCENT) / MorpheSettings.STEP_PERCENT
            progress = (percent - MorpheSettings.MIN_PERCENT) / MorpheSettings.STEP_PERCENT
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    percent = MorpheSettings.MIN_PERCENT + progress * MorpheSettings.STEP_PERCENT
                    valueLabel.text = "$percent%"
                    preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f * percent / 100f)
                }

                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        fontCard.addView(
            seek,
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )
        val ends = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(6), 0, dp(6), dp(4))
        }
        ends.addView(TextView(ctx).apply {
            text = "${MorpheSettings.MIN_PERCENT}%"
            setTextColor(subColor)
            textSize = 11f
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        ends.addView(TextView(ctx).apply {
            text = "${MorpheSettings.MAX_PERCENT}%"
            setTextColor(subColor)
            textSize = 11f
            gravity = Gravity.END
        }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        fontCard.addView(ends)

        val fontButtons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(4), 0, dp(8))
        }
        fontButtons.addView(TextView(ctx).apply {
            text = "Default"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accentColor)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(chipColor)
                cornerRadius = dp(16).toFloat()
            }
            setOnClickListener {
                seek.progress = (MorpheSettings.DEFAULT_PERCENT - MorpheSettings.MIN_PERCENT) / MorpheSettings.STEP_PERCENT
            }
        })
        fontButtons.addView(TextView(ctx).apply {
            text = "Apply and restart"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            background = GradientDrawable().apply {
                setColor(accentColor)
                cornerRadius = dp(16).toFloat()
            }
            setOnClickListener {
                MorpheSettings.setFontScalePercent(ctx, percent)
                Toast.makeText(ctx, "Restarting…", Toast.LENGTH_SHORT).show()
                val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                if (launch != null && launch.component != null) {
                    ctx.startActivity(Intent.makeRestartActivityTask(launch.component))
                }
                exitProcess(0)
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginStart = dp(8) })
        fontCard.addView(fontButtons)
        addCard(fontCard)

        // ---- Downloads --------------------------------------------------------------------------
        val downloadsCard = makeCard()
        var qualityToggle: Switch? = null
        val downloadToggle = addToggle(
            downloadsCard,
            MorpheSettings.VIDEO_DOWNLOAD,
            "Download videos",
            "Shows a download button on playing videos and reels. Saved to Movies/Facebook Lite.",
            onChange = { checked -> qualityToggle?.alpha = if (checked) 1f else 0.5f },
        )
        qualityToggle = addToggle(
            downloadsCard,
            MorpheSettings.ASK_DOWNLOAD_QUALITY,
            "Choose quality",
            "Asks for the quality (HD, SD...) on each download. Off: always saves the highest quality.",
        )
        qualityToggle?.alpha = if (downloadToggle?.isChecked == true) 1f else 0.5f
        addToggle(
            downloadsCard,
            MorpheSettings.AUTO_NEXT_REEL,
            "Auto next reel",
            "Moves on to the next reel when one ends, instead of playing it again.",
        )
        if (downloadsCard.childCount > 0) {
            addHeader("DOWNLOADS")
            addCard(downloadsCard)
        }

        // ---- Video player -----------------------------------------------------------------------
        val videoCard = makeCard()
        addToggle(
            videoCard,
            MorpheSettings.SHORT_VIDEO_CONTROLS,
            "Seek bar for short videos",
            "Shows a seek bar and back/forward 10 second buttons on reels and videos when the app's own controls are hidden.",
        )
        addToggle(
            videoCard,
            MorpheSettings.DOUBLE_TAP_SEEK,
            "Double tap to seek",
            "Double tap the left or right side to go back or forward 10 seconds. The middle is left to the app.",
        )
        addToggle(
            videoCard,
            MorpheSettings.HIDE_OVER_COMMENTS,
            "Hide buttons over comments",
            "Hides the download button and seek bar while comments or a menu cover the video.",
        )
        if (videoCard.childCount > 0) {
            addHeader("VIDEO PLAYER")
            addCard(videoCard)
        }

        // ---- Ads --------------------------------------------------------------------------------
        val adsCard = makeCard()
        addToggle(
            adsCard,
            MorpheSettings.REELS_HIDE_ADS,
            "Remove sponsored reels",
            "Moves past sponsored reels and video ads. One may show for a moment first.",
        )
        addToggle(
            adsCard,
            MorpheSettings.STORIES_HIDE_ADS,
            "Skip sponsored stories",
            "Moves past sponsored stories automatically. No download button shows on them.",
        )
        if (adsCard.childCount > 0) {
            addHeader("ADS")
            addCard(adsCard)
        }

        // ---- Creator profiles -------------------------------------------------------------------
        val profilesCard = makeCard()
        addToggle(
            profilesCard,
            MorpheSettings.PROFILE_WHEN_NO_REELS,
            "Open profile when no reels",
            "When a creator's Reels page says \"No reels yet\", jumps to their main profile.",
        )
        addToggle(
            profilesCard,
            MorpheSettings.PROFILE_ALWAYS,
            "Skip creator's Reels page",
            "Tapping a creator's name in a reel opens their main profile, even when their Reels page has reels.",
        )
        if (profilesCard.childCount > 0) {
            addHeader("CREATOR PROFILES")
            addCard(profilesCard)
        }

        // ---- Troubleshooting --------------------------------------------------------------------
        val debugCard = makeCard()
        val debugOptions = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        val debugLogToggle = addToggle(
            debugCard,
            MorpheSettings.DEBUG_LOG,
            "Debug logging",
            "Writes a log file for bug reports. The log holds on-screen text, so keep it off unless needed.",
            onChange = { debugOptions.visibility = if (it) View.VISIBLE else View.GONE },
        )
        addToggle(
            debugOptions,
            MorpheSettings.DEBUG_ADS,
            "Ads and sponsored items",
            "How Facebook loads ads in the feed, Reels and Marketplace, and what was hidden.",
        )
        addToggle(
            debugOptions,
            MorpheSettings.DEBUG_VIEWS,
            "Views and layout",
            "Every view of the current reel or video with its size and position.",
        )
        addToggle(
            debugOptions,
            MorpheSettings.DEBUG_PLAYER,
            "Player buttons",
            "Seek bar, double tap, speaker button, and when buttons hide over comments.",
        )
        addToggle(
            debugOptions,
            MorpheSettings.DEBUG_VIDEO,
            "Videos and downloads",
            "Where video files come from, quality options and downloads.",
        )
        addToggle(
            debugOptions,
            MorpheSettings.DEBUG_STORIES,
            "Stories and profiles",
            "Story headers and ads, and the creator profile redirect.",
        )
        addToggle(
            debugOptions,
            MorpheSettings.DEBUG_APP,
            "Screens and app",
            "Which screen is open and your switches at the start of each session.",
        )
        debugOptions.visibility = if (debugLogToggle?.isChecked == true) View.VISIBLE else View.GONE
        debugCard.addView(debugOptions)

        val logButtons = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(6), 0, dp(8))
        }
        logButtons.addView(TextView(ctx).apply {
            text = "Save to Downloads"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accentColor)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                setColor(chipColor)
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener {
                runCatching {
                    val path = MorpheLog.saveToDownloads(ctx)
                    Toast.makeText(
                        ctx,
                        if (path == null) "The log is empty" else "Saved: $path",
                        Toast.LENGTH_LONG,
                    ).show()
                }.onFailure {
                    Toast.makeText(ctx, "Could not save: ${it.message}", Toast.LENGTH_LONG).show()
                }
            }
        })
        logButtons.addView(TextView(ctx).apply {
            text = "Clear log"
            textSize = 12f
            setTypeface(null, Typeface.BOLD)
            setTextColor(accentColor)
            setPadding(dp(12), dp(7), dp(12), dp(7))
            background = GradientDrawable().apply {
                setColor(chipColor)
                cornerRadius = dp(14).toFloat()
            }
            setOnClickListener {
                MorpheLog.clear(ctx)
                Toast.makeText(ctx, "Log cleared", Toast.LENGTH_SHORT).show()
            }
        }, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT,
            LinearLayout.LayoutParams.WRAP_CONTENT,
        ).apply { marginStart = dp(8) })
        debugCard.addView(logButtons)
        if (debugCard.childCount > 0) {
            addHeader("TROUBLESHOOTING")
            addCard(debugCard)
        }

        val footer = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10), 0, 0)
        }
        lateinit var dialog: AlertDialog
        footer.addView(TextView(ctx).apply {
            text = "Close"
            textSize = 14f
            setTypeface(null, Typeface.BOLD)
            setTextColor(textColor)
            setPadding(dp(20), dp(9), dp(20), dp(9))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(18).toFloat()
            }
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(footer)

        dialog = AlertDialog.Builder(ctx).setView(root).create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(bgColor)
            cornerRadius = dp(18).toFloat()
        })
        activeDialogRef = WeakReference(dialog)
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, ctx)
    }
}
