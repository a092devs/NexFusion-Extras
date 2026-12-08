package io.github.a092devs.nexfusion.extras.pinterest

import android.app.DownloadManager
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.net.Uri
import android.os.Environment
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.IHook
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodHook.MethodHookParam
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import io.github.a092devs.nexfusion.patch
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap

// Ported from browzomje/browzomje-patches (GPL-3.0).

val PinterestDisableAds = patch(
    name = "Disable ads",
    description = "Removes sponsored pins from feeds and collapses ad-only views.",
    use = false,
) {
    installPinterestAdFilter()
}

val PinterestSanitizeLinks = patch(
    name = "Sanitize shared & copied links",
    description = "Strips tracking query parameters when sharing or copying Pinterest links.",
    use = false,
) {
    installPinterestLinkSanitizer()
}

val PinterestNeutralizeAdId = patch(
    name = "Neutralize advertising ID",
    description = "Returns an empty Google Advertising ID and forces limit ad tracking.",
    use = false,
) {
    installAdvertisingIdNeutralizer()
}

val PinterestDisableAppsFlyer = patch(
    name = "Disable AppsFlyer tracking",
    description = "Neutralizes the AppsFlyer attribution SDK.",
    use = false,
) {
    installAppsFlyerDisabler()
}

val PinterestDisableEmailConfirmDialog = patch(
    name = "Disable email confirmation dialog",
    description = "Dismisses the confirm-your-email and account recovery modals automatically.",
    use = false,
) {
    installEmailConfirmDialogSuppressor()
}

val PinterestHideComments = patch(
    name = "Hide comments",
    description = "Hides the pin comments section and comment preview.",
    use = false,
) {
    installCommentsHider()
}

val PinterestHideSearchHistory = patch(
    name = "Hide search history",
    description = "Hides recent search history lists and carousels.",
    use = false,
) {
    installSearchHistoryHider()
}

val PinterestDownloadMedia = patch(
    name = "Download images & videos",
    description = "Adds a Download option to the pin menu and closeup action bar to save highest-quality images and videos.",
    use = false,
) {
    installPinterestDownloader()
}

val PinterestPatches = arrayOf(
    PinterestDisableAds,
    PinterestSanitizeLinks,
    PinterestNeutralizeAdId,
    PinterestDisableAppsFlyer,
    PinterestDisableEmailConfirmDialog,
    PinterestHideComments,
    PinterestHideSearchHistory,
    PinterestDownloadMedia,
)

// ---- Disable ads --------------------------------------------------------------------------------

private val pinterest_feedToStringMethods = findMethodListDirect {
    findMethod {
        matcher {
            name = "toString"
            usingStrings(listOf(", _items count:"), StringMatchType.Contains)
        }
    }
}

private val pinterest_pagedResponseToStringMethods = findMethodListDirect {
    findMethod {
        matcher {
            name = "toString"
            usingStrings(listOf("PagedResponse(bookmark="), StringMatchType.Contains)
        }
    }
}

private val pinterest_modelListToStringMethods = findMethodListDirect {
    findMethod {
        matcher {
            name = "toString"
            usingStrings(listOf("ModelListWithBookmark(models="), StringMatchType.Contains)
        }
    }
}

private val AD_VIEW_CLASSES = listOf(
    "com.pinterest.featurelibrary.textads.TextAdView",
    "com.pinterest.activity.pin.view.modules.LegacyPromotedCloseupActionButtonModule",
    "com.pinterest.feature.pin.closeup.view.PromotedPinCloseupFloatingActionBarModule",
    "com.pinterest.feature.board.detail.header.view.lego.BoardSponsoredCuratorView",
)

private fun PatchExecutor.installPinterestAdFilter() {
    val responseClasses = LinkedHashSet<String>()
    for (finder in listOf(
        ::pinterest_feedToStringMethods,
        ::pinterest_pagedResponseToStringMethods,
        ::pinterest_modelListToStringMethods,
    )) {
        runCatching {
            finder.dexMethodList.forEach { responseClasses.add(it.declaredClassName) }
        }
    }

    for (clsName in responseClasses) {
        runCatching {
            val cls = classLoader.loadClass(clsName)
            for (ctor in cls.declaredConstructors) {
                ctor.hookMethod {
                    after { param ->
                        val page = param.thisObject ?: return@after
                        runCatching { PinterestAdDetector.filterRecursive(page, 0, IdentityHashMap()) }
                    }
                }
            }
        }.onFailure {
            PatcherLog.info(it) { "NexFusion: Pinterest response class hook failed: $clsName" }
        }
    }

    runCatching {
        val legacyFeedCls = classLoader.loadClass("com.pinterest.legacy.feeds.Feed")
        for (m in legacyFeedCls.declaredMethods) {
            if (m.returnType == Void.TYPE && m.parameterTypes.size == 1 && m.parameterTypes[0] == List::class.java) {
                m.hookMethod {
                    before { param ->
                        val list = param.args[0] as? List<*> ?: return@before
                        param.args[0] = PinterestAdDetector.filteredCopy(list)
                    }
                }
            }
        }
    }

    for (viewClsName in AD_VIEW_CLASSES) {
        runCatching {
            val cls = classLoader.loadClass(viewClsName)
            for (ctor in cls.declaredConstructors) {
                ctor.hookMethod {
                    after { param ->
                        (param.thisObject as? View)?.visibility = View.GONE
                    }
                }
            }
        }
    }
}

internal object PinterestAdDetector {
    private val BOOLEAN_MARKERS = setOf(
        "is_promoted",
        "is_active_ad",
        "is_cpc_ad",
        "is_third_party_ad",
        "is_downstream_promotion",
        "promoted_is_lead_ad",
    )

    private val STRING_MARKERS = setOf(
        "ad_destination_url",
        "pin_promotion_id",
        "pin_promotion_id_reformatted",
        "promoted_android_deep_link",
    )

    private val OBJECT_MARKERS = setOf("ad_data")

    private val markerCache = ConcurrentHashMap<Class<*>, List<Pair<Field, String>>>()
    private val serializedFieldIndex = ConcurrentHashMap<Class<*>, Map<String, Field>>()
    private val annotationValueCache = ConcurrentHashMap<Class<*>, Method?>()

    fun fieldValueBySerializedName(obj: Any?, name: String): Any? {
        if (obj == null) return null
        if (obj is Map<*, *>) return obj[name]
        val cls = obj.javaClass
        val index = serializedFieldIndex.computeIfAbsent(cls) { c ->
            val map = HashMap<String, Field>()
            var cur: Class<*>? = c
            while (cur != null && cur != Any::class.java) {
                for (f in cur.declaredFields) {
                    val key = serializedFieldName(f) ?: continue
                    f.isAccessible = true
                    map.putIfAbsent(key, f)
                }
                cur = cur.superclass
            }
            map
        }
        val field = index[name] ?: return null
        return runCatching { field.get(obj) }.getOrNull()
    }

    fun filterRecursive(obj: Any?, depth: Int, visited: IdentityHashMap<Any, Boolean>) {
        if (obj == null || depth > 4 || visited.containsKey(obj)) return
        visited[obj] = true
        when (obj) {
            is MutableList<*> -> filterMutableList(obj)
            else -> {
                var cls: Class<*>? = obj.javaClass
                while (cls != null && cls != Any::class.java) {
                    for (f in cls.declaredFields) {
                        if (f.type.isPrimitive || f.type == String::class.java) continue
                        runCatching {
                            f.isAccessible = true
                            val valObj = f.get(obj)
                            if (valObj is MutableList<*>) {
                                filterMutableList(valObj)
                            } else if (valObj != null && valObj.javaClass.name.startsWith("com.pinterest.")) {
                                filterRecursive(valObj, depth + 1, visited)
                            }
                        }
                    }
                    cls = cls.superclass
                }
            }
        }
    }

    fun filteredCopy(list: List<*>): List<Any?> {
        val out = ArrayList<Any?>(list.size)
        for (item in list) {
            if (!isAd(item)) out.add(item)
        }
        return out
    }

    private fun filterMutableList(list: MutableList<*>) {
        val it = list.iterator()
        while (it.hasNext()) {
            val item = it.next()
            if (isAd(item)) {
                runCatching { it.remove() }
            }
        }
    }

    fun isAd(model: Any?): Boolean {
        if (model == null) return false
        if (model is Map<*, *>) {
            for (k in BOOLEAN_MARKERS) if (model[k] == true) return true
            for (k in STRING_MARKERS) {
                val s = model[k] as? String
                if (!s.isNullOrEmpty()) return true
            }
            for (k in OBJECT_MARKERS) if (model[k] != null) return true
            return false
        }
        val markers = markersFor(model.javaClass)
        for ((field, key) in markers) {
            val value = runCatching { field.get(model) }.getOrNull() ?: continue
            when {
                key in BOOLEAN_MARKERS -> if (value == true) return true
                key in STRING_MARKERS -> if (value is String && value.isNotEmpty()) return true
                key in OBJECT_MARKERS -> return true
            }
        }
        return false
    }

    private fun markersFor(cls: Class<*>): List<Pair<Field, String>> {
        markerCache[cls]?.let { return it }
        val result = ArrayList<Pair<Field, String>>()
        var cur: Class<*>? = cls
        while (cur != null && cur != Any::class.java) {
            for (field in cur.declaredFields) {
                val serializedName = serializedFieldName(field) ?: continue
                if (serializedName in BOOLEAN_MARKERS ||
                    serializedName in STRING_MARKERS ||
                    serializedName in OBJECT_MARKERS
                ) {
                    field.isAccessible = true
                    result.add(field to serializedName)
                }
            }
            cur = cur.superclass
        }
        markerCache[cls] = result
        return result
    }

    private fun serializedFieldName(field: Field): String? {
        for (ann in field.annotations) {
            val annType = ann.annotationClass.java
            val valueMethod = annotationValueCache.computeIfAbsent(annType) {
                runCatching { it.getMethod("value") }.getOrNull()
            } ?: continue
            val valObj = runCatching { valueMethod.invoke(ann) }.getOrNull()
            if (valObj is String && valObj.isNotEmpty()) return valObj
        }
        return null
    }
}

// ---- Sanitize shared & copied links -------------------------------------------------------------

private val PINTEREST_TRACKING_PARAMS = setOf(
    "utm_source", "utm_medium", "utm_campaign", "utm_content", "utm_term",
    "utm_id", "utm_creative_format", "utm_marketing_tactic",
    "fbclid", "gclid", "gbraid", "wbraid", "yclid", "ttclid", "twclid",
    "li_fat_id", "mc_cid", "mc_eid", "igshid",
    "amp_client_id", "app_upsell_type", "invite_code", "sfo", "sender",
)

private val PINTEREST_URL_REGEX = Regex("https?://[^\\s]+", RegexOption.IGNORE_CASE)

internal fun sanitizePinterestText(text: String): String {
    return PINTEREST_URL_REGEX.replace(text) { match ->
        val raw = match.value
        val uri = runCatching { java.net.URI(raw) }.getOrNull() ?: return@replace raw
        val host = uri.host?.lowercase() ?: return@replace raw
        if (!host.contains("pinterest.") && host != "pin.it") return@replace raw
        val query = uri.rawQuery ?: return@replace raw
        val kept = query.split("&").filter { param ->
            val key = param.substringBefore("=").lowercase()
            key !in PINTEREST_TRACKING_PARAMS
        }
        if (kept.size == query.split("&").size) return@replace raw
        val newQuery = if (kept.isEmpty()) null else kept.joinToString("&")
        java.net.URI(uri.scheme, uri.authority, uri.path, newQuery, uri.fragment).toString()
    }
}

private fun IHook.installPinterestLinkSanitizer() {
    runCatching {
        val clipboardCls = classLoader.loadClass("android.content.ClipboardManager")
        for (m in clipboardCls.declaredMethods) {
            if (m.name == "setPrimaryClip") {
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val clip = param.args.firstOrNull() as? ClipData ?: return
                        if (clip.itemCount > 0) {
                            val text = clip.getItemAt(0)?.text?.toString() ?: return
                            val sanitized = sanitizePinterestText(text)
                            if (sanitized != text) {
                                param.args[0] = ClipData.newPlainText(clip.description?.label, sanitized)
                            }
                        }
                    }
                })
            }
        }
    }
    runCatching {
        for (m in Intent::class.java.declaredMethods) {
            if (m.name == "putExtra" &&
                m.parameterTypes.getOrNull(0) == String::class.java &&
                (m.parameterTypes.getOrNull(1) == String::class.java ||
                    m.parameterTypes.getOrNull(1) == CharSequence::class.java)
            ) {
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (param.args[0] == Intent.EXTRA_TEXT) {
                            val text = param.args[1]?.toString() ?: return
                            val sanitized = sanitizePinterestText(text)
                            if (sanitized != text) {
                                param.args[1] = sanitized
                            }
                        }
                    }
                })
            }
        }
    }
}

// ---- Neutralize advertising ID ------------------------------------------------------------------

private fun IHook.installAdvertisingIdNeutralizer() {
    runCatching {
        val cls = classLoader.loadClass("com.google.android.gms.ads.identifier.AdvertisingIdClient\$Info")
        cls.declaredMethods.firstOrNull { it.name == "getId" && it.parameterTypes.isEmpty() }?.hookMethod {
            before { param -> param.result = "" }
        }
        cls.declaredMethods.firstOrNull { it.name == "isLimitAdTrackingEnabled" && it.parameterTypes.isEmpty() }?.hookMethod {
            before { param -> param.result = true }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion: Pinterest AdvertisingIdClient\$Info not found" } }
}

// ---- Disable AppsFlyer tracking -----------------------------------------------------------------

private val pinterest_appsFlyerIsStoppedMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { superClass("com.appsflyer.AppsFlyerLib") }
            name = "isStopped"
            returnType = "boolean"
            paramCount = 0
        }
    }
}

private val pinterest_appsFlyerInitMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { superClass("com.appsflyer.AppsFlyerLib") }
            name = "init"
            paramCount = 3
        }
    }
}

private fun PatchExecutor.installAppsFlyerDisabler() {
    runCatching {
        for (dm in ::pinterest_appsFlyerIsStoppedMethods.dexMethodList) {
            dm.hookMethod { before { param -> param.result = true } }
        }
        for (dm in ::pinterest_appsFlyerInitMethods.dexMethodList) {
            dm.hookMethod { before { param -> param.result = param.thisObject } }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion: Pinterest AppsFlyerLib hooks failed" } }
}

// ---- Disable email confirmation dialog ----------------------------------------------------------

private val pinterest_recoveryFragmentViewCreated = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { usingStrings("recovery_v2_back_recovery_password") }
            name = "onViewCreated"
            paramCount = 2
        }
    }
}

private fun PatchExecutor.installEmailConfirmDialogSuppressor() {
    runCatching {
        for (dm in ::pinterest_recoveryFragmentViewCreated.dexMethodList) {
            dm.hookMethod {
                after { param ->
                    val fragment = param.thisObject ?: return@after
                    (param.args.getOrNull(0) as? View)?.visibility = View.GONE
                    runCatching {
                        val dialogCls = classLoader.loadClass("androidx.fragment.app.DialogFragment")
                        if (dialogCls.isInstance(fragment)) {
                            dialogCls.getMethod("dismissAllowingStateLoss").invoke(fragment)
                            return@after
                        }
                    }
                    runCatching {
                        val fragCls = classLoader.loadClass("androidx.fragment.app.Fragment")
                        val mgr = fragCls.getMethod("getParentFragmentManager").invoke(fragment)
                        val mgrCls = classLoader.loadClass("androidx.fragment.app.FragmentManager")
                        val tx = mgrCls.getMethod("beginTransaction").invoke(mgr)
                        val txCls = classLoader.loadClass("androidx.fragment.app.FragmentTransaction")
                        txCls.getMethod("remove", fragCls).invoke(tx, fragment)
                        txCls.getMethod("commitAllowingStateLoss").invoke(tx)
                    }
                }
            }
        }
    }
}

// ---- Hide comments ------------------------------------------------------------------------------

private val pinterest_commentModuleMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { usingStrings("aggregatedComment") }
            name = "shouldShowForPin"
            returnType = "boolean"
        }
    }
}

private val pinterest_commentComposerModuleMethods = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass {
                fields {
                    add { type = "com.pinterest.activity.pin.view.unifiedcomments.CommentComposerView" }
                }
            }
            name = "shouldShowForPin"
            returnType = "boolean"
        }
    }
}

private fun PatchExecutor.installCommentsHider() {
    val hooked = HashSet<String>()
    for (finder in listOf(::pinterest_commentModuleMethods, ::pinterest_commentComposerModuleMethods)) {
        runCatching {
            for (dm in finder.dexMethodList) {
                if (hooked.add("${dm.declaredClassName}.${dm.name}")) {
                    dm.hookMethod { before { param -> param.result = false } }
                }
            }
        }
    }
}

// ---- Hide search history ------------------------------------------------------------------------

private val pinterest_recentSearchesMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings("multimodal_search_recently_viewed_pins")
            returnType = "void"
            paramCount = 1
        }
    }
}

private fun PatchExecutor.installSearchHistoryHider() {
    runCatching {
        for (dm in ::pinterest_recentSearchesMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if (param.args.getOrNull(0) is List<*>) {
                        param.args[0] = emptyList<Any>()
                    }
                }
            }
        }
    }
    runCatching {
        val carouselCls = classLoader.loadClass("com.pinterest.search.SearchTypeaheadRecentSearchesCarouselView")
        for (ctor in carouselCls.declaredConstructors) {
            ctor.hookMethod {
                after { param ->
                    (param.thisObject as? View)?.visibility = View.GONE
                }
            }
        }
    }
}

// ---- Download images & videos -------------------------------------------------------------------

private val pinterest_overflowMenuClasses = findMethodListDirect {
    findMethod {
        matcher {
            declaredClass { usingStrings("overflow_menu_options") }
            name = "<init>"
        }
    }
}

private val pinterest_videoTracksBuilders = findMethodListDirect {
    findMethod {
        matcher {
            paramCount = 8
            paramTypes("java.lang.String", "java.util.Map")
        }
    }
}

private fun PatchExecutor.installPinterestDownloader() {
    // 1. Capture Pin from PinCloseupBaseModule.updatePin(Pin) and bind closeup Download button
    runCatching {
        val moduleCls = classLoader.loadClass("com.pinterest.activity.pin.view.modules.PinCloseupBaseModule")
        for (m in moduleCls.declaredMethods) {
            if (m.name == "updatePin" && m.parameterTypes.size == 1) {
                m.hookMethod {
                    after { param ->
                        val pin = param.args.getOrNull(0) ?: return@after
                        PinterestMediaStore.capturePin(pin)
                        val root = param.thisObject as? View ?: return@after
                        root.post {
                            runCatching { PinterestMediaStore.attachCloseupDownloadButton(root, pin) }
                        }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion: Pinterest PinCloseupBaseModule hook failed" } }

    // 2. Capture video tracks from static VideoTracksBuilder(String, Map, ...)
    runCatching {
        for (dm in ::pinterest_videoTracksBuilders.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    val uid = param.args.getOrNull(0) as? String ?: return@before
                    val tracks = param.args.getOrNull(1) as? Map<*, *> ?: return@before
                    PinterestMediaStore.captureVideoTracks(uid, tracks)
                }
            }
        }
    }

    // 3. Inject "Download" row into Pin Overflow Menu ("...")
    runCatching {
        for (dm in ::pinterest_overflowMenuClasses.dexMethodList) {
            if (dm.paramTypeNames.size < 25) continue
            dm.hookMethod {
                after { param ->
                    val container = param.thisObject as? ViewGroup ?: return@after
                    container.post {
                        runCatching { PinterestMediaStore.injectOverflowMenuOption(container) }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion: Pinterest overflow menu hook failed" } }
}

internal object PinterestMediaStore {
    @Volatile
    private var lastPinId: String? = null

    @Volatile
    private var lastPin: Any? = null

    private val videoUrlByPin = ConcurrentHashMap<String, String>()
    private val imageUrlByPin = ConcurrentHashMap<String, String>()
    private val closeupTag = 0x7e010001
    private val overflowTag = 0x7e010002

    fun capturePin(pin: Any) {
        lastPin = pin
        val id = (PinterestAdDetector.fieldValueBySerializedName(pin, "id") as? String)
            ?: runCatching { pin.javaClass.getMethod("getId").invoke(pin) as? String }.getOrNull()
        if (!id.isNullOrEmpty()) {
            lastPinId = id
        }
        val bestImage = bestImageUrl(pin)
        if (!id.isNullOrEmpty() && bestImage != null) {
            imageUrlByPin[id] = bestImage
        }
        val bestVideo = bestVideoUrlFromPin(pin)
        if (!id.isNullOrEmpty() && bestVideo != null) {
            videoUrlByPin[id] = bestVideo
        }
    }

    fun captureVideoTracks(uid: String, tracks: Map<*, *>) {
        if (uid.isEmpty() || tracks.isEmpty()) return
        val mp4 = pickBestVideoUrl(tracks) ?: return
        videoUrlByPin[uid] = mp4
    }

    fun bestImageUrl(pin: Any?): String? {
        if (pin == null) return null
        val images = (PinterestAdDetector.fieldValueBySerializedName(pin, "images") as? Map<*, *>)
            ?: runCatching { pin.javaClass.getMethod("getImages").invoke(pin) as? Map<*, *> }.getOrNull()
            ?: return null
        (images["orig"]?.let { PinterestAdDetector.fieldValueBySerializedName(it, "url") as? String })
            ?.takeIf { it.startsWith("http") }
            ?.let { return it }

        var bestUrl: String? = null
        var bestWidth = -1.0
        for (entry in images.values) {
            val url = (PinterestAdDetector.fieldValueBySerializedName(entry, "url") as? String)
                ?: runCatching { entry?.javaClass?.getMethod("getUrl")?.invoke(entry) as? String }.getOrNull()
                ?: continue
            if (!url.startsWith("http")) continue
            val width = (PinterestAdDetector.fieldValueBySerializedName(entry, "width") as? Number)?.toDouble() ?: 0.0
            if (width > bestWidth) {
                bestWidth = width
                bestUrl = url
            }
        }
        return bestUrl
    }

    fun bestVideoUrlFromPin(pin: Any?): String? {
        if (pin == null) return null
        val videos = PinterestAdDetector.fieldValueBySerializedName(pin, "videos")
            ?: runCatching { pin.javaClass.getMethod("getVideos").invoke(pin) }.getOrNull()
        if (videos != null) {
            val videoList = PinterestAdDetector.fieldValueBySerializedName(videos, "video_list") as? Map<*, *>
                ?: runCatching { videos.javaClass.getMethod("getVideoList").invoke(videos) as? Map<*, *> }.getOrNull()
                ?: videos as? Map<*, *>
            val found = videoList?.let { pickBestVideoUrl(it) }
            if (found != null) return found
        }
        // Deep scan Pin object graph (covers Story Pins / Idea Pins / R8-renamed video fields)
        return findVideoUrlInObjectGraph(pin)
    }

    private fun findVideoUrlInObjectGraph(root: Any): String? {
        val visited = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<Any, Boolean>())
        var bestMp4: String? = null
        var fallbackStream: String? = null

        fun considerUrl(u: String) {
            if (!u.startsWith("http")) return
            val lower = u.lowercase()
            if (lower.contains(".mp4") || (lower.contains("pinimg.com/videos/") && !lower.contains(".m3u8"))) {
                // Prefer 720p/1080p mp4 over lower res if multiple
                if (bestMp4 == null || lower.contains("1080") || (lower.contains("720") && !bestMp4!!.lowercase().contains("1080"))) {
                    bestMp4 = u
                }
            } else if (fallbackStream == null && (lower.contains(".m3u8") || lower.contains(".mpd"))) {
                fallbackStream = u
            }
        }

        fun scan(obj: Any?, depth: Int) {
            if (obj == null || depth > 5) return
            if (obj is String) {
                considerUrl(obj)
                return
            }
            if (obj is Number || obj is Boolean || obj is Char) return
            if (!visited.add(obj)) return
            when (obj) {
                is Map<*, *> -> {
                    for (v in obj.values) scan(v, depth + 1)
                }
                is Iterable<*> -> {
                    for (v in obj) scan(v, depth + 1)
                }
                else -> {
                    val pkg = obj.javaClass.name
                    if (!pkg.startsWith("com.pinterest") && !pkg.startsWith("java.")) return
                    var cls: Class<*>? = obj.javaClass
                    while (cls != null && cls != Any::class.java) {
                        for (f in cls.declaredFields) {
                            if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                            f.isAccessible = true
                            val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                            if (v is String) {
                                considerUrl(v)
                            } else if (v is Map<*, *> || v is Iterable<*> || v.javaClass.name.startsWith("com.pinterest")) {
                                scan(v, depth + 1)
                            }
                        }
                        cls = cls.superclass
                    }
                }
            }
        }
        scan(root, 0)
        return bestMp4 ?: fallbackStream
    }

    fun pickBestVideoUrl(tracks: Map<*, *>): String? {
        var bestMp4: String? = null
        var bestWidth = -1.0
        var fallbackStream: String? = null
        for (track in tracks.values) {
            val url = (PinterestAdDetector.fieldValueBySerializedName(track, "url") as? String)
                ?: runCatching { track?.javaClass?.getMethod("getUrl")?.invoke(track) as? String }.getOrNull()
                ?: track as? String
                ?: continue
            if (!url.startsWith("http")) continue
            val width = (PinterestAdDetector.fieldValueBySerializedName(track, "width") as? Number)?.toDouble() ?: 0.0
            if (url.contains(".mp4", ignoreCase = true) || (url.contains("pinimg.com/videos/", ignoreCase = true) && !url.contains(".m3u8", ignoreCase = true))) {
                if (width > bestWidth || (bestMp4 == null)) {
                    bestWidth = width
                    bestMp4 = url
                }
            } else if (fallbackStream == null && (url.contains(".m3u8", ignoreCase = true) || url.contains(".mpd", ignoreCase = true))) {
                fallbackStream = url
            }
        }
        return bestMp4 ?: fallbackStream
    }

    fun resolveDownloadForCurrentPin(): Pair<String, Boolean>? {
        val pin = lastPin
        val id = lastPinId
        val videoUrl = bestVideoUrlFromPin(pin) ?: id?.let { videoUrlByPin[it] }
        if (videoUrl != null) return videoUrl to true
        val imageUrl = bestImageUrl(pin) ?: id?.let { imageUrlByPin[it] }
        if (imageUrl != null) return imageUrl to false
        return null
    }

    fun attachCloseupDownloadButton(root: View, pin: Any) {
        val res = root.resources
        val saveId = res.getIdentifier("save_pinit_bt", "id", "com.pinterest")
        val saveView = if (saveId != 0) root.findViewById<View>(saveId) else null
        val bar = findActionBar(root, saveView) ?: return
        if (isUnsafeContainer(bar)) return

        val existing = bar.getTag(closeupTag) as? TextView
        val button = existing ?: TextView(bar.context).apply {
            text = "Download"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            val padH = dp(bar.context, 14)
            val padV = dp(bar.context, 10)
            setPadding(padH, padV, padH, padV)
            isFocusable = true
            isClickable = true
            val iconId = res.getIdentifier("ic_vr_download_gestalt", "drawable", "com.pinterest")
            if (iconId != 0) {
                runCatching {
                    val d = bar.context.getDrawable(iconId)?.mutate()
                    if (d != null) {
                        val size = dp(bar.context, 18)
                        d.setBounds(0, 0, size, size)
                        setCompoundDrawables(d, null, null, null)
                        compoundDrawablePadding = dp(bar.context, 6)
                    }
                }
            }
            bar.setTag(closeupTag, this)
            bar.addView(this)
        }

        val tint = resolveTint(bar)
        if (tint != null) {
            button.setTextColor(tint)
            button.compoundDrawables.firstOrNull()?.setTintList(tint)
        }
        val media = resolveDownloadForPin(pin)
        if (media == null) {
            button.visibility = View.GONE
        } else {
            button.visibility = View.VISIBLE
            button.setOnClickListener { v ->
                enqueueDownload(v.context, media.first, media.second, PinterestAdDetector.fieldValueBySerializedName(pin, "id") as? String)
            }
        }
    }

    fun injectOverflowMenuOption(container: ViewGroup) {
        if (isUnsafeContainer(container)) return
        if (container.getTag(overflowTag) != null) return
        val media = resolveDownloadForCurrentPin() ?: return
        container.setTag(overflowTag, true)

        val ctx = container.context
        val row = TextView(ctx).apply {
            text = if (media.second) "Download video" else "Download image"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL
            val padH = dp(ctx, 20)
            val padV = dp(ctx, 14)
            setPadding(padH, padV, padH, padV)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            resolveTextColor(container)?.let { setTextColor(it) }
            setOnClickListener {
                enqueueDownload(ctx, media.first, media.second, lastPinId)
            }
        }
        container.addView(row)
    }

    private fun resolveDownloadForPin(pin: Any): Pair<String, Boolean>? {
        val videoUrl = bestVideoUrlFromPin(pin)
            ?: (PinterestAdDetector.fieldValueBySerializedName(pin, "id") as? String)?.let { videoUrlByPin[it] }
        if (videoUrl != null) return videoUrl to true
        val imageUrl = bestImageUrl(pin)
        if (imageUrl != null) return imageUrl to false
        return null
    }

    private fun enqueueDownload(context: Context, url: String, isVideo: Boolean, pinId: String?) {
        runCatching {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
                ?: error("DownloadManager unavailable")
            val ext = when {
                isVideo && url.contains(".m3u8", ignoreCase = true) -> "m3u8"
                isVideo -> "mp4"
                url.contains(".png", ignoreCase = true) -> "png"
                url.contains(".webp", ignoreCase = true) -> "webp"
                url.contains(".gif", ignoreCase = true) -> "gif"
                else -> "jpg"
            }
            val name = "pinterest_${pinId ?: System.currentTimeMillis()}.$ext"
            val dir = if (isVideo) Environment.DIRECTORY_DOWNLOADS else Environment.DIRECTORY_PICTURES
            val req = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(dir, "Pinterest/$name")
            dm.enqueue(req)
            Toast.makeText(context, "Downloading $name", Toast.LENGTH_SHORT).show()
        }.onFailure { err ->
            Toast.makeText(context, "Download failed: ${err.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun isUnsafeContainer(view: View): Boolean {
        if (view is android.widget.AdapterView<*>) return true
        var cls: Class<*>? = view.javaClass
        while (cls != null && cls != ViewGroup::class.java && cls != Any::class.java) {
            val name = cls.name
            if (name.contains("RecyclerView") || name.contains("ViewPager")) return true
            cls = cls.superclass
        }
        return false
    }

    private fun findActionBar(root: View, saveView: View?): ViewGroup? {
        val res = root.resources
        val actionNames = listOf(
            "action_module_overflow_icon",
            "action_module_share_icon",
            "action_module_share_icon_sab",
            "overflow_button",
        )
        for (name in actionNames) {
            val id = res.getIdentifier(name, "id", "com.pinterest")
            if (id != 0) {
                val target = root.findViewById<View>(id)
                val parent = target?.parent as? ViewGroup
                if (parent != null && !isUnsafeContainer(parent)) {
                    return parent
                }
            }
        }
        var cur: View? = saveView ?: root
        for (i in 0 until 7) {
            val parent = cur?.parent as? ViewGroup ?: break
            if (isUnsafeContainer(parent)) break
            for (name in actionNames) {
                val id = parent.resources.getIdentifier(name, "id", "com.pinterest")
                if (id != 0 && parent.findViewById<View>(id) != null) return parent
            }
            cur = parent
        }
        val fallbackParent = saveView?.parent as? ViewGroup
        return fallbackParent?.takeIf { !isUnsafeContainer(it) }
    }

    private fun resolveTint(bar: ViewGroup): ColorStateList? {
        val ta = bar.context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary))
        return try {
            ta.getColorStateList(0)
        } finally {
            ta.recycle()
        }
    }

    private fun resolveTextColor(group: ViewGroup): ColorStateList? {
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i)
            if (child is TextView) return child.textColors
            if (child is ViewGroup) {
                resolveTextColor(child)?.let { return it }
            }
        }
        return null
    }

    private fun dp(context: Context, value: Int): Int =
        Math.round(value * context.resources.displayMetrics.density)
}
