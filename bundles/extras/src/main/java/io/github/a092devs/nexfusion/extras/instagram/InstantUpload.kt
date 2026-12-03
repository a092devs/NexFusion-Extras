package io.github.a092devs.nexfusion.extras.instagram

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Outline
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.WindowInsets
import android.view.animation.OvershootInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Modifier

// Ported from somilkhan/Eclipse-2 (GPL-3.0).

private object InstantUploadHook {
    private const val VM_CLASS = "com.instagram.quicksnap.camera.domain.QuickSnapCameraViewModel"
    private const val PICK_REQUEST = 0x1E5A
    private const val PENDING_TTL_MS = 5 * 60 * 1000L
    private const val WATCH_MS = 300L
    private const val MAX_EDGE = 1440
    private val GREEN = Color.parseColor("#30D158")

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var pendingBitmap: Bitmap? = null

    @Volatile
    private var pendingSetAt = 0L

    @Volatile
    private var pickerOpen = false

    @Volatile
    private var lifecycleRegistered = false

    @Volatile
    private var quickSnapActiveAt = 0L

    @Volatile
    private var watchStartedAt = 0L

    private var chip: FrameLayout? = null
    private var preview: View? = null
    private var chipBtn: FrameLayout? = null
    private var chipIcon: View? = null
    private var chipThumb: ImageView? = null
    private var chipBadge: View? = null
    private var chipHost: Activity? = null
    private var watchHost: Activity? = null
    private var cameraViewId = 0

    private val watchRunnable = object : Runnable {
        override fun run() {
            val host = watchHost ?: return
            val hasCam = hasCameraView(host)
            val on = hasCam && quickSnapActiveAt >= watchStartedAt - 2000 && cameraOnScreen(host)
            if (on && (chip == null || chipHost != host)) injectChip(host)
            if (chip != null && chipHost == host) {
                val vis = if (on || pickerOpen) View.VISIBLE else View.GONE
                if (chip?.visibility != vis) chip?.visibility = vis
                if (preview != null && preview?.visibility != vis) preview?.visibility = vis
            }
            mainHandler.postDelayed(this, if (hasCam) WATCH_MS else 1000L)
        }
    }

    fun install(cl: ClassLoader) {
        hookSwap(cl)
        hookCameraOpen(cl)
        hookPickerResult()
    }

    private fun hookSwap(cl: ClassLoader) {
        val vm = XposedHelpers.findClassIfExists(VM_CLASS, cl) ?: run {
            PatcherLog.info { "NexFusion Instagram: QuickSnapCameraViewModel not found" }
            return
        }
        val binding = SwapBinding.resolve(vm, Context::class.java, Bitmap::class.java) ?: run {
            PatcherLog.info { "NexFusion Instagram: InstantUpload photo handoff unresolved" }
            return
        }
        binding.method.isAccessible = true
        XposedBridge.hookMethod(binding.method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!binding.accepts(param.args)) return
                if (pendingBitmap != null && System.currentTimeMillis() - pendingSetAt > PENDING_TTL_MS) {
                    pendingBitmap = null
                }
                val selected = pendingBitmap ?: return
                val secondary = if (binding.needsSecondary(param.args)) {
                    selected.copy(selected.config ?: Bitmap.Config.ARGB_8888, false)
                } else {
                    null
                }
                if (!binding.replace(param.args, selected, secondary)) return
                if (pendingBitmap === selected) pendingBitmap = null
                mainHandler.post { removeChip() }
            }
        })
        PatcherLog.info { "NexFusion Instagram: UploadInstantsFromGallery swap hooked" }
    }

    private class SwapBinding(
        val method: Method,
        private val bitmapType: Class<*>,
        private val secondaryBitmapIndex: Int,
        private val vmIndex: Int,
    ) {
        private val vmType: Class<*> = method.declaringClass

        fun accepts(args: Array<Any?>?): Boolean =
            args != null &&
                args.size == method.parameterCount &&
                bitmapType.isInstance(args[1]) &&
                (vmIndex < 0 || vmType.isInstance(args[vmIndex])) &&
                (secondaryBitmapIndex < 0 || args[secondaryBitmapIndex] == null || bitmapType.isInstance(args[secondaryBitmapIndex]))

        fun needsSecondary(args: Array<Any?>?): Boolean =
            accepts(args) && secondaryBitmapIndex >= 0 && args?.get(secondaryBitmapIndex) != null

        fun replace(args: Array<Any?>, selected: Any, secondary: Any?): Boolean {
            if (!accepts(args) || !bitmapType.isInstance(selected)) return false
            val replaceSecondary = needsSecondary(args)
            if (replaceSecondary && !bitmapType.isInstance(secondary)) return false
            args[1] = selected
            if (replaceSecondary) args[secondaryBitmapIndex] = secondary
            return true
        }

        companion object {
            fun resolve(vm: Class<*>, contextType: Class<*>, bitmapType: Class<*>): SwapBinding? {
                var found: SwapBinding? = null
                for (method in vm.declaredMethods) {
                    if (!Modifier.isStatic(method.modifiers) || method.returnType != Any::class.java) continue
                    val p = method.parameterTypes
                    if (p.size < 4 || p[0] != contextType || p[1] != bitmapType) continue
                    var legacy = p.size == 9 && p[2] == bitmapType && p[3] == vm &&
                        modelType(p[4], bitmapType) && p[5] == String::class.java && p[6] == String::class.java &&
                        modelType(p[7], bitmapType) && p[8] == Long::class.javaPrimitiveType
                    var modern = modelType(p[2], bitmapType) && p[2] != vm
                    var bitmaps = 0
                    var owners = 0
                    var ownerIndex = -1
                    for (i in p.indices) {
                        val type = p[i]
                        if (type == bitmapType) bitmaps++
                        if (type == vm) {
                            owners++
                            ownerIndex = i
                        }
                        if (type == File::class.java) modern = false
                    }
                    legacy = legacy && bitmaps == 2 && owners == 1
                    modern = modern && bitmaps == 1 && owners == 1
                    if (!legacy && !modern) continue
                    if (found != null) return null
                    found = SwapBinding(method, bitmapType, if (legacy) 2 else -1, if (legacy) 3 else ownerIndex)
                }
                if (found != null) return found

                for (method in vm.declaredMethods) {
                    if (Modifier.isStatic(method.modifiers) || method.returnType != Any::class.java ||
                        method.isSynthetic || method.isBridge
                    ) {
                        continue
                    }
                    val p = method.parameterTypes
                    if (p.size < 4 || p[0] != contextType || p[1] != bitmapType || !modelType(p[2], bitmapType)) continue
                    var bitmaps = 0
                    var ok = true
                    for (type in p) {
                        if (type == bitmapType) bitmaps++
                        if (type == vm || type == File::class.java) ok = false
                    }
                    if (!ok || bitmaps != 1) continue
                    if (found != null) return null
                    found = SwapBinding(method, bitmapType, -1, -1)
                }
                return found
            }

            private fun modelType(type: Class<*>, bitmapType: Class<*>): Boolean =
                !type.isPrimitive && type != bitmapType && type != String::class.java &&
                    type != Any::class.java && type != File::class.java
        }
    }

    private fun hookCameraOpen(cl: ClassLoader) {
        registerLifecycle(0)
        val vm = XposedHelpers.findClassIfExists(VM_CLASS, cl) ?: return
        val onActive = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                quickSnapActiveAt = SystemClock.uptimeMillis()
                val act = currentActivity() ?: return
                mainHandler.post { injectChip(act) }
            }
        }
        for (m in vm.declaredMethods) {
            if (Modifier.isStatic(m.modifiers) || m.parameterCount != 0 || m.returnType != Void.TYPE) continue
            if (m.isSynthetic || m.isBridge) continue
            runCatching { XposedBridge.hookMethod(m, onActive) }
        }
    }

    private fun registerLifecycle(attempt: Int) {
        if (lifecycleRegistered) return
        val app = runCatching {
            Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Application
        }.getOrNull()
        if (app == null) {
            if (attempt < 30) mainHandler.postDelayed({ registerLifecycle(attempt + 1) }, 1000L)
            return
        }
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityPaused(a: Activity) {
                if (a === watchHost && !pickerOpen) stopWatch()
                if (a === chipHost && !pickerOpen) removeChip()
            }

            override fun onActivityStopped(a: Activity) {
                if (a === chipHost && !pickerOpen) removeChip()
            }

            override fun onActivityDestroyed(a: Activity) {
                if (a === watchHost) stopWatch()
                if (a === chipHost) {
                    pickerOpen = false
                    removeChip()
                }
            }

            override fun onActivityResumed(a: Activity) {
                if (chip != null && a !== chipHost) removeChip()
                if (a.javaClass.name.contains("ModalActivity")) startWatch(a)
            }

            override fun onActivityCreated(a: Activity, b: Bundle?) {}
            override fun onActivityStarted(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
        })
        lifecycleRegistered = true
    }

    private fun hookPickerResult() {
        runCatching {
            XposedHelpers.findAndHookMethod(
                Activity::class.java,
                "onActivityResult",
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Intent::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val req = param.args[0] as Int
                        val res = param.args[1] as Int
                        if (req != PICK_REQUEST) return
                        pickerOpen = false
                        val act = param.thisObject as? Activity ?: return
                        val uri = if (res == Activity.RESULT_OK && param.args[2] != null) {
                            (param.args[2] as Intent).data
                        } else {
                            null
                        }
                        if (uri == null) {
                            restoreChipAfterCancel(act)
                            return
                        }
                        val bmp = decode(act, uri)
                        if (bmp == null) {
                            restoreChipAfterCancel(act)
                            Toast.makeText(act, "Could not load selected image", Toast.LENGTH_SHORT).show()
                            return
                        }
                        pendingBitmap = bmp
                        pendingSetAt = System.currentTimeMillis()
                        markChipReady(act, bmp)
                        Toast.makeText(act, "Photo ready — tap shutter to send", Toast.LENGTH_LONG).show()
                    }
                },
            )
        }
    }

    private fun injectChip(act: Activity) {
        if (!act.javaClass.name.contains("ModalActivity")) return
        if (chip != null && chipHost === act) return
        removeChip()
        val decor = act.window.decorView as? ViewGroup ?: return

        val btnSize = dp(act, 48)
        val badgeSize = dp(act, 18)
        val box = btnSize + dp(act, 6)

        val container = FrameLayout(act).apply {
            clipChildren = false
            clipToPadding = false
        }

        val btn = FrameLayout(act).apply {
            layoutParams = FrameLayout.LayoutParams(btnSize, btnSize, Gravity.CENTER)
            isClickable = true
            isFocusable = true
            setOnClickListener { launchPicker(act) }
            setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.88f).scaleY(0.88f).setDuration(90).start()
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                        v.animate().scaleX(1f).scaleY(1f).setDuration(140).start()
                }
                false
            }
        }

        val ring = dp(act, 2)
        val thumb = ImageView(act).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            scaleType = ImageView.ScaleType.CENTER_CROP
            setPadding(ring, ring, ring, ring)
            cropToPadding = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, o: Outline) {
                    val r = dp(act, 2)
                    o.setOval(r, r, v.width - r, v.height - r)
                }
            }
            clipToOutline = true
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
        }
        btn.addView(thumb)

        val icon = TextView(act).apply {
            text = "🖼"
            textSize = 18f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER,
            )
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        btn.addView(icon)
        container.addView(btn)

        val badge = TextView(act).apply {
            text = "✓"
            textSize = 11f
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(GREEN)
                setStroke(dp(act, 1), Color.BLACK)
            }
            layoutParams = FrameLayout.LayoutParams(badgeSize, badgeSize, Gravity.TOP or Gravity.END)
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            visibility = View.GONE
        }
        container.addView(badge)

        val width = if (decor.width > 0) decor.width else act.resources.displayMetrics.widthPixels
        container.layoutParams = FrameLayout.LayoutParams(box, box).apply {
            gravity = Gravity.BOTTOM or Gravity.LEFT
            leftMargin = maxOf(dp(act, 8), width / 2 - dp(act, 106) - box / 2)
            bottomMargin = navInset(act, decor) + dp(act, 40) - box / 2
        }

        container.alpha = 0f
        decor.addView(container)
        container.animate().alpha(1f).setDuration(160).start()

        chip = container
        chipBtn = btn
        chipIcon = icon
        chipThumb = thumb
        chipBadge = badge
        chipHost = act
        applyChipState(act, null)
        if (watchHost !== act) startWatch(act)
    }

    private fun markChipReady(act: Activity, bmp: Bitmap) {
        val decor = act.window.decorView as? ViewGroup
        removePreview()
        if (decor != null) {
            val hint = TextView(act).apply {
                text = "Tap shutter to send"
                setTextColor(Color.WHITE)
                textSize = 13f
                isSingleLine = true
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(act, 12), dp(act, 6), dp(act, 12), dp(act, 6))
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#A6000000"))
                    setStroke(dp(act, 1), Color.parseColor("#26FFFFFF"))
                    cornerRadius = dp(act, 16).toFloat()
                }
                layoutParams = FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    bottomMargin = navInset(act, decor) + dp(act, 198)
                }
                visibility = chip?.visibility ?: View.VISIBLE
                alpha = 0f
            }
            decor.addView(hint)
            hint.animate().alpha(1f).setDuration(180).start()
            preview = hint
        }
        applyChipState(act, bmp)
        chip?.bringToFront()
    }

    private fun applyChipState(act: Activity, bmp: Bitmap?) {
        val btn = chipBtn ?: return
        val ready = bmp != null
        val disc = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#33FFFFFF"))
            setStroke(dp(act, if (ready) 2 else 1), if (ready) Color.WHITE else Color.parseColor("#26FFFFFF"))
        }
        val mask = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.WHITE)
        }
        btn.background = RippleDrawable(ColorStateList.valueOf(Color.parseColor("#40FFFFFF")), disc, mask)
        chipThumb?.apply {
            setImageBitmap(if (ready) bmp else null)
            visibility = if (ready) View.VISIBLE else View.GONE
        }
        chipIcon?.visibility = if (ready) View.GONE else View.VISIBLE
        chipBadge?.apply {
            visibility = if (ready) View.VISIBLE else View.GONE
            if (ready) {
                scaleX = 0.4f
                scaleY = 0.4f
                animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(OvershootInterpolator()).start()
            }
        }
        btn.contentDescription = if (ready) "Tap shutter to send" else "Gallery"
    }

    private fun restoreChipAfterCancel(act: Activity) {
        pendingBitmap = null
        removePreview()
        if (chip == null || chipHost !== act || chip?.parent == null) {
            removeChip()
            injectChip(act)
            return
        }
        applyChipState(act, null)
        chip?.bringToFront()
    }

    private fun removePreview() {
        (preview?.parent as? ViewGroup)?.removeView(preview)
        preview = null
    }

    private fun removeChip() {
        (chip?.parent as? ViewGroup)?.removeView(chip)
        removePreview()
        chip = null
        chipBtn = null
        chipIcon = null
        chipThumb = null
        chipBadge = null
        chipHost = null
    }

    private fun launchPicker(act: Activity) {
        runCatching {
            pickerOpen = true
            val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                type = "image/*"
                addCategory(Intent.CATEGORY_OPENABLE)
            }
            act.startActivityForResult(Intent.createChooser(intent, "Pick photo for Instant"), PICK_REQUEST)
        }.onFailure {
            pickerOpen = false
            Toast.makeText(act, "Could not open gallery", Toast.LENGTH_SHORT).show()
        }
    }

    private fun startWatch(act: Activity) {
        watchHost = act
        watchStartedAt = SystemClock.uptimeMillis()
        mainHandler.removeCallbacks(watchRunnable)
        mainHandler.post(watchRunnable)
    }

    private fun stopWatch() {
        watchHost = null
        mainHandler.removeCallbacks(watchRunnable)
    }

    @SuppressLint("DiscouragedApi")
    private fun cameraOnScreen(act: Activity): Boolean {
        if (cameraViewId == 0) {
            cameraViewId = act.resources.getIdentifier("camera_view", "id", act.packageName)
        }
        val cam = if (cameraViewId == 0) null else act.window.decorView.findViewById<View>(cameraViewId)
        if (cam == null) return true
        if (!cam.isShown || cam.width == 0) return false
        val at = IntArray(2)
        cam.getLocationOnScreen(at)
        return kotlin.math.abs(at[0]) < cam.width / 2
    }

    @SuppressLint("DiscouragedApi")
    private fun hasCameraView(act: Activity): Boolean {
        if (cameraViewId == 0) {
            cameraViewId = act.resources.getIdentifier("camera_view", "id", act.packageName)
        }
        return cameraViewId != 0 && act.window.decorView.findViewById<View>(cameraViewId) != null
    }

    private fun decode(act: Activity, uri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val src = ImageDecoder.createSource(act.contentResolver, uri)
            ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
                val w = info.size.width
                val h = info.size.height
                val longEdge = maxOf(w, h)
                if (longEdge > MAX_EDGE) {
                    val scale = MAX_EDGE.toFloat() / longEdge
                    decoder.setTargetSize(Math.round(w * scale), Math.round(h * scale))
                }
            }
        } else {
            @Suppress("DEPRECATION")
            val raw = MediaStore.Images.Media.getBitmap(act.contentResolver, uri)
            val longEdge = maxOf(raw.width, raw.height)
            if (longEdge <= MAX_EDGE) {
                raw
            } else {
                val scale = MAX_EDGE.toFloat() / longEdge
                Bitmap.createScaledBitmap(raw, Math.round(raw.width * scale), Math.round(raw.height * scale), true)
            }
        }
    }.getOrNull()

    @SuppressLint("DiscouragedApi", "InternalInsetResource")
    private fun navInset(act: Activity, decor: View): Int {
        runCatching {
            val wi = decor.rootWindowInsets
            if (wi != null) {
                return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    wi.getInsets(WindowInsets.Type.navigationBars()).bottom
                } else {
                    @Suppress("DEPRECATION")
                    wi.systemWindowInsetBottom
                }
            }
        }
        val id = act.resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id != 0) act.resources.getDimensionPixelSize(id) else dp(act, 48)
    }

    private fun dp(a: Activity, v: Int): Int = Math.round(v * a.resources.displayMetrics.density)

    @Suppress("UNCHECKED_CAST")
    private fun currentActivity(): Activity? = runCatching {
        val atClass = Class.forName("android.app.ActivityThread")
        val at = atClass.getMethod("currentActivityThread").invoke(null)
        val f = atClass.getDeclaredField("mActivities").apply { isAccessible = true }
        val acts = f.get(at) as? Map<Any, Any> ?: return null
        for (record in acts.values) {
            val rc = record.javaClass
            val paused = rc.getDeclaredField("paused").apply { isAccessible = true }.get(record)
            if (paused == java.lang.Boolean.FALSE) {
                return rc.getDeclaredField("activity").apply { isAccessible = true }.get(record) as? Activity
            }
        }
        null
    }.getOrNull()
}

val UploadInstantsFromGallery = igPatch(
    name = "Upload Instants from gallery",
    description = "Adds a Gallery button to the Instants (QuickSnap) camera so you can send any photo from your gallery.",
    use = false,
) {
    runCatching {
        InstantUploadHook.install(classLoader)
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: UploadInstantsFromGallery hook skipped" } }
}
