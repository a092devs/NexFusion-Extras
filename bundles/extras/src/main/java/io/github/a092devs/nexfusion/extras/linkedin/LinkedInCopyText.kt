package io.github.a092devs.nexfusion.extras.linkedin

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodHook.MethodHookParam
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Proxy
import java.nio.charset.StandardCharsets

// Copy text: Long press any post's text to copy all of it (including text behind "...more").
val CopyText = patch(
    name = "Copy text",
    description = "Long press a post's text to copy all of it, including the part behind \"...more\".",
    use = false,
) {
    CopyPostTextHandler.enabled = true
    ensureSduiTransformerHook()
    try {
        val actionListName = "com.linkedin.sdui.viewdata.action.ActionListViewData"
        val clickActionsClass = classLoader.loadClass("com.linkedin.sdui.viewdata.action.ClickActions")
        val ctors = clickActionsClass.declaredConstructors.filter {
            it.parameterTypes.size >= 3 &&
                it.parameterTypes[0].name == actionListName &&
                it.parameterTypes[1].name == actionListName &&
                it.parameterTypes[2].name == actionListName
        }
        if (ctors.isEmpty()) throw NoSuchMethodException("ClickActions.<init>(ActionListViewData, ...)")

        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val updated = CopyPostTextHandler.longClick(classLoader, param.args[1])
                if (updated !== param.args[1]) {
                    param.args[1] = updated
                }
            }
        }
        ctors.forEach { XposedBridge.hookMethod(it, hook) }
    } catch (t: Throwable) {
        PatcherLog.info(t) { "NexFusion: LinkedIn CopyText ClickActions hook failed" }
    }
}

internal object CopyPostTextHandler {
    private const val ACTION_LIST = "com.linkedin.sdui.viewdata.action.ActionListViewData"
    private const val TEXT_BLOCK_TYPE = 13158L

    @Volatile
    var enabled: Boolean = false

    private val pending = ThreadLocal<String?>()
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    @Volatile
    private var actionListType: Class<*>? = null

    @Volatile
    private var lastCopy: Long = 0L

    fun onComponent(component: Any, viewName: String) {
        pending.remove()
        if (!enabled || viewName != "feed-commentary") return
        try {
            val hasCompact = callOrNull(component, "hasCompactData") == true
            val compact = if (hasCompact) callOrNull(component, "getCompactData") else null
            val typeId = callOrNull(compact, "getTypeId") as? Long ?: return
            if (typeId != TEXT_BLOCK_TYPE) return
            val payload = callOrNull(compact, "getPayload") ?: return
            val bytes = callOrNull(payload, "toByteArray") as? ByteArray ?: return
            val block = field(bytes, 1) ?: return
            val text = field(block, 1) ?: return
            if (text.isNotEmpty()) {
                val decoded = String(text, StandardCharsets.UTF_8)
                pending.set(decoded)
            }
        } catch (t: Throwable) {
            PatcherLog.info(t) { "NexFusion: LinkedIn CopyPostText onComponent failed" }
        }
    }

    fun longClick(appClassLoader: ClassLoader, onLongClick: Any?): Any? {
        val text = pending.get()
        pending.remove()
        if (text == null || onLongClick != null) return onLongClick
        return try {
            val type = actionListType ?: Class.forName(ACTION_LIST, false, appClassLoader).also {
                actionListType = it
            }
            Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { proxy, method, args ->
                when (method.name) {
                    "equals" -> proxy === args?.getOrNull(0)
                    "hashCode" -> System.identityHashCode(proxy)
                    "toString" -> "CopyPostText"
                    "isEmpty" -> false
                    "getActions" -> {
                        onActions(text)
                        emptyList<Any>()
                    }
                    "getTrackingBreadcrumbs" -> emptyList<Any>()
                    else -> null
                }
            }
        } catch (t: Throwable) {
            PatcherLog.info(t) { "NexFusion: LinkedIn CopyPostText proxy failed" }
            null
        }
    }

    private fun onActions(text: String) {
        val now = System.currentTimeMillis()
        if (now - lastCopy < 1000L) return
        lastCopy = now
        mainHandler.post {
            val ctx = runCatching {
                Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Application
            }.getOrNull() ?: return@post
            copyToClipboard(ctx, text)
        }
    }

    fun copyToClipboard(context: Context, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText("LinkedIn post", text))
        Toast.makeText(context, "Post text copied", Toast.LENGTH_SHORT).show()
    }

    private fun field(data: ByteArray, number: Int): ByteArray? {
        var p = 0
        while (p < data.size) {
            val tag = varint(data, p) ?: return null
            p = tag[1].toInt()
            when ((tag[0] and 7L).toInt()) {
                0 -> {
                    val value = varint(data, p) ?: return null
                    p = value[1].toInt()
                }
                1 -> p += 8
                2 -> {
                    val length = varint(data, p) ?: return null
                    val len = length[0].toInt()
                    val start = length[1].toInt()
                    if (length[0] < 0L || start + len > data.size) return null
                    val end = start + len
                    if ((tag[0] ushr 3).toInt() == number) return data.copyOfRange(start, end)
                    p = end
                }
                5 -> p += 4
                else -> return null
            }
        }
        return null
    }

    private fun varint(data: ByteArray, start: Int): LongArray? {
        var p = start
        var value = 0L
        var shift = 0
        while (shift < 64 && p < data.size) {
            val b = data[p++].toLong()
            value = value or ((b and 0x7FL) shl shift)
            if ((b and 0x80L) == 0L) return longArrayOf(value, p.toLong())
            shift += 7
        }
        return null
    }
}

