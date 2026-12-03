package io.github.a092devs.nexfusion.extras.discord

import android.content.Context
import io.github.a092devs.nexfusion.PatcherLog
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object DiscordConstants {
    const val TARGET_PACKAGE = "com.discord"
    const val FILES_DIR = "pyoncord"
    const val CACHE_DIR = "revenge"
    const val MAIN_SCRIPT_FILE = "bundle.js"
    const val PRELOADS_DIR = "preloads"
    const val LOADER_NAME = "NexFusionRevenge"
    const val LOADER_VERSION = "1.0.0"
    const val DEFAULT_BUNDLE_URL =
        "https://github.com/revenge-mod/revenge-bundle/releases/latest/download/revenge.min.js"
}

/**
 * Downloads and caches the Revenge JS bundle (with ETag and custom `loader.json` URL support),
 * and builds the `__PYON_LOADER__` global object.
 */
internal object DiscordRevengeUpdater {
    private const val ETAG_PATH = "etag.txt"
    private const val CONFIG_PATH = "loader.json"

    private val executor = Executors.newSingleThreadExecutor()
    private val payloadExtras = JSONObject()

    @Volatile
    private var downloadLatch = CountDownLatch(1)

    @Volatile
    private lateinit var bundleFile: File

    @Volatile
    private lateinit var preloadsDir: File

    fun contributePayload(key: String, value: Any?) {
        synchronized(payloadExtras) {
            payloadExtras.put(key, value ?: JSONObject.NULL)
        }
    }

    fun startAsyncDownload(context: Context) {
        val filesRoot = File(context.filesDir, DiscordConstants.FILES_DIR).apply { mkdirs() }
        val cacheRoot = File(context.cacheDir, DiscordConstants.CACHE_DIR).apply { mkdirs() }
        preloadsDir = File(filesRoot, DiscordConstants.PRELOADS_DIR).apply { mkdirs() }
        bundleFile = File(cacheRoot, DiscordConstants.MAIN_SCRIPT_FILE)
        val etagFile = File(cacheRoot, ETAG_PATH)
        val configFile = File(filesRoot, CONFIG_PATH)

        executor.execute {
            try {
                val bundleUrl = readCustomBundleUrl(configFile) ?: DiscordConstants.DEFAULT_BUNDLE_URL
                val etag = if (bundleFile.exists() && etagFile.exists()) etagFile.readText().trim().takeIf { it.isNotEmpty() } else null

                val conn = (URL(bundleUrl).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 8000
                    readTimeout = 8000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "${DiscordConstants.LOADER_NAME}/${DiscordConstants.LOADER_VERSION}")
                    if (etag != null) setRequestProperty("If-None-Match", etag)
                }

                val code = conn.responseCode
                if (code == HttpURLConnection.HTTP_OK) {
                    val bytes = conn.inputStream.use { it.readBytes() }
                    val tmp = File(cacheRoot, "${DiscordConstants.MAIN_SCRIPT_FILE}.tmp")
                    tmp.writeBytes(bytes)
                    if (bundleFile.exists()) bundleFile.delete()
                    tmp.renameTo(bundleFile)
                    conn.getHeaderField("ETag")?.let { etagFile.writeText(it) }
                    PatcherLog.info { "Discord Revenge: downloaded bundle (${bytes.size} bytes)" }
                } else if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
                    PatcherLog.info { "Discord Revenge: cached bundle is up-to-date (304)" }
                } else {
                    PatcherLog.info { "Discord Revenge: bundle fetch HTTP $code" }
                }
            } catch (t: Throwable) {
                PatcherLog.info(t) { "Discord Revenge: bundle update failed, using cached bundle if present" }
            } finally {
                downloadLatch.countDown()
            }
        }
    }

    fun awaitBundleAndGetPaths(): Pair<List<File>, File?> {
        val hasCachedBundle = ::bundleFile.isInitialized && bundleFile.exists() && bundleFile.length() > 0L
        if (!hasCachedBundle) {
            // Only block startup on first launch when no cached bundle exists yet;
            // subsequent launches load the cached bundle immediately while ETag updates in the background.
            runCatching { downloadLatch.await(6L, TimeUnit.SECONDS) }
        }

        val preloads = if (::preloadsDir.isInitialized && preloadsDir.exists()) {
            preloadsDir.walk().filter { it.isFile }.sortedBy { it.name }.toList()
        } else emptyList()

        val main = if (::bundleFile.isInitialized && bundleFile.exists() && bundleFile.length() > 0L) bundleFile else null
        return preloads to main
    }

    fun writePayloadPreload(): File? {
        if (!::preloadsDir.isInitialized) return null
        val json = synchronized(payloadExtras) {
            JSONObject(payloadExtras.toString()).apply {
                put("loaderName", DiscordConstants.LOADER_NAME)
                put("loaderVersion", DiscordConstants.LOADER_VERSION)
            }
        }
        val file = File(preloadsDir, "rv_globals___PYON_LOADER__.js")
        file.writeText("this[\"__PYON_LOADER__\"]=$json")
        return file
    }

    private fun readCustomBundleUrl(configFile: File): String? {
        if (!configFile.exists()) return null
        return runCatching {
            val obj = JSONObject(configFile.readText())
            val custom = obj.optJSONObject("customLoadUrl") ?: return null
            if (custom.optBoolean("enabled", false)) {
                custom.optString("url").takeIf { it.isNotBlank() }
            } else null
        }.getOrNull()
    }
}
