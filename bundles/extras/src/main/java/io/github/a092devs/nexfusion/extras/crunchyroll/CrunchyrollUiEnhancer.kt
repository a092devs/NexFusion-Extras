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

    fun dp(ctx: Context, v: Float): Int = (v * ctx.resources.displayMetrics.density).toInt()
    fun dpf(ctx: Context, v: Float): Float = v * ctx.resources.displayMetrics.density

    fun setupControls(
        activity: Activity,
        controlsLayout: ViewGroup,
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
