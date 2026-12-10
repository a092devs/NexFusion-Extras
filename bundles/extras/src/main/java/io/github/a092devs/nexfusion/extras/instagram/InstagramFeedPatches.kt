package io.github.a092devs.nexfusion.extras.instagram

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Outline
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.AbsListView
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.instagram.download.InstagramDialog
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.scopedHook
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap

import io.github.a092devs.nexfusion.extras.instagram.download.resolveMediaClassData

private const val MEDIA_FRAME_LAYOUT = "com.instagram.ui.widget.framelayout.MediaFrameLayout"
private const val MEDIA_CLASS = "com.instagram.feed.media.Media"
private const val NESTED_REFRESH_PARENT = "com.instagram.ui.widget.refresh.RefreshableNestedScrollingParent"
private const val ROUNDED_CORNER_DP = 12f
private const val COVER_DEPTH = 8

private val touchHolderConstructor = findMethodDirect {
    findClass {
        matcher {
            fields {
                add { type = MEDIA_FRAME_LAYOUT }
                add { type = resolveMediaClassData().name }
            }
        }
    }.single { cd ->
        cd.methods.any { m ->
            m.invokes.any { it.declaredClassName == "android.view.GestureDetector" && it.isConstructor }
        }
    }.methods.first { it.isConstructor }
}

internal val nestedRefreshTriggerMethod = findMethodDirect {
    val refreshCls = getClassData(NESTED_REFRESH_PARENT)
        ?: throw NoSuchElementException("$NESTED_REFRESH_PARENT not found")
    val listenerType = refreshCls.methods.first { it.name == "setListener" && it.paramCount == 1 }
        .paramTypeNames.single()
    refreshCls.methods.first { m ->
        m.invokes.any { inv ->
            inv.declaredClassName == listenerType && inv.returnTypeName == "void" && inv.paramCount == 0
        }
    }
}

internal val nestedRefreshListenerMethod = findMethodDirect {
    val refreshCls = getClassData(NESTED_REFRESH_PARENT)
        ?: throw NoSuchElementException("$NESTED_REFRESH_PARENT not found")
    val listenerType = refreshCls.methods.first { it.name == "setListener" && it.paramCount == 1 }
        .paramTypeNames.single()
    nestedRefreshTriggerMethod().invokes.first { inv ->
        inv.declaredClassName == listenerType && inv.returnTypeName == "void" && inv.paramCount == 0
    }
}

private val swipeRefreshSetListenerMethods = findMethodListDirect {
    findMethod {
        matcher {
            name = "setOnRefreshListener"
            paramCount = 1
            returnType = "void"
        }
    }.filter { md ->
        md.declaredClass?.methods?.any { it.name == "setRefreshing" && it.paramTypeNames == listOf("boolean") } == true
    }
}

private object RoundedCornerHelper {
    private val listened = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    private val layoutListener = View.OnLayoutChangeListener { frame, _, _, _, _, _, _, _, _ ->
        applyCover(frame)
    }

    @Volatile
    private var cachedFrameField: Field? = null

    fun applyToHolder(holder: Any) {
        val frame = extractFrame(holder) as? View ?: return
        if (listened.put(frame, java.lang.Boolean.TRUE) == null) {
            frame.addOnLayoutChangeListener(layoutListener)
        }
        roundView(frame)
        applyCover(frame)
    }

    private fun extractFrame(holder: Any): Any? {
        val cached = cachedFrameField
        if (cached != null) {
            return runCatching { cached.get(holder) }.getOrNull()
        }
        var cls: Class<*>? = holder.javaClass
        while (cls != null && cls != Any::class.java) {
            for (field in cls.declaredFields) {
                if (field.type.name == MEDIA_FRAME_LAYOUT) {
                    field.isAccessible = true
                    cachedFrameField = field
                    return field.get(holder)
                }
            }
            cls = cls.superclass
        }
        return null
    }

    private fun roundView(view: View) {
        val radiusPx = ROUNDED_CORNER_DP * view.resources.displayMetrics.density
        val existing = view.outlineProvider
        if (existing is FixedRoundedOutline && existing.radiusPx == radiusPx && view.clipToOutline) {
            return
        }
        view.outlineProvider = FixedRoundedOutline(radiusPx)
        view.clipToOutline = true
    }

    private fun applyCover(frame: View) {
        val cover = findCover(frame) ?: return
        roundView(cover)
    }

    private fun findCover(frame: View): View? {
        val width = frame.width
        val height = frame.height
        if (width <= 0 || height <= 0) return null
        var found: View? = null
        var at: View = frame
        for (depth in 0 until COVER_DEPTH) {
            val parent = at.parent
            if (parent !is ViewGroup || parent is AbsListView) break
            if (parent.javaClass.name.endsWith("RecyclerView")) break
            if (at.left != 0 || at.top != 0 || parent.width != width || parent.height != height) break
            if (parent.childCount > 1) found = parent
            at = parent
        }
        return found
    }

    private class FixedRoundedOutline(val radiusPx: Float) : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, radiusPx)
        }
    }
}

private object RefreshConfirmHelper {
    private val openConfirmations = Collections.newSetFromMap(WeakHashMap<View, Boolean>())

    @Volatile
    private var replaying = false

    private val hookedConcreteListeners = Collections.synchronizedSet(HashSet<Class<*>>())
    private val activeLayouts = WeakHashMap<Any, View>()

    @Volatile
    private var cachedListenerField: Field? = null

    fun ensureConcreteListenerHooked(layout: View, listenerTypeName: String, listenerMethodName: String) {
        val field = cachedListenerField ?: run {
            var cls: Class<*>? = layout.javaClass
            var found: Field? = null
            while (cls != null && cls != Any::class.java) {
                found = cls.declaredFields.firstOrNull { it.type.name == listenerTypeName }
                if (found != null) break
                cls = cls.superclass
            }
            found?.apply { isAccessible = true }?.also { cachedListenerField = it }
        } ?: return

        val listener = runCatching { field.get(layout) }.getOrNull() ?: return
        activeLayouts[listener] = layout
        val concreteCls = listener.javaClass
        if (!hookedConcreteListeners.add(concreteCls)) return

        runCatching {
            val concreteMethod = concreteCls.getDeclaredMethod(listenerMethodName).apply { isAccessible = true }
            XposedBridge.hookMethod(
                concreteMethod,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!NexFusionInstagramSettings.isToggleEnabled("ask_before_refresh")) return
                        if (replaying) return
                        val targetListener = param.thisObject ?: return
                        val targetLayout = activeLayouts[targetListener] ?: layout
                        if (interceptPull(targetLayout, targetListener, concreteMethod)) {
                            param.result = null
                        }
                    }
                },
            )
        }
    }

    fun interceptPull(layout: View, listener: Any?, listenerMethod: Method): Boolean {
        if (listener == null || replaying) return false
        confirmAndRun(layout) {
            replaying = true
            try {
                listenerMethod.invoke(listener)
            } finally {
                replaying = false
            }
        }
        return true
    }

    fun wrapListener(layout: View, listener: Any?, method: Method): Any? {
        if (listener == null) return null
        val paramType = method.parameterTypes.singleOrNull() ?: return listener
        XposedBridge.log("NexFusion AskBeforeRefresh: wrapListener layout=${layout.javaClass.simpleName} paramType=${paramType.name} isInterface=${paramType.isInterface} listener=${listener.javaClass.name}")
        if (!paramType.isInterface) return listener
        if (Proxy.isProxyClass(listener.javaClass) &&
            runCatching { Proxy.getInvocationHandler(listener) is ConfirmProxyHandler }.getOrDefault(false)
        ) {
            return listener
        }
        val interfaces = arrayOf(paramType)
        return Proxy.newProxyInstance(
            paramType.classLoader,
            interfaces,
            ConfirmProxyHandler(layout, listener),
        )
    }

    private class ConfirmProxyHandler(
        private val layout: View,
        private val delegate: Any,
    ) : java.lang.reflect.InvocationHandler {
        override fun invoke(proxy: Any, method: Method, args: Array<out Any?>?): Any? {
            if (method.declaringClass == Any::class.java) {
                return if (args == null) method.invoke(delegate) else method.invoke(delegate, *args)
            }
            XposedBridge.log("NexFusion AskBeforeRefresh: proxy invoke ${method.name} ret=${method.returnType.name} args=${args?.size ?: 0}")
            if (method.returnType == Void.TYPE && (args == null || args.isEmpty())) {
                confirmAndRun(layout) {
                    method.invoke(delegate)
                }
                return null
            }
            return if (args == null) method.invoke(delegate) else method.invoke(delegate, *args)
        }
    }

    private fun confirmAndRun(layout: View, onConfirm: () -> Unit) {
        if (!openConfirmations.add(layout)) return
        val activity = activityOf(layout.context)
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            openConfirmations.remove(layout)
            onConfirm()
            return
        }
        runCatching {
            var confirmed = false
            val dialog = InstagramDialog(null, null, null, null, null, null) {}
            dialog.showConfirm(
                activity = activity,
                titleText = "Confirm refresh",
                subtitleText = "Reload this feed?",
                confirmText = "Refresh",
                cancelText = "Cancel",
                onConfirm = {
                    confirmed = true
                    openConfirmations.remove(layout)
                    runCatching { onConfirm() }
                },
                onDismiss = {
                    openConfirmations.remove(layout)
                    if (!confirmed) stopSpinner(layout)
                },
            )
        }.onFailure {
            openConfirmations.remove(layout)
            onConfirm()
        }
    }

    private fun activityOf(context: Context?): Activity? {
        var at = context
        for (depth in 0 until 10) {
            if (at == null) break
            if (at is Activity) return at
            if (at !is ContextWrapper) break
            at = at.baseContext
        }
        return runCatching {
            val atClass = Class.forName("android.app.ActivityThread")
            val thread = atClass.getMethod("currentActivityThread").invoke(null)
            val f = atClass.getDeclaredField("mActivities").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            val acts = f.get(thread) as? Map<Any, Any> ?: return null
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

    private fun stopSpinner(layout: View) {
        runCatching {
            layout.javaClass.getMethod("setRefreshing", Boolean::class.javaPrimitiveType)
                .invoke(layout, false)
        }
    }
}

val RoundedPostCorners = igPatch(
    name = "Rounded post corners",
    description = "Rounds the corners of feed post photos, videos, and carousel pages.",
    use = false,
) {
    NexFusionInstagramSettings.registerToggle(
        key = "rounded_post_corners",
        title = "Rounded post corners",
        description = "Round corners on feed post photos, videos, and carousels",
    )
    runCatching {
        ::touchHolderConstructor.hookMethod {
            after { param ->
                if (!NexFusionInstagramSettings.isToggleEnabled("rounded_post_corners")) return@after
                param.thisObject?.let { RoundedCornerHelper.applyToHolder(it) }
            }
        }
        PatcherLog.info { "NexFusion Instagram: RoundedPostCorners hooked" }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: RoundedPostCorners hook skipped" } }
}

val AskBeforeRefresh = igPatch(
    name = "Ask before refresh",
    description = "Shows a confirmation dialog before pull-to-refresh reloads your feed or lists.",
    use = false,
) {
    NexFusionInstagramSettings.registerToggle(
        key = "ask_before_refresh",
        title = "Ask before refresh",
        description = "Confirm before pull-to-refresh reloads lists",
    )
    val wrapHook = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            if (!NexFusionInstagramSettings.isToggleEnabled("ask_before_refresh")) return
            val layout = param.thisObject as? View ?: return
            val method = param.method as? Method ?: return
            if (param.args.isNotEmpty()) {
                param.args[0] = RefreshConfirmHelper.wrapListener(layout, param.args[0], method)
            }
        }
    }

    runCatching {
        val listenerMethod = ::nestedRefreshListenerMethod.method
        val listenerTypeName = listenerMethod.declaringClass.name
        val listenerMethodName = listenerMethod.name
        val nestedCls = XposedHelpers.findClassIfExists(NESTED_REFRESH_PARENT, classLoader)
        if (nestedCls != null) {
            runCatching {
                XposedBridge.hookMethod(
                    nestedCls.getDeclaredMethod("onAttachedToWindow"),
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!NexFusionInstagramSettings.isToggleEnabled("ask_before_refresh")) return
                            val layout = param.thisObject as? View ?: return
                            RefreshConfirmHelper.ensureConcreteListenerHooked(layout, listenerTypeName, listenerMethodName)
                        }
                    },
                )
            }
            for (m in nestedCls.declaredMethods) {
                if (m.name == "setListener" && m.parameterCount == 1) {
                    XposedBridge.hookMethod(
                        m,
                        object : XC_MethodHook() {
                            override fun afterHookedMethod(param: MethodHookParam) {
                                if (!NexFusionInstagramSettings.isToggleEnabled("ask_before_refresh")) return
                                val layout = param.thisObject as? View ?: return
                                RefreshConfirmHelper.ensureConcreteListenerHooked(layout, listenerTypeName, listenerMethodName)
                            }
                        },
                    )
                }
            }
        }
        ::nestedRefreshTriggerMethod.hookMethod {
            before { param ->
                if (!NexFusionInstagramSettings.isToggleEnabled("ask_before_refresh")) return@before
                val layout = (param.thisObject as? View)
                    ?: (param.args?.firstOrNull { it is View } as? View)
                    ?: return@before
                RefreshConfirmHelper.ensureConcreteListenerHooked(layout, listenerTypeName, listenerMethodName)
            }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: AskBeforeRefresh nested trigger skipped" } }

    runCatching {
        for (dexMethod in ::swipeRefreshSetListenerMethods.dexMethodList) {
            dexMethod.hookMethod(wrapHook)
        }
        PatcherLog.info { "NexFusion Instagram: AskBeforeRefresh hooked" }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: AskBeforeRefresh hook skipped" } }
}
