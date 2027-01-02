package io.github.a092devs.nexfusion.extras.instagram.download

import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

// Ported from crimera/piko (GPL-3.0) via this repository's Piko bundle (see NOTICE).

/**
 * Reads the media URLs of an Instagram `Media`.
 *
 * Instagram 447 keeps many posts in a native live tree instead of the fields of `Media`, so the values are read with
 * the getters of `Media` ([imageInfoGetter], [videoVersionsGetter], [carouselGetter]), which read either. Like
 * Piko, the video is the first video version. The image is the largest `ExtendedImageUrl` of the `ImageInfo`.
 * Fields are only read when a getter returns nothing.
 */
internal class MediaExtractor(
    private val mediaClass: Class<*>?,
    private val imageInfoClass: Class<*>,
    private val imageUrlClass: Class<*>,
    private val videoVersionClass: Class<*>,
    private val imageInfoGetter: Method?,
    private val videoVersionsGetter: Method?,
    private val carouselGetter: Method?,
    private val videoWidthGetter: Method?,
    private val videoHeightGetter: Method?,
    private val dashManifestGetter: Method? = null,
    private val liveTreeListGetter: Method? = null,
    private val liveTreeClassGetter: Method? = null,
    private val liveTreeStringGetter: Method? = null,
    private val liveTreeNodeGetter: Method? = null,
    private val log: (String) -> Unit,
) {
    constructor(
        classLoader: ClassLoader,
        mediaClass: Class<*>?,
        imageInfoGetter: Method?,
        videoVersionsGetter: Method?,
        carouselGetter: Method?,
        videoWidthGetter: Method?,
        videoHeightGetter: Method?,
        dashManifestGetter: Method? = null,
        liveTreeListGetter: Method? = null,
        liveTreeClassGetter: Method? = null,
        liveTreeStringGetter: Method? = null,
        liveTreeNodeGetter: Method? = null,
        log: (String) -> Unit,
    ) : this(
        mediaClass,
        classLoader.loadClass("com.instagram.model.mediasize.ImageInfo"),
        classLoader.loadClass("com.instagram.model.mediasize.ExtendedImageUrl"),
        classLoader.loadClass("com.instagram.api.schemas.VideoVersionIntf"),
        imageInfoGetter?.apply { isAccessible = true },
        videoVersionsGetter?.apply { isAccessible = true },
        carouselGetter?.apply { isAccessible = true },
        videoWidthGetter?.apply { isAccessible = true },
        videoHeightGetter?.apply { isAccessible = true },
        dashManifestGetter?.apply { isAccessible = true },
        liveTreeListGetter?.apply { isAccessible = true },
        liveTreeClassGetter?.apply { isAccessible = true },
        liveTreeStringGetter?.apply { isAccessible = true },
        liveTreeNodeGetter?.apply { isAccessible = true },
        log,
    )

    /**
     * A size of a photo or video, Piko's image and video variants.
     */
    class Variant(val url: String, val width: Int, val height: Int) {
        val label get() = if (width > 0 && height > 0) "${width}x$height" else "Unknown size"
    }

    /**
     * A photo or video, [imageUrl] is the photo or the cover image of the video.
     */
    class Item(
        val url: String,
        val isVideo: Boolean,
        val imageUrl: String?,
        val imageVariants: List<Variant> = emptyList(),
        val videoVariants: List<Variant> = emptyList(),
        val audioUrl: String? = null,
    )

    /**
     * The items of [media], one for each item of a carousel.
     */
    fun items(media: Any): List<Item> {
        val children = (get(carouselGetter, media) as? List<*>)
            ?: (getByHash(liveTreeListGetter, media, CAROUSEL_MEDIA_HASH) as? List<*>)
            ?: lists(mediaData(media)).firstOrNull { list -> list.firstOrNull()?.let { mediaClass?.isInstance(it) == true } == true }
        if (!children.isNullOrEmpty()) {
            log("carousel of ${children.size} items")
            return children.mapNotNull { child -> child?.let(::item) }
        }
        return listOfNotNull(item(media))
    }

    private fun item(media: Any): Item? {
        val versions = (get(videoVersionsGetter, media) as? List<*>)
            ?: (getByHash(liveTreeListGetter, media, VIDEO_VERSIONS_HASH) as? List<*>)
            ?: lists(mediaData(media)).firstOrNull { list ->
                list.firstOrNull()?.let(videoVersionClass::isInstance) == true
            }
        val videoVariants = versions.orEmpty().mapNotNull { version ->
            version ?: return@mapNotNull null
            val url = invoke(version, "getUrl") as? String ?: return@mapNotNull null
            Variant(url, get(videoWidthGetter, version) as? Int ?: 0, get(videoHeightGetter, version) as? Int ?: 0)
        }.distinctBy { it.url }.sortedByDescending { it.width.toLong() * it.height }

        val imageInfo = get(imageInfoGetter, media)
            ?: getByHashClass(liveTreeClassGetter, media, IMAGE_VERSIONS2_HASH, imageInfoClass)
            ?: mediaData(media).let { data ->
                fields(data.javaClass).firstOrNull { imageInfoClass.isAssignableFrom(it.type) }?.get(data)
            }
        val imageVariants = imageInfo?.let(::imageVariants).orEmpty().ifEmpty {
            val data = mediaData(media)
            (fields(media.javaClass) + fields(data.javaClass))
                .filter { imageUrlClass.isAssignableFrom(it.type) }
                .mapNotNull { f ->
                    val candidate = f.get(if (f.declaringClass.isInstance(media)) media else data) ?: return@mapNotNull null
                    val url = invoke(candidate, "getUrl") as? String ?: return@mapNotNull null
                    Variant(url, invoke(candidate, "getWidth") as? Int ?: 0, invoke(candidate, "getHeight") as? Int ?: 0)
                }
                .distinctBy { it.url }
                .sortedByDescending { it.width.toLong() * it.height }
        }.ifEmpty {
            val imgNode = getByHash(liveTreeNodeGetter, media, IMAGE_VERSIONS2_HASH)
            val candidates = (imgNode?.let { getByHash(liveTreeListGetter, it, CANDIDATES_HASH) as? List<*> }).orEmpty()
            candidates.mapNotNull { candidate ->
                candidate ?: return@mapNotNull null
                val url = (runCatching { invoke(candidate, "getUrl") as? String }.getOrNull())
                    ?: (getByHash(liveTreeStringGetter, candidate, URL_HASH) as? String)
                    ?: return@mapNotNull null
                val w = runCatching { invoke(candidate, "getWidth") as? Int }.getOrNull() ?: 0
                val h = runCatching { invoke(candidate, "getHeight") as? Int }.getOrNull() ?: 0
                Variant(url, w, h)
            }.distinctBy { it.url }.sortedByDescending { it.width.toLong() * it.height }
        }
        val manifest = (get(dashManifestGetter, media) as? String)
            ?: (getByHash(liveTreeStringGetter, media, VIDEO_DASH_MANIFEST_HASH) as? String)
        val audioUrl = DashManifest.bestAudioUrl(manifest)
        val video = videoVariants.firstOrNull()?.url
        val image = imageVariants.firstOrNull()?.url
        if (video != null) return Item(video, isVideo = true, imageUrl = image, imageVariants, videoVariants, audioUrl = audioUrl)
        if (image == null) log("no video or image in ${media.javaClass.name} (versions ${versions?.size}, imageInfo $imageInfo)")
        return image?.let { Item(it, isVideo = false, imageUrl = it, imageVariants, audioUrl = audioUrl) }
    }

    /**
     * The sizes of the image, the largest first.
     */
    private fun imageVariants(imageInfo: Any): List<Variant> =
        imageInfoClass.methods
            .filter { it.parameterCount == 0 && List::class.java.isAssignableFrom(it.returnType) }
            .flatMap { method -> runCatching { method.invoke(imageInfo) as? List<*> }.getOrNull().orEmpty() }
            .filter { imageUrlClass.isInstance(it) }
            .mapNotNull { candidate ->
                val url = invoke(candidate!!, "getUrl") as? String ?: return@mapNotNull null
                Variant(url, invoke(candidate, "getWidth") as? Int ?: 0, invoke(candidate, "getHeight") as? Int ?: 0)
            }
            .distinctBy { it.url }
            .sortedByDescending { it.width.toLong() * it.height }

    private fun get(getter: Method?, owner: Any): Any? = getter?.let {
        runCatching { it.invoke(owner) }.onFailure { e -> log("${it.name} failed: $e") }.getOrNull()
    }

    private fun unwrapLiveTreeTarget(getter: Method, owner: Any): Any? {
        if (getter.declaringClass.isInstance(owner)) return owner
        var c: Class<*>? = owner.javaClass
        while (c != null && c != Any::class.java) {
            for (f in fields(c)) {
                if (getter.declaringClass.isAssignableFrom(f.type)) {
                    f.get(owner)?.let { return it }
                }
            }
            c = c.superclass
        }
        return null
    }

    private fun getByHash(getter: Method?, owner: Any, hash: Int): Any? = getter?.let {
        val target = unwrapLiveTreeTarget(it, owner) ?: return null
        runCatching { it.invoke(target, hash) }.getOrNull()
    }

    private fun getByHashClass(getter: Method?, owner: Any, hash: Int, clazz: Class<*>): Any? = getter?.let {
        val target = unwrapLiveTreeTarget(it, owner) ?: return null
        runCatching { it.invoke(target, hash, clazz) }.getOrNull()
    }

    private companion object {
        val CAROUSEL_MEDIA_HASH = "carousel_media".hashCode()
        val VIDEO_VERSIONS_HASH = "video_versions".hashCode()
        val IMAGE_VERSIONS2_HASH = "image_versions2".hashCode()
        val VIDEO_DASH_MANIFEST_HASH = "video_dash_manifest".hashCode()
        val CANDIDATES_HASH = "candidates".hashCode()
        val URL_HASH = "url".hashCode()
    }

    /**
     * The media data of [media], the field of `Media` whose type holds an `ImageInfo`, or [media] itself.
     */
    private fun mediaData(media: Any): Any {
        val field = mediaDataFields.getOrPut(media.javaClass) {
            listOfNotNull(
                fields(media.javaClass).firstOrNull { field ->
                    fields(field.type).any { imageInfoClass.isAssignableFrom(it.type) }
                }
            )
        }.firstOrNull()
        return field?.get(media) ?: media
    }

    private fun lists(owner: Any): List<List<*>> =
        fields(owner.javaClass).filter { List::class.java.isAssignableFrom(it.type) }
            .mapNotNull { it.get(owner) as? List<*> }
            .filter { it.isNotEmpty() }

    private val mediaDataFields = ConcurrentHashMap<Class<*>, List<Field>>()
    private val instanceFields = ConcurrentHashMap<Class<*>, List<Field>>()
    private val methods = ConcurrentHashMap<Pair<Class<*>, String>, Method>()

    private fun fields(clazz: Class<*>): List<Field> = instanceFields.getOrPut(clazz) {
        clazz.declaredFields.filter { !Modifier.isStatic(it.modifiers) }.onEach { it.isAccessible = true }
    }

    private fun invoke(owner: Any, name: String): Any? =
        methods.getOrPut(owner.javaClass to name) { owner.javaClass.getMethod(name) }.invoke(owner)
}
