package io.github.a092devs.nexfusion.extras.whatsapp

import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.whatsapp.fingerprints.wa_propsBooleanMethod
import io.github.a092devs.nexfusion.extras.whatsapp.fingerprints.wa_propsIntMethod
import java.io.File
import java.lang.reflect.Field
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

internal object WhatsAppProps {
    val booleanOverrides = ConcurrentHashMap<Int, Boolean>()
    val intOverrides = ConcurrentHashMap<Int, Int>()
    private val hookInstalled = AtomicBoolean(false)
    private val intHookInstalled = AtomicBoolean(false)

    fun ensureHooked(patchExecutor: PatchExecutor) {
        if (!hookInstalled.compareAndSet(false, true)) return
        runCatching {
            val method = with(patchExecutor) { ::wa_propsBooleanMethod.method }
            val intIdx = method.parameterTypes.indexOfFirst {
                it == Int::class.javaPrimitiveType || it == Int::class.javaObjectType
            }
            if (intIdx < 0) return
            val paramTypes = method.parameterTypes
            val targets = method.declaringClass.declaredMethods.filter { m ->
                m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.contentEquals(paramTypes)
            }.ifEmpty { listOf(method) }
            val hook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val propId = param.args.getOrNull(intIdx) as? Int ?: return
                    booleanOverrides[propId]?.let { param.result = it }
                }
            }
            targets.forEach { XposedBridge.hookMethod(it, hook) }
        }.onFailure { PatcherLog.error(it) { "WhatsAppProps.ensureHooked failed" } }
    }

    fun ensureIntHooked(patchExecutor: PatchExecutor) {
        if (!intHookInstalled.compareAndSet(false, true)) return
        runCatching {
            val method = with(patchExecutor) { ::wa_propsIntMethod.method }
            val intIdx = method.parameterTypes.indexOfFirst {
                it == Int::class.javaPrimitiveType || it == Int::class.javaObjectType
            }
            if (intIdx < 0) return
            val paramTypes = method.parameterTypes
            val targets = method.declaringClass.declaredMethods.filter { m ->
                m.returnType == Int::class.javaPrimitiveType && m.parameterTypes.contentEquals(paramTypes)
            }.ifEmpty { listOf(method) }
            val hook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val propId = param.args.getOrNull(intIdx) as? Int ?: return
                    intOverrides[propId]?.let { param.result = it }
                }
            }
            targets.forEach { XposedBridge.hookMethod(it, hook) }
        }.onFailure { PatcherLog.error(it) { "WhatsAppProps.ensureIntHooked failed" } }
    }
}

internal object WhatsAppNodeHelper {
    private val callReceiptTags = setOf("offer", "accept", "reject", "enc_rekey")

    fun getTag(node: Any): String? {
        return runCatching { XposedHelpers.getObjectField(node, "A00") as? String }.getOrNull()
            ?: node.javaClass.declaredFields.firstOrNull { it.type == String::class.java }?.let { f ->
                f.isAccessible = true
                f.get(node) as? String
            }
    }

    fun getAttributes(node: Any): List<Any> {
        val arr = node.javaClass.declaredFields.firstOrNull {
            it.type.isArray && !it.type.componentType!!.isPrimitive && it.type.componentType != node.javaClass
        }?.let { f ->
            f.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            (f.get(node) as? Array<Any?>)?.filterNotNull()
        }
        return arr ?: emptyList()
    }

    fun getChildren(node: Any): List<Any> {
        val arr = node.javaClass.declaredFields.firstOrNull {
            it.type.isArray && it.type.componentType == node.javaClass
        }?.let { f ->
            f.isAccessible = true
            @Suppress("UNCHECKED_CAST")
            (f.get(node) as? Array<Any?>)?.filterNotNull()
        }
        return arr ?: emptyList()
    }

    fun getAttributeValue(node: Any, key: String): String? {
        for (kv in getAttributes(node)) {
            val strFields = kv.javaClass.declaredFields.filter { it.type == String::class.java }
            val kField = strFields.getOrNull(0) ?: continue
            kField.isAccessible = true
            if (kField.get(kv) as? String == key) {
                val vField = strFields.getOrNull(1) ?: return null
                vField.isAccessible = true
                return vField.get(kv) as? String
            }
        }
        return null
    }

    fun setAttributeValue(node: Any, key: String, value: String) {
        for (kv in getAttributes(node)) {
            val strFields = kv.javaClass.declaredFields.filter { it.type == String::class.java }
            val kField = strFields.getOrNull(0) ?: continue
            kField.isAccessible = true
            if (kField.get(kv) as? String == key) {
                val vField = strFields.getOrNull(1) ?: return
                vField.isAccessible = true
                vField.set(kv, value)
                return
            }
        }
    }

    fun revealsDelivery(node: Any): Boolean {
        for (child in getChildren(node)) {
            if (getTag(child) in callReceiptTags) return false
        }
        val type = getAttributeValue(node, "type")
        return type == null || type == "inactive"
    }

    fun jidRawString(jidObj: Any?): String? {
        if (jidObj == null) return null
        if (jidObj is String) return jidObj
        return runCatching { XposedHelpers.callMethod(jidObj, "getRawString") as? String }.getOrNull()
            ?: runCatching { jidObj.toString() }.getOrNull()
    }

    fun isStatusJid(raw: String?): Boolean = raw != null && (raw == "status@broadcast" || raw.contains("status"))
    fun isGroupJid(raw: String?): Boolean = raw != null && raw.endsWith("@g.us")
    fun isNewsletterJid(raw: String?): Boolean = raw != null && raw.endsWith("@newsletter")

    fun extractJid(waContact: Any, classLoader: ClassLoader): Any? {
        val jidClass = runCatching {
            classLoader.loadClass("com.whatsapp.infra.core.jid.Jid")
        }.getOrNull() ?: return null

        var cur: Class<*>? = waContact.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (jidClass.isAssignableFrom(f.type)) {
                    f.isAccessible = true
                    val v = runCatching { f.get(waContact) }.getOrNull()
                    if (v != null) return v
                }
            }
            cur = cur.superclass
        }

        // Fallback: WaContact may wrap WaContactData which holds the Jid field
        cur = waContact.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                val ft = f.type
                if (ft.isPrimitive || ft == String::class.java || ft.name.startsWith("java.")) continue
                f.isAccessible = true
                val nested = runCatching { f.get(waContact) }.getOrNull() ?: continue
                var nCur: Class<*>? = nested.javaClass
                while (nCur != null && nCur != Any::class.java) {
                    for (nf in nCur.declaredFields) {
                        if (jidClass.isAssignableFrom(nf.type)) {
                            nf.isAccessible = true
                            val v = runCatching { nf.get(nested) }.getOrNull()
                            if (v != null) return v
                        }
                    }
                    nCur = nCur.superclass
                }
            }
            cur = cur.superclass
        }
        return null
    }

    fun findAvatarContainer(root: android.view.View): android.widget.FrameLayout? {
        if (root !is android.view.ViewGroup) return null
        val queue = ArrayDeque<android.view.ViewGroup>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val vg = queue.removeFirst()
            for (i in 0 until vg.childCount) {
                val child = vg.getChildAt(i)
                if (child is android.widget.FrameLayout) {
                    var hasImage = false
                    for (j in 0 until child.childCount) {
                        if (child.getChildAt(j) is android.widget.ImageView) {
                            hasImage = true
                            break
                        }
                    }
                    if (hasImage) return child
                }
                if (child is android.view.ViewGroup) {
                    queue.add(child)
                }
            }
        }
        return null
    }

    fun findRowContentLayout(root: android.view.View): android.widget.LinearLayout? {
        if (root !is android.view.ViewGroup) return null
        val queue = ArrayDeque<android.view.ViewGroup>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val vg = queue.removeFirst()
            for (i in 0 until vg.childCount) {
                val child = vg.getChildAt(i)
                if (child is android.widget.LinearLayout && child.orientation == android.widget.LinearLayout.VERTICAL && child.childCount >= 2) {
                    return child
                }
                if (child is android.view.ViewGroup) {
                    queue.add(child)
                }
            }
        }
        return null
    }
}

internal object WhatsAppMediaHelper {
    fun findToolbarMenu(root: android.view.View?): android.view.Menu? {
        if (root !is android.view.ViewGroup) return null
        val queue = ArrayDeque<android.view.ViewGroup>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val vg = queue.removeFirst()
            if (vg.javaClass.name.endsWith("Toolbar")) {
                val menu = runCatching { XposedHelpers.callMethod(vg, "getMenu") as? android.view.Menu }.getOrNull()
                if (menu != null) return menu
            }
            for (i in 0 until vg.childCount) {
                val child = vg.getChildAt(i)
                if (child is android.view.ViewGroup) queue.add(child)
            }
        }
        return null
    }

    private val nonMediaExtensions = setOf("db", "db-wal", "db-shm", "nomedia", "tmp", "bak", "log", "xml", "json", "txt", "crypt14", "crypt15")

    fun findMediaFileInActivity(activity: android.app.Activity): File? {
        val fm = runCatching { XposedHelpers.callMethod(activity, "getSupportFragmentManager") }.getOrNull()
        val frags = runCatching { XposedHelpers.callMethod(fm, "getFragments") as? List<*> }.getOrNull()
        if (frags != null) {
            val rect = android.graphics.Rect()
            val prioritized = frags.filterNotNull().sortedByDescending { frag ->
                val fView = runCatching { XposedHelpers.callMethod(frag, "getView") as? android.view.View }.getOrNull()
                val onScreen = fView != null && fView.isShown && fView.getGlobalVisibleRect(rect) && rect.width() > 0
                val resumed = runCatching { XposedHelpers.callMethod(frag, "isResumed") as? Boolean }.getOrNull() ?: false
                val menuVis = runCatching { XposedHelpers.callMethod(frag, "isMenuVisible") as? Boolean }.getOrNull() ?: false
                val visible = runCatching { XposedHelpers.callMethod(frag, "isVisible") as? Boolean }.getOrNull() ?: false
                (if (onScreen) 8 else 0) + (if (resumed) 4 else 0) + (if (menuVis) 2 else 0) + (if (visible) 1 else 0)
            }
            for (frag in prioritized) {
                findMediaFileInObject(frag, 5)?.let { return it }
            }
        }
        findMediaFileInObject(activity, 5)?.let { return it }
        return null
    }

    private fun extractDrawableBitmap(drawable: android.graphics.drawable.Drawable?, viewW: Int, viewH: Int): android.graphics.Bitmap? {
        if (drawable == null) return null
        if (drawable is android.graphics.drawable.BitmapDrawable) {
            return drawable.bitmap?.takeIf { !it.isRecycled && it.width >= 200 }
        }
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M &&
            drawable is android.graphics.drawable.DrawableWrapper
        ) {
            extractDrawableBitmap(drawable.drawable, viewW, viewH)?.let { return it }
        }
        if (drawable is android.graphics.drawable.LayerDrawable && drawable.numberOfLayers > 0) {
            for (i in drawable.numberOfLayers - 1 downTo 0) {
                extractDrawableBitmap(drawable.getDrawable(i), viewW, viewH)?.let { return it }
            }
        }
        val w = drawable.intrinsicWidth.takeIf { it >= 200 } ?: viewW
        val h = drawable.intrinsicHeight.takeIf { it >= 200 } ?: viewH
        if (w < 200 || h < 200) return null
        return runCatching {
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(bmp)
            drawable.setBounds(0, 0, w, h)
            drawable.draw(canvas)
            bmp
        }.getOrNull()
    }

    fun findVisibleBitmap(activity: android.app.Activity): android.graphics.Bitmap? {
        val root = activity.window?.decorView as? android.view.ViewGroup ?: return null
        var bestBmp: android.graphics.Bitmap? = null
        var bestPixels = 0
        val queue = ArrayDeque<android.view.ViewGroup>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val vg = queue.removeFirst()
            for (i in 0 until vg.childCount) {
                val child = vg.getChildAt(i)
                if (child is android.widget.ImageView && child.visibility == android.view.View.VISIBLE && child.width >= 200) {
                    val bmp = extractDrawableBitmap(child.drawable, child.width, child.height)
                    if (bmp != null && !bmp.isRecycled && bmp.width * bmp.height > bestPixels) {
                        bestPixels = bmp.width * bmp.height
                        bestBmp = bmp
                    }
                } else if (child is android.view.ViewGroup) {
                    queue.add(child)
                }
            }
        }
        return bestBmp
    }

    fun saveBitmapToDownloads(context: android.content.Context, bmp: android.graphics.Bitmap, subDir: String): Boolean {
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        val tag = subDir.replace(Regex("[^A-Za-z0-9_-]"), "")
        val fileName = if (tag.isNotEmpty()) "WhatsApp_${tag}_$stamp.png" else "WhatsApp_$stamp.png"
        writeToDownloads(context, fileName, "image/png", subDir) { out ->
            bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
        }
        return true
    }

    fun saveVisibleBitmapFallback(activity: android.app.Activity, subDir: String): Boolean {
        val bmp = findVisibleBitmap(activity) ?: return false
        return saveBitmapToDownloads(activity, bmp, subDir)
    }

    private fun isOuterOrContainerType(ft: Class<*>): Boolean {
        val n = ft.name
        return android.content.Context::class.java.isAssignableFrom(ft) ||
            n == "androidx.fragment.app.Fragment" ||
            n == "android.app.Fragment" ||
            n.endsWith("Fragment") ||
            n.endsWith("Activity")
    }

    fun findMediaFileInObject(obj: Any?, depth: Int = 2, visited: MutableSet<Int> = HashSet()): File? {
        if (obj == null || depth < 0) return null
        val target = when (obj) {
            is kotlin.Lazy<*> -> if (obj.isInitialized()) obj.value else null
            is java.lang.ref.Reference<*> -> obj.get()
            is java.util.concurrent.atomic.AtomicReference<*> -> obj.get()
            else -> obj
        } ?: return null

        val id = System.identityHashCode(target)
        if (!visited.add(id)) return null
        if (target is File) {
            val ext = target.extension.lowercase()
            return target.takeIf { it.exists() && it.isFile && it.length() > 1024 && ext !in nonMediaExtensions }
        }
        if (target is android.net.Uri && target.scheme == "file") {
            val f = target.path?.let { File(it) }
            if (f != null && f.exists() && f.isFile && f.length() > 1024 && f.extension.lowercase() !in nonMediaExtensions) {
                return f
            }
        }

        var cur: Class<*>? = target.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (f.isSynthetic || f.name.startsWith("this$") || java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                val ft = f.type
                if (ft.isPrimitive || ft == String::class.java || isOuterOrContainerType(ft)) continue
                f.isAccessible = true
                val raw = runCatching { f.get(target) }.getOrNull() ?: continue
                val v = when (raw) {
                    is kotlin.Lazy<*> -> if (raw.isInitialized()) raw.value else null
                    is java.lang.ref.Reference<*> -> raw.get()
                    is java.util.concurrent.atomic.AtomicReference<*> -> raw.get()
                    else -> raw
                } ?: continue
                if (v is File) {
                    val ext = v.extension.lowercase()
                    if (v.exists() && v.isFile && v.length() > 1024 && ext !in nonMediaExtensions) {
                        return v
                    }
                }
                if (v is android.net.Uri && v.scheme == "file") {
                    val uf = v.path?.let { File(it) }
                    if (uf != null && uf.exists() && uf.isFile && uf.length() > 1024 && uf.extension.lowercase() !in nonMediaExtensions) {
                        return uf
                    }
                }
                val rt = v.javaClass.name
                if (depth > 0 &&
                    !isOuterOrContainerType(v.javaClass) &&
                    !rt.startsWith("java.") &&
                    !rt.startsWith("javax.") &&
                    !rt.startsWith("android.") &&
                    !rt.startsWith("androidx.") &&
                    !rt.startsWith("dalvik.")
                ) {
                    val nested = findMediaFileInObject(v, depth - 1, visited)
                    if (nested != null) return nested
                }
            }
            cur = cur.superclass
        }
        return null
    }

    private fun mimeTypeForExtension(ext: String): String = when (ext.lowercase()) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "mp4" -> "video/mp4"
        "3gp" -> "video/3gpp"
        "mkv" -> "video/x-matroska"
        "mov" -> "video/quicktime"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "opus" -> "audio/opus"
        else -> "application/octet-stream"
    }

    private fun writeToDownloads(
        context: android.content.Context,
        fileName: String,
        mimeType: String,
        subDir: String,
        writer: (java.io.OutputStream) -> Unit,
    ) {
        var savedViaMediaStore = false
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            val resolver = context.contentResolver
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(
                    android.provider.MediaStore.MediaColumns.RELATIVE_PATH,
                    "${android.os.Environment.DIRECTORY_DOWNLOADS}/NexFusion/WhatsApp/$subDir",
                )
                put(android.provider.MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = runCatching {
                resolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            }.getOrNull()
            if (uri != null) {
                try {
                    resolver.openOutputStream(uri)?.use(writer)
                        ?: error("Failed to open output stream for $uri")
                    values.clear()
                    values.put(android.provider.MediaStore.MediaColumns.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    savedViaMediaStore = true
                } catch (t: Throwable) {
                    runCatching { resolver.delete(uri, null, null) }
                    throw t
                }
            }
        }
        if (!savedViaMediaStore) {
            val downloads = android.os.Environment.getExternalStoragePublicDirectory(
                android.os.Environment.DIRECTORY_DOWNLOADS
            )
            val outDir = File(downloads, "NexFusion/WhatsApp/$subDir").apply { mkdirs() }
            val dest = File(outDir, fileName)
            dest.outputStream().use(writer)
            android.media.MediaScannerConnection.scanFile(context, arrayOf(dest.absolutePath), arrayOf(mimeType), null)
        }
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            android.widget.Toast.makeText(
                context,
                "Saved to Downloads/NexFusion/WhatsApp/$subDir/$fileName",
                android.widget.Toast.LENGTH_LONG,
            ).show()
        }
    }

    fun saveToDownloads(context: android.content.Context, source: File, subDir: String) {
        val ext = source.extension.ifBlank { "bin" }
        val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
        val tag = subDir.replace(Regex("[^A-Za-z0-9_-]"), "")
        val fileName = if (tag.isNotEmpty()) "WhatsApp_${tag}_$stamp.$ext" else "WhatsApp_$stamp.$ext"
        writeToDownloads(context, fileName, mimeTypeForExtension(ext), subDir) { output ->
            source.inputStream().use { input -> input.copyTo(output) }
        }
    }

    fun hkdfExpand(mediaKey: ByteArray, info: ByteArray, length: Int = 112): ByteArray {
        val mac = javax.crypto.Mac.getInstance("HmacSHA256")
        mac.init(javax.crypto.spec.SecretKeySpec(ByteArray(32), "HmacSHA256"))
        val prk = mac.doFinal(mediaKey)

        val result = ByteArray(length)
        var offset = 0
        var prev = ByteArray(0)
        var counter = 1
        while (offset < length) {
            mac.init(javax.crypto.spec.SecretKeySpec(prk, "HmacSHA256"))
            mac.update(prev)
            mac.update(info)
            mac.update(counter.toByte())
            prev = mac.doFinal()
            val copyLen = minOf(prev.size, length - offset)
            System.arraycopy(prev, 0, result, offset, copyLen)
            offset += copyLen
            counter++
        }
        return result
    }

    fun extractMediaInfo(fMessage: Any): Triple<String, ByteArray, String>? {
        var url: String? = null
        var directPath: String? = null
        var mediaKey: ByteArray? = null
        var mime = "image/jpeg"

        fun scan(obj: Any, depth: Int) {
            if (depth < 0) return
            var cur: Class<*>? = obj.javaClass
            while (cur != null && cur != Any::class.java) {
                for (f in cur.declaredFields) {
                    f.isAccessible = true
                    val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                    when (v) {
                        is String -> {
                            if (url == null && v.startsWith("https://") && v.contains("whatsapp.net")) {
                                url = v
                            } else if (directPath == null && (v.startsWith("/v/") || v.startsWith("/o1/v/") || v.startsWith("/mms/"))) {
                                directPath = v
                            } else if (v.startsWith("image/") || v.startsWith("video/") || v.startsWith("audio/") ||
                                v.startsWith("application/") || v.startsWith("text/")
                            ) {
                                mime = v
                            }
                        }
                        is ByteArray -> {
                            if (mediaKey == null && v.size == 32) {
                                mediaKey = v
                            }
                        }
                        else -> {
                            if (depth > 0 && !f.type.isPrimitive && !f.type.name.startsWith("java.") && !f.type.name.startsWith("android.")) {
                                scan(v, depth - 1)
                            }
                        }
                    }
                }
                cur = cur.superclass
            }
        }

        scan(fMessage, 3)
        if (mime == "image/jpeg" && (directPath?.contains("/mms/document") == true || fMessage.javaClass.simpleName.contains("Document", ignoreCase = true))) {
            mime = "application/pdf"
        }
        val u = url ?: directPath?.let { "https://mmg.whatsapp.net$it" } ?: return null
        val k = mediaKey ?: return null
        return Triple(u, k, mime)
    }

    fun showMediaPreviewDialog(context: android.content.Context, fMessage: Any) {
        val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
        val existingFile = findMediaFileInObject(fMessage, 3)
        if (existingFile != null) {
            val extLower = existingFile.extension.lowercase()
            val detectedMime = when {
                extLower == "pdf" -> "application/pdf"
                extLower in listOf("mp4", "3gp", "mkv") -> "video/mp4"
                else -> "image/jpeg"
            }
            showFileDialog(context, existingFile, detectedMime)
            return
        }
        val info = extractMediaInfo(fMessage)
        if (info == null) {
            android.widget.Toast.makeText(context, "Media preview unavailable", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        val (url, mediaKey, mime) = info
        android.widget.Toast.makeText(context, "Loading preview...", android.widget.Toast.LENGTH_SHORT).show()
        java.util.concurrent.Executors.newSingleThreadExecutor().execute {
            runCatching {
                val isDoc = mime.startsWith("application/") || mime.startsWith("text/") ||
                    fMessage.javaClass.simpleName.contains("Document", ignoreCase = true)
                val keyInfo = when {
                    mime.startsWith("video") -> "WhatsApp Video Keys".toByteArray()
                    mime.startsWith("audio") -> "WhatsApp Audio Keys".toByteArray()
                    isDoc -> "WhatsApp Document Keys".toByteArray()
                    else -> "WhatsApp Image Keys".toByteArray()
                }
                val expanded = hkdfExpand(mediaKey, keyInfo)
                val iv = expanded.copyOfRange(0, 16)
                val cipherKey = expanded.copyOfRange(16, 48)

                // Probe size via HEAD for audio/video so large files stream immediately instead of buffering whole payload
                if (mime.startsWith("video") || mime.startsWith("audio")) {
                    val headConn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                        requestMethod = "HEAD"
                        connectTimeout = 10_000
                        readTimeout = 10_000
                        setRequestProperty("User-Agent", "WhatsApp/2.26 Android")
                    }
                    val totalEncLen = headConn.contentLengthLong
                    val headCode = headConn.responseCode
                    headConn.disconnect()
                    if (headCode in 200..299 && totalEncLen > 2L * 1024L * 1024L) {
                        val proxy = startStreamingDecryptProxy(url, cipherKey, iv, totalEncLen, mime)
                        mainHandler.post {
                            showStreamDialog(context, proxy.url, mime, proxy.closeable, url, cipherKey, iv)
                        }
                        return@runCatching
                    }
                }

                val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 20_000
                    setRequestProperty("User-Agent", "WhatsApp/2.26 Android")
                }
                val code = conn.responseCode
                if (code !in 200..299) {
                    conn.disconnect()
                    error("Media unavailable (HTTP $code)")
                }
                val encBytes = conn.inputStream.use { it.readBytes() }
                if (encBytes.size <= 10 || (encBytes.size - 10) % 16 != 0) {
                    error("Invalid encrypted payload (${encBytes.size} bytes)")
                }
                val cipherData = encBytes.copyOfRange(0, encBytes.size - 10)

                val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(
                    javax.crypto.Cipher.DECRYPT_MODE,
                    javax.crypto.spec.SecretKeySpec(cipherKey, "AES"),
                    javax.crypto.spec.IvParameterSpec(iv),
                )
                val plain = cipher.doFinal(cipherData)
                val isPdfBytes = plain.size >= 4 &&
                    plain[0] == '%'.code.toByte() &&
                    plain[1] == 'P'.code.toByte() &&
                    plain[2] == 'D'.code.toByte() &&
                    plain[3] == 'F'.code.toByte()
                val effectiveMime = if (isPdfBytes) "application/pdf" else mime
                val ext = when {
                    effectiveMime.contains("pdf", ignoreCase = true) -> "pdf"
                    effectiveMime.startsWith("video") -> "mp4"
                    effectiveMime.startsWith("audio") -> "ogg"
                    else -> "jpg"
                }
                val tmp = File(context.cacheDir, "nf_preview_${System.currentTimeMillis()}.$ext")
                tmp.writeBytes(plain)
                mainHandler.post { showFileDialog(context, tmp, effectiveMime) }
            }.onFailure { err ->
                mainHandler.post {
                    android.widget.Toast.makeText(context, "Preview failed: ${err.message}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private data class StreamProxyHandle(val url: String, val closeable: java.io.Closeable)

    private fun startStreamingDecryptProxy(
        cdnUrl: String,
        cipherKey: ByteArray,
        rootIv: ByteArray,
        totalEncLen: Long,
        mime: String,
    ): StreamProxyHandle {
        val cipherTotalLen = (totalEncLen - 10L).coerceAtLeast(16L)
        val server = java.net.ServerSocket(0, 8, java.net.InetAddress.getByName("127.0.0.1"))
        val closed = java.util.concurrent.atomic.AtomicBoolean(false)
        val ext = if (mime.startsWith("audio")) "ogg" else "mp4"
        val streamUrl = "http://127.0.0.1:${server.localPort}/preview.$ext"

        val pool = java.util.concurrent.Executors.newCachedThreadPool()
        pool.execute {
            while (!closed.get() && !server.isClosed) {
                val client = runCatching { server.accept() }.getOrNull() ?: break
                pool.execute {
                    client.use { sock ->
                        runCatching {
                            val reader = sock.getInputStream().bufferedReader()
                            val reqLine = reader.readLine() ?: return@runCatching
                            var rangeHeader: String? = null
                            while (true) {
                                val line = reader.readLine() ?: break
                                if (line.isEmpty()) break
                                if (line.startsWith("Range:", ignoreCase = true)) {
                                    rangeHeader = line.substringAfter(":").trim()
                                }
                            }

                            var reqStart = 0L
                            var reqEnd = cipherTotalLen - 1L
                            var isRange = false
                            if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
                                isRange = true
                                val spec = rangeHeader.removePrefix("bytes=").split("-")
                                reqStart = spec.getOrNull(0)?.toLongOrNull()?.coerceIn(0L, cipherTotalLen - 1L) ?: 0L
                                reqEnd = spec.getOrNull(1)?.toLongOrNull()?.coerceIn(reqStart, cipherTotalLen - 1L)
                                    ?: (cipherTotalLen - 1L)
                            }

                            val alignedBlockStart = (reqStart / 16L) * 16L
                            val skipInFirstBlock = (reqStart - alignedBlockStart).toInt()
                            val fetchStart = if (alignedBlockStart >= 16L) alignedBlockStart - 16L else 0L
                            val fetchEnd = reqEnd

                            val cdnConn = (java.net.URL(cdnUrl).openConnection() as java.net.HttpURLConnection).apply {
                                connectTimeout = 15_000
                                readTimeout = 20_000
                                setRequestProperty("User-Agent", "WhatsApp/2.26 Android")
                                setRequestProperty("Range", "bytes=$fetchStart-$fetchEnd")
                            }
                            val cdnCode = cdnConn.responseCode
                            if (cdnCode !in 200..299) {
                                cdnConn.disconnect()
                                return@runCatching
                            }

                            val out = sock.getOutputStream()
                            val contentLen = (reqEnd - reqStart + 1L).coerceAtLeast(0L)
                            val status = if (isRange) "HTTP/1.1 206 Partial Content" else "HTTP/1.1 200 OK"
                            val headers = buildString {
                                append("$status\r\n")
                                append("Content-Type: $mime\r\n")
                                append("Accept-Ranges: bytes\r\n")
                                append("Content-Length: $contentLen\r\n")
                                if (isRange) {
                                    append("Content-Range: bytes $reqStart-$reqEnd/$cipherTotalLen\r\n")
                                }
                                append("Connection: close\r\n\r\n")
                            }
                            out.write(headers.toByteArray())

                            cdnConn.inputStream.use { input ->
                                val ivBuf = if (alignedBlockStart >= 16L) {
                                    val b = ByteArray(16)
                                    var read = 0
                                    while (read < 16) {
                                        val n = input.read(b, read, 16 - read)
                                        if (n <= 0) break
                                        read += n
                                    }
                                    if (read < 16) return@use
                                    b
                                } else {
                                    rootIv
                                }

                                val cipher = javax.crypto.Cipher.getInstance("AES/CBC/NoPadding")
                                cipher.init(
                                    javax.crypto.Cipher.DECRYPT_MODE,
                                    javax.crypto.spec.SecretKeySpec(cipherKey, "AES"),
                                    javax.crypto.spec.IvParameterSpec(ivBuf),
                                )

                                val buf = ByteArray(16 * 1024)
                                var carry = ByteArray(0)
                                var toSkip = skipInFirstBlock
                                var remaining = contentLen
                                while (remaining > 0 && !closed.get()) {
                                    val n = input.read(buf)
                                    if (n <= 0) break
                                    val combined = if (carry.isEmpty()) buf.copyOf(n) else carry + buf.copyOf(n)
                                    val usableLen = (combined.size / 16) * 16
                                    carry = if (usableLen < combined.size) combined.copyOfRange(usableLen, combined.size) else ByteArray(0)
                                    if (usableLen == 0) continue

                                    val dec = cipher.update(combined, 0, usableLen) ?: continue
                                    val off = toSkip.coerceAtMost(dec.size)
                                    toSkip -= off
                                    val avail = (dec.size - off).toLong().coerceAtMost(remaining).toInt()
                                    if (avail > 0) {
                                        out.write(dec, off, avail)
                                        remaining -= avail
                                    }
                                }
                                out.flush()
                            }
                            cdnConn.disconnect()
                        }
                    }
                }
            }
        }

        val closeable = java.io.Closeable {
            if (closed.compareAndSet(false, true)) {
                runCatching { server.close() }
                runCatching { pool.shutdownNow() }
            }
        }
        return StreamProxyHandle(streamUrl, closeable)
    }

    private fun showStreamDialog(
        context: android.content.Context,
        streamUrl: String,
        mime: String,
        proxyCloseable: java.io.Closeable,
        cdnUrl: String,
        cipherKey: ByteArray,
        iv: ByteArray,
    ) {
        val dp = { v: Float ->
            android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics
            ).toInt()
        }
        val dialog = android.app.Dialog(context)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
        dialog.setOnDismissListener { runCatching { proxyCloseable.close() } }

        val root = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF0B141A.toInt())
                cornerRadius = dp(20f).toFloat()
            }
            clipToOutline = true
        }
        val topBar = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF1F2C34.toInt())
            setPadding(dp(16f), dp(10f), dp(12f), dp(10f))
        }
        topBar.addView(android.widget.TextView(context).apply {
            text = "NexFusion Stream Preview"
            textSize = 15.5f
            setTypeface(android.graphics.Typeface.DEFAULT_BOLD)
            setTextColor(0xFFE9EDEF.toInt())
            layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        topBar.addView(android.widget.ImageView(context).apply {
            setImageDrawable(createCloseIconDrawable(context))
            layoutParams = android.widget.LinearLayout.LayoutParams(dp(34f), dp(34f))
            setOnClickListener { dialog.dismiss() }
        })
        root.addView(topBar)

        val mediaContainer = android.widget.FrameLayout(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            clipToOutline = true
            layoutParams = android.widget.LinearLayout.LayoutParams(android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        val videoView = android.widget.VideoView(context).apply {
            setVideoURI(android.net.Uri.parse(streamUrl))
            layoutParams = android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.view.Gravity.CENTER,
            )
        }
        mediaContainer.addView(videoView)

        val dpF = { v: Float ->
            android.util.TypedValue.applyDimension(
                android.util.TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics
            )
        }

        val controlsBar = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            setBackgroundColor(0xFF1F2C34.toInt())
            setPadding(dp(18f), dp(10f), dp(18f), dp(12f))
        }

        fun formatTime(ms: Int): String {
            val totalSec = (ms / 1000).coerceAtLeast(0)
            val mins = totalSec / 60
            val secs = totalSec % 60
            return String.format(java.util.Locale.US, "%02d:%02d", mins, secs)
        }

        val timeText = android.widget.TextView(context).apply {
            text = "00:00 / 00:00"
            textSize = 11.5f
            setTextColor(0xFFAEBAC1.toInt())
            gravity = android.view.Gravity.END
        }
        val seekBar = android.widget.SeekBar(context).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(0xFF00A884.toInt())
            thumbTintList = android.content.res.ColorStateList.valueOf(0xFF00A884.toInt())
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0x44FFFFFF)
        }
        controlsBar.addView(seekBar, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
        ))

        fun createMediaIcon(type: Int): android.graphics.drawable.Drawable {
            return createVectorCircleDrawable(
                context,
                0xFF00A884.toInt(),
            ) { canvas, cx, cy, r, paint ->
                val fill = android.graphics.Paint(paint).apply {
                    style = android.graphics.Paint.Style.FILL
                }
                when (type) {
                    0 -> { // Rewind
                        val h = r * 0.62f
                        val w = r * 0.36f
                        val path = android.graphics.Path().apply {
                            moveTo(cx, cy - h / 2f); lineTo(cx - w, cy); lineTo(cx, cy + h / 2f); close()
                            moveTo(cx + w, cy - h / 2f); lineTo(cx, cy); lineTo(cx + w, cy + h / 2f); close()
                        }
                        canvas.drawPath(path, fill)
                    }
                    1 -> { // Pause
                        val h = r * 0.64f
                        val bw = r * 0.20f
                        val gap = r * 0.20f
                        canvas.drawRoundRect(cx - gap / 2f - bw, cy - h / 2f, cx - gap / 2f, cy + h / 2f, dpF(1.5f), dpF(1.5f), fill)
                        canvas.drawRoundRect(cx + gap / 2f, cy - h / 2f, cx + gap / 2f + bw, cy + h / 2f, dpF(1.5f), dpF(1.5f), fill)
                    }
                    2 -> { // Play
                        val h = r * 0.68f
                        val w = r * 0.56f
                        val left = cx - w * 0.42f
                        val path = android.graphics.Path().apply {
                            moveTo(left, cy - h / 2f); lineTo(left + w, cy); lineTo(left, cy + h / 2f); close()
                        }
                        canvas.drawPath(path, fill)
                    }
                    3 -> { // Forward
                        val h = r * 0.62f
                        val w = r * 0.36f
                        val path = android.graphics.Path().apply {
                            moveTo(cx - w, cy - h / 2f); lineTo(cx, cy); lineTo(cx - w, cy + h / 2f); close()
                            moveTo(cx, cy - h / 2f); lineTo(cx + w, cy); lineTo(cx, cy + h / 2f); close()
                        }
                        canvas.drawPath(path, fill)
                    }
                }
            }
        }

        val btnRow = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(dp(4f), dp(4f), dp(4f), 0)
        }
        val ctrlBtnSize = dp(34f)
        val rewBtn = android.widget.ImageView(context).apply {
            setImageDrawable(createMediaIcon(0))
            layoutParams = android.widget.LinearLayout.LayoutParams(ctrlBtnSize, ctrlBtnSize)
            setOnClickListener {
                val target = (videoView.currentPosition - 10_000).coerceAtLeast(0)
                videoView.seekTo(target)
            }
        }
        val playPauseBtn = android.widget.ImageView(context).apply {
            setImageDrawable(createMediaIcon(1))
            layoutParams = android.widget.LinearLayout.LayoutParams(dp(38f), dp(38f)).apply {
                marginStart = dp(12f)
                marginEnd = dp(12f)
            }
            setOnClickListener {
                if (videoView.isPlaying) {
                    videoView.pause()
                    setImageDrawable(createMediaIcon(2))
                } else {
                    videoView.start()
                    setImageDrawable(createMediaIcon(1))
                }
            }
        }
        val fwdBtn = android.widget.ImageView(context).apply {
            setImageDrawable(createMediaIcon(3))
            layoutParams = android.widget.LinearLayout.LayoutParams(ctrlBtnSize, ctrlBtnSize)
            setOnClickListener {
                val dur = videoView.duration.coerceAtLeast(0)
                val target = (videoView.currentPosition + 10_000).let { if (dur > 0) it.coerceAtMost(dur) else it }
                videoView.seekTo(target)
            }
        }
        btnRow.addView(rewBtn)
        btnRow.addView(playPauseBtn)
        btnRow.addView(fwdBtn)
        btnRow.addView(timeText, android.widget.LinearLayout.LayoutParams(
            0,
            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
            1f,
        ))
        controlsBar.addView(btnRow)

        var userSeeking = false
        seekBar.setOnSeekBarChangeListener(object : android.widget.SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: android.widget.SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    timeText.text = "${formatTime(progress)} / ${formatTime(videoView.duration)}"
                }
            }
            override fun onStartTrackingTouch(sb: android.widget.SeekBar?) { userSeeking = true }
            override fun onStopTrackingTouch(sb: android.widget.SeekBar?) {
                userSeeking = false
                videoView.seekTo(sb?.progress ?: 0)
            }
        })

        val uiHandler = android.os.Handler(android.os.Looper.getMainLooper())
        var lastPlayingUi = true
        val progressUpdater = object : Runnable {
            override fun run() {
                if (dialog.isShowing) {
                    val dur = videoView.duration.coerceAtLeast(0)
                    val pos = videoView.currentPosition.coerceAtLeast(0)
                    if (!userSeeking && dur > 0) {
                        seekBar.max = dur
                        seekBar.progress = pos
                        timeText.text = "${formatTime(pos)} / ${formatTime(dur)}"
                    }
                    val nowPlaying = videoView.isPlaying
                    if (nowPlaying != lastPlayingUi) {
                        lastPlayingUi = nowPlaying
                        playPauseBtn.setImageDrawable(createMediaIcon(if (nowPlaying) 1 else 2))
                    }
                    uiHandler.postDelayed(this, 400L)
                }
            }
        }

        videoView.setOnPreparedListener { mp ->
            mp.isLooping = true
            videoView.start()
            uiHandler.post(progressUpdater)
        }
        dialog.setOnDismissListener {
            uiHandler.removeCallbacks(progressUpdater)
            runCatching { proxyCloseable.close() }
        }

        val bottomOverlay = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val overlayBtnSize = dp(38f)
        val dlBtn = android.widget.ImageView(context).apply {
            setImageDrawable(createDownloadIconDrawable(context))
            layoutParams = android.widget.LinearLayout.LayoutParams(overlayBtnSize, overlayBtnSize).apply {
                marginEnd = dp(10f)
            }
            setOnClickListener {
                android.widget.Toast.makeText(context, "Downloading to Downloads...", android.widget.Toast.LENGTH_SHORT).show()
                java.util.concurrent.Executors.newSingleThreadExecutor().execute {
                    runCatching {
                        val conn = (java.net.URL(cdnUrl).openConnection() as java.net.HttpURLConnection).apply {
                            connectTimeout = 15_000
                            readTimeout = 30_000
                            setRequestProperty("User-Agent", "WhatsApp/2.26 Android")
                        }
                        val encBytes = conn.inputStream.use { it.readBytes() }
                        conn.disconnect()
                        val cipherData = encBytes.copyOfRange(0, encBytes.size - 10)
                        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
                        cipher.init(
                            javax.crypto.Cipher.DECRYPT_MODE,
                            javax.crypto.spec.SecretKeySpec(cipherKey, "AES"),
                            javax.crypto.spec.IvParameterSpec(iv),
                        )
                        val plain = cipher.doFinal(cipherData)
                        val ext = if (mime.startsWith("audio")) "ogg" else "mp4"
                        val tmp = File(context.cacheDir, "nf_dl_${System.currentTimeMillis()}.$ext")
                        tmp.writeBytes(plain)
                        saveToDownloads(context, tmp, "Preview")
                        tmp.delete()
                    }.onFailure { err ->
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            android.widget.Toast.makeText(context, "Download failed: ${err.message}", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
        var isFull = false
        val fullBtn = android.widget.ImageView(context).apply {
            setImageDrawable(createFullscreenIconDrawable(context, false))
            layoutParams = android.widget.LinearLayout.LayoutParams(overlayBtnSize, overlayBtnSize)
        }
        fun applyStreamWindowSize(full: Boolean) {
            val win = dialog.window ?: return
            win.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            if (full) {
                (root.background as? android.graphics.drawable.GradientDrawable)?.cornerRadius = 0f
                win.setLayout(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                )
                fullBtn.setImageDrawable(createFullscreenIconDrawable(context, true))
            } else {
                (root.background as? android.graphics.drawable.GradientDrawable)?.cornerRadius = dpF(20f)
                val dm = context.resources.displayMetrics
                win.setLayout((dm.widthPixels * 0.92f).toInt(), (dm.heightPixels * 0.72f).toInt())
                fullBtn.setImageDrawable(createFullscreenIconDrawable(context, false))
            }
        }
        fullBtn.setOnClickListener {
            isFull = !isFull
            applyStreamWindowSize(isFull)
        }
        bottomOverlay.addView(dlBtn)
        bottomOverlay.addView(fullBtn)
        mediaContainer.addView(
            bottomOverlay,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.BOTTOM or android.view.Gravity.END,
            ).apply { setMargins(dp(12f), dp(12f), dp(12f), dp(12f)) },
        )
        root.addView(mediaContainer)
        root.addView(controlsBar)

        dialog.setContentView(root)
        applyStreamWindowSize(false)
        dialog.show()
    }

    private fun createVectorCircleDrawable(
        context: android.content.Context,
        bgColor: Int,
        drawIcon: (android.graphics.Canvas, Float, Float, Float, android.graphics.Paint) -> Unit,
    ): android.graphics.drawable.Drawable {
        val density = context.resources.displayMetrics.density
        return object : android.graphics.drawable.Drawable() {
            private val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = bgColor
                style = android.graphics.Paint.Style.FILL
            }
            private val fgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 1.9f * density
                strokeCap = android.graphics.Paint.Cap.ROUND
                strokeJoin = android.graphics.Paint.Join.ROUND
            }

            override fun draw(canvas: android.graphics.Canvas) {
                val b = bounds
                val cx = b.exactCenterX()
                val cy = b.exactCenterY()
                val r = minOf(b.width(), b.height()) / 2f
                if (bgColor != 0) canvas.drawCircle(cx, cy, r, bgPaint)
                drawIcon(canvas, cx, cy, r, fgPaint)
            }

            override fun setAlpha(alpha: Int) {
                bgPaint.alpha = alpha
                fgPaint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
                fgPaint.colorFilter = colorFilter
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }
    }

    private fun createCloseIconDrawable(context: android.content.Context) =
        createVectorCircleDrawable(context, 0x33FFFFFF) { c, cx, cy, r, p ->
            val s = r * 0.36f
            c.drawLine(cx - s, cy - s, cx + s, cy + s, p)
            c.drawLine(cx + s, cy - s, cx - s, cy + s, p)
        }

    private fun createDownloadIconDrawable(context: android.content.Context) =
        createVectorCircleDrawable(context, 0x88000000.toInt()) { c, cx, cy, r, p ->
            val s = r * 0.38f
            c.drawLine(cx, cy - s, cx, cy + s * 0.45f, p)
            c.drawLine(cx - s * 0.55f, cy + s * 0.05f, cx, cy + s * 0.55f, p)
            c.drawLine(cx + s * 0.55f, cy + s * 0.05f, cx, cy + s * 0.55f, p)
            c.drawLine(cx - s * 0.7f, cy + s * 0.85f, cx + s * 0.7f, cy + s * 0.85f, p)
        }

    private fun createFullscreenIconDrawable(context: android.content.Context, expanded: Boolean) =
        createVectorCircleDrawable(context, 0x88000000.toInt()) { c, cx, cy, r, p ->
            val s = r * 0.38f
            val k = r * 0.16f
            if (!expanded) {
                // Expand corners
                c.drawLine(cx - s, cy - s, cx - k, cy - s, p)
                c.drawLine(cx - s, cy - s, cx - s, cy - k, p)
                c.drawLine(cx + s, cy - s, cx + k, cy - s, p)
                c.drawLine(cx + s, cy - s, cx + s, cy - k, p)
                c.drawLine(cx - s, cy + s, cx - k, cy + s, p)
                c.drawLine(cx - s, cy + s, cx - s, cy + k, p)
                c.drawLine(cx + s, cy + s, cx + k, cy + s, p)
                c.drawLine(cx + s, cy + s, cx + s, cy + k, p)
            } else {
                // Collapse corners
                c.drawLine(cx - k, cy - k, cx - s, cy - k, p)
                c.drawLine(cx - k, cy - k, cx - k, cy - s, p)
                c.drawLine(cx + k, cy - k, cx + s, cy - k, p)
                c.drawLine(cx + k, cy - k, cx + k, cy - s, p)
                c.drawLine(cx - k, cy + k, cx - s, cy + k, p)
                c.drawLine(cx - k, cy + k, cx - k, cy + s, p)
                c.drawLine(cx + k, cy + k, cx + s, cy + k, p)
                c.drawLine(cx + k, cy + k, cx + k, cy + s, p)
            }
        }

    private fun showFileDialog(context: android.content.Context, file: File, mime: String) {
        if ((mime.equals("application/pdf", ignoreCase = true) || file.extension.equals("pdf", ignoreCase = true)) &&
            context is android.app.Activity
        ) {
            val uri = android.net.Uri.fromFile(file)
            val extIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            WhatsAppSettingsInjector.showPdfPreviewDialog(context, uri, extIntent)
            return
        }
        fun dp(v: Float): Int = android.util.TypedValue.applyDimension(
            android.util.TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics
        ).toInt()

        var isFullScreen = false
        val dialog = android.app.Dialog(context, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)

        val root = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            background = android.graphics.drawable.GradientDrawable().apply {
                setColor(0xFF0B141A.toInt())
                cornerRadius = dp(20f).toFloat()
            }
            clipToOutline = true
        }

        val topBar = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(0xFF1F2C34.toInt())
            setPadding(dp(16f), dp(10f), dp(12f), dp(10f))
        }

        val titleView = android.widget.TextView(context).apply {
            text = "NexFusion Preview"
            textSize = 15.5f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setTextColor(0xFFE9EDEF.toInt())
            layoutParams = android.widget.LinearLayout.LayoutParams(
                0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            )
        }

        val iconSize = dp(34f)
        val closeBtn = android.widget.ImageView(context).apply {
            setImageDrawable(createCloseIconDrawable(context))
            layoutParams = android.widget.LinearLayout.LayoutParams(iconSize, iconSize)
            setOnClickListener { dialog.dismiss() }
        }

        topBar.addView(titleView)
        topBar.addView(closeBtn)
        root.addView(topBar)

        val mediaContainer = android.widget.FrameLayout(context).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f,
            )
        }

        val mediaView: android.view.View = if (mime.startsWith("video")) {
            android.widget.VideoView(context).apply {
                setVideoPath(file.absolutePath)
                setOnPreparedListener { mp -> mp.isLooping = true; start() }
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.view.Gravity.CENTER,
                )
            }
        } else {
            android.widget.ImageView(context).apply {
                setImageBitmap(android.graphics.BitmapFactory.decodeFile(file.absolutePath))
                adjustViewBounds = true
                scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                layoutParams = android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                    android.view.Gravity.CENTER,
                )
            }
        }
        mediaContainer.addView(mediaView)

        // Bottom-right overlay icons: Download + Fullscreen
        val bottomOverlay = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val overlayBtnSize = dp(38f)
        val dlBtn = android.widget.ImageView(context).apply {
            setImageDrawable(createDownloadIconDrawable(context))
            layoutParams = android.widget.LinearLayout.LayoutParams(overlayBtnSize, overlayBtnSize).apply {
                marginEnd = dp(10f)
            }
            setOnClickListener {
                java.util.concurrent.Executors.newSingleThreadExecutor().execute {
                    saveToDownloads(context, file, "Preview")
                }
            }
        }
        val fullBtn = android.widget.ImageView(context).apply {
            setImageDrawable(createFullscreenIconDrawable(context, false))
            layoutParams = android.widget.LinearLayout.LayoutParams(overlayBtnSize, overlayBtnSize)
        }
        bottomOverlay.addView(dlBtn)
        bottomOverlay.addView(fullBtn)
        val overlayLp = android.widget.FrameLayout.LayoutParams(
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
            android.view.Gravity.BOTTOM or android.view.Gravity.END,
        ).apply {
            setMargins(dp(14f), dp(14f), dp(14f), dp(14f))
        }
        mediaContainer.addView(bottomOverlay, overlayLp)
        root.addView(mediaContainer)

        fun applyWindowSize(full: Boolean) {
            val win = dialog.window ?: return
            win.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            if (full) {
                (root.background as? android.graphics.drawable.GradientDrawable)?.cornerRadius = 0f
                win.setLayout(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                )
                fullBtn.setImageDrawable(createFullscreenIconDrawable(context, true))
            } else {
                (root.background as? android.graphics.drawable.GradientDrawable)?.cornerRadius = dp(20f).toFloat()
                win.setLayout(
                    io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper.responsiveDialogWidth(context),
                    io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper.responsiveDialogMaxHeight(context, 0.75f),
                )
                fullBtn.setImageDrawable(createFullscreenIconDrawable(context, false))
            }
        }

        fullBtn.setOnClickListener {
            isFullScreen = !isFullScreen
            applyWindowSize(isFullScreen)
        }

        dialog.setContentView(root)
        applyWindowSize(false)
        dialog.show()
    }

    fun createPreviewIconDrawable(context: android.content.Context): android.graphics.drawable.Drawable {
        val density = context.resources.displayMetrics.density
        return object : android.graphics.drawable.Drawable() {
            private val bgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x55000000
                style = android.graphics.Paint.Style.FILL
            }
            private val fgPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = android.graphics.Paint.Style.STROKE
                strokeWidth = 1.8f * density
                strokeCap = android.graphics.Paint.Cap.ROUND
                strokeJoin = android.graphics.Paint.Join.ROUND
            }
            private val fillPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = android.graphics.Color.WHITE
                style = android.graphics.Paint.Style.FILL
            }

            override fun draw(canvas: android.graphics.Canvas) {
                val b = bounds
                val cx = b.exactCenterX()
                val cy = b.exactCenterY()
                val r = minOf(b.width(), b.height()) / 2f
                canvas.drawCircle(cx, cy, r, bgPaint)

                // Crisp 4-point sparkle + inner dot (unique preview glyph matching forward icon style)
                val s = r * 0.48f
                val path = android.graphics.Path().apply {
                    moveTo(cx, cy - s)
                    quadTo(cx, cy, cx + s, cy)
                    quadTo(cx, cy, cx, cy + s)
                    quadTo(cx, cy, cx - s, cy)
                    quadTo(cx, cy, cx, cy - s)
                    close()
                }
                canvas.drawPath(path, fgPaint)
                canvas.drawCircle(cx, cy, r * 0.10f, fillPaint)
            }

            override fun setAlpha(alpha: Int) {
                bgPaint.alpha = alpha
                fgPaint.alpha = alpha
                fillPaint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
                fgPaint.colorFilter = colorFilter
                fillPaint.colorFilter = colorFilter
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }
    }
}

internal class WhatsAppEditHistoryStore(context: android.content.Context) :
    android.database.sqlite.SQLiteOpenHelper(context.applicationContext ?: context, "nf_wa_edits.db", null, 2) {

    override fun onCreate(db: android.database.sqlite.SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS edits (id INTEGER PRIMARY KEY AUTOINCREMENT, msg_key TEXT, body TEXT, ts INTEGER)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_msg_key ON edits(msg_key)")
        db.execSQL("CREATE TABLE IF NOT EXISTS key_aliases (alias_key TEXT PRIMARY KEY, canonical_key TEXT)")
    }

    override fun onUpgrade(db: android.database.sqlite.SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("CREATE TABLE IF NOT EXISTS key_aliases (alias_key TEXT PRIMARY KEY, canonical_key TEXT)")
        }
    }

    fun linkAlias(aliasKey: String?, canonicalKey: String?) {
        if (aliasKey.isNullOrBlank() || canonicalKey.isNullOrBlank() || aliasKey == canonicalKey) return
        runCatching {
            val root = resolveCanonicalKey(canonicalKey)
            val cv = android.content.ContentValues().apply {
                put("alias_key", aliasKey)
                put("canonical_key", root)
            }
            writableDatabase.insertWithOnConflict("key_aliases", null, cv, android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE)
        }
    }

    fun resolveCanonicalKey(key: String): String {
        if (key.isBlank()) return key
        var curr = key
        runCatching {
            val seen = HashSet<String>(4)
            while (seen.add(curr)) {
                val next = readableDatabase.rawQuery(
                    "SELECT canonical_key FROM key_aliases WHERE alias_key = ? LIMIT 1",
                    arrayOf(curr),
                ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
                if (next.isNullOrBlank() || next == curr) break
                curr = next
            }
        }
        return curr
    }

    fun record(msgKey: String, body: String, ts: Long) {
        if (msgKey.isBlank() || body.isBlank()) return
        runCatching {
            val canonical = resolveCanonicalKey(msgKey)
            val lastBody = readableDatabase.rawQuery(
                "SELECT body FROM edits WHERE msg_key = ? ORDER BY id DESC LIMIT 1",
                arrayOf(canonical),
            ).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            if (lastBody == body) return
            val cv = android.content.ContentValues().apply {
                put("msg_key", canonical)
                put("body", body)
                put("ts", ts)
            }
            writableDatabase.insert("edits", null, cv)
        }
    }

    fun getHistory(msgKey: String): List<Pair<String, Long>> {
        if (msgKey.isBlank()) return emptyList()
        val canonical = resolveCanonicalKey(msgKey)
        val out = mutableListOf<Pair<String, Long>>()
        runCatching {
            readableDatabase.rawQuery(
                "SELECT body, ts FROM edits WHERE msg_key = ? ORDER BY ts DESC, id DESC",
                arrayOf(canonical),
            ).use { c ->
                while (c.moveToNext()) {
                    out.add(c.getString(0) to c.getLong(1))
                }
            }
        }
        return out
    }

    companion object {
        private fun buildDiffSpannable(oldText: String, newText: String, dark: Boolean): CharSequence {
            val oldTokens = Regex("\\S+|\\s+").findAll(oldText).map { it.value }.toList()
            val newTokens = Regex("\\S+|\\s+").findAll(newText).map { it.value }.toList()
            if (oldTokens.size * newTokens.size > 4000) return newText

            val n = oldTokens.size
            val m = newTokens.size
            val dp = Array(n + 1) { IntArray(m + 1) }
            for (i in n - 1 downTo 0) {
                for (j in m - 1 downTo 0) {
                    dp[i][j] = if (oldTokens[i] == newTokens[j]) {
                        dp[i + 1][j + 1] + 1
                    } else {
                        maxOf(dp[i + 1][j], dp[i][j + 1])
                    }
                }
            }

            val addBg = if (dark) 0x442EA043 else 0x332EA043
            val addFg = if (dark) 0xFF56D364.toInt() else 0xFF1A7F37.toInt()
            val delBg = if (dark) 0x44F85149 else 0x33CF222E
            val delFg = if (dark) 0xFFFF7B72.toInt() else 0xFFCF222E.toInt()

            val sb = android.text.SpannableStringBuilder()
            var i = 0
            var j = 0
            while (i < n || j < m) {
                when {
                    i < n && j < m && oldTokens[i] == newTokens[j] -> {
                        sb.append(newTokens[j])
                        i++
                        j++
                    }
                    j < m && (i == n || dp[i][j + 1] >= dp[i + 1][j]) -> {
                        val tok = newTokens[j++]
                        val start = sb.length
                        sb.append(tok)
                        if (tok.isNotBlank()) {
                            sb.setSpan(android.text.style.BackgroundColorSpan(addBg), start, sb.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                            sb.setSpan(android.text.style.ForegroundColorSpan(addFg), start, sb.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    }
                    else -> {
                        val tok = oldTokens[i++]
                        val start = sb.length
                        sb.append(tok)
                        if (tok.isNotBlank()) {
                            sb.setSpan(android.text.style.BackgroundColorSpan(delBg), start, sb.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                            sb.setSpan(android.text.style.ForegroundColorSpan(delFg), start, sb.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                            sb.setSpan(android.text.style.StrikethroughSpan(), start, sb.length, android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                        }
                    }
                }
            }
            return sb
        }

        private fun unwrapActivity(ctx: android.content.Context): android.app.Activity? {
            var c: android.content.Context? = ctx
            while (c is android.content.ContextWrapper) {
                if (c is android.app.Activity) return c
                c = c.baseContext
            }
            return c as? android.app.Activity
        }

        fun showEditHistoryDialog(
            context: android.content.Context,
            versions: List<Pair<String, Long>>,
            currentText: String? = null,
        ) {
            val hostCtx = unwrapActivity(context) ?: context
            runCatching {
                showEditHistoryDialogInternal(hostCtx, versions, currentText)
            }.onFailure {
                val fmt = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault())
                val body = if (versions.isEmpty()) {
                    currentText ?: "No previous versions recorded for this message yet."
                } else {
                    versions.joinToString("\n\n") { (txt, ts) -> "[${fmt.format(java.util.Date(ts))}]\n$txt" }
                }
                runCatching {
                    android.app.AlertDialog.Builder(hostCtx)
                        .setTitle("Edit History")
                        .setMessage(body)
                        .setPositiveButton("Close", null)
                        .show()
                }
            }
        }

        private fun showEditHistoryDialogInternal(
            context: android.content.Context,
            versions: List<Pair<String, Long>>,
            currentText: String? = null,
        ) {
            val all = versions.toMutableList()
            if (!currentText.isNullOrBlank() && all.none { it.first == currentText }) {
                all.add(0, currentText to System.currentTimeMillis())
            }
            val list = all

            val dm = context.resources.displayMetrics
            val dark = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                android.content.res.Configuration.UI_MODE_NIGHT_YES
            val bg = if (dark) 0xFF1F2C34.toInt() else 0xFFFFFFFF.toInt()
            val cardBg = if (dark) 0xFF111B21.toInt() else 0xFFF0F2F5.toInt()
            val textPrimary = if (dark) 0xFFE9EDEF.toInt() else 0xFF111B21.toInt()
            val textSecondary = if (dark) 0xFF8696A0.toInt() else 0xFF667781.toInt()
            val accent = 0xFF00A884.toInt()
            val dp = { v: Int -> (v * dm.density).toInt() }

            val root = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding(dp(20), dp(18), dp(20), dp(16))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(bg)
                    cornerRadius = dp(24).toFloat()
                }
            }

            val header = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.HORIZONTAL
                gravity = android.view.Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(12))
            }
            val title = android.widget.TextView(context).apply {
                text = "Edit History"
                textSize = 18f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(textPrimary)
                layoutParams = android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            var showDiff = true
            val diffPill = android.widget.TextView(context).apply {
                textSize = 12f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setPadding(dp(12), dp(6), dp(12), dp(6))
            }
            fun updateDiffPill() {
                diffPill.text = if (showDiff) "Changes: ON" else "Changes: OFF"
                diffPill.setTextColor(if (showDiff) 0xFFFFFFFF.toInt() else textSecondary)
                diffPill.background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(if (showDiff) accent else cardBg)
                    cornerRadius = dp(14).toFloat()
                }
            }
            updateDiffPill()

            header.addView(title)
            if (list.size > 1) header.addView(diffPill)
            root.addView(header)

            val maxScrollH = (dm.heightPixels * 0.60f).toInt()
            val scroll = object : android.widget.ScrollView(context) {
                override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                    val capped = android.view.View.MeasureSpec.makeMeasureSpec(maxScrollH, android.view.View.MeasureSpec.AT_MOST)
                    super.onMeasure(widthMeasureSpec, capped)
                }
            }.apply {
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                )
            }
            val container = android.widget.LinearLayout(context).apply {
                orientation = android.widget.LinearLayout.VERTICAL
            }
            val fmt = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault())

            fun renderCards() {
                container.removeAllViews()
                if (list.isEmpty()) {
                    container.addView(android.widget.TextView(context).apply {
                        text = "No previous versions recorded for this message yet."
                        textSize = 14f
                        setTextColor(textSecondary)
                        setPadding(dp(4), dp(8), dp(4), dp(8))
                    })
                    return
                }
                list.forEachIndexed { idx, (body, ts) ->
                    val card = android.widget.LinearLayout(context).apply {
                        orientation = android.widget.LinearLayout.VERTICAL
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                        background = android.graphics.drawable.GradientDrawable().apply {
                            setColor(cardBg)
                            cornerRadius = dp(14).toFloat()
                        }
                        layoutParams = android.widget.LinearLayout.LayoutParams(
                            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { bottomMargin = dp(8) }
                    }
                    val badge = when {
                        idx == 0 -> "Latest"
                        idx == list.lastIndex -> "Earlier"
                        else -> "Version ${list.size - idx}"
                    }
                    card.addView(android.widget.TextView(context).apply {
                        text = "$badge • ${fmt.format(java.util.Date(ts))}"
                        textSize = 11.5f
                        setTypeface(typeface, if (idx == 0) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                        setTextColor(if (idx == 0) accent else textSecondary)
                        setPadding(0, 0, 0, dp(4))
                    })
                    val older = list.getOrNull(idx + 1)?.first
                    val display: CharSequence = if (showDiff && older != null) {
                        buildDiffSpannable(older, body, dark)
                    } else {
                        body
                    }
                    card.addView(android.widget.TextView(context).apply {
                        text = display
                        textSize = 14.5f
                        setTextColor(textPrimary)
                        setTextIsSelectable(true)
                    })
                    container.addView(card)
                }
            }

            renderCards()
            diffPill.setOnClickListener {
                showDiff = !showDiff
                updateDiffPill()
                renderCards()
            }

            scroll.addView(container)
            root.addView(scroll)

            val dialog = android.app.Dialog(context)
            dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)

            val closeBtn = android.widget.TextView(context).apply {
                text = "Close"
                textSize = 14f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                setTextColor(0xFFFFFFFF.toInt())
                gravity = android.view.Gravity.CENTER
                setPadding(dp(20), dp(10), dp(20), dp(10))
                background = android.graphics.drawable.GradientDrawable().apply {
                    setColor(accent)
                    cornerRadius = dp(20).toFloat()
                }
                layoutParams = android.widget.LinearLayout.LayoutParams(
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = android.view.Gravity.END
                    topMargin = dp(12)
                }
                setOnClickListener { dialog.dismiss() }
            }
            root.addView(closeBtn)

            dialog.setContentView(root)
            dialog.window?.apply {
                setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper.applyResponsiveWindowWidth(this, context)
            }
            dialog.show()
        }
    }
}

internal object WhatsAppTranslateHelper {
    private val executor = java.util.concurrent.Executors.newFixedThreadPool(2)
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    fun translate(text: String, targetLang: String = "en", onResult: (Result<String>) -> Unit) {
        if (text.isBlank()) {
            mainHandler.post { onResult(Result.success(text)) }
            return
        }
        executor.execute {
            val res = runCatching {
                val url = "https://translate.googleapis.com/translate_a/single?client=gtx&dt=t&sl=auto&tl=" +
                    java.net.URLEncoder.encode(targetLang, "UTF-8") + "&q=" +
                    java.net.URLEncoder.encode(text, "UTF-8")
                val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("User-Agent", "Mozilla/5.0")
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val parts = org.json.JSONArray(body).getJSONArray(0)
                buildString {
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONArray(i) ?: continue
                        if (!part.isNull(0)) append(part.getString(0))
                    }
                }.ifBlank { error("Empty translation") }
            }
            mainHandler.post { onResult(res) }
        }
    }

    fun collectTextViews(root: android.view.View, out: MutableList<android.widget.TextView>) {
        if (root is android.widget.TextView && root.visibility == android.view.View.VISIBLE) {
            val t = root.text?.toString()?.trim()
            if (!t.isNullOrBlank() && t.length >= 2 && !t.matches(Regex("^\\d{1,2}:\\d{2}(\\s?[AP]M)?$"))) {
                out.add(root)
            }
            return
        }
        if (root is android.view.ViewGroup) {
            for (i in 0 until root.childCount) {
                collectTextViews(root.getChildAt(i), out)
            }
        }
    }
}
