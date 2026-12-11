package io.github.a092devs.nexfusion.extras.whatsapp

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
    @Volatile var antiDisappearing = false
    @Volatile var showEditHistory = false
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

    private fun isReadAllowedForJid(rawJid: String?): Boolean {
        if (rawJid.isNullOrBlank()) return false
        val now = System.currentTimeMillis()
        val bare = rawJid.substringBefore('/')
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
                                val key = lid.substringBefore('/')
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

                            if (jid.isNullOrBlank() && db != null && chatRowId != null && chatRowId > 0L) {
                                jid = runCatching {
                                    db.rawQuery(
                                        "SELECT j.raw_string FROM chat c JOIN jid j ON c.jid_row_id = j._id WHERE c._id = ? LIMIT 1",
                                        arrayOf(chatRowId.toString()),
                                    ).use { cursor ->
                                        if (cursor.moveToFirst()) cursor.getString(0) else null
                                    }
                                }.getOrNull()
                            }

                            flushPendingReadForJid(jid)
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
        if (pendingReadJobs.isEmpty()) return
        val bare = jid?.substringBefore('/')?.takeIf { it.isNotBlank() }
        val user = bare?.substringBefore('@')
        val matchedKey = when {
            bare != null && pendingReadJobs.containsKey(bare) -> bare
            user != null -> pendingReadJobs.keys.firstOrNull { it.substringBefore('@') == user }
            else -> pendingReadJobs.keys.firstOrNull()
        } ?: return

        val toFlush = pendingReadJobs.remove(matchedKey)?.toList().orEmpty()
        if (toFlush.isEmpty()) return

        val until = System.currentTimeMillis() + 6000L
        allowReadForJidUntilMs[matchedKey] = until
        allowReadForJidUntilMs[matchedKey.substringBefore('@')] = until
        if (bare != null) allowReadForJidUntilMs[bare] = until
        if (user != null) allowReadForJidUntilMs[user] = until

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
        var bestPage: Any? = null
        var bestArea = 0L
        val rect = android.graphics.Rect()
        for (page in snapshot) {
            val v = findViewInObj(page, 2) ?: continue
            if (!v.isAttachedToWindow || !v.isShown || v.rootView !== decor) continue
            if (v.getGlobalVisibleRect(rect) && rect.width() > 0 && rect.height() > 0) {
                val area = rect.width().toLong() * rect.height().toLong()
                if (area > bestArea) {
                    bestArea = area
                    bestPage = page
                }
            }
        }
        android.util.Log.i("NexFusionWA", "findVisibleStatusPage: tracked=${snapshot.size}, best=${bestPage?.javaClass?.name}, area=$bestArea, last=${lastActivePage.get()?.get()?.javaClass?.name}")
        return bestPage ?: lastActivePage.get()?.get()
    }

    private fun addDownloadMenuItem(menu: Menu, spec: TargetSpec, activity: Activity) {
        if (menu.findItem(spec.menuId) != null) return
        val item = menu.add(0, spec.menuId, 999, spec.title)
        item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
        item.setOnMenuItemClickListener {
            val pageObj = if (activity.javaClass.name.contains("StatusPlaybackActivity")) {
                findVisibleStatusPage(activity)
            } else null
            val pageFile = if (pageObj != null) WhatsAppMediaHelper.findMediaFileInObject(pageObj, 5) else null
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
            if (dateTv.getTag(TAG_REVOKED_ORIG_TEXT) == null ||
                (!currentText.startsWith("\uD83D\uDEAB") && currentText.isNotBlank())
            ) {
                val clean = if (currentText.startsWith("\uD83D\uDEAB")) currentText.removePrefix("\uD83D\uDEAB").trim() else currentText
                dateTv.setTag(TAG_REVOKED_ORIG_TEXT, clean)
                if (dateTv.getTag(TAG_REVOKED_ORIG_COLOR) == null) {
                    dateTv.setTag(TAG_REVOKED_ORIG_COLOR, dateTv.currentTextColor)
                }
            }
            val orig = dateTv.getTag(TAG_REVOKED_ORIG_TEXT) as? String ?: ""
            if (!currentText.startsWith("\uD83D\uDEAB")) {
                dateTv.text = if (orig.isNotBlank()) "\uD83D\uDEAB $orig" else "\uD83D\uDEAB"
            }
            dateTv.setTextColor(0xFFEF4444.toInt())
        } else {
            val origText = dateTv.getTag(TAG_REVOKED_ORIG_TEXT) as? String
            val origColor = dateTv.getTag(TAG_REVOKED_ORIG_COLOR) as? Int
            if (origText != null) {
                dateTv.text = origText
                dateTv.setTag(TAG_REVOKED_ORIG_TEXT, null)
            }
            if (origColor != null) {
                dateTv.setTextColor(origColor)
                dateTv.setTag(TAG_REVOKED_ORIG_COLOR, null)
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
        val alwaysVisible = (kind == KIND_VIDEO) || unDownloaded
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
        WhatsAppFeatureFlags.antiDisappearing = WhatsAppPrefs.getBool(appContext, "anti_disappearing", WhatsAppFeatureFlags.antiDisappearing)
        WhatsAppFeatureFlags.showEditHistory = WhatsAppPrefs.getBool(appContext, "show_edit_history", WhatsAppFeatureFlags.showEditHistory)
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

        // Decorate revoked status date header with the same 🚫 icon in StatusPlaybackActivity
        runCatching {
            val dateId = appContext.resources.getIdentifier("date", "id", appContext.packageName)
            val dateTimeId = appContext.resources.getIdentifier("date_time", "id", appContext.packageName)
            val tagHooked = 0x4E465352 // 'NFSR'

            fun checkRevokedStatusUi(act: Activity, decor: View) {
                val activePage = WhatsAppMenuDownloadHelper.findVisibleStatusPage(act)
                val candidates = listOfNotNull(activePage, act)
                var key = ""
                for (c in candidates) {
                    val msg = WhatsAppConversationActions.findFMessageInArgs(arrayOf(c), fmCls)
                    if (msg != null) {
                        val k = WhatsAppConversationActions.extractMsgKey(msg)
                        if (k.isNotBlank()) {
                            key = k
                            break
                        }
                    }
                    val sk = WhatsAppConversationActions.extractStatusKeyId(c, statusKeyCls)
                    if (!sk.isNullOrBlank()) {
                        key = sk
                        break
                    }
                }
                if (key.isBlank() || !WhatsAppConversationActions.isRevoked(appContext, key)) return
                val tv = (if (dateId > 0) decor.findViewById<TextView>(dateId) else null)
                    ?: (if (dateTimeId > 0) decor.findViewById<TextView>(dateTimeId) else null)
                    ?: return
                val txt = tv.text?.toString().orEmpty()
                if (!txt.startsWith("\uD83D\uDEAB")) {
                    tv.text = if (txt.isNotBlank()) "\uD83D\uDEAB $txt" else "\uD83D\uDEAB"
                    tv.setTextColor(0xFFEF4444.toInt())
                }
            }

            XposedBridge.hookAllMethods(Activity::class.java, "onResume", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!WhatsAppFeatureFlags.antiRevokeStatus) return
                    val act = param.thisObject as? Activity ?: return
                    if (!act.javaClass.name.contains("StatusPlaybackActivity")) return
                    val decor = act.window?.decorView ?: return
                    decor.postDelayed({ checkRevokedStatusUi(act, decor) }, 180L)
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
    description = "Adds a NexFusion settings menu inside the app to toggle features and restart quickly.",
    use = false,
) {
    WhatsAppBootstrap.syncAndEnsureCoreHooks(this, classLoader, appContext)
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

val WhatsAppPatches = arrayOf(
    WaNexFusionSettings,
    WaAntiBanSpoofer,
    WaSpoofPlayStore,
    WaHideChannels,
    WaStatusNoAutoSkip,
    WaNoShowMore,
    WaHidePlayedReceipts,
    WaBlueOnReply,
    WaAudioToSticker,
    WaGhostMode,
    WaFreezeLastSeen,
    WaHideTypingAndRecording,
    WaHideReadReceipts,
    WaHideStatusView,
    WaHideDelivered,
    WaDisableViewOnce,
    WaDownloadViewOnce,
    WaDownloadStatus,
    WaDownloadProfile,
    WaMediaPreview,
    WaTranslateMessages,
    WaAntiRevoke,
    WaAntiRevokeStatus,
    WaShowEditMessage,
    WaAntiDisappearing,
    WaDeleteAnyTime,
    WaHideForwardTag,
    WaRemoveForwardLimit,
    WaUnlimitedPinnedChats,
    WaHdMediaQuality,
    WaBlockCalls,
    WaShowLastSeenOnline,
    WaThemeCustomization,
)
