package io.github.a092devs.nexfusion.extras.telegram

import android.content.Context
import android.view.View
import android.view.Window
import android.view.WindowManager
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.common.installScreenshotBypass
import io.github.a092devs.nexfusion.patch
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

private object TelegramBootstrap {
    private val coreHooked = AtomicBoolean(false)
    private const val KEY_DELETED_IDS = "tg_deleted_msg_keys"
    private val deletedKeys: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet())
    @Volatile private var deletedLoaded = false

    private fun ensureDeletedLoaded(context: Context) {
        if (deletedLoaded) return
        deletedLoaded = true
        runCatching {
            val saved = TelegramPrefs.init(context).getStringSet(KEY_DELETED_IDS, null)
            if (!saved.isNullOrEmpty()) deletedKeys.addAll(saved)
        }
    }

    private fun recordDeleted(context: Context?, channelId: Long?, ids: Collection<*>) {
        if (ids.isEmpty()) return
        val added = mutableListOf<String>()
        for (raw in ids) {
            val id = (raw as? Number)?.toInt() ?: continue
            val key = if (channelId != null && channelId != 0L) "c:$channelId:$id" else "m:$id"
            if (deletedKeys.add(key)) added += key
        }
        if (added.isNotEmpty()) {
            refreshVisibleDeletedCells()
            if (context != null) {
                synchronized(deletedKeys) {
                    while (deletedKeys.size > 500) {
                        val first = deletedKeys.firstOrNull() ?: break
                        deletedKeys.remove(first)
                    }
                    TelegramPrefs.init(context).edit()
                        .putStringSet(KEY_DELETED_IDS, HashSet(deletedKeys))
                        .apply()
                }
            }
        }
    }

    private fun isDeletedMessage(dialogId: Long?, msgId: Int): Boolean {
        if (deletedKeys.isEmpty()) return false
        if (dialogId != null && dialogId < 0L) {
            val channelId = -dialogId
            if (deletedKeys.contains("c:$channelId:$msgId")) return true
        }
        return deletedKeys.contains("m:$msgId")
    }

    private fun removeDeletedKeys(context: Context?, channelId: Long?, ids: Collection<*>) {
        if (ids.isEmpty() || deletedKeys.isEmpty()) return
        var changed = false
        for (raw in ids) {
            val id = (raw as? Number)?.toInt() ?: continue
            if (channelId != null && channelId != 0L) {
                if (deletedKeys.remove("c:$channelId:$id")) changed = true
            }
            if (deletedKeys.remove("m:$id")) changed = true
        }
        if (changed) {
            refreshVisibleDeletedCells()
            if (context != null) {
                synchronized(deletedKeys) {
                    TelegramPrefs.init(context).edit()
                        .putStringSet(KEY_DELETED_IDS, HashSet(deletedKeys))
                        .apply()
                }
            }
        }
    }

    @Volatile private var userDeleteAllowedUntilMs = 0L
    @Volatile private var markReadAllowedUntilMs = 0L

    private fun markUserDeleteAllowed(durationMs: Long = 3500L) {
        userDeleteAllowedUntilMs = System.currentTimeMillis() + durationMs
    }

    private fun isUserDeleteAllowed(): Boolean = System.currentTimeMillis() <= userDeleteAllowedUntilMs

    private fun allowReadAfterSend(durationMs: Long = 2500L) {
        markReadAllowedUntilMs = System.currentTimeMillis() + durationMs
    }

    private fun isReadAfterSendAllowed(): Boolean = System.currentTimeMillis() <= markReadAllowedUntilMs

    private val privateReadConstructors = setOf(
        0x0e306d3a, // TL_messages_readHistory
        0x7f4b690a, // TL_messages_readEncryptedHistory
        0x36a73f77, // TL_messages_readMessageContents
    )
    private val groupReadConstructors = setOf(
        0xcc104937.toInt(), // TL_channels_readHistory
        0xeab5dc38.toInt(), // TL_channels_readMessageContents
        0xf731a9f4.toInt(), // TL_messages_readDiscussion
    )
    private val typingConstructors = setOf(
        0x58943ee2, // TL_messages_setTyping
        0x791451ed, // TL_messages_setEncryptedTyping
    )
    private val storyReadConstructors = setOf(
        0xa556dac8.toInt(), // TL_stories_readStories
        0xb2028afb.toInt(), // TL_stories_incrementStoryViews
    )
    private val sponsoredConstructors = setOf(
        0x3d6ce850, // TL_messages_getSponsoredMessages
    )
    private const val CONSTRUCTOR_UPDATE_STATUS = 0x6628562c
    private const val CONSTRUCTOR_SCREENSHOT_NOTIFY = 0xa1405817.toInt()
    private const val CONSTRUCTOR_GET_PROMO_DATA = 0xc0977421.toInt() // TL_help_getPromoData
    private const val CONSTRUCTOR_GET_APP_UPDATE = 0x522d5a7d // TL_help_getAppUpdate
    private const val CONSTRUCTOR_GET_ALL_STORIES = 0xeeb0d625.toInt() // TL_stories_getAllStories
    private const val CONSTRUCTOR_DELETE_MESSAGES = 0xe58e95d2.toInt() // TL_messages_deleteMessages
    private const val CONSTRUCTOR_DELETE_CHANNEL_MESSAGES = 0x84c1fd4e.toInt() // TL_channels_deleteMessages

    private fun getTlConstructor(req: Any): Int? = runCatching {
        req.javaClass.getField("constructor").getInt(null)
    }.getOrNull() ?: runCatching {
        req.javaClass.getDeclaredField("constructor").apply { isAccessible = true }.getInt(null)
    }.getOrNull()

    private val privateReadRequestTypes = setOf(
        "TL_messages_readHistory",
        "TL_messages_readEncryptedHistory",
        "TL_messages_readMessageContents",
    )

    private val groupReadRequestTypes = setOf(
        "TL_channels_readHistory",
        "TL_channels_readMessageContents",
        "TL_messages_readDiscussion",
    )

    private val typingRequestTypes = setOf(
        "TL_messages_setTyping",
        "TL_messages_setEncryptedTyping",
    )

    private val storyReadRequestTypes = setOf(
        "TL_stories_readStories",
        "TL_stories_incrementStoryViews",
    )

    private val sponsoredRequestTypes = setOf(
        "TL_messages_getSponsoredMessages",
        "TL_channels_getSponsoredMessages",
        "TL_contacts_getSponsoredPeers",
    )

    private fun sendFakeReadResponse(onComplete: Any?, classLoader: ClassLoader?) {
        if (onComplete == null) return
        runCatching {
            val affectedClass = XposedHelpers.findClassIfExists(
                "org.telegram.tgnet.TLRPC\$TL_messages_affectedMessages",
                classLoader,
            ) ?: return
            val fakeRes = XposedHelpers.newInstance(affectedClass)
            XposedHelpers.setIntField(fakeRes, "pts", -1)
            XposedHelpers.setIntField(fakeRes, "pts_count", 0)
            XposedHelpers.callMethod(onComplete, "run", fakeRes, null)
        }
    }

    private val resolvedClasses = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val messageOwnerFieldCache = java.util.concurrent.ConcurrentHashMap<Class<*>, java.lang.reflect.Field?>()
    private val deletedCells: MutableMap<View, Boolean> = java.util.Collections.synchronizedMap(java.util.WeakHashMap())
    private val cellBindings: MutableMap<View, Pair<Long?, Int>> = java.util.Collections.synchronizedMap(java.util.WeakHashMap())
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private val badgeBgPaint by lazy {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.argb(175, 220, 53, 69)
            style = android.graphics.Paint.Style.FILL
        }
    }
    private val badgeIconPaint by lazy {
        android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            style = android.graphics.Paint.Style.STROKE
            strokeCap = android.graphics.Paint.Cap.ROUND
            strokeJoin = android.graphics.Paint.Join.ROUND
        }
    }

    private fun refreshVisibleDeletedCells() {
        mainHandler.post {
            val snapshot = synchronized(cellBindings) { cellBindings.entries.map { it.key to it.value } }
            for ((cell, binding) in snapshot) {
                val deleted = (TelegramFeatureState.antiDelete || TelegramFeatureState.antiDisappearing) &&
                    isDeletedMessage(binding.first, binding.second)
                deletedCells[cell] = deleted
                val targetAlpha = if (deleted) 0.50f else 1f
                if (cell.alpha != targetAlpha) cell.alpha = targetAlpha
                cell.invalidate()
            }
        }
    }

    private fun drawDeleteBadge(canvas: android.graphics.Canvas, cell: View) {
        if (cell.width <= 0 || cell.height <= 0) return
        val density = cell.resources.displayMetrics.density
        val radius = 9f * density
        val cx = cell.width - 14f * density
        val cy = 14f * density
        canvas.drawCircle(cx, cy, radius, badgeBgPaint)
        badgeIconPaint.strokeWidth = 1.35f * density
        val s = 4.2f * density
        // Lid
        canvas.drawLine(cx - s, cy - s * 0.55f, cx + s, cy - s * 0.55f, badgeIconPaint)
        canvas.drawLine(cx - s * 0.4f, cy - s * 0.95f, cx + s * 0.4f, cy - s * 0.95f, badgeIconPaint)
        // Body
        canvas.drawRect(cx - s * 0.72f, cy - s * 0.55f, cx + s * 0.72f, cy + s * 0.95f, badgeIconPaint)
    }

    private fun findMessageOwner(msgObj: Any): Any? {
        runCatching { XposedHelpers.getObjectField(msgObj, "messageOwner") }.getOrNull()?.let { return it }
        val cls = msgObj.javaClass
        val field = if (messageOwnerFieldCache.containsKey(cls)) {
            messageOwnerFieldCache[cls]
        } else {
            val found = cls.declaredFields.firstOrNull { f ->
                f.type.name == "org.telegram.tgnet.TLRPC\$Message"
            }?.apply { isAccessible = true }
            messageOwnerFieldCache[cls] = found
            found
        }
        return runCatching { field?.get(msgObj) }.getOrNull()
    }

    private fun extractDialogId(owner: Any): Long? {
        val rawDialogId = runCatching { XposedHelpers.getLongField(owner, "dialog_id") }.getOrNull()
        if (rawDialogId != null && rawDialogId != 0L) return rawDialogId
        val peer = runCatching { XposedHelpers.getObjectField(owner, "peer_id") }.getOrNull() ?: return null
        val channelId = runCatching { XposedHelpers.getLongField(peer, "channel_id") }.getOrNull() ?: 0L
        if (channelId != 0L) return -channelId
        val chatId = runCatching { XposedHelpers.getLongField(peer, "chat_id") }.getOrNull() ?: 0L
        if (chatId != 0L) return -chatId
        val userId = runCatching { XposedHelpers.getLongField(peer, "user_id") }.getOrNull() ?: 0L
        return if (userId != 0L) userId else null
    }

    private fun resolveObfuscatedClasses(classLoader: ClassLoader, appContext: Context) {
        val prefs = TelegramPrefs.init(appContext)
        val verCode = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).longVersionCode
        }.getOrDefault(0L)
        val cachePrefix = "dk_v3_${verCode}_"

        val targets = listOf(
            "org.telegram.messenger.MessagesStorage" to listOf("DELETE FROM media_counts_v2"),
            "org.telegram.messenger.UserConfig" to listOf("userconfig", "registeredForPush"),
            "org.telegram.ui.Stories.StoriesController" to listOf("stories_loaded"),
            "org.telegram.messenger.SharedConfig" to listOf("mainconfig", "saveIncomingPhotos"),
            "org.telegram.ui.ChatActivity" to listOf("enc_id", "migrated_from_chat_id"),
            "org.telegram.messenger.FileLog" to listOf("tmessages"),
            "org.telegram.messenger.FileLoadOperation" to listOf("upload.getFile"),
            "org.telegram.messenger.FileUploadOperation" to listOf("upload.saveBigFilePart"),
            "org.telegram.messenger.SendMessagesHelper" to listOf("sendMessages", "TL_messages_sendMessage"),
            "org.telegram.messenger.LocaleController" to listOf("formatterDay", "formatterWeek"),
            "org.telegram.messenger.MessageObject" to listOf("TL_messageEmpty"),
        )

        val missing = mutableListOf<Pair<String, List<String>>>()
        for ((name, strings) in targets) {
            if (XposedHelpers.findClassIfExists(name, classLoader) != null) {
                resolvedClasses[name] = name
                continue
            }
            val cached = prefs.getString(cachePrefix + name, null)
            if (!cached.isNullOrBlank() && XposedHelpers.findClassIfExists(cached, classLoader) != null) {
                resolvedClasses[name] = cached
                PatcherLog.state { "Telegram: cached R8 class $name -> $cached" }
            } else {
                missing += name to strings
            }
        }

        val mcKey = "org.telegram.messenger.MessagesController"
        val needMc = XposedHelpers.findClassIfExists(mcKey, classLoader) == null && run {
            val c = prefs.getString(cachePrefix + mcKey, null)
            if (!c.isNullOrBlank() && XposedHelpers.findClassIfExists(c, classLoader) != null) {
                resolvedClasses[mcKey] = c
                false
            } else true
        }

        val cmcKey = "org.telegram.ui.Cells.ChatMessageCell"
        val needCmc = XposedHelpers.findClassIfExists(cmcKey, classLoader) == null && run {
            val c = prefs.getString(cachePrefix + cmcKey, null)
            if (!c.isNullOrBlank() && XposedHelpers.findClassIfExists(c, classLoader) != null) {
                resolvedClasses[cmcKey] = c
                PatcherLog.state { "Telegram: cached R8 class $cmcKey -> $c" }
                false
            } else true
        }

        if (missing.isEmpty() && !needMc && !needCmc) return

        runCatching {
            DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                for ((name, strings) in missing) {
                    val found = bridge.findClass {
                        matcher {
                            usingStrings(strings, StringMatchType.Contains)
                        }
                    }.firstOrNull()?.name
                    if (!found.isNullOrBlank()) {
                        resolvedClasses[name] = found
                        prefs.edit().putString(cachePrefix + name, found).apply()
                        PatcherLog.state { "Telegram: DexKit resolved $name -> $found" }
                    } else {
                        PatcherLog.state { "Telegram: DexKit could not resolve $name" }
                    }
                }
                // Resolve real MessagesController via unique processUpdateArray signature
                if (needMc) {
                    val mcFound = bridge.findMethod {
                        matcher {
                            returnType = "boolean"
                            paramTypes(
                                "java.util.ArrayList",
                                "java.util.ArrayList",
                                "java.util.ArrayList",
                                "boolean",
                                "int",
                            )
                        }
                    }.firstOrNull()?.declaredClassName
                    if (!mcFound.isNullOrBlank()) {
                        resolvedClasses[mcKey] = mcFound
                        prefs.edit().putString(cachePrefix + mcKey, mcFound).apply()
                        PatcherLog.state { "Telegram: DexKit resolved $mcKey (via processUpdateArray) -> $mcFound" }
                    } else {
                        PatcherLog.state { "Telegram: DexKit could not resolve $mcKey" }
                    }
                }
                // Resolve ChatMessageCell transitively (extends BaseCell -> ViewGroup, >=250 fields & >=150 methods, has 6-arg setMessageObject)
                if (needCmc) {
                    val candidates = bridge.findClass {
                        matcher {
                            fieldCount(250..20000)
                            methodCount(150..20000)
                        }
                    }
                    val cmcFound = candidates.firstNotNullOfOrNull { info ->
                        val cls = XposedHelpers.findClassIfExists(info.name, classLoader) ?: return@firstNotNullOfOrNull null
                        if (!android.view.ViewGroup::class.java.isAssignableFrom(cls)) return@firstNotNullOfOrNull null
                        val hasSetMsgObj = cls.declaredMethods.any { m ->
                            val p = m.parameterTypes
                            !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                                m.returnType == Void.TYPE &&
                                p.size == 6 &&
                                p[2] == Boolean::class.javaPrimitiveType &&
                                p[3] == Boolean::class.javaPrimitiveType &&
                                p[4] == Boolean::class.javaPrimitiveType &&
                                p[5] == Boolean::class.javaPrimitiveType
                        }
                        if (hasSetMsgObj) info.name else null
                    }
                    if (!cmcFound.isNullOrBlank()) {
                        resolvedClasses[cmcKey] = cmcFound
                        prefs.edit().putString(cachePrefix + cmcKey, cmcFound).apply()
                        PatcherLog.state { "Telegram: DexKit resolved $cmcKey -> $cmcFound" }
                    } else {
                        PatcherLog.state { "Telegram: DexKit could not resolve $cmcKey (candidates=${candidates.size})" }
                    }
                }
            }
        }.onFailure {
            PatcherLog.error(it) { "Telegram: DexKit resolution failed" }
        }
    }

    private fun resolveClass(classLoader: ClassLoader, className: String): Class<*>? {
        val mapped = resolvedClasses[className] ?: className
        return XposedHelpers.findClassIfExists(mapped, classLoader)
            ?: XposedHelpers.findClassIfExists(className, classLoader)
            ?: XposedHelpers.findClassIfExists(mapped, Thread.currentThread().contextClassLoader)
    }

    private fun hookAllSafe(classLoader: ClassLoader, className: String, methodName: String, callback: XC_MethodHook): Int {
        val cls = resolveClass(classLoader, className)
            ?: run {
                PatcherLog.state { "Telegram: class missing: $className ($methodName)" }
                return 0
            }
        val hooked = XposedBridge.hookAllMethods(cls, methodName, callback)
        if (hooked.isNotEmpty()) {
            PatcherLog.state { "Telegram: hooked ${cls.name}#$methodName (${hooked.size})" }
        } else {
            PatcherLog.state { "Telegram: method missing: ${cls.name}#$methodName" }
        }
        return hooked.size
    }

    private fun hookBySignature(
        classLoader: ClassLoader,
        className: String,
        label: String,
        predicate: (Method) -> Boolean,
        callback: XC_MethodHook,
    ): Int {
        val cls = resolveClass(classLoader, className)
            ?: run {
                PatcherLog.state { "Telegram: class missing for sig $label: $className" }
                return 0
            }
        var count = 0
        for (m in cls.declaredMethods) {
            if (predicate(m)) {
                runCatching {
                    m.isAccessible = true
                    XposedBridge.hookMethod(m, callback)
                    count++
                    PatcherLog.state { "Telegram: hooked $label via sig -> ${cls.simpleName}#${m.name}" }
                }
            }
        }
        if (count == 0) {
            PatcherLog.state { "Telegram: sig missing for $label on ${cls.name}" }
        }
        return count
    }

    fun ensureAllHooks(executor: PatchExecutor, classLoader: ClassLoader, appContext: Context) {
        TelegramFeatureState.syncFromPrefs(appContext)
        ensureDeletedLoaded(appContext)
        TelegramSettingsInjector.ensureHooked(classLoader)
        if (!coreHooked.compareAndSet(false, true)) return
        resolveObfuscatedClasses(classLoader, appContext)

        // 1. ConnectionsManager network filter (seen, typing, story views, online, sponsored)
        runCatching {
            val sendReqCallback = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val req = param.args?.firstOrNull() ?: return
                    val simpleName = req.javaClass.simpleName
                    val fullName = req.javaClass.name
                    val ctor = getTlConstructor(req)

                    // Detect user-initiated message deletions so they can permanently delete already-deleted (translucent) messages
                    if (ctor == CONSTRUCTOR_DELETE_MESSAGES || ctor == CONSTRUCTOR_DELETE_CHANNEL_MESSAGES ||
                        simpleName == "TL_messages_deleteMessages" || simpleName == "TL_channels_deleteMessages"
                    ) {
                        markUserDeleteAllowed()
                        val ids = runCatching { XposedHelpers.getObjectField(req, "id") as? Collection<*> }.getOrNull()
                        val chId = runCatching {
                            val ch = XposedHelpers.getObjectField(req, "channel")
                            if (ch != null) XposedHelpers.getLongField(ch, "channel_id") else null
                        }.getOrNull()
                        if (ids != null) removeDeletedKeys(appContext, chId, ids)
                    }
                    if (TelegramFeatureState.disableProxySponsor &&
                        (ctor == CONSTRUCTOR_GET_PROMO_DATA || simpleName == "TL_help_getPromoData")
                    ) {
                        val ret = (param.method as? java.lang.reflect.Method)?.returnType
                        param.result = if (ret == Int::class.javaPrimitiveType) 0 else null
                        return
                    }
                    if (TelegramFeatureState.hideUpdatePrompts &&
                        (ctor == CONSTRUCTOR_GET_APP_UPDATE || simpleName == "TL_help_getAppUpdate")
                    ) {
                        val ret = (param.method as? java.lang.reflect.Method)?.returnType
                        param.result = if (ret == Int::class.javaPrimitiveType) 0 else null
                        return
                    }
                    if (TelegramFeatureState.hideStories &&
                        (ctor == CONSTRUCTOR_GET_ALL_STORIES || simpleName == "TL_stories_getAllStories")
                    ) {
                        val ret = (param.method as? java.lang.reflect.Method)?.returnType
                        param.result = if (ret == Int::class.javaPrimitiveType) 0 else null
                        return
                    }
                    if (TelegramFeatureState.noScreenshotNotify &&
                        (ctor == CONSTRUCTOR_SCREENSHOT_NOTIFY ||
                            simpleName == "TL_messages_sendScreenshotNotification" ||
                            fullName.endsWith("TL_messages_sendScreenshotNotification"))
                    ) {
                        val ret = (param.method as? java.lang.reflect.Method)?.returnType
                        param.result = if (ret == Int::class.javaPrimitiveType) 0 else null
                        return
                    }
                    if (TelegramFeatureState.disableSponsored &&
                        (ctor in sponsoredConstructors || sponsoredRequestTypes.any { simpleName == it || fullName.endsWith(it) })
                    ) {
                        val ret = (param.method as? java.lang.reflect.Method)?.returnType
                        param.result = if (ret == Int::class.javaPrimitiveType) 0 else null
                        return
                    }
                    if (TelegramFeatureState.hideOnline &&
                        (ctor == CONSTRUCTOR_UPDATE_STATUS || simpleName == "updateStatus" || fullName.endsWith("TL_account\$updateStatus"))
                    ) {
                        runCatching { XposedHelpers.setBooleanField(req, "offline", true) }
                        return
                    }
                    if (TelegramFeatureState.markReadAfterSend &&
                        (simpleName.contains("sendMessage", ignoreCase = true) || simpleName.contains("sendMedia", ignoreCase = true))
                    ) {
                        allowReadAfterSend()
                    }
                    if (TelegramFeatureState.hideSeenPrivate && !isReadAfterSendAllowed() &&
                        (ctor in privateReadConstructors || privateReadRequestTypes.any { simpleName == it || fullName.endsWith(it) })
                    ) {
                        sendFakeReadResponse(param.args.getOrNull(1), req.javaClass.classLoader)
                        param.result = null
                        return
                    }
                    if (TelegramFeatureState.hideSeenGroups && !isReadAfterSendAllowed() &&
                        (ctor in groupReadConstructors || groupReadRequestTypes.any { simpleName == it || fullName.endsWith(it) })
                    ) {
                        sendFakeReadResponse(param.args.getOrNull(1), req.javaClass.classLoader)
                        param.result = null
                        return
                    }
                    if (TelegramFeatureState.hideTyping &&
                        (ctor in typingConstructors || typingRequestTypes.any { simpleName == it || fullName.endsWith(it) })
                    ) {
                        param.result = null
                        return
                    }
                    if (TelegramFeatureState.hideStoryViews &&
                        (ctor in storyReadConstructors || storyReadRequestTypes.any { simpleName == it || fullName.endsWith(it) })
                    ) {
                        param.result = null
                        return
                    }
                }
            }
            val cmCount = hookAllSafe(
                classLoader,
                "org.telegram.tgnet.ConnectionsManager",
                "sendRequestInternal",
                sendReqCallback,
            )
            if (cmCount == 0) {
                // R8 fallback from TeleVIP TgnetMappingResolver:
                // non-static void sendRequestInternal(..., I, I, I, Z, I, ...) with >= 10 params
                hookBySignature(
                    classLoader,
                    "org.telegram.tgnet.ConnectionsManager",
                    "ConnectionsManager.sendRequestInternal",
                    { m ->
                        val p = m.parameterTypes
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            m.returnType == Void.TYPE &&
                            p.size >= 10 &&
                            p[5] == Int::class.javaPrimitiveType &&
                            p[6] == Int::class.javaPrimitiveType &&
                            p[7] == Int::class.javaPrimitiveType &&
                            p[8] == Boolean::class.javaPrimitiveType &&
                            p[9] == Int::class.javaPrimitiveType
                    },
                    sendReqCallback,
                )
            }
        }

        // 2. Local Premium (UserConfig.isPremium + currentUser.premium + MessagesController)
        runCatching {
            val isPremCount = hookAllSafe(
                classLoader,
                "org.telegram.messenger.UserConfig",
                "isPremium",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.localPremium) param.result = true
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.UserConfig",
                "hasPremiumOnAccounts",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.localPremium) param.result = true
                    }
                },
            )
            val getUserHook = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!TelegramFeatureState.localPremium) return
                    val user = param.result ?: return
                    runCatching { XposedHelpers.setBooleanField(user, "premium", true) }
                }
            }
            val getUserCount = hookAllSafe(
                classLoader,
                "org.telegram.messenger.UserConfig",
                "getCurrentUser",
                getUserHook,
            )
            if (getUserCount == 0 || isPremCount == 0) {
                // R8 fallback from TeleVIP CoreMappingResolver:
                // getCurrentUser() is a 0-arg non-static method returning a TL_user (>= 40 fields)
                val userClsRef = resolveClass(classLoader, "org.telegram.messenger.UserConfig")
                val userReturnType = userClsRef?.declaredMethods?.firstOrNull { m ->
                    !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        m.parameterTypes.isEmpty() &&
                        !m.returnType.isPrimitive &&
                        m.returnType.declaredFields.size >= 40
                }?.returnType
                if (getUserCount == 0 && userReturnType != null) {
                    hookBySignature(
                        classLoader,
                        "org.telegram.messenger.UserConfig",
                        "UserConfig.getCurrentUser",
                        { m ->
                            !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                                m.parameterTypes.isEmpty() &&
                                m.returnType == userReturnType
                        },
                        getUserHook,
                    )
                }
                // isPremium() is a 0-arg non-static boolean method in UserConfig reading `premium`
                if (isPremCount == 0 && userClsRef != null && userReturnType != null) {
                    val userField = userClsRef.declaredFields.firstOrNull { it.type == userReturnType }
                    if (userField != null) {
                        val isPremMethodNames = runCatching {
                            DexKitBridge.create(appContext.applicationInfo.sourceDir).use { b ->
                                b.findMethod {
                                    matcher {
                                        declaredClass = userClsRef.name
                                        paramCount = 0
                                        returnType = "boolean"
                                        addUsingField("L${userReturnType.name.replace('.', '/')};->premium:Z")
                                    }
                                }.map { it.name }.toSet()
                            }
                        }.getOrDefault(emptySet())
                        if (isPremMethodNames.isNotEmpty()) {
                            hookBySignature(
                                classLoader,
                                "org.telegram.messenger.UserConfig",
                                "UserConfig.isPremium",
                                { m ->
                                    !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                                        m.parameterTypes.isEmpty() &&
                                        m.returnType == Boolean::class.javaPrimitiveType &&
                                        m.name in isPremMethodNames
                                },
                                object : XC_MethodHook() {
                                    override fun beforeHookedMethod(param: MethodHookParam) {
                                        if (TelegramFeatureState.localPremium) param.result = true
                                    }
                                },
                            )
                        }
                    }
                }
            }
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesController",
                "isPremiumFeaturesBlocked",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.localPremium) param.result = false
                    }
                },
            )
        }

        // 3. Disable Sponsored Messages (MessagesController + ChatActivity)
        runCatching {
            val nullIfDisabled = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.disableSponsored) param.result = null
                }
            }
            val sponCount = hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "getSponsoredMessages", nullIfDisabled)
            if (sponCount == 0) {
                val msgCtrlCls = resolveClass(classLoader, "org.telegram.messenger.MessagesController")
                val sponReqCls = resolveClass(classLoader, "org.telegram.tgnet.TLRPC\$TL_messages_getSponsoredMessages")
                if (msgCtrlCls != null && sponReqCls != null) {
                    runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val names = bridge.findMethod {
                                matcher {
                                    declaredClass = msgCtrlCls.name
                                    paramCount = 1
                                    paramTypes = listOf("long")
                                    addInvoke {
                                        declaredClass = sponReqCls.name
                                        name = "<init>"
                                    }
                                }
                            }.map { it.name }.toSet()
                            if (names.isNotEmpty()) {
                                hookBySignature(
                                    classLoader,
                                    "org.telegram.messenger.MessagesController",
                                    "MessagesController.getSponsoredMessages",
                                    { m -> m.name in names && m.parameterTypes.size == 1 && m.parameterTypes[0] == Long::class.javaPrimitiveType },
                                    nullIfDisabled,
                                )
                            }
                        }
                    }
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "loadSponsoredMessages", nullIfDisabled)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "checkSponsoredMessages", nullIfDisabled)
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesController",
                "getSponsoredMessagesCount",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.disableSponsored) param.result = 0
                    }
                },
            )
            hookAllSafe(classLoader, "org.telegram.ui.ChatActivity", "addSponsoredMessages", nullIfDisabled)
            hookAllSafe(classLoader, "org.telegram.ui.ChatActivity", "showSponsoredMessages", nullIfDisabled)
        }

        // 4. Allow Content Saving & Forwarding
        runCatching {
            val falseIfSaving = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.allowContentSaving) param.result = false
                }
            }
            val noFwdCount = hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isChatNoForwards", falseIfSaving)
            if (noFwdCount == 0) {
                val msgCtrlCls = resolveClass(classLoader, "org.telegram.messenger.MessagesController")
                val chatCls = resolveClass(classLoader, "org.telegram.tgnet.TLRPC\$Chat")
                if (msgCtrlCls != null && chatCls != null) {
                    runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val names = bridge.findMethod {
                                matcher {
                                    declaredClass = msgCtrlCls.name
                                    returnType = "boolean"
                                    paramCount = 1
                                    addUsingField("L${chatCls.name.replace('.', '/')};->noforwards:Z")
                                }
                            }.map { it.name }.toSet()
                            if (names.isNotEmpty()) {
                                hookBySignature(
                                    classLoader,
                                    "org.telegram.messenger.MessagesController",
                                    "MessagesController.isChatNoForwards",
                                    { m -> m.name in names && m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.size == 1 },
                                    falseIfSaving,
                                )
                            }
                        }
                    }
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isChatNoForwardsWithOverride", falseIfSaving)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isUserNoForwards", falseIfSaving)
            hookAllSafe(classLoader, "org.telegram.ui.ChatActivity", "hasSelectedNoforwardsMessage", falseIfSaving)
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessageObject",
                "canForwardMessage",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.allowContentSaving) param.result = true
                    }
                },
            )
        }

        // 5. Enable Saving Stories
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.ui.Stories.PeerStoriesView\$StoryItemHolder",
                "allowScreenshots",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.enableSavingStories) param.result = true
                    }
                },
            )
        }

        // 6. Global Allow Screenshots (strip FLAG_SECURE + SurfaceView/SurfaceControl + capture callbacks)
        installScreenshotBypass(
            tag = "Telegram",
            classLoader = classLoader,
            downgradeMediaDrmToL3 = false,
            shouldEnable = { TelegramFeatureState.allowScreenshots },
        )

        // 7. Anti-Delete & Anti-Disappearing Messages / Media
        runCatching {
            val markDeletedCallback = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.antiDelete || TelegramFeatureState.antiDisappearing) {
                        val dialogId = param.args.firstOrNull { it is Long } as? Long
                        val channelId = if (dialogId != null && dialogId < 0L) -dialogId else null
                        val ids = param.args.firstOrNull { it is Collection<*> } as? Collection<*>
                        val allAlreadyDeleted = ids != null && ids.isNotEmpty() && ids.all { raw ->
                            val id = (raw as? Number)?.toInt() ?: return@all false
                            isDeletedMessage(dialogId, id)
                        }
                        // Allow user to permanently delete messages that are already translucent/deleted or initiated via outgoing delete
                        if (isUserDeleteAllowed() || allAlreadyDeleted) {
                            if (ids != null) removeDeletedKeys(appContext, channelId, ids)
                            markUserDeleteAllowed(1500L)
                            return
                        }
                        if (ids != null) recordDeleted(appContext, channelId, ids)
                        val ret = (param.method as? Method)?.returnType
                        param.result = if (ret == java.util.ArrayList::class.java) java.util.ArrayList<Any>() else null
                    }
                }
            }
            val mdCount = hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesStorage",
                "markMessagesAsDeleted",
                markDeletedCallback,
            )
            if (mdCount == 0) {
                // R8 fallback from TeleVIP CoreMappingResolver:
                // non-static ArrayList markMessagesAsDeleted(J, ArrayList, Z, Z, I, I)
                hookBySignature(
                    classLoader,
                    "org.telegram.messenger.MessagesStorage",
                    "MessagesStorage.markMessagesAsDeleted",
                    { m ->
                        val p = m.parameterTypes
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            m.returnType == java.util.ArrayList::class.java &&
                            p.size == 6 &&
                            p[0] == Long::class.javaPrimitiveType &&
                            p[1] == java.util.ArrayList::class.java &&
                            p[2] == Boolean::class.javaPrimitiveType &&
                            p[3] == Boolean::class.javaPrimitiveType &&
                            p[4] == Int::class.javaPrimitiveType &&
                            p[5] == Int::class.javaPrimitiveType
                    },
                    markDeletedCallback,
                )
                hookBySignature(
                    classLoader,
                    "org.telegram.messenger.MessagesStorage",
                    "MessagesStorage.markMessagesAsDeletedMaxId",
                    { m ->
                        val p = m.parameterTypes
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            p.size == 4 &&
                            p[0] == Long::class.javaPrimitiveType &&
                            p[1] == Int::class.javaPrimitiveType &&
                            p[2] == Boolean::class.javaPrimitiveType &&
                            p[3] == Boolean::class.javaPrimitiveType
                    },
                    markDeletedCallback,
                )
            }
            val processUpdatesCallback = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val updates = param.args.getOrNull(0) as? MutableList<*> ?: return
                    val it = updates.iterator()
                    while (it.hasNext()) {
                        val upd = it.next() ?: continue
                        val name = upd.javaClass.simpleName
                        val ctor = getTlConstructor(upd)
                        if (!TelegramFeatureState.antiDelete && !TelegramFeatureState.antiDisappearing) continue
                        val isDeleteMsgs = ctor == 0xa20db0e5.toInt() || name == "TL_updateDeleteMessages"
                        val isDeleteChannelMsgs = ctor == 0xc32d5b12.toInt() || name == "TL_updateDeleteChannelMessages"
                        if (isDeleteMsgs || isDeleteChannelMsgs) {
                            val msgs = runCatching {
                                XposedHelpers.getObjectField(upd, "messages") as? Collection<*>
                            }.getOrNull() ?: upd.javaClass.declaredFields.firstNotNullOfOrNull { f ->
                                if (java.util.ArrayList::class.java.isAssignableFrom(f.type)) {
                                    f.isAccessible = true
                                    (f.get(upd) as? Collection<*>)?.takeIf { c -> c.firstOrNull() is Int }
                                } else null
                            }
                            val channelId = if (isDeleteChannelMsgs) {
                                runCatching { XposedHelpers.getLongField(upd, "channel_id") }.getOrNull()
                            } else null
                            if (msgs != null) recordDeleted(appContext, channelId, msgs)
                            PatcherLog.state { "Telegram: blocked delete update (ctor=${ctor?.let { "0x" + Integer.toHexString(it) } ?: name})" }
                            it.remove()
                        }
                    }
                }
            }
            val puCount = hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesController",
                "processUpdateArray",
                processUpdatesCallback,
            )
            if (puCount == 0) {
                // R8 fallback from TeleVIP CoreMappingResolver:
                // non-static boolean processUpdateArray(ArrayList, ArrayList, ArrayList, boolean, int)
                hookBySignature(
                    classLoader,
                    "org.telegram.messenger.MessagesController",
                    "MessagesController.processUpdateArray",
                    { m ->
                        val p = m.parameterTypes
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            m.returnType == Boolean::class.javaPrimitiveType &&
                            p.size == 5 &&
                            p[0] == java.util.ArrayList::class.java &&
                            p[1] == java.util.ArrayList::class.java &&
                            p[2] == java.util.ArrayList::class.java &&
                            p[3] == Boolean::class.javaPrimitiveType &&
                            p[4] == Int::class.javaPrimitiveType
                    },
                    processUpdatesCallback,
                )
            }
            val setMsgObjCallback = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val cell = param.thisObject as? View ?: return
                    val msgObj = param.args.firstOrNull() ?: return
                    val owner = findMessageOwner(msgObj)
                    val msgId = owner?.let {
                        runCatching { XposedHelpers.getIntField(it, "id") }.getOrNull()
                    } ?: runCatching { XposedHelpers.callMethod(msgObj, "getId") as? Int }.getOrNull() ?: return
                    val dialogId = owner?.let { extractDialogId(it) }
                        ?: runCatching { XposedHelpers.callMethod(msgObj, "getDialogId") as? Long }.getOrNull()
                    cellBindings[cell] = Pair(dialogId, msgId)

                    if (TelegramFeatureState.revealSpoilers && owner != null) {
                        runCatching {
                            val media = XposedHelpers.getObjectField(owner, "media")
                            if (media != null) {
                                runCatching { XposedHelpers.setBooleanField(media, "spoiler", false) }
                            }
                            val entities = XposedHelpers.getObjectField(owner, "entities") as? java.util.List<*>
                            if (entities != null) {
                                val spoilerCls = resolveClass(classLoader, "org.telegram.tgnet.TLRPC\$TL_messageEntitySpoiler")
                                if (spoilerCls != null) {
                                    val iter = entities.iterator()
                                    while (iter.hasNext()) {
                                        if (spoilerCls.isInstance(iter.next())) iter.remove()
                                    }
                                }
                            }
                        }
                    }

                    if (TelegramFeatureState.allowContentSaving && owner != null) {
                        runCatching { XposedHelpers.setBooleanField(owner, "noforwards", false) }
                    }
                    if (!TelegramFeatureState.antiDelete && !TelegramFeatureState.antiDisappearing) {
                        deletedCells.remove(cell)
                        if (cell.alpha != 1f) cell.alpha = 1f
                        return
                    }
                    val deleted = isDeletedMessage(dialogId, msgId)
                    deletedCells[cell] = deleted
                    val targetAlpha = if (deleted) 0.50f else 1f
                    if (cell.alpha != targetAlpha) cell.alpha = targetAlpha
                }
            }
            val cmcCount = hookAllSafe(
                classLoader,
                "org.telegram.ui.Cells.ChatMessageCell",
                "setMessageObject",
                setMsgObjCallback,
            )
            if (cmcCount == 0) {
                hookBySignature(
                    classLoader,
                    "org.telegram.ui.Cells.ChatMessageCell",
                    "ChatMessageCell.setMessageObject",
                    { m ->
                        val p = m.parameterTypes
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            m.returnType == Void.TYPE &&
                            p.size == 6 &&
                            p[2] == Boolean::class.javaPrimitiveType &&
                            p[3] == Boolean::class.javaPrimitiveType &&
                            p[4] == Boolean::class.javaPrimitiveType &&
                            p[5] == Boolean::class.javaPrimitiveType
                    },
                    setMsgObjCallback,
                )
            }
            // Keep deleted/media cells dimmed across RecyclerView animations and alpha resets
            hookAllSafe(
                classLoader,
                "org.telegram.ui.Cells.ChatMessageCell",
                "onDraw",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val cell = param.thisObject as? View ?: return
                        if (!TelegramFeatureState.antiDelete && !TelegramFeatureState.antiDisappearing) return
                        if (deletedCells[cell] == true && cell.alpha != 0.50f) {
                            cell.alpha = 0.50f
                        }
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        val cell = param.thisObject as? View ?: return
                        if (!TelegramFeatureState.antiDelete && !TelegramFeatureState.antiDisappearing) return
                        if (deletedCells[cell] == true) {
                            val canvas = param.args.firstOrNull() as? android.graphics.Canvas ?: return
                            drawDeleteBadge(canvas, cell)
                        }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesStorage",
                "emptyMessagesMedia",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.antiDisappearing) {
                            param.result = null
                        }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesController",
                "deleteMessages",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.antiDisappearing) return
                        val caller = Throwable().stackTrace.any {
                            it.methodName.contains("ttl", ignoreCase = true) ||
                                it.methodName.contains("Secret", ignoreCase = true) ||
                                it.methodName.contains("Expir", ignoreCase = true)
                        }
                        if (caller) param.result = null
                    }
                },
            )
        }

        // 8. Prevent Secret Media Self-Destruct & Screenshot Notifications
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.ui.ChatActivity",
                "sendSecretMessageRead",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if ((TelegramFeatureState.preventSecretMedia || TelegramFeatureState.antiDisappearing) &&
                            param.args.size == 2 &&
                            param.args[1] is Boolean
                        ) {
                            param.result = null
                        }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.ui.ChatActivity",
                "sendSecretMediaDelete",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if ((TelegramFeatureState.preventSecretMedia || TelegramFeatureState.antiDisappearing) &&
                            param.args.size == 1
                        ) {
                            param.result = null
                        }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.ui.SecretMediaViewer",
                "closePhoto",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if ((TelegramFeatureState.preventSecretMedia || TelegramFeatureState.antiDisappearing) &&
                            param.args.size == 2 &&
                            param.args[0] is Boolean &&
                            param.args[1] is Boolean
                        ) {
                            runCatching { XposedHelpers.setObjectField(param.thisObject, "onClose", null) }
                        }
                    }
                },
            )
            val blockScreenshotNotify = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.noScreenshotNotify) param.result = null
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.SendMessagesHelper", "sendScreenshotMessage", blockScreenshotNotify)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "sendScreenshotMessage", blockScreenshotNotify)
        }

        // 9. Hide Phone Number
        runCatching {
            val userConfigCls = XposedHelpers.findClassIfExists("org.telegram.messenger.UserConfig", classLoader)
            hookAllSafe(
                classLoader,
                "org.telegram.PhoneFormat.PhoneFormat",
                "format",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.hidePhoneNumber || userConfigCls == null) return
                        val raw = param.args.getOrNull(0) as? String ?: return
                        val digits = raw.filter { it.isDigit() }
                        if (digits.length < 6) return
                        val activeAccount = runCatching {
                            XposedHelpers.getStaticIntField(userConfigCls, "selectedAccount")
                        }.getOrDefault(0)
                        val uc = runCatching {
                            XposedHelpers.callStaticMethod(userConfigCls, "getInstance", activeAccount)
                        }.getOrNull() ?: return
                        val user = runCatching { XposedHelpers.callMethod(uc, "getCurrentUser") }.getOrNull() ?: return
                        val myPhone = runCatching { XposedHelpers.getObjectField(user, "phone") as? String }.getOrNull()
                            ?.filter { it.isDigit() } ?: return
                        if (myPhone.isNotEmpty() && digits == myPhone) {
                            param.result = "+••• ••• ••••"
                        }
                    }
                },
            )
        }

        // 10. Boost Download Speed
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.FileLoadOperation",
                "updateParams",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.boostDownload) return
                        val op = param.thisObject ?: return
                        val chunkSize = 512 * 1024
                        val maxReqs = 8
                        val maxParts = ((2000L * 1024L * 1024L) / chunkSize).toInt()
                        runCatching { XposedHelpers.setIntField(op, "downloadChunkSizeBig", chunkSize) }
                        runCatching { XposedHelpers.setIntField(op, "maxDownloadRequests", maxReqs) }
                        runCatching { XposedHelpers.setIntField(op, "maxDownloadRequestsBig", maxReqs) }
                        runCatching { XposedHelpers.setIntField(op, "maxCdnParts", maxParts) }
                    }
                },
            )
        }

        // 11. Boost Upload Speed
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.FileUploadOperation",
                "calcTotalPartsCount",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.boostUpload) return
                        val op = param.thisObject ?: return
                        val readBuffer = runCatching { XposedHelpers.getObjectField(op, "readBuffer") }.getOrNull()
                        if (readBuffer != null) return
                        val chunkBytes = runCatching { XposedHelpers.getIntField(op, "uploadChunkSize") }.getOrDefault(0)
                        val boostChunk = 256 * 1024
                        if (chunkBytes in (64 * 1024) until boostChunk) {
                            runCatching { XposedHelpers.setIntField(op, "uploadChunkSize", boostChunk) }
                            val oldMaxReq = runCatching { XposedHelpers.getIntField(op, "maxRequestsCount") }.getOrDefault(0)
                            val targetMaxReq = 8192 / (boostChunk / 1024)
                            val newMaxReq = if (oldMaxReq > 0) minOf(oldMaxReq, targetMaxReq) else targetMaxReq
                            runCatching { XposedHelpers.setIntField(op, "maxRequestsCount", newMaxReq) }
                        }
                        val reqPerConn = runCatching { XposedHelpers.getObjectField(op, "uploadRequestsCount") as? IntArray }.getOrNull()
                        val maxConn = if (reqPerConn != null && reqPerConn.isNotEmpty()) minOf(8, reqPerConn.size) else 4
                        val currentConn = runCatching { XposedHelpers.getIntField(op, "uploadConnectionsCount") }.getOrDefault(0)
                        if (currentConn < maxConn) {
                            runCatching { XposedHelpers.setIntField(op, "uploadConnectionsCount", maxConn) }
                        }
                    }
                },
            )
        }

        // 12. Show Seconds in Timestamps
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.time.FastDateFormat",
                "getInstance",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.showSeconds) return
                        val pattern = param.args.getOrNull(0) as? String ?: return
                        when (pattern) {
                            "HH:mm" -> param.args[0] = "HH:mm:ss"
                            "h:mm a" -> param.args[0] = "h:mm:ss a"
                            "H:mm" -> param.args[0] = "H:mm:ss"
                        }
                    }
                },
            )
        }

        // 13. Hide App Update Prompts
        runCatching {
            val updateHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!TelegramFeatureState.hideUpdatePrompts) return
                    val m = param.method as? Method
                    param.result = if (m?.returnType == Void.TYPE) null else false
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.SharedConfig", "isAppUpdateAvailable", updateHook)
            hookAllSafe(classLoader, "org.telegram.messenger.SharedConfig", "setNewAppVersionAvailable", updateHook)
        }

        // 14. Enable News Feed
        runCatching {
            val newsHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.enableNewsFeed) param.result = true
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isNewsFeedAvailable", newsHook)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isNewsFeedEnabled", newsHook)
        }

        // 11. Extra TeleVIP / Nagram XF features: Hide Stories, Hide Proxy Sponsor, Unlimited Pins, Double-Tap Reaction
        runCatching {
            val falseIfHideStories = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.hideStories) param.result = false
                }
            }
            val hsCount = hookAllSafe(classLoader, "org.telegram.ui.Stories.StoriesController", "hasStories", falseIfHideStories)
            hookAllSafe(classLoader, "org.telegram.ui.Stories.StoriesController", "hasHiddenStories", falseIfHideStories)
            if (hsCount == 0) {
                val storiesCls = resolveClass(classLoader, "org.telegram.ui.Stories.StoriesController")
                if (storiesCls != null) {
                    runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val longArgNames = bridge.findMethod {
                                matcher {
                                    declaredClass = storiesCls.name
                                    returnType = "boolean"
                                    paramCount = 1
                                    paramTypes = listOf("long")
                                    addInvoke {
                                        name = "isEmpty"
                                    }
                                }
                            }.map { it.name }.toSet()
                            val zeroArgNames = bridge.findMethod {
                                matcher {
                                    declaredClass = storiesCls.name
                                    returnType = "boolean"
                                    paramCount = 0
                                    addInvoke {
                                        name = "size"
                                    }
                                }
                            }.map { it.name }.toSet()
                            val allNames = longArgNames + zeroArgNames
                            if (allNames.isNotEmpty()) {
                                hookBySignature(
                                    classLoader,
                                    "org.telegram.ui.Stories.StoriesController",
                                    "StoriesController.hasStories",
                                    { m -> m.name in allNames && m.returnType == Boolean::class.javaPrimitiveType },
                                    falseIfHideStories,
                                )
                            }
                        }
                    }
                }
            }

            val nullIfNoSponsor = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.disableProxySponsor) param.result = null
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "getProxySponsor", nullIfNoSponsor)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "checkPromoInfo", nullIfNoSponsor)

            val maxPinsIfEnabled = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.unlimitedPins) param.result = 999
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "getMaxPinnedDialogsCount", maxPinsIfEnabled)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "getMaxFolderPinnedDialogsCount", maxPinsIfEnabled)

            hookAllSafe(
                classLoader,
                "org.telegram.ui.ChatActivity",
                "selectReaction",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.disableDoubleTapReaction) {
                            val fromDoubleTap = param.args.any { it == true }
                            if (fromDoubleTap) param.result = null
                        }
                    }
                },
            )
            // SQLite-level safety net for Anti-delete across obfuscated Telegram builds
            hookAllSafe(
                classLoader,
                "org.telegram.SQLite.SQLiteDatabase",
                "executeFast",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.antiDelete && !TelegramFeatureState.antiDisappearing) return
                        if (isUserDeleteAllowed()) return
                        val sql = param.args.firstOrNull() as? String ?: return
                        val trimmed = sql.trimStart()
                        if (trimmed.startsWith("DELETE FROM messages_v2", ignoreCase = true) ||
                            trimmed.startsWith("DELETE FROM scheduled_messages_v2", ignoreCase = true) ||
                            (TelegramFeatureState.antiDisappearing && trimmed.startsWith("DELETE FROM media_v2", ignoreCase = true))
                        ) {
                            PatcherLog.state { "Telegram: blocked SQL delete: ${trimmed.take(48)}" }
                            param.args[0] = "SELECT 0 WHERE 1=0"
                        }
                    }
                },
            )
        }

        // 15. Disable Number Rounding (LocaleController.formatShortNumber)
        runCatching {
            val lcCls = resolveClass(classLoader, "org.telegram.messenger.LocaleController")
            if (lcCls != null) {
                val fmtMethod = lcCls.declaredMethods.firstOrNull { m ->
                    m.name == "formatShortNumber" && m.parameterTypes.size == 2
                }
                if (fmtMethod != null) {
                    XposedBridge.hookMethod(
                        fmtMethod,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (!TelegramFeatureState.disableNumberRounding) return
                                val p0 = param.args.getOrNull(0)
                                val p1 = param.args.getOrNull(1)
                                val number = (p0 as? Int) ?: (p1 as? Int) ?: return
                                val rounded = (p0 as? IntArray) ?: (p1 as? IntArray)
                                if (rounded != null && rounded.isNotEmpty()) rounded[0] = number
                                param.result = number.toString()
                            }
                        },
                    )
                }
            }
        }

        // 16. Disable App Logging (FileLog)
        runCatching {
            val noLog = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.disableAppLogging) param.result = null
                }
            }
            for (m in listOf("d", "e", "w", "i")) {
                hookAllSafe(classLoader, "org.telegram.messenger.FileLog", m, noLog)
            }
        }

        // 18. Disable Channel / Profile Swipe Back
        runCatching {
            val swipeHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val frag = param.thisObject ?: return
                    val clsName = frag.javaClass.name
                    if (TelegramFeatureState.disableProfileSwipeBack && clsName.contains("ProfileActivity")) {
                        param.result = false
                    } else if (TelegramFeatureState.disableChannelSwipeBack && clsName.contains("ChatActivity")) {
                        param.result = false
                    }
                }
            }
            hookAllSafe(classLoader, "org.telegram.ui.ProfileActivity", "isSwipeBackEnabled", swipeHook)
            hookAllSafe(classLoader, "org.telegram.ui.ChatActivity", "isSwipeBackEnabled", swipeHook)
        }

        // 17. Show Message ID badge on ChatMessageCell.onDraw
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.ui.Cells.ChatMessageCell",
                "onDraw",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.showMessageId) return
                        val cell = param.thisObject as? View ?: return
                        val binding = cellBindings[cell] ?: return
                        val msgId = binding.second
                        if (msgId <= 0) return
                        val canvas = param.args.firstOrNull() as? android.graphics.Canvas ?: return
                        if (cell.width <= 0 || cell.height <= 0) return
                        val density = cell.resources.displayMetrics.density
                        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                            color = android.graphics.Color.argb(150, 140, 140, 140)
                            textSize = 9.5f * density
                        }
                        canvas.drawText("#$msgId", 10f * density, 14f * density, paint)
                    }
                },
            )
        }

        PatcherLog.state { "Telegram: NexFusion core hooks registered" }
    }
}

val TelegramNexFusionSettingsPatch = patch(
    name = "NexFusion settings",
    description = "Adds a NexFusion settings menu inside the app to toggle features and restart quickly.",
    use = true,
) {
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramLocalPremiumPatch = patch(
    name = "Local Premium",
    description = "Unlocks client-side Telegram Premium UI and local perks.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_local_premium")
    TelegramFeatureState.localPremium = TelegramPrefs.getBool(appContext, "tg_local_premium", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramDisableSponsoredMessagesPatch = patch(
    name = "Disable sponsored messages",
    description = "Hides sponsored ad messages in Telegram channels.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_disable_sponsored")
    TelegramFeatureState.disableSponsored = TelegramPrefs.getBool(appContext, "tg_disable_sponsored", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramAllowContentSavingPatch = patch(
    name = "Allow content saving",
    description = "Allows saving and forwarding messages from restricted chats and channels.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_allow_content_saving")
    TelegramFeatureState.allowContentSaving = TelegramPrefs.getBool(appContext, "tg_allow_content_saving", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramEnableSavingStoriesPatch = patch(
    name = "Enable saving stories",
    description = "Allows saving and taking screenshots of Telegram stories.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_enable_saving_stories")
    TelegramFeatureState.enableSavingStories = TelegramPrefs.getBool(appContext, "tg_enable_saving_stories", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramAllowScreenshotsPatch = patch(
    name = "Allow screenshots everywhere",
    description = "Removes FLAG_SECURE screenshot restrictions across Telegram.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_allow_screenshots")
    TelegramFeatureState.allowScreenshots = TelegramPrefs.getBool(appContext, "tg_allow_screenshots", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideSeenPatch = patch(
    name = "Hide seen status",
    description = "Prevents sending read receipts for private chats, groups, and channels.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_seen_private")
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_seen_groups")
    TelegramFeatureState.hideSeenPrivate = TelegramPrefs.getBool(appContext, "tg_hide_seen_private", true)
    TelegramFeatureState.hideSeenGroups = TelegramPrefs.getBool(appContext, "tg_hide_seen_groups", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideTypingPatch = patch(
    name = "Hide typing status",
    description = "Prevents sending typing and recording activity indicators.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_typing")
    TelegramFeatureState.hideTyping = TelegramPrefs.getBool(appContext, "tg_hide_typing", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideStoryViewsPatch = patch(
    name = "Hide story views",
    description = "Prevents sending story view receipts when watching stories.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_story_views")
    TelegramFeatureState.hideStoryViews = TelegramPrefs.getBool(appContext, "tg_hide_story_views", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideOnlinePatch = patch(
    name = "Hide online status",
    description = "Forces account status updates to report offline.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_online")
    TelegramFeatureState.hideOnline = TelegramPrefs.getBool(appContext, "tg_hide_online", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHidePhoneNumberPatch = patch(
    name = "Hide phone number",
    description = "Masks your phone number in Telegram drawer and settings.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_phone_number")
    TelegramFeatureState.hidePhoneNumber = TelegramPrefs.getBool(appContext, "tg_hide_phone_number", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramAntiDeletePatch = patch(
    name = "Anti-delete messages",
    description = "Prevents deleted messages from disappearing from your local chat history.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_anti_delete")
    TelegramFeatureState.antiDelete = TelegramPrefs.getBool(appContext, "tg_anti_delete", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramAntiDisappearingPatch = patch(
    name = "Anti-disappearing messages & media",
    description = "Prevents expiring TTL messages and view-once media from being removed locally.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_anti_disappearing")
    TelegramFeatureState.antiDisappearing = TelegramPrefs.getBool(appContext, "tg_anti_disappearing", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramNoScreenshotNotifyPatch = patch(
    name = "Disable screenshot notifications",
    description = "Prevents sending screenshot notifications in secret chats.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_no_screenshot_notify")
    TelegramFeatureState.noScreenshotNotify = TelegramPrefs.getBool(appContext, "tg_no_screenshot_notify", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramPreventSecretMediaPatch = patch(
    name = "Prevent secret media self-destruct",
    description = "Blocks self-destruct read/delete signals for disappearing photos and videos.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_prevent_secret_media")
    TelegramFeatureState.preventSecretMedia = TelegramPrefs.getBool(appContext, "tg_prevent_secret_media", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramBoostDownloadSpeedPatch = patch(
    name = "Boost download speed",
    description = "Increases FileLoadOperation chunk size and parallel CDN download requests.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_boost_download")
    TelegramFeatureState.boostDownload = TelegramPrefs.getBool(appContext, "tg_boost_download", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramBoostUploadSpeedPatch = patch(
    name = "Boost upload speed",
    description = "Increases FileUploadOperation chunk size and parallel upload connections.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_boost_upload")
    TelegramFeatureState.boostUpload = TelegramPrefs.getBool(appContext, "tg_boost_upload", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramShowSecondsPatch = patch(
    name = "Show seconds in timestamps",
    description = "Displays seconds (HH:mm:ss) in message timestamps.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_show_seconds")
    TelegramFeatureState.showSeconds = TelegramPrefs.getBool(appContext, "tg_show_seconds", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideUpdatePromptsPatch = patch(
    name = "Hide app update prompts",
    description = "Suppresses Telegram in-app update checks and version banners.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_update_prompts")
    TelegramFeatureState.hideUpdatePrompts = TelegramPrefs.getBool(appContext, "tg_hide_update_prompts", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramEnableNewsFeedPatch = patch(
    name = "Enable news feed",
    description = "Enables the News Feed tab on Telegram 13.4 and newer.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_enable_news_feed")
    TelegramFeatureState.enableNewsFeed = TelegramPrefs.getBool(appContext, "tg_enable_news_feed", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramPatches = arrayOf(
    TelegramNexFusionSettingsPatch,
)
