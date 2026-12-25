package io.github.a092devs.nexfusion.extras.whatsapp
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationManager
import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.drawable.GradientDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.media.MediaRecorder
import android.os.Build
import android.os.Environment
import android.text.InputFilter
import android.util.DisplayMetrics
import android.util.SparseArray
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.SurfaceView
import android.view.Window
import android.view.WindowManager
import android.widget.AbsListView
import android.widget.EditText
import java.io.File
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.atomic.AtomicLong
import org.luckypray.dexkit.query.enums.StringMatchType

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.TextUtils
import android.util.LruCache
import android.view.ActionMode
import android.view.Gravity
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.whatsapp.fingerprints.*
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Field
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

internal object WhatsAppFeatureFlags {
    @Volatile var disableViewOnce = false
    @Volatile var downloadViewOnce = false
    @Volatile var downloadStatus = false
    @Volatile var downloadProfile = false
    @Volatile var mediaPreview = false
    @Volatile var showLastSeenOnline = false
    @Volatile var antiRevoke = false
    @Volatile var antiRevokeStatus = false
    @Volatile var antiRevokeStyle = "text"
    @Volatile var antiDisappearing = false
    @Volatile var showEditHistory = false
    @Volatile var stripCopyTimestamps = false
    @Volatile var stripCopySenderName = false
    @Volatile var translateMessages = false
    @Volatile var antiBanSpoofer = false
    @Volatile var deleteAnytime = false
    @Volatile var hideForwardTag = false
    @Volatile var removeForwardLimit = false
    @Volatile var unlimitedPinnedChats = false
    @Volatile var hdMediaQuality = false
    @Volatile var blockCalls = false
    @Volatile var spoofPlayStore = false
    @Volatile var hideChannels = false
    @Volatile var hideStatusAds = false
    @Volatile var statusNoAutoSkip = false
    @Volatile var noShowMore = false
    @Volatile var hidePlayed = false
    @Volatile var audioToSticker = false
}

internal object WhatsAppPrivacyState {
    @Volatile var ghostMode = false
    @Volatile var freezeLastSeen = false
    @Volatile var hideTyping = false
    @Volatile var hideRead = false
    @Volatile var blueOnReply = false
    @Volatile var hideStatusView = false
    @Volatile var hideDelivered = false

    private val freezeHooked = AtomicBoolean(false)
    private val typingHooked = AtomicBoolean(false)
    private val readJobHooked = AtomicBoolean(false)
    private val receiptHooked = AtomicBoolean(false)
    private val stanzaHooked = AtomicBoolean(false)
    private val blueOnReplyHooked = AtomicBoolean(false)
    private val allowReadForJidUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    private val pendingReadJobs = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CopyOnWriteArrayList<Pair<Any, java.lang.reflect.Method>>>()
    private val replyFlushExecutor = Executors.newSingleThreadExecutor()

    private fun normalizeJid(rawJid: String?): String? {
        if (rawJid.isNullOrBlank()) return null
        val noRes = rawJid.substringBefore('/')
        val atIdx = noRes.indexOf('@')
        if (atIdx <= 0) return noRes.substringBefore(':')
        val user = noRes.substring(0, atIdx).substringBefore(':')
        val domain = noRes.substring(atIdx)
        return "$user$domain"
    }

    private fun isReadAllowedForJid(rawJid: String?): Boolean {
        val bare = normalizeJid(rawJid) ?: return false
        val now = System.currentTimeMillis()
        val user = bare.substringBefore('@')
        val until = allowReadForJidUntilMs[bare] ?: allowReadForJidUntilMs[user] ?: return false
        if (until > now) return true
        allowReadForJidUntilMs.remove(bare)
        allowReadForJidUntilMs.remove(user)
        return false
    }

    fun ensureFreezeHooked(patchExecutor: PatchExecutor) {
        if (!freezeHooked.compareAndSet(false, true)) return
        runCatching {
            with(patchExecutor) { ::wa_freezeLastSeenMethod.method }.let { m ->
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (freezeLastSeen) param.result = null
                    }
                })
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: FreezeLastSeen hook failed" } }
    }

    fun ensureTypingHooked(patchExecutor: PatchExecutor) {
        if (!typingHooked.compareAndSet(false, true)) return
        runCatching {
            with(patchExecutor) { ::wa_sendComposingMethod.method }.let { m ->
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (ghostMode || hideTyping) param.result = null
                    }
                })
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: HideTyping hook failed" } }
    }

    fun ensureReadHooks(patchExecutor: PatchExecutor) {
        if (readJobHooked.compareAndSet(false, true)) {
            runCatching {
                val jobClass = with(patchExecutor) { ::wa_sendReadReceiptJobClass.clazz }
                val jobMethod = with(patchExecutor) { ::wa_sendReadReceiptJobMethod.method }.apply { isAccessible = true }
                XposedBridge.hookMethod(jobMethod, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val job = param.thisObject ?: return
                        if (!jobClass.isInstance(job)) return
                        val lid = runCatching {
                            WhatsAppNodeHelper.jidRawString(XposedHelpers.getObjectField(job, "jid"))
                        }.getOrNull() ?: runCatching {
                            WhatsAppNodeHelper.jidRawString(XposedHelpers.getObjectField(job, "chatJid"))
                        }.getOrNull() ?: return
                        if (lid.isEmpty() || lid.contains("lid_me") || lid.contains("status_me")) return
                        if (isReadAllowedForJid(lid)) return
                        val isStatus = WhatsAppNodeHelper.isStatusJid(lid)
                        if (isStatus && (ghostMode || hideStatusView)) {
                            param.result = null
                        } else if (!isStatus && (ghostMode || hideRead || blueOnReply)) {
                            if (blueOnReply && !ghostMode && !hideRead) {
                                if (pendingReadJobs.size > 64) pendingReadJobs.clear()
                                val key = normalizeJid(lid) ?: lid.substringBefore('/')
                                val list = pendingReadJobs.getOrPut(key) { java.util.concurrent.CopyOnWriteArrayList() }
                                if (list.size < 20) list.add(job to jobMethod)
                            }
                            param.result = null
                        }
                    }
                })
            }.onFailure { PatcherLog.error(it) { "WhatsApp: SendReadReceiptJob hook failed" } }
        }
        if (blueOnReplyHooked.compareAndSet(false, true)) {
            runCatching {
                XposedBridge.hookAllMethods(
                    android.database.sqlite.SQLiteDatabase::class.java,
                    "insertWithOnConflict",
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!blueOnReply || ghostMode || hideRead || pendingReadJobs.isEmpty()) return
                            val table = param.args.getOrNull(0) as? String ?: return
                            val cv = param.args.getOrNull(2) as? android.content.ContentValues ?: return
                            val db = param.thisObject as? android.database.sqlite.SQLiteDatabase
                            var jid: String? = null
                            var chatRowId: Long? = null

                            when (table) {
                                "message" -> {
                                    if (cv.getAsInteger("from_me") != 1) return
                                    jid = cv.getAsString("key_remote_jid")
                                    chatRowId = cv.getAsLong("chat_row_id")
                                }
                                "message_add_on" -> {
                                    if (cv.getAsInteger("from_me") != 1) return
                                    chatRowId = cv.getAsLong("chat_row_id")?.takeIf { it > 0L }
                                    if (chatRowId == null && db != null) {
                                        val parentId = cv.getAsLong("parent_message_row_id")
                                        if (parentId != null && parentId > 0L) {
                                            chatRowId = runCatching {
                                                db.rawQuery(
                                                    "SELECT chat_row_id FROM message WHERE _id = ? LIMIT 1",
                                                    arrayOf(parentId.toString()),
                                                ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
                                            }.getOrNull()
                                        }
                                    }
                                }
                                "message_add_on_reaction" -> {
                                    val addOnId = cv.getAsLong("message_add_on_row_id") ?: return
                                    if (db != null && addOnId > 0L) {
                                        val info = runCatching {
                                            db.rawQuery(
                                                "SELECT a.from_me, COALESCE(NULLIF(a.chat_row_id, 0), m.chat_row_id) FROM message_add_on a LEFT JOIN message m ON a.parent_message_row_id = m._id WHERE a._id = ? LIMIT 1",
                                                arrayOf(addOnId.toString()),
                                            ).use { c ->
                                                if (c.moveToFirst()) c.getInt(0) to c.getLong(1) else null
                                            }
                                        }.getOrNull() ?: return
                                        if (info.first != 1) return
                                        chatRowId = info.second.takeIf { it > 0L }
                                    }
                                }
                                else -> return
                            }

                            val candidateJids = linkedSetOf<String>()
                            normalizeJid(jid)?.let { candidateJids.add(it) }
                            if (db != null && chatRowId != null && chatRowId > 0L) {
                                runCatching {
                                    db.rawQuery(
                                        """
                                        SELECT j.raw_string FROM chat c JOIN jid j ON c.jid_row_id = j._id WHERE c._id = ?
                                        UNION
                                        SELECT jl.raw_string FROM chat c JOIN jid_map jm ON c.jid_row_id = jm.jid_row_id JOIN jid jl ON jm.lid_row_id = jl._id WHERE c._id = ?
                                        UNION
                                        SELECT jp.raw_string FROM chat c JOIN jid_map jm ON c.jid_row_id = jm.lid_row_id JOIN jid jp ON jm.jid_row_id = jp._id WHERE c._id = ?
                                        """.trimIndent(),
                                        arrayOf(chatRowId.toString(), chatRowId.toString(), chatRowId.toString()),
                                    ).use { cursor ->
                                        while (cursor.moveToNext()) {
                                            normalizeJid(cursor.getString(0))?.let { candidateJids.add(it) }
                                        }
                                    }
                                }
                            }

                            flushPendingReadForJids(candidateJids)
                        }
                    },
                )
            }.onFailure { PatcherLog.error(it) { "WhatsApp: BlueOnReply SQLite hook failed" } }
        }
        if (receiptHooked.compareAndSet(false, true)) {
            runCatching {
                XposedBridge.hookMethod(with(patchExecutor) { ::wa_receiptMethod.method }, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val node = param.result ?: return
                        val type = WhatsAppNodeHelper.getAttributeValue(node, "type")
                        val toRaw = WhatsAppNodeHelper.getAttributeValue(node, "to")
                        if (WhatsAppNodeHelper.isStatusJid(toRaw)) return
                        if (isReadAllowedForJid(toRaw)) return
                        if (type == "read" && (ghostMode || hideRead || blueOnReply)) {
                            WhatsAppNodeHelper.setAttributeValue(node, "type", "inactive")
                        }
                    }
                })
            }.onFailure { PatcherLog.error(it) { "WhatsApp: Receipt hook failed" } }
        }
    }

    fun hasPendingReadJobs(): Boolean = pendingReadJobs.isNotEmpty()

    fun flushPendingReadForJid(jid: String?) {
        val norm = normalizeJid(jid)
        flushPendingReadForJids(if (norm != null) listOf(norm) else emptyList())
    }

    fun flushPendingReadForJids(jids: Collection<String>) {
        if (pendingReadJobs.isEmpty() || jids.isEmpty()) return
        val until = System.currentTimeMillis() + 6000L
        val toFlush = mutableListOf<Pair<Any, java.lang.reflect.Method>>()

        for (raw in jids) {
            val bare = normalizeJid(raw) ?: continue
            val user = bare.substringBefore('@')
            allowReadForJidUntilMs[bare] = until
            allowReadForJidUntilMs[user] = until

            pendingReadJobs.remove(bare)?.let { toFlush.addAll(it) }
            val userMatchKey = pendingReadJobs.keys.firstOrNull { it.substringBefore('@') == user }
            if (userMatchKey != null) {
                allowReadForJidUntilMs[userMatchKey] = until
                pendingReadJobs.remove(userMatchKey)?.let { toFlush.addAll(it) }
            }
        }

        if (toFlush.isEmpty()) return
        replyFlushExecutor.execute {
            for ((job, method) in toFlush) {
                runCatching { method.invoke(job) }
            }
        }
    }

    fun ensureStanzaHooked(patchExecutor: PatchExecutor) {
        if (!stanzaHooked.compareAndSet(false, true)) return
        runCatching {
            XposedBridge.hookMethod(with(patchExecutor) { ::wa_stanzaWriterMethod.method }, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val node = param.args.getOrNull(0) ?: return
                    if (WhatsAppNodeHelper.getTag(node) != "receipt") return
                    val toRaw = WhatsAppNodeHelper.getAttributeValue(node, "to") ?: return
                    if (WhatsAppNodeHelper.isStatusJid(toRaw) || WhatsAppNodeHelper.isNewsletterJid(toRaw)) return
                    val type = WhatsAppNodeHelper.getAttributeValue(node, "type")
                    if (type == "played" && (WhatsAppFeatureFlags.hidePlayed || ghostMode)) {
                        param.result = null
                        return
                    }
                    if (!ghostMode && !hideDelivered) return
                    if (!WhatsAppNodeHelper.revealsDelivery(node)) return
                    param.result = null
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: StanzaWriter hook failed" } }
    }
}

private object WhatsAppMenuDownloadHelper {
    private val resumedActivity = AtomicReference<Activity?>(null)
    private val statusPages = java.util.Collections.synchronizedSet(
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<Any, Boolean>())
    )
    private val lastActivePage = AtomicReference<java.lang.ref.WeakReference<Any?>?>(null)
    private val trackerInstalled = AtomicBoolean(false)
    @Volatile private var statusFMessageClass: Class<*>? = null
    @Volatile private var statusCurrentIndexField: java.lang.reflect.Field? = null

    private data class TargetSpec(
        val match: (String) -> Boolean,
        val menuId: Int,
        val title: String,
        val subDir: String,
        val enabled: () -> Boolean,
    )

    private val specs = CopyOnWriteArrayList<TargetSpec>()

    fun register(
        patchExecutor: PatchExecutor,
        activityNameMatch: (String) -> Boolean,
        menuId: Int,
        title: String,
        subDir: String,
        enabled: () -> Boolean,
    ) {
        specs.add(TargetSpec(activityNameMatch, menuId, title, subDir, enabled))
        if (!trackerInstalled.compareAndSet(false, true)) return

        XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = param.thisObject as? Activity ?: return
                resumedActivity.set(activity)
                val actName = activity.javaClass.name
                val matching = specs.filter { it.enabled() && it.match(actName) }
                if (matching.isEmpty()) return
                val decor = activity.window?.decorView ?: return
                decor.postDelayed({
                    val menu = WhatsAppMediaHelper.findToolbarMenu(decor) ?: return@postDelayed
                    for (s in matching) addDownloadMenuItem(menu, s, activity)
                }, 300)
            }
        })

        XposedBridge.hookAllMethods(MenuInflater::class.java, "inflate", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val activity = resumedActivity.get() ?: return
                val actName = activity.javaClass.name
                val menu = param.args.getOrNull(1) as? Menu ?: return
                for (s in specs) {
                    if (s.enabled() && s.match(actName)) addDownloadMenuItem(menu, s, activity)
                }
            }
        })

        runCatching {
            statusFMessageClass = with(patchExecutor) { ::wa_fmessageClass.clazz }
        }

        runCatching {
            statusCurrentIndexField = with(patchExecutor) { ::wa_statusIdxField.field }.apply {
                isAccessible = true
            }
        }

        runCatching {
            val activeMethod = with(patchExecutor) { ::wa_statusPlaybackActiveMethod.method }
            XposedBridge.hookMethod(activeMethod, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.thisObject?.let {
                        statusPages.add(it)
                        lastActivePage.set(java.lang.ref.WeakReference(it))
                    }
                }
            })
            XposedBridge.hookAllConstructors(activeMethod.declaringClass, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    param.thisObject?.let { statusPages.add(it) }
                }
            })
        }

        runCatching {
            val menuMgrMethod = with(patchExecutor) { ::wa_menuManagerShowMethod.method }
            XposedBridge.hookMethod(menuMgrMethod, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val activity = resumedActivity.get() ?: return
                    val actName = activity.javaClass.name
                    val matching = specs.filter { it.enabled() && it.match(actName) }
                    if (matching.isEmpty()) return
                    val menu = findMenuInObj(param.thisObject, 1) ?: return
                    for (s in matching) addDownloadMenuItem(menu, s, activity)
                }
            })
        }
    }

    private fun findMenuInObj(obj: Any?, depth: Int): Menu? {
        if (obj == null || depth < 0) return null
        if (obj is Menu) return obj
        var cur: Class<*>? = obj.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                f.isAccessible = true
                val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                if (v is Menu) return v
                if (depth > 0 && !f.type.isPrimitive && !f.type.name.startsWith("java.")) {
                    findMenuInObj(v, depth - 1)?.let { return it }
                }
            }
            cur = cur.superclass
        }
        return null
    }

    private fun findViewInObj(obj: Any?, depth: Int): View? {
        if (obj == null || depth < 0) return null
        if (obj is View) return obj
        var cur: Class<*>? = obj.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (f.isSynthetic || f.name.startsWith("this$") || java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                val ft = f.type
                if (ft.isPrimitive || ft.name.startsWith("java.") || Context::class.java.isAssignableFrom(ft)) continue
                if (ft.name.endsWith("Fragment") || ft.name.endsWith("Activity")) continue
                f.isAccessible = true
                val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                if (v is View) return v
                if (depth > 0 && !ft.name.startsWith("android.")) {
                    findViewInObj(v, depth - 1)?.let { return it }
                }
            }
            cur = cur.superclass
        }
        return null
    }

    fun findVisibleStatusPage(activity: Activity): Any? {
        val decor = activity.window?.decorView ?: return lastActivePage.get()?.get()
        val snapshot = synchronized(statusPages) { statusPages.toList() }
        val minWidth = (decor.width * 0.45f).toInt().coerceAtLeast(1)
        var bestPage: Any? = null
        var bestArea = 0L
        val rect = android.graphics.Rect()
        for (page in snapshot) {
            val v = findViewInObj(page, 2) ?: continue
            if (!v.isAttachedToWindow || !v.isShown || v.rootView !== decor) continue
            if (v.getGlobalVisibleRect(rect) && rect.width() >= minWidth && rect.height() > 0) {
                val area = rect.width().toLong() * rect.height().toLong()
                if (area > bestArea) {
                    bestArea = area
                    bestPage = page
                }
            }
        }
        val last = lastActivePage.get()?.get()
        if (bestPage == null && last != null) {
            val lv = findViewInObj(last, 2)
            if (lv != null && lv.isAttachedToWindow && lv.isShown && lv.rootView === decor) {
                bestPage = last
            }
        }
        return bestPage ?: last
    }

    private fun findExactStatusFile(activity: Activity, pageObj: Any?): File? {
        // 1. Check the active StatusPlaybackPage at shallow depth (never traverse into Fragment/List)
        if (pageObj != null) {
            val fMsg = findDirectFMessage(pageObj)
            if (fMsg != null) {
                WhatsAppMediaHelper.findMediaFileInObject(fMsg, 3)?.let { return it }
            }
            WhatsAppMediaHelper.findMediaFileInObject(pageObj, 2)?.let { return it }
        }
        // 2. Check the visible StatusPlaybackContactFragment's current list[index]
        val fm = runCatching { XposedHelpers.callMethod(activity, "getSupportFragmentManager") }.getOrNull()
        val frags = runCatching { XposedHelpers.callMethod(fm, "getFragments") as? List<*> }.getOrNull().orEmpty()
        val decor = activity.window?.decorView
        val rect = android.graphics.Rect()
        val minW = ((decor?.width ?: 0) * 0.45f).toInt().coerceAtLeast(1)
        val visibleFrags = frags.filterNotNull().filter { frag ->
            val fView = runCatching { XposedHelpers.callMethod(frag, "getView") as? View }.getOrNull()
            fView != null && fView.isShown && fView.getGlobalVisibleRect(rect) && rect.width() >= minW
        }
        for (frag in visibleFrags) {
            var listObj: List<*>? = null
            var cur: Class<*>? = frag.javaClass
            while (cur != null && cur != Any::class.java && !cur.name.startsWith("androidx.")) {
                for (f in cur.declaredFields) {
                    if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                    f.isAccessible = true
                    val v = runCatching { f.get(frag) }.getOrNull() ?: continue
                    if (v is List<*> && v.isNotEmpty() && listObj == null) {
                        listObj = v
                        break
                    }
                }
                if (listObj != null) break
                cur = cur.superclass
            }
            if (listObj != null && listObj.isNotEmpty()) {
                var idx = -1
                val cachedIdxField = statusCurrentIndexField
                if (cachedIdxField != null && cachedIdxField.declaringClass.isInstance(frag)) {
                    val candidate = runCatching { cachedIdxField.getInt(frag) }.getOrDefault(-1)
                    if (candidate in 0 until listObj.size) idx = candidate
                }
                if (idx < 0) {
                    for (fname in arrayOf("A02", "A00")) {
                        val f = runCatching { XposedHelpers.findFieldIfExists(frag.javaClass, fname) }.getOrNull()
                        if (f != null && f.type == Int::class.javaPrimitiveType) {
                            val candidate = runCatching { f.getInt(frag) }.getOrDefault(-1)
                            if (candidate in 0 until listObj.size) {
                                idx = candidate
                                break
                            }
                        }
                    }
                }
                if (idx < 0) idx = 0
                val item = listObj.getOrNull(idx)
                if (item != null) {
                    WhatsAppMediaHelper.findMediaFileInObject(item, 3)?.let { return it }
                }
            }
        }
        return null
    }

    private fun findDirectFMessage(obj: Any): Any? {
        val fmCls = statusFMessageClass
        var cur: Class<*>? = obj.javaClass
        while (cur != null && cur != Any::class.java && !cur.name.startsWith("androidx.")) {
            for (f in cur.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers) || f.type.isPrimitive) continue
                f.isAccessible = true
                val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                if ((fmCls != null && fmCls.isInstance(v)) ||
                    v.javaClass.name.contains("FMessage") ||
                    v.javaClass.superclass?.name?.contains("FMessage") == true
                ) {
                    return v
                }
            }
            cur = cur.superclass
        }
        return null
    }

    private fun addDownloadMenuItem(menu: Menu, spec: TargetSpec, activity: Activity) {
        if (menu.findItem(spec.menuId) != null) return
        val item = menu.add(0, spec.menuId, 999, spec.title)
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        item.setOnMenuItemClickListener {
            val isStatus = activity.javaClass.name.contains("StatusPlaybackActivity")
            val pageObj = if (isStatus) findVisibleStatusPage(activity) else null
            val pageFile = if (isStatus) findExactStatusFile(activity, pageObj) else null
            val file = pageFile ?: WhatsAppMediaHelper.findMediaFileInActivity(activity)
            val bmp = if (file == null) WhatsAppMediaHelper.findVisibleBitmap(activity) else null
            if (activity.javaClass.name.contains("StatusPlaybackActivity")) {
                val samplePage = pageObj ?: synchronized(statusPages) { statusPages.firstOrNull() }
                val pFields = samplePage?.let { sp ->
                    generateSequence<Class<*>>(sp.javaClass) { it.superclass }.takeWhile { it != Any::class.java }
                        .flatMap { it.declaredFields.asSequence() }
                        .joinToString { f ->
                            f.isAccessible = true
                            "${f.name}:${f.type.simpleName}=${runCatching { f.get(sp)?.javaClass?.simpleName }.getOrNull()}"
                        }
                }
                android.util.Log.i("NexFusionWA", "pageFields(${samplePage?.javaClass?.name}): $pFields")
                val fm = runCatching { XposedHelpers.callMethod(activity, "getSupportFragmentManager") }.getOrNull()
                val frags = runCatching { XposedHelpers.callMethod(fm, "getFragments") as? List<*> }.getOrNull()
                frags?.filterNotNull()?.forEach { fr ->
                    val fFields = generateSequence<Class<*>>(fr.javaClass) { it.superclass }.takeWhile { it != Any::class.java && !it.name.startsWith("androidx.") }
                        .flatMap { it.declaredFields.asSequence() }
                        .joinToString { f ->
                            f.isAccessible = true
                            val v = runCatching { f.get(fr) }.getOrNull()
                            "${f.name}:${f.type.simpleName}=${v?.javaClass?.simpleName}"
                        }
                    android.util.Log.i("NexFusionWA", "frag(${fr.javaClass.simpleName}): $fFields")
                }
            }
            android.util.Log.i("NexFusionWA", "Download click: act=${activity.javaClass.simpleName}, pageFile=${pageFile?.name}, actFile=${file?.name}, bmp=${bmp != null}")
            if (file == null && bmp == null) {
                Toast.makeText(activity, "Media not ready to download", Toast.LENGTH_SHORT).show()
                return@setOnMenuItemClickListener true
            }
            Executors.newSingleThreadExecutor().execute {
                runCatching {
                    if (file != null) {
                        WhatsAppMediaHelper.saveToDownloads(activity, file, spec.subDir)
                    } else if (bmp != null) {
                        WhatsAppMediaHelper.saveBitmapToDownloads(activity, bmp, spec.subDir)
                    }
                }.onFailure { err ->
                    PatcherLog.error(err) { "WhatsApp: Download ${spec.subDir} failed" }
                    Handler(Looper.getMainLooper()).post {
                        Toast.makeText(activity, "Download failed: ${err.message}", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            true
        }
    }
}

private object WhatsAppConversationActions {
    private val installed = AtomicBoolean(false)
    private val currentConv = AtomicReference<Activity?>(null)
    @Volatile private var fmessageClass: Class<*>? = null
    @Volatile private var originalKeyMethod: java.lang.reflect.Method? = null
    private val fmessageLookedUp = AtomicBoolean(false)
    private val originalKeyLookedUp = AtomicBoolean(false)
    private var editStore: WhatsAppEditHistoryStore? = null
    private val bgExecutor = Executors.newSingleThreadExecutor()

    private val hookedGetViews = java.util.concurrent.ConcurrentHashMap.newKeySet<java.lang.reflect.Method>()
    private val sSnapshotted = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val rowKindCache = java.util.concurrent.ConcurrentHashMap<Int, Int>()
    private val resIdCache = java.util.concurrent.ConcurrentHashMap<String, Int>()
    private val keyFieldCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Field>()
    private val textFieldCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Field>()
    private val textGetterCache = java.util.concurrent.ConcurrentHashMap<Class<*>, java.lang.reflect.Method>()
    private val KEY_ID_REGEX = Regex("(?:messageId|messageID|keyId|id)=([A-Za-z0-9_-]+)")

    private const val KIND_NONE = 0
    private const val KIND_IMAGE = 1
    private const val KIND_VIDEO = 2
    private const val TAG_PREVIEW_BTN = 0x4E465042 // 'NFPB'
    private const val TAG_PREVIEW_ITEM = 0x4E465049 // 'NFPI'
    private const val TAG_PREVIEW_ALWAYS = 0x4E465041 // 'NFPA'
    private const val TAG_EDIT_DATA = 0x4E464544 // 'NFED'
    private const val TAG_REVOKED_ORIG_TEXT = 0x4E465254 // 'NFRT'
    private const val TAG_REVOKED_ORIG_COLOR = 0x4E465243 // 'NFRC'
    private const val TAG_REVOKED_ORIG_TYPEFACE = 0x4E465259 // 'NFRY'
    private const val TAG_REVOKED_ORIG_DRAWABLES = 0x4E465244 // 'NFRD'

    internal fun createTrashDrawable(color: Int, sizePx: Int): android.graphics.drawable.Drawable {
        val sz = sizePx.coerceAtLeast(12)
        return object : android.graphics.drawable.Drawable() {
            private val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                this.color = color
                style = android.graphics.Paint.Style.STROKE
                strokeCap = android.graphics.Paint.Cap.ROUND
                strokeJoin = android.graphics.Paint.Join.ROUND
                strokeWidth = (sz * 0.095f).coerceAtLeast(1.5f)
            }

            override fun getIntrinsicWidth(): Int = sz
            override fun getIntrinsicHeight(): Int = sz

            override fun draw(canvas: android.graphics.Canvas) {
                val b = bounds
                val s = kotlin.math.min(b.width(), b.height()).toFloat().coerceAtLeast(1f)
                val ox = b.left + (b.width() - s) / 2f
                val oy = b.top + (b.height() - s) / 2f
                paint.strokeWidth = (s * 0.095f).coerceAtLeast(1.5f)
                // Lid bar + handle
                canvas.drawLine(ox + s * 0.18f, oy + s * 0.25f, ox + s * 0.82f, oy + s * 0.25f, paint)
                canvas.drawLine(ox + s * 0.38f, oy + s * 0.14f, ox + s * 0.62f, oy + s * 0.14f, paint)
                canvas.drawLine(ox + s * 0.38f, oy + s * 0.14f, ox + s * 0.35f, oy + s * 0.25f, paint)
                canvas.drawLine(ox + s * 0.62f, oy + s * 0.14f, ox + s * 0.65f, oy + s * 0.25f, paint)
                // Bin body
                val bin = android.graphics.Path().apply {
                    moveTo(ox + s * 0.24f, oy + s * 0.25f)
                    lineTo(ox + s * 0.30f, oy + s * 0.84f)
                    lineTo(ox + s * 0.70f, oy + s * 0.84f)
                    lineTo(ox + s * 0.76f, oy + s * 0.25f)
                }
                canvas.drawPath(bin, paint)
                // Inner slats
                canvas.drawLine(ox + s * 0.42f, oy + s * 0.40f, ox + s * 0.43f, oy + s * 0.70f, paint)
                canvas.drawLine(ox + s * 0.58f, oy + s * 0.40f, ox + s * 0.57f, oy + s * 0.70f, paint)
            }

            override fun setAlpha(alpha: Int) {
                paint.alpha = alpha
            }

            override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {
                paint.colorFilter = colorFilter
            }

            @Deprecated("Deprecated in Java")
            override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
        }.apply {
            setBounds(0, 0, sz, sz)
        }
    }

    private val revokedKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    @Volatile private var revokedLoaded = false

    fun markRevoked(context: Context, keyId: String?) {
        if (keyId.isNullOrBlank()) return
        ensureRevokedLoaded(context)
        if (revokedKeys.add(keyId)) {
            bgExecutor.execute {
                runCatching {
                    val sp = context.getSharedPreferences("nf_wa_revoked", Context.MODE_PRIVATE)
                    val set = HashSet(sp.getStringSet("keys", emptySet()).orEmpty())
                    if (set.size > 2000) set.clear()
                    set.add(keyId)
                    sp.edit().putStringSet("keys", set).apply()
                }
            }
        }
    }

    fun isRevoked(context: Context, keyId: String?): Boolean {
        if (keyId.isNullOrBlank()) return false
        ensureRevokedLoaded(context)
        return revokedKeys.contains(keyId)
    }

    private fun ensureRevokedLoaded(context: Context) {
        if (revokedLoaded) return
        revokedLoaded = true
        runCatching {
            val sp = context.getSharedPreferences("nf_wa_revoked", Context.MODE_PRIVATE)
            sp.getStringSet("keys", emptySet())?.let { revokedKeys.addAll(it) }
        }
    }

    fun markSnapshotted(keyId: String, text: String): Boolean {
        if (sSnapshotted.size > 4000) sSnapshotted.clear()
        return sSnapshotted.put(keyId, text) != text
    }

    fun extractStatusKeyId(obj: Any?, statusKeyCls: Class<*>?): String? {
        if (obj == null) return null
        if (obj is Collection<*>) {
            for (item in obj) {
                extractStatusKeyId(item, statusKeyCls)?.let { return it }
            }
            return null
        }
        if (obj is Array<*>) {
            for (item in obj) {
                extractStatusKeyId(item, statusKeyCls)?.let { return it }
            }
            return null
        }
        val keyCls = statusKeyCls
        val targets = ArrayList<Any>(4)
        if (keyCls == null || keyCls.isInstance(obj)) {
            targets.add(obj)
        }
        var cur: Class<*>? = obj.javaClass
        while (cur != null && cur != Any::class.java && !cur.name.startsWith("android.")) {
            for (f in cur.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                if (keyCls != null && !keyCls.isAssignableFrom(f.type)) continue
                f.isAccessible = true
                runCatching { f.get(obj) }.getOrNull()?.let { targets.add(it) }
            }
            cur = cur.superclass
        }
        for (target in targets) {
            val s = runCatching { target.toString() }.getOrNull().orEmpty()
            val idx = s.indexOf("Key(id=")
            if (idx >= 0) {
                val start = idx + 7
                val end = s.indexOfAny(charArrayOf(',', ')'), start)
                if (end > start) {
                    val parsed = s.substring(start, end).trim()
                    if (parsed.isNotBlank()) return parsed
                }
            }
            if (keyCls != null && keyCls.isInstance(target)) {
                for (name in arrayOf("id", "keyId", "messageId", "A01", "A00")) {
                    val f = runCatching { target.javaClass.getDeclaredField(name) }.getOrNull() ?: continue
                    if (f.type == String::class.java) {
                        f.isAccessible = true
                        val v = runCatching { f.get(target) as? String }.getOrNull()
                        if (!v.isNullOrBlank()) return v
                    }
                }
            }
        }
        return null
    }

    fun findFMessageInArgs(args: Array<Any?>?, fmClass: Class<*>?): Any? {
        if (args == null || fmClass == null) return null
        for (c in args) {
            if (c == null) continue
            if (fmClass.isInstance(c)) return c
            if (c is Collection<*>) {
                c.firstOrNull { it != null && fmClass.isInstance(it) }?.let { return it }
            }
            var cur: Class<*>? = c.javaClass
            while (cur != null && cur != Any::class.java && !cur.name.startsWith("android.")) {
                for (f in cur.declaredFields) {
                    if (java.lang.reflect.Modifier.isStatic(f.modifiers) || !fmClass.isAssignableFrom(f.type)) continue
                    f.isAccessible = true
                    val v = runCatching { f.get(c) }.getOrNull()
                    if (v != null) return v
                }
                cur = cur.superclass
            }
        }
        return null
    }

    @Synchronized
    fun ensureHooked(patchExecutor: PatchExecutor, context: Context) {
        if (!installed.compareAndSet(false, true)) return
        if (fmessageLookedUp.compareAndSet(false, true)) {
            fmessageClass = runCatching { with(patchExecutor) { ::wa_fmessageClass.clazz } }.getOrNull()
        }
        if (originalKeyLookedUp.compareAndSet(false, true)) {
            originalKeyMethod = runCatching { with(patchExecutor) { ::wa_originalKeyMethod.method } }.getOrNull()
        }
        if (editStore == null) {
            editStore = WhatsAppEditHistoryStore(context)
        }

        val trackConv = object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val act = param.thisObject as? Activity ?: return
                if (act.javaClass.name.contains("Conversation")) {
                    currentConv.set(act)
                }
            }
        }
        XposedBridge.hookAllMethods(Activity::class.java, "onCreate", trackConv)
        XposedBridge.hookAllMethods(Activity::class.java, "onResume", trackConv)

        fun unwrapActivity(ctx: Context?): Activity? {
            var c = ctx
            while (c is android.content.ContextWrapper) {
                if (c is Activity) return c
                c = c.baseContext
            }
            return c as? Activity
        }

        // Unified ListView.setAdapter -> adapter.getView hook for Conversation rows
        // Handles: (1) Edit History snapshots & "Edited" label tap, (2) Media Preview side button beside bubble
        runCatching {
            XposedHelpers.findAndHookMethod(
                android.widget.ListView::class.java,
                "setAdapter",
                android.widget.ListAdapter::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val list = param.thisObject as? android.widget.ListView ?: return
                        if (list.id != android.R.id.list) return
                        val hostAct = unwrapActivity(list.context)
                        val tracked = currentConv.get()
                        val inConv = (hostAct != null && hostAct.javaClass.simpleName.contains("Conversation")) ||
                            (tracked != null && tracked.javaClass.simpleName.contains("Conversation"))
                        if (!inConv) return

                        var adapter = param.args.getOrNull(0) as? android.widget.ListAdapter ?: return
                        if (adapter is android.widget.HeaderViewListAdapter) adapter = adapter.wrappedAdapter
                        val params = arrayOf<Class<*>>(Int::class.javaPrimitiveType!!, View::class.java, ViewGroup::class.java)
                        val getView = runCatching {
                            adapter.javaClass.getMethod("getView", *params)
                        }.getOrNull() ?: runCatching {
                            XposedHelpers.findMethodBestMatch(adapter.javaClass, "getView", *params)
                        }.getOrNull() ?: return

                        if (!hookedGetViews.add(getView)) return
                        XposedBridge.hookMethod(getView, object : XC_MethodHook() {
                            override fun afterHookedMethod(p: MethodHookParam) {
                                val row = p.result as? ViewGroup ?: return
                                val pos = p.args.getOrNull(0) as? Int ?: return
                                val rowAdapter = p.thisObject as? android.widget.ListAdapter ?: return
                                val item = runCatching { rowAdapter.getItem(pos) }.getOrNull()
                                if (item != null) {
                                    handleEditRow(row, item)
                                    handleRevokedRow(row, item)
                                    row.setTag(0x7F902003, item)
                                }
                                if (WhatsAppFeatureFlags.noShowMore) {
                                    val ctx = row.context
                                    val rmId = hostId(ctx, "read_more")
                                    val smId = hostId(ctx, "show_more")
                                    val btn = (if (rmId > 0) row.findViewById<View>(rmId) else null)
                                        ?: (if (smId > 0) row.findViewById<View>(smId) else null)
                                    if (btn != null && btn.isShown) {
                                        btn.post { if (btn.isShown) btn.performClick() }
                                    }
                                }
                                handlePreviewRow(row, item)
                            }
                        })
                    }
                },
            )
        }.onFailure { PatcherLog.error(it) { "WhatsApp: ListView.setAdapter hook failed" } }

        // RecyclerView support for Conversation rows (modern WhatsApp builds use RecyclerView)
        runCatching {
            val rvClass = XposedHelpers.findClassIfExists("androidx.recyclerview.widget.RecyclerView", patchExecutor.classLoader)
            val hookedRvAdapters = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<Class<*>, Boolean>())

            fun hookRvAdapter(adapter: Any) {
                val cls = adapter.javaClass
                if (!hookedRvAdapters.add(cls)) return
                XposedBridge.hookAllMethods(cls, "onBindViewHolder", object : XC_MethodHook() {
                    override fun afterHookedMethod(p: MethodHookParam) {
                        val vh = p.args.getOrNull(0) ?: return
                        val row = runCatching {
                            XposedHelpers.getObjectField(vh, "itemView") as? ViewGroup
                        }.getOrNull() ?: return
                        val pos = p.args.getOrNull(1) as? Int ?: -1
                        val listAdapter = p.thisObject as? android.widget.ListAdapter
                        val item = (if (listAdapter != null && pos >= 0) runCatching { listAdapter.getItem(pos) }.getOrNull() else null)
                            ?: findFMessageInArgs(arrayOf(row, vh), fmessageClass)
                            ?: return
                        handleEditRow(row, item)
                        handleRevokedRow(row, item)
                        row.setTag(0x7F902003, item)
                        handlePreviewRow(row, item)
                    }
                })
            }

            if (rvClass != null) {
                XposedBridge.hookAllMethods(rvClass, "setAdapter", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val rv = param.thisObject as? View ?: return
                        val hostAct = unwrapActivity(rv.context)
                        val tracked = currentConv.get()
                        val inConv = (hostAct != null && hostAct.javaClass.simpleName.contains("Conversation")) ||
                            (tracked != null && tracked.javaClass.simpleName.contains("Conversation"))
                        if (!inConv) return
                        val adapter = param.args.getOrNull(0) ?: return
                        hookRvAdapter(adapter)
                    }
                })
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: RecyclerView.setAdapter hook failed" } }

        // Add "Translate Chat" to Conversation 3-dots menu
        XposedBridge.hookAllMethods(MenuInflater::class.java, "inflate", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!WhatsAppFeatureFlags.translateMessages) return
                val act = currentConv.get() ?: return
                val menu = param.args.getOrNull(1) as? Menu ?: return
                if (menu.findItem(0x7F901008) != null) return
                val item = menu.add(0, 0x7F901008, 998, "Translate Chat")
                item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                item.setOnMenuItemClickListener {
                    showLanguagePicker(act) { lang ->
                        val tvs = mutableListOf<TextView>()
                        act.window?.decorView?.let { WhatsAppTranslateHelper.collectTextViews(it, tvs) }
                        for (tv in tvs.take(25)) {
                            val orig = tv.text?.toString() ?: continue
                            WhatsAppTranslateHelper.translate(orig, lang) { res ->
                                res.onSuccess { translated -> tv.text = translated }
                            }
                        }
                    }
                    true
                }
            }
        })

        // Add ActionMode actions when a message is selected: Preview, Edit History, Translate
        XposedBridge.hookAllMethods(Activity::class.java, "onActionModeStarted", object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val act = param.thisObject as? Activity ?: return
                if (!act.javaClass.name.contains("Conversation")) return
                val mode = param.args.firstOrNull() as? ActionMode ?: return
                val menu = mode.menu ?: return
                val selectedMsg = findSelectedFMessage(act)

                if (WhatsAppFeatureFlags.mediaPreview && selectedMsg != null) {
                    val previewMime = WhatsAppMediaHelper.extractMediaInfo(selectedMsg)?.third
                    if (previewMime != null &&
                        (previewMime.startsWith("image") || previewMime.startsWith("video")) &&
                        menu.findItem(0x7F901010) == null
                    ) {
                        val item = menu.add(0, 0x7F901010, 995, "Preview")
                        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        item.setOnMenuItemClickListener {
                            WhatsAppMediaHelper.showMediaPreviewDialog(act, selectedMsg)
                            mode.finish()
                            true
                        }
                    }
                }

                if (WhatsAppFeatureFlags.showEditHistory && selectedMsg != null &&
                    menu.findItem(0x7F901011) == null
                ) {
                    val key = resolveOriginalMsgKey(selectedMsg)
                    val curText = extractMsgText(selectedMsg)
                    val history = editStore?.getHistory(key).orEmpty()
                    if (history.isNotEmpty() || !curText.isNullOrBlank()) {
                        val item = menu.add(0, 0x7F901011, 996, "Edit History")
                        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        item.setOnMenuItemClickListener {
                            WhatsAppEditHistoryStore.showEditHistoryDialog(act, history, curText)
                            mode.finish()
                            true
                        }
                    }
                }

                if (WhatsAppFeatureFlags.translateMessages && menu.findItem(0x7F901009) == null) {
                    val text = selectedMsg?.let { extractMsgText(it) }
                    if (!text.isNullOrBlank()) {
                        val item = menu.add(0, 0x7F901009, 999, "Translate")
                        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        item.setOnMenuItemClickListener {
                            showLanguagePicker(act) { lang ->
                                WhatsAppTranslateHelper.translate(text, lang) { res ->
                                    res.onSuccess { translated ->
                                        android.app.AlertDialog.Builder(act)
                                            .setTitle("Translation ($lang)")
                                            .setMessage(translated)
                                            .setPositiveButton("Close", null)
                                            .show()
                                    }.onFailure { err ->
                                        Toast.makeText(act, "Translate failed: ${err.message}", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            mode.finish()
                            true
                        }
                    }
                }
            }
        })
    }

    private fun showLanguagePicker(activity: Activity, onLang: (String) -> Unit) {
        val langs = arrayOf("English (en)", "Hindi (hi)", "Spanish (es)", "French (fr)", "Arabic (ar)", "Chinese (zh-CN)")
        val codes = arrayOf("en", "hi", "es", "fr", "ar", "zh-CN")
        android.app.AlertDialog.Builder(activity)
            .setTitle("Translate to")
            .setItems(langs) { _, which -> onLang(codes[which]) }
            .show()
    }

    private fun findSelectedFMessage(obj: Any): Any? {
        val fmClass = fmessageClass ?: return null
        var cur: Class<*>? = obj.javaClass
        while (cur != null && cur != Any::class.java && !cur.name.startsWith("android.")) {
            for (f in cur.declaredFields) {
                f.isAccessible = true
                val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                if (fmClass.isInstance(v)) return v
                if (v is Collection<*>) {
                    val found = v.firstOrNull { it != null && fmClass.isInstance(it) }
                    if (found != null) return found
                }
                if (v is Map<*, *>) {
                    val found = v.values.firstOrNull { it != null && fmClass.isInstance(it) }
                    if (found != null) return found
                }
            }
            cur = cur.superclass
        }
        return null
    }

    private fun hostId(ctx: Context, name: String): Int {
        return resIdCache.getOrPut(name) {
            ctx.resources.getIdentifier(name, "id", ctx.packageName)
        }
    }

    private fun findVisibleEditedTextView(group: ViewGroup): TextView? {
        for (i in 0 until group.childCount) {
            val c = group.getChildAt(i)
            if (c.visibility != View.VISIBLE) continue
            if (c is TextView) {
                val t = c.text?.toString().orEmpty()
                if (t.contains("Edited", ignoreCase = true) || t.contains("已编辑")) return c
            } else if (c is ViewGroup) {
                findVisibleEditedTextView(c)?.let { return it }
            }
        }
        return null
    }

    private fun handleRevokedRow(row: ViewGroup, item: Any) {
        val ctx = row.context
        val dateId = hostId(ctx, "date")
        val dateTv = if (dateId > 0) row.findViewById<TextView>(dateId) else null
        if (dateTv == null) return

        val rawKey = extractMsgKey(item)
        val origKey = if (rawKey.isNotBlank()) resolveOriginalMsgKey(item, rawKey) else ""
        val isRev = WhatsAppFeatureFlags.antiRevoke &&
            (isRevoked(ctx, rawKey) || (origKey.isNotBlank() && isRevoked(ctx, origKey)))
        if (isRev) {
            val currentText = dateTv.text?.toString().orEmpty()
            val deletedPrefix = "Deleted \u00B7 "
            if (dateTv.getTag(TAG_REVOKED_ORIG_TEXT) == null ||
                (!currentText.startsWith("Deleted") && currentText.isNotBlank())
            ) {
                val clean = currentText
                    .removePrefix(deletedPrefix)
                    .removePrefix("Deleted")
                    .removePrefix("\uD83D\uDEAB")
                    .trim()
                dateTv.setTag(TAG_REVOKED_ORIG_TEXT, clean)
                if (dateTv.getTag(TAG_REVOKED_ORIG_COLOR) == null) {
                    dateTv.setTag(TAG_REVOKED_ORIG_COLOR, dateTv.currentTextColor)
                }
                if (dateTv.getTag(TAG_REVOKED_ORIG_TYPEFACE) == null) {
                    dateTv.setTag(TAG_REVOKED_ORIG_TYPEFACE, dateTv.typeface)
                }
                if (dateTv.getTag(TAG_REVOKED_ORIG_DRAWABLES) == null) {
                    dateTv.setTag(TAG_REVOKED_ORIG_DRAWABLES, dateTv.compoundDrawablesRelative)
                }
            }
            val orig = dateTv.getTag(TAG_REVOKED_ORIG_TEXT) as? String ?: ""
            val origColor = (dateTv.getTag(TAG_REVOKED_ORIG_COLOR) as? Int) ?: dateTv.currentTextColor
            val origTf = dateTv.getTag(TAG_REVOKED_ORIG_TYPEFACE) as? android.graphics.Typeface
            val origDrawables = dateTv.getTag(TAG_REVOKED_ORIG_DRAWABLES) as? Array<android.graphics.drawable.Drawable?>
            dateTv.setTextColor(origColor)

            if (WhatsAppFeatureFlags.antiRevokeStyle == "icon") {
                if (dateTv.text?.toString() != orig) {
                    dateTv.text = orig
                }
                dateTv.typeface = origTf
                val iconSz = (dateTv.textSize * 1.05f).toInt().coerceAtLeast(14)
                val trash = createTrashDrawable(origColor, iconSz)
                dateTv.compoundDrawablePadding = (dateTv.resources.displayMetrics.density * 3f).toInt()
                dateTv.setCompoundDrawablesRelative(
                    trash,
                    origDrawables?.getOrNull(1),
                    origDrawables?.getOrNull(2),
                    origDrawables?.getOrNull(3),
                )
            } else {
                if (origDrawables != null) {
                    dateTv.setCompoundDrawablesRelative(
                        origDrawables.getOrNull(0),
                        origDrawables.getOrNull(1),
                        origDrawables.getOrNull(2),
                        origDrawables.getOrNull(3),
                    )
                }
                if (!currentText.startsWith("Deleted")) {
                    dateTv.text = if (orig.isNotBlank()) "$deletedPrefix$orig" else "Deleted"
                }
                dateTv.setTypeface(origTf, android.graphics.Typeface.ITALIC)
            }
        } else {
            val origText = dateTv.getTag(TAG_REVOKED_ORIG_TEXT) as? String
            val origColor = dateTv.getTag(TAG_REVOKED_ORIG_COLOR) as? Int
            val origTf = dateTv.getTag(TAG_REVOKED_ORIG_TYPEFACE) as? android.graphics.Typeface
            val origDrawables = dateTv.getTag(TAG_REVOKED_ORIG_DRAWABLES) as? Array<android.graphics.drawable.Drawable?>
            if (origText != null) {
                dateTv.text = origText
                dateTv.setTag(TAG_REVOKED_ORIG_TEXT, null)
            }
            if (origColor != null) {
                dateTv.setTextColor(origColor)
                dateTv.setTag(TAG_REVOKED_ORIG_COLOR, null)
            }
            if (origTf != null) {
                dateTv.typeface = origTf
                dateTv.setTag(TAG_REVOKED_ORIG_TYPEFACE, null)
            }
            if (origDrawables != null) {
                dateTv.setCompoundDrawablesRelative(
                    origDrawables.getOrNull(0),
                    origDrawables.getOrNull(1),
                    origDrawables.getOrNull(2),
                    origDrawables.getOrNull(3),
                )
                dateTv.setTag(TAG_REVOKED_ORIG_DRAWABLES, null)
            }
        }
    }

    private fun handleEditRow(row: ViewGroup, item: Any) {
        if (!WhatsAppFeatureFlags.showEditHistory) return
        val ctx = row.context
        val editId = hostId(ctx, "edit_label")
        val editedId = hostId(ctx, "edited_label")
        var editLabel = (if (editId > 0) row.findViewById<View>(editId)?.takeIf { it.visibility == View.VISIBLE } else null)
            ?: (if (editedId > 0) row.findViewById<View>(editedId)?.takeIf { it.visibility == View.VISIBLE } else null)
        if (editLabel == null) {
            val dateId = hostId(ctx, "date")
            val dateTv = if (dateId > 0) row.findViewById<TextView>(dateId) else null
            val dateStr = dateTv?.text?.toString().orEmpty()
            if (dateStr.contains("Edited", ignoreCase = true) || dateStr.contains("已编辑")) {
                editLabel = dateTv
            }
        }
        if (editLabel == null) {
            editLabel = findVisibleEditedTextView(row)
        }

        val rawKey = extractMsgKey(item)
        val keyId = if (editLabel != null && rawKey.isNotBlank()) resolveOriginalMsgKey(item, rawKey) else rawKey
        val msgText = extractMsgText(item)

        if (keyId.isNotBlank() && !msgText.isNullOrBlank() && !msgText.startsWith("/") && markSnapshotted(keyId, msgText)) {
            val st = editStore
            if (st != null) {
                bgExecutor.execute { st.record(keyId, msgText, System.currentTimeMillis()) }
            }
        }

        if (editLabel != null) {
            if (editLabel is TextView) {
                val txt = editLabel.text?.toString().orEmpty()
                if (!txt.contains("\u270E") && txt.isNotBlank()) {
                    val sp = android.text.SpannableString("$txt \u270E")
                    sp.setSpan(android.text.style.UnderlineSpan(), 0, sp.length, 0)
                    editLabel.text = sp
                }
            }
            editLabel.setTag(TAG_EDIT_DATA, keyId to msgText)
            editLabel.isClickable = true
            editLabel.setOnClickListener { v ->
                val data = v.getTag(TAG_EDIT_DATA) as? Pair<*, *> ?: return@setOnClickListener
                val k = data.first as? String ?: return@setOnClickListener
                val cur = data.second as? String
                val history = editStore?.getHistory(k).orEmpty()
                val ctxHost = currentConv.get() ?: v.context
                WhatsAppEditHistoryStore.showEditHistoryDialog(ctxHost, history, cur)
            }
        }
    }

    private fun rowKind(row: ViewGroup): Int {
        val id = row.id
        if (id == View.NO_ID) return KIND_NONE
        return rowKindCache.getOrPut(id) {
            val entry = runCatching { row.resources.getResourceEntryName(id) }.getOrNull().orEmpty()
            when {
                entry == "conversation_row_image" -> KIND_IMAGE
                entry == "conversation_row_video" || (entry.startsWith("conversation_row_") && entry.contains("video")) -> KIND_VIDEO
                entry == "conversation_row_document" || (entry.startsWith("conversation_row_") && entry.contains("document")) -> 3
                else -> KIND_NONE
            }
        }
    }

    private fun isMediaControlVisible(row: ViewGroup): Boolean {
        val ctx = row.context
        for (name in arrayOf("control_btn", "progress_bar", "cancel_download")) {
            val id = hostId(ctx, name)
            if (id > 0) {
                val v = row.findViewById<View>(id)
                if (v != null && v.isShown) return true
            }
        }
        return false
    }

    private fun detectMediaKind(row: ViewGroup, item: Any?): Int {
        val byId = rowKind(row)
        if (byId != KIND_NONE) return byId
        val ctx = row.context
        val videoId = hostId(ctx, "video_cont")
        if (videoId > 0 && row.findViewById<View>(videoId) != null) return KIND_VIDEO
        val imageId = hostId(ctx, "image")
        if (imageId > 0 && row.findViewById<View>(imageId) != null) return KIND_IMAGE
        if (item != null) {
            val mime = WhatsAppMediaHelper.extractMediaInfo(item)?.third
            if (mime != null) {
                return when {
                    mime.startsWith("video") -> KIND_VIDEO
                    mime.startsWith("image") -> KIND_IMAGE
                    mime.startsWith("application/") || mime.startsWith("text/") -> 3
                    else -> KIND_NONE
                }
            }
        }
        return KIND_NONE
    }

    private fun handlePreviewRow(row: ViewGroup, item: Any?) {
        val existing = row.getTag(TAG_PREVIEW_BTN) as? android.widget.ImageButton
        val kind = detectMediaKind(row, item)
        if (!WhatsAppFeatureFlags.mediaPreview || kind == KIND_NONE || item == null) {
            existing?.let {
                it.setTag(TAG_PREVIEW_ITEM, null)
                it.visibility = View.GONE
            }
            return
        }
        val unDownloaded = WhatsAppMediaHelper.findMediaFileInObject(item, 1) == null
        val alwaysVisible = (kind == KIND_VIDEO) || (kind == 3) || unDownloaded
        if (existing != null && existing.parent === row) {
            existing.setTag(TAG_PREVIEW_ITEM, item)
            existing.setTag(TAG_PREVIEW_ALWAYS, alwaysVisible)
            positionSideButton(row, existing)
            return
        }
        val ctx = row.context
        val dp = ctx.resources.displayMetrics.density
        val size = (32f * dp + 0.5f).toInt()
        val btn = android.widget.ImageButton(ctx).apply {
            setImageDrawable(WhatsAppMediaHelper.createPreviewIconDrawable(ctx))
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            val pad = (6f * dp + 0.5f).toInt()
            setPadding(pad, pad, pad, pad)
            background = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(0x88000000.toInt())
            }
            contentDescription = "Preview"
            setTag(TAG_PREVIEW_ITEM, item)
            setTag(TAG_PREVIEW_ALWAYS, alwaysVisible)
            setOnClickListener { v ->
                val msg = v.getTag(TAG_PREVIEW_ITEM) ?: return@setOnClickListener
                WhatsAppMediaHelper.showMediaPreviewDialog(v.context, msg)
            }
        }
        row.addView(btn, ViewGroup.MarginLayoutParams(size, size))
        row.setTag(TAG_PREVIEW_BTN, btn)
        row.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> positionSideButton(row, btn) }
        positionSideButton(row, btn)
        row.post { positionSideButton(row, btn) }
    }

    private fun positionSideButton(row: ViewGroup, btn: android.widget.ImageButton) {
        val bound = btn.getTag(TAG_PREVIEW_ITEM) != null
        val always = btn.getTag(TAG_PREVIEW_ALWAYS) == true
        val show = bound && WhatsAppFeatureFlags.mediaPreview && (always || isMediaControlVisible(row))
        val wanted = if (show) View.VISIBLE else View.GONE
        if (btn.visibility != wanted) btn.visibility = wanted
        if (!show) return

        val rowW = row.width
        val rowH = row.height
        if (rowW <= 0 || rowH <= 0) return

        val ctx = row.context
        val dp = ctx.resources.displayMetrics.density
        val size = (32f * dp + 0.5f).toInt()
        val margin = (8f * dp + 0.5f).toInt()

        val mainId = hostId(ctx, "main_layout")
        val bubble = if (mainId > 0) row.findViewById<View>(mainId) else null

        var left = rowW - size - margin
        var top = (rowH - size) / 2
        if (bubble != null && bubble.width > 0 && bubble !== row) {
            val bLeft = rowRelativeLeft(row, bubble)
            val bTop = rowRelativeTop(row, bubble)
            val bRight = bLeft + bubble.width
            top = bTop + (bubble.height - size) / 2
            val outgoing = (rowW - bRight) < bLeft
            left = if (outgoing) maxOf(margin, bLeft - size - margin) else minOf(rowW - size - margin, bRight + margin)
        }

        val forwardId = hostId(ctx, "action_button")
        val forward = if (forwardId > 0) row.findViewById<View>(forwardId) else null
        if (forward != null && forward.isShown && forward.width > 0) {
            val fLeft = rowRelativeLeft(row, forward)
            val fTop = rowRelativeTop(row, forward)
            left = fLeft + (forward.width - size) / 2
            top = fTop + forward.height + margin
            if (top + size > rowH) top = fTop - size - margin
        }

        top = top.coerceIn(0, maxOf(0, rowH - size))
        left = left.coerceIn(0, maxOf(0, rowW - size))
        val spec = View.MeasureSpec.makeMeasureSpec(size, View.MeasureSpec.EXACTLY)
        btn.measure(spec, spec)
        btn.layout(left, top, left + size, top + size)
        btn.bringToFront()
    }

    private fun rowRelativeLeft(row: ViewGroup, view: View): Int {
        var x = 0
        var v: View = view
        while (v !== row) {
            x += v.left
            v = (v.parent as? View) ?: break
        }
        return x
    }

    private fun rowRelativeTop(row: ViewGroup, view: View): Int {
        var y = 0
        var v: View = view
        while (v !== row) {
            y += v.top
            v = (v.parent as? View) ?: break
        }
        return y
    }

    fun resolveOriginalMsgKey(msg: Any, fallbackKey: String = extractMsgKey(msg)): String {
        val m = originalKeyMethod
        if (m != null) {
            val origKeyObj = runCatching { m.invoke(null, msg) }.getOrNull()
            if (origKeyObj != null) {
                val id = extractIdFromKeyObj(origKeyObj)
                if (!id.isNullOrBlank()) {
                    editStore?.linkAlias(fallbackKey, id)
                    return editStore?.resolveCanonicalKey(id) ?: id
                }
            }
        }
        return editStore?.resolveCanonicalKey(fallbackKey) ?: fallbackKey
    }

    private fun extractIdFromKeyObj(keyObj: Any): String? {
        val direct = runCatching { XposedHelpers.getObjectField(keyObj, "id") as? String }.getOrNull()
            ?: runCatching { XposedHelpers.getObjectField(keyObj, "A01") as? String }.getOrNull()
        if (!direct.isNullOrBlank() && direct.length >= 6) return direct
        val s = runCatching { keyObj.toString() }.getOrNull() ?: return null
        return KEY_ID_REGEX.find(s)?.groupValues?.getOrNull(1)
    }

    fun extractMsgKey(msg: Any): String {
        val cached = keyFieldCache[msg.javaClass]
        if (cached != null) {
            val v = runCatching { cached.get(msg) }.getOrNull()
            if (v != null) {
                val id = extractIdFromKeyObj(v)
                if (!id.isNullOrBlank()) return id
            }
        }
        var cur: Class<*>? = msg.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (f.type.isPrimitive || f.type == String::class.java) continue
                f.isAccessible = true
                val v = runCatching { f.get(msg) }.getOrNull() ?: continue
                val id = extractIdFromKeyObj(v)
                if (!id.isNullOrBlank()) {
                    keyFieldCache[msg.javaClass] = f
                    return id
                }
            }
            cur = cur.superclass
        }
        return msg.hashCode().toString()
    }

    fun extractMsgText(msg: Any): String? {
        val cls = msg.javaClass
        textFieldCache[cls]?.let { f ->
            val s = runCatching { f.get(msg) as? String }.getOrNull()
            if (!s.isNullOrBlank()) return s
        }
        textGetterCache[cls]?.let { m ->
            val s = runCatching { m.invoke(msg) as? String }.getOrNull()
            if (!s.isNullOrBlank()) return s
        }
        var cur: Class<*>? = cls
        while (cur != null && cur != Any::class.java) {
            for (name in arrayOf("A0Q", "textData", "A02", "message")) {
                val f = runCatching { cur.getDeclaredField(name).apply { isAccessible = true } }.getOrNull()
                if (f != null && f.type == String::class.java) {
                    val s = runCatching { f.get(msg) as? String }.getOrNull()
                    if (!s.isNullOrBlank()) {
                        textFieldCache[cls] = f
                        return s
                    }
                }
            }
            for (m in cur.declaredMethods) {
                if (m.parameterCount == 0 && m.returnType == String::class.java && m.name != "toString" && m.name != "name") {
                    val s = runCatching { m.apply { isAccessible = true }.invoke(msg) as? String }.getOrNull()
                    if (!s.isNullOrBlank() && !s.contains("@") && s.length < 5000) {
                        textGetterCache[cls] = m
                        return s
                    }
                }
            }
            cur = cur.superclass
        }
        return null
    }
}

private object WhatsAppBootstrap {
    private val viewOnceHooked = AtomicBoolean(false)
    private val antiRevokeHooked = AtomicBoolean(false)
    private val antiRevokeStatusHooked = AtomicBoolean(false)
    private val antiDisappearingHooked = AtomicBoolean(false)
    private val editHooked = AtomicBoolean(false)
    private val antiBanHooked = AtomicBoolean(false)
    private val playStoreSpoofHooked = AtomicBoolean(false)
    private val showOnlineHooked = AtomicBoolean(false)
    private val updatesFilterHooked = AtomicBoolean(false)
    private val statusNoAutoSkipHooked = AtomicBoolean(false)
    private val hidePlayedHooked = AtomicBoolean(false)
    private val hideStatusAdsHooked = AtomicBoolean(false)

    fun syncAndEnsureCoreHooks(patchExecutor: PatchExecutor, classLoader: ClassLoader, appContext: Context) {
        WhatsAppSettingsInjector.ensureHooked(classLoader, patchExecutor.bundle.apkPath)
        WhatsAppPrivacyState.ghostMode = WhatsAppPrefs.getBool(appContext, "ghost_mode", WhatsAppPrivacyState.ghostMode)
        WhatsAppPrivacyState.freezeLastSeen = WhatsAppPrefs.getBool(appContext, "freeze_last_seen", WhatsAppPrivacyState.freezeLastSeen)
        WhatsAppPrivacyState.hideTyping = WhatsAppPrefs.getBool(appContext, "hide_typing", WhatsAppPrivacyState.hideTyping)
        WhatsAppPrivacyState.hideRead = WhatsAppPrefs.getBool(appContext, "hide_read", WhatsAppPrivacyState.hideRead)
        WhatsAppPrivacyState.blueOnReply = WhatsAppPrefs.getBool(appContext, "blue_on_reply", WhatsAppPrivacyState.blueOnReply)
        WhatsAppPrivacyState.hideStatusView = WhatsAppPrefs.getBool(appContext, "hide_status_view", WhatsAppPrivacyState.hideStatusView)
        WhatsAppPrivacyState.hideDelivered = WhatsAppPrefs.getBool(appContext, "hide_delivered", WhatsAppPrivacyState.hideDelivered)
        WhatsAppFeatureFlags.disableViewOnce = WhatsAppPrefs.getBool(appContext, "disable_view_once", WhatsAppFeatureFlags.disableViewOnce)
        WhatsAppFeatureFlags.downloadViewOnce = WhatsAppPrefs.getBool(appContext, "download_view_once", WhatsAppFeatureFlags.downloadViewOnce)
        WhatsAppFeatureFlags.downloadStatus = WhatsAppPrefs.getBool(appContext, "download_status", WhatsAppFeatureFlags.downloadStatus)
        WhatsAppFeatureFlags.downloadProfile = WhatsAppPrefs.getBool(appContext, "download_profile", WhatsAppFeatureFlags.downloadProfile)
        WhatsAppFeatureFlags.mediaPreview = WhatsAppPrefs.getBool(appContext, "media_preview", WhatsAppFeatureFlags.mediaPreview)
        WhatsAppFeatureFlags.showLastSeenOnline = WhatsAppPrefs.getBool(appContext, "show_last_seen_online", WhatsAppFeatureFlags.showLastSeenOnline)
        WhatsAppFeatureFlags.antiRevoke = WhatsAppPrefs.getBool(appContext, "anti_revoke", WhatsAppFeatureFlags.antiRevoke)
        WhatsAppFeatureFlags.antiRevokeStatus = WhatsAppPrefs.getBool(appContext, "anti_revoke_status", WhatsAppFeatureFlags.antiRevokeStatus)
        WhatsAppFeatureFlags.antiRevokeStyle = WhatsAppPrefs.getString(appContext, "anti_revoke_style", WhatsAppFeatureFlags.antiRevokeStyle)
        WhatsAppFeatureFlags.antiDisappearing = WhatsAppPrefs.getBool(appContext, "anti_disappearing", WhatsAppFeatureFlags.antiDisappearing)
        WhatsAppFeatureFlags.showEditHistory = WhatsAppPrefs.getBool(appContext, "show_edit_history", WhatsAppFeatureFlags.showEditHistory)
        WhatsAppFeatureFlags.stripCopyTimestamps = WhatsAppPrefs.getBool(appContext, "strip_copy_timestamps", WhatsAppFeatureFlags.stripCopyTimestamps)
        WhatsAppFeatureFlags.stripCopySenderName = WhatsAppPrefs.getString(appContext, "strip_copy_sender_name", "keep") == "remove"
        installStripCopyTimestampsHook()
        WhatsAppFeatureFlags.translateMessages = WhatsAppPrefs.getBool(appContext, "translate_messages", WhatsAppFeatureFlags.translateMessages)
        WhatsAppFeatureFlags.antiBanSpoofer = WhatsAppPrefs.getBool(appContext, "anti_ban_spoofer", WhatsAppFeatureFlags.antiBanSpoofer)
        WhatsAppFeatureFlags.deleteAnytime = WhatsAppPrefs.getBool(appContext, "delete_anytime", WhatsAppFeatureFlags.deleteAnytime)
        WhatsAppFeatureFlags.hideForwardTag = WhatsAppPrefs.getBool(appContext, "hide_forward_tag", WhatsAppFeatureFlags.hideForwardTag)
        WhatsAppFeatureFlags.removeForwardLimit = WhatsAppPrefs.getBool(appContext, "remove_forward_limit", WhatsAppFeatureFlags.removeForwardLimit)
        WhatsAppFeatureFlags.unlimitedPinnedChats = WhatsAppPrefs.getBool(appContext, "unlimited_pinned_chats", WhatsAppFeatureFlags.unlimitedPinnedChats)
        WhatsAppFeatureFlags.hdMediaQuality = WhatsAppPrefs.getBool(appContext, "hd_media_quality", WhatsAppFeatureFlags.hdMediaQuality)
        WhatsAppFeatureFlags.blockCalls = WhatsAppPrefs.getBool(appContext, "block_calls", WhatsAppFeatureFlags.blockCalls)
        WhatsAppFeatureFlags.spoofPlayStore = WhatsAppPrefs.getBool(appContext, "spoof_play_store", WhatsAppFeatureFlags.spoofPlayStore)
        WhatsAppFeatureFlags.hideChannels = WhatsAppPrefs.getBool(appContext, "hide_channels", WhatsAppFeatureFlags.hideChannels)
        WhatsAppFeatureFlags.hideStatusAds = WhatsAppPrefs.getBool(appContext, "hide_status_ads", WhatsAppFeatureFlags.hideStatusAds)
        WhatsAppFeatureFlags.statusNoAutoSkip = WhatsAppPrefs.getBool(appContext, "status_no_auto_skip", WhatsAppFeatureFlags.statusNoAutoSkip)
        WhatsAppFeatureFlags.noShowMore = WhatsAppPrefs.getBool(appContext, "no_show_more", WhatsAppFeatureFlags.noShowMore)
        WhatsAppFeatureFlags.hidePlayed = WhatsAppPrefs.getBool(appContext, "hide_played", WhatsAppFeatureFlags.hidePlayed)
        WhatsAppFeatureFlags.audioToSticker = WhatsAppPrefs.getBool(appContext, "audio_to_sticker", WhatsAppFeatureFlags.audioToSticker)

        syncAudioToStickerProps(patchExecutor)
        WhatsAppThemeHooks.ensureHooked(patchExecutor, appContext)

        WhatsAppPrivacyState.ensureFreezeHooked(patchExecutor)
        WhatsAppPrivacyState.ensureTypingHooked(patchExecutor)
        WhatsAppPrivacyState.ensureReadHooks(patchExecutor)
        WhatsAppPrivacyState.ensureStanzaHooked(patchExecutor)
        ensureViewOnceHooked(patchExecutor)
        ensureAntiRevokeHooked(patchExecutor, appContext)
        ensureAntiRevokeStatusHooked(patchExecutor, appContext)
        ensureAntiDisappearingHooked(patchExecutor)
        ensureEditHooked(patchExecutor, appContext)
        ensureAntiBanHooked(patchExecutor, classLoader)
        ensurePlayStoreSpoofHooked(classLoader)
        ensureShowLastSeenHooked(patchExecutor, classLoader, appContext)
        ensureUpdatesFilterHooked(patchExecutor, appContext, classLoader)
        ensureStatusNoAutoSkipHooked(patchExecutor)
        ensureHidePlayedHooked(patchExecutor)
        ensureHideStatusAdsHooked(patchExecutor, classLoader)
        WhatsAppConversationActions.ensureHooked(patchExecutor, appContext)
        WhatsAppMenuDownloadHelper.register(
            patchExecutor = patchExecutor,
            activityNameMatch = { it.contains("MediaViewActivity") || it.contains("ViewOnceViewerActivity") },
            menuId = 0x7F901002,
            title = "Download",
            subDir = "ViewOnce",
            enabled = { WhatsAppFeatureFlags.downloadViewOnce },
        )
        WhatsAppMenuDownloadHelper.register(
            patchExecutor = patchExecutor,
            activityNameMatch = { it.contains("StatusPlaybackActivity") },
            menuId = 0x7F901003,
            title = "Download Status",
            subDir = "Status",
            enabled = { WhatsAppFeatureFlags.downloadStatus },
        )
        WhatsAppMenuDownloadHelper.register(
            patchExecutor = patchExecutor,
            activityNameMatch = { it.contains("ViewProfilePhoto") },
            menuId = 0x7F901004,
            title = "Download Photo",
            subDir = "Profiles",
            enabled = { WhatsAppFeatureFlags.downloadProfile },
        )
    }

    private val waJobManagerRef = AtomicReference<Any?>(null)
    private val viewOnceReceiptExecutor = Executors.newSingleThreadExecutor()
    private val notifiedViewOnceIds = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())
    @Volatile private var jobManagerHooked = false

    fun ensureViewOnceHooked(patchExecutor: PatchExecutor) {
        if (!viewOnceHooked.compareAndSet(false, true)) return
        if (!jobManagerHooked) {
            jobManagerHooked = true
            runCatching {
                val jmCls = with(patchExecutor) { ::wa_jobManagerClass.clazz }
                XposedBridge.hookAllConstructors(jmCls, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        waJobManagerRef.set(param.thisObject)
                    }
                })
            }.onFailure { PatcherLog.error(it) { "WhatsApp: WaJobManager ctor hook failed" } }
        }
        runCatching {
            with(patchExecutor) {
                for (dm in ::wa_viewOnceMethods.dexMethodList) {
                    dm.hookMethod {
                        before { param ->
                            if (!WhatsAppFeatureFlags.disableViewOnce) return@before
                            val value = param.args.getOrNull(0) as? Int ?: return@before
                            if (value != 1) return@before
                            val fMessage = param.thisObject ?: return@before
                            val keyObj = findKeyObject(fMessage)
                            if (keyObj != null && isKeyFromMe(keyObj)) return@before

                            // Keep View Once state at 0 locally so media can be opened again.
                            param.args[0] = 0

                            if (WhatsAppPrivacyState.ghostMode || WhatsAppFeatureFlags.hidePlayed) return@before
                            if (keyObj != null) {
                                dispatchViewOncePlayedReceipt(patchExecutor, fMessage, keyObj)
                            }
                        }
                    }
                }
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: DisableViewOnce failed" } }
    }

    private fun findKeyObject(fMessage: Any): Any? {
        var cur: Class<*>? = fMessage.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (f.type.isPrimitive || f.type == String::class.java) continue
                f.isAccessible = true
                val v = runCatching { f.get(fMessage) }.getOrNull() ?: continue
                if (!extractIdFromKeyObjSimple(v).isNullOrBlank()) return v
            }
            cur = cur.superclass
        }
        return null
    }

    private fun extractIdFromKeyObjSimple(keyObj: Any): String? {
        val direct = runCatching { XposedHelpers.getObjectField(keyObj, "id") as? String }.getOrNull()
            ?: runCatching { XposedHelpers.getObjectField(keyObj, "A01") as? String }.getOrNull()
        if (!direct.isNullOrBlank() && direct.length >= 6) return direct
        val s = runCatching { keyObj.toString() }.getOrNull() ?: return null
        return Regex("id=([A-Za-z0-9_\\-]{6,})").find(s)?.groupValues?.getOrNull(1)
    }

    private fun isKeyFromMe(keyObj: Any): Boolean {
        runCatching { return XposedHelpers.getBooleanField(keyObj, "from_me") }.getOrNull()
        var cur: Class<*>? = keyObj.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (f.type == Boolean::class.javaPrimitiveType) {
                    f.isAccessible = true
                    return runCatching { f.getBoolean(keyObj) }.getOrDefault(false)
                }
            }
            cur = cur.superclass
        }
        return false
    }

    private fun findJidInKey(keyObj: Any): Any? {
        var cur: Class<*>? = keyObj.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (f.type.isPrimitive || f.type == String::class.java) continue
                f.isAccessible = true
                val v = runCatching { f.get(keyObj) }.getOrNull() ?: continue
                if (WhatsAppNodeHelper.jidRawString(v) != null) return v
            }
            cur = cur.superclass
        }
        return null
    }

    private fun findSenderUserJid(fMessage: Any, remoteJid: Any): Any? {
        val remoteRaw = WhatsAppNodeHelper.jidRawString(remoteJid) ?: return null
        if (!remoteRaw.endsWith("@g.us")) return null
        var cur: Class<*>? = fMessage.javaClass
        while (cur != null && cur != Any::class.java) {
            for (m in cur.declaredMethods) {
                if (m.parameterCount == 0 && m.returnType.name.endsWith("UserJid")) {
                    val v = runCatching {
                        m.isAccessible = true
                        m.invoke(fMessage)
                    }.getOrNull()
                    if (v != null && WhatsAppNodeHelper.jidRawString(v) != remoteRaw) return v
                }
            }
            cur = cur.superclass
        }
        return null
    }

    private fun findRowId(fMessage: Any): Long {
        var cur: Class<*>? = fMessage.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (f.type == Long::class.javaPrimitiveType) {
                    f.isAccessible = true
                    val v = runCatching { f.getLong(fMessage) }.getOrDefault(0L)
                    if (v in 1L..999_999_999_999L) return v
                }
            }
            cur = cur.superclass
        }
        return 0L
    }

    private fun dispatchViewOncePlayedReceipt(patchExecutor: PatchExecutor, fMessage: Any, keyObj: Any) {
        val messageId = extractIdFromKeyObjSimple(keyObj) ?: return
        if (!notifiedViewOnceIds.add(messageId)) return
        if (notifiedViewOnceIds.size > 512) notifiedViewOnceIds.clear()

        val remoteJid = findJidInKey(keyObj) ?: return
        val participant = findSenderUserJid(fMessage, remoteJid)
        val rowId = findRowId(fMessage)

        viewOnceReceiptExecutor.execute {
            runCatching {
                val jm = waJobManagerRef.get() ?: return@runCatching
                val addMethod = with(patchExecutor) { ::wa_jobManagerAddMethod.method }
                val sendPlayedCls = with(patchExecutor) { ::wa_sendPlayedJobClass.clazz }
                val sendPlayedCtor = sendPlayedCls.declaredConstructors.firstOrNull { c ->
                    c.parameterCount >= 1
                } ?: return@runCatching
                val pInfoCls = sendPlayedCtor.parameterTypes[0]
                val pInfoCtor = pInfoCls.declaredConstructors.firstOrNull() ?: return@runCatching

                val known = arrayOf<Any?>(remoteJid, participant, arrayOf(rowId), arrayOf(messageId))
                val pInfoArgs = pInfoCtor.parameterTypes.mapIndexed { i, type ->
                    when {
                        i < known.size -> known[i]
                        type == Boolean::class.javaPrimitiveType -> false
                        else -> null
                    }
                }.toTypedArray()
                val participantInfo = pInfoCtor.apply { isAccessible = true }.newInstance(*pInfoArgs)
                val jobArgs = sendPlayedCtor.parameterTypes.mapIndexed { i, type ->
                    when {
                        i == 0 -> participantInfo
                        type == Boolean::class.javaPrimitiveType -> false
                        type == Int::class.javaPrimitiveType -> 0
                        else -> null
                    }
                }.toTypedArray()
                val sendJob = sendPlayedCtor.apply { isAccessible = true }.newInstance(*jobArgs)
                addMethod.invoke(jm, sendJob)
            }.onFailure {
                PatcherLog.error(it) { "WhatsApp: ViewOnce played receipt failed" }
            }
        }
    }

    private fun extractRevokedTargetKey(msg: Any): String? {
        // On FMessageProtocol/Revoked objects, key.id is the revoke packet's ID while a String field (e.g. A01)
        // holds the original deleted message's ID.
        var cur: Class<*>? = msg.javaClass
        while (cur != null && cur != Any::class.java) {
            for (f in cur.declaredFields) {
                if (f.type != String::class.java || java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                f.isAccessible = true
                val v = runCatching { f.get(msg) as? String }.getOrNull()
                if (!v.isNullOrBlank() && v.length in 10..64 && !v.contains('@') && !v.contains(' ')) {
                    return v
                }
            }
            cur = cur.superclass
        }
        return null
    }

    private fun blockedMessageRevokeResult(returnType: Class<*>, classLoader: ClassLoader): Any? {
        if (returnType == Void.TYPE) return null
        if (returnType == Boolean::class.javaPrimitiveType || returnType == Boolean::class.javaObjectType) return true
        return runCatching {
            val ctor = returnType.constructors.firstOrNull() ?: return null
            val params = ctor.parameterTypes.map { type ->
                when {
                    type == Boolean::class.javaPrimitiveType -> false
                    type == Int::class.javaPrimitiveType -> 0
                    type == Long::class.javaPrimitiveType -> 0L
                    type.isPrimitive -> 0
                    Enum::class.java.isAssignableFrom(type) -> {
                        type.declaredFields
                            .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == type }
                            .mapNotNull { it.apply { isAccessible = true }.get(null) as? Enum<*> }
                            .firstOrNull { it.name == "NONE" }
                            ?: type.enumConstants?.firstOrNull()
                    }
                    else -> null
                }
            }.toTypedArray()
            ctor.apply { isAccessible = true }.newInstance(*params)
        }.getOrNull()
    }

    private fun blockedStatusRevokeResult(returnType: Class<*>): Any? {
        if (returnType == Void.TYPE) return null
        return when {
            Enum::class.java.isAssignableFrom(returnType) -> {
                val constants = returnType.declaredFields
                    .filter { java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == returnType }
                    .mapNotNull { it.apply { isAccessible = true }.get(null) as? Enum<*> }
                    .sortedBy { it.ordinal }
                constants.firstOrNull { it.name == "DIDNT_STORE" }
                    ?: constants.getOrNull(3)
                    ?: constants.lastOrNull()
            }
            returnType == Int::class.javaObjectType -> 3
            returnType == Int::class.javaPrimitiveType -> 0
            returnType == Boolean::class.javaPrimitiveType || returnType == Boolean::class.javaObjectType -> false
            else -> null
        }
    }

    fun ensureAntiRevokeHooked(patchExecutor: PatchExecutor, appContext: Context) {
        if (!antiRevokeHooked.compareAndSet(false, true)) return
        val fmCls = runCatching { with(patchExecutor) { ::wa_fmessageClass.clazz } }.getOrNull()
        runCatching {
            val revokeMethod = with(patchExecutor) { ::wa_antiRevokeMessageMethod.method }
            XposedBridge.hookMethod(revokeMethod, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.antiRevoke) return
                    val msg = WhatsAppConversationActions.findFMessageInArgs(param.args, fmCls)
                        ?: param.thisObject?.let { WhatsAppConversationActions.findFMessageInArgs(arrayOf(it), fmCls) }
                    if (msg != null) {
                        WhatsAppConversationActions.markRevoked(appContext, WhatsAppConversationActions.extractMsgKey(msg))
                        WhatsAppConversationActions.markRevoked(appContext, extractRevokedTargetKey(msg))
                    }
                    param.result = blockedMessageRevokeResult(revokeMethod.returnType, patchExecutor.classLoader)
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: AntiRevoke failed" } }
    }

    fun ensureAntiRevokeStatusHooked(patchExecutor: PatchExecutor, appContext: Context) {
        if (!antiRevokeStatusHooked.compareAndSet(false, true)) return
        val fmCls = runCatching { with(patchExecutor) { ::wa_fmessageClass.clazz } }.getOrNull()
        val statusKeyCls = runCatching { with(patchExecutor) { ::wa_statusKeyClass.clazz } }.getOrNull()
        runCatching {
            val cls = with(patchExecutor) { ::wa_antiRevokeFStatusClass.clazz }
            for (m in cls.declaredMethods) {
                if (m.parameterCount >= 2 && (Enum::class.java.isAssignableFrom(m.returnType) || m.returnType == Int::class.javaObjectType)) {
                    XposedBridge.hookMethod(m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!WhatsAppFeatureFlags.antiRevokeStatus) return
                            val msg = WhatsAppConversationActions.findFMessageInArgs(param.args, fmCls)
                            val key = if (msg != null) {
                                WhatsAppConversationActions.extractMsgKey(msg)
                            } else {
                                WhatsAppConversationActions.extractStatusKeyId(param.args, statusKeyCls)
                            }
                            if (!key.isNullOrBlank()) {
                                WhatsAppConversationActions.markRevoked(appContext, key)
                            }
                            if (msg != null) {
                                WhatsAppConversationActions.markRevoked(appContext, extractRevokedTargetKey(msg))
                            }
                            param.result = blockedStatusRevokeResult(m.returnType)
                        }
                    })
                }
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: AntiRevokeStatus failed" } }

        // Decorate revoked status header & show a subtle Deleted pill in StatusPlaybackActivity
        runCatching {
            val dateId = appContext.resources.getIdentifier("date", "id", appContext.packageName)
            val dateTimeId = appContext.resources.getIdentifier("date_time", "id", appContext.packageName)
            val tagHooked = 0x4E465352 // 'NFSR'
            val tagBadge = 0x4E465342 // 'NFSB'

            fun ensureStatusDeletedBadge(act: Activity, decor: View): TextView? {
                val content = decor.findViewById<android.view.ViewGroup>(android.R.id.content) ?: return null
                val existing = content.findViewWithTag<TextView>(tagBadge)
                if (existing != null) return existing
                val density = act.resources.displayMetrics.density
                fun dp(v: Int) = (v * density).toInt()
                val badge = TextView(act).apply {
                    tag = tagBadge
                    text = "Deleted"
                    textSize = 12f
                    setTextColor(0xFFFFFFFF.toInt())
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    setPadding(dp(10), dp(4), dp(10), dp(4))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.RECTANGLE
                        cornerRadius = dp(999).toFloat()
                        setColor(0xCC1F2C34.toInt())
                        setStroke(dp(1), 0x33FFFFFF)
                    }
                    visibility = View.GONE
                    elevation = dp(4).toFloat()
                }
                val lp = android.widget.FrameLayout.LayoutParams(
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                    android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                    gravity = android.view.Gravity.TOP or android.view.Gravity.END
                    topMargin = dp(52)
                    marginEnd = dp(16)
                }
                content.addView(badge, lp)
                return badge
            }

            fun checkRevokedStatusUi(act: Activity, decor: View) {
                val activePage = WhatsAppMenuDownloadHelper.findVisibleStatusPage(act)
                val candidates = listOfNotNull(activePage, act)
                var isRev = false
                for (c in candidates) {
                    val msg = WhatsAppConversationActions.findFMessageInArgs(arrayOf(c), fmCls)
                    if (msg != null) {
                        val k = WhatsAppConversationActions.extractMsgKey(msg)
                        val tk = extractRevokedTargetKey(msg)
                        if ((k.isNotBlank() && WhatsAppConversationActions.isRevoked(appContext, k)) ||
                            (!tk.isNullOrBlank() && WhatsAppConversationActions.isRevoked(appContext, tk))
                        ) {
                            isRev = true
                            break
                        }
                    }
                    val sk = WhatsAppConversationActions.extractStatusKeyId(c, statusKeyCls)
                    if (!sk.isNullOrBlank() && WhatsAppConversationActions.isRevoked(appContext, sk)) {
                        isRev = true
                        break
                    }
                }
                val badge = ensureStatusDeletedBadge(act, decor)
                if (badge != null) {
                    val density = act.resources.displayMetrics.density
                    fun dp(v: Int) = (v * density).toInt()
                    if (WhatsAppFeatureFlags.antiRevokeStyle == "icon") {
                        badge.text = ""
                        badge.setPadding(dp(8), dp(6), dp(8), dp(6))
                        badge.setCompoundDrawablesRelative(WhatsAppConversationActions.createTrashDrawable(0xFFFFFFFF.toInt(), dp(15)), null, null, null)
                    } else {
                        badge.text = "Deleted"
                        badge.setPadding(dp(10), dp(4), dp(10), dp(4))
                        badge.setCompoundDrawablesRelative(null, null, null, null)
                    }
                    badge.visibility = if (isRev) View.VISIBLE else View.GONE
                }

                if (!isRev) return
                val searchRoot = (activePage as? View) ?: decor
                val tv = (if (dateId > 0) searchRoot.findViewById<TextView>(dateId) else null)
                    ?: (if (dateTimeId > 0) searchRoot.findViewById<TextView>(dateTimeId) else null)
                    ?: (if (dateId > 0) decor.findViewById<TextView>(dateId) else null)
                    ?: (if (dateTimeId > 0) decor.findViewById<TextView>(dateTimeId) else null)
                    ?: return
                val txt = tv.text?.toString().orEmpty()
                if (WhatsAppFeatureFlags.antiRevokeStyle == "icon") {
                    if (txt.startsWith("Deleted")) {
                        tv.text = txt.removePrefix("Deleted \u00B7 ").removePrefix("Deleted").trim()
                    }
                    val iconSz = (tv.textSize * 1.05f).toInt().coerceAtLeast(14)
                    tv.compoundDrawablePadding = (tv.resources.displayMetrics.density * 4f).toInt()
                    tv.setCompoundDrawablesRelative(WhatsAppConversationActions.createTrashDrawable(tv.currentTextColor, iconSz), null, null, null)
                } else {
                    tv.setCompoundDrawablesRelative(null, null, null, null)
                    if (!txt.startsWith("Deleted")) {
                        tv.text = if (txt.isNotBlank()) "Deleted \u00B7 $txt" else "Deleted"
                        tv.setTypeface(tv.typeface, android.graphics.Typeface.ITALIC)
                    }
                }
            }

            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.antiRevokeStatus) return
                    val act = param.thisObject as? Activity ?: return
                    if (!act.javaClass.name.contains("StatusPlaybackActivity")) return
                    val decor = act.window?.decorView ?: return
                    decor.postDelayed({ checkRevokedStatusUi(act, decor) }, 120L)
                    decor.postDelayed({ checkRevokedStatusUi(act, decor) }, 350L)
                    decor.postDelayed({ checkRevokedStatusUi(act, decor) }, 800L)
                    if (decor.getTag(tagHooked) == null) {
                        decor.setTag(tagHooked, true)
                        var lastCheck = 0L
                        decor.viewTreeObserver.addOnGlobalLayoutListener {
                            if (!WhatsAppFeatureFlags.antiRevokeStatus) return@addOnGlobalLayoutListener
                            val now = SystemClock.uptimeMillis()
                            if (now - lastCheck < 250L) return@addOnGlobalLayoutListener
                            lastCheck = now
                            checkRevokedStatusUi(act, decor)
                        }
                    }
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: StatusPlayback revoked indicator failed" } }
    }

    fun ensureAntiDisappearingHooked(patchExecutor: PatchExecutor) {
        if (!antiDisappearingHooked.compareAndSet(false, true)) return
        val farFutureMs = 2553512370000L // Year 2050+
        runCatching {
            XposedBridge.hookMethod(with(patchExecutor) { ::wa_ephemeralInsertDbMethod.method }, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.antiDisappearing) return
                    val cv = param.result as? android.content.ContentValues ?: return
                    cv.put("expire_timestamp", farFutureMs)
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: AntiDisappearing ephemeral method hook failed" } }

        runCatching {
            XposedBridge.hookAllMethods(
                android.database.sqlite.SQLiteDatabase::class.java,
                "insertWithOnConflict",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppFeatureFlags.antiDisappearing) return
                        val table = param.args.getOrNull(0) as? String ?: return
                        if (table == "message_ephemeral") {
                            val cv = param.args.getOrNull(2) as? android.content.ContentValues ?: return
                            cv.put("expire_timestamp", farFutureMs)
                        }
                    }
                },
            )
            XposedBridge.hookAllMethods(
                android.database.sqlite.SQLiteDatabase::class.java,
                "updateWithOnConflict",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppFeatureFlags.antiDisappearing) return
                        val table = param.args.getOrNull(0) as? String ?: return
                        if (table == "message_ephemeral") {
                            val cv = param.args.getOrNull(1) as? android.content.ContentValues ?: return
                            cv.put("expire_timestamp", farFutureMs)
                        }
                    }
                },
            )
        }.onFailure { PatcherLog.error(it) { "WhatsApp: AntiDisappearing SQLite hook failed" } }
    }

    fun ensureEditHooked(patchExecutor: PatchExecutor, context: Context) {
        if (!editHooked.compareAndSet(false, true)) return
        val store = WhatsAppEditHistoryStore(context)
        val bgExecutor = Executors.newSingleThreadExecutor()
        val fmessageClass = runCatching { with(patchExecutor) { ::wa_fmessageClass.clazz } }.getOrNull()
        val pendingEditText = ThreadLocal<String?>()
        val pendingEditKey = ThreadLocal<String?>()

        // 1. Snapshot incoming plaintext messages on receipt before any future edit
        runCatching {
            XposedBridge.hookMethod(with(patchExecutor) { ::wa_sharedMsgProcPlaintextMethod.method }, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.showEditHistory) return
                    val msg = WhatsAppConversationActions.findFMessageInArgs(param.args, fmessageClass) ?: return
                    val keyId = WhatsAppConversationActions.extractMsgKey(msg)
                    val text = WhatsAppConversationActions.extractMsgText(msg) ?: return
                    if (keyId.isBlank() || text.isBlank() || text.startsWith("/")) return
                    if (WhatsAppConversationActions.markSnapshotted(keyId, text)) {
                        bgExecutor.execute { store.record(keyId, text, System.currentTimeMillis()) }
                    }
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: SharedMsgProc snapshot failed" } }

        // 2. Capture new edit message text + key on MessageEditInfoStore/insertEditInfo
        runCatching {
            XposedBridge.hookMethod(with(patchExecutor) { ::wa_messageEditMethod.method }, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.showEditHistory) return
                    val msg = param.args.firstOrNull { fmessageClass?.isInstance(it) == true }
                        ?: param.args.firstOrNull()
                        ?: return
                    val keyId = WhatsAppConversationActions.extractMsgKey(msg)
                    val text = WhatsAppConversationActions.extractMsgText(msg)
                    pendingEditKey.set(keyId.takeIf { it.isNotBlank() })
                    pendingEditText.set(text?.takeIf { it.isNotBlank() })
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: ShowEditMessage method hook failed" } }

        // 3. Intercept SQLite inserts on message_edit_info / message_add_on / message_add_on_edit_info
        runCatching {
            XposedBridge.hookAllMethods(
                android.database.sqlite.SQLiteDatabase::class.java,
                "insertWithOnConflict",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppFeatureFlags.showEditHistory) return
                        val table = param.args.getOrNull(0) as? String ?: return
                        if (table == "message_edit_info" || table == "message_add_on" || table == "message_add_on_edit_info") {
                            val values = param.args.getOrNull(2) as? android.content.ContentValues ?: return
                            val origKey = values.getAsString("original_key_id")
                                ?: values.getAsString("key_id")
                            val isEditInfo = table == "message_edit_info" || table == "message_add_on_edit_info"
                            val editedText = values.getAsString("edited_text")
                                ?: values.getAsString("new_text")
                                ?: values.getAsString("text_data")
                                ?: if (isEditInfo) pendingEditText.get() else null
                            val editAlias = if (isEditInfo) pendingEditKey.get() else null
                            if (isEditInfo) {
                                pendingEditText.remove()
                                pendingEditKey.remove()
                            }
                            val ts = values.getAsLong("edit_timestamp")
                                ?: values.getAsLong("sender_timestamp")
                                ?: System.currentTimeMillis()
                            if (!origKey.isNullOrBlank()) {
                                bgExecutor.execute {
                                    if (!editAlias.isNullOrBlank() && editAlias != origKey) {
                                        store.linkAlias(editAlias, origKey)
                                    }
                                    if (!editedText.isNullOrBlank()) {
                                        store.record(origKey, editedText, ts)
                                    }
                                }
                            }
                        }
                    }
                },
            )
        }.onFailure { PatcherLog.error(it) { "WhatsApp: ShowEditMessage SQLite hook failed" } }
    }

    fun ensureAntiBanHooked(patchExecutor: PatchExecutor, classLoader: ClassLoader) {
        if (!antiBanHooked.compareAndSet(false, true)) return
        runCatching {
            with(patchExecutor) {
                for (dm in ::wa_rootDetectorMethods.dexMethodList) {
                    dm.hookMethod {
                        before { param ->
                            if (WhatsAppFeatureFlags.antiBanSpoofer) param.result = false
                        }
                    }
                }
                XposedBridge.hookMethod(::wa_checkEmulatorMethod.method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (WhatsAppFeatureFlags.antiBanSpoofer) param.result = false
                    }
                })
                XposedBridge.hookMethod(::wa_checkCustomRomMethod.method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (WhatsAppFeatureFlags.antiBanSpoofer) param.result = false
                    }
                })
            }
            XposedBridge.hookAllMethods(android.provider.Settings.Global::class.java, "getInt", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.antiBanSpoofer) return
                    val key = param.args.getOrNull(1) as? String ?: return
                    if (key == "adb_enabled") param.result = 0
                }
            })
            XposedHelpers.findClassIfExists("android.os.SystemProperties", classLoader)?.let { spClass ->
                val spoofMap = mapOf(
                    "ro.boot.verifiedbootstate" to "green",
                    "ro.boot.flash.locked" to "1",
                    "ro.boot.vbmeta.device_state" to "locked",
                    "ro.debuggable" to "0",
                    "ro.secure" to "1",
                )
                XposedBridge.hookAllMethods(spClass, "get", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppFeatureFlags.antiBanSpoofer) return
                        val key = param.args.getOrNull(0) as? String ?: return
                        spoofMap[key]?.let { param.result = it }
                    }
                })
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: AntiBanSpoofer failed" } }
    }

    fun ensurePlayStoreSpoofHooked(classLoader: ClassLoader) {
        if (!playStoreSpoofHooked.compareAndSet(false, true)) return
        runCatching {
            val isTargetPkg = { pkg: Any? ->
                val s = pkg as? String
                s == "com.whatsapp" || s == "com.whatsapp.w4b"
            }
            val shouldSpoof = { WhatsAppFeatureFlags.spoofPlayStore || WhatsAppFeatureFlags.antiBanSpoofer }
            val pmClass = XposedHelpers.findClassIfExists("android.app.ApplicationPackageManager", classLoader)
                ?: android.content.pm.PackageManager::class.java

            XposedBridge.hookAllMethods(pmClass, "getInstallerPackageName", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (shouldSpoof() && isTargetPkg(param.args.getOrNull(0))) {
                        param.result = "com.android.vending"
                    }
                }
            })

            if (android.os.Build.VERSION.SDK_INT >= 30) {
                val markedInfo = java.util.Collections.synchronizedSet(
                    java.util.Collections.newSetFromMap(java.util.WeakHashMap<Any, Boolean>()),
                )
                XposedBridge.hookAllMethods(pmClass, "getInstallSourceInfo", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (shouldSpoof() && isTargetPkg(param.args.getOrNull(0))) {
                            param.result?.let { markedInfo.add(it) }
                        }
                    }
                })
                val installSourceCls = XposedHelpers.findClassIfExists("android.content.pm.InstallSourceInfo", classLoader)
                if (installSourceCls != null) {
                    for (methodName in arrayOf("getInstallingPackageName", "getInitiatingPackageName", "getOriginatingPackageName")) {
                        XposedBridge.hookAllMethods(installSourceCls, methodName, object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                val self = param.thisObject ?: return
                                if (shouldSpoof() && markedInfo.contains(self)) {
                                    param.result = "com.android.vending"
                                }
                            }
                        })
                    }
                }
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: PlayStoreSpoof failed" } }
    }

    private fun resolveStatusUserMethod(appContext: Context, classLoader: ClassLoader): java.lang.reflect.Method {
        val sp = appContext.getSharedPreferences("nf_wa_res_cache", Context.MODE_PRIVATE)
        val pkgInfo = appContext.packageManager.getPackageInfo(appContext.packageName, 0)
        val ver = if (android.os.Build.VERSION.SDK_INT >= 28) pkgInfo.longVersionCode else pkgInfo.versionCode.toLong()
        val cachedVer = sp.getLong("status_user_ver", -1L)
        val cachedSig = sp.getString("status_user_sig", null)
        if (cachedVer == ver && !cachedSig.isNullOrBlank()) {
            val parts = cachedSig.split("#")
            if (parts.size >= 2) {
                runCatching {
                    val cls = classLoader.loadClass(parts[0])
                    val params = if (parts.size > 2 && parts[2].isNotEmpty()) {
                        parts[2].split(",").map { loadType(classLoader, it) }.toTypedArray()
                    } else {
                        emptyArray()
                    }
                    return cls.getDeclaredMethod(parts[1], *params).apply { isAccessible = true }
                }
            }
        }
        val conf = android.content.res.Configuration(appContext.resources.configuration).apply {
            setLocale(java.util.Locale.ENGLISH)
        }
        val enRes = appContext.createConfigurationContext(conf).resources
        var targetId = 0
        for (id in 0x7f120000..0x7f127fff) {
            val s = try { enRes.getString(id) } catch (_: Throwable) { continue }
            val norm = s.lowercase(java.util.Locale.ROOT).replace("\\s".toRegex(), "")
            if (norm == "lastseen%s") {
                targetId = id
                break
            }
        }
        require(targetId != 0) { "last seen %s string resource not found" }
        val found = org.luckypray.dexkit.DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
            val direct = bridge.findMethod {
                matcher {
                    usingNumbers(targetId)
                    returnType = "java.lang.String"
                }
            }.firstOrNull() ?: bridge.findMethod {
                matcher { usingNumbers(targetId) }
            }.firstOrNull()?.callers?.firstOrNull { it.paramCount == 3 }
            direct ?: error("GetStatusUser method not found for id $targetId")
        }
        val clsName = found.declaredClassName
        val mName = found.name
        val pNames = found.paramTypeNames
        sp.edit()
            .putLong("status_user_ver", ver)
            .putString("status_user_sig", "$clsName#$mName#${pNames.joinToString(",")}")
            .apply()
        val cls = classLoader.loadClass(clsName)
        val pTypes = pNames.map { loadType(classLoader, it) }.toTypedArray()
        return cls.getDeclaredMethod(mName, *pTypes).apply { isAccessible = true }
    }

    private fun loadType(classLoader: ClassLoader, name: String): Class<*> = when (name) {
        "boolean" -> Boolean::class.javaPrimitiveType!!
        "int" -> Int::class.javaPrimitiveType!!
        "long" -> Long::class.javaPrimitiveType!!
        "float" -> Float::class.javaPrimitiveType!!
        "double" -> Double::class.javaPrimitiveType!!
        "byte" -> Byte::class.javaPrimitiveType!!
        "short" -> Short::class.javaPrimitiveType!!
        "char" -> Char::class.javaPrimitiveType!!
        "void" -> Void.TYPE
        else -> classLoader.loadClass(name)
    }

    fun ensureShowLastSeenHooked(patchExecutor: PatchExecutor, classLoader: ClassLoader, appContext: Context) {
        if (!showOnlineHooked.compareAndSet(false, true)) return
        runCatching {
            val pkg = appContext.packageName
            val res = appContext.resources
            val onlineLabelId = res.getIdentifier("online", "string", pkg)
            val onlineLabel = if (onlineLabelId != 0) {
                runCatching { res.getString(onlineLabelId) }.getOrDefault("online")
            } else {
                "online"
            }

            val getStatusUser = resolveStatusUserMethod(appContext, classLoader)
            val sendPresenceMethod = with(patchExecutor) { ::wa_sendPresenceMethod.method }.apply { isAccessible = true }
            val tcTokenMethod = with(patchExecutor) { ::wa_tcTokenMethod.method }.apply { isAccessible = true }
            val onChangeStatus = with(patchExecutor) { ::wa_onChangeStatusMethod.method }.apply { isAccessible = true }
            val absViewHolderClass = with(patchExecutor) { ::wa_absViewHolderClass.clazz }

            val viewField = absViewHolderClass.declaredFields.firstOrNull { it.type == View::class.java }
                ?.apply { isAccessible = true }
                ?: return.also { android.util.Log.i("NexFusion", "WhatsApp ShowLastSeenOnline: viewField null on ${absViewHolderClass.name}") }

            var viewHolderField: Field? = null
            var cur: Class<*>? = onChangeStatus.declaringClass.superclass
            while (cur != null && viewHolderField == null) {
                viewHolderField = cur.declaredFields.firstOrNull { absViewHolderClass.isAssignableFrom(it.type) }
                cur = cur.superclass
            }
            val vhField = viewHolderField?.apply { isAccessible = true }
                ?: return.also { android.util.Log.i("NexFusion", "WhatsApp ShowLastSeenOnline: vhField null on ${onChangeStatus.declaringClass.name}") }
            val viewHolderClass = vhField.type
            android.util.Log.i("NexFusion", "WhatsApp ShowLastSeenOnline: hooked vhClass=${viewHolderClass.name} onChange=${onChangeStatus.declaringClass.name}#${onChangeStatus.name} getStatusUser=${getStatusUser.declaringClass.name}#${getStatusUser.name}(${getStatusUser.parameterTypes.joinToString(",") { it.simpleName }})")

            val tokenClass = sendPresenceMethod.parameterTypes[2]
            val tokenConstructor = tokenClass.constructors.firstOrNull()?.apply { isAccessible = true }
            var fieldTokenDb: Field? = null
            val presenceCls = sendPresenceMethod.parameterTypes.getOrNull(3) ?: sendPresenceMethod.declaringClass
            for (startCls in listOfNotNull(presenceCls, sendPresenceMethod.declaringClass)) {
                cur = startCls
                while (cur != null && fieldTokenDb == null) {
                    fieldTokenDb = cur.declaredFields.firstOrNull {
                        tcTokenMethod.declaringClass.isAssignableFrom(it.type)
                    }
                    cur = cur.superclass
                }
                if (fieldTokenDb != null) break
            }
            fieldTokenDb?.isAccessible = true

            val statusUserInstance = AtomicReference<Any?>(null)
            val presenceInstance = AtomicReference<Any?>(null)

            val idLastSeenText = 0x7FFF0002
            val idJidTag = 0x7FFF0004
            val statusCache = LruCache<String, Pair<String, Long>>(256)
            val inFlightJids = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
            val pendingRows = java.util.Collections.synchronizedMap(java.util.WeakHashMap<View, Triple<TextView?, String, Any>>())
            val executor = Executors.newFixedThreadPool(6)
            val mainHandler = Handler(Looper.getMainLooper())

            fun readStatusText(statusInst: Any?, waContact: Any): String? {
                val args = getStatusUser.parameterTypes.map { t ->
                    when {
                        t.isInstance(waContact) -> waContact
                        t == Int::class.javaPrimitiveType || t == Int::class.javaObjectType -> 0
                        t == Boolean::class.javaPrimitiveType || t == Boolean::class.javaObjectType -> false
                        t == Long::class.javaPrimitiveType || t == Long::class.javaObjectType -> 0L
                        else -> null
                    }
                }.toTypedArray()
                val resObj = getStatusUser.invoke(statusInst, *args) ?: return null
                if (resObj is String) return resObj
                return resObj.javaClass.declaredFields.firstOrNull {
                    it.type == String::class.java
                }?.let { f -> f.isAccessible = true; f.get(resObj) as? String }
            }

            val statusIsStatic = java.lang.reflect.Modifier.isStatic(getStatusUser.modifiers)

            fun requestAndBindStatus(rowView: View, tv: TextView?, waContact: Any, rawJid: String, retryAttempt: Int = 0) {
                if (rowView.getTag(idJidTag) != rawJid) return
                val statusInst = statusUserInstance.get()
                val presence = presenceInstance.get()
                if ((!statusIsStatic && statusInst == null) || presence == null) {
                    pendingRows[rowView] = Triple(tv, rawJid, waContact)
                    if (retryAttempt < 4) {
                        mainHandler.postDelayed({ requestAndBindStatus(rowView, tv, waContact, rawJid, retryAttempt + 1) }, 350L)
                    }
                    return
                }
                pendingRows.remove(rowView)

                val now = SystemClock.uptimeMillis()
                val cached = statusCache.get(rawJid)
                if (cached != null && cached.second > now) {
                    applyStatusTextUi(cached.first, tv, onlineLabel)
                    return
                }

                val immediateRes = runCatching { readStatusText(statusInst, waContact) }
                val immediateStatus = immediateRes.getOrNull()
                if (!immediateStatus.isNullOrBlank()) {
                    statusCache.put(rawJid, immediateStatus to (now + 15_000L))
                    applyStatusTextUi(immediateStatus, tv, onlineLabel)
                }

                val jidObj = WhatsAppNodeHelper.extractJid(waContact, classLoader) ?: return
                val tokenDb = fieldTokenDb?.get(presence)
                val tokenArgType = tokenConstructor?.parameterTypes?.firstOrNull()

                if (!inFlightJids.add(rawJid)) return
                executor.execute {
                    try {
                        runCatching {
                            val tokenData = if (tokenDb != null && tcTokenMethod.parameterTypes.firstOrNull()?.isInstance(jidObj) == true) {
                                tcTokenMethod.invoke(tokenDb, jidObj)
                            } else null
                            val tokenArg = if (tokenData == null || tokenArgType == null) null else {
                                tokenData.javaClass.declaredFields.firstOrNull {
                                    tokenArgType.isAssignableFrom(it.type)
                                }?.let { f -> f.isAccessible = true; f.get(tokenData) }
                            }
                            val tokenObj = tokenConstructor?.newInstance(tokenArg)
                            sendPresenceMethod.invoke(null, jidObj, null, tokenObj, presence)

                            val statusText = readStatusText(statusInst, waContact)
                            if (retryAttempt == 0) {
                                android.util.Log.i("NexFusion", "WhatsApp ShowLastSeenOnline: queried $rawJid immediate=$immediateStatus after=$statusText")
                            }
                            if (!statusText.isNullOrBlank()) {
                                mainHandler.post {
                                    if (rowView.getTag(idJidTag) == rawJid) {
                                        statusCache.put(rawJid, statusText to (SystemClock.uptimeMillis() + 15_000L))
                                        applyStatusTextUi(statusText, tv, onlineLabel)
                                    }
                                }
                            } else {
                                // Server presence response arrives asynchronously; poll local cache progressively
                                for (delayMs in longArrayOf(300L, 900L, 2000L)) {
                                    mainHandler.postDelayed({
                                        if (rowView.getTag(idJidTag) != rawJid) return@postDelayed
                                        val existing = statusCache.get(rawJid)
                                        if (existing != null && existing.second > SystemClock.uptimeMillis()) {
                                            applyStatusTextUi(existing.first, tv, onlineLabel)
                                            return@postDelayed
                                        }
                                        val refreshed = runCatching { readStatusText(statusInst, waContact) }.getOrNull()
                                        if (!refreshed.isNullOrBlank()) {
                                            statusCache.put(rawJid, refreshed to (SystemClock.uptimeMillis() + 15_000L))
                                            applyStatusTextUi(refreshed, tv, onlineLabel)
                                        }
                                    }, delayMs)
                                }
                            }
                        }
                    } finally {
                        inFlightJids.remove(rawJid)
                    }
                }
            }

            fun flushPendingRows() {
                if ((!statusIsStatic && statusUserInstance.get() == null) || presenceInstance.get() == null) return
                val snapshot = synchronized(pendingRows) { pendingRows.entries.map { it.key to it.value } }
                if (snapshot.isEmpty()) return
                mainHandler.post {
                    for ((rowView, entry) in snapshot) {
                        requestAndBindStatus(rowView, entry.first, entry.third, entry.second, 0)
                    }
                }
            }

            if (!statusIsStatic) {
                XposedBridge.hookAllConstructors(getStatusUser.declaringClass, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        statusUserInstance.set(param.thisObject)
                        flushPendingRows()
                    }
                })
                XposedBridge.hookMethod(getStatusUser, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val inst = param.thisObject ?: return
                        if (statusUserInstance.compareAndSet(null, inst)) {
                            flushPendingRows()
                        }
                    }
                })
            }
            XposedBridge.hookAllConstructors(sendPresenceMethod.declaringClass, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    presenceInstance.set(param.thisObject)
                    flushPendingRows()
                }
            })
            XposedBridge.hookMethod(sendPresenceMethod, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val inst = param.thisObject ?: return
                    if (presenceInstance.compareAndSet(null, inst)) {
                        flushPendingRows()
                    }
                }
            })

            XposedBridge.hookAllConstructors(viewHolderClass, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.showLastSeenOnline) return
                    val view = param.args.firstOrNull { it is View } as? View ?: return
                    val ctx = param.args.firstOrNull { it is Context } as? Context ?: view.context
                    val content = WhatsAppNodeHelper.findRowContentLayout(view)
                    if (content != null && view.findViewById<View>(idLastSeenText) == null) {
                        val container = LinearLayout(ctx).apply { gravity = Gravity.END or Gravity.TOP }
                        val tv = TextView(ctx).apply {
                            id = idLastSeenText
                            textSize = 11.5f
                            text = ""
                            gravity = Gravity.CENTER_VERTICAL
                        }
                        container.addView(tv)
                        content.addView(container)
                    }
                }
            })

            val onChangeStatusLogged = java.util.concurrent.atomic.AtomicBoolean(false)
            XposedBridge.hookMethod(onChangeStatus, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.showLastSeenOnline) return
                    runCatching {
                        val holder = vhField.get(param.thisObject) ?: return
                        val rowView = viewField.get(holder) as? View ?: return
                        var tv = rowView.findViewById<TextView>(idLastSeenText)
                        if (tv == null) {
                            val content = WhatsAppNodeHelper.findRowContentLayout(rowView)
                            if (content != null) {
                                val ctx = rowView.context
                                val container = LinearLayout(ctx).apply { gravity = Gravity.END or Gravity.TOP }
                                tv = TextView(ctx).apply {
                                    id = idLastSeenText
                                    textSize = 11.5f
                                    text = ""
                                    gravity = Gravity.CENTER_VERTICAL
                                }
                                container.addView(tv)
                                content.addView(container)
                            }
                        }
                        if (!statusIsStatic && statusUserInstance.get() == null) {
                            val targetCls = getStatusUser.declaringClass
                            val seen = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
                            fun scanObj(obj: Any?, depth: Int): Any? {
                                if (obj == null || depth > 2 || !seen.add(obj)) return null
                                if (targetCls.isInstance(obj)) return obj
                                val clsName = obj.javaClass.name
                                if (clsName.startsWith("android.") || clsName.startsWith("java.") || clsName.startsWith("androidx.")) return null
                                var c: Class<*>? = obj.javaClass
                                while (c != null && !c.name.startsWith("android.") && !c.name.startsWith("java.")) {
                                    for (f in c.declaredFields) {
                                        if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                                        val ft = f.type
                                        if (ft.isPrimitive || ft.name.startsWith("android.") || ft.name.startsWith("java.")) continue
                                        f.isAccessible = true
                                        val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                                        if (targetCls.isInstance(v)) return v
                                        if (depth < 2) {
                                            scanObj(v, depth + 1)?.let { return it }
                                        }
                                    }
                                    c = c.superclass
                                }
                                return null
                            }
                            scanObj(param.thisObject, 0)?.let { statusUserInstance.compareAndSet(null, it) }
                            if (statusUserInstance.get() == null) {
                                // Scan Application (Dagger/Hilt component graph) up to depth 3
                                fun scanApp(obj: Any?, depth: Int): Any? {
                                    if (obj == null || depth > 3 || !seen.add(obj)) return null
                                    if (targetCls.isInstance(obj)) return obj
                                    val clsName = obj.javaClass.name
                                    if (clsName.startsWith("android.") || clsName.startsWith("java.") || clsName.startsWith("androidx.")) return null
                                    var c: Class<*>? = obj.javaClass
                                    while (c != null && !c.name.startsWith("android.") && !c.name.startsWith("java.")) {
                                        for (f in c.declaredFields) {
                                            if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                                            val ft = f.type
                                            if (ft.isPrimitive || ft.name.startsWith("android.") || ft.name.startsWith("java.")) continue
                                            f.isAccessible = true
                                            val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                                            if (targetCls.isInstance(v)) return v
                                            if (depth < 3) {
                                                scanApp(v, depth + 1)?.let { return it }
                                            }
                                        }
                                        c = c.superclass
                                    }
                                    return null
                                }
                                scanApp(appContext.applicationContext, 0)?.let { statusUserInstance.compareAndSet(null, it) }
                            }
                            if (statusUserInstance.get() == null) {
                                for (f in targetCls.declaredFields) {
                                    if (java.lang.reflect.Modifier.isStatic(f.modifiers) && targetCls.isAssignableFrom(f.type)) {
                                        f.isAccessible = true
                                        val v = f.get(null)
                                        if (v != null && statusUserInstance.compareAndSet(null, v)) break
                                    }
                                }
                            }
                            if (statusUserInstance.get() == null) {
                                runCatching {
                                    targetCls.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                                }.getOrNull()?.let { statusUserInstance.compareAndSet(null, it) }
                            }
                            if (statusUserInstance.get() == null) {
                                android.util.Log.i("NexFusion", "WhatsApp ShowLastSeenOnline: statusCls ctors=${targetCls.declaredConstructors.joinToString { c -> c.parameterTypes.joinToString(",") { it.simpleName } }}")
                            }
                        }
                        val waContact = param.args.firstOrNull()
                        val jidObj = waContact?.let { WhatsAppNodeHelper.extractJid(it, classLoader) }
                        val rawJid = WhatsAppNodeHelper.jidRawString(jidObj)
                        if (onChangeStatusLogged.compareAndSet(false, true)) {
                            android.util.Log.i("NexFusion", "WhatsApp ShowLastSeenOnline: first row tv=${tv != null} jid=$rawJid statusInst=${statusUserInstance.get() != null} static=$statusIsStatic presence=${presenceInstance.get() != null} statusCls=${getStatusUser.declaringClass.name}#${getStatusUser.name}")
                        }
                        val isUserChat = rawJid != null &&
                            (rawJid.endsWith("@s.whatsapp.net") || rawJid.endsWith("@lid")) &&
                            !rawJid.startsWith("0@") &&
                            !WhatsAppNodeHelper.isGroupJid(rawJid) &&
                            !WhatsAppNodeHelper.isNewsletterJid(rawJid) &&
                            !WhatsAppNodeHelper.isStatusJid(rawJid)
                        if (!isUserChat || waContact == null) {
                            rowView.setTag(idJidTag, null)
                            pendingRows.remove(rowView)
                            tv?.text = ""
                            tv?.visibility = View.GONE
                            return
                        }

                        rowView.setTag(idJidTag, rawJid)
                        tv?.text = ""
                        tv?.visibility = View.GONE
                        requestAndBindStatus(rowView, tv, waContact, rawJid, 0)
                    }
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: ShowLastSeenOnline failed" } }
    }

    fun ensureUpdatesFilterHooked(patchExecutor: PatchExecutor, appContext: Context, classLoader: ClassLoader) {
        if (!updatesFilterHooked.compareAndSet(false, true)) return
        val res = appContext.resources
        val pkg = appContext.packageName

        // 1. Hide channel recommendation containers via DexKit class match
        runCatching {
            val recClass = with(patchExecutor) { ::wa_channelRecClass.clazz }
            XposedBridge.hookAllConstructors(recClass, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.hideChannels) return
                    val v = param.thisObject as? View ?: return
                    v.visibility = View.GONE
                    v.layoutParams?.let { lp ->
                        lp.width = 0
                        lp.height = 0
                        v.layoutParams = lp
                    }
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: HideChannels class hook skipped" } }

        // 2. Hook updates_list RecyclerView adapter.onBindViewHolder using exact observed 2.26.47.77 IDs
        runCatching {
            val rvClass = XposedHelpers.findClassIfExists("androidx.recyclerview.widget.RecyclerView", classLoader)
            val updatesListId = res.getIdentifier("updates_list", "id", pkg)
            val headerTvId = res.getIdentifier("header_textview", "id", pkg)
            val dirDescId = res.getIdentifier("directory_description", "id", pkg)
            val exploreMoreId = res.getIdentifier("explore_more", "id", pkg)
            val createNewsletterId = res.getIdentifier("create_newsletter", "id", pkg)
            val newsletterIds = listOf(
                "newsletter_list", "newsletter_directory_row", "newsletter_name",
                "newsletter_follow_button", "newsletter_badge", "channel_row_container",
            ).map { res.getIdentifier(it, "id", pkg) }.filter { it != 0 }
            val adIds = listOf(
                "status_ad_container", "sponsored_status_banner", "ads_status_container",
                "promoted_channel_row", "wamo_status_ad", "status_ad_view", "ad_badge", "sponsored_label",
            ).map { res.getIdentifier(it, "id", pkg) }.filter { it != 0 }

            val TAG_ORIG_HEIGHT = 0x4E465548 // 'NFUH'
            val hookedAdapters = java.util.concurrent.ConcurrentHashMap.newKeySet<Class<*>>()

            val adEntryNameCache = java.util.concurrent.ConcurrentHashMap<Int, String>()
            fun containsAdSignal(v: View): Boolean {
                val id = v.id
                if (id != View.NO_ID && id > 0) {
                    val name = adEntryNameCache.getOrPut(id) {
                        runCatching { res.getResourceEntryName(id).lowercase() }.getOrDefault("")
                    }
                    if (name.contains("wamo") || name.contains("status_ad") || name.contains("sponsored") ||
                        name.contains("ad_badge") || name.contains("ad_container") || name.contains("promoted")
                    ) {
                        return true
                    }
                }
                val cd = v.contentDescription?.toString()?.trim()?.lowercase().orEmpty()
                if (cd.contains("sponsored") || cd.contains("promoted") || cd == "ad" || cd.startsWith("ad ") || cd.contains(" ad ")) {
                    return true
                }
                if (v is TextView) {
                    val t = v.text?.toString()?.trim()?.lowercase().orEmpty()
                    if (t.contains("sponsored") || t.contains("promoted") || t == "ad" || t.startsWith("ad ·") || t.startsWith("ad •")) {
                        return true
                    }
                }
                if (v is ViewGroup) {
                    for (i in 0 until v.childCount) {
                        if (containsAdSignal(v.getChildAt(i))) return true
                    }
                }
                return false
            }

            fun collapseRow(row: View, collapse: Boolean) {
                val lp = row.layoutParams
                if (collapse) {
                    if (row.getTag(TAG_ORIG_HEIGHT) == null && lp != null) {
                        row.setTag(TAG_ORIG_HEIGHT, lp.height)
                    }
                    if (row.visibility != View.GONE) row.visibility = View.GONE
                    if (lp != null && lp.height != 0) {
                        lp.height = 0
                        row.layoutParams = lp
                    }
                } else {
                    val origH = row.getTag(TAG_ORIG_HEIGHT) as? Int
                    if (origH != null) {
                        if (row.visibility != View.VISIBLE) row.visibility = View.VISIBLE
                        if (lp != null && lp.height == 0) {
                            lp.height = origH
                            row.layoutParams = lp
                        }
                        row.setTag(TAG_ORIG_HEIGHT, null)
                    }
                }
            }

            fun checkAndCollapseRow(row: View) {
                var hide = false
                if (WhatsAppFeatureFlags.hideChannels) {
                    if ((dirDescId > 0 && row.findViewById<View>(dirDescId) != null) ||
                        (exploreMoreId > 0 && row.findViewById<View>(exploreMoreId) != null) ||
                        (createNewsletterId > 0 && row.findViewById<View>(createNewsletterId) != null) ||
                        newsletterIds.any { row.findViewById<View>(it) != null }
                    ) {
                        hide = true
                    } else if (headerTvId > 0) {
                        val hdr = row.findViewById<TextView>(headerTvId)?.text?.toString()?.trim()?.lowercase()
                        if (hdr == "channels" || hdr == "find channels to follow" || hdr == "频道") {
                            hide = true
                        }
                    }
                    if (!hide) {
                        fun containsExact(v: View, targets: Set<String>): Boolean {
                            if (v is TextView) {
                                val t = v.text?.toString()?.trim()?.lowercase().orEmpty()
                                if (t in targets) return true
                            } else if (v is ViewGroup) {
                                for (i in 0 until v.childCount) {
                                    if (containsExact(v.getChildAt(i), targets)) return true
                                }
                            }
                            return false
                        }
                        if (containsExact(row, setOf("channels", "find channels to follow", "explore more", "create channel", "频道"))) {
                            hide = true
                        }
                    }
                }
                if (!hide && WhatsAppFeatureFlags.hideStatusAds) {
                    if (adIds.any { row.findViewById<View>(it) != null } || containsAdSignal(row)) {
                        hide = true
                    }
                }
                collapseRow(row, hide)
            }

            if (updatesListId > 0) {
                XposedBridge.hookAllMethods(android.view.ViewGroup::class.java, "onViewAdded", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val parent = param.thisObject as? View ?: return
                        if (parent.id != updatesListId) return
                        val row = param.args.getOrNull(0) as? View ?: return
                        checkAndCollapseRow(row)
                        row.post { checkAndCollapseRow(row) }
                    }
                })
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: UpdatesFilter RecyclerView hook failed" } }
    }

    fun ensureStatusNoAutoSkipHooked(patchExecutor: PatchExecutor) {
        if (!statusNoAutoSkipHooked.compareAndSet(false, true)) return
        runCatching {
            XposedBridge.hookMethod(with(patchExecutor) { ::wa_statusPlaybackFinishedMethod.method }, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (WhatsAppFeatureFlags.statusNoAutoSkip) param.result = null
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: StatusNoAutoSkip failed" } }
    }

    fun ensureHidePlayedHooked(patchExecutor: PatchExecutor) {
        if (!hidePlayedHooked.compareAndSet(false, true)) return
        runCatching {
            val cls = with(patchExecutor) { ::wa_sendPlayedJobClass.clazz }
            XposedBridge.hookAllMethods(cls, "onRun", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (WhatsAppFeatureFlags.hidePlayed || WhatsAppPrivacyState.ghostMode) {
                        param.result = null
                    }
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: HidePlayed job failed" } }
        runCatching {
            val m = with(patchExecutor) { ::wa_senderPlayedBusinessMethod.method }
            XposedBridge.hookMethod(m, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (WhatsAppFeatureFlags.hidePlayed || WhatsAppPrivacyState.ghostMode) {
                        param.result = null
                    }
                }
            })
        }.onFailure { PatcherLog.error(it) { "WhatsApp: HidePlayed business hook failed" } }
    }

    fun ensureHideStatusAdsHooked(patchExecutor: PatchExecutor, classLoader: ClassLoader) {
        if (!hideStatusAdsHooked.compareAndSet(false, true)) return
        runCatching {
            val adVerifyMethod = patchExecutor.dexkit.getMethodDirectOrNull("wa_ad_verify_method") {
                findMethod {
                    matcher {
                        usingStrings(listOf("is_wfal_paused"), StringMatchType.Contains)
                        paramCount(1)
                    }
                }.first()
            }?.getMethodInstance(classLoader)
            if (adVerifyMethod != null) {
                XposedBridge.hookMethod(adVerifyMethod, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppFeatureFlags.hideStatusAds) return
                        val enumParam = param.args.firstOrNull() as? Enum<*> ?: return
                        if (enumParam.name == "WAMO") {
                            val retClass = (param.method as? java.lang.reflect.Method)?.returnType
                            if (retClass != null && Enum::class.java.isAssignableFrom(retClass)) {
                                @Suppress("UNCHECKED_CAST")
                                param.result = java.lang.Enum.valueOf(retClass as Class<out Enum<*>>, "PAUSED")
                            }
                        }
                    }
                })
            }
        }.onFailure { PatcherLog.info(it) { "WhatsApp: HideStatusAds verify hook skipped" } }
    }

    private fun applyStatusTextUi(status: String?, tv: TextView?, onlineLabel: String) {
        if (tv == null) return
        val isOnline = !TextUtils.isEmpty(status) && status!!.trim().equals(onlineLabel, ignoreCase = true)
        if (!TextUtils.isEmpty(status)) {
            tv.visibility = View.VISIBLE
            tv.text = status
            tv.setTextColor(if (isOnline) Color.parseColor("#25D366") else 0xFFCAC100.toInt())
        } else {
            tv.text = ""
            tv.visibility = View.GONE
        }
    }
}

val WaNexFusionSettings = patch(
    name = "NexFusion settings",
    description = "Open the 3-dots menu inside WhatsApp and tap NexFusion to toggle all privacy, chat, media, status, call, theme, and automation features.",
    use = true,
) {
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
    WhatsAppThemeHooks.ensureHooked(this, appContext)

    WhatsAppExtraPrivacyFlags.dndMode = WhatsAppPrefs.getBool(appContext, "dnd_mode", false)
    WhatsAppExtraPrivacyFlags.alwaysOnline = WhatsAppPrefs.getBool(appContext, "always_online", false)
    WhatsAppExtraPrivacyFlags.screenshotBypass = WhatsAppPrefs.getBool(appContext, "screenshot_bypass", false)
    WhatsAppExtraPrivacyFlags.hideArchived = WhatsAppPrefs.getBool(appContext, "hide_archived", false)
    WhatsAppExtraPrivacyFlags.lockedChatsPrivacy = WhatsAppPrefs.getBool(appContext, "locked_chats_privacy", false)
    WhatsAppExtraPrivacyFlags.presenceIndicators = WhatsAppPrefs.getBool(appContext, "presence_indicators", false)

    WhatsAppExtraChatFlags.jumpFirstMessage = WhatsAppPrefs.getBool(appContext, "jump_first_message", false)
    WhatsAppExtraChatFlags.stickerConfirm = WhatsAppPrefs.getBool(appContext, "sticker_confirm", false)
    WhatsAppExtraChatFlags.preserveDeleteForMe = WhatsAppPrefs.getBool(appContext, "preserve_delete_for_me", false)
    WhatsAppExtraChatFlags.disableProximity = WhatsAppPrefs.getBool(appContext, "disable_proximity", false)
    WhatsAppExtraChatFlags.voiceNoteTranscript = WhatsAppPrefs.getBool(appContext, "voice_note_transcript", false)
    WhatsAppExtraChatFlags.abPropsOverride = WhatsAppPrefs.getBool(appContext, "ab_props_override", false)
    WhatsAppAbPropsStore.syncFromPrefs(appContext)
    WhatsAppExtraChatFlags.parallelDownloads = WhatsAppPrefs.getBool(appContext, "parallel_downloads", false)

    WhatsAppExtraStatusCallsFlags.copyStatusText = WhatsAppPrefs.getBool(appContext, "copy_status_text", false)
    WhatsAppExtraStatusCallsFlags.textStatusComposer = WhatsAppPrefs.getBool(appContext, "text_status_composer", false)
    WhatsAppExtraStatusCallsFlags.callRecording = WhatsAppPrefs.getBool(appContext, "call_recording", false)
    WhatsAppExtraStatusCallsFlags.callPrivacyAdvanced = WhatsAppPrefs.getBool(appContext, "call_privacy_advanced", false)

    WhatsAppExtraUiFlags.hideHomeTabs = WhatsAppPrefs.getBool(appContext, "hide_home_tabs", false)
    WhatsAppExtraUiFlags.customDpiTime = WhatsAppPrefs.getBool(appContext, "custom_dpi_time", false)
    WhatsAppExtraUiFlags.customDpiScale = WhatsAppPrefs.getString(appContext, "custom_dpi_scale", WhatsAppExtraUiFlags.customDpiScale)
    WhatsAppExtraUiFlags.hideMetaAi = WhatsAppPrefs.getBool(appContext, "hide_meta_ai", false)
    WhatsAppExtraUiFlags.autoMuteUnknown = WhatsAppPrefs.getBool(appContext, "auto_mute_unknown", false)
    WhatsAppExtraUiFlags.autoMuteTarget = WhatsAppPrefs.getString(appContext, "auto_mute_target", WhatsAppExtraUiFlags.autoMuteTarget)
    WhatsAppExtraUiFlags.batchExportMedia = WhatsAppPrefs.getBool(appContext, "batch_export_media", false)
    WhatsAppExtraUiFlags.quickAutoReply = WhatsAppPrefs.getBool(appContext, "quick_auto_reply", false)
    WhatsAppExtraUiFlags.autoReplyKeyword = WhatsAppPrefs.getString(appContext, "auto_reply_keyword", WhatsAppExtraUiFlags.autoReplyKeyword)
    WhatsAppExtraUiFlags.autoReplyText = WhatsAppPrefs.getString(appContext, "auto_reply_text", WhatsAppExtraUiFlags.autoReplyText)
    WhatsAppExtraUiFlags.autoReplyMode = WhatsAppPrefs.getString(appContext, "auto_reply_mode", WhatsAppExtraUiFlags.autoReplyMode)
    WhatsAppExtraUiFlags.autoReplyCooldownSec = WhatsAppPrefs.getString(appContext, "auto_reply_cooldown_sec", "120").toIntOrNull() ?: 120
    WhatsAppExtraUiFlags.messageScheduler = WhatsAppPrefs.getBool(appContext, "message_scheduler", false)
    WhatsAppExtraUiFlags.inAppPdfPreview = WhatsAppPrefs.getBool(appContext, "in_app_pdf_preview", true)

    WhatsAppPrivacyExtraHooks.ensureDnd(this, classLoader, appContext)
    WhatsAppPrivacyExtraHooks.ensureAlwaysOnline(this, classLoader)
    WhatsAppPrivacyExtraHooks.ensureScreenshotBypass()
    WhatsAppPrivacyExtraHooks.ensureHideArchived(this, classLoader)
    WhatsAppPrivacyExtraHooks.ensureLockedChatsPrivacy()
    WhatsAppPrivacyExtraHooks.ensurePresenceIndicators(this, classLoader, appContext)

    WhatsAppChatExtraHooks.ensureJumpFirstMessage(classLoader)
    WhatsAppChatExtraHooks.ensureStickerConfirm(appContext)
    WhatsAppChatExtraHooks.ensurePreserveDeleteForMe(this, classLoader, appContext)
    WhatsAppChatExtraHooks.ensureDisableProximity(classLoader)
    WhatsAppChatExtraHooks.ensureAbPropsAndTranscription(this, classLoader)
    WhatsAppChatExtraHooks.ensureParallelDownloads()

    WhatsAppStatusCallsHooks.ensureCopyStatusText()
    WhatsAppStatusCallsHooks.ensureTextStatusComposer(classLoader)
    WhatsAppStatusCallsHooks.ensureCallRecording(classLoader)
    WhatsAppStatusCallsHooks.ensureCallPrivacyAdvanced(classLoader)

    WhatsAppUiExtraHooks.ensureUiViewHooks(this, classLoader)
    WhatsAppUiExtraHooks.ensureHomeMenuHooks(classLoader)
    WhatsAppUiExtraHooks.ensureNotificationHooks(appContext)
    WhatsAppUiExtraHooks.ensureCustomDpi()
    WhatsAppScheduler.ensureHooked(appContext)
}

val WaAntiBanSpoofer = patch(
    name = "Anti-ban & bootloader spoofer",
    description = "Hides root, ADB, custom ROM, emulator, and unlocked bootloader properties from WhatsApp.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "anti_ban_spoofer")
    WhatsAppFeatureFlags.antiBanSpoofer = WhatsAppPrefs.getBool(appContext, "anti_ban_spoofer", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaGhostMode = patch(
    name = "Ghost mode",
    description = "Hides typing/recording indicators, read receipts, and status views without freezing last seen.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "ghost_mode")
    WhatsAppPrivacyState.ghostMode = WhatsAppPrefs.getBool(appContext, "ghost_mode", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaFreezeLastSeen = patch(
    name = "Freeze last seen",
    description = "Prevents WhatsApp from updating your online and last seen status.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "freeze_last_seen")
    WhatsAppPrivacyState.freezeLastSeen = WhatsAppPrefs.getBool(appContext, "freeze_last_seen", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaHideTypingAndRecording = patch(
    name = "Hide typing and recording",
    description = "Hides typing and voice note recording indicators from other users.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_typing")
    WhatsAppPrivacyState.hideTyping = WhatsAppPrefs.getBool(appContext, "hide_typing", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaHideReadReceipts = patch(
    name = "Hide read receipts",
    description = "Read messages without sending blue ticks.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_read")
    WhatsAppPrivacyState.hideRead = WhatsAppPrefs.getBool(appContext, "hide_read", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaHideStatusView = patch(
    name = "Hide status view",
    description = "View statuses silently without appearing in the viewer list.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_status_view")
    WhatsAppPrivacyState.hideStatusView = WhatsAppPrefs.getBool(appContext, "hide_status_view", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaHideDelivered = patch(
    name = "Hide delivered ticks",
    description = "Suppresses outgoing delivery receipts (double grey ticks).",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_delivered")
    WhatsAppPrivacyState.hideDelivered = WhatsAppPrefs.getBool(appContext, "hide_delivered", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaDisableViewOnce = patch(
    name = "Disable view once",
    description = "Allows opening view-once photos, videos, and voice notes without marking them as opened.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "disable_view_once")
    WhatsAppFeatureFlags.disableViewOnce = WhatsAppPrefs.getBool(appContext, "disable_view_once", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaDownloadViewOnce = patch(
    name = "Download view once",
    description = "Adds a Download option in the 3-dots menu when viewing view-once photos, videos, and media.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "download_view_once")
    WhatsAppFeatureFlags.downloadViewOnce = WhatsAppPrefs.getBool(appContext, "download_view_once", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaDownloadStatus = patch(
    name = "Download status",
    description = "Adds a Download option in the status 3-dots menu to save photo and video statuses.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "download_status")
    WhatsAppFeatureFlags.downloadStatus = WhatsAppPrefs.getBool(appContext, "download_status", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaDownloadProfile = patch(
    name = "Download profile photo",
    description = "Adds a Download option in the 3-dots menu when viewing contact or group profile pictures.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "download_profile")
    WhatsAppFeatureFlags.downloadProfile = WhatsAppPrefs.getBool(appContext, "download_profile", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaMediaPreview = patch(
    name = "Media preview",
    description = "Allows previewing un-downloaded media messages from the message selection menu without marking them seen.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "media_preview")
    WhatsAppFeatureFlags.mediaPreview = WhatsAppPrefs.getBool(appContext, "media_preview", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaTranslateMessages = patch(
    name = "Translate chat & messages",
    description = "Adds Translate Chat in the conversation 3-dots menu and Translate in the message selection menu.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "translate_messages")
    WhatsAppFeatureFlags.translateMessages = WhatsAppPrefs.getBool(appContext, "translate_messages", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaAntiRevoke = patch(
    name = "Anti-revoke messages",
    description = "Prevents incoming 'Delete for everyone' revocations from removing messages.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "anti_revoke")
    WhatsAppFeatureFlags.antiRevoke = WhatsAppPrefs.getBool(appContext, "anti_revoke", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaAntiRevokeStatus = patch(
    name = "Anti-revoke statuses",
    description = "Prevents senders from deleting posted statuses for you.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "anti_revoke_status")
    WhatsAppFeatureFlags.antiRevokeStatus = WhatsAppPrefs.getBool(appContext, "anti_revoke_status", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaShowEditMessage = patch(
    name = "Show edited message history",
    description = "Saves previous versions of edited messages so you can view edit history from the selection menu.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "show_edit_history")
    WhatsAppFeatureFlags.showEditHistory = WhatsAppPrefs.getBool(appContext, "show_edit_history", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaAntiDisappearing = patch(
    name = "Anti-disappearing messages",
    description = "Preserves disappearing messages by extending their expiration timestamp.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "anti_disappearing")
    WhatsAppFeatureFlags.antiDisappearing = WhatsAppPrefs.getBool(appContext, "anti_disappearing", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaDeleteAnyTime = patch(
    name = "Delete for everyone anytime",
    description = "Removes the time limit for deleting sent messages for everyone.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "delete_anytime")
    WhatsAppFeatureFlags.deleteAnytime = WhatsAppPrefs.getBool(appContext, "delete_anytime", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
    runCatching {
        val inDeleteCheck = ThreadLocal.withInitial { false }
        XposedBridge.hookMethod(::wa_chatLimitDelete2Method.method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) { inDeleteCheck.set(true) }
            override fun afterHookedMethod(param: MethodHookParam) { inDeleteCheck.set(false) }
        })
        XposedBridge.hookMethod(::wa_chatLimitDeleteMethod.method, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (WhatsAppFeatureFlags.deleteAnytime && inDeleteCheck.get() == true) param.result = 0L
            }
        })
    }.onFailure { PatcherLog.error(it) { "WhatsApp: DeleteAnyTime failed" } }
}

val WaHideForwardTag = patch(
    name = "Hide forwarded tag",
    description = "Removes the 'Forwarded' label from outgoing forwarded messages.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_forward_tag")
    WhatsAppFeatureFlags.hideForwardTag = WhatsAppPrefs.getBool(appContext, "hide_forward_tag", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
    runCatching {
        XposedBridge.hookMethod(::wa_forwardTagMethod.method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!WhatsAppFeatureFlags.hideForwardTag) return
                val arg = param.args.getOrNull(0) ?: return
                when (arg) {
                    is Long -> param.args[0] = arg and 1L.inv()
                    is Int -> param.args[0] = arg and 1.inv()
                }
            }
        })
    }.onFailure { PatcherLog.error(it) { "WhatsApp: HideForwardTag failed" } }
}

val WaRemoveForwardLimit = patch(
    name = "Remove forward limit",
    description = "Bypasses the 5-chat limit when forwarding messages.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "remove_forward_limit")
    WhatsAppFeatureFlags.removeForwardLimit = WhatsAppPrefs.getBool(appContext, "remove_forward_limit", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
    runCatching {
        val cls = ::wa_multiSelectionLimitInfoClass.clazz
        XposedBridge.hookAllConstructors(cls, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!WhatsAppFeatureFlags.removeForwardLimit) return
                val obj = param.thisObject ?: return
                for (f in cls.declaredFields) {
                    if (f.type == Int::class.javaPrimitiveType) {
                        f.isAccessible = true
                        val current = runCatching { f.getInt(obj) }.getOrDefault(0)
                        if (current in 1..20) runCatching { f.setInt(obj, 999) }
                    }
                }
            }
        })
    }.onFailure { PatcherLog.error(it) { "WhatsApp: RemoveForwardLimit failed" } }
}

val WaUnlimitedPinnedChats = patch(
    name = "Unlimited pinned chats",
    description = "Removes the 3-chat pinned conversation limit.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "unlimited_pinned_chats")
    WhatsAppFeatureFlags.unlimitedPinnedChats = WhatsAppPrefs.getBool(appContext, "unlimited_pinned_chats", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
    runCatching {
        XposedBridge.hookMethod(::wa_pinnedInChatMethod.method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (WhatsAppFeatureFlags.unlimitedPinnedChats) param.result = 999
            }
        })
        XposedBridge.hookMethod(::wa_setPinnedLimitMethod.method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (WhatsAppFeatureFlags.unlimitedPinnedChats &&
                    Throwable().stackTrace.any { it.className.contains("SyncResponseHandler") }
                ) {
                    param.result = null
                }
            }
        })
    }.onFailure { PatcherLog.error(it) { "WhatsApp: UnlimitedPinnedChats failed" } }
}

val WaHdMediaQuality = patch(
    name = "HD media quality",
    description = "Enables high-resolution image and video uploads with higher bitrate and size limits.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hd_media_quality")
    WhatsAppFeatureFlags.hdMediaQuality = WhatsAppPrefs.getBool(appContext, "hd_media_quality", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
    runCatching {
        val cls = ::wa_processVideoQualityClass.clazz
        XposedBridge.hookAllConstructors(cls, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                if (!WhatsAppFeatureFlags.hdMediaQuality) return
                val obj = param.thisObject ?: return
                for (f in cls.declaredFields) {
                    f.isAccessible = true
                    if (f.type == Int::class.javaPrimitiveType) {
                        val v = runCatching { f.getInt(obj) }.getOrDefault(0)
                        when {
                            v in 10..100 -> runCatching { f.setInt(obj, 120) }
                            v in 400..1600 -> runCatching { f.setInt(obj, 1920) }
                            v in 1_000_000..9_000_000 -> runCatching { f.setInt(obj, 10_000_000) }
                        }
                    }
                }
            }
        })
    }.onFailure { PatcherLog.error(it) { "WhatsApp: HdMediaQuality failed" } }
}

val WaBlockCalls = patch(
    name = "Block incoming calls",
    description = "Blocks incoming WhatsApp voice and video calls automatically.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "block_calls")
    WhatsAppFeatureFlags.blockCalls = WhatsAppPrefs.getBool(appContext, "block_calls", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
    runCatching {
        XposedBridge.hookMethod(::wa_callReceivedMethod.method, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (WhatsAppFeatureFlags.blockCalls) param.result = null
            }
        })
    }.onFailure { PatcherLog.error(it) { "WhatsApp: BlockCalls failed" } }
}

val WaShowLastSeenOnline = patch(
    name = "Show last seen and online",
    description = "Displays each contact's last seen timestamp and online indicator on the conversation list.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "show_last_seen_online")
    WhatsAppFeatureFlags.showLastSeenOnline = WhatsAppPrefs.getBool(appContext, "show_last_seen_online", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaSpoofPlayStore = patch(
    name = "Spoof Play Store installer",
    description = "Reports Google Play Store (com.android.vending) as WhatsApp's installer source for sideloaded installs. Use at your own risk — may lead to an account ban.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "spoof_play_store")
    WhatsAppFeatureFlags.spoofPlayStore = WhatsAppPrefs.getBool(appContext, "spoof_play_store", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaHideChannels = patch(
    name = "Hide channels",
    description = "Hides channel recommendations and channel sections in the Updates tab.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_channels")
    WhatsAppFeatureFlags.hideChannels = WhatsAppPrefs.getBool(appContext, "hide_channels", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaStatusNoAutoSkip = patch(
    name = "Keep status on screen",
    description = "Prevents statuses from auto-advancing until you tap or swipe.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "status_no_auto_skip")
    WhatsAppFeatureFlags.statusNoAutoSkip = WhatsAppPrefs.getBool(appContext, "status_no_auto_skip", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaNoShowMore = patch(
    name = "Expand long messages",
    description = "Automatically expands truncated messages without needing to tap Read more.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "no_show_more")
    WhatsAppFeatureFlags.noShowMore = WhatsAppPrefs.getBool(appContext, "no_show_more", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaHidePlayedReceipts = patch(
    name = "Hide played receipts",
    description = "Listen to voice notes and media without sending blue microphone played receipts.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_played")
    WhatsAppFeatureFlags.hidePlayed = WhatsAppPrefs.getBool(appContext, "hide_played", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaBlueOnReply = patch(
    name = "Blue ticks on reply",
    description = "Hides read receipts until you reply to the chat.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "blue_on_reply")
    WhatsAppPrivacyState.blueOnReply = WhatsAppPrefs.getBool(appContext, "blue_on_reply", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

private val AUDIO_STICKER_PROP_IDS = intArrayOf(36628, 36629, 40190, 44446, 43169, 39082)

internal fun syncAudioToStickerProps(patchExecutor: PatchExecutor?) {
    if (WhatsAppFeatureFlags.audioToSticker) {
        patchExecutor?.let { WhatsAppProps.ensureHooked(it) }
        AUDIO_STICKER_PROP_IDS.forEach { WhatsAppProps.booleanOverrides[it] = true }
    } else {
        AUDIO_STICKER_PROP_IDS.forEach { WhatsAppProps.booleanOverrides.remove(it) }
    }
}

val WaAudioToSticker = patch(
    name = "Add audio to sticker",
    description = "Enables WhatsApp's hidden feature to add audio and sound to stickers.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "audio_to_sticker")
    WhatsAppFeatureFlags.audioToSticker = WhatsAppPrefs.getBool(appContext, "audio_to_sticker", true)
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
}

val WaThemeCustomization = patch(
    name = "Theme customization",
    description = "Customize WhatsApp accent colors and incoming/outgoing chat bubble colors via NexFusion settings.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, WhatsAppThemeState.KEY_ENABLED)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppThemeHooks.ensureHooked(this, appContext)
}

internal object WhatsAppExtraPrivacyFlags {
    @Volatile var dndMode = false
    @Volatile var alwaysOnline = false
    @Volatile var screenshotBypass = false
    @Volatile var hideArchived = false
    @Volatile var lockedChatsPrivacy = false
    @Volatile var presenceIndicators = false
}

private object WhatsAppPrivacyExtraHooks {
    private val dndInstalled = AtomicBoolean(false)
    private val alwaysOnlineInstalled = AtomicBoolean(false)
    private val screenshotInstalled = AtomicBoolean(false)
    private val hideArchivedInstalled = AtomicBoolean(false)
    private val lockedChatsInstalled = AtomicBoolean(false)
    private val presenceInstalled = AtomicBoolean(false)

    fun ensureDnd(patcher: io.github.a092devs.nexfusion.PatchExecutor, classLoader: ClassLoader, context: Context) {
        if (!dndInstalled.compareAndSet(false, true)) return
        runCatching {
            val dndMethod = patcher.dexkit.getMethodDirectOrNull("wa_extra_dnd_start") {
                findMethod {
                    matcher {
                        usingStrings(listOf("MessageHandler/start"), StringMatchType.Contains)
                    }
                }.first()
            }?.getMethodInstance(classLoader)
            if (dndMethod != null) {
                XposedBridge.hookMethod(dndMethod, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (WhatsAppExtraPrivacyFlags.dndMode) {
                            param.result = null
                        }
                    }
                })
                PatcherLog.info { "NexFusion WA: DND mode hooked (${dndMethod.declaringClass.simpleName}.${dndMethod.name})" }
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: DND hook failed" } }
    }

    fun ensureAlwaysOnline(patcher: io.github.a092devs.nexfusion.PatchExecutor, classLoader: ClassLoader) {
        if (!alwaysOnlineInstalled.compareAndSet(false, true)) return
        runCatching {
            val method = patcher.dexkit.getMethodDirectOrNull("wa_extra_always_online") {
                findMethod {
                    matcher {
                        usingStrings(listOf("presencestatemanager/startTransitionToUnavailable/new-state"), StringMatchType.Contains)
                    }
                }.first()
            }?.getMethodInstance(classLoader)
            if (method != null) {
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (WhatsAppExtraPrivacyFlags.alwaysOnline) {
                            param.result = null
                        }
                    }
                })
                PatcherLog.info { "NexFusion WA: AlwaysOnline hooked" }
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: AlwaysOnline hook failed" } }
    }

    fun ensureScreenshotBypass() {
        if (!screenshotInstalled.compareAndSet(false, true)) return
        runCatching {
            val flagSecure = WindowManager.LayoutParams.FLAG_SECURE
            XposedBridge.hookAllMethods(Window::class.java, "addFlags", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraPrivacyFlags.screenshotBypass) return
                    val flags = param.args.firstOrNull() as? Int ?: return
                    param.args[0] = flags and flagSecure.inv()
                }
            })
            XposedBridge.hookAllMethods(Window::class.java, "setFlags", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraPrivacyFlags.screenshotBypass) return
                    val flags = param.args.getOrNull(0) as? Int ?: return
                    val mask = param.args.getOrNull(1) as? Int ?: return
                    if ((mask and flagSecure) != 0) {
                        param.args[0] = flags and flagSecure.inv()
                    }
                }
            })
            XposedBridge.hookAllMethods(SurfaceView::class.java, "setSecure", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (WhatsAppExtraPrivacyFlags.screenshotBypass && param.args.firstOrNull() == true) {
                        param.args[0] = false
                    }
                }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraPrivacyFlags.screenshotBypass) return
                    val act = param.thisObject as? Activity ?: return
                    act.window?.clearFlags(flagSecure)
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: ScreenshotBypass hook failed" } }
    }

    fun ensureHideArchived(patcher: io.github.a092devs.nexfusion.PatchExecutor, classLoader: ClassLoader) {
        if (!hideArchivedInstalled.compareAndSet(false, true)) return
        runCatching {
            val archiveClass = patcher.dexkit.getClassDirectOrNull("wa_extra_archive_view_str") {
                findClass {
                    matcher {
                        usingStrings(listOf("archive/set-content-indicator-to-empty"), StringMatchType.Contains)
                    }
                }.first()
            }?.getInstance(classLoader)
                ?: patcher.dexkit.getClassDirectOrNull("wa_extra_archive_view_cls") {
                    findClass {
                        matcher {
                            className("ArchivePreviewView", StringMatchType.Contains)
                        }
                    }.first()
                }?.getInstance(classLoader)

            if (archiveClass != null) {
                XposedBridge.hookAllMethods(archiveClass, "onAttachedToWindow", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppExtraPrivacyFlags.hideArchived) return
                        val v = param.thisObject as? View ?: return
                        v.visibility = View.GONE
                        v.layoutParams = v.layoutParams?.apply { height = 0 }
                    }
                })
                XposedBridge.hookAllMethods(archiveClass, "setVisibility", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (WhatsAppExtraPrivacyFlags.hideArchived) {
                            param.args[0] = View.GONE
                        }
                    }
                })
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: HideArchived hook failed" } }
    }

    fun ensureLockedChatsPrivacy() {
        if (!lockedChatsInstalled.compareAndSet(false, true)) return
        runCatching {
            fun isRemovableMetaAiView(v: View, resName: String): Boolean {
                val cd = v.contentDescription?.toString()?.lowercase(java.util.Locale.ROOT).orEmpty()
                if (v is android.widget.EditText ||
                    resName.contains("search", ignoreCase = true) ||
                    cd.contains("or search") ||
                    v.javaClass.simpleName.contains("Search", ignoreCase = true)
                ) {
                    return false
                }
                return resName == "fab_second" || resName == "meta_ai_fab" || resName == "meta_ai_button" ||
                    resName == "meta_ai_entry_point" || resName == "ai_fab" || resName == "bonsai_fab" ||
                    resName.contains("meta_ai", ignoreCase = true) ||
                    resName.contains("bonsai", ignoreCase = true) ||
                    (cd.contains("meta ai") && !cd.contains("search"))
            }

            XposedBridge.hookAllMethods(View::class.java, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraPrivacyFlags.lockedChatsPrivacy) return
                    val v = param.thisObject as? View ?: return
                    val id = v.id
                    if (id == View.NO_ID) return
                    val name = runCatching { v.resources.getResourceEntryName(id) }.getOrNull() ?: return
                    if (name == "locked_chats_row" || name == "locked_chats_entry_point") {
                        v.visibility = View.GONE
                        v.layoutParams = v.layoutParams?.apply { height = 0 }
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: LockedChatsPrivacy hook failed" } }
    }

    fun ensurePresenceIndicators(patcher: io.github.a092devs.nexfusion.PatchExecutor, classLoader: ClassLoader, context: Context) {
        if (!presenceInstalled.compareAndSet(false, true)) return
        runCatching {
            val method = patcher.dexkit.getMethodDirectOrNull("wa_extra_presence_recv") {
                findMethod {
                    matcher {
                        usingStrings(listOf("presencestatemanager/onPresenceReceived"), StringMatchType.Contains)
                    }
                }.firstOrNull() ?: findMethod {
                    matcher {
                        usingStrings(listOf("presencestatemanager/setAvailable/new-state"), StringMatchType.Contains)
                    }
                }.first()
            }?.getMethodInstance(classLoader)
            if (method != null) {
                val mainHandler = Handler(Looper.getMainLooper())
                val lastToastMs = AtomicLong(0L)
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppExtraPrivacyFlags.presenceIndicators) return
                        val now = System.currentTimeMillis()
                        if (now - lastToastMs.get() < 15_000L) return
                        lastToastMs.set(now)
                        val jid = param.args.firstOrNull()?.toString()?.substringBefore("@") ?: return
                        if (jid.isNotBlank()) {
                            mainHandler.post {
                                Toast.makeText(context, "$jid is active", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                })
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: PresenceIndicators hook failed" } }
    }
}

val WaDndMode = patch(
    name = "DND mode",
    description = "Block WhatsApp message traffic inside the app without turning off device internet.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "dnd_mode")
    WhatsAppExtraPrivacyFlags.dndMode = WhatsAppPrefs.getBool(appContext, "dnd_mode", false)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppPrivacyExtraHooks.ensureDnd(this, classLoader, appContext)
}

val WaAlwaysOnline = patch(
    name = "Always online",
    description = "Keep your WhatsApp presence online even when the app is in the background.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "always_online")
    WhatsAppExtraPrivacyFlags.alwaysOnline = WhatsAppPrefs.getBool(appContext, "always_online", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppPrivacyExtraHooks.ensureAlwaysOnline(this, classLoader)
}

val WaScreenshotBypass = patch(
    name = "Bypass screenshot restriction",
    description = "Allow taking screenshots and screen recordings in view-once media, profiles, and locked chats.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "screenshot_bypass")
    WhatsAppExtraPrivacyFlags.screenshotBypass = WhatsAppPrefs.getBool(appContext, "screenshot_bypass", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppPrivacyExtraHooks.ensureScreenshotBypass()
}

val WaHideArchivedChats = patch(
    name = "Hide archived chats",
    description = "Hide the Archived chats row from the main chat list.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_archived")
    WhatsAppExtraPrivacyFlags.hideArchived = WhatsAppPrefs.getBool(appContext, "hide_archived", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppPrivacyExtraHooks.ensureHideArchived(this, classLoader)
}

val WaLockedChatsPrivacy = patch(
    name = "Hide locked chats entry",
    description = "Hide the Locked Chats entry point from the chat list for extra privacy.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "locked_chats_privacy")
    WhatsAppExtraPrivacyFlags.lockedChatsPrivacy = WhatsAppPrefs.getBool(appContext, "locked_chats_privacy", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppPrivacyExtraHooks.ensureLockedChatsPrivacy()
}

val WaPresenceIndicators = patch(
    name = "Presence alerts",
    description = "Show subtle toast notifications when a contact becomes active.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "presence_indicators")
    WhatsAppExtraPrivacyFlags.presenceIndicators = WhatsAppPrefs.getBool(appContext, "presence_indicators", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppPrivacyExtraHooks.ensurePresenceIndicators(this, classLoader, appContext)
}

internal object WhatsAppAbPropsStore {
    private const val PREF_KEY = "ui_custom_ab_props"
    val overrides = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()
    val recentObserved = java.util.concurrent.ConcurrentHashMap<Int, Boolean>()

    fun syncFromPrefs(context: Context) {
        val raw = WhatsAppPrefs.init(context).getString(PREF_KEY, "") ?: ""
        overrides.clear()
        for (part in raw.split(',')) {
            val trimmed = part.trim()
            if (trimmed.isEmpty()) continue
            val eq = trimmed.indexOf('=')
            if (eq <= 0) continue
            val id = trimmed.substring(0, eq).toIntOrNull() ?: continue
            val value = trimmed.substring(eq + 1).toBooleanStrictOrNull() ?: continue
            overrides[id] = value
        }
    }

    fun save(context: Context) {
        val encoded = overrides.entries
            .sortedBy { it.key }
            .joinToString(",") { "${it.key}=${it.value}" }
        WhatsAppPrefs.init(context).edit().putString(PREF_KEY, encoded).apply()
    }
}

internal object WhatsAppExtraChatFlags {
    @Volatile var jumpFirstMessage = false
    @Volatile var stickerConfirm = false
    @Volatile var preserveDeleteForMe = false
    @Volatile var disableProximity = false
    @Volatile var voiceNoteTranscript = false
    @Volatile var parallelDownloads = false
    @Volatile var abPropsOverride = false
}

private object WhatsAppChatExtraHooks {
    private val jumpFirstInstalled = AtomicBoolean(false)
    private val stickerConfirmInstalled = AtomicBoolean(false)
    private val preserveDeleteInstalled = AtomicBoolean(false)
    private val proximityInstalled = AtomicBoolean(false)
    private val abPropsInstalled = AtomicBoolean(false)
    private val parallelDlInstalled = AtomicBoolean(false)

    private const val TAG_STICKER_HOOKED = 0x7F902001

    fun ensureJumpFirstMessage(classLoader: ClassLoader) {
        if (!jumpFirstInstalled.compareAndSet(false, true)) return
        runCatching {
            val convClasses = listOfNotNull(
                XposedHelpers.findClassIfExists("com.whatsapp.Conversation", classLoader),
                XposedHelpers.findClassIfExists("com.whatsapp.conversation.Conversation", classLoader),
            ).distinct()
            for (cls in convClasses) {
                XposedBridge.hookAllMethods(cls, "onCreateOptionsMenu", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppExtraChatFlags.jumpFirstMessage) return
                        val activity = param.thisObject as? Activity ?: return
                        val menu = param.args.firstOrNull() as? Menu ?: return
                        if (menu.findItem(0x7F901003) != null) return
                        val item = menu.add(0, 0x7F901003, 9997, "Jump to first message")
                        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                        item.setOnMenuItemClickListener {
                            val listView = findFirstListView(activity.window?.decorView)
                            if (listView != null) {
                                listView.setSelection(0)
                            } else {
                                Toast.makeText(activity, "Scroll list not found", Toast.LENGTH_SHORT).show()
                            }
                            true
                        }
                    }
                })
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: JumpFirstMessage hook failed" } }
    }

    private fun findFirstListView(root: View?): AbsListView? {
        if (root == null) return null
        if (root is AbsListView) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findFirstListView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    fun ensureStickerConfirm(context: Context) {
        if (!stickerConfirmInstalled.compareAndSet(false, true)) return
        runCatching {
            val stickerContainerId = context.resources.getIdentifier("stickerContainer", "id", context.packageName)
            val stickerItemId = context.resources.getIdentifier("sticker_item", "id", context.packageName)

            fun isRemovableMetaAiView(v: View, resName: String): Boolean {
                val cd = v.contentDescription?.toString()?.lowercase(java.util.Locale.ROOT).orEmpty()
                if (v is android.widget.EditText ||
                    resName.contains("search", ignoreCase = true) ||
                    cd.contains("or search") ||
                    v.javaClass.simpleName.contains("Search", ignoreCase = true)
                ) {
                    return false
                }
                return resName == "fab_second" || resName == "meta_ai_fab" || resName == "meta_ai_button" ||
                    resName == "meta_ai_entry_point" || resName == "ai_fab" || resName == "bonsai_fab" ||
                    resName.contains("meta_ai", ignoreCase = true) ||
                    resName.contains("bonsai", ignoreCase = true) ||
                    (cd.contains("meta ai") && !cd.contains("search"))
            }

            XposedBridge.hookAllMethods(View::class.java, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraChatFlags.stickerConfirm) return
                    val view = param.thisObject as? View ?: return
                    val id = view.id
                    if (id == View.NO_ID) return
                    if (id != stickerContainerId && id != stickerItemId) return
                    if (view.getTag(TAG_STICKER_HOOKED) != null) return
                    view.setTag(TAG_STICKER_HOOKED, true)

                    val listenerInfo = runCatching {
                        val m = View::class.java.getDeclaredMethod("getListenerInfo").apply { isAccessible = true }
                        m.invoke(view)
                    }.getOrNull() ?: return
                    val originalListener = runCatching {
                        val f = listenerInfo.javaClass.getDeclaredField("mOnClickListener").apply { isAccessible = true }
                        f.get(listenerInfo) as? View.OnClickListener
                    }.getOrNull() ?: return

                    view.setOnClickListener { clickedView ->
                        if (!WhatsAppExtraChatFlags.stickerConfirm) {
                            originalListener.onClick(clickedView)
                            return@setOnClickListener
                        }
                        AlertDialog.Builder(clickedView.context)
                            .setTitle("Send Sticker?")
                            .setMessage("Do you want to send this sticker to the chat?")
                            .setPositiveButton("Send") { _, _ -> originalListener.onClick(clickedView) }
                            .setNegativeButton("Cancel", null)
                            .show()
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: StickerConfirm hook failed" } }
    }

    fun ensurePreserveDeleteForMe(patcher: io.github.a092devs.nexfusion.PatchExecutor, classLoader: ClassLoader, context: Context) {
        if (!preserveDeleteInstalled.compareAndSet(false, true)) return
        runCatching {
            val method = patcher.dexkit.getMethodDirectOrNull("wa_extra_preserve_delete") {
                findMethod {
                    matcher {
                        usingStrings(listOf("DeleteMessagesDialogFragment/deleteForMe"), StringMatchType.Contains)
                    }
                }.firstOrNull() ?: findMethod {
                    matcher {
                        declaredClass("DeleteMessagesDialogFragment", StringMatchType.EndsWith)
                        name("onCreateDialog")
                    }
                }.first()
            }?.getMethodInstance(classLoader)
            if (method != null) {
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppExtraChatFlags.preserveDeleteForMe) return
                        val sp = context.getSharedPreferences("nexfusion_wa_deleted_vault", Context.MODE_PRIVATE)
                        val entry = param.args.joinToString(" | ") { it?.toString() ?: "" }
                        if (entry.isNotBlank()) {
                            sp.edit().putString("msg_${System.currentTimeMillis()}", entry).apply()
                        }
                    }
                })
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: PreserveDeleteForMe hook failed" } }
    }

    fun ensureDisableProximity(classLoader: ClassLoader) {
        if (!proximityInstalled.compareAndSet(false, true)) return
        runCatching {
            val sensorQueue = XposedHelpers.findClassIfExists(
                "android.hardware.SystemSensorManager\$SensorEventQueue",
                classLoader
            ) ?: return
            XposedBridge.hookAllMethods(sensorQueue, "dispatchSensorEvent", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraChatFlags.disableProximity) return
                    val handle = param.args.getOrNull(0) as? Int ?: return
                    val values = param.args.getOrNull(1) as? FloatArray ?: return
                    val mapping = runCatching { XposedHelpers.getObjectField(param.thisObject, "mSensorsEvents") }.getOrNull()
                    if (mapping is SparseArray<*>) {
                        val event = mapping.get(handle) as? SensorEvent ?: return
                        val sensor = event.sensor ?: return
                        if (sensor.type == Sensor.TYPE_PROXIMITY && values.isNotEmpty()) {
                            values[0] = sensor.maximumRange
                        }
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: DisableProximity hook failed" } }
    }

    fun ensureAbPropsAndTranscription(patcher: io.github.a092devs.nexfusion.PatchExecutor, classLoader: ClassLoader) {
        if (!abPropsInstalled.compareAndSet(false, true)) return
        runCatching {
            val booleanGetter = patcher.dexkit.getMethodDirectOrNull("wa_extra_ab_props_v2") {
                findMethod {
                    matcher {
                        usingStrings(listOf("Unknown BooleanField"), StringMatchType.Contains)
                    }
                }.firstOrNull() ?: findMethod {
                    matcher {
                        usingStrings(listOf("ABPropsManager/getBoolean"), StringMatchType.Contains)
                    }
                }.first()
            }?.getMethodInstance(classLoader)
            val abMethod = booleanGetter?.let { bg ->
                val propsCls = bg.declaringClass
                propsCls.declaredMethods.firstOrNull { candidate ->
                    val types = candidate.parameterTypes
                    java.lang.reflect.Modifier.isStatic(candidate.modifiers) &&
                        candidate.returnType == Any::class.java &&
                        types.size >= 4 &&
                        types[1] == propsCls &&
                        types[types.size - 2] == Int::class.javaPrimitiveType &&
                        types[types.size - 1] == Boolean::class.javaPrimitiveType
                } ?: bg
            }
            if (abMethod != null) {
                val idIdx = abMethod.parameterTypes.indexOfLast { it == Int::class.javaPrimitiveType }
                if (idIdx >= 0) {
                    XposedBridge.hookMethod(abMethod, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val propId = param.args.getOrNull(idIdx) as? Int ?: return
                            if (WhatsAppFeatureFlags.hideStatusAds && propId == 22904) {
                                param.result = true
                            } else if (WhatsAppFeatureFlags.hideStatusAds && propId == 14306) {
                                param.result = false
                            } else if (WhatsAppExtraChatFlags.voiceNoteTranscript && (propId == 4981 || propId == 6432)) {
                                param.result = true
                            } else if (WhatsAppExtraChatFlags.abPropsOverride) {
                                WhatsAppAbPropsStore.overrides[propId]?.let { overrideVal ->
                                    param.result = overrideVal
                                }
                            }
                        }

                        override fun afterHookedMethod(param: MethodHookParam) {
                            val propId = param.args.getOrNull(idIdx) as? Int ?: return
                            val res = param.result as? Boolean ?: return
                            if (WhatsAppAbPropsStore.recentObserved.size > 60 && !WhatsAppAbPropsStore.recentObserved.containsKey(propId)) {
                                return
                            }
                            WhatsAppAbPropsStore.recentObserved[propId] = res
                        }
                    })
                }
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: ABProps hook failed" } }
    }

    fun ensureParallelDownloads() {
        if (!parallelDlInstalled.compareAndSet(false, true)) return
        runCatching {
            XposedBridge.hookAllMethods(ThreadPoolExecutor::class.java, "setCorePoolSize", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraChatFlags.parallelDownloads) return
                    val size = param.args.firstOrNull() as? Int ?: return
                    if (size in 1..2) {
                        param.args[0] = 6
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: ParallelDownloads hook failed" } }
    }
}

val WaJumpFirstMessage = patch(
    name = "Jump to first message",
    description = "Add a menu option inside chats to scroll directly to the first message.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "jump_first_message")
    WhatsAppExtraChatFlags.jumpFirstMessage = WhatsAppPrefs.getBool(appContext, "jump_first_message", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppChatExtraHooks.ensureJumpFirstMessage(classLoader)
}

val WaStickerConfirm = patch(
    name = "Sticker confirmation",
    description = "Show a confirmation dialog before sending a sticker to prevent accidental sends.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "sticker_confirm")
    WhatsAppExtraChatFlags.stickerConfirm = WhatsAppPrefs.getBool(appContext, "sticker_confirm", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppChatExtraHooks.ensureStickerConfirm(appContext)
}

val WaPreserveDeleteForMe = patch(
    name = "Preserve deleted messages vault",
    description = "Back up messages locally when Delete for me is triggered.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "preserve_delete_for_me")
    WhatsAppExtraChatFlags.preserveDeleteForMe = WhatsAppPrefs.getBool(appContext, "preserve_delete_for_me", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppChatExtraHooks.ensurePreserveDeleteForMe(this, classLoader, appContext)
}

val WaDisableProximity = patch(
    name = "Disable proximity sensor",
    description = "Prevent the screen from turning off when listening to voice notes.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "disable_proximity")
    WhatsAppExtraChatFlags.disableProximity = WhatsAppPrefs.getBool(appContext, "disable_proximity", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppChatExtraHooks.ensureDisableProximity(classLoader)
}

val WaVoiceNoteTranscript = patch(
    name = "Voice note transcription",
    description = "Enable WhatsApp voice note transcription feature flags.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "voice_note_transcript")
    WhatsAppExtraChatFlags.voiceNoteTranscript = WhatsAppPrefs.getBool(appContext, "voice_note_transcript", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppChatExtraHooks.ensureAbPropsAndTranscription(this, classLoader)
}

val WaAbPropsOverride = patch(
    name = "Beta AB props unlock",
    description = "Enable hidden and experimental WhatsApp feature flags locally.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "ab_props_override")
    WhatsAppExtraChatFlags.abPropsOverride = WhatsAppPrefs.getBool(appContext, "ab_props_override", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppChatExtraHooks.ensureAbPropsAndTranscription(this, classLoader)
}

val WaParallelDownloads = patch(
    name = "Parallel media downloads",
    description = "Increase concurrent media download worker threads for faster batch downloads.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "parallel_downloads")
    WhatsAppExtraChatFlags.parallelDownloads = WhatsAppPrefs.getBool(appContext, "parallel_downloads", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppChatExtraHooks.ensureParallelDownloads()
}

internal object WhatsAppExtraStatusCallsFlags {
    @Volatile var copyStatusText = false
    @Volatile var textStatusComposer = false
    @Volatile var callRecording = false
    @Volatile var callPrivacyAdvanced = false
}

private object WhatsAppStatusCallsHooks {
    private val copyStatusInstalled = AtomicBoolean(false)
    private val textStatusInstalled = AtomicBoolean(false)
    private val callRecordInstalled = AtomicBoolean(false)
    private val callPrivacyInstalled = AtomicBoolean(false)

    private const val TAG_STATUS_COPY_HOOKED = 0x7F903001
    @Volatile private var activeRecorder: MediaRecorder? = null

    fun ensureCopyStatusText() {
        if (!copyStatusInstalled.compareAndSet(false, true)) return
        runCatching {
            fun isRemovableMetaAiView(v: View, resName: String): Boolean {
                val cd = v.contentDescription?.toString()?.lowercase(java.util.Locale.ROOT).orEmpty()
                if (v is android.widget.EditText ||
                    resName.contains("search", ignoreCase = true) ||
                    cd.contains("or search") ||
                    v.javaClass.simpleName.contains("Search", ignoreCase = true)
                ) {
                    return false
                }
                return resName == "fab_second" || resName == "meta_ai_fab" || resName == "meta_ai_button" ||
                    resName == "meta_ai_entry_point" || resName == "ai_fab" || resName == "bonsai_fab" ||
                    resName.contains("meta_ai", ignoreCase = true) ||
                    resName.contains("bonsai", ignoreCase = true) ||
                    (cd.contains("meta ai") && !cd.contains("search"))
            }

            XposedBridge.hookAllMethods(View::class.java, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraStatusCallsFlags.copyStatusText) return
                    val view = param.thisObject as? TextView ?: return
                    val id = view.id
                    if (id == View.NO_ID) return
                    val resName = runCatching { view.resources.getResourceEntryName(id) }.getOrNull() ?: return
                    if (resName != "caption" && resName != "status_text") return
                    if (view.getTag(TAG_STATUS_COPY_HOOKED) != null) return
                    view.setTag(TAG_STATUS_COPY_HOOKED, true)

                    view.setOnLongClickListener { tv ->
                        if (!WhatsAppExtraStatusCallsFlags.copyStatusText) return@setOnLongClickListener false
                        val text = (tv as? TextView)?.text?.toString()
                        if (!text.isNullOrBlank()) {
                            val cm = tv.context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("Status Text", text))
                            Toast.makeText(tv.context, "Status text copied", Toast.LENGTH_SHORT).show()
                            true
                        } else {
                            false
                        }
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: CopyStatusText hook failed" } }
    }

    fun ensureTextStatusComposer(classLoader: ClassLoader) {
        if (!textStatusInstalled.compareAndSet(false, true)) return
        runCatching {
            val composerClasses = listOfNotNull(
                XposedHelpers.findClassIfExists("com.whatsapp.textstatuscomposer.TextStatusComposerActivity", classLoader),
                XposedHelpers.findClassIfExists("com.whatsapp.status.composer.TextStatusComposerActivity", classLoader),
            ).distinct()
            for (cls in composerClasses) {
                XposedBridge.hookAllMethods(cls, "onResume", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppExtraStatusCallsFlags.textStatusComposer) return
                        val act = param.thisObject as? Activity ?: return
                        val entryId = act.resources.getIdentifier("entry", "id", act.packageName)
                        if (entryId != 0) {
                            val edit = act.findViewById<EditText>(entryId)
                            edit?.filters = emptyArray<InputFilter>()
                        }
                    }
                })
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: TextStatusComposer hook failed" } }
    }

    fun ensureCallRecording(classLoader: ClassLoader) {
        if (!callRecordInstalled.compareAndSet(false, true)) return
        runCatching {
            val voipClasses = listOfNotNull(
                XposedHelpers.findClassIfExists("com.whatsapp.voipcalling.VoipActivityV2", classLoader),
                XposedHelpers.findClassIfExists("com.whatsapp.calling.CallActivity", classLoader),
            ).distinct()
            for (cls in voipClasses) {
                XposedBridge.hookAllMethods(cls, "onCreate", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppExtraStatusCallsFlags.callRecording) return
                        val act = param.thisObject as? Activity ?: return
                        startRecordingSafe(act)
                    }
                })
                XposedBridge.hookAllMethods(cls, "onDestroy", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        stopRecordingSafe()
                    }
                })
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: CallRecording hook failed" } }
    }

    @Suppress("DEPRECATION")
    private fun startRecordingSafe(context: Context) {
        if (activeRecorder != null) return
        runCatching {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "NexFusion/CallRecordings"
            ).apply { mkdirs() }
            val outFile = File(dir, "WA_Call_${System.currentTimeMillis()}.m4a")
            val recorder = MediaRecorder().apply {
                setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128_000)
                setAudioSamplingRate(44_100)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            activeRecorder = recorder
            Toast.makeText(context, "Call recording started", Toast.LENGTH_SHORT).show()
        }.onFailure {
            activeRecorder = null
            PatcherLog.info(it) { "NexFusion WA: Call recording start failed" }
        }
    }

    private fun stopRecordingSafe() {
        val rec = activeRecorder ?: return
        activeRecorder = null
        runCatching {
            rec.stop()
            rec.release()
        }
    }

    fun ensureCallPrivacyAdvanced(classLoader: ClassLoader) {
        if (!callPrivacyInstalled.compareAndSet(false, true)) return
        runCatching {
            val voipCls = XposedHelpers.findClassIfExists("com.whatsapp.voipcalling.Voip", classLoader) ?: return
            XposedBridge.hookAllMethods(voipCls, "rejectCall", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraStatusCallsFlags.callPrivacyAdvanced) return
                    // Keep call state silent or custom reject code when advanced call privacy is active
                    if (param.args.size >= 3 && param.args[2] is Int) {
                        param.args[2] = 0
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: CallPrivacyAdvanced hook failed" } }
    }
}

val WaCopyStatusText = patch(
    name = "Copy status text",
    description = "Long-press status text or captions to copy them to the clipboard.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "copy_status_text")
    WhatsAppExtraStatusCallsFlags.copyStatusText = WhatsAppPrefs.getBool(appContext, "copy_status_text", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppStatusCallsHooks.ensureCopyStatusText()
}

val WaTextStatusComposer = patch(
    name = "Extended text status",
    description = "Remove character length limits in the text status composer.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "text_status_composer")
    WhatsAppExtraStatusCallsFlags.textStatusComposer = WhatsAppPrefs.getBool(appContext, "text_status_composer", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppStatusCallsHooks.ensureTextStatusComposer(classLoader)
}

val WaCallRecording = patch(
    name = "Call recording",
    description = "Automatically record WhatsApp voice and video calls to Downloads/NexFusion/CallRecordings.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "call_recording")
    WhatsAppExtraStatusCallsFlags.callRecording = WhatsAppPrefs.getBool(appContext, "call_recording", false)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppStatusCallsHooks.ensureCallRecording(classLoader)
}

val WaCallPrivacyAdvanced = patch(
    name = "Advanced call privacy",
    description = "Use silent/no-internet call rejection mode for blocked or unwanted calls.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "call_privacy_advanced")
    WhatsAppExtraStatusCallsFlags.callPrivacyAdvanced = WhatsAppPrefs.getBool(appContext, "call_privacy_advanced", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppStatusCallsHooks.ensureCallPrivacyAdvanced(classLoader)
}

internal object WhatsAppExtraUiFlags {
    @Volatile var hideHomeTabs = false
    @Volatile var floatingNavBar = false
    @Volatile var bubbleColorsMonet = false
    @Volatile var customDpiTime = false
    @Volatile var customDpiScale = "0.92"
    @Volatile var hideMetaAi = false
    @Volatile var autoMuteUnknown = false
    @Volatile var autoMuteTarget = "unknown"
    @Volatile var batchExportMedia = false
    @Volatile var quickAutoReply = false
    @Volatile var autoReplyKeyword = "ping"
    @Volatile var autoReplyText = "I'm busy right now, will reply soon."
    @Volatile var autoReplyMode = "exact"
    @Volatile var autoReplyCooldownSec = 120
    @Volatile var messageScheduler = false
    @Volatile var inAppPdfPreview = true
}

internal data class ScheduledWaMessage(
    val id: String,
    val target: String,
    val displayName: String,
    val message: String,
    val triggerAtMs: Long,
)

internal object WhatsAppScheduler {
    const val MAX_SCHEDULE_DAYS = 30
    private const val PREF_KEY = "scheduled_messages_json"
    private val installed = AtomicBoolean(false)
    private val executor = Executors.newSingleThreadScheduledExecutor()
    @Volatile var pendingAutoSendText: String? = null
    @Volatile var pendingAutoSendDeadlineMs: Long = 0L
    @Volatile var scheduleFromChatHandler: ((Activity, String, String) -> Unit)? = null

    fun listScheduled(context: Context): List<ScheduledWaMessage> {
        val raw = WhatsAppPrefs.getString(context, PREF_KEY, "[]")
        val out = mutableListOf<ScheduledWaMessage>()
        runCatching {
            val arr = org.json.JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id")
                val target = obj.optString("target")
                val name = obj.optString("displayName")
                val msg = obj.optString("message")
                val at = obj.optLong("triggerAtMs", 0L)
                if (id.isNotBlank() && target.isNotBlank() && msg.isNotBlank() && at > 0L) {
                    out.add(ScheduledWaMessage(id, target, name.ifBlank { target }, msg, at))
                }
            }
        }
        return out.sortedBy { it.triggerAtMs }
    }

    private fun saveAll(context: Context, items: List<ScheduledWaMessage>) {
        val arr = org.json.JSONArray()
        for (item in items) {
            arr.put(
                org.json.JSONObject().apply {
                    put("id", item.id)
                    put("target", item.target)
                    put("displayName", item.displayName)
                    put("message", item.message)
                    put("triggerAtMs", item.triggerAtMs)
                },
            )
        }
        WhatsAppPrefs.putString(context, PREF_KEY, arr.toString())
    }

    fun scheduleMessage(
        context: Context,
        target: String,
        displayName: String,
        message: String,
        triggerAtMs: Long,
    ): ScheduledWaMessage {
        val maxAt = System.currentTimeMillis() + MAX_SCHEDULE_DAYS * 24L * 60L * 60L * 1000L
        val clampedAt = triggerAtMs.coerceIn(System.currentTimeMillis() + 10_000L, maxAt)
        val item = ScheduledWaMessage(
            id = java.util.UUID.randomUUID().toString(),
            target = target.trim(),
            displayName = displayName.trim().ifBlank { target.trim() },
            message = message,
            triggerAtMs = clampedAt,
        )
        synchronized(this) {
            val next = listScheduled(context).toMutableList()
            next.add(item)
            saveAll(context, next)
        }
        return item
    }

    fun cancelScheduled(context: Context, id: String) {
        synchronized(this) {
            val next = listScheduled(context).filterNot { it.id == id }
            saveAll(context, next)
        }
    }

    fun ensureHooked(appContext: Context) {
        if (!installed.compareAndSet(false, true)) return
        executor.scheduleWithFixedDelay(
            {
                if (!WhatsAppExtraUiFlags.messageScheduler) return@scheduleWithFixedDelay
                val now = System.currentTimeMillis()
                val due = mutableListOf<ScheduledWaMessage>()
                synchronized(this) {
                    val all = listScheduled(appContext)
                    val remaining = mutableListOf<ScheduledWaMessage>()
                    for (item in all) {
                        if (item.triggerAtMs <= now) due.add(item) else remaining.add(item)
                    }
                    if (due.isNotEmpty()) saveAll(appContext, remaining)
                }
                for (item in due) {
                    runCatching { dispatchScheduled(appContext, item) }
                        .onFailure { PatcherLog.info(it) { "NexFusion WA: Scheduled dispatch failed" } }
                }
            },
            10L,
            10L,
            java.util.concurrent.TimeUnit.SECONDS,
        )

        // Auto-tap send button when Conversation opens for a due scheduled message
        runCatching {
            val sendId = appContext.resources.getIdentifier("send", "id", appContext.packageName)
            val entryId = appContext.resources.getIdentifier("entry", "id", appContext.packageName)

            fun findSendButton(root: View): View? {
                if (sendId > 0) {
                    val v = root.findViewById<View>(sendId)
                    if (v != null && v.visibility == View.VISIBLE && v.isEnabled && v.isClickable) return v
                }
                val q = ArrayDeque<View>()
                q.add(root)
                while (q.isNotEmpty()) {
                    val cur = q.removeFirst()
                    if (cur.visibility == View.VISIBLE && cur.isEnabled && cur.isClickable &&
                        cur.contentDescription?.toString()?.equals("Send", ignoreCase = true) == true
                    ) {
                        return cur
                    }
                    if (cur is android.view.ViewGroup) {
                        for (i in 0 until cur.childCount) {
                            q.add(cur.getChildAt(i))
                        }
                    }
                }
                return null
            }

            fun findEntry(root: View): android.widget.EditText? {
                if (entryId > 0) {
                    val v = root.findViewById<android.widget.EditText>(entryId)
                    if (v != null) return v
                }
                val q = ArrayDeque<View>()
                q.add(root)
                while (q.isNotEmpty()) {
                    val cur = q.removeFirst()
                    if (cur is android.widget.EditText && cur.visibility == View.VISIBLE) return cur
                    if (cur is android.view.ViewGroup) {
                        for (i in 0 until cur.childCount) {
                            q.add(cur.getChildAt(i))
                        }
                    }
                }
                return null
            }

            fun scheduleAutoSendAttempt(act: Activity, msg: String, attempt: Int = 0) {
                if (attempt >= 12 || act.isFinishing || act.isDestroyed) {
                    pendingAutoSendText = null
                    return
                }
                val decor = act.window?.decorView ?: return
                decor.postDelayed({
                    runCatching {
                        val entry = findEntry(decor)
                        if (entry != null && entry.text?.toString().isNullOrBlank()) {
                            entry.requestFocus()
                            entry.setText(msg)
                            entry.setSelection(msg.length)
                            // Wait one frame for WhatsApp's TextWatcher to swap mic -> send button
                            scheduleAutoSendAttempt(act, msg, attempt + 1)
                            return@runCatching
                        }
                        val btn = findSendButton(decor)
                        if (btn != null) {
                            val clicked = btn.performClick()
                            if (!clicked) btn.callOnClick()
                            decor.postDelayed({
                                val remaining = findEntry(decor)?.text?.toString()
                                if (remaining.isNullOrBlank()) {
                                    pendingAutoSendText = null
                                } else {
                                    scheduleAutoSendAttempt(act, msg, attempt + 1)
                                }
                            }, 250L)
                        } else {
                            scheduleAutoSendAttempt(act, msg, attempt + 1)
                        }
                    }.onFailure {
                        scheduleAutoSendAttempt(act, msg, attempt + 1)
                    }
                }, if (attempt == 0) 450L else 300L)
            }

            val handleConvAutoSend: (Activity) -> Unit = { act ->
                if (act.javaClass.simpleName.contains("Conversation")) {
                    val msg = pendingAutoSendText
                    if (msg != null) {
                        if (System.currentTimeMillis() > pendingAutoSendDeadlineMs) {
                            pendingAutoSendText = null
                        } else {
                            pendingAutoSendText = null
                            scheduleAutoSendAttempt(act, msg, 0)
                        }
                    }
                }
            }

            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val act = param.thisObject as? Activity ?: return
                    handleConvAutoSend(act)
                }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onNewIntent", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val act = param.thisObject as? Activity ?: return
                    handleConvAutoSend(act)
                }
            })
        }

        // Add "Schedule message" to Conversation 3-dots menu
        runCatching {
            val addScheduleMenuItem: (Activity, Menu) -> Unit = { act, menu ->
                if (WhatsAppExtraUiFlags.messageScheduler &&
                    act.javaClass.name.contains("Conversation", ignoreCase = true) &&
                    menu.findItem(0x7F901012) == null
                ) {
                    val item = menu.add(0, 0x7F901012, 9996, "Schedule message")
                    item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                    item.setOnMenuItemClickListener {
                        val jid = act.intent?.getStringExtra("jid").orEmpty()
                        val title = act.title?.toString()?.takeIf { it.isNotBlank() }
                            ?: jid.substringBefore('@').ifBlank { "Current chat" }
                        val target = jid.ifBlank { title }
                        act.runOnUiThread {
                            WhatsAppSettingsInjector.showScheduleComposer(act, target, title)
                        }
                        true
                    }
                }
            }
            XposedBridge.hookAllMethods(Activity::class.java, "onCreateOptionsMenu", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val act = param.thisObject as? Activity ?: return
                    val menu = param.args.getOrNull(0) as? Menu ?: return
                    addScheduleMenuItem(act, menu)
                }
            })
            XposedBridge.hookAllMethods(Activity::class.java, "onPrepareOptionsMenu", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val act = param.thisObject as? Activity ?: return
                    val menu = param.args.getOrNull(0) as? Menu ?: return
                    addScheduleMenuItem(act, menu)
                }
            })
            XposedBridge.hookAllMethods(MenuInflater::class.java, "inflate", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val act = WhatsAppUiExtraHooks.findResumedConversationActivity() ?: return
                    val menu = param.args.getOrNull(1) as? Menu ?: return
                    addScheduleMenuItem(act, menu)
                }
            })
        }
    }

    private fun dispatchScheduled(context: Context, item: ScheduledWaMessage) {
        val intent = if (item.target.contains('@')) {
            android.content.Intent().apply {
                setClassName(context.packageName, "com.whatsapp.Conversation")
                putExtra("jid", item.target)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
        } else {
            val digits = item.target.substringBefore('@').filter { it.isDigit() }
            if (digits.isBlank()) return
            android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse("https://wa.me/$digits?text=${android.net.Uri.encode(item.message)}")).apply {
                setPackage(context.packageName)
                addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        pendingAutoSendText = item.message
        pendingAutoSendDeadlineMs = System.currentTimeMillis() + 20_000L
        runCatching { context.startActivity(intent) }.onFailure {
            val digits = item.target.substringBefore('@').filter { it.isDigit() }
            if (digits.isNotBlank()) {
                val fallback = android.content.Intent(
                    android.content.Intent.ACTION_VIEW,
                    android.net.Uri.parse("https://wa.me/$digits?text=${android.net.Uri.encode(item.message)}")
                ).apply {
                    setPackage(context.packageName)
                    addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
            }
        }
    }
}

internal object WhatsAppUiExtraHooks {
    private val uiViewsInstalled = AtomicBoolean(false)
    private val homeMenuInstalled = AtomicBoolean(false)
    private val notifInstalled = AtomicBoolean(false)
    private val dpiInstalled = AtomicBoolean(false)
    private val exportExecutor = Executors.newSingleThreadExecutor()
    internal val bypassPdfPreview = ThreadLocal<Boolean>()

    fun ensureUiViewHooks(
        patcher: io.github.a092devs.nexfusion.PatchExecutor? = null,
        classLoader: ClassLoader? = null
    ) {
        if (!uiViewsInstalled.compareAndSet(false, true)) return
        // Intercept external PDF viewer intents to show native in-app PDF preview
        runCatching {
            val handlePdfIntent: (Activity, android.content.Intent) -> Boolean = { act, rawIntent ->
                if (!WhatsAppExtraUiFlags.inAppPdfPreview || bypassPdfPreview.get() == true || act.isFinishing || act.isDestroyed) {
                    false
                } else {
                    val unwrapped = if (rawIntent.action == android.content.Intent.ACTION_CHOOSER) {
                        @Suppress("DEPRECATION")
                        rawIntent.getParcelableExtra<android.content.Intent>(android.content.Intent.EXTRA_INTENT) ?: rawIntent
                    } else {
                        rawIntent
                    }
                    val uri = unwrapped.data
                    val isPdf = unwrapped.action == android.content.Intent.ACTION_VIEW && uri != null && (
                        unwrapped.type?.equals("application/pdf", ignoreCase = true) == true ||
                            uri.toString().substringBefore('?').endsWith(".pdf", ignoreCase = true)
                        )
                    if (isPdf && uri != null) {
                        act.runOnUiThread {
                            WhatsAppSettingsInjector.showPdfPreviewDialog(act, uri, rawIntent)
                        }
                        true
                    } else {
                        false
                    }
                }
            }
            val pdfHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val act = param.thisObject as? Activity ?: return
                    val intent = param.args.getOrNull(0) as? android.content.Intent ?: return
                    if (handlePdfIntent(act, intent)) {
                        param.result = null
                    }
                }
            }
            XposedBridge.hookAllMethods(Activity::class.java, "startActivity", pdfHook)
            XposedBridge.hookAllMethods(Activity::class.java, "startActivityForResult", pdfHook)
        }
        if (patcher != null && classLoader != null) {
            runCatching {
                val tabListMethod = patcher.dexkit.getMethodDirectOrNull("wa_extra_home_tab_list") {
                    findMethod {
                        matcher {
                            usingNumbers(200, 300)
                            returnType = ArrayList::class.java.name
                        }
                    }.first()
                }?.getMethodInstance(classLoader)
                if (tabListMethod != null) {
                    XposedBridge.hookMethod(tabListMethod, object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (!WhatsAppExtraUiFlags.hideHomeTabs) return
                            val list = param.result as? ArrayList<*> ?: return
                            val it = (list as MutableList<*>).iterator()
                            while (it.hasNext()) {
                                val item = it.next() ?: continue
                                val idVal = when (item) {
                                    is Int -> item
                                    else -> runCatching {
                                        item.javaClass.declaredFields.firstOrNull { f -> f.type == Int::class.javaPrimitiveType }?.let { f ->
                                            f.isAccessible = true
                                            f.getInt(item)
                                        }
                                    }.getOrNull()
                                }
                                if (idVal == 400 || idVal == 600) {
                                    it.remove()
                                }
                            }
                        }
                    })
                }
            }.onFailure { PatcherLog.info(it) { "NexFusion WA: HideHomeTabs model hook skipped" } }
        }
        runCatching {
            fun removeMetaAiView(v: View) {
                v.visibility = View.GONE
                v.layoutParams = v.layoutParams?.apply {
                    width = 0
                    height = 0
                    if (this is ViewGroup.MarginLayoutParams) setMargins(0, 0, 0, 0)
                }
                v.post {
                    runCatching { (v.parent as? ViewGroup)?.removeView(v) }
                }
            }

            fun stripMetaAiText(v: View) {
                if (v is android.widget.TextView) {
                    val txt = v.text?.toString()
                    if (txt != null && txt.contains("meta ai", ignoreCase = true)) {
                        v.text = "Search"
                    }
                    val hint = v.hint?.toString()
                    if (hint != null && hint.contains("meta ai", ignoreCase = true)) {
                        v.hint = "Search"
                    }
                }
            }

            fun isRemovableMetaAiView(v: View, resName: String): Boolean {
                val cd = v.contentDescription?.toString()?.lowercase(java.util.Locale.ROOT).orEmpty()
                if (v is android.widget.EditText ||
                    resName.contains("search", ignoreCase = true) ||
                    cd.contains("or search") ||
                    v.javaClass.simpleName.contains("Search", ignoreCase = true)
                ) {
                    return false
                }
                return resName == "fab_second" || resName == "meta_ai_fab" || resName == "meta_ai_button" ||
                    resName == "meta_ai_entry_point" || resName == "ai_fab" || resName == "bonsai_fab" ||
                    resName.contains("meta_ai", ignoreCase = true) ||
                    resName.contains("bonsai", ignoreCase = true) ||
                    (cd.contains("meta ai") && !cd.contains("search"))
            }

            XposedBridge.hookAllMethods(View::class.java, "onAttachedToWindow", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    if (WhatsAppExtraUiFlags.hideMetaAi) {
                        stripMetaAiText(view)
                    }
                    val id = view.id
                    val resName = if (id != View.NO_ID) {
                        runCatching { view.resources.getResourceEntryName(id) }.getOrNull().orEmpty()
                    } else ""

                    // 1. Hide Meta AI FAB / toolbar AI icons (also checks NO_ID views via contentDescription)
                    if (WhatsAppExtraUiFlags.hideMetaAi && isRemovableMetaAiView(view, resName)) {
                        removeMetaAiView(view)
                        return
                    }
                    if (id == View.NO_ID) return

                    // 2. Hide Home Tabs (Communities / Calls) & Separate Groups tab
                    if (WhatsAppExtraUiFlags.hideHomeTabs) {
                        if (resName == "communities_tab" || resName == "calls_tab") {
                            view.visibility = View.GONE
                            return
                        }
                    }
                    if (resName == "bottom_nav" || resName == "bottom_navigation" || resName == "navigation_bar") {
                        view.post {
                            runCatching {
                                val menu = XposedHelpers.callMethod(view, "getMenu") as? Menu ?: return@post
                                if (WhatsAppExtraUiFlags.hideHomeTabs) {
                                    for (i in 0 until menu.size()) {
                                        val mi = menu.getItem(i)
                                        val t = mi.title?.toString()?.lowercase(java.util.Locale.ROOT).orEmpty()
                                        if (t.contains("communit") || t.contains("call")) {
                                            mi.isVisible = false
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 3. Floating Bottom Navigation Bar (Glass pill, defer to Theme engine if custom theme floating bar is active)
                    if (WhatsAppExtraUiFlags.floatingNavBar &&
                        !(WhatsAppThemeState.enabled && WhatsAppThemeState.floatingBar) &&
                        (resName == "bottom_nav" || resName == "bottom_navigation" ||
                            resName == "navigation_bar" || resName == "nav_phoenix_rounded_background_container")
                    ) {
                        val density = view.resources.displayMetrics.density
                        val marginPx = (12 * density).toInt()
                        val bottomMarginPx = (14 * density).toInt()
                        val radiusPx = 26 * density
                        if (resName != "nav_phoenix_rounded_background_container") {
                            val lp = view.layoutParams as? ViewGroup.MarginLayoutParams
                            if (lp != null && lp.leftMargin != marginPx) {
                                lp.setMargins(marginPx, 0, marginPx, bottomMarginPx)
                                view.layoutParams = lp
                            }
                        }
                        val uiMode = view.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK
                        val isDark = uiMode == android.content.res.Configuration.UI_MODE_NIGHT_YES
                        val glassBg = if (isDark) Color.argb(180, 24, 34, 40) else Color.argb(205, 250, 252, 255)
                        val glassStroke = if (isDark) Color.argb(64, 255, 255, 255) else Color.argb(45, 0, 0, 0)
                        view.background = GradientDrawable().apply {
                            cornerRadius = radiusPx
                            setColor(glassBg)
                            setStroke((1f * density).toInt().coerceAtLeast(1), glassStroke)
                        }
                        view.clipToOutline = true
                        view.elevation = 6 * density
                    }
                }
            })
            XposedHelpers.findClassIfExists("android.app.SharedPreferencesImpl", View::class.java.classLoader)?.let { spCls ->
                XposedBridge.hookAllMethods(spCls, "getBoolean", object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!WhatsAppExtraUiFlags.hideMetaAi) return
                        if (param.args.firstOrNull() == "bonsai_meta_ai_button_setting_enabled") {
                            param.result = false
                        }
                    }
                })
            }
            XposedBridge.hookAllMethods(Activity::class.java, "onPostResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraUiFlags.hideMetaAi) return
                    val act = param.thisObject as? Activity ?: return
                    if (!act.javaClass.simpleName.contains("Home")) return
                    val decor = act.window?.decorView ?: return
                    decor.post {
                        fun hideAiWalk(v: View) {
                            stripMetaAiText(v)
                            val id = v.id
                            val resName = if (id != View.NO_ID && id > 0) {
                                runCatching { v.resources.getResourceEntryName(id) }.getOrNull().orEmpty()
                            } else ""
                            if (isRemovableMetaAiView(v, resName)) {
                                removeMetaAiView(v)
                                return
                            }
                            if (v is ViewGroup) {
                                for (i in 0 until v.childCount) hideAiWalk(v.getChildAt(i))
                            }
                        }
                        hideAiWalk(decor)
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: UiViewHooks failed" } }
    }

    fun ensureHomeMenuHooks(classLoader: ClassLoader) {
        if (!homeMenuInstalled.compareAndSet(false, true)) return
        runCatching {
            val homeClasses = listOfNotNull(
                XposedHelpers.findClassIfExists("com.whatsapp.home.ui.HomeActivity", classLoader),
                XposedHelpers.findClassIfExists("com.whatsapp.HomeActivity", classLoader),
                XposedHelpers.findClassIfExists("com.whatsapp.w4b.home.ui.HomeActivity", classLoader),
                XposedHelpers.findClassIfExists("com.whatsapp.w4b.HomeActivity", classLoader),
            ).distinct()
            for (cls in homeClasses) {
                XposedBridge.hookAllMethods(cls, "onCreateOptionsMenu", object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val activity = param.thisObject as? Activity ?: return
                        val menu = param.args.firstOrNull() as? Menu ?: return

                        if (WhatsAppExtraUiFlags.batchExportMedia && menu.findItem(0x7F901005) == null) {
                            val item = menu.add(0, 0x7F901005, 9996, "Export WA media")
                            item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                            item.setOnMenuItemClickListener {
                                exportMediaAsync(activity)
                                true
                            }
                        }
                    }
                })
            }
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: HomeMenuHooks failed" } }
    }

    private fun exportMediaAsync(context: Context) {
        Toast.makeText(context, "Exporting WhatsApp media to Downloads/NexFusion…", Toast.LENGTH_SHORT).show()
        exportExecutor.execute {
            runCatching {
                val mediaRoot = File(
                    Environment.getExternalStorageDirectory(),
                    "Android/media/${context.packageName}/WhatsApp/Media"
                )
                val destRoot = File(
                    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                    "NexFusion/WhatsAppExport"
                ).apply { mkdirs() }
                var copied = 0
                if (mediaRoot.exists()) {
                    mediaRoot.walkTopDown()
                        .filter { it.isFile && !it.name.startsWith(".") }
                        .take(100)
                        .forEach { src ->
                            val dst = File(destRoot, src.name)
                            if (!dst.exists()) {
                                src.copyTo(dst, overwrite = false)
                                copied++
                            }
                        }
                }
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    Toast.makeText(context, "Exported $copied media files", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { PatcherLog.info(it) { "NexFusion WA: Batch media export failed" } }
        }
    }

    private val autoReplyLastSentMs = java.util.concurrent.ConcurrentHashMap<String, Long>()
    @Volatile private var lastConversationRef: java.lang.ref.WeakReference<Activity>? = null

    fun findResumedConversationActivity(): Activity? = lastConversationRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }

    fun ensureNotificationHooks(context: Context) {
        if (!notifInstalled.compareAndSet(false, true)) return
        runCatching {
            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val act = param.thisObject as? Activity ?: return
                    if (act.javaClass.simpleName.contains("Conversation")) {
                        lastConversationRef = java.lang.ref.WeakReference(act)
                    }
                }
            })
            XposedBridge.hookAllMethods(NotificationManager::class.java, "notify", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val notif = param.args.lastOrNull() as? Notification ?: return
                    val title = notif.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
                    val text = notif.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""

                    // Auto-mute unknown numbers or all notifications based on target setting
                    if (WhatsAppExtraUiFlags.autoMuteUnknown) {
                        val shouldMute = WhatsAppExtraUiFlags.autoMuteTarget == "all" || title.startsWith("+")
                        if (shouldMute) {
                            @Suppress("DEPRECATION")
                            run {
                                notif.sound = null
                                notif.vibrate = longArrayOf(0L)
                            }
                        }
                    }

                    // Quick Auto-Reply via Notification RemoteInput
                    if (WhatsAppExtraUiFlags.quickAutoReply && text.isNotBlank() && title.isNotBlank()) {
                        val keyword = WhatsAppExtraUiFlags.autoReplyKeyword.trim()
                        val replyMsg = WhatsAppExtraUiFlags.autoReplyText
                        if (replyMsg.isNotBlank()) {
                            val matched = when (WhatsAppExtraUiFlags.autoReplyMode) {
                                "all" -> true
                                "contains" -> keyword.isNotBlank() && text.contains(keyword, ignoreCase = true)
                                else -> keyword.isNotBlank() && text.trim().equals(keyword, ignoreCase = true)
                            }
                            if (matched) {
                                val now = System.currentTimeMillis()
                                val cooldownMs = (WhatsAppExtraUiFlags.autoReplyCooldownSec.coerceAtLeast(10)) * 1000L
                                val last = autoReplyLastSentMs[title] ?: 0L
                                if (now - last >= cooldownMs) {
                                    val actions = (notif.actions?.toList().orEmpty()) +
                                        Notification.WearableExtender(notif).actions
                                    val replyAction = actions.firstOrNull { !it.remoteInputs.isNullOrEmpty() && it.actionIntent != null }
                                    val remoteInputs = replyAction?.remoteInputs
                                    if (replyAction != null && !remoteInputs.isNullOrEmpty()) {
                                        autoReplyLastSentMs[title] = now
                                        val results = android.os.Bundle()
                                        for (ri in remoteInputs) {
                                            results.putCharSequence(ri.resultKey, replyMsg)
                                        }
                                        val fillIn = android.content.Intent()
                                        android.app.RemoteInput.addResultsToIntent(remoteInputs, fillIn, results)
                                        runCatching {
                                            replyAction.actionIntent.send(context, 0, fillIn)
                                            PatcherLog.info { "NexFusion WA: QuickAutoReply sent to $title" }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: NotificationHooks failed" } }
    }

    fun ensureMonetBubbleColors(context: Context) {
        if (!WhatsAppExtraUiFlags.bubbleColorsMonet) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val monetAccent = context.getColor(android.R.color.system_accent1_500)
                val monetSurface = context.getColor(android.R.color.system_accent1_100)
                WhatsAppThemeState.accentColor = monetAccent
                WhatsAppThemeState.outgoingBubbleColor = monetAccent
                WhatsAppThemeState.incomingBubbleColor = monetSurface
            }
        }
    }

    fun ensureCustomDpi() {
        if (!dpiInstalled.compareAndSet(false, true)) return
        runCatching {
            XposedBridge.hookAllMethods(Activity::class.java, "onCreate", object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppExtraUiFlags.customDpiTime) return
                    val act = param.thisObject as? Activity ?: return
                    val config = act.resources.configuration
                    val targetScale = (WhatsAppExtraUiFlags.customDpiScale.toFloatOrNull() ?: 0.92f).coerceIn(0.75f, 1.0f)
                    if (config.densityDpi != DisplayMetrics.DENSITY_DEFAULT && kotlin.math.abs(config.fontScale - targetScale) > 0.01f && config.fontScale > targetScale) {
                        config.fontScale = targetScale
                        @Suppress("DEPRECATION")
                        act.resources.updateConfiguration(config, act.resources.displayMetrics)
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "NexFusion WA: CustomDpi hook failed" } }
    }
}

val WaHideHomeTabs = patch(
    name = "Hide extra home tabs",
    description = "Hide Communities and Calls tabs from WhatsApp's bottom bar.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_home_tabs")
    WhatsAppExtraUiFlags.hideHomeTabs = WhatsAppPrefs.getBool(appContext, "hide_home_tabs", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppUiExtraHooks.ensureUiViewHooks(this, classLoader)
}

val WaFloatingNavBar = patch(
    name = "Floating bottom navigation",
    description = "Style WhatsApp's bottom navigation bar as a rounded floating pill.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "floating_nav_bar")
    WhatsAppExtraUiFlags.floatingNavBar = WhatsAppPrefs.getBool(appContext, "floating_nav_bar", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppUiExtraHooks.ensureUiViewHooks(this, classLoader)
}

val WaBubbleColors = patch(
    name = "Material You bubble colors",
    description = "Apply Android 12+ Material You dynamic accent and chat bubble colors.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "bubble_colors_monet")
    WhatsAppExtraUiFlags.bubbleColorsMonet = WhatsAppPrefs.getBool(appContext, "bubble_colors_monet", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppUiExtraHooks.ensureMonetBubbleColors(appContext)
    WhatsAppThemeHooks.ensureHooked(this, appContext)
}

val WaCustomDpiAndTime = patch(
    name = "Compact DPI scaling",
    description = "Apply compact font/DPI scaling inside WhatsApp for denser chat lists.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "custom_dpi_time")
    WhatsAppExtraUiFlags.customDpiTime = WhatsAppPrefs.getBool(appContext, "custom_dpi_time", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppUiExtraHooks.ensureCustomDpi()
}

val WaHideMetaAi = patch(
    name = "Hide Meta AI",
    description = "Hide Meta AI floating button and AI prompts in WhatsApp.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "hide_meta_ai")
    WhatsAppExtraUiFlags.hideMetaAi = WhatsAppPrefs.getBool(appContext, "hide_meta_ai", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppUiExtraHooks.ensureUiViewHooks(this, classLoader)
}

val WaAutoMuteUnknown = patch(
    name = "Auto-mute unknown senders",
    description = "Automatically silence notifications from unsaved phone numbers.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "auto_mute_unknown")
    WhatsAppExtraUiFlags.autoMuteUnknown = WhatsAppPrefs.getBool(appContext, "auto_mute_unknown", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppUiExtraHooks.ensureNotificationHooks(appContext)
}

val WaBatchExportMedia = patch(
    name = "Batch export chat media",
    description = "Add an option in the home menu to export WhatsApp media into Downloads/NexFusion/WhatsAppExport.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "batch_export_media")
    WhatsAppExtraUiFlags.batchExportMedia = WhatsAppPrefs.getBool(appContext, "batch_export_media", true)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppUiExtraHooks.ensureHomeMenuHooks(classLoader)
}

val WaQuickAutoReply = patch(
    name = "Quick auto-reply watcher",
    description = "Evaluate configurable keyword triggers on incoming WhatsApp messages.",
    use = false,
) {
    WhatsAppPrefs.markPatchEnabled(appContext, "quick_auto_reply")
    WhatsAppExtraUiFlags.quickAutoReply = WhatsAppPrefs.getBool(appContext, "quick_auto_reply", false)
    WhatsAppSettingsInjector.ensureHooked(classLoader)
    WhatsAppUiExtraHooks.ensureNotificationHooks(appContext)
}

private val stripCopyHooked = java.util.concurrent.atomic.AtomicBoolean(false)
private val WA_MULTI_COPY_TS_REGEX = Regex(
    """^[\u200E\u200F\u202A-\u202E]*\[\d{1,4}[/.-]\d{1,2}(?:[/.-]\d{1,4})?,\s*\d{1,2}:\d{2}(?:\s*[APap][Mm])?\]\s*""",
    RegexOption.MULTILINE,
)
private val WA_MULTI_COPY_TS_AND_NAME_REGEX = Regex(
    """^[\u200E\u200F\u202A-\u202E]*\[\d{1,4}[/.-]\d{1,2}(?:[/.-]\d{1,4})?,\s*\d{1,2}:\d{2}(?:\s*[APap][Mm])?\]\s*[^:\r\n]{1,60}:\s?""",
    RegexOption.MULTILINE,
)

private fun installStripCopyTimestampsHook() {
    if (!stripCopyHooked.compareAndSet(false, true)) return
    runCatching {
        XposedHelpers.findAndHookMethod(
            android.content.ClipboardManager::class.java,
            "setPrimaryClip",
            ClipData::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.stripCopyTimestamps) return
                    val clip = param.args.firstOrNull() as? ClipData ?: return
                    if (clip.itemCount <= 0) return
                    val text = clip.getItemAt(0)?.text?.toString() ?: return
                    val matchCount = WA_MULTI_COPY_TS_REGEX.findAll(text).count()
                    if (matchCount < 2) return
                    val regex = if (WhatsAppFeatureFlags.stripCopySenderName) {
                        WA_MULTI_COPY_TS_AND_NAME_REGEX
                    } else {
                        WA_MULTI_COPY_TS_REGEX
                    }
                    val cleaned = regex.replace(text, "")
                    if (cleaned != text) {
                        param.args[0] = ClipData.newPlainText(clip.description?.label, cleaned)
                    }
                }
            },
        )
    }.onFailure { PatcherLog.error(it) { "WhatsApp: strip copy timestamps hook failed" } }
}

val WhatsAppPatches = arrayOf(
    WaNexFusionSettings,
)
