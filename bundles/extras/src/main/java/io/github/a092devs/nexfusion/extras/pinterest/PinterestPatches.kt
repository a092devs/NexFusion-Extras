package io.github.a092devs.nexfusion.extras.pinterest

import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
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
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.util.IdentityHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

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

        fun isDirectMp4Url(lower: String): Boolean {
            if (lower.contains(".mp4")) return true
            if (!lower.contains("pinimg.com/videos/")) return false
            return !lower.contains(".m3u8") &&
                !lower.contains(".mpd") &&
                !lower.contains(".jpg") &&
                !lower.contains(".jpeg") &&
                !lower.contains(".png") &&
                !lower.contains(".webp") &&
                !lower.contains(".gif")
        }

        fun considerUrl(u: String) {
            if (!u.startsWith("http")) return
            val lower = u.lowercase()
            if (isDirectMp4Url(lower)) {
                // Prefer 720p/1080p mp4 over lower res if multiple
                if (bestMp4 == null || lower.contains("1080") || (lower.contains("720") && !bestMp4!!.lowercase().contains("1080"))) {
                    bestMp4 = u
                }
            } else if (lower.contains(".m3u8") && (fallbackStream == null || !fallbackStream!!.lowercase().contains(".m3u8"))) {
                fallbackStream = u
            } else if (fallbackStream == null && lower.contains(".mpd")) {
                fallbackStream = u
            }
        }

        fun isSkippableClass(name: String): Boolean {
            return name.startsWith("android.") ||
                name.startsWith("androidx.") ||
                name.startsWith("dalvik.") ||
                name.startsWith("java.lang.Class") ||
                name.startsWith("java.lang.Thread") ||
                name.startsWith("java.lang.reflect.") ||
                name.startsWith("kotlin.reflect.") ||
                name.startsWith("com.google.") ||
                name.startsWith("okhttp3.") ||
                name.startsWith("retrofit2.") ||
                name.startsWith("io.reactivex.") ||
                name.startsWith("com.facebook.") ||
                name.startsWith("org.apache.") ||
                name.startsWith("javax.") ||
                name.startsWith("sun.")
        }

        fun scan(obj: Any?, depth: Int) {
            if (obj == null || depth > 7 || visited.size >= 500) return
            if (obj is String) {
                considerUrl(obj)
                return
            }
            if (obj is Number || obj is Boolean || obj is Char || obj is Enum<*>) return
            if (!visited.add(obj)) return
            when (obj) {
                is Map<*, *> -> {
                    for (v in obj.values) scan(v, depth + 1)
                }
                is Iterable<*> -> {
                    for (v in obj) scan(v, depth + 1)
                }
                is Array<*> -> {
                    for (v in obj) scan(v, depth + 1)
                }
                else -> {
                    val pkg = obj.javaClass.name
                    if (isSkippableClass(pkg)) return
                    var cls: Class<*>? = obj.javaClass
                    while (cls != null && cls != Any::class.java) {
                        for (f in cls.declaredFields) {
                            if (java.lang.reflect.Modifier.isStatic(f.modifiers)) continue
                            if (f.type.isPrimitive) continue
                            f.isAccessible = true
                            val v = runCatching { f.get(obj) }.getOrNull() ?: continue
                            if (v is String) {
                                considerUrl(v)
                            } else if (v !is Number && v !is Boolean && v !is Char && !isSkippableClass(v.javaClass.name)) {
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

    private fun extractTrackUrl(track: Any?): String? {
        if (track == null) return null
        (PinterestAdDetector.fieldValueBySerializedName(track, "url") as? String)
            ?.takeIf { it.startsWith("http") }
            ?.let { return it }
        runCatching { track.javaClass.getMethod("getUrl").invoke(track) as? String }
            .getOrNull()
            ?.takeIf { it.startsWith("http") }
            ?.let { return it }
        if (track is String && track.startsWith("http")) return track
        var cls: Class<*>? = track.javaClass
        while (cls != null && cls != Any::class.java) {
            for (f in cls.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(f.modifiers) || f.type != String::class.java) continue
                f.isAccessible = true
                val s = runCatching { f.get(track) as? String }.getOrNull() ?: continue
                if (s.startsWith("http")) return s
            }
            cls = cls.superclass
        }
        return null
    }

    fun pickBestVideoUrl(tracks: Map<*, *>): String? {
        var bestMp4: String? = null
        var bestWidth = -1.0
        var fallbackStream: String? = null
        for (track in tracks.values) {
            val url = extractTrackUrl(track) ?: continue
            val lower = url.lowercase()
            val width = (PinterestAdDetector.fieldValueBySerializedName(track, "width") as? Number)?.toDouble() ?: 0.0
            val isMp4 = lower.contains(".mp4") || (
                lower.contains("pinimg.com/videos/") &&
                    !lower.contains(".m3u8") &&
                    !lower.contains(".mpd") &&
                    !lower.contains(".jpg") &&
                    !lower.contains(".jpeg") &&
                    !lower.contains(".png") &&
                    !lower.contains(".webp")
                )
            if (isMp4) {
                if (width > bestWidth || bestMp4 == null) {
                    bestWidth = width
                    bestMp4 = url
                }
            } else if (lower.contains(".m3u8") && (fallbackStream == null || !fallbackStream!!.lowercase().contains(".m3u8"))) {
                fallbackStream = url
            } else if (fallbackStream == null && lower.contains(".mpd")) {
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

    private val downloadExecutor by lazy { Executors.newSingleThreadExecutor() }
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private fun showToast(context: Context, message: String) {
        val appCtx = context.applicationContext ?: context
        mainHandler.post {
            Toast.makeText(appCtx, message, Toast.LENGTH_SHORT).show()
        }
    }

    private fun openConnectionFollowingRedirects(rawUrl: String): HttpURLConnection {
        var currentUrl = rawUrl
        for (hop in 0 until 6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36")
                setRequestProperty("Referer", "https://www.pinterest.com/")
                setRequestProperty("Accept", "*/*")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                conn.disconnect()
                if (loc.isNullOrBlank()) error("HTTP $code redirect without Location")
                currentUrl = URI(currentUrl).resolve(loc).toString()
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                error("HTTP $code")
            }
            return conn
        }
        error("Too many redirects")
    }

    private fun downloadBytes(rawUrl: String): ByteArray {
        val conn = openConnectionFollowingRedirects(rawUrl)
        return try {
            conn.inputStream.use { it.readBytes() }
        } finally {
            conn.disconnect()
        }
    }

    private fun resolveHlsSegments(playlistUrl: String): Pair<Boolean, List<String>> {
        var currentUrl = playlistUrl
        var text = String(downloadBytes(currentUrl), Charsets.UTF_8)
        if (text.contains("#EXT-X-STREAM-INF")) {
            var bestBandwidth = -1L
            var bestVariant: String? = null
            var pendingBandwidth = 0L
            for (rawLine in text.lineSequence()) {
                val line = rawLine.trim()
                if (line.startsWith("#EXT-X-STREAM-INF")) {
                    val bwMatch = Regex("BANDWIDTH=(\\d+)").find(line)
                    pendingBandwidth = bwMatch?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                } else if (line.isNotEmpty() && !line.startsWith("#")) {
                    if (bestVariant == null || pendingBandwidth >= bestBandwidth) {
                        bestBandwidth = pendingBandwidth
                        bestVariant = URI(currentUrl).resolve(line).toString()
                    }
                }
            }
            if (bestVariant != null) {
                currentUrl = bestVariant
                text = String(downloadBytes(currentUrl), Charsets.UTF_8)
            }
        }

        val segments = ArrayList<String>()
        var isFmp4 = false
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.startsWith("#EXT-X-MAP:")) {
                val uriMatch = Regex("URI=\"([^\"]+)\"").find(line)
                val mapUri = uriMatch?.groupValues?.getOrNull(1)
                if (!mapUri.isNullOrBlank()) {
                    isFmp4 = true
                    segments.add(URI(currentUrl).resolve(mapUri).toString())
                }
            } else if (line.isNotEmpty() && !line.startsWith("#")) {
                segments.add(URI(currentUrl).resolve(line).toString())
            }
        }
        return isFmp4 to segments
    }

    private fun copyStream(input: InputStream, output: OutputStream): Long {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
            total += read
        }
        return total
    }

    private fun saveStreamToPublicStorage(
        context: Context,
        fileName: String,
        mimeType: String,
        baseDir: String,
        writer: (OutputStream) -> Long,
    ): Long {
        val appCtx = context.applicationContext ?: context
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val resolver = appCtx.contentResolver
            val collection = if (baseDir == Environment.DIRECTORY_PICTURES) {
                MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            } else {
                MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, "$baseDir/Pinterest")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val itemUri = resolver.insert(collection, values)
                ?: error("MediaStore insert failed")
            var bytes = 0L
            try {
                resolver.openOutputStream(itemUri)?.use { out ->
                    bytes = writer(out)
                    out.flush()
                } ?: error("Failed to open output stream")
                if (bytes <= 0L) error("Downloaded 0 bytes")
                val done = ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }
                resolver.update(itemUri, done, null, null)
                return bytes
            } catch (t: Throwable) {
                runCatching { resolver.delete(itemUri, null, null) }
                throw t
            }
        } else {
            val dir = File(Environment.getExternalStoragePublicDirectory(baseDir), "Pinterest")
            if (!dir.exists() && !dir.mkdirs()) error("Failed to create ${dir.absolutePath}")
            val outFile = File(dir, fileName)
            var bytes = 0L
            try {
                FileOutputStream(outFile).use { out ->
                    bytes = writer(out)
                    out.flush()
                }
                if (bytes <= 0L) error("Downloaded 0 bytes")
                MediaScannerConnection.scanFile(appCtx, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
                return bytes
            } catch (t: Throwable) {
                runCatching { outFile.delete() }
                throw t
            }
        }
    }

    private fun enqueueDownload(context: Context, url: String, isVideo: Boolean, pinId: String?) {
        val appCtx = context.applicationContext ?: context
        val safeId = pinId ?: System.currentTimeMillis().toString()
        showToast(appCtx, "Downloading Pinterest media...")
        downloadExecutor.execute {
            runCatching {
                val isHls = isVideo && url.contains(".m3u8", ignoreCase = true)
                val (ext, mime, hlsSegments) = if (isHls) {
                    val (isFmp4, segments) = resolveHlsSegments(url)
                    if (segments.isEmpty()) error("Empty HLS playlist")
                    if (isFmp4) {
                        Triple("mp4", "video/mp4", segments)
                    } else {
                        Triple("ts", "video/mp2t", segments)
                    }
                } else {
                    val e = when {
                        isVideo -> "mp4"
                        url.contains(".png", ignoreCase = true) -> "png"
                        url.contains(".webp", ignoreCase = true) -> "webp"
                        url.contains(".gif", ignoreCase = true) -> "gif"
                        else -> "jpg"
                    }
                    val m = when (e) {
                        "mp4" -> "video/mp4"
                        "png" -> "image/png"
                        "webp" -> "image/webp"
                        "gif" -> "image/gif"
                        else -> "image/jpeg"
                    }
                    Triple(e, m, emptyList())
                }
                val stamp = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US).format(java.util.Date())
                val cleanId = pinId?.replace(Regex("[^A-Za-z0-9_-]"), "")?.take(16).orEmpty()
                val name = if (cleanId.isNotEmpty()) "Pinterest_${cleanId}_$stamp.$ext" else "Pinterest_$stamp.$ext"
                val dir = if (isVideo) Environment.DIRECTORY_DOWNLOADS else Environment.DIRECTORY_PICTURES
                val written = saveStreamToPublicStorage(appCtx, name, mime, dir) { out ->
                    if (hlsSegments.isNotEmpty()) {
                        var total = 0L
                        for (segUrl in hlsSegments) {
                            val segBytes = downloadBytes(segUrl)
                            out.write(segBytes)
                            total += segBytes.size
                        }
                        total
                    } else {
                        val conn = openConnectionFollowingRedirects(url)
                        try {
                            conn.inputStream.use { input -> copyStream(input, out) }
                        } finally {
                            conn.disconnect()
                        }
                    }
                }
                showToast(appCtx, "Saved $name (${written / 1024} KB)")
            }.onFailure { err ->
                PatcherLog.info(err) { "NexFusion: Pinterest download failed for $url" }
                showToast(appCtx, "Download failed: ${err.message}")
            }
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
