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
    private val restrictedChatIds: MutableSet<Long> = java.util.Collections.synchronizedSet(HashSet())
    private val clickHookedListeners: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())
    private val translateTextCache: MutableMap<String, String> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > 2000
        },
    )
    private val translateExecutor = java.util.concurrent.Executors.newFixedThreadPool(3)
    @Volatile private var lastContextMessageObj: Any? = null
    @Volatile private var lastContextTouchMs: Long = 0L
    @Volatile private var lastActiveDialogId: Long = 0L
    private val bypassForwardCopy = ThreadLocal<Boolean>()
    @Volatile private var deletedLoaded = false
    @Volatile private var smiResolved = false
    @Volatile private var smiClsCached: Class<*>? = null
    @Volatile private var smiPathField: String? = null
    @Volatile private var smiOrigPathField: String? = null
    @Volatile private var smiCaptionField: String? = null
    @Volatile private var smiEntitiesField: String? = null
    @Volatile private var smiIsVideoField: String? = null

    private fun ensureDeletedLoaded(context: Context) {
        if (deletedLoaded) return
        deletedLoaded = true
        runCatching {
            val saved = TelegramPrefs.init(context).getStringSet(KEY_DELETED_IDS, null)
            if (!saved.isNullOrEmpty()) deletedKeys.addAll(saved)
        }
    }

    private fun recordDeleted(context: Context?, channelId: Long?, ids: Collection<*>, isChannel: Boolean = false) {
        if (ids.isEmpty()) return
        if (isChannel && (channelId == null || channelId == 0L)) return
        val added = mutableListOf<String>()
        for (raw in ids) {
            val id = (raw as? Number)?.toInt() ?: continue
            // Never record temporary/negative local message IDs as deleted.
            if (id <= 0) continue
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

    private val userDeletedMsgIds: MutableSet<Int> = java.util.Collections.synchronizedSet(HashSet())

    private fun recordUserDeletedIds(ids: Collection<*>?) {
        if (ids == null) return
        if (userDeletedMsgIds.size > 500) userDeletedMsgIds.clear()
        for (raw in ids) {
            val id = (raw as? Number)?.toInt() ?: continue
            userDeletedMsgIds.add(id)
        }
    }

    private fun markUserDeleteAllowed(durationMs: Long = 5000L) {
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
    @Volatile private var resolvedDrawShareMethod: String? = null
    @Volatile private var resolvedDrawShareField: String? = null
    private val messageOwnerFieldCache = java.util.concurrent.ConcurrentHashMap<Class<*>, java.lang.reflect.Field?>()
    private val deletedCells: MutableMap<View, Boolean> = java.util.Collections.synchronizedMap(java.util.WeakHashMap())
    private val cellBindings: MutableMap<View, Pair<Long?, Int>> = java.util.Collections.synchronizedMap(java.util.WeakHashMap())
    private val cellSetMsgCalls: MutableMap<View, Pair<java.lang.reflect.Method, Array<Any?>>> =
        java.util.Collections.synchronizedMap(java.util.WeakHashMap())
    private val rebindingCell = ThreadLocal<Boolean>()
    @Volatile private var lastTouchedMsgKey: String? = null
    private val mainHandler by lazy { android.os.Handler(android.os.Looper.getMainLooper()) }
    private const val KEY_EDIT_HISTORY = "tg_edit_history_v1"
    private val editHistoryMap: MutableMap<String, MutableList<Pair<Long, String>>> =
        java.util.Collections.synchronizedMap(LinkedHashMap())
    private val editHistorySavePending = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var editHistoryLoaded = false
    @Volatile private var cachedDeleteDrawableResId: Int? = null

    private fun loadTelegramDeleteIconDrawable(cell: View, iconSize: Int, iconColor: Int): android.graphics.drawable.Drawable? {
        val res = cell.resources
        val resId = cachedDeleteDrawableResId ?: runCatching {
            val id = res.getIdentifier("msg_delete", "drawable", cell.context.packageName)
            if (id != 0) id else res.getIdentifier("msg_delete_filled", "drawable", cell.context.packageName)
        }.getOrDefault(0).also { cachedDeleteDrawableResId = it }
        if (resId == 0) return null
        return runCatching {
            res.getDrawable(resId, cell.context.theme)?.mutate()?.apply {
                setTint(iconColor)
                setBounds(0, 0, iconSize, iconSize)
            }
        }.getOrNull()
    }

    private fun ensureEditHistoryLoaded(context: Context) {
        if (editHistoryLoaded) return
        editHistoryLoaded = true
        runCatching {
            val raw = TelegramPrefs.init(context).getString(KEY_EDIT_HISTORY, null) ?: return
            val obj = org.json.JSONObject(raw)
            val keys = obj.keys()
            synchronized(editHistoryMap) {
                while (keys.hasNext()) {
                    val key = keys.next()
                    val arr = obj.optJSONArray(key) ?: continue
                    val list = mutableListOf<Pair<Long, String>>()
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        list.add(item.optLong("t", 0L) to item.optString("m", ""))
                    }
                    if (list.isNotEmpty()) editHistoryMap[key] = list
                }
            }
        }
    }

    private fun recordEditVersion(context: Context, key: String, text: String, editDateSec: Int) {
        if (text.isBlank()) return
        ensureEditHistoryLoaded(context)
        val tsMs = if (editDateSec > 0) editDateSec.toLong() * 1000L else System.currentTimeMillis()
        var changed = false
        synchronized(editHistoryMap) {
            val list = editHistoryMap.getOrPut(key) { mutableListOf() }
            val last = list.lastOrNull()
            if (last == null || last.second != text) {
                list.add(tsMs to text)
                while (list.size > 15) list.removeAt(0)
                // Smart pruning: keep edited messages (size >= 2) longer (up to 300),
                // and cap single-version snapshots (unedited) at 150 so storage stays small & fast.
                var editedCount = 0
                var singleCount = 0
                for (entry in editHistoryMap.values) {
                    if (entry.size >= 2) editedCount++ else singleCount++
                }
                if (singleCount > 150 || editedCount > 300) {
                    val iter = editHistoryMap.entries.iterator()
                    while (iter.hasNext() && (singleCount > 150 || editedCount > 300)) {
                        val entry = iter.next()
                        if (entry.value.size < 2 && singleCount > 150) {
                            iter.remove()
                            singleCount--
                        } else if (entry.value.size >= 2 && editedCount > 300) {
                            iter.remove()
                            editedCount--
                        }
                    }
                }
                changed = true
            }
        }
        if (changed && editHistorySavePending.compareAndSet(false, true)) {
            val appCtx = context.applicationContext ?: context
            mainHandler.postDelayed({
                translateExecutor.execute {
                    editHistorySavePending.set(false)
                    runCatching {
                        val json = org.json.JSONObject()
                        synchronized(editHistoryMap) {
                            for ((k, list) in editHistoryMap) {
                                val arr = org.json.JSONArray()
                                for ((t, m) in list) {
                                    arr.put(org.json.JSONObject().put("t", t).put("m", m))
                                }
                                json.put(k, arr)
                            }
                        }
                        TelegramPrefs.init(appCtx).edit().putString(KEY_EDIT_HISTORY, json.toString()).apply()
                    }
                }
            }, 1500L)
        }
    }

    private fun getEditHistory(context: Context, key: String): List<Pair<Long, String>> {
        ensureEditHistoryLoaded(context)
        return synchronized(editHistoryMap) { editHistoryMap[key]?.toList().orEmpty() }
    }

    private fun getTelegramThemeColor(classLoader: ClassLoader, keyName: String, fallback: Int): Int {
        return runCatching {
            val themeCls = resolveClass(classLoader, "org.telegram.ui.ActionBar.Theme") ?: return fallback
            val keyField = themeCls.declaredFields.firstOrNull { it.name == keyName }
                ?: themeCls.fields.firstOrNull { it.name == keyName }
                ?: return fallback
            keyField.isAccessible = true
            val keyVal = keyField.get(null) ?: return fallback
            val getColor = themeCls.methods.firstOrNull {
                it.name == "getColor" && it.parameterTypes.size == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
            } ?: return fallback
            getColor.invoke(null, keyVal) as? Int ?: fallback
        }.getOrDefault(fallback)
    }

    private fun isColorDark(color: Int): Boolean {
        val r = android.graphics.Color.red(color)
        val g = android.graphics.Color.green(color)
        val b = android.graphics.Color.blue(color)
        return (0.299 * r + 0.587 * g + 0.114 * b) < 128
    }

    /** Builds a WhatsApp/git-style word-level diff comparing [oldText] -> [newText]. */
    private fun buildWordDiffSpan(
        oldText: String,
        newText: String,
        baseTextColor: Int,
        darkBg: Boolean,
    ): CharSequence {
        val tokenRegex = Regex("""[\p{L}\p{N}_]+|\s+|[^\p{L}\p{N}_\s]""")
        val a = tokenRegex.findAll(oldText).map { it.value }.toList()
        val b = tokenRegex.findAll(newText).map { it.value }.toList()
        val n = a.size
        val m = b.size
        // Guard against huge messages slowing down UI thread.
        if (n * m > 25_000) return newText
        val dp = Array(n + 1) { IntArray(m + 1) }
        for (i in n - 1 downTo 0) {
            for (j in m - 1 downTo 0) {
                dp[i][j] = if (a[i] == b[j]) dp[i + 1][j + 1] + 1
                else maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
        val addedBg = if (darkBg) android.graphics.Color.argb(65, 46, 204, 113) else android.graphics.Color.argb(55, 39, 174, 96)
        val addedFg = if (darkBg) android.graphics.Color.rgb(125, 232, 165) else android.graphics.Color.rgb(20, 120, 62)
        val removedBg = if (darkBg) android.graphics.Color.argb(65, 231, 76, 60) else android.graphics.Color.argb(45, 214, 48, 49)
        val removedFg = if (darkBg) android.graphics.Color.rgb(255, 138, 128) else android.graphics.Color.rgb(183, 28, 28)

        val ssb = android.text.SpannableStringBuilder()
        var i = 0
        var j = 0
        while (i < n || j < m) {
            when {
                i < n && j < m && a[i] == b[j] -> {
                    val start = ssb.length
                    ssb.append(a[i])
                    ssb.setSpan(android.text.style.ForegroundColorSpan(baseTextColor), start, ssb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    i++
                    j++
                }
                j < m && (i == n || dp[i][j + 1] >= dp[i + 1][j]) -> {
                    val tok = b[j]
                    val start = ssb.length
                    ssb.append(tok)
                    if (tok.isNotBlank()) {
                        ssb.setSpan(android.text.style.BackgroundColorSpan(addedBg), start, ssb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        ssb.setSpan(android.text.style.ForegroundColorSpan(addedFg), start, ssb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    j++
                }
                else -> {
                    val tok = a[i]
                    val start = ssb.length
                    ssb.append(tok)
                    if (tok.isNotBlank()) {
                        ssb.setSpan(android.text.style.BackgroundColorSpan(removedBg), start, ssb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        ssb.setSpan(android.text.style.ForegroundColorSpan(removedFg), start, ssb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                        ssb.setSpan(android.text.style.StrikethroughSpan(), start, ssb.length, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    }
                    i++
                }
            }
        }
        return ssb
    }

    private fun showEditHistoryDialog(
        context: Context,
        classLoader: ClassLoader,
        history: List<Pair<Long, String>>,
        sampleTextColor: Int? = null,
        sampleBgColor: Int? = null,
    ) {
        if (history.size < 2) return
        val df = java.text.SimpleDateFormat("MMM d, h:mm:ss a", java.util.Locale.getDefault())
        mainHandler.post {
            runCatching {
                val isNight = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
                val fallbackBg = sampleBgColor ?: if (isNight) android.graphics.Color.rgb(30, 36, 44) else android.graphics.Color.WHITE
                val bgColor = getTelegramThemeColor(classLoader, "key_dialogBackground", fallbackBg)
                val darkBg = isColorDark(bgColor)
                val fallbackText = sampleTextColor ?: if (darkBg) android.graphics.Color.WHITE else android.graphics.Color.rgb(34, 34, 34)
                val textColor = getTelegramThemeColor(classLoader, "key_dialogTextBlack", fallbackText)
                val subTextColor = getTelegramThemeColor(
                    classLoader,
                    "key_dialogTextGray2",
                    if (darkBg) android.graphics.Color.argb(170, 255, 255, 255) else android.graphics.Color.argb(150, 0, 0, 0),
                )
                val accentColor = getTelegramThemeColor(
                    classLoader,
                    "key_dialogButton",
                    if (darkBg) android.graphics.Color.rgb(100, 181, 246) else android.graphics.Color.rgb(33, 150, 243),
                )
                val cardColor = if (darkBg) {
                    android.graphics.Color.argb(28, 255, 255, 255)
                } else {
                    android.graphics.Color.argb(12, 0, 0, 0)
                }

                val density = context.resources.displayMetrics.density
                fun dp(v: Float) = (v * density).toInt()

                val root = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    setPadding(dp(20f), dp(18f), dp(20f), dp(10f))
                    background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(bgColor)
                        cornerRadius = dp(18f).toFloat()
                    }
                }

                val headerRow = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.HORIZONTAL
                    gravity = android.view.Gravity.CENTER_VERTICAL
                }
                val titleTv = android.widget.TextView(context).apply {
                    text = "Edit History"
                    setTextColor(textColor)
                    textSize = 18f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    layoutParams = android.widget.LinearLayout.LayoutParams(
                        0,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        1f,
                    )
                }
                var showDiff = true
                val diffPill = android.widget.TextView(context).apply {
                    textSize = 12f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
                }
                fun updateDiffPill() {
                    diffPill.text = if (showDiff) "Changes: ON" else "Changes: OFF"
                    diffPill.setTextColor(if (showDiff) android.graphics.Color.WHITE else subTextColor)
                    diffPill.background = android.graphics.drawable.GradientDrawable().apply {
                        setColor(if (showDiff) accentColor else cardColor)
                        cornerRadius = dp(14f).toFloat()
                    }
                }
                updateDiffPill()
                headerRow.addView(titleTv)
                headerRow.addView(diffPill)
                root.addView(headerRow)

                val subtitleTv = android.widget.TextView(context).apply {
                    text = "${history.size} versions"
                    setTextColor(subTextColor)
                    textSize = 12.5f
                    setPadding(0, dp(2f), 0, dp(12f))
                }
                root.addView(subtitleTv)

                val scroll = android.widget.ScrollView(context).apply {
                    isVerticalScrollBarEnabled = false
                }
                val listCol = android.widget.LinearLayout(context).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                }

                val reversed = history.asReversed()
                fun renderCards() {
                    listCol.removeAllViews()
                    reversed.forEachIndexed { idx, (ts, msgText) ->
                        val label = when {
                            idx == 0 -> "Latest"
                            idx == reversed.lastIndex -> "Original"
                            else -> "Version ${reversed.size - idx}"
                        }
                        val card = android.widget.LinearLayout(context).apply {
                            orientation = android.widget.LinearLayout.VERTICAL
                            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
                            background = android.graphics.drawable.GradientDrawable().apply {
                                setColor(cardColor)
                                cornerRadius = dp(12f).toFloat()
                            }
                            layoutParams = android.widget.LinearLayout.LayoutParams(
                                android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                                android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                            ).apply {
                                bottomMargin = if (idx != reversed.lastIndex) dp(8f) else 0
                            }
                        }

                        val header = android.widget.LinearLayout(context).apply {
                            orientation = android.widget.LinearLayout.HORIZONTAL
                            gravity = android.view.Gravity.CENTER_VERTICAL
                        }
                        val badge = android.widget.TextView(context).apply {
                            this.text = if (ts > 0L) "$label • ${df.format(java.util.Date(ts))}" else label
                            setTextColor(if (idx == 0) accentColor else subTextColor)
                            textSize = 11.5f
                            setTypeface(typeface, if (idx == 0) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
                        }
                        header.addView(
                            badge,
                            android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
                        )
                        card.addView(header)

                        val msgTv = android.widget.TextView(context).apply {
                            val prev = reversed.getOrNull(idx + 1)?.second
                            this.text = if (showDiff && prev != null) {
                                buildWordDiffSpan(prev, msgText, textColor, darkBg)
                            } else {
                                msgText
                            }
                            setTextColor(textColor)
                            textSize = 14.5f
                            setPadding(0, dp(4f), 0, 0)
                            setTextIsSelectable(true)
                        }
                        card.addView(msgTv)
                        listCol.addView(card)
                    }
                }
                diffPill.setOnClickListener {
                    showDiff = !showDiff
                    updateDiffPill()
                    renderCards()
                }
                renderCards()

                scroll.addView(listCol)
                val maxH = (context.resources.displayMetrics.heightPixels * 0.55f).toInt()
                root.addView(
                    scroll,
                    android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        if (reversed.size > 4) height = maxH
                    },
                )

                val closeBtn = android.widget.TextView(context).apply {
                    text = "Close"
                    setTextColor(accentColor)
                    textSize = 14f
                    setTypeface(typeface, android.graphics.Typeface.BOLD)
                    gravity = android.view.Gravity.END
                    setPadding(dp(16f), dp(14f), dp(4f), dp(8f))
                }
                root.addView(
                    closeBtn,
                    android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                    ),
                )

                val dialog = android.app.Dialog(context).apply {
                    requestWindowFeature(android.view.Window.FEATURE_NO_TITLE)
                    setContentView(root)
                    window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
                    window?.setLayout(
                        (context.resources.displayMetrics.widthPixels * 0.88f).toInt(),
                        android.view.WindowManager.LayoutParams.WRAP_CONTENT,
                    )
                }
                closeBtn.setOnClickListener { dialog.dismiss() }
                dialog.show()
            }
        }
    }

    private fun stripSpoilersFromMessage(msgObj: Any?, owner: Any?, classLoader: ClassLoader) {
        if (owner != null) {
            runCatching {
                val media = XposedHelpers.getObjectField(owner, "media")
                if (media != null) {
                    runCatching { XposedHelpers.setBooleanField(media, "spoiler", false) }
                }
                val entities = XposedHelpers.getObjectField(owner, "entities") as? java.util.List<*>
                if (entities != null) {
                    val spoilerCls = resolveClass(classLoader, "org.telegram.tgnet.TLRPC\$TL_messageEntitySpoiler")
                    val iter = entities.iterator()
                    while (iter.hasNext()) {
                        val ent = iter.next() ?: continue
                        if ((spoilerCls != null && spoilerCls.isInstance(ent)) ||
                            ent.javaClass.simpleName.contains("Spoiler", ignoreCase = true)
                        ) {
                            iter.remove()
                        }
                    }
                }
            }
        }
        if (msgObj != null) {
            runCatching { XposedHelpers.setBooleanField(msgObj, "isMediaSpoilersRevealed", true) }
            runCatching { XposedHelpers.setBooleanField(msgObj, "isMediaSpoilersRevealedInSharedMedia", true) }
            runCatching { XposedHelpers.setBooleanField(msgObj, "hasMediaSpoilers", false) }
            // Also clear any baked-in SpoilerEffect / TextStyleSpan spoiler flags on messageText.
            runCatching {
                val text = XposedHelpers.getObjectField(msgObj, "messageText")
                if (text is android.text.Spannable) {
                    val spans = text.getSpans(0, text.length, Any::class.java)
                    for (span in spans) {
                        val name = span.javaClass.name
                        if (name.contains("Spoiler", ignoreCase = true)) {
                            text.removeSpan(span)
                        } else if (name.endsWith("TextStyleSpan")) {
                            runCatching {
                                val runObj = XposedHelpers.getObjectField(span, "style")
                                if (runObj != null) {
                                    val flags = XposedHelpers.getIntField(runObj, "flags")
                                    // TEXT_STYLE_SPOILER = 256 in Telegram
                                    if ((flags and 256) != 0) {
                                        XposedHelpers.setIntField(runObj, "flags", flags and 256.inv())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun refreshVisibleDeletedCells() {
        mainHandler.post {
            val snapshot = synchronized(cellBindings) { cellBindings.entries.map { it.key to it.value } }
            for ((cell, binding) in snapshot) {
                val wasDeleted = deletedCells[cell] == true
                val deleted = (TelegramFeatureState.antiDelete || TelegramFeatureState.antiDisappearing) &&
                    isDeletedMessage(binding.first, binding.second)
                deletedCells[cell] = deleted
                val targetAlpha = if (deleted) 0.50f else 1f
                if (cell.alpha != targetAlpha) cell.alpha = targetAlpha
                if (deleted && !wasDeleted) {
                    val saved = cellSetMsgCalls[cell]
                    if (saved != null) {
                        rebindingCell.set(true)
                        try {
                            runCatching { saved.first.invoke(cell, *saved.second) }
                        } finally {
                            rebindingCell.remove()
                        }
                    }
                    cell.requestLayout()
                    (cell.parent as? View)?.invalidate()
                }
                cell.invalidate()
            }
        }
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

    private fun extractMessageOwner(msgObj: Any): Any? {
        runCatching { XposedHelpers.getObjectField(msgObj, "messageOwner") }.getOrNull()?.let { return it }
        var cls: Class<*>? = msgObj.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                if (f.type.name.contains("Message") && !f.type.isPrimitive) {
                    f.isAccessible = true
                    val v = runCatching { f.get(msgObj) }.getOrNull() ?: continue
                    val hasId = runCatching { XposedHelpers.getIntField(v, "id") }.isSuccess
                    val hasNf = runCatching { XposedHelpers.getBooleanField(v, "noforwards") }.isSuccess
                    if (hasId && hasNf) return v
                }
            }
            cls = cls.superclass
        }
        return null
    }

    private fun isRestrictedMsg(classLoader: ClassLoader, msgObj: Any): Boolean {
        val owner = extractMessageOwner(msgObj) ?: return false
        if (runCatching { XposedHelpers.getBooleanField(owner, "noforwards") }.getOrDefault(false)) return true
        val dialogId = extractDialogId(owner) ?: 0L
        if (dialogId != 0L && (dialogId in restrictedChatIds || -dialogId in restrictedChatIds)) return true
        if (dialogId < 0L) {
            val mcCls = resolveClass(classLoader, "org.telegram.messenger.MessagesController")
            val chat = runCatching {
                val getInst = mcCls?.declaredMethods?.firstOrNull {
                    java.lang.reflect.Modifier.isStatic(it.modifiers) && it.returnType == mcCls &&
                        it.parameterTypes.size == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
                }
                val mc = getInst?.invoke(null, 0)
                val getChat = mcCls?.declaredMethods?.firstOrNull {
                    !java.lang.reflect.Modifier.isStatic(it.modifiers) && it.parameterTypes.size == 1 &&
                        (it.parameterTypes[0] == java.lang.Long::class.java || it.parameterTypes[0] == Long::class.javaPrimitiveType) &&
                        it.returnType.name.contains("Chat")
                }
                getChat?.invoke(mc, -dialogId)
            }.getOrNull()
            if (chat != null && runCatching { XposedHelpers.getBooleanField(chat, "noforwards") }.getOrDefault(false)) {
                restrictedChatIds.add(-dialogId)
                restrictedChatIds.add(dialogId)
                return true
            }
        }
        return false
    }

    private fun hookForwardAsCopy(classLoader: ClassLoader, appContext: Context) {
        val smhCls = resolveClass(classLoader, "org.telegram.messenger.SendMessagesHelper")
        if (smhCls == null) {
            PatcherLog.state { "Telegram: class missing: org.telegram.messenger.SendMessagesHelper (forwardAsCopy)" }
            return
        }
        val msgObjCls = resolveClass(classLoader, "org.telegram.messenger.MessageObject")
        val fwdMethods = smhCls.declaredMethods.filter { m ->
            val p = m.parameterTypes
            !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                m.returnType == Int::class.javaPrimitiveType &&
                p.size >= 6 &&
                p[0] == ArrayList::class.java &&
                p[1] == Long::class.javaPrimitiveType &&
                p[2] == Boolean::class.javaPrimitiveType &&
                p[3] == Boolean::class.javaPrimitiveType
        }
        if (fwdMethods.isEmpty()) {
            PatcherLog.state { "Telegram: method missing: ${smhCls.name}#sendMessage(forward)" }
            return
        }
        for (m in fwdMethods) {
            XposedBridge.hookMethod(
                m,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (bypassForwardCopy.get() == true || !TelegramFeatureState.allowContentSaving) return
                        @Suppress("UNCHECKED_CAST")
                        val messages = param.args.getOrNull(0) as? ArrayList<Any> ?: return
                        if (messages.isEmpty()) return
                        val peer = param.args.getOrNull(1) as? Long ?: return
                        val hideCaption = param.args.getOrNull(3) as? Boolean ?: false
                        val notify = param.args.getOrNull(4) as? Boolean ?: true
                        val scheduleDate = param.args.getOrNull(5) as? Int ?: 0
                        val scheduleRepeat = param.args.getOrNull(6) as? Int ?: 0
                        val replyToTopMsg = if (msgObjCls != null) {
                            param.args.drop(6).firstOrNull { it != null && msgObjCls.isInstance(it) }
                        } else null

                        val restricted = ArrayList<Any>()
                        val normal = ArrayList<Any>()
                        for (msg in messages) {
                            if (isRestrictedMsg(classLoader, msg)) restricted.add(msg) else normal.add(msg)
                        }
                        if (restricted.isEmpty()) return

                        if (normal.isNotEmpty()) {
                            val origArgs = param.args.clone()
                            origArgs[0] = normal
                            bypassForwardCopy.set(true)
                            try {
                                (param.method as Method).invoke(param.thisObject, *origArgs)
                            } finally {
                                bypassForwardCopy.set(false)
                            }
                        }

                        val account = runCatching { XposedHelpers.getIntField(param.thisObject, "currentAccount") }.getOrDefault(0)
                        for (msg in restricted) {
                            sendRestrictedCopy(
                                classLoader, appContext, param.thisObject, account, msg,
                                peer, hideCaption, notify, scheduleDate, scheduleRepeat, replyToTopMsg,
                            )
                        }
                        param.result = 0
                    }
                },
            )
            PatcherLog.state { "Telegram: hooked SendMessagesHelper.forwardAsCopy -> ${smhCls.name}#${m.name}" }
        }
        val pPhoto = smhCls.declaredMethods.firstOrNull { m ->
            val p = m.parameterTypes
            java.lang.reflect.Modifier.isStatic(m.modifiers) && p.size >= 18 && !p[0].isPrimitive && p[1] == String::class.java && p[3] == android.net.Uri::class.java && p[4] == Long::class.javaPrimitiveType
        }
        val pDoc = smhCls.declaredMethods.firstOrNull { m ->
            val p = m.parameterTypes
            java.lang.reflect.Modifier.isStatic(m.modifiers) && p.size >= 12 && !p[0].isPrimitive && p[1] == String::class.java && p[2] == String::class.java && p[3] == android.net.Uri::class.java && p[4] == String::class.java && p[5] == String::class.java && p[6] == Long::class.javaPrimitiveType
        }
        PatcherLog.state { "Telegram: forwardAsCopy methods prepPhoto=${pPhoto?.name} prepDoc=${pDoc?.name} accHint=${(pPhoto ?: pDoc)?.parameterTypes?.getOrNull(0)?.name}" }
    }

    private fun getAccountInstance(classLoader: ClassLoader, account: Int, hintCls: Class<*>? = null): Any? {
        val accCls = hintCls ?: resolveClass(classLoader, "org.telegram.messenger.AccountInstance") ?: return null
        val getInst = accCls.declaredMethods.firstOrNull {
            java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                it.returnType == accCls &&
                it.parameterTypes.size == 1 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType
        } ?: return null
        return runCatching { getInst.invoke(null, account) }.getOrNull()
    }

    private fun invokeSendTextCopy(
        classLoader: ClassLoader,
        smh: Any,
        text: String,
        peer: Long,
        replyToTopMsg: Any?,
        webPage: Any?,
        entities: ArrayList<*>?,
        notify: Boolean,
        scheduleDate: Int,
        scheduleRepeat: Int,
    ): Boolean {
        val smhCls = smh.javaClass
        val paramsCls = smhCls.declaredClasses.firstOrNull { c ->
            c.declaredMethods.any { m ->
                val p = m.parameterTypes
                java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                    p.size in 8..20 &&
                    p[0] == String::class.java &&
                    p[1] == Long::class.javaPrimitiveType &&
                    m.returnType == c
            }
        } ?: smhCls.declaredMethods.firstNotNullOfOrNull { m ->
            if (java.lang.reflect.Modifier.isStatic(m.modifiers) || m.returnType != Void.TYPE || m.parameterTypes.size != 1) {
                null
            } else {
                val cand = m.parameterTypes[0]
                val hasFactory = cand.declaredMethods.any { fm ->
                    val fp = fm.parameterTypes
                    java.lang.reflect.Modifier.isStatic(fm.modifiers) &&
                        fp.size in 8..20 &&
                        fp[0] == String::class.java &&
                        fp[1] == Long::class.javaPrimitiveType &&
                        cand.isAssignableFrom(fm.returnType)
                }
                if (hasFactory) cand else null
            }
        } ?: XposedHelpers.findClassIfExists("org.telegram.messenger.SendMessagesHelper\$SendMessageParams", classLoader)

        if (paramsCls == null) {
            PatcherLog.state { "Telegram: forwardAsCopy text paramsCls=null" }
            return false
        }

        val ofMethod = paramsCls.declaredMethods.firstOrNull { m ->
            val p = m.parameterTypes
            java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                paramsCls.isAssignableFrom(m.returnType) &&
                p.size in 8..20 &&
                p[0] == String::class.java &&
                p[1] == Long::class.javaPrimitiveType
        }
        if (ofMethod == null) {
            PatcherLog.state { "Telegram: forwardAsCopy text ofMethod=null on ${paramsCls.name}" }
            return false
        }

        val pt = ofMethod.parameterTypes
        val args = arrayOfNulls<Any>(pt.size)
        args[0] = text
        args[1] = peer
        var boolIdx = 0
        var intIdx = 0
        var msgObjAssigned = false
        for (i in 2 until pt.size) {
            val t = pt[i]
            when {
                t == Boolean::class.javaPrimitiveType -> {
                    args[i] = when (boolIdx++) {
                        0 -> webPage != null
                        1 -> notify
                        else -> false
                    }
                }
                t == Int::class.javaPrimitiveType -> {
                    args[i] = if (intIdx++ == 0) scheduleDate else scheduleRepeat
                }
                t == ArrayList::class.java -> args[i] = entities
                webPage != null && t.isInstance(webPage) -> args[i] = webPage
                replyToTopMsg != null && !msgObjAssigned && t.isInstance(replyToTopMsg) -> {
                    args[i] = replyToTopMsg
                    msgObjAssigned = true
                }
            }
        }
        val params = runCatching {
            ofMethod.isAccessible = true
            ofMethod.invoke(null, *args)
        }.getOrNull() ?: return false

        val sendMethod = smhCls.declaredMethods.firstOrNull { m ->
            !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                m.returnType == Void.TYPE &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == paramsCls
        } ?: return false

        return runCatching {
            sendMethod.isAccessible = true
            sendMethod.invoke(smh, params)
            true
        }.getOrDefault(false)
    }

    private fun ensureFileExtension(appContext: Context, file: java.io.File, document: Any?): java.io.File {
        if (document == null) return file
        val docName = runCatching {
            XposedHelpers.getObjectField(document, "file_name_fixed") as? String
        }.getOrNull()?.takeIf { it.contains('.') } ?: runCatching {
            val attrs = XposedHelpers.getObjectField(document, "attributes") as? List<*>
            attrs?.firstNotNullOfOrNull { attr ->
                attr?.let { runCatching { XposedHelpers.getObjectField(it, "file_name") as? String }.getOrNull() }
            }
        }.getOrNull()?.takeIf { it.contains('.') }
        if (docName.isNullOrBlank()) return file
        val ext = docName.substringAfterLast('.', "").lowercase()
        if (ext.isEmpty() || file.name.lowercase().endsWith(".$ext")) return file
        val outDir = java.io.File(appContext.cacheDir, "nf_fwd").apply { mkdirs() }
        val safeName = docName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outFile = java.io.File(outDir, safeName)
        return runCatching {
            if (!outFile.exists() || outFile.length() != file.length()) {
                file.copyTo(outFile, overwrite = true)
            }
            outFile
        }.getOrDefault(file)
    }

    private fun sendMediaFileCopy(
        classLoader: ClassLoader,
        appContext: Context,
        account: Int,
        file: java.io.File,
        isPhoto: Boolean,
        isVideo: Boolean,
        mime: String?,
        peer: Long,
        replyToTopMsg: Any?,
        caption: String?,
        entities: ArrayList<*>?,
        notify: Boolean,
        scheduleDate: Int,
        scheduleRepeat: Int,
    ): Boolean {
        val smhCls = resolveClass(classLoader, "org.telegram.messenger.SendMessagesHelper") ?: return false
        val prepPhoto = smhCls.declaredMethods
            .filter { m ->
                val p = m.parameterTypes
                java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                    p.size >= 18 &&
                    !p[0].isPrimitive &&
                    p[1] == String::class.java &&
                    p[3] == android.net.Uri::class.java &&
                    p[4] == Long::class.javaPrimitiveType
            }
            .maxByOrNull { it.parameterTypes.size }
        val prepDoc = smhCls.declaredMethods.firstOrNull { m ->
            val p = m.parameterTypes
            java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                p.size >= 12 &&
                !p[0].isPrimitive &&
                p[1] == String::class.java &&
                p[2] == String::class.java &&
                p[3] == android.net.Uri::class.java &&
                p[4] == String::class.java &&
                p[5] == String::class.java &&
                p[6] == Long::class.javaPrimitiveType
        }
        val prepMedia = smhCls.declaredMethods
            .filter { m ->
                val p = m.parameterTypes
                java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                    p.size >= 18 &&
                    !p[0].isPrimitive &&
                    p[1] == ArrayList::class.java &&
                    p[2] == Long::class.javaPrimitiveType
            }
            .maxByOrNull { it.parameterTypes.size }
        val accHint = prepPhoto?.parameterTypes?.getOrNull(0)
            ?: prepDoc?.parameterTypes?.getOrNull(0)
            ?: prepMedia?.parameterTypes?.getOrNull(0)
        val accInst = getAccountInstance(classLoader, account, accHint)
        if (accInst == null) {
            PatcherLog.state { "Telegram: forwardAsCopy accInst=null (hint=${accHint?.name})" }
            return false
        }
        val absPath = file.absolutePath

        if (isPhoto) {
            if (prepPhoto != null) {
                val pt = prepPhoto.parameterTypes
                val args = arrayOfNulls<Any>(pt.size)
                args[0] = accInst
                args[1] = absPath
                if (pt[2] == String::class.java) args[2] = absPath
                var boolIdx = 0
                var intIdx = 0
                var strAfter4 = 0
                var msgAssigned = false
                for (i in 4 until pt.size) {
                    val t = pt[i]
                    when {
                        t == Long::class.javaPrimitiveType -> args[i] = if (i == 4) peer else 0L
                        t == String::class.java -> {
                            args[i] = if (strAfter4++ == 0) caption else null
                        }
                        t == ArrayList::class.java -> args[i] = entities
                        t == Boolean::class.javaPrimitiveType -> {
                            args[i] = if (boolIdx++ == 0) notify else false
                        }
                        t == Int::class.javaPrimitiveType -> {
                            args[i] = when (intIdx++) {
                                0 -> scheduleDate
                                1 -> scheduleRepeat
                                else -> 0
                            }
                        }
                        replyToTopMsg != null && !msgAssigned && t.isInstance(replyToTopMsg) -> {
                            args[i] = replyToTopMsg
                            msgAssigned = true
                        }
                    }
                }
                if (runCatching {
                        prepPhoto.isAccessible = true
                        prepPhoto.invoke(null, *args)
                    }.isSuccess
                ) return true
            }
        }

        if (isVideo) {
            if (!smiResolved) {
                smiResolved = true
                val literalSmi = smhCls.declaredClasses.firstOrNull { c ->
                    runCatching {
                        c.getDeclaredField("path")
                        c.getDeclaredField("isVideo")
                    }.isSuccess
                } ?: XposedHelpers.findClassIfExists("org.telegram.messenger.SendMessagesHelper\$SendingMediaInfo", classLoader)
                if (literalSmi != null) {
                    smiClsCached = literalSmi
                    smiPathField = "path"
                    smiOrigPathField = "originalPath"
                    smiCaptionField = "caption"
                    smiEntitiesField = "entities"
                    smiIsVideoField = "isVideo"
                } else if (prepPhoto != null) {
                    // Resolve R8 SendingMediaInfo (inner or flattened) & fields via prepPhoto's written fields
                    runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val prepMethodInfo = bridge.findMethod {
                                matcher {
                                    declaredClass = smhCls.name
                                    name = prepPhoto.name
                                    paramCount = prepPhoto.parameterTypes.size
                                }
                            }.firstOrNull()
                            if (prepMethodInfo != null) {
                                // Group written String fields by declaring class (excluding SendMessagesHelper itself)
                                val byClass = LinkedHashMap<String, MutableList<String>>()
                                val listByClass = LinkedHashMap<String, String>()
                                for (uf in prepMethodInfo.usingFields) {
                                    val fld = uf.field
                                    if (fld.declaredClassName == smhCls.name || fld.declaredClassName.startsWith("android.") || fld.declaredClassName.startsWith("java.")) continue
                                    if (fld.typeName == "java.lang.String") {
                                        val list = byClass.getOrPut(fld.declaredClassName) { mutableListOf() }
                                        if (fld.name !in list) list.add(fld.name)
                                    } else if (fld.typeName == "java.util.ArrayList" && fld.declaredClassName !in listByClass) {
                                        listByClass[fld.declaredClassName] = fld.name
                                    }
                                }
                                val smiEntry = byClass.entries.maxByOrNull { it.value.size }
                                val smiClsName = smiEntry?.key
                                val candidate = smiClsName?.let { XposedHelpers.findClassIfExists(it, classLoader) }
                                if (candidate != null && smiEntry != null) {
                                    smiClsCached = candidate
                                    smiPathField = smiEntry.value.getOrNull(0)
                                    smiOrigPathField = smiEntry.value.getOrNull(1)
                                    smiCaptionField = smiEntry.value.getOrNull(2)
                                    smiEntitiesField = listByClass[candidate.name]
                                    if (prepMedia != null) {
                                        val pmInfo = bridge.findMethod {
                                            matcher {
                                                declaredClass = smhCls.name
                                                name = prepMedia.name
                                                paramCount = prepMedia.parameterTypes.size
                                            }
                                        }.firstOrNull()
                                        val boolFields = pmInfo?.usingFields
                                            ?.filter { it.field.declaredClassName == candidate.name && it.field.typeName == "boolean" }
                                            ?.map { it.field.name }
                                            ?.distinct()
                                            .orEmpty()
                                        smiIsVideoField = boolFields.firstOrNull()
                                            ?: candidate.declaredFields.firstOrNull { !java.lang.reflect.Modifier.isStatic(it.modifiers) && it.type == Boolean::class.javaPrimitiveType }?.name
                                    }
                                    PatcherLog.state {
                                        "Telegram: resolved SendingMediaInfo=${candidate.name} path=$smiPathField orig=$smiOrigPathField cap=$smiCaptionField ent=$smiEntitiesField vid=$smiIsVideoField"
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val smiCls = smiClsCached
            if (smiCls != null && prepMedia != null && !smiPathField.isNullOrBlank()) {
                val smi = runCatching {
                    smiCls.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
                }.getOrElse {
                    runCatching {
                        val ctor = smiCls.declaredConstructors.minByOrNull { c -> c.parameterTypes.size }
                        if (ctor != null) {
                            ctor.isAccessible = true
                            val cArgs = Array<Any?>(ctor.parameterTypes.size) { idx ->
                                when (ctor.parameterTypes[idx]) {
                                    Boolean::class.javaPrimitiveType -> false
                                    Int::class.javaPrimitiveType -> 0
                                    Long::class.javaPrimitiveType -> 0L
                                    Float::class.javaPrimitiveType -> 0f
                                    Double::class.javaPrimitiveType -> 0.0
                                    else -> null
                                }
                            }
                            ctor.newInstance(*cArgs)
                        } else null
                    }.getOrNull()
                }
                if (smi == null) {
                    PatcherLog.state { "Telegram: forwardAsCopy smi instantiation failed for ${smiCls.name}" }
                } else {
                    runCatching { XposedHelpers.setObjectField(smi, smiPathField!!, absPath) }
                    smiOrigPathField?.let { f -> runCatching { XposedHelpers.setObjectField(smi, f, absPath) } }
                    smiIsVideoField?.let { f -> runCatching { XposedHelpers.setBooleanField(smi, f, true) } }
                    if (!caption.isNullOrEmpty()) smiCaptionField?.let { f -> runCatching { XposedHelpers.setObjectField(smi, f, caption) } }
                    if (!entities.isNullOrEmpty()) smiEntitiesField?.let { f -> runCatching { XposedHelpers.setObjectField(smi, f, entities) } }
                    val list = ArrayList<Any>(1).apply { add(smi) }
                    val pt = prepMedia.parameterTypes
                    val args = arrayOfNulls<Any>(pt.size)
                    args[0] = accInst
                    args[1] = list
                    args[2] = peer
                    var boolIdx = 0
                    var intIdx = 0
                    var msgAssigned = false
                    for (i in 3 until pt.size) {
                        val t = pt[i]
                        when {
                            t == Long::class.javaPrimitiveType -> args[i] = 0L
                            t == Boolean::class.javaPrimitiveType -> {
                                args[i] = if (boolIdx++ == 2) notify else false
                            }
                            t == Int::class.javaPrimitiveType -> {
                                args[i] = when (intIdx++) {
                                    0 -> scheduleDate
                                    1 -> scheduleRepeat
                                    else -> 0
                                }
                            }
                            replyToTopMsg != null && !msgAssigned && t.isInstance(replyToTopMsg) -> {
                                args[i] = replyToTopMsg
                                msgAssigned = true
                            }
                        }
                    }
                    val receiver = if (java.lang.reflect.Modifier.isStatic(prepMedia.modifiers)) {
                        null
                    } else {
                        runCatching {
                            smhCls.declaredMethods.firstOrNull {
                                java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                                    it.returnType == smhCls &&
                                    it.parameterTypes.size == 1 &&
                                    it.parameterTypes[0] == Int::class.javaPrimitiveType
                            }?.invoke(null, 0)
                        }.getOrNull()
                    }
                    val invoked = runCatching {
                        prepMedia.isAccessible = true
                        prepMedia.invoke(receiver, *args)
                    }.onFailure {
                        PatcherLog.error(it) { "Telegram: forwardAsCopy prepareSendingMedia invoke failed" }
                    }
                    if (invoked.isSuccess) {
                        PatcherLog.state { "Telegram: forwardAsCopy sent via prepareSendingMedia (${prepMedia.name}) file=$absPath" }
                        return true
                    }
                }
            }
            PatcherLog.state { "Telegram: forwardAsCopy video fallback to prepDoc smiCls=${smiCls?.name} pathF=$smiPathField prepMedia=${prepMedia?.name}" }
        }

        if (prepDoc == null) {
            PatcherLog.state { "Telegram: forwardAsCopy prepDoc=null" }
            return false
        }
        val pt = prepDoc.parameterTypes
        val args = arrayOfNulls<Any>(pt.size)
        args[0] = accInst
        args[1] = absPath
        args[2] = absPath
        args[4] = caption
        args[5] = mime ?: "application/octet-stream"
        args[6] = peer
        var boolIdx = 0
        var msgAssigned = false
        for (i in 7 until pt.size) {
            val t = pt[i]
            when {
                t == Boolean::class.javaPrimitiveType -> args[i] = if (boolIdx++ == 0) notify else false
                t == Int::class.javaPrimitiveType -> args[i] = 0
                replyToTopMsg != null && !msgAssigned && t.isInstance(replyToTopMsg) -> {
                    args[i] = replyToTopMsg
                    msgAssigned = true
                }
            }
        }
        return runCatching {
            prepDoc.isAccessible = true
            prepDoc.invoke(null, *args)
            true
        }.getOrDefault(false)
    }

    private fun sendRestrictedCopy(
        classLoader: ClassLoader,
        appContext: Context,
        smh: Any,
        account: Int,
        msgObj: Any,
        peer: Long,
        hideCaption: Boolean,
        notify: Boolean,
        scheduleDate: Int,
        scheduleRepeat: Int,
        replyToTopMsg: Any?,
    ) {
        val owner = extractMessageOwner(msgObj) ?: return
        val media = runCatching { XposedHelpers.getObjectField(owner, "media") }.getOrNull()
        val rawText = runCatching { XposedHelpers.getObjectField(owner, "message") as? String }.getOrNull()
        val rawEntities = runCatching { XposedHelpers.getObjectField(owner, "entities") as? ArrayList<*> }.getOrNull()
        val photo = media?.let { runCatching { XposedHelpers.getObjectField(it, "photo") }.getOrNull() }
        val document = media?.let { runCatching { XposedHelpers.getObjectField(it, "document") }.getOrNull() }
        val webPage = media?.let { runCatching { XposedHelpers.getObjectField(it, "webpage") }.getOrNull() }

        val hasPhoto = photo != null && runCatching { XposedHelpers.getLongField(photo, "id") }.getOrDefault(0L) != 0L
        val hasDoc = document != null && runCatching { XposedHelpers.getLongField(document, "id") }.getOrDefault(0L) != 0L

        if (!hasPhoto && !hasDoc) {
            if (!rawText.isNullOrEmpty()) {
                val sent = invokeSendTextCopy(classLoader, smh, rawText, peer, replyToTopMsg, webPage, rawEntities, notify, scheduleDate, scheduleRepeat)
                PatcherLog.state { "Telegram: forwardAsCopy text sent=$sent len=${rawText.length}" }
            }
            return
        }

        val caption = if (hideCaption) null else rawText
        val entities = if (hideCaption) null else rawEntities
        val flCls = resolveClass(classLoader, "org.telegram.messenger.FileLoader")
        val flInst = flCls?.declaredMethods?.firstOrNull {
            java.lang.reflect.Modifier.isStatic(it.modifiers) && it.returnType == flCls &&
                it.parameterTypes.size == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
        }?.let { runCatching { it.invoke(null, account) }.getOrNull() }

        val msgCls = resolveClass(classLoader, "org.telegram.tgnet.TLRPC\$Message")
        val getPathToMsg = flCls?.declaredMethods?.firstOrNull {
            it.returnType == java.io.File::class.java && it.parameterTypes.size == 1 &&
                msgCls != null && it.parameterTypes[0] == msgCls
        }
        val getPathToAttach = flCls?.declaredMethods?.firstOrNull {
            it.returnType == java.io.File::class.java && it.parameterTypes.size == 1 &&
                !it.parameterTypes[0].isPrimitive &&
                it.parameterTypes[0] != String::class.java &&
                it.parameterTypes[0] != msgCls
        }
        fun resolveTargetFile(): java.io.File? {
            val f1 = runCatching { getPathToMsg?.invoke(flInst, owner) as? java.io.File }.getOrNull()
            if (f1 != null && f1.absolutePath != "/" && f1.name.isNotEmpty()) return f1
            if (hasDoc && document != null) {
                val f2 = runCatching { getPathToAttach?.invoke(flInst, document) as? java.io.File }.getOrNull()
                if (f2 != null && f2.absolutePath != "/" && f2.name.isNotEmpty()) return f2
            }
            return f1
        }
        val existingFile = resolveTargetFile()
        val expectedSize = if (hasDoc) {
            runCatching { (XposedHelpers.getObjectField(document, "size") as? Number)?.toLong() ?: 0L }.getOrDefault(0L)
        } else 0L
        val mime = if (hasDoc) runCatching { XposedHelpers.getObjectField(document, "mime_type") as? String }.getOrNull() else null
        val isVideoAttr = hasDoc && runCatching {
            val attrs = XposedHelpers.getObjectField(document, "attributes") as? List<*>
            attrs?.any { it?.javaClass?.simpleName?.contains("Video", ignoreCase = true) == true } == true
        }.getOrDefault(false)
        val isVideo = hasDoc && (
            mime?.startsWith("video/") == true ||
                isVideoAttr ||
                existingFile?.name?.lowercase()?.let { it.endsWith(".mp4") || it.endsWith(".mov") || it.endsWith(".mkv") || it.endsWith(".webm") } == true
            )

        val isReady = existingFile != null && existingFile.exists() && existingFile.length() > 0L &&
            (!hasDoc || expectedSize <= 0L || existingFile.length() >= expectedSize)

        if (isReady && existingFile != null) {
            val sendFile = ensureFileExtension(appContext, existingFile, document)
            val sent = sendMediaFileCopy(
                classLoader, appContext, account, sendFile, hasPhoto, isVideo, mime,
                peer, replyToTopMsg, caption, entities, notify, scheduleDate, scheduleRepeat,
            )
            PatcherLog.state { "Telegram: forwardAsCopy immediate sent=$sent file=${sendFile.name}" }
            return
        }

        // Trigger download via FileLoader if not yet on disk, then poll and send
        if (flInst != null && flCls != null) {
            if (hasDoc && document != null) {
                val loadDoc4 = flCls.declaredMethods.firstOrNull { m ->
                    val p = m.parameterTypes
                    !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        p.size == 4 &&
                        p[0].isInstance(document) &&
                        p[2] == Int::class.javaPrimitiveType &&
                        p[3] == Int::class.javaPrimitiveType
                }
                val loadDoc5 = flCls.declaredMethods.firstOrNull { m ->
                    val p = m.parameterTypes
                    !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        p.size == 5 &&
                        p[0].isInstance(document) &&
                        p[3] == Int::class.javaPrimitiveType &&
                        p[4] == Int::class.javaPrimitiveType
                }
                if (loadDoc4 != null) {
                    runCatching { loadDoc4.invoke(flInst, document, msgObj, 1, 0) }
                } else if (loadDoc5 != null) {
                    runCatching { loadDoc5.invoke(flInst, document, null, msgObj, 1, 0) }
                }
                PatcherLog.state { "Telegram: forwardAsCopy download triggered loadDoc4=${loadDoc4?.name} loadDoc5=${loadDoc5?.name} existing=${existingFile?.absolutePath} len=${existingFile?.length()} expected=$expectedSize" }
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                android.widget.Toast.makeText(appContext, "Downloading restricted media to forward...", android.widget.Toast.LENGTH_SHORT).show()
            }
            Thread {
                val deadline = System.currentTimeMillis() + 180_000L
                while (System.currentTimeMillis() < deadline) {
                    val f = resolveTargetFile()
                    val ready = f != null && f.exists() && f.length() > 0L &&
                        (!hasDoc || expectedSize <= 0L || f.length() >= expectedSize)
                    if (ready && f != null) {
                        val sendFile = ensureFileExtension(appContext, f, document)
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            val sent = sendMediaFileCopy(
                                classLoader, appContext, account, sendFile, hasPhoto, isVideo, mime,
                                peer, replyToTopMsg, caption, entities, notify, scheduleDate, scheduleRepeat,
                            )
                            PatcherLog.state { "Telegram: forwardAsCopy polled sent=$sent file=${sendFile.name} len=${sendFile.length()}" }
                        }
                        return@Thread
                    }
                    try { Thread.sleep(500L) } catch (_: InterruptedException) { return@Thread }
                }
                PatcherLog.state { "Telegram: forwardAsCopy poll timeout expected=$expectedSize" }
            }.apply { isDaemon = true }.start()
        }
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
            "org.telegram.PhoneFormat.PhoneFormat" to listOf("PhoneFormats.dat"),
            "org.telegram.messenger.FileLoader" to listOf("create load operation fileName="),
            "org.telegram.messenger.FileLoadOperation" to listOf("upload.getFile"),
            "org.telegram.messenger.FileUploadOperation" to listOf("upload.saveBigFilePart"),
            "org.telegram.messenger.SendMessagesHelper" to listOf("sendMessages", "TL_messages_sendMessage"),
            "org.telegram.messenger.LocaleController" to listOf("formatterDay", "formatterWeek"),
            "org.telegram.messenger.MessageObject" to listOf("TL_messageEmpty"),
            "org.telegram.messenger.TranslateController" to listOf("translating_dialog_languages2"),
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

        // Fallback: resolve MessageObject & ChatActivity via PhotoViewer's 6-arg openPhoto(MessageObject, ChatActivity, long, long, long, PhotoViewerProvider)
        val moKey = "org.telegram.messenger.MessageObject"
        val caKey = "org.telegram.ui.ChatActivity"
        if (resolvedClasses[moKey].isNullOrBlank() || resolvedClasses[caKey].isNullOrBlank()) {
            val pvCls = XposedHelpers.findClassIfExists("org.telegram.ui.PhotoViewer", classLoader)
            val openPhoto = pvCls?.declaredMethods?.firstOrNull { m ->
                val p = m.parameterTypes
                !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                    m.returnType == Boolean::class.javaPrimitiveType &&
                    p.size == 6 &&
                    p[2] == Long::class.javaPrimitiveType &&
                    p[3] == Long::class.javaPrimitiveType &&
                    p[4] == Long::class.javaPrimitiveType
            }
            if (openPhoto != null) {
                val p = openPhoto.parameterTypes
                if (resolvedClasses[moKey].isNullOrBlank()) {
                    resolvedClasses[moKey] = p[0].name
                    prefs.edit().putString(cachePrefix + moKey, p[0].name).apply()
                    PatcherLog.state { "Telegram: resolved $moKey via PhotoViewer -> ${p[0].name}" }
                }
                if (resolvedClasses[caKey].isNullOrBlank()) {
                    resolvedClasses[caKey] = p[1].name
                    prefs.edit().putString(cachePrefix + caKey, p[1].name).apply()
                    PatcherLog.state { "Telegram: resolved $caKey via PhotoViewer -> ${p[1].name}" }
                }
            }
        }

        // Fallback: resolve SendMessagesHelper via unique sendMessage(ArrayList, long, boolean, boolean, ...) signature
        val smhKey = "org.telegram.messenger.SendMessagesHelper"
        if (resolvedClasses[smhKey].isNullOrBlank()) {
            runCatching {
                DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                    val smhFound = bridge.findClass {
                        matcher {
                            methodCount(80..10000)
                            methods {
                                add {
                                    returnType = "int"
                                    paramCount(6..16)
                                }
                            }
                        }
                    }.firstOrNull { info ->
                        val cls = XposedHelpers.findClassIfExists(info.name, classLoader) ?: return@firstOrNull false
                        cls.declaredMethods.any { m ->
                            val p = m.parameterTypes
                            !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                                m.returnType == Int::class.javaPrimitiveType &&
                                p.size >= 6 &&
                                p[0] == ArrayList::class.java &&
                                p[1] == Long::class.javaPrimitiveType &&
                                p[2] == Boolean::class.javaPrimitiveType &&
                                p[3] == Boolean::class.javaPrimitiveType
                        }
                    }?.name
                    if (!smhFound.isNullOrBlank()) {
                        resolvedClasses[smhKey] = smhFound
                        prefs.edit().putString(cachePrefix + smhKey, smhFound).apply()
                        PatcherLog.state { "Telegram: resolved $smhKey via forward sig -> $smhFound" }
                    }
                }
            }
        }

        // Fallback: resolve MessageObject from ChatMessageCell's 6-arg setMessageObject(MessageObject, ...)
        if (resolvedClasses[moKey].isNullOrBlank()) {
            val cmcCls = resolveClass(classLoader, cmcKey)
            val moCls = cmcCls?.declaredMethods?.firstOrNull { m ->
                val p = m.parameterTypes
                !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                    m.returnType == Void.TYPE &&
                    p.size == 6 &&
                    p[2] == Boolean::class.javaPrimitiveType &&
                    p[3] == Boolean::class.javaPrimitiveType &&
                    p[4] == Boolean::class.javaPrimitiveType &&
                    p[5] == Boolean::class.javaPrimitiveType
            }?.parameterTypes?.getOrNull(0)
            if (moCls != null) {
                resolvedClasses[moKey] = moCls.name
                prefs.edit().putString(cachePrefix + moKey, moCls.name).apply()
                PatcherLog.state { "Telegram: resolved $moKey via ChatMessageCell -> ${moCls.name}" }
            }
        }

        // Resolve ChatMessageCell.drawShareButton method and byte/boolean field (supports R8 obfuscation)
        val shareMethodKey = cachePrefix + "ChatMessageCell.drawShareButtonMethod"
        val shareFieldKey = cachePrefix + "ChatMessageCell.drawShareButtonField"
        resolvedDrawShareMethod = prefs.getString(shareMethodKey, null)
        resolvedDrawShareField = prefs.getString(shareFieldKey, null)
        if (resolvedDrawShareMethod.isNullOrBlank() || resolvedDrawShareField.isNullOrBlank()) {
            val cmcCls = resolveClass(classLoader, cmcKey)
            if (cmcCls != null) {
                if (cmcCls.declaredMethods.any { it.name == "drawShareButton" }) {
                    resolvedDrawShareMethod = "drawShareButton"
                    resolvedDrawShareField = "drawShareButton"
                } else {
                    runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val drawShareMethod = bridge.findMethod {
                                matcher {
                                    declaredClass = cmcCls.name
                                    returnType = "void"
                                    paramTypes = listOf("android.graphics.Canvas", "boolean")
                                }
                            }.firstOrNull { m ->
                                m.invokes.any { it.methodName == "getCompactRight" }
                            }
                            if (drawShareMethod != null) {
                                resolvedDrawShareMethod = drawShareMethod.methodName
                                val drawByteFields = drawShareMethod.usingFields
                                    .filter { it.field.declaredClassName == cmcCls.name && it.field.typeName == "byte" }
                                    .map { it.field.fieldName }
                                    .toSet()
                                val commentCallerFields = bridge.findMethod {
                                    matcher {
                                        declaredClass = cmcCls.name
                                    }
                                }.filter { m ->
                                    m.invokes.any { it.methodName == "getCommentButtonHeight" }
                                }.flatMap { m ->
                                    m.usingFields
                                        .filter { it.field.declaredClassName == cmcCls.name && it.field.typeName == "byte" }
                                        .map { it.field.fieldName }
                                }.toSet()
                                resolvedDrawShareField = drawByteFields.intersect(commentCallerFields).firstOrNull()
                            }
                        }
                    }.onFailure {
                        PatcherLog.error(it) { "Telegram: failed to resolve drawShareButton via DexKit" }
                    }
                }
                if (!resolvedDrawShareMethod.isNullOrBlank() || !resolvedDrawShareField.isNullOrBlank()) {
                    prefs.edit().apply {
                        resolvedDrawShareMethod?.let { putString(shareMethodKey, it) }
                        resolvedDrawShareField?.let { putString(shareFieldKey, it) }
                    }.apply()
                    PatcherLog.state {
                        "Telegram: resolved drawShareButton method=$resolvedDrawShareMethod field=$resolvedDrawShareField"
                    }
                }
            }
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
                        if (ids != null) {
                            recordUserDeletedIds(ids)
                            removeDeletedKeys(appContext, chId, ids)
                        }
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
            val msgCtrlCls = resolveClass(classLoader, "org.telegram.messenger.MessagesController")
            val chatCls = resolveClass(classLoader, "org.telegram.tgnet.TLRPC\$Chat")
            val msgCls = resolveClass(classLoader, "org.telegram.tgnet.TLRPC\$Message")
            val msgObjCls = resolveClass(classLoader, "org.telegram.messenger.MessageObject")
            val chatActCls = resolveClass(classLoader, "org.telegram.ui.ChatActivity")

            // Clear chat.noforwards directly when MessagesController.getChat(Long) returns a Chat
            if (msgCtrlCls != null && chatCls != null) {
                runCatching {
                    val getChatMethod = XposedHelpers.findMethodExactIfExists(msgCtrlCls, "getChat", java.lang.Long::class.java)
                        ?: msgCtrlCls.declaredMethods.firstOrNull { m ->
                            m.returnType == chatCls &&
                                m.parameterTypes.size == 1 &&
                                (m.parameterTypes[0] == java.lang.Long::class.java || m.parameterTypes[0] == Long::class.javaPrimitiveType)
                        }
                    if (getChatMethod != null) {
                        XposedBridge.hookMethod(
                            getChatMethod,
                            object : XC_MethodHook() {
                                override fun afterHookedMethod(param: MethodHookParam) {
                                    val chat = param.result ?: return
                                    val wasNoFwd = runCatching { XposedHelpers.getBooleanField(chat, "noforwards") }.getOrDefault(false)
                                    if (wasNoFwd) {
                                        val cid = runCatching { XposedHelpers.getLongField(chat, "id") }.getOrDefault(0L)
                                        if (cid != 0L) {
                                            restrictedChatIds.add(cid)
                                            restrictedChatIds.add(-cid)
                                        }
                                    }
                                    if (!TelegramFeatureState.allowContentSaving) return
                                    if (wasNoFwd) {
                                        runCatching { XposedHelpers.setBooleanField(chat, "noforwards", false) }
                                    }
                                }
                            },
                        )
                    }
                }
            }

            val noFwdCount = hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isChatNoForwards", falseIfSaving)
            if (noFwdCount == 0 && msgCtrlCls != null && chatCls != null) {
                runCatching {
                    DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                        val chatNfField = "L${chatCls.name.replace('.', '/')};->noforwards:Z"
                        val chatNfMethods = bridge.findMethod {
                            matcher {
                                declaredClass = msgCtrlCls.name
                                returnType = "boolean"
                                addUsingField(chatNfField)
                            }
                        }
                        val names = chatNfMethods.map { it.name }.toMutableSet()
                        // Also find MessagesController methods (e.g. isChatNoForwards(long)) that invoke those methods
                        for (mInfo in chatNfMethods) {
                            bridge.findMethod {
                                matcher {
                                    declaredClass = msgCtrlCls.name
                                    returnType = "boolean"
                                    invokeMethods {
                                        add {
                                            declaredClass = msgCtrlCls.name
                                            name = mInfo.name
                                        }
                                    }
                                }
                            }.forEach { names.add(it.name) }
                        }
                        if (names.isNotEmpty()) {
                            hookBySignature(
                                classLoader,
                                "org.telegram.messenger.MessagesController",
                                "MessagesController.isChatNoForwards",
                                { m -> m.name in names && m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.size in 1..2 },
                                falseIfSaving,
                            )
                        }
                        if (msgObjCls != null && msgCls != null) {
                            val msgNfField = "L${msgCls.name.replace('.', '/')};->noforwards:Z"
                            val trueIfSaving = object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam) {
                                    if (TelegramFeatureState.allowContentSaving) param.result = true
                                }
                            }
                            val moNames = bridge.findMethod {
                                matcher {
                                    declaredClass = msgObjCls.name
                                    returnType = "boolean"
                                    paramCount = 0
                                    addUsingField(msgNfField)
                                }
                            }.map { it.name }.toSet()
                            if (moNames.isNotEmpty()) {
                                hookBySignature(
                                    classLoader,
                                    "org.telegram.messenger.MessageObject",
                                    "MessageObject.canForwardMessage",
                                    { m -> m.name in moNames && m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.isEmpty() },
                                    trueIfSaving,
                                )
                            }
                        }
                    }
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isChatNoForwardsWithOverride", falseIfSaving)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isUserNoForwards", falseIfSaving)
            val hasNfCount = hookAllSafe(classLoader, "org.telegram.ui.ChatActivity", "hasSelectedNoforwardsMessage", falseIfSaving)
            if (hasNfCount == 0 && chatActCls != null && msgCls != null) {
                runCatching {
                    DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                        val msgNfField = "L${msgCls.name.replace('.', '/')};->noforwards:Z"
                        val nfNames = bridge.findMethod {
                            matcher {
                                declaredClass = chatActCls.name
                                returnType = "boolean"
                                paramCount = 0
                                addUsingField(msgNfField)
                            }
                        }.map { it.name }.toSet()
                        if (nfNames.isNotEmpty()) {
                            hookBySignature(
                                classLoader,
                                "org.telegram.ui.ChatActivity",
                                "ChatActivity.hasSelectedNoforwardsMessage",
                                { m -> m.name in nfNames && m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.isEmpty() },
                                falseIfSaving,
                            )
                        }
                    }
                }
            }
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

            // Forward-as-Copy for restricted chats/messages
            hookForwardAsCopy(classLoader, appContext)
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
                        // Only processUpdateArray records remote server deletions as deleted; storage-level
                        // markMessagesAsDeleted is also called internally for temp/pending IDs and cache resets.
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
                                    ?: upd.javaClass.declaredFields.firstNotNullOfOrNull { f ->
                                        if (!java.lang.reflect.Modifier.isStatic(f.modifiers) && f.type == Long::class.javaPrimitiveType) {
                                            f.isAccessible = true
                                            (f.get(upd) as? Long)?.takeIf { it > 0L }
                                        } else null
                                    }
                            } else null
                            val isOwnDelete = isUserDeleteAllowed() ||
                                (!msgs.isNullOrEmpty() && msgs.all { (it as? Number)?.toInt() in userDeletedMsgIds })
                            if (isOwnDelete) {
                                if (msgs != null) removeDeletedKeys(appContext, channelId, msgs)
                                continue
                            }
                            if (msgs != null) recordDeleted(appContext, channelId, msgs, isChannel = isDeleteChannelMsgs)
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
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!TelegramFeatureState.revealSpoilers) return
                    val msgObj = param.args.firstOrNull() ?: return
                    val owner = findMessageOwner(msgObj)
                    stripSpoilersFromMessage(msgObj, owner, classLoader)
                }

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
                    if (rebindingCell.get() != true) {
                        (param.method as? java.lang.reflect.Method)?.let { m ->
                            m.isAccessible = true
                            cellSetMsgCalls[cell] = Pair(m, param.args.clone())
                        }
                    }
                    if (dialogId != null && dialogId != 0L) {
                        lastActiveDialogId = dialogId
                    }
                    if (dialogId != null && owner != null) {
                        val txt = runCatching { XposedHelpers.getObjectField(owner, "message") as? String }.getOrNull()
                        if (!txt.isNullOrBlank()) {
                            val key = "$dialogId:$msgId"
                            translateTextCache[key] = txt
                            if (TelegramFeatureState.editHistory && msgId > 0) {
                                val editDate = runCatching { XposedHelpers.getIntField(owner, "edit_date") }.getOrDefault(0)
                                recordEditVersion(appContext, key, txt, editDate)
                            }
                        }
                    }

                    if (TelegramFeatureState.revealSpoilers) {
                        stripSpoilersFromMessage(msgObj, owner, classLoader)
                    }

                    if (TelegramFeatureState.allowContentSaving && owner != null) {
                        runCatching { XposedHelpers.setBooleanField(owner, "noforwards", false) }
                    }
                    val shareField = resolvedDrawShareField
                    if (!shareField.isNullOrBlank()) {
                        runCatching {
                            val f = cell.javaClass.getDeclaredField(shareField).apply { isAccessible = true }
                            if (f.type == Byte::class.javaPrimitiveType) {
                                val b = f.getByte(cell)
                                if (b == 1.toByte() || b == 2.toByte()) {
                                    f.setByte(cell, 0.toByte())
                                }
                            } else if (f.type == Boolean::class.javaPrimitiveType) {
                                f.setBoolean(cell, false)
                            }
                        }
                    } else {
                        runCatching { XposedHelpers.setBooleanField(cell, "drawShareButton", false) }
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
            hookAllSafe(
                classLoader,
                "org.telegram.ui.Cells.ChatMessageCell",
                "needDrawShareButton",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        param.result = false
                    }
                },
            )
            val drawShareMethod = resolvedDrawShareMethod ?: "drawShareButton"
            hookAllSafe(
                classLoader,
                "org.telegram.ui.Cells.ChatMessageCell",
                drawShareMethod,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val fName = resolvedDrawShareField
                        if (fName.isNullOrBlank()) {
                            param.result = null
                            return
                        }
                        val b = runCatching {
                            val f = param.thisObject.javaClass.getDeclaredField(fName).apply { isAccessible = true }
                            if (f.type == Byte::class.javaPrimitiveType) f.getByte(param.thisObject) else null
                        }.getOrNull()
                        if (b == null || b == 1.toByte() || b == 2.toByte()) {
                            param.result = null
                        }
                    }
                },
            )
            // Prevent RecyclerView / item animators from resetting deleted cell alpha back to 1.0f (causes flicker)
            hookAllSafe(
                classLoader,
                "org.telegram.ui.Cells.ChatMessageCell",
                "setAlpha",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val cell = param.thisObject as? View ?: return
                        if (!TelegramFeatureState.antiDelete && !TelegramFeatureState.antiDisappearing) return
                        if (deletedCells[cell] == true) {
                            param.args[0] = 0.50f
                        }
                    }
                },
            )
            // Record last touched message key on ACTION_DOWN (never consumes touch).
            // Hook ViewGroup.dispatchTouchEvent filtered to ChatMessageCell so it always fires even if overridden/inherited.
            val cmcClsForTouch = resolveClass(classLoader, "org.telegram.ui.Cells.ChatMessageCell")
            if (cmcClsForTouch != null) {
                XposedBridge.hookAllMethods(
                    android.view.ViewGroup::class.java,
                    "dispatchTouchEvent",
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val cell = param.thisObject as? View ?: return
                            if (!cmcClsForTouch.isInstance(cell)) return
                            val ev = param.args.firstOrNull() as? android.view.MotionEvent ?: return
                            if (ev.actionMasked != android.view.MotionEvent.ACTION_DOWN) return
                            val binding = cellBindings[cell] ?: return
                            val dialogId = binding.first ?: return
                            val msgId = binding.second
                            if (msgId > 0) {
                                lastTouchedMsgKey = "$dialogId:$msgId"
                            }
                        }
                    },
                )
            }
            // Add "Edit history" inside Telegram's message context menu with native icon and exact row alignment.
            val editHistoryPopupHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!TelegramFeatureState.editHistory) return
                    val pw = param.thisObject as? android.widget.PopupWindow ?: return
                    val root = pw.contentView as? android.view.ViewGroup ?: return
                    val texts = ArrayList<android.widget.TextView>()
                    fun collect(vg: android.view.ViewGroup) {
                        for (i in 0 until vg.childCount) {
                            val c = vg.getChildAt(i)
                            if (c is android.widget.TextView) texts.add(c)
                            else if (c is android.view.ViewGroup) collect(c)
                        }
                    }
                    collect(root)
                    val allStr = texts.mapNotNull { it.text?.toString() }
                    val isMsgMenu = allStr.any {
                        it.equals("Reply", ignoreCase = true) ||
                            it.equals("Copy", ignoreCase = true) ||
                            it.equals("Forward", ignoreCase = true) ||
                            it.equals("Edit", ignoreCase = true) ||
                            it.equals("Delete", ignoreCase = true) ||
                            it.equals("Pin", ignoreCase = true)
                    }
                    if (!isMsgMenu) return
                    if (allStr.any { it.equals("Edit history", ignoreCase = true) }) return

                    val key = lastTouchedMsgKey ?: return
                    val history = getEditHistory(appContext, key)
                    PatcherLog.state { "Telegram: EditHistory menu key=$key size=${history.size}" }
                    if (history.size < 2) return

                    // Pick a real menu row (Copy / Reply / Forward / Edit / Pin) so we mirror its exact icon & text alignment.
                    val sampleTv = texts.firstOrNull { tv ->
                        val t = tv.text?.toString().orEmpty()
                        t.equals("Copy", ignoreCase = true) ||
                            t.equals("Reply", ignoreCase = true) ||
                            t.equals("Forward", ignoreCase = true) ||
                            t.equals("Edit", ignoreCase = true) ||
                            t.equals("Pin", ignoreCase = true)
                    } ?: texts.firstOrNull { !it.text.isNullOrBlank() } ?: return
                    val sampleRow = sampleTv.parent as? android.view.ViewGroup ?: return
                    val listContainer = sampleRow.parent as? android.view.ViewGroup ?: return

                    val sampleIv = (0 until sampleRow.childCount)
                        .map { sampleRow.getChildAt(it) }
                        .filterIsInstance<android.widget.ImageView>()
                        .firstOrNull()
                    val bgColor = (root.background as? android.graphics.drawable.ColorDrawable)?.color
                    val sampleRowLp = sampleRow.layoutParams as? android.view.ViewGroup.MarginLayoutParams
                    val row = android.widget.FrameLayout(root.context).apply {
                        setPadding(sampleRow.paddingLeft, sampleRow.paddingTop, sampleRow.paddingRight, sampleRow.paddingBottom)
                        minimumHeight = sampleRow.minimumHeight.takeIf { it > 0 }
                            ?: sampleRow.measuredHeight.takeIf { it > 0 }
                            ?: sampleRow.height
                        isClickable = true
                        isFocusable = true
                        val typed = android.util.TypedValue()
                        if (root.context.theme.resolveAttribute(android.R.attr.selectableItemBackground, typed, true)) {
                            setBackgroundResource(typed.resourceId)
                        }
                    }

                    // Dynamic native Telegram history/log icon (distinct from both clock/sent and pencil/edit icons).
                    val iconDrawable = runCatching {
                        val res = root.resources
                        val id = listOf("msg_log", "msg_info", "msg_stats", "msg_view_file")
                            .firstNotNullOfOrNull { name -> res.getIdentifier(name, "drawable", root.context.packageName).takeIf { it != 0 } }
                            ?: 0
                        if (id != 0) res.getDrawable(id, root.context.theme)?.mutate() else null
                    }.getOrNull()
                    if (iconDrawable != null && sampleIv != null) {
                        val iconTint = sampleIv.imageTintList?.defaultColor ?: sampleTv.currentTextColor
                        iconDrawable.setTint(iconTint)
                        val iv = android.widget.ImageView(root.context).apply {
                            setImageDrawable(iconDrawable)
                            scaleType = sampleIv.scaleType
                            setPadding(sampleIv.paddingLeft, sampleIv.paddingTop, sampleIv.paddingRight, sampleIv.paddingBottom)
                        }
                        val sIvLp = sampleIv.layoutParams
                        val ivLp = if (sIvLp is android.widget.FrameLayout.LayoutParams) {
                            android.widget.FrameLayout.LayoutParams(sIvLp)
                        } else {
                            android.widget.FrameLayout.LayoutParams(sIvLp.width, sIvLp.height, android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL)
                        }
                        row.addView(iv, ivLp)
                    }

                    // TextView mirrors sampleTv exact layoutParams (including built-in icon offset via paddingLeft), font, size, and color.
                    val tv = android.widget.TextView(root.context).apply {
                        text = "Edit history"
                        setTextColor(sampleTv.currentTextColor)
                        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sampleTv.textSize)
                        typeface = sampleTv.typeface
                        maxLines = 1
                        ellipsize = android.text.TextUtils.TruncateAt.END
                        gravity = sampleTv.gravity
                        setPadding(sampleTv.paddingLeft, sampleTv.paddingTop, sampleTv.paddingRight, sampleTv.paddingBottom)
                    }
                    val sTvLp = sampleTv.layoutParams
                    val tvLp = if (sTvLp is android.widget.FrameLayout.LayoutParams) {
                        android.widget.FrameLayout.LayoutParams(sTvLp)
                    } else {
                        android.widget.FrameLayout.LayoutParams(sTvLp.width, sTvLp.height, android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL)
                    }
                    row.addView(tv, tvLp)

                    row.setOnClickListener {
                        runCatching { pw.dismiss() }
                        showEditHistoryDialog(root.context, classLoader, history, sampleTv.currentTextColor, bgColor)
                    }
                    val rowLp = if (sampleRowLp != null && sampleRowLp.height != 0) {
                        android.widget.LinearLayout.LayoutParams(sampleRowLp.width, sampleRowLp.height).apply {
                            setMargins(sampleRowLp.leftMargin, sampleRowLp.topMargin, sampleRowLp.rightMargin, sampleRowLp.bottomMargin)
                        }
                    } else {
                        android.widget.LinearLayout.LayoutParams(
                            android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                            android.widget.LinearLayout.LayoutParams.WRAP_CONTENT,
                        )
                    }
                    listContainer.addView(row, rowLp)
                }
            }
            XposedBridge.hookAllMethods(android.widget.PopupWindow::class.java, "showAsDropDown", editHistoryPopupHook)
            XposedBridge.hookAllMethods(android.widget.PopupWindow::class.java, "showAtLocation", editHistoryPopupHook)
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
            val deleteMsgsCallback = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val isTtlCaller = Throwable().stackTrace.any {
                        it.methodName.contains("ttl", ignoreCase = true) ||
                            it.methodName.contains("Secret", ignoreCase = true) ||
                            it.methodName.contains("Expir", ignoreCase = true)
                    }
                    if (TelegramFeatureState.antiDisappearing && isTtlCaller) {
                        param.result = null
                        return
                    }
                    if (!isTtlCaller) {
                        markUserDeleteAllowed(6000L)
                        val ids = param.args?.firstOrNull() as? Collection<*>
                        val dialogId = param.args?.getOrNull(3) as? Long
                        val chId = if (dialogId != null && dialogId < 0L) -dialogId else null
                        if (ids != null) {
                            recordUserDeletedIds(ids)
                            removeDeletedKeys(appContext, chId, ids)
                        }
                    }
                }
            }
            val dmCount = hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesController",
                "deleteMessages",
                deleteMsgsCallback,
            )
            if (dmCount == 0) {
                hookBySignature(
                    classLoader,
                    "org.telegram.messenger.MessagesController",
                    "MessagesController.deleteMessages",
                    { m ->
                        val p = m.parameterTypes
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            m.returnType == Void.TYPE &&
                            p.size in 12..15 &&
                            p[0] == java.util.ArrayList::class.java &&
                            p[1] == java.util.ArrayList::class.java &&
                            p[3] == Long::class.javaPrimitiveType &&
                            p[4] == Boolean::class.javaPrimitiveType &&
                            p[5] == Int::class.javaPrimitiveType &&
                            p[6] == Boolean::class.javaPrimitiveType &&
                            p[7] == Long::class.javaPrimitiveType &&
                            p[9] == Int::class.javaPrimitiveType &&
                            p[10] == Boolean::class.javaPrimitiveType &&
                            p[11] == Int::class.javaPrimitiveType
                    },
                    deleteMsgsCallback,
                )
            }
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
            val closeCount = hookAllSafe(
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
            if (closeCount == 0) {
                hookBySignature(
                    classLoader,
                    "org.telegram.ui.SecretMediaViewer",
                    "SecretMediaViewer.closePhoto",
                    { m ->
                        m.returnType == Boolean::class.javaPrimitiveType &&
                            m.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType, Boolean::class.javaPrimitiveType))
                    },
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (TelegramFeatureState.preventSecretMedia || TelegramFeatureState.antiDisappearing) {
                                runCatching { XposedHelpers.setObjectField(param.thisObject, "onClose", null) }
                            }
                        }
                    },
                )
            }
            val blockScreenshotNotify = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.noScreenshotNotify) {
                        val ret = (param.method as? Method)?.returnType
                        param.result = if (ret == Boolean::class.javaPrimitiveType) false else null
                    }
                }
            }
            val ssCount = hookAllSafe(classLoader, "org.telegram.messenger.SendMessagesHelper", "sendScreenshotMessage", blockScreenshotNotify)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "sendScreenshotMessage", blockScreenshotNotify)
            if (ssCount == 0) {
                val smhCls = resolveClass(classLoader, "org.telegram.messenger.SendMessagesHelper")
                if (smhCls != null) {
                    runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val names = bridge.findMethod {
                                matcher {
                                    declaredClass = smhCls.name
                                    addInvoke {
                                        declaredClass = "org.telegram.tgnet.TLRPC\$TL_messages_sendScreenshotNotification"
                                    }
                                }
                            }.map { it.name }.toSet()
                            if (names.isNotEmpty()) {
                                hookBySignature(
                                    classLoader,
                                    "org.telegram.messenger.SendMessagesHelper",
                                    "SendMessagesHelper.sendScreenshotMessage",
                                    { m -> m.name in names },
                                    blockScreenshotNotify,
                                )
                            }
                        }
                    }
                }
            }
        }

        // 9. Hide Phone Number
        runCatching {
            val userConfigCls = resolveClass(classLoader, "org.telegram.messenger.UserConfig")
            val hidePhoneHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!TelegramFeatureState.hidePhoneNumber || userConfigCls == null) return
                    val raw = param.args.getOrNull(0) as? String ?: return
                    val digits = raw.filter { it.isDigit() }
                    if (digits.length < 6) return
                    val activeAccount = runCatching {
                        XposedHelpers.getStaticIntField(userConfigCls, "selectedAccount")
                    }.getOrDefault(0)
                    val uc = runCatching {
                        val direct = runCatching { XposedHelpers.callStaticMethod(userConfigCls, "getInstance", activeAccount) }.getOrNull()
                        if (direct != null) direct
                        else {
                            val instM = userConfigCls.declaredMethods.firstOrNull {
                                java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                                    it.returnType == userConfigCls &&
                                    it.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType))
                            }
                            instM?.apply { isAccessible = true }?.invoke(null, activeAccount)
                        }
                    }.getOrNull() ?: return
                    val user = runCatching {
                        val direct = runCatching { XposedHelpers.callMethod(uc, "getCurrentUser") }.getOrNull()
                        if (direct != null) direct
                        else {
                            val m = userConfigCls.declaredMethods.firstOrNull {
                                !java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                                    it.parameterTypes.isEmpty() &&
                                    it.returnType.name.contains("TLRPC\$User")
                            }
                            m?.apply { isAccessible = true }?.invoke(uc)
                        }
                    }.getOrNull() ?: return
                    val myPhone = runCatching { XposedHelpers.getObjectField(user, "phone") as? String }.getOrNull()
                        ?.filter { it.isDigit() } ?: return
                    if (myPhone.isNotEmpty() && digits == myPhone) {
                        param.result = "+••• ••• ••••"
                    }
                }
            }
            val pfCount = hookAllSafe(
                classLoader,
                "org.telegram.PhoneFormat.PhoneFormat",
                "format",
                hidePhoneHook,
            )
            if (pfCount == 0) {
                hookBySignature(
                    classLoader,
                    "org.telegram.PhoneFormat.PhoneFormat",
                    "PhoneFormat.format",
                    { m ->
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            m.returnType == String::class.java &&
                            (m.parameterTypes.contentEquals(arrayOf(String::class.java)) ||
                                m.parameterTypes.contentEquals(arrayOf(String::class.java, Boolean::class.javaPrimitiveType)))
                    },
                    hidePhoneHook,
                )
            }
        }

        // 9b. Auto-reveal spoilers on MessageObject before text/media layout runs
        runCatching {
            val msgObjCls = resolveClass(classLoader, "org.telegram.messenger.MessageObject")
            if (msgObjCls != null) {
                XposedBridge.hookAllConstructors(msgObjCls, object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.revealSpoilers) return
                        val msgObj = param.thisObject ?: return
                        val owner = findMessageOwner(msgObj)
                        stripSpoilersFromMessage(msgObj, owner, classLoader)
                    }
                })
                for (methodName in listOf("hasMediaSpoilers", "isMediaSpoilersRevealed", "isMediaSpoilersRevealedInSharedMedia")) {
                    hookAllSafe(
                        classLoader,
                        "org.telegram.messenger.MessageObject",
                        methodName,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (!TelegramFeatureState.revealSpoilers) return
                                param.result = (methodName != "hasMediaSpoilers")
                            }
                        },
                    )
                }
            }
        }

        // 10. Boost Download Speed
        runCatching {
            val boostDownloadHook = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!TelegramFeatureState.boostDownload) return
                    val op = param.thisObject ?: return
                    val chunkSize = 512 * 1024
                    val maxReqs = 8
                    val maxParts = ((4000L * 1024L * 1024L) / chunkSize).toInt()
                    runCatching { XposedHelpers.setIntField(op, "downloadChunkSize", chunkSize) }
                    runCatching { XposedHelpers.setIntField(op, "downloadChunkSizeBig", chunkSize) }
                    runCatching { XposedHelpers.setIntField(op, "maxDownloadRequests", maxReqs) }
                    runCatching { XposedHelpers.setIntField(op, "maxDownloadRequestsBig", maxReqs) }
                    runCatching { XposedHelpers.setIntField(op, "maxCdnParts", maxParts) }
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.FileLoadOperation", "updateParams", boostDownloadHook)
            hookAllSafe(classLoader, "org.telegram.messenger.FileLoadOperation", "start", boostDownloadHook)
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
                        if (readBuffer == null) {
                            val chunkBytes = runCatching { XposedHelpers.getIntField(op, "uploadChunkSize") }.getOrDefault(0)
                            val boostChunk = 256 * 1024
                            if (chunkBytes in 1 until boostChunk) {
                                runCatching { XposedHelpers.setIntField(op, "uploadChunkSize", boostChunk) }
                            }
                        }
                        val oldMaxReq = runCatching { XposedHelpers.getIntField(op, "maxRequestsCount") }.getOrDefault(0)
                        val targetMaxReq = 16
                        if (oldMaxReq < targetMaxReq) {
                            runCatching { XposedHelpers.setIntField(op, "maxRequestsCount", targetMaxReq) }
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
            val updCount = hookAllSafe(classLoader, "org.telegram.messenger.SharedConfig", "isAppUpdateAvailable", updateHook)
            hookAllSafe(classLoader, "org.telegram.messenger.SharedConfig", "setNewAppVersionAvailable", updateHook)
            if (updCount == 0) {
                val scCls = resolveClass(classLoader, "org.telegram.messenger.SharedConfig")
                if (scCls != null) {
                    runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val names = bridge.findMethod {
                                matcher {
                                    declaredClass = scCls.name
                                    returnType = "boolean"
                                    paramCount = 0
                                    addUsingField {
                                        type = "org.telegram.tgnet.TLRPC\$TL_help_appUpdate"
                                    }
                                }
                            }.map { it.name }.toSet()
                            if (names.isNotEmpty()) {
                                hookBySignature(
                                    classLoader,
                                    "org.telegram.messenger.SharedConfig",
                                    "SharedConfig.isAppUpdateAvailable",
                                    { m -> m.name in names && m.parameterTypes.isEmpty() && m.returnType == Boolean::class.javaPrimitiveType },
                                    updateHook,
                                )
                            }
                        }
                    }
                }
            }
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
                                }
                            }.filter { md ->
                                md.name in setOf("H", "I", "hasStories", "hasHiddenStories") ||
                                    md.invokes.any { it.name == "size" || it.name == "isEmpty" }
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
            var logCount = 0
            for (m in listOf("d", "e", "w", "i")) {
                logCount += hookAllSafe(classLoader, "org.telegram.messenger.FileLog", m, noLog)
            }
            if (logCount == 0) {
                hookAllSafe(classLoader, "org.telegram.messenger.FileLog", "run", noLog)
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

        // 17. Show Message ID inline before timestamp via ChatMessageCell.measureTime
        runCatching {
            val cmcClass = resolveClass(classLoader, "org.telegram.ui.Cells.ChatMessageCell")
            val msgObjClass = resolveClass(classLoader, "org.telegram.messenger.MessageObject")
                ?: cmcClass?.declaredMethods?.firstOrNull { m ->
                    val p = m.parameterTypes
                    !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        p.size == 6 &&
                        p[2] == Boolean::class.javaPrimitiveType &&
                        p[3] == Boolean::class.javaPrimitiveType &&
                        p[4] == Boolean::class.javaPrimitiveType &&
                        p[5] == Boolean::class.javaPrimitiveType
                }?.parameterTypes?.getOrNull(0)
            val localeClass = resolveClass(classLoader, "org.telegram.messenger.LocaleController")
            val prefs = TelegramPrefs.init(appContext)
            val verCode = runCatching {
                appContext.packageManager.getPackageInfo(appContext.packageName, 0).longVersionCode
            }.getOrDefault(0L)
            val pfx = "dk_id_v1_${verCode}_"

            var measureTimeName = if (cmcClass != null && runCatching { cmcClass.getDeclaredMethod("measureTime", msgObjClass) }.isSuccess) {
                "measureTime"
            } else {
                prefs.getString("${pfx}measureTime", null)
            }
            var timeStrName = if (cmcClass != null && runCatching { XposedHelpers.findField(cmcClass, "currentTimeString") }.isSuccess) {
                "currentTimeString"
            } else {
                prefs.getString("${pfx}timeStr", null)
            }
            var timeWName = if (cmcClass != null && runCatching { XposedHelpers.findField(cmcClass, "timeWidth") }.isSuccess) {
                "timeWidth"
            } else {
                prefs.getString("${pfx}timeW", null)
            }
            var timeTWName = if (cmcClass != null && runCatching { XposedHelpers.findField(cmcClass, "timeTextWidth") }.isSuccess) {
                "timeTextWidth"
            } else {
                prefs.getString("${pfx}timeTW", null)
            }

            if (cmcClass != null && msgObjClass != null && (measureTimeName.isNullOrBlank() || timeStrName.isNullOrBlank() || timeWName.isNullOrBlank())) {
                runCatching {
                    DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                        val candidates = bridge.findMethod {
                            matcher {
                                declaredClass = cmcClass.name
                                returnType = "void"
                                paramTypes(msgObjClass.name)
                            }
                        }
                        PatcherLog.state {
                            "Telegram: #17 g92 void(MsgObj) candidates=" + candidates.joinToString { cand ->
                                val csCount = cand.usingFields.count { it.field.declaredClassName == cmcClass.name && (it.field.typeName == "java.lang.CharSequence" || it.field.typeName == "java.lang.String") }
                                val intCount = cand.usingFields.count { it.field.declaredClassName == cmcClass.name && it.field.typeName == "int" }
                                "${cand.name}(cs=$csCount,int=$intCount)"
                            }
                        }
                        val m = candidates.firstOrNull { cand ->
                            cand.usingFields.any { it.field.declaredClassName == cmcClass.name && it.field.typeName == "java.lang.CharSequence" } &&
                                cand.usingFields.any { it.field.declaredClassName == cmcClass.name && it.field.typeName == "int" } &&
                                (cand.usingStrings.any { it.contains("•") || it.contains(":") } ||
                                    (localeClass != null && cand.invokes.any { it.declaredClassName == localeClass.name }))
                        } ?: candidates.firstOrNull { cand ->
                            cand.usingFields.any { it.field.declaredClassName == cmcClass.name && it.field.typeName == "java.lang.CharSequence" } &&
                                cand.usingFields.any { it.field.declaredClassName == cmcClass.name && it.field.typeName == "int" }
                        }
                        if (m != null) {
                            measureTimeName = m.name
                            val usingFields = m.usingFields
                            val csField = usingFields.firstOrNull { f ->
                                f.field.declaredClassName == cmcClass.name &&
                                    (f.field.typeName == "java.lang.CharSequence" || f.field.typeName == "java.lang.String")
                            }
                            if (csField != null) timeStrName = csField.field.name
                            val intFields = usingFields.filter { f ->
                                f.field.declaredClassName == cmcClass.name && f.field.typeName == "int"
                            }.map { it.field.name }.distinct()
                            if (intFields.isNotEmpty()) {
                                timeWName = intFields.first()
                                if (intFields.size > 1) timeTWName = intFields[1]
                            }
                            prefs.edit()
                                .putString("${pfx}measureTime", measureTimeName)
                                .putString("${pfx}timeStr", timeStrName)
                                .putString("${pfx}timeW", timeWName)
                                .putString("${pfx}timeTW", timeTWName)
                                .apply()
                        }
                    }
                }
            }

            val timeStringField = if (cmcClass != null && !timeStrName.isNullOrBlank()) {
                runCatching { XposedHelpers.findField(cmcClass, timeStrName) }.getOrNull()
            } else null
            val timeWidthField = if (cmcClass != null && !timeWName.isNullOrBlank()) {
                runCatching { XposedHelpers.findField(cmcClass, timeWName) }.getOrNull()
            } else null
            val timeTextWidthField = if (cmcClass != null && !timeTWName.isNullOrBlank()) {
                runCatching { XposedHelpers.findField(cmcClass, timeTWName) }.getOrNull()
            } else null
            val themeClass = resolveClass(classLoader, "org.telegram.ui.ActionBar.Theme")
            val chatTimePaintField = themeClass?.let { runCatching { XposedHelpers.findField(it, "chat_timePaint") }.getOrNull() }

            val allCsFields = cmcClass?.declaredFields?.filter {
                !java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                    (it.type == CharSequence::class.java || it.type == String::class.java)
            }?.onEach { it.isAccessible = true } ?: emptyList()
            val allIntFields = cmcClass?.declaredFields?.filter {
                !java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                    it.type == Int::class.javaPrimitiveType
            }?.onEach { it.isAccessible = true } ?: emptyList()

            PatcherLog.state {
                "Telegram: #17 cmc=${cmcClass?.name} measureTime=$measureTimeName timeStr=${timeStringField?.name} timeW=${timeWidthField?.name} timeTW=${timeTextWidthField?.name}"
            }
            if (cmcClass != null && !measureTimeName.isNullOrBlank()) {
                var resolvedTimeStrField = timeStringField
                var resolvedTimeWField = timeWidthField
                var resolvedTimeTWField = timeTextWidthField
                XposedBridge.hookAllMethods(
                    cmcClass,
                    measureTimeName,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val cell = param.thisObject as? View ?: return
                            val msgObj = param.args.firstOrNull()
                            val msgId = (msgObj?.let { runCatching { XposedHelpers.callMethod(it, "getId") as? Int }.getOrNull() })
                                ?: cellBindings[cell]?.second
                                ?: return
                            if (msgId <= 0) return

                            val isDeleted = (TelegramFeatureState.antiDelete || TelegramFeatureState.antiDisappearing) &&
                                (deletedCells[cell] == true || isDeletedMessage(cellBindings[cell]?.first, msgId))
                            val wantId = TelegramFeatureState.showMessageId
                            if (!isDeleted && !wantId) return

                            // Verify/resolve the real currentTimeString field (must look like a time string containing ':')
                            val curFromField = resolvedTimeStrField?.let { runCatching { it.get(cell) as? CharSequence }.getOrNull() }
                            if (curFromField == null || !curFromField.contains(':')) {
                                val detected = allCsFields.firstOrNull { f ->
                                    val v = runCatching { f.get(cell) as? CharSequence }.getOrNull()
                                    v != null && v.length in 4..24 && v.contains(':')
                                }
                                if (detected != null) resolvedTimeStrField = detected
                            }
                            val tsField = resolvedTimeStrField ?: return
                            val currentTime = tsField.get(cell) as? CharSequence ?: return
                            if (!currentTime.contains(':')) return

                            val curStr = currentTime.toString()
                            val needTrash = isDeleted && !curStr.startsWith("\u200B ")
                            val needId = wantId && !curStr.contains("#$msgId ")
                            if (!needTrash && !needId) return

                            val paint = runCatching { chatTimePaintField?.get(null) as? android.text.TextPaint }.getOrNull()
                                ?: android.text.TextPaint().apply {
                                    textSize = 12f * cell.resources.displayMetrics.density
                                    color = android.graphics.Color.WHITE
                                }
                            val origTextW = kotlin.math.ceil(paint.measureText(curStr).toDouble()).toInt()
                            val ssb = android.text.SpannableStringBuilder()
                            var extraWidth = 0

                            if (needTrash) {
                                val iconSize = (paint.textSize * 1.05f).toInt().coerceAtLeast(14)
                                val iconColor = paint.color
                                val drawable = loadTelegramDeleteIconDrawable(cell, iconSize, iconColor)
                                if (drawable != null) {
                                    ssb.append("\u200B")
                                    val span = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                                        android.text.style.ImageSpan(drawable, android.text.style.ImageSpan.ALIGN_CENTER)
                                    } else {
                                        android.text.style.ImageSpan(drawable, android.text.style.ImageSpan.ALIGN_BASELINE)
                                    }
                                    ssb.setSpan(span, 0, 1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                                    ssb.append(" ")
                                    extraWidth += iconSize + kotlin.math.ceil(paint.measureText(" ").toDouble()).toInt()
                                }
                            }
                            if (needId) {
                                val idPrefix = "#$msgId "
                                ssb.append(idPrefix)
                                extraWidth += kotlin.math.ceil(paint.measureText(idPrefix).toDouble()).toInt()
                            }
                            ssb.append(currentTime)

                            // Only touch int fields whose value is a plausible pixel width (>= 20, never currentAccount 0..3)
                            val wVal = resolvedTimeWField?.let { runCatching { it.getInt(cell) }.getOrNull() } ?: -1
                            if (wVal < 20 || wVal < origTextW - 10 || wVal > origTextW + 240) {
                                val matching = allIntFields.filter { f ->
                                    val v = runCatching { f.getInt(cell) }.getOrDefault(-1)
                                    v >= 20 && v >= origTextW - 5 && v <= origTextW + 220
                                }
                                if (matching.isNotEmpty()) {
                                    resolvedTimeWField = matching[0]
                                    resolvedTimeTWField = matching.getOrNull(1)
                                } else {
                                    resolvedTimeWField = null
                                    resolvedTimeTWField = null
                                }
                            }

                            val twField = resolvedTimeWField ?: return
                            tsField.set(cell, ssb)
                            val curW = twField.getInt(cell)
                            if (curW >= 20) twField.setInt(cell, curW + extraWidth)
                            val ttwField = resolvedTimeTWField
                            if (ttwField != null && ttwField != twField) {
                                val curTW = ttwField.getInt(cell)
                                if (curTW >= 20 && curTW <= origTextW + 240) {
                                    ttwField.setInt(cell, curTW + extraWidth)
                                }
                            }
                        }
                    },
                )
            }
        }.onFailure { PatcherLog.error(it) { "Telegram: #17 failed" } }
        runCatching {
            val profileCls = resolveClass(classLoader, "org.telegram.ui.ProfileActivity")
            val listAdapterField = profileCls?.declaredFields?.firstOrNull { f ->
                runCatching {
                    val t = f.type
                    !t.isPrimitive && !t.name.startsWith("android.") && !t.name.startsWith("java.") &&
                        t.declaredMethods.any { m ->
                            m.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) &&
                                m.returnType == Int::class.javaPrimitiveType
                        } &&
                        t.declaredMethods.any { m ->
                            m.parameterTypes.size == 2 &&
                                m.parameterTypes[1] == Int::class.javaPrimitiveType &&
                                m.returnType == Void.TYPE
                        }
                }.getOrDefault(false)
            }?.apply { isAccessible = true }
            val rawAdapterCls = listAdapterField?.type
            val listAdapterCls = when {
                rawAdapterCls != null && !java.lang.reflect.Modifier.isAbstract(rawAdapterCls.modifiers) -> rawAdapterCls
                rawAdapterCls != null && profileCls != null -> profileCls.declaredClasses.firstOrNull { c ->
                    !java.lang.reflect.Modifier.isAbstract(c.modifiers) && rawAdapterCls.isAssignableFrom(c)
                } ?: resolveClass(classLoader, "org.telegram.ui.ProfileActivity\$ListAdapter") ?: rawAdapterCls
                else -> resolveClass(classLoader, "org.telegram.ui.ProfileActivity\$ListAdapter")
            }
            val textDetailCls = resolveClass(classLoader, "org.telegram.ui.Cells.TextDetailCell")
                ?: run {
                    val prefs = TelegramPrefs.init(appContext)
                    val verCode = runCatching {
                        appContext.packageManager.getPackageInfo(appContext.packageName, 0).longVersionCode
                    }.getOrDefault(0L)
                    val key = "dk_id_v3_${verCode}_TextDetailCell"
                    val cached = prefs.getString(key, null)
                    val resolved = if (!cached.isNullOrBlank()) XposedHelpers.findClassIfExists(cached, classLoader) else null
                    resolved ?: runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val found = bridge.findClass {
                                matcher {
                                    methods {
                                        add {
                                            returnType = "void"
                                            paramTypes("java.lang.CharSequence", "java.lang.CharSequence", "boolean")
                                        }
                                    }
                                }
                            }.firstNotNullOfOrNull { info ->
                                val c = XposedHelpers.findClassIfExists(info.name, classLoader) ?: return@firstNotNullOfOrNull null
                                if (!android.widget.FrameLayout::class.java.isAssignableFrom(c)) return@firstNotNullOfOrNull null
                                val hasTextViews = c.declaredFields.count {
                                    android.widget.TextView::class.java.isAssignableFrom(it.type)
                                } >= 2
                                val hasImageView = c.declaredFields.any {
                                    android.widget.ImageView::class.java.isAssignableFrom(it.type)
                                }
                                if (hasTextViews && hasImageView) c else null
                            }
                            if (found != null) {
                                prefs.edit().putString(key, found.name).apply()
                            }
                            found
                        }
                    }.getOrNull()
                }

            var rowCountField = profileCls?.let { runCatching { XposedHelpers.findField(it, "rowCount") }.getOrNull() }
            var updateRowsMethodName = if (profileCls != null && runCatching { profileCls.getDeclaredMethod("updateRowsIds") }.isSuccess) {
                "updateRowsIds"
            } else null

            if (profileCls != null && listAdapterCls != null && (rowCountField == null || updateRowsMethodName == null)) {
                val prefs = TelegramPrefs.init(appContext)
                val verCode = runCatching {
                    appContext.packageManager.getPackageInfo(appContext.packageName, 0).longVersionCode
                }.getOrDefault(0L)
                val pfx = "dk_id_v4_${verCode}_"
                val cachedRc = prefs.getString("${pfx}rowCount", null)
                val cachedUpd = prefs.getString("${pfx}updateRows", null)
                if (!cachedRc.isNullOrBlank()) {
                    rowCountField = runCatching { XposedHelpers.findField(profileCls, cachedRc) }.getOrNull()
                }
                if (!cachedUpd.isNullOrBlank()) {
                    updateRowsMethodName = cachedUpd
                }
                if (rowCountField == null || updateRowsMethodName == null) {
                    runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            if (rowCountField == null) {
                                val getItemCount = bridge.findMethod {
                                    matcher {
                                        declaredClass = listAdapterCls.name
                                        returnType = "int"
                                        paramCount = 0
                                    }
                                }.firstOrNull { m ->
                                    m.usingFields.any { f ->
                                        f.field.declaredClassName == profileCls.name && f.field.typeName == "int"
                                    }
                                }
                                val rcName = getItemCount?.usingFields?.firstOrNull { f ->
                                    f.field.declaredClassName == profileCls.name && f.field.typeName == "int"
                                }?.field?.name
                                if (!rcName.isNullOrBlank()) {
                                    rowCountField = runCatching { XposedHelpers.findField(profileCls, rcName) }.getOrNull()
                                    prefs.edit().putString("${pfx}rowCount", rcName).apply()
                                }
                            }
                            if (updateRowsMethodName == null || rowCountField == null) {
                                val upd = bridge.findMethod {
                                    matcher {
                                        declaredClass = profileCls.name
                                        returnType = "void"
                                        paramCount = 0
                                    }
                                }.maxByOrNull { m ->
                                    m.usingFields
                                        .filter { f -> f.field.declaredClassName == profileCls.name && f.field.typeName == "int" }
                                        .map { it.field.name }
                                        .distinct()
                                        .size
                                }
                                if (upd != null) {
                                    updateRowsMethodName = upd.name
                                    prefs.edit().putString("${pfx}updateRows", updateRowsMethodName).apply()
                                    if (rowCountField == null) {
                                        val rcName = upd.usingFields
                                            .filter { f -> f.field.declaredClassName == profileCls.name && f.field.typeName == "int" }
                                            .groupingBy { it.field.name }
                                            .eachCount()
                                            .maxByOrNull { it.value }
                                            ?.key
                                        if (!rcName.isNullOrBlank()) {
                                            rowCountField = runCatching { XposedHelpers.findField(profileCls, rcName) }.getOrNull()
                                            prefs.edit().putString("${pfx}rowCount", rcName).apply()
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            val getItemCountMethod = listAdapterCls?.let { cls ->
                runCatching { cls.getMethod("getItemCount") }.getOrNull()
                    ?: cls.declaredMethods.firstOrNull {
                        !java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                            it.returnType == Int::class.javaPrimitiveType &&
                            it.parameterTypes.isEmpty()
                    }
                    ?: cls.methods.firstOrNull {
                        !java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                            it.returnType == Int::class.javaPrimitiveType &&
                            it.parameterTypes.isEmpty() &&
                            it.declaringClass != Any::class.java
                    }
            }?.apply { isAccessible = true }

            PatcherLog.state {
                "Telegram: #18 profile=${profileCls?.name} super=${profileCls?.superclass?.name} adapter=${listAdapterCls?.name} af=${listAdapterField?.name} detail=${textDetailCls?.name} rc=${rowCountField?.name} upd=$updateRowsMethodName getItemCount=${getItemCountMethod?.name}"
            }
            val adapterField = listAdapterField ?: profileCls?.let { runCatching { XposedHelpers.findField(it, "listAdapter") }.getOrNull() }
            if (profileCls != null && textDetailCls != null && !updateRowsMethodName.isNullOrBlank() && adapterField != null) {
                val idDcRows = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Triple<Int, Int, Int>>())
                val adapterToProfile = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Any>())
                val adapterHooked = AtomicBoolean(false)
                val rcVerified = AtomicBoolean(false)
                val inScan = ThreadLocal<Boolean>()
                var resolvedRcField = rowCountField
                val setTextAndValueMethod = textDetailCls.declaredMethods.firstOrNull { m ->
                    m.returnType == Void.TYPE &&
                        m.parameterTypes.contentEquals(arrayOf(CharSequence::class.java, CharSequence::class.java, Boolean::class.javaPrimitiveType))
                }?.apply { isAccessible = true }
                val rowFields = profileCls.declaredFields
                    .filter {
                        it.type == Int::class.javaPrimitiveType &&
                            !java.lang.reflect.Modifier.isStatic(it.modifiers)
                    }
                    .onEach { it.isAccessible = true }

                fun resolveProfile(adapter: Any?): Any? {
                    if (adapter == null) return null
                    adapterToProfile[adapter]?.let { return it }
                    val f = adapter.javaClass.declaredFields.firstOrNull { it.type == profileCls } ?: return null
                    f.isAccessible = true
                    return runCatching { f.get(adapter) }.getOrNull()
                }

                fun extractItemView(holder: Any?): View? {
                    if (holder == null) return null
                    runCatching { XposedHelpers.getObjectField(holder, "itemView") as? View }.getOrNull()?.let { return it }
                    var c: Class<*>? = holder.javaClass
                    while (c != null && c != Any::class.java) {
                        for (f in c.declaredFields) {
                            if (View::class.java.isAssignableFrom(f.type)) {
                                f.isAccessible = true
                                val v = runCatching { f.get(holder) as? View }.getOrNull()
                                if (v != null) return v
                            }
                        }
                        c = c.superclass
                    }
                    return null
                }

                fun getMcInstance(profileObj: Any): Any? {
                    runCatching { XposedHelpers.callMethod(profileObj, "getMessagesController") }.getOrNull()?.let { return it }
                    val mcCls = resolveClass(classLoader, "org.telegram.messenger.MessagesController") ?: return null
                    val getInst = mcCls.declaredMethods.firstOrNull {
                        java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                            it.returnType == mcCls &&
                            it.parameterTypes.size == 1 &&
                            it.parameterTypes[0] == Int::class.javaPrimitiveType
                    } ?: return null
                    val acc = runCatching { XposedHelpers.getIntField(profileObj, "currentAccount") }.getOrDefault(0)
                    return runCatching { getInst.invoke(null, acc) }.getOrNull()
                }

                fun findChatById(mc: Any?, chatId: Long): Any? {
                    if (mc == null || chatId == 0L) return null
                    val m = mc.javaClass.declaredMethods.firstOrNull {
                        !java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                            it.parameterTypes.size == 1 &&
                            (it.parameterTypes[0] == java.lang.Long::class.java || it.parameterTypes[0] == Long::class.javaPrimitiveType) &&
                            it.returnType.name.contains("Chat") &&
                            !it.returnType.name.contains("Full")
                    } ?: return null
                    return runCatching {
                        val arg: Any = if (m.parameterTypes[0] == java.lang.Long::class.java) java.lang.Long.valueOf(chatId) else chatId
                        m.invoke(mc, arg)
                    }.getOrNull()
                }

                fun findUserById(mc: Any?, userId: Long): Any? {
                    if (mc == null || userId == 0L) return null
                    val m = mc.javaClass.declaredMethods.firstOrNull {
                        !java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                            it.parameterTypes.size == 1 &&
                            (it.parameterTypes[0] == java.lang.Long::class.java || it.parameterTypes[0] == Long::class.javaPrimitiveType) &&
                            it.returnType.name.contains("User") &&
                            !it.returnType.name.contains("Full")
                    } ?: return null
                    return runCatching {
                        val arg: Any = if (m.parameterTypes[0] == java.lang.Long::class.java) java.lang.Long.valueOf(userId) else userId
                        m.invoke(mc, arg)
                    }.getOrNull()
                }

                fun resolveProfileIds(profileObj: Any): Pair<Long, Long> {
                    var userId = runCatching { XposedHelpers.callMethod(profileObj, "getUserId") as? Long }.getOrNull() ?: 0L
                    var chatId = runCatching { XposedHelpers.callMethod(profileObj, "getChatId") as? Long }.getOrNull() ?: 0L
                    if (userId != 0L || chatId != 0L) return userId to chatId
                    val mc = getMcInstance(profileObj)
                    for (f in profileCls.declaredFields) {
                        if (f.type != Long::class.javaPrimitiveType || java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                        f.isAccessible = true
                        val v = runCatching { f.getLong(profileObj) }.getOrDefault(0L)
                        if (v <= 10000L) continue
                        if (findChatById(mc, v) != null) {
                            chatId = v
                            break
                        }
                        if (findUserById(mc, v) != null) {
                            userId = v
                            break
                        }
                    }
                    return userId to chatId
                }

                fun readDcId(profileObj: Any, userId: Long, chatId: Long): Int {
                    val mc = getMcInstance(profileObj)
                    if (userId != 0L && mc != null) {
                        val user = findUserById(mc, userId)
                        val photo = user?.let { runCatching { XposedHelpers.getObjectField(it, "photo") }.getOrNull() }
                        val dc = photo?.let { runCatching { XposedHelpers.getIntField(it, "dc_id") }.getOrNull() } ?: 0
                        if (dc > 0) return dc
                    } else if (chatId != 0L && mc != null) {
                        val chat = findChatById(mc, chatId)
                        val photo = chat?.let { runCatching { XposedHelpers.getObjectField(it, "photo") }.getOrNull() }
                        val dc = photo?.let { runCatching { XposedHelpers.getIntField(it, "dc_id") }.getOrNull() } ?: 0
                        if (dc > 0) return dc
                    }
                    return 0
                }

                val runtimeGetVT = java.util.concurrent.atomic.AtomicReference<Method?>(null)

                val vtCandidatesList = java.util.Collections.synchronizedList(mutableListOf<Method>())
                val vtHooked = AtomicBoolean(false)
                val textDetailVtRef = java.util.concurrent.atomic.AtomicInteger(2)

                fun hookGetVtIfNeeded(m: Method) {
                    if (!vtHooked.compareAndSet(false, true)) return
                    runtimeGetVT.set(m)
                    XposedBridge.hookMethod(
                        m,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (inScan.get() == true) return
                                val profileObj = resolveProfile(param.thisObject) ?: return
                                val (idRow, dcRow, regRow) = idDcRows[profileObj] ?: return
                                val pos = param.args.firstOrNull() as? Int ?: return
                                if (pos == idRow || pos == dcRow || pos == regRow) {
                                    param.result = textDetailVtRef.get()
                                }
                            }
                        },
                    )
                }

                fun ensureConcreteAdapterHooked(concreteCls: Class<*>, adapterInstance: Any? = null) {
                    if (!adapterHooked.compareAndSet(false, true)) return
                    fun isViewHolderType(cls: Class<*>): Boolean {
                        if (cls.isPrimitive || cls == Any::class.java || View::class.java.isAssignableFrom(cls)) return false
                        return runCatching { cls.getField("itemView").type == View::class.java }.getOrDefault(false) ||
                            cls.fields.any { it.type == View::class.java }
                    }
                    if (adapterInstance != null) {
                        val onCreateVh = concreteCls.declaredMethods.firstOrNull { m ->
                            !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                                !java.lang.reflect.Modifier.isAbstract(m.modifiers) &&
                                m.parameterTypes.size == 2 &&
                                android.view.ViewGroup::class.java.isAssignableFrom(m.parameterTypes[0]) &&
                                m.parameterTypes[1] == Int::class.javaPrimitiveType &&
                                isViewHolderType(m.returnType)
                        }?.apply { isAccessible = true }
                        if (onCreateVh != null) {
                            val dummyParent = android.widget.FrameLayout(appContext)
                            for (vt in 0..35) {
                                val vh = runCatching { onCreateVh.invoke(adapterInstance, dummyParent, vt) }.getOrNull() ?: continue
                                val iv = extractItemView(vh)
                                if (iv != null && textDetailCls.isInstance(iv)) {
                                    textDetailVtRef.set(vt)
                                    PatcherLog.state { "Telegram: #18 probed textDetailVt=$vt (${textDetailCls.name})" }
                                    break
                                }
                            }
                        }
                    }
                    val vtCandidates = concreteCls.declaredMethods.filter { m ->
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            !java.lang.reflect.Modifier.isAbstract(m.modifiers) &&
                            m.returnType == Int::class.javaPrimitiveType &&
                            m.parameterTypes.size == 1 &&
                            m.parameterTypes[0] == Int::class.javaPrimitiveType
                    }.onEach { it.isAccessible = true }
                    vtCandidatesList.addAll(vtCandidates)
                    val namedVt = runCatching {
                        XposedHelpers.findMethodExact(concreteCls, "getItemViewType", Int::class.javaPrimitiveType)
                    }.getOrNull()
                    if (namedVt != null) hookGetVtIfNeeded(namedVt)

                    val bindCands = concreteCls.declaredMethods.filter { m ->
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            !java.lang.reflect.Modifier.isAbstract(m.modifiers) &&
                            m.returnType == Void.TYPE &&
                            m.parameterTypes.size == 2 &&
                            isViewHolderType(m.parameterTypes[0]) &&
                            m.parameterTypes[1] == Int::class.javaPrimitiveType
                    }.onEach { it.isAccessible = true }
                    val onBind = runCatching {
                        concreteCls.declaredMethods.firstOrNull { m ->
                            !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                                !java.lang.reflect.Modifier.isAbstract(m.modifiers) &&
                                m.name == "onBindViewHolder" &&
                                m.parameterTypes.size == 2 &&
                                m.parameterTypes[1] == Int::class.javaPrimitiveType
                        }
                    }.getOrNull() ?: bindCands.firstOrNull { java.lang.reflect.Modifier.isPublic(it.modifiers) } ?: bindCands.firstOrNull()
                    PatcherLog.state {
                        "Telegram: #18 superAdapter=${concreteCls.superclass?.name} bindCands=${bindCands.map { "${it.name}:${java.lang.reflect.Modifier.isPublic(it.modifiers)}" }}"
                    }

                    val isEn = runCatching {
                        concreteCls.declaredMethods.firstOrNull { m ->
                            !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                                !java.lang.reflect.Modifier.isAbstract(m.modifiers) &&
                                m.name == "isEnabled" &&
                                m.parameterTypes.size == 1
                        }
                    }.getOrNull() ?: concreteCls.declaredMethods.filter { m ->
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            !java.lang.reflect.Modifier.isAbstract(m.modifiers) &&
                            m.returnType == Boolean::class.javaPrimitiveType &&
                            m.parameterTypes.size == 1 &&
                            isViewHolderType(m.parameterTypes[0])
                    }.let { list ->
                        list.firstOrNull { java.lang.reflect.Modifier.isPublic(it.modifiers) } ?: list.firstOrNull()
                    }?.apply { isAccessible = true }

                    PatcherLog.state {
                        "Telegram: #18 runtime adapter=${concreteCls.name} vtCands=${vtCandidates.map { it.name }} bind=${onBind?.name} enabled=${isEn?.name}"
                    }

                    if (isEn != null) {
                        XposedBridge.hookMethod(
                            isEn,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam) {
                                    val profileObj = resolveProfile(param.thisObject) ?: return
                                    val (idRow, _, _) = idDcRows[profileObj] ?: return
                                    val itemView = extractItemView(param.args.firstOrNull()) ?: return
                                    val tag = itemView.getTag(0x4E464944) as? Int ?: return
                                    if (tag == idRow) {
                                        param.result = true
                                    }
                                }
                            },
                        )
                    }
                    if (onBind != null) {
                        XposedBridge.hookMethod(
                            onBind,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam) {
                                    val profileObj = resolveProfile(param.thisObject) ?: return
                                    val itemView = extractItemView(param.args.getOrNull(0)) ?: return
                                    val pos = param.args.getOrNull(1) as? Int ?: return
                                    val (idRow, dcRow, regRow) = idDcRows[profileObj] ?: Triple(-1, -1, -1)
                                    val isIdRow = idRow >= 0 && pos == idRow && TelegramFeatureState.showProfileIdDc
                                    val isDcRow = dcRow >= 0 && pos == dcRow && TelegramFeatureState.showProfileIdDc
                                    val isRegRow = regRow >= 0 && pos == regRow && TelegramFeatureState.showRegistrationDate
                                    if (!isIdRow && !isDcRow && !isRegRow) {
                                        if (itemView.getTag(0x4E464944) != null) {
                                            itemView.setTag(0x4E464944, null)
                                            itemView.setTag(0x4E464945, null)
                                            itemView.setTag(0x4E464946, null)
                                            itemView.setOnClickListener(null)
                                        }
                                        return
                                    }
                                    if (!textDetailCls.isInstance(itemView)) return
                                    val (userId, chatId) = resolveProfileIds(profileObj)
                                    if (userId == 0L && chatId == 0L) return

                                    val displayValue: String
                                    val subtitle: String
                                    val copyLabel: String
                                    if (isRegRow) {
                                        displayValue = estimateRegistrationDate(userId)
                                        subtitle = "Registration date (estimated)"
                                        copyLabel = "Registration date"
                                    } else if (isDcRow) {
                                        val dcId = readDcId(profileObj, userId, chatId)
                                        val dcLocation = when (dcId) {
                                            1 -> "Miami, US"
                                            2 -> "Amsterdam, NL"
                                            3 -> "Miami, US"
                                            4 -> "Amsterdam, NL"
                                            5 -> "Singapore, SG"
                                            else -> null
                                        }
                                        displayValue = if (dcId > 0) {
                                            if (dcLocation != null) "$dcId ($dcLocation)" else dcId.toString()
                                        } else {
                                            "—"
                                        }
                                        subtitle = "DC ID"
                                        copyLabel = "DC ID"
                                    } else {
                                        val mc = getMcInstance(profileObj)
                                        val chat = if (userId == 0L && chatId != 0L) findChatById(mc, chatId) else null
                                        val isMegagroup = chat != null && runCatching { XposedHelpers.getBooleanField(chat, "megagroup") }.getOrDefault(false)
                                        val isBroadcast = chat != null && runCatching { XposedHelpers.getBooleanField(chat, "broadcast") }.getOrDefault(false)
                                        val isChannelType = chat != null && (chat.javaClass.simpleName.contains("TL_channel") || isMegagroup || isBroadcast)

                                        displayValue = when {
                                            userId != 0L -> userId.toString()
                                            isChannelType -> "-100$chatId"
                                            else -> "-$chatId"
                                        }
                                        val kindLabel = when {
                                            userId != 0L -> "ID"
                                            isBroadcast -> "Channel ID"
                                            else -> "Group ID"
                                        }
                                        subtitle = kindLabel
                                        copyLabel = kindLabel
                                    }

                                    // Cancel item animations and skip redundant setTextAndValue to stop ID/DC blinking.
                                    itemView.clearAnimation()
                                    itemView.animate().cancel()
                                    if (itemView.alpha != 1f) itemView.alpha = 1f
                                    if (itemView.translationY != 0f) itemView.translationY = 0f
                                    val contentKey = subtitle to displayValue
                                    if (itemView.getTag(0x4E464946) != contentKey) {
                                        runCatching {
                                            if (setTextAndValueMethod != null) {
                                                setTextAndValueMethod.invoke(itemView, displayValue, subtitle, false)
                                            } else {
                                                XposedHelpers.callMethod(itemView, "setTextAndValue", displayValue, subtitle, false)
                                            }
                                        }
                                        itemView.setTag(0x4E464946, contentKey)
                                    }
                                    itemView.setTag(0x4E464944, pos)
                                    if (isIdRow) {
                                        itemView.setTag(0x4E464945, copyLabel to displayValue)
                                        itemView.setOnClickListener { v ->
                                            val ctx = v.context
                                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                            cm?.setPrimaryClip(android.content.ClipData.newPlainText(copyLabel, displayValue))
                                            android.widget.Toast.makeText(ctx, "Copied $copyLabel: $displayValue", android.widget.Toast.LENGTH_SHORT).show()
                                        }
                                    } else {
                                        itemView.setTag(0x4E464945, null)
                                        itemView.setOnClickListener(null)
                                    }
                                    param.result = null
                                }
                            },
                        )
                    }
                }

                if (rowFields.isNotEmpty()) {
                    val lastInjectedRc = java.util.Collections.synchronizedMap(java.util.WeakHashMap<Any, Int>())
                    fun applyRowsInjection(profileObj: Any, adapter: Any?) {
                        val wantIdDc = TelegramFeatureState.showProfileIdDc
                        val (userId, chatId) = resolveProfileIds(profileObj)
                        val wantRegDate = TelegramFeatureState.showRegistrationDate && userId > 0L
                        if (!wantIdDc && !wantRegDate) {
                            idDcRows.remove(profileObj)
                            lastInjectedRc.remove(profileObj)
                            return
                        }
                        if (userId == 0L && chatId == 0L) return
                        if (!rcVerified.get() && adapter != null) {
                            val icMethod = getItemCountMethod ?: adapter.javaClass.methods.firstOrNull {
                                !java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                                    it.returnType == Int::class.javaPrimitiveType &&
                                    it.parameterTypes.isEmpty() &&
                                    it.declaringClass != Any::class.java
                            }
                            val count = runCatching { icMethod?.invoke(adapter) as? Int }.getOrNull() ?: 0
                            if (count > 3) {
                                val matched = rowFields.firstOrNull { it.getInt(profileObj) == count }
                                if (matched != null) {
                                    resolvedRcField = matched
                                    rcVerified.set(true)
                                    PatcherLog.state { "Telegram: #18 verified rcField=${matched.name} (count=$count)" }
                                }
                            }
                        }
                        val rcField = resolvedRcField ?: return
                        val rc = rcField.getInt(profileObj)
                        if (rc <= 0) {
                            PatcherLog.state { "Telegram: #18 rc=$rc (rcField=${rcField.name})" }
                            return
                        }
                        // Prevent double-injection (which caused rc=4->6->8 and blinking rows).
                        if (lastInjectedRc[profileObj] == rc && idDcRows.containsKey(profileObj)) return
                        idDcRows.remove(profileObj)

                        var insertPos = -1
                        val usernamePos = runCatching { XposedHelpers.getIntField(profileObj, "usernameRow") }.getOrDefault(-1)
                        val phonePos = runCatching { XposedHelpers.getIntField(profileObj, "phoneRow") }.getOrDefault(-1)
                        val infoHeaderPos = runCatching { XposedHelpers.getIntField(profileObj, "infoHeaderRow") }.getOrDefault(-1)

                        val maxKnownInfo = maxOf(usernamePos, phonePos)
                        if (maxKnownInfo in 0 until rc) {
                            insertPos = maxKnownInfo + 1
                        } else if (adapter != null) {
                            if (runtimeGetVT.get() == null) {
                                inScan.set(true)
                                try {
                                    for (cand in vtCandidatesList) {
                                        val vals = (0 until rc).mapNotNull { runCatching { cand.invoke(adapter, it) as? Int }.getOrNull() }
                                        if (vals.size == rc && vals.all { it in 0..100 }) {
                                            PatcherLog.state { "Telegram: #18 resolved true getVT=${cand.name} vts=$vals" }
                                            hookGetVtIfNeeded(cand)
                                            break
                                        }
                                    }
                                } finally {
                                    inScan.remove()
                                }
                            }
                            val vtMethod = runtimeGetVT.get()
                            if (vtMethod != null) {
                                inScan.set(true)
                                val seenVts = mutableListOf<Int>()
                                try {
                                    for (i in 0 until rc) {
                                        val vt = runCatching { vtMethod.invoke(adapter, i) as? Int }.getOrNull() ?: continue
                                        seenVts.add(vt)
                                        // Place after Phone (2) and Username/Link (3, 19), BEFORE Bio/CardEnd/Tabs (26, 4, 7, 12, 13)
                                        if (vt == 2 || vt == 3 || vt == 19) {
                                            insertPos = i + 1
                                        } else if (insertPos >= 0 && (vt == 26 || vt == 4 || vt == 7 || vt == 12 || vt == 13)) {
                                            break
                                        }
                                    }
                                    if (insertPos < 0 && infoHeaderPos in 0 until rc) {
                                        insertPos = infoHeaderPos + 1
                                    }
                                    if (insertPos < 0 && seenVts.isNotEmpty()) {
                                        val cardIdx = seenVts.indexOfLast { it == 19 || it == 3 }
                                        insertPos = if (cardIdx >= 0) cardIdx + 1 else 1.coerceAtMost(rc)
                                    }
                                } finally {
                                    inScan.remove()
                                }
                                if (insertPos < 0) {
                                    PatcherLog.state { "Telegram: #18 insertPos=-1 rc=$rc vts=$seenVts" }
                                }
                            }
                        }
                        if (insertPos < 0) return

                        val hasDc = readDcId(profileObj, userId, chatId) > 0
                        val idRow = if (wantIdDc) insertPos else -1
                        val dcRow = if (wantIdDc && hasDc) insertPos + 1 else -1
                        val regRow = if (wantRegDate) (insertPos + (if (wantIdDc) (if (hasDc) 2 else 1) else 0)) else -1
                        val added = (if (wantIdDc) (if (hasDc) 2 else 1) else 0) + (if (wantRegDate) 1 else 0)

                        for (f in rowFields) {
                            if (f == rcField) continue
                            val v = f.getInt(profileObj)
                            if (v in insertPos until rc) {
                                f.setInt(profileObj, v + added)
                            }
                        }
                        rcField.setInt(profileObj, rc + added)
                        lastInjectedRc[profileObj] = rc + added
                        idDcRows[profileObj] = Triple(idRow, dcRow, regRow)
                        PatcherLog.state { "Telegram: #18 injected idRow=$idRow dcRow=$dcRow regRow=$regRow rc=$rc->${rc + added} userId=$userId" }
                    }

                    val runtimeAdapterField = java.util.concurrent.atomic.AtomicReference<java.lang.reflect.Field?>(null)
                    profileCls.declaredMethods.firstOrNull { m ->
                        !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            m.returnType == View::class.java &&
                            m.parameterTypes.contentEquals(arrayOf(Context::class.java))
                    }?.let { cvMethod ->
                        XposedBridge.hookMethod(
                            cvMethod,
                            object : XC_MethodHook() {
                                override fun afterHookedMethod(param: MethodHookParam) {
                                    val p = param.thisObject ?: return
                                    var af = runtimeAdapterField.get()
                                    if (af == null) {
                                        af = profileCls.declaredFields.firstOrNull { f ->
                                            f.isAccessible = true
                                            val v = runCatching { f.get(p) }.getOrNull() ?: return@firstOrNull false
                                            val vc = v.javaClass
                                            !java.lang.reflect.Modifier.isAbstract(vc.modifiers) &&
                                                vc.declaredFields.any { it.type == profileCls } &&
                                                vc.declaredMethods.any { m -> !java.lang.reflect.Modifier.isStatic(m.modifiers) && !java.lang.reflect.Modifier.isAbstract(m.modifiers) && m.returnType == Int::class.javaPrimitiveType && m.parameterTypes.isEmpty() } &&
                                                vc.declaredMethods.any { m -> !java.lang.reflect.Modifier.isStatic(m.modifiers) && !java.lang.reflect.Modifier.isAbstract(m.modifiers) && m.returnType == Int::class.javaPrimitiveType && m.parameterTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType)) } &&
                                                vc.declaredMethods.any { m -> !java.lang.reflect.Modifier.isStatic(m.modifiers) && !java.lang.reflect.Modifier.isAbstract(m.modifiers) && m.returnType == Void.TYPE && m.parameterTypes.size == 2 && m.parameterTypes[1] == Int::class.javaPrimitiveType }
                                        }
                                        if (af != null) {
                                            runtimeAdapterField.set(af)
                                            PatcherLog.state { "Telegram: #18 createView resolved adapterField=${af.name} -> ${af.get(p)?.javaClass?.name}" }
                                        }
                                    }
                                    val adapter = runCatching { af?.get(p) }.getOrNull() ?: return
                                    adapterToProfile[adapter] = p
                                    ensureConcreteAdapterHooked(adapter.javaClass, adapter)
                                    // Hook RecyclerListView's OnItemClickListener so tapping ID/DC/RegDate copies to clipboard
                                    runCatching {
                                        for (f in profileCls.declaredFields) {
                                            f.isAccessible = true
                                            val lv = f.get(p) as? android.view.ViewGroup ?: continue
                                            // RecyclerListView/RecyclerView are R8-obfuscated; detect by method instead of class name.
                                            val setAnim = lv.javaClass.methods.firstOrNull {
                                                it.name == "setItemAnimator" && it.parameterTypes.size == 1
                                            }
                                            if (setAnim != null) {
                                                runCatching { setAnim.invoke(lv, null) }
                                            }
                                            val lField = lv.javaClass.fields.firstOrNull { lf ->
                                                lf.type.isInterface && lf.type.declaredMethods.any {
                                                    it.parameterTypes.size == 2 && it.parameterTypes[0] == View::class.java && it.parameterTypes[1] == Int::class.javaPrimitiveType
                                                }
                                            } ?: lv.javaClass.declaredFields.firstOrNull { lf ->
                                                lf.type.isInterface && lf.type.declaredMethods.any {
                                                    it.parameterTypes.size == 2 && it.parameterTypes[0] == View::class.java && it.parameterTypes[1] == Int::class.javaPrimitiveType
                                                }
                                            } ?: continue
                                            lField.isAccessible = true
                                            val listener = lField.get(lv) ?: continue
                                            val clickMethod = listener.javaClass.declaredMethods.firstOrNull {
                                                it.parameterTypes.size == 2 && it.parameterTypes[0] == View::class.java && it.parameterTypes[1] == Int::class.javaPrimitiveType
                                            }
                                            if (clickMethod != null && clickHookedListeners.add(listener.javaClass.name)) {
                                                XposedBridge.hookMethod(
                                                    clickMethod,
                                                    object : XC_MethodHook() {
                                                        override fun beforeHookedMethod(param: MethodHookParam) {
                                                            val v = param.args.getOrNull(0) as? View ?: return
                                                            val pair = v.getTag(0x4E464945) as? Pair<*, *> ?: return
                                                            val label = pair.first as? String ?: return
                                                            val value = pair.second as? String ?: return
                                                            val ctx = v.context
                                                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                                            cm?.setPrimaryClip(android.content.ClipData.newPlainText(label, value))
                                                            android.widget.Toast.makeText(ctx, "Copied $label: $value", android.widget.Toast.LENGTH_SHORT).show()
                                                            param.result = null
                                                        }
                                                    },
                                                )
                                            }
                                        }
                                    }
                                    if (idDcRows[p] == null) {
                                        applyRowsInjection(p, adapter)
                                        if (idDcRows[p] != null) {
                                            runCatching { XposedHelpers.callMethod(adapter, "notifyDataSetChanged") }
                                        }
                                    }
                                }
                            },
                        )
                    }

                    XposedBridge.hookAllMethods(
                        profileCls,
                        updateRowsMethodName,
                        object : XC_MethodHook() {
                            override fun afterHookedMethod(param: MethodHookParam) {
                                val profileObj = param.thisObject ?: return
                                val adapter = runCatching { (runtimeAdapterField.get() ?: adapterField).get(profileObj) }.getOrNull()
                                if (adapter != null) {
                                    adapterToProfile[adapter] = profileObj
                                    ensureConcreteAdapterHooked(adapter.javaClass, adapter)
                                }
                                applyRowsInjection(profileObj, adapter)
                            }
                        },
                    )
                }
            }
        }.onFailure { PatcherLog.error(it) { "Telegram: #18 failed" } }

        // #19 Always show Translate button in context menu & Translate all chats (no Premium required)
        runCatching {
            val tcCls = resolveClass(classLoader, "org.telegram.messenger.TranslateController")
            val msgObjCls = resolveClass(classLoader, "org.telegram.messenger.MessageObject")
            if (tcCls != null) {
                val trueIfTranslate = object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.forceTranslateButton) param.result = true
                    }
                }
                val trueIfFeatureGlobal = object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        // Only unlock the global Premium gate (0-arg). Leave per-chat overloads
                        // untouched so Telegram's "Do Not Translate" and "Hide translate" work.
                        if (param.args.isNotEmpty()) return
                        if (TelegramFeatureState.forceTranslateButton || TelegramFeatureState.translateAllChats) {
                            param.result = true
                        }
                    }
                }
                val trueIfAllChats = object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        // Only enable global chat-translate capability (0-arg); do not bypass
                        // per-chat "Do Not Translate" / hidden-bar decisions.
                        if (param.args.isNotEmpty()) return
                        if (TelegramFeatureState.translateAllChats) param.result = true
                    }
                }
                val cmcCtxHook = hookAllSafe(classLoader, "org.telegram.messenger.TranslateController", "isContextMenuTranslateEnabled", trueIfTranslate)
                hookAllSafe(classLoader, "org.telegram.messenger.TranslateController", "isFeatureAvailable", trueIfFeatureGlobal)
                hookAllSafe(classLoader, "org.telegram.messenger.TranslateController", "isChatTranslateEnabled", trueIfAllChats)
                if (cmcCtxHook == 0) {
                    runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val ctxMethods = bridge.findMethod {
                                matcher {
                                    declaredClass = tcCls.name
                                    returnType = "boolean"
                                    paramCount = 0
                                    usingStrings(listOf("translate_button"), StringMatchType.Contains)
                                }
                            }.map { it.name }.toSet()
                            if (ctxMethods.isNotEmpty()) {
                                hookBySignature(
                                    classLoader,
                                    "org.telegram.messenger.TranslateController",
                                    "TranslateController.isContextMenuTranslateEnabled",
                                    { m -> m.name in ctxMethods && m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.isEmpty() },
                                    trueIfTranslate,
                                )
                            }
                            val chatMethods = bridge.findMethod {
                                matcher {
                                    declaredClass = tcCls.name
                                    returnType = "boolean"
                                    paramCount = 0
                                    usingStrings(listOf("translate_chat_button"), StringMatchType.Contains)
                                }
                            }.map { it.name }.toSet()
                            if (chatMethods.isNotEmpty()) {
                                hookBySignature(
                                    classLoader,
                                    "org.telegram.messenger.TranslateController",
                                    "TranslateController.isChatTranslateEnabled",
                                    { m -> m.name in chatMethods && m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.isEmpty() },
                                    trueIfAllChats,
                                )
                            }
                            // Hook only the 0-arg isFeatureAvailable() (unlocks translate without Premium,
                            // while preserving Telegram's per-chat "Do Not Translate" and "Hide translate" checks).
                            val ucCls = resolveClass(classLoader, "org.telegram.messenger.UserConfig")
                            val featMethods = bridge.findMethod {
                                matcher {
                                    declaredClass = tcCls.name
                                    returnType = "boolean"
                                    paramCount = 0
                                    invokeMethods {
                                        if (ucCls != null) add { declaredClass = ucCls.name }
                                        if (chatMethods.isNotEmpty()) {
                                            add {
                                                declaredClass = tcCls.name
                                                name = chatMethods.first()
                                            }
                                        }
                                    }
                                }
                            }.map { it.name }.filter { it !in chatMethods }.toSet()
                            if (featMethods.isNotEmpty()) {
                                hookBySignature(
                                    classLoader,
                                    "org.telegram.messenger.TranslateController",
                                    "TranslateController.isFeatureAvailable",
                                    { m ->
                                        m.name in featMethods &&
                                            m.returnType == Boolean::class.javaPrimitiveType &&
                                            m.parameterTypes.isEmpty()
                                    },
                                    trueIfFeatureGlobal,
                                )
                            }
                        }
                    }
                }
                PatcherLog.state {
                    "Telegram: #19 TranslateController=${tcCls.name} longMethods=${tcCls.declaredMethods.filter { it.parameterTypes.size == 1 && it.parameterTypes[0] == Long::class.javaPrimitiveType }.joinToString(",") { "${it.name}:${it.returnType.simpleName}" }}"
                }

                // Add "Translate Entire Chat" / "Show Original" to every chat's 3-dot menu
                runCatching {
                    val chatActCls = resolveClass(classLoader, "org.telegram.ui.ChatActivity")
                    var activeDialogId = 0L
                    var toggleTransM: Method? = null
                    var isTransM: Method? = null
                    DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                        val isTransHit = bridge.findMethod {
                            matcher {
                                declaredClass = tcCls.name
                                returnType = "boolean"
                                paramTypes("long")
                                usingFields { add { declaredClass = tcCls.name } }
                            }
                        }.firstOrNull { it.name !in setOf("t", "v") }
                        if (isTransHit != null) {
                            isTransM = tcCls.declaredMethods.firstOrNull {
                                it.name == isTransHit.methodName && it.parameterTypes.contentEquals(arrayOf(Long::class.javaPrimitiveType))
                            }?.apply { isAccessible = true }
                            val toggleHit = bridge.findMethod {
                                matcher {
                                    declaredClass = tcCls.name
                                    returnType = "void"
                                    paramTypes("long")
                                    invokeMethods {
                                        add {
                                            declaredClass = tcCls.name
                                            name = isTransHit.methodName
                                        }
                                    }
                                }
                            }.firstOrNull()
                            if (toggleHit != null) {
                                toggleTransM = tcCls.declaredMethods.firstOrNull {
                                    it.name == toggleHit.methodName && it.parameterTypes.contentEquals(arrayOf(Long::class.javaPrimitiveType))
                                }?.apply { isAccessible = true }
                            }
                        }
                    }
                    PatcherLog.state {
                        "Telegram: #19 3-dot resolve chat=${chatActCls?.name} toggle=${toggleTransM?.name} isTrans=${isTransM?.name}"
                    }
                    val getTcInst3Dot = tcCls.declaredMethods.firstOrNull {
                        java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                            it.returnType == tcCls &&
                            it.parameterTypes.size == 1 &&
                            it.parameterTypes[0] == Int::class.javaPrimitiveType
                    }
                    val ucCls3Dot = resolveClass(classLoader, "org.telegram.messenger.UserConfig")
                    fun activeAcc(): Int = ucCls3Dot?.let {
                        runCatching { XposedHelpers.getStaticIntField(it, "selectedAccount") }.getOrNull()
                    } ?: 0
                    if (chatActCls != null) {
                        val getDialogIdM = chatActCls.declaredMethods.firstOrNull {
                            it.name == "getDialogId" ||
                                (it.returnType == Long::class.javaPrimitiveType && it.parameterTypes.isEmpty() && it.name.length <= 3)
                        }
                        chatActCls.declaredMethods.filter { it.name == "onResume" || it.name == "onFragmentCreate" }.forEach { m ->
                            XposedBridge.hookMethod(
                                m,
                                object : XC_MethodHook() {
                                    override fun afterHookedMethod(param: MethodHookParam) {
                                        val did = runCatching { getDialogIdM?.invoke(param.thisObject) as? Long }.getOrNull()
                                        if (did != null && did != 0L) activeDialogId = did
                                    }
                                },
                            )
                        }
                    }
                    if (toggleTransM != null) {
                        val injectPopupHook = object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                val did = if (activeDialogId != 0L) activeDialogId else lastActiveDialogId
                                if (!TelegramFeatureState.translateAllChats || did == 0L) return
                                val pw = param.thisObject as? android.widget.PopupWindow ?: return
                                val root = pw.contentView as? android.view.ViewGroup ?: return
                                val texts = ArrayList<android.widget.TextView>()
                                fun collect(vg: android.view.ViewGroup) {
                                    for (i in 0 until vg.childCount) {
                                        val c = vg.getChildAt(i)
                                        if (c is android.widget.TextView) texts.add(c)
                                        else if (c is android.view.ViewGroup) collect(c)
                                    }
                                }
                                collect(root)
                                val allStr = texts.mapNotNull { it.text?.toString() }
                                val isChatMenu = allStr.any {
                                    it.equals("Search", ignoreCase = true) ||
                                        it.equals("Mute", ignoreCase = true) ||
                                        it.equals("Unmute", ignoreCase = true) ||
                                        it.equals("Clear History", ignoreCase = true) ||
                                        it.equals("Leave channel", ignoreCase = true) ||
                                        it.equals("Leave group", ignoreCase = true) ||
                                        it.equals("Boost", ignoreCase = true) ||
                                        it.equals("Report", ignoreCase = true)
                                }
                                if (!isChatMenu) return
                                if (allStr.any { it.contains("Translate", ignoreCase = true) || it.contains("Show Original", ignoreCase = true) }) return
                                val sampleTv = texts.firstOrNull { !it.text.isNullOrBlank() } ?: return
                                val sampleRow = sampleTv.parent as? android.view.View ?: return
                                val listContainer = sampleRow.parent as? android.view.ViewGroup ?: return
                                val tcInst = runCatching { getTcInst3Dot?.invoke(null, activeAcc()) }.getOrNull() ?: return
                                val isTranslating = runCatching { isTransM?.invoke(tcInst, did) as? Boolean }.getOrDefault(false) ?: false
                                val label = if (isTranslating) "Show Original" else "Translate Entire Chat"
                                val row = android.widget.LinearLayout(root.context).apply {
                                    orientation = android.widget.LinearLayout.HORIZONTAL
                                    gravity = android.view.Gravity.CENTER_VERTICAL
                                    setPadding(sampleRow.paddingLeft, sampleRow.paddingTop, sampleRow.paddingRight, sampleRow.paddingBottom)
                                    minimumHeight = sampleRow.height.coerceAtLeast((48 * root.resources.displayMetrics.density).toInt())
                                    isClickable = true
                                    isFocusable = true
                                    val tv = android.widget.TextView(root.context).apply {
                                        text = label
                                        setTextColor(sampleTv.currentTextColor)
                                        setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, sampleTv.textSize)
                                        typeface = sampleTv.typeface
                                        setPadding(sampleTv.paddingLeft, 0, sampleTv.paddingRight, 0)
                                    }
                                    addView(tv)
                                    setOnClickListener {
                                        runCatching { toggleTransM?.invoke(tcInst, did) }
                                        runCatching { pw.dismiss() }
                                    }
                                }
                                listContainer.addView(row)
                            }
                        }
                        XposedBridge.hookAllMethods(android.widget.PopupWindow::class.java, "showAsDropDown", injectPopupHook)
                        XposedBridge.hookAllMethods(android.widget.PopupWindow::class.java, "showAtLocation", injectPopupHook)
                        PatcherLog.state { "Telegram: #19 3-dot translate PopupWindow hooked toggle=${toggleTransM?.name} isTrans=${isTransM?.name}" }
                    }
                }.onFailure { PatcherLog.error(it) { "Telegram: #19 3-dot translate menu failed" } }

                // Hook TranslateController.isContextMenuTranslateEnabled to also capture the active MessageObject if passed,
                // and resolve pushToTranslate ("pending translation +") + TranslateAlert2 for inline translation.
                val msgObjCls = resolveClass(classLoader, "org.telegram.messenger.MessageObject")
                var pushToTranslateMethod: Method? = null
                runCatching {
                    DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                        val pushHit = bridge.findMethod {
                            matcher {
                                declaredClass = tcCls.name
                                returnType = "void"
                                usingStrings(listOf("pending translation +"), StringMatchType.Contains)
                            }
                        }.firstOrNull()
                        if (pushHit != null) {
                            pushToTranslateMethod = tcCls.declaredMethods.firstOrNull {
                                it.name == pushHit.methodName && it.parameterTypes.size == pushHit.paramCount
                            }?.apply { isAccessible = true }
                        }
                    }
                }
                if (msgObjCls != null) {
                    // Capture MessageObject when ChatMessageCell is touched/selected
                    val cmcCls = resolveClass(classLoader, "org.telegram.ui.Cells.ChatMessageCell")
                    cmcCls?.declaredMethods?.firstOrNull {
                        it.name == "onTouchEvent" && it.parameterTypes.contentEquals(arrayOf(android.view.MotionEvent::class.java))
                    }?.let { touchM ->
                        XposedBridge.hookMethod(
                            touchM,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam) {
                                    val cell = param.thisObject ?: return
                                    val mo = cell.javaClass.declaredFields.firstOrNull { it.type == msgObjCls }?.let { f ->
                                        f.isAccessible = true
                                        runCatching { f.get(cell) }.getOrNull()
                                    }
                                    if (mo != null) {
                                        lastContextMessageObj = mo
                                        lastContextTouchMs = System.currentTimeMillis()
                                    }
                                }
                            },
                        )
                    }
                }

                // Hook TranslateAlert2.showAlert to trigger inline pushToTranslate instead of popup
                val alertCls = XposedHelpers.findClassIfExists("org.telegram.ui.Components.TranslateAlert2", classLoader)
                    ?: runCatching {
                        DexKitBridge.create(appContext.applicationInfo.sourceDir).use { bridge ->
                            val tlClsName = bridge.findMethod {
                                matcher {
                                    name = "<clinit>"
                                    usingNumbers(0xa5eec345.toInt())
                                }
                            }.firstOrNull()?.declaredClassName
                            val callers = if (tlClsName != null) {
                                bridge.findMethod {
                                    matcher {
                                        invokeMethods {
                                            add {
                                                declaredClass = tlClsName
                                                name = "<init>"
                                            }
                                        }
                                    }
                                }.map { it.declaredClassName }.distinct()
                            } else emptyList()
                            val dialogCls = callers.firstNotNullOfOrNull { name ->
                                val c = XposedHelpers.findClassIfExists(name, classLoader) ?: return@firstNotNullOfOrNull null
                                when {
                                    android.app.Dialog::class.java.isAssignableFrom(c) -> c
                                    c.enclosingClass != null && android.app.Dialog::class.java.isAssignableFrom(c.enclosingClass!!) -> c.enclosingClass
                                    else -> null
                                }
                            }
                            PatcherLog.state { "Telegram: #19 tlTrans=$tlClsName callers=$callers dialog=${dialogCls?.name}" }
                            dialogCls
                        }
                    }.onFailure { PatcherLog.error(it) { "Telegram: #19 alertCls lookup failed" } }.getOrNull()
                PatcherLog.state {
                    "Telegram: #19 inline translate resolve alert=${alertCls?.name} push=${pushToTranslateMethod?.name}(${pushToTranslateMethod?.parameterTypes?.joinToString(",") { it.simpleName }})"
                }
                if (alertCls != null && pushToTranslateMethod != null) {
                    val ucClsInline = resolveClass(classLoader, "org.telegram.messenger.UserConfig")
                    val getTcInst = tcCls.declaredMethods.firstOrNull {
                        java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                            it.returnType == tcCls &&
                            it.parameterTypes.size == 1 &&
                            it.parameterTypes[0] == Int::class.javaPrimitiveType
                    }
                    fun activeInlineAcc(): Int = ucClsInline?.let {
                        runCatching { XposedHelpers.getStaticIntField(it, "selectedAccount") }.getOrNull()
                    } ?: 0
                    val triggerInline = { toLangArg: String? ->
                        val mo = lastContextMessageObj
                        if (mo != null) {
                            val toLang = toLangArg?.takeIf { it.length in 2..8 }
                                ?: java.util.Locale.getDefault().language.ifBlank { "en" }
                            val tcInst = runCatching { getTcInst?.invoke(null, 0) }.getOrNull()
                            if (tcInst != null) {
                                val pt = pushToTranslateMethod!!.parameterTypes
                                val args = arrayOfNulls<Any>(pt.size)
                                for (i in pt.indices) {
                                    args[i] = when {
                                        pt[i].isInstance(mo) -> mo
                                        pt[i] == String::class.java -> toLang
                                        pt[i] == Boolean::class.javaPrimitiveType -> true
                                        pt[i].isInterface -> java.lang.reflect.Proxy.newProxyInstance(
                                            classLoader,
                                            arrayOf(pt[i]),
                                        ) { _, _, _ -> null }
                                        else -> null
                                    }
                                }
                                val res = runCatching { pushToTranslateMethod!!.invoke(tcInst, *args) }
                                if (res.isSuccess) {
                                    PatcherLog.state { "Telegram: #19 inline pushToTranslate triggered lang=$toLang" }
                                    true
                                } else {
                                    res.exceptionOrNull()?.let { PatcherLog.error(it) { "Telegram: #19 pushToTranslate failed" } }
                                    false
                                }
                            } else false
                        } else false
                    }
                    val showMethods = alertCls.declaredMethods.filter { m ->
                        java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                            m.parameterTypes.any { it == Context::class.java } &&
                            m.parameterTypes.size >= 6
                    }
                    for (sm in showMethods) {
                        XposedBridge.hookMethod(
                            sm,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam) {
                                    if (!TelegramFeatureState.forceTranslateButton) return
                                    val toLang = param.args.filterIsInstance<String>().lastOrNull { it.length in 2..8 }
                                    if (triggerInline(toLang)) param.result = null
                                }
                            },
                        )
                    }
                    val dialogShow = runCatching { alertCls.getMethod("show") }.getOrNull()
                    if (dialogShow != null) {
                        XposedBridge.hookMethod(
                            dialogShow,
                            object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam) {
                                    if (!TelegramFeatureState.forceTranslateButton) return
                                    if (triggerInline(null)) param.result = null
                                }
                            },
                        )
                    }
                    PatcherLog.state { "Telegram: #19 inline translate hooked alert=${alertCls.name} push=${pushToTranslateMethod?.name} show=${showMethods.size} dlg=${dialogShow != null}" }
                } else if (pushToTranslateMethod != null) {
                    val ucClsInline = resolveClass(classLoader, "org.telegram.messenger.UserConfig")
                    val getTcInst = tcCls.declaredMethods.firstOrNull {
                        java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                            it.returnType == tcCls &&
                            it.parameterTypes.size == 1 &&
                            it.parameterTypes[0] == Int::class.javaPrimitiveType
                    }
                    fun activeInlineAcc(): Int = ucClsInline?.let {
                        runCatching { XposedHelpers.getStaticIntField(it, "selectedAccount") }.getOrNull()
                    } ?: 0
                    XposedHelpers.findAndHookMethod(
                        android.app.Dialog::class.java,
                        "show",
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (!TelegramFeatureState.forceTranslateButton) return
                                val dlg = param.thisObject ?: return
                                val cls = dlg.javaClass
                                if (cls.name.contains("AlertDialog")) return
                                val mo = lastContextMessageObj ?: return
                                val dt = System.currentTimeMillis() - lastContextTouchMs
                                if (dt > 10_000L) return
                                val fields = cls.declaredFields
                                val strCount = fields.count { it.type == String::class.java }
                                val charSeqCount = fields.count { CharSequence::class.java.isAssignableFrom(it.type) }
                                val listCount = fields.count { List::class.java.isAssignableFrom(it.type) }
                                PatcherLog.state {
                                    "Telegram: #19 Dialog#show cls=${cls.name} super=${cls.superclass?.name} dt=$dt str=$strCount cs=$charSeqCount list=$listCount fields=${fields.joinToString(",") { "${it.name}:${it.type.simpleName}" }}"
                                }
                                val isTranslateAlert = (strCount >= 2 && charSeqCount >= 1) ||
                                    (fields.size <= 4 && fields.any { it.type == Runnable::class.java } && dt <= 6_000L)
                                if (!isTranslateAlert) return
                                val toLang = fields.filter { it.type == String::class.java }
                                    .mapNotNull { f ->
                                        f.isAccessible = true
                                        (runCatching { f.get(dlg) }.getOrNull() as? String)?.takeIf { it.length in 2..8 && it != "und" }
                                    }.lastOrNull() ?: java.util.Locale.getDefault().language.ifBlank { "en" }
                                val tcInst = runCatching { getTcInst?.invoke(null, activeInlineAcc()) }.getOrNull() ?: return
                                val pt = pushToTranslateMethod!!.parameterTypes
                                val args = arrayOfNulls<Any>(pt.size)
                                for (i in pt.indices) {
                                    args[i] = when {
                                        pt[i].isInstance(mo) -> mo
                                        pt[i] == String::class.java -> toLang
                                        pt[i] == Boolean::class.javaPrimitiveType -> true
                                        pt[i].isInterface -> java.lang.reflect.Proxy.newProxyInstance(
                                            classLoader,
                                            arrayOf(pt[i]),
                                        ) { _, _, _ -> null }
                                        else -> null
                                    }
                                }
                                val res = runCatching { pushToTranslateMethod!!.invoke(tcInst, *args) }
                                if (res.isSuccess) {
                                    param.result = null
                                    PatcherLog.state { "Telegram: #19 inline pushToTranslate triggered via Dialog(${cls.name}) lang=$toLang" }
                                } else {
                                    res.exceptionOrNull()?.let { PatcherLog.error(it) { "Telegram: #19 pushToTranslate failed" } }
                                }
                            }
                        },
                    )
                    PatcherLog.state { "Telegram: #19 inline translate hooked Dialog#show fallback push=${pushToTranslateMethod?.name}" }
                }
            }
            // Intercept TL_messages_translateText in ConnectionsManager#sendRequestInternal for non-Premium translation
            val cmCls = resolveClass(classLoader, "org.telegram.tgnet.ConnectionsManager")
            if (cmCls != null) {
                val sendReqMethods = cmCls.declaredMethods.filter { m ->
                    val p = m.parameterTypes
                    !java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                        p.size >= 2 &&
                        p[0].name.contains("TLObject") &&
                        p[1].name.contains("RequestDelegate")
                }
                for (srm in sendReqMethods) {
                    XposedBridge.hookMethod(
                        srm,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                if (!TelegramFeatureState.forceTranslateButton && !TelegramFeatureState.translateAllChats) return
                                val req = param.args.getOrNull(0) ?: return
                                val delegate = param.args.getOrNull(1) ?: return
                                val isTranslateReq = req.javaClass.name.contains("TL_messages_translateText") ||
                                    runCatching { XposedHelpers.getStaticIntField(req.javaClass, "constructor") == 0xa5eec345.toInt() }.getOrDefault(false)
                                if (!isTranslateReq) return
                                val toLang = runCatching { XposedHelpers.getObjectField(req, "to_lang") as? String }.getOrNull()
                                    ?.takeIf { it.isNotBlank() } ?: java.util.Locale.getDefault().language.ifBlank { "en" }
                                val texts = extractTranslateTexts(req) ?: return
                                if (texts.isEmpty()) return
                                param.result = if (srm.returnType == Int::class.javaPrimitiveType) 0 else null
                                translateExecutor.execute {
                                    val translated = texts.map { googleTranslate(it, toLang) }
                                    val resp = buildTranslateResult(classLoader, translated)
                                    val runM = delegate.javaClass.methods.firstOrNull {
                                        it.name == "run" && it.parameterTypes.size == 2
                                    }
                                    PatcherLog.state { "Telegram: #19 translate req texts=${texts.size} to=$toLang resp=${resp != null} runM=${runM != null}" }
                                    if (resp != null && runM != null) {
                                        runCatching { runM.invoke(delegate, resp, null) }
                                    }
                                }
                            }
                        },
                    )
                }
                PatcherLog.state { "Telegram: #19 hooked ConnectionsManager translate (${sendReqMethods.size})" }
            }
        }.onFailure { PatcherLog.error(it) { "Telegram: #19 failed" } }

        PatcherLog.state { "Telegram: NexFusion core hooks registered" }
    }

    private fun extractTranslateTexts(req: Any): List<String>? {
        val textField = runCatching { XposedHelpers.getObjectField(req, "text") as? List<*> }.getOrNull()
        if (!textField.isNullOrEmpty()) {
            return textField.map { item ->
                if (item == null) "" else runCatching { XposedHelpers.getObjectField(item, "text") as? String }.getOrNull().orEmpty()
            }
        }
        val peer = runCatching { XposedHelpers.getObjectField(req, "peer") }.getOrNull() ?: return null
        val ids = runCatching { XposedHelpers.getObjectField(req, "id") as? List<*> }.getOrNull() ?: return null
        if (ids.isEmpty()) return null
        val cid = runCatching { XposedHelpers.getLongField(peer, "channel_id") }.getOrDefault(0L)
        val gid = runCatching { XposedHelpers.getLongField(peer, "chat_id") }.getOrDefault(0L)
        val uid = runCatching { XposedHelpers.getLongField(peer, "user_id") }.getOrDefault(0L)
        val dialogId = when {
            cid != 0L -> -kotlin.math.abs(cid)
            gid != 0L -> -kotlin.math.abs(gid)
            uid != 0L -> kotlin.math.abs(uid)
            else -> return null
        }
        val out = ArrayList<String>(ids.size)
        for (rawId in ids) {
            val id = (rawId as? Number)?.toInt() ?: continue
            out.add(translateTextCache["$dialogId:$id"].orEmpty())
        }
        return if (out.isEmpty()) null else out
    }

    private fun googleTranslate(text: String, toLang: String): String {
        if (text.isBlank()) return text
        return runCatching {
            val enc = java.net.URLEncoder.encode(text, "UTF-8")
            val lang = java.net.URLEncoder.encode(toLang.substringBefore('_').substringBefore('-'), "UTF-8")
            val url = java.net.URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$lang&dt=t&q=$enc")
            val conn = (url.openConnection() as java.net.HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = org.json.JSONArray(body).getJSONArray(0)
            val sb = StringBuilder()
            for (i in 0 until arr.length()) {
                sb.append(arr.getJSONArray(i).getString(0))
            }
            sb.toString().ifBlank { text }
        }.getOrDefault(text)
    }

    private fun buildTranslateResult(classLoader: ClassLoader, texts: List<String>): Any? {
        return runCatching {
            val respCls = resolveClass(classLoader, "org.telegram.tgnet.TLRPC\$TL_messages_translateResult") ?: return null
            val tweCls = resolveClass(classLoader, "org.telegram.tgnet.TLRPC\$TL_textWithEntities") ?: return null
            val resp = respCls.getDeclaredConstructor().newInstance()
            val list = ArrayList<Any>(texts.size)
            for (t in texts) {
                val twe = tweCls.getDeclaredConstructor().newInstance()
                runCatching { XposedHelpers.setObjectField(twe, "text", t) }
                if (runCatching { XposedHelpers.getObjectField(twe, "entities") }.getOrNull() == null) {
                    runCatching { XposedHelpers.setObjectField(twe, "entities", ArrayList<Any>()) }
                }
                list.add(twe)
            }
            XposedHelpers.setObjectField(resp, "result", list)
            resp
        }.getOrNull()
    }

    private fun estimateRegistrationDate(userId: Long): String {
        if (userId <= 1000000L) return "before September 2013"
        val anchors = arrayOf(
            217509L to 1382662080L, 2768400L to 1383242400L, 6256671L to 1390013486L, 11538510L to 1391104800L,
            15835240L to 1392832800L, 23646070L to 1393351200L, 38015510L to 1393632000L, 44634660L to 1396720800L,
            45641754L to 1398167867L, 46145305L to 1400198000L, 54845230L to 1403287200L, 60457419L to 1408075000L,
            63263518L to 1414454000L, 72776425L to 1427835600L, 95308423L to 1428238000L, 103204956L to 1433032767L,
            110306836L to 1434314267L, 115831565L to 1438524943L, 124872440L to 1439838000L, 127929226L to 1442623033L,
            133909600L to 1444158000L, 139646974L to 1444273680L, 143445120L to 1448910000L, 155983984L to 1449370973L,
            172144707L to 1454045640L, 188459175L to 1457850160L, 222021230L to 1465326000L, 225034350L to 1466190000L,
            267103082L to 1472677200L, 279333717L to 1473142920L, 281973858L to 1475301600L, 285253070L to 1476817200L,
            294851030L to 1479582000L, 297621220L to 1481828400L, 310042805L to 1487106000L, 328122828L to 1487205960L,
            339965214L to 1489772244L, 369669040L to 1490814000L, 399597034L to 1496257200L, 400169470L to 1501441200L,
            409518943L to 1506848400L, 484976017L to 1516084200L, 501535268L to 1518638400L, 554990133L to 1521187200L,
            573604341L to 1523822400L, 601341900L to 1531829829L, 655730151L to 1537472400L, 675879664L to 1539510300L,
            695531082L to 1541019600L, 707751101L to 1542304800L, 717887953L to 1545429600L, 774723749L to 1550821640L,
            820050353L to 1557302400L, 871177218L to 1561951200L, 920778234L to 1568803164L, 970269006L to 1574693313L,
            1020178246L to 1576957200L, 1040151903L to 1577817000L, 1059845356L to 1578848886L, 1081554131L to 1580504400L,
            1130489378L to 1583002800L, 1145856008L to 1586342040L, 1170070589L to 1588284000L, 1202891775L to 1588310640L,
            1232810985L to 1590890220L, 1279382482L to 1590934320L, 1334421204L to 1597360114L, 1382531194L to 1600188120L,
            1383895297L to 1601492400L, 1415571066L to 1604817900L, 1439824385L to 1606762800L, 1471194210L to 1606813200L,
            1485680298L to 1609437600L, 1514538817L to 1609441200L, 1578805533L to 1612119600L, 1649902679L to 1612670965L,
            1692464211L to 1615402500L, 1735271901L to 1618786994L, 1788462219L to 1622458800L, 1824157837L to 1622576984L,
            1881430862L to 1623440640L, 1938921569L to 1626933294L, 1991158335L to 1630556060L, 2030606431L to 1631992680L,
            2250645697L to 1633515812L, 5017595749L to 1638309600L, 5035057026L to 1640352847L, 5065900297L to 1640977200L,
            5124099423L to 1643662800L, 5199399786L to 1645002097L, 5249255238L to 1646383782L, 5290311052L to 1647451401L,
            5297354132L to 1648760400L, 5318972588L to 1651937341L, 5362593868L to 1652024520L, 5396575599L to 1654553525L,
            5402540458L to 1656615600L, 5502182459L to 1658314837L, 5562600534L to 1659301200L, 5584365163L to 1659366750L,
            5608562550L to 1664012820L, 5644144970L to 1664703130L, 5731896020L to 1667242122L, 5778063231L to 1667477640L,
            5821105646L to 1671677863L, 5844821188L to 1672506000L, 5856660622L to 1673991930L, 5903848700L to 1675280531L,
            5983654523L to 1681223063L, 6025903944L to 1681680600L, 6115110768L to 1683830609L, 6297860552L to 1688115560L,
            6373693377L to 1692301478L, 6433264186L to 1692763697L, 6507968649L to 1695301080L, 6609923725L to 1696100400L,
            6639644540L to 1698760800L, 6845043276L to 1704907301L, 7043862629L to 1711876800L, 7129689557L to 1715623200L,
            7191651807L to 1721136600L, 7255466649L to 1724214000L, 7347120414L to 1724655600L, 7424559477L to 1727733600L,
            7490725809L to 1729065600L, 7509628470L to 1732991400L, 7519637470L to 1734202800L, 7537361651L to 1735686000L,
            7552093513L to 1738224000L, 7716779743L to 1739042100L, 7967849270L to 1743318900L, 8096580061L to 1745982867L,
            8218310808L to 1758394800L, 8379482677L to 1759605750L, 8541347308L to 1763236800L, 8587904527L to 1764543600L,
        )
        var ts = anchors.last().second
        for (i in 1 until anchors.size) {
            if (userId <= anchors[i].first) {
                val (id0, t0) = anchors[i - 1]
                val (id1, t1) = anchors[i]
                val ratio = (userId - id0).toDouble() / (id1 - id0).toDouble()
                ts = (t0 + ratio * (t1 - t0)).toLong()
                break
            }
        }
        val sdf = java.text.SimpleDateFormat("MMMM yyyy", java.util.Locale.ENGLISH)
        return "about " + sdf.format(java.util.Date(ts * 1000L))
    }
}

val TelegramNexFusionSettingsPatch = patch(
    name = "NexFusion settings",
    description = "Open the 3-dots menu inside Telegram and tap NexFusion to toggle all ghost mode, anti-delete, media, privacy, chat, and UI features.",
    use = true,
) {
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

private fun tgPatch(
    name: String,
    description: String,
    prefKey: String,
    applyState: (Boolean) -> Unit,
) = patch(
    name = name,
    description = description,
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, prefKey)
    applyState(TelegramPrefs.getBool(appContext, prefKey, true))
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramLocalPremiumPatch = tgPatch("Local Premium", "Unlocks client-side Telegram Premium UI and local perks.", "tg_local_premium") { TelegramFeatureState.localPremium = it }
val TelegramDisableSponsoredMessagesPatch = tgPatch("Disable sponsored messages", "Hides sponsored ad messages in Telegram channels.", "tg_disable_sponsored") { TelegramFeatureState.disableSponsored = it }
val TelegramAllowContentSavingPatch = tgPatch("Allow content saving", "Allows saving and forwarding messages from restricted chats and channels.", "tg_allow_content_saving") { TelegramFeatureState.allowContentSaving = it }
val TelegramEnableSavingStoriesPatch = tgPatch("Enable saving stories", "Allows saving and taking screenshots of Telegram stories.", "tg_enable_saving_stories") { TelegramFeatureState.enableSavingStories = it }
val TelegramAllowScreenshotsPatch = tgPatch("Allow screenshots everywhere", "Removes FLAG_SECURE screenshot restrictions across Telegram.", "tg_allow_screenshots") { TelegramFeatureState.allowScreenshots = it }
val TelegramHideSeenPatch = tgPatch("Hide seen status (private chats)", "Prevents sending read receipts for private chats.", "tg_hide_seen_private") { TelegramFeatureState.hideSeenPrivate = it }
val TelegramHideSeenGroupsPatch = tgPatch("Hide seen status (groups & channels)", "Prevents sending read receipts for groups and channels.", "tg_hide_seen_groups") { TelegramFeatureState.hideSeenGroups = it }
val TelegramHideTypingPatch = tgPatch("Hide typing status", "Prevents sending typing and recording activity indicators.", "tg_hide_typing") { TelegramFeatureState.hideTyping = it }
val TelegramHideStoryViewsPatch = tgPatch("Hide story views", "Prevents sending story view receipts when watching stories.", "tg_hide_story_views") { TelegramFeatureState.hideStoryViews = it }
val TelegramHideOnlinePatch = tgPatch("Hide online status", "Forces account status updates to report offline.", "tg_hide_online") { TelegramFeatureState.hideOnline = it }
val TelegramHidePhoneNumberPatch = tgPatch("Hide phone number", "Masks your phone number in Telegram drawer and settings.", "tg_hide_phone_number") { TelegramFeatureState.hidePhoneNumber = it }
val TelegramAntiDeletePatch = tgPatch("Anti-delete messages", "Prevents deleted messages from disappearing from your local chat history.", "tg_anti_delete") { TelegramFeatureState.antiDelete = it }
val TelegramAntiDisappearingPatch = tgPatch("Anti-disappearing messages & media", "Prevents expiring TTL messages and view-once media from being removed locally.", "tg_anti_disappearing") { TelegramFeatureState.antiDisappearing = it }
val TelegramEditHistoryPatch = tgPatch("Save edit history", "Keeps a local history of edited messages so you can view previous versions.", "tg_edit_history") { TelegramFeatureState.editHistory = it }
val TelegramNoScreenshotNotifyPatch = tgPatch("Disable screenshot notifications", "Prevents sending screenshot notifications in secret chats.", "tg_no_screenshot_notify") { TelegramFeatureState.noScreenshotNotify = it }
val TelegramPreventSecretMediaPatch = tgPatch("Prevent secret media self-destruct", "Blocks self-destruct read/delete signals for disappearing photos and videos.", "tg_prevent_secret_media") { TelegramFeatureState.preventSecretMedia = it }
val TelegramBoostDownloadSpeedPatch = tgPatch("Boost download speed", "Increases FileLoadOperation chunk size and parallel CDN download requests.", "tg_boost_download") { TelegramFeatureState.boostDownload = it }
val TelegramBoostUploadSpeedPatch = tgPatch("Boost upload speed", "Increases FileUploadOperation chunk size and parallel upload connections.", "tg_boost_upload") { TelegramFeatureState.boostUpload = it }
val TelegramShowSecondsPatch = tgPatch("Show seconds in timestamps", "Displays seconds (HH:mm:ss) in message timestamps.", "tg_show_seconds") { TelegramFeatureState.showSeconds = it }
val TelegramHideUpdatePromptsPatch = tgPatch("Hide app update prompts", "Suppresses Telegram in-app update checks and version banners.", "tg_hide_update_prompts") { TelegramFeatureState.hideUpdatePrompts = it }
val TelegramEnableNewsFeedPatch = tgPatch("Enable news feed", "Enables the News Feed tab on Telegram 13.4 and newer.", "tg_enable_news_feed") { TelegramFeatureState.enableNewsFeed = it }
val TelegramHideStoriesPatch = tgPatch("Hide stories", "Hides the Stories bar from the chat list.", "tg_hide_stories") { TelegramFeatureState.hideStories = it }
val TelegramDisableProxySponsorPatch = tgPatch("Disable proxy sponsor", "Hides the pinned sponsor channel added by MTProto proxies.", "tg_disable_proxy_sponsor") { TelegramFeatureState.disableProxySponsor = it }
val TelegramUnlimitedPinsPatch = tgPatch("Unlimited pinned chats", "Removes the local limit on pinned chats and dialogs.", "tg_unlimited_pins") { TelegramFeatureState.unlimitedPins = it }
val TelegramDisableDoubleTapReactionPatch = tgPatch("Disable double-tap reaction", "Stops double-tapping a message from sending a quick reaction.", "tg_disable_double_tap_reaction") { TelegramFeatureState.disableDoubleTapReaction = it }
val TelegramDisableNumberRoundingPatch = tgPatch("Disable number rounding", "Shows exact member, view, and reaction counts instead of rounded values.", "tg_disable_number_rounding") { TelegramFeatureState.disableNumberRounding = it }
val TelegramRevealSpoilersPatch = tgPatch("Reveal spoilers automatically", "Shows spoiler-hidden text and media without tapping.", "tg_reveal_spoilers") { TelegramFeatureState.revealSpoilers = it }
val TelegramShowMessageIdPatch = tgPatch("Show message ID", "Displays the numeric message ID in message details/timestamps.", "tg_show_message_id") { TelegramFeatureState.showMessageId = it }
val TelegramShowProfileIdDcPatch = tgPatch("Show profile ID & DC", "Shows user/chat ID and datacenter number on profile pages.", "tg_show_profile_id_dc") { TelegramFeatureState.showProfileIdDc = it }
val TelegramShowRegistrationDatePatch = tgPatch("Show registration date", "Estimates and displays account registration date on user profiles.", "tg_show_registration_date") { TelegramFeatureState.showRegistrationDate = it }
val TelegramForceTranslateButtonPatch = tgPatch("Force translate button", "Always shows the Translate button in message menus.", "tg_force_translate_button") { TelegramFeatureState.forceTranslateButton = it }
val TelegramTranslateAllChatsPatch = tgPatch("Translate all chats", "Shows the chat translation bar in all chats without Premium.", "tg_translate_all_chats") { TelegramFeatureState.translateAllChats = it }
val TelegramDisableAppLoggingPatch = tgPatch("Disable app logging", "Reduces internal Telegram debug logs and file writes.", "tg_disable_app_logging") { TelegramFeatureState.disableAppLogging = it }
val TelegramFixTlErrorPatch = tgPatch("Fix TL error", "Attempts to recover from common Telegram serialization errors.", "tg_fix_tl_error") { TelegramFeatureState.fixTlError = it }
val TelegramMarkReadAfterSendPatch = tgPatch("Mark read after sending", "Marks a chat as read only after you send a reply.", "tg_mark_read_after_send") { TelegramFeatureState.markReadAfterSend = it }
val TelegramDisableChannelSwipeBackPatch = tgPatch("Disable channel swipe back", "Disables accidental swipe-back gestures inside channels.", "tg_disable_channel_swipe_back") { TelegramFeatureState.disableChannelSwipeBack = it }
val TelegramDisableProfileSwipeBackPatch = tgPatch("Disable profile swipe back", "Disables accidental swipe-back gestures on profile screens.", "tg_disable_profile_swipe_back") { TelegramFeatureState.disableProfileSwipeBack = it }

val TelegramPatches = arrayOf(
    TelegramNexFusionSettingsPatch,
)
