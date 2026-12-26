// Integrates Valenced/valenced (GPL-3.0).
// https://github.com/Valenced/valenced
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.discord

import android.content.Context
import io.github.a092devs.nexfusion.PatcherLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

internal object DiscordConstants {
    const val TARGET_PACKAGE = "com.discord"
    const val FILES_DIR = "valenced"
    const val CACHE_DIR = "valenced"
    const val MAIN_SCRIPT_FILE = "valenced.bundle"
    const val MANIFEST_FILE = "manifest.json"
    const val LOADER_NAME = "ValencedAndroid"
    const val FALLBACK_VERSION = "1.4.3"
    const val DEFAULT_BUNDLE_URL =
        "https://github.com/Valenced/valenced/releases/latest/download/valenced.bundle"
    const val DEFAULT_MANIFEST_URL =
        "https://github.com/Valenced/valenced/releases/latest/download/manifest.json"
    const val COMMUNITY_REPO_URL = "https://community.valenced.app/index.json"
}

/**
 * Downloads and caches the Valenced Hermes bundle (`valenced.bundle`) and `manifest.json`
 * from GitHub Releases with ETag caching and optional `loader.json` custom URL override.
 */
internal object DiscordValencedUpdater {
    private const val BUNDLE_ETAG_FILE = "bundle_etag.txt"
    private const val MANIFEST_ETAG_FILE = "manifest_etag.txt"
    private const val BUNDLE_REV_FILE = "bundled_revision.txt"
    private const val BUNDLED_REVISION = "1.4.3-main-1919252-1"
    private const val BUNDLED_BUNDLE_RES = "valenced/valenced.bundle"
    private const val BUNDLED_MANIFEST_RES = "valenced/manifest.json"
    private const val CONFIG_FILE = "loader.json"

    private val executor = Executors.newSingleThreadExecutor()

    @Volatile
    private var downloadLatch = CountDownLatch(1)

    @Volatile
    private lateinit var bundleFile: File

    @Volatile
    private lateinit var manifestFile: File

    fun startAsyncDownload(context: Context) {
        val filesRoot = File(context.filesDir, DiscordConstants.FILES_DIR).apply { mkdirs() }
        val cacheRoot = File(context.cacheDir, DiscordConstants.CACHE_DIR).apply { mkdirs() }
        bundleFile = File(cacheRoot, DiscordConstants.MAIN_SCRIPT_FILE)
        manifestFile = File(cacheRoot, DiscordConstants.MANIFEST_FILE)
        val bundleEtagFile = File(cacheRoot, BUNDLE_ETAG_FILE)
        val manifestEtagFile = File(cacheRoot, MANIFEST_ETAG_FILE)
        val bundleRevFile = File(cacheRoot, BUNDLE_REV_FILE)
        val configFile = File(filesRoot, CONFIG_FILE)
        val customUrl = readCustomBundleUrl(configFile)

        if (customUrl == null) {
            seedBundledAssetsIfNeeded(bundleFile, manifestFile, bundleRevFile)
        }

        executor.execute {
            try {
                if (customUrl != null) {
                    fetchWithEtag(customUrl, bundleFile, bundleEtagFile, "bundle")
                    val manifestUrl = customUrl.substringBeforeLast('/') + "/" + DiscordConstants.MANIFEST_FILE
                    fetchWithEtag(manifestUrl, manifestFile, manifestEtagFile, "manifest")
                } else {
                    val remoteManifestTmp = File(cacheRoot, "manifest_remote.tmp")
                    fetchWithEtag(DiscordConstants.DEFAULT_MANIFEST_URL, remoteManifestTmp, manifestEtagFile, "manifest")
                    val remoteVersion = runCatching {
                        remoteManifestTmp.takeIf { it.isFile }?.let { JSONObject(it.readText()).optString("version") }
                    }.getOrNull()
                    if (remoteVersion != null && isVersionNewer(remoteVersion, DiscordConstants.FALLBACK_VERSION)) {
                        if (manifestFile.exists()) manifestFile.delete()
                        remoteManifestTmp.renameTo(manifestFile)
                        fetchWithEtag(DiscordConstants.DEFAULT_BUNDLE_URL, bundleFile, bundleEtagFile, "bundle")
                    } else if (!bundleFile.exists() || bundleFile.length() <= 0L || !manifestFile.exists()) {
                        if (remoteManifestTmp.isFile && !manifestFile.exists()) {
                            remoteManifestTmp.renameTo(manifestFile)
                        }
                        if (!bundleFile.exists() || bundleFile.length() <= 0L) {
                            fetchWithEtag(DiscordConstants.DEFAULT_BUNDLE_URL, bundleFile, bundleEtagFile, "bundle")
                        }
                    } else {
                        remoteManifestTmp.delete()
                    }
                }
            } catch (t: Throwable) {
                PatcherLog.info(t) { "Discord Valenced: update failed, using cached bundle if present" }
            } finally {
                downloadLatch.countDown()
            }
        }
    }

    private fun seedBundledAssetsIfNeeded(bundleTarget: File, manifestTarget: File, revFile: File) {
        val currentRev = runCatching { revFile.takeIf { it.exists() }?.readText()?.trim() }.getOrNull()
        val needsSeed = currentRev != BUNDLED_REVISION || !bundleTarget.exists() || bundleTarget.length() <= 0L
        if (!needsSeed) return

        val cl = DiscordValencedUpdater::class.java.classLoader
        runCatching {
            val bundleStream = cl?.getResourceAsStream(BUNDLED_BUNDLE_RES)
            val bundleTmp = File(bundleTarget.parentFile, "${bundleTarget.name}.tmp")
            if (bundleStream != null) {
                bundleStream.use { input -> bundleTmp.outputStream().use { output -> input.copyTo(output) } }
            } else {
                bundleTmp.writeBytes(ValencedBundledAssets.bundleBytes())
            }
            if (bundleTarget.exists()) bundleTarget.delete()
            bundleTmp.renameTo(bundleTarget)

            val manifestStream = cl?.getResourceAsStream(BUNDLED_MANIFEST_RES)
            val manifestTmp = File(manifestTarget.parentFile, "${manifestTarget.name}.tmp")
            if (manifestStream != null) {
                manifestStream.use { input -> manifestTmp.outputStream().use { output -> input.copyTo(output) } }
            } else {
                manifestTmp.writeBytes(ValencedBundledAssets.manifestBytes())
            }
            if (manifestTarget.exists()) manifestTarget.delete()
            manifestTmp.renameTo(manifestTarget)

            revFile.writeText(BUNDLED_REVISION)
            PatcherLog.info { "Discord Valenced: seeded bundled $BUNDLED_REVISION" }
        }.onFailure {
            PatcherLog.info(it) { "Discord Valenced: failed to seed bundled assets" }
        }
    }

    private fun isVersionNewer(candidate: String, baseline: String): Boolean {
        val a = candidate.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val b = baseline.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val max = maxOf(a.size, b.size)
        for (i in 0 until max) {
            val av = a.getOrElse(i) { 0 }
            val bv = b.getOrElse(i) { 0 }
            if (av != bv) return av > bv
        }
        return false
    }

    private fun fetchWithEtag(url: String, target: File, etagFile: File, label: String) {
        val etag = if (target.exists() && target.length() > 0L && etagFile.exists()) {
            etagFile.readText().trim().takeIf { it.isNotEmpty() }
        } else null

        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10000
            readTimeout = 15000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "${DiscordConstants.LOADER_NAME}/${DiscordConstants.FALLBACK_VERSION}")
            if (etag != null) setRequestProperty("If-None-Match", etag)
        }

        val code = conn.responseCode
        if (code == HttpURLConnection.HTTP_OK) {
            val bytes = conn.inputStream.use { it.readBytes() }
            if (bytes.isEmpty()) return
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeBytes(bytes)
            if (target.exists()) target.delete()
            tmp.renameTo(target)
            conn.getHeaderField("ETag")?.let { etagFile.writeText(it) }
            PatcherLog.info { "Discord Valenced: downloaded $label (${bytes.size} bytes)" }
        } else if (code == HttpURLConnection.HTTP_NOT_MODIFIED) {
            PatcherLog.info { "Discord Valenced: cached $label is up-to-date (304)" }
        } else {
            PatcherLog.info { "Discord Valenced: $label fetch HTTP $code" }
        }
    }

    fun awaitBundle(): File? {
        val hasCached = ::bundleFile.isInitialized && bundleFile.exists() && bundleFile.length() > 0L
        if (!hasCached) {
            runCatching { downloadLatch.await(10L, TimeUnit.SECONDS) }
        }
        return if (::bundleFile.isInitialized && bundleFile.exists() && bundleFile.length() > 0L) bundleFile else null
    }

    fun readManifestJson(): JSONObject {
        if (::manifestFile.isInitialized && manifestFile.exists() && manifestFile.length() > 0L) {
            runCatching { return JSONObject(manifestFile.readText()) }
        }
        return JSONObject(FALLBACK_MANIFEST_JSON)
    }

    fun getVersion(): String = runCatching {
        readManifestJson().optString("version").takeIf { it.isNotBlank() } ?: DiscordConstants.FALLBACK_VERSION
    }.getOrDefault(DiscordConstants.FALLBACK_VERSION)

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

    private val FALLBACK_MANIFEST_JSON = JSONObject().apply {
        put("format", 1)
        put("version", DiscordConstants.FALLBACK_VERSION)
        put(
            "plugins",
            JSONArray().apply {
                put(JSONObject().put("id", "valenced.api").put("essential", true))
                put(JSONObject().put("id", "valenced.api.hidden"))
                put(
                    JSONObject()
                        .put("id", "valenced.api.themes")
                        .put("version", "0.0.0")
                        .put("name", "Themes API")
                        .put("description", "This feature requires an update to be installed.")
                        .put("icon", "PaintPaletteIcon")
                        .put("enabledByDefault", true)
                        .put("defaultSource", JSONObject().put("repo", DiscordConstants.COMMUNITY_REPO_URL)),
                )
                put(JSONObject().put("id", "valenced.no-track").put("enabledByDefault", true))
                put(
                    JSONObject()
                        .put("id", "valenced.recovery")
                        .put("essential", true)
                        .put("dependencies", JSONObject().put("valenced.settings", JSONObject())),
                )
                put(JSONObject().put("id", "valenced.settings").put("essential", true))
                put(
                    JSONObject()
                        .put("id", "valenced.settings.plugins")
                        .put("essential", true)
                        .put("dependencies", JSONObject().put("valenced.settings", JSONObject())),
                )
                put(
                    JSONObject()
                        .put("id", "valenced.settings.themes")
                        .put("version", "0.0.0")
                        .put("name", "Themes")
                        .put("description", "This feature requires an update to be installed.")
                        .put("icon", "PaintPaletteIcon")
                        .put("enabledByDefault", true)
                        .put("defaultSource", JSONObject().put("repo", DiscordConstants.COMMUNITY_REPO_URL)),
                )
                put(JSONObject().put("id", "valenced.staff-settings").put("enabledByDefault", true))
                put(JSONObject().put("id", "valenced.user-badges").put("essential", true))
            },
        )
    }.toString()
}
