// Integrates Valenced/valenced (GPL-3.0).
// https://github.com/Valenced/valenced
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.discord

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.ApplicationInfo
import android.os.Bundle
import app.valenced.Logger
import app.valenced.bridge.ValencedBridge
import app.valenced.logger
import app.valenced.plugins.Plugin
import app.valenced.plugins.PluginBuilder
import app.valenced.plugins.PluginManifest
import app.valenced.plugins.PluginScope
import app.valenced.reloadApp
import app.valenced.xposed.api.DexFinder
import dalvik.system.DexClassLoader
import io.github.a092devs.nexfusion.PatcherLog
import kotlinx.coroutines.flow.MutableSharedFlow
import org.json.JSONArray
import org.json.JSONObject
import org.luckypray.dexkit.DexKitBridge
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ref.WeakReference
import java.lang.reflect.Modifier
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.zip.ZipInputStream

/**
 * Native plugin, state-slot, and repository manager for Valenced (`valenced.plugins.*` & `valenced.plugins.repos.*`).
 * Enables Valenced's Settings UI, Themes/Themes API, and community plugin repositories.
 */
internal object DiscordValencedPlugins {
    private const val INTERNAL_REPO_URL = "valenced://internal"
    private const val DEFAULTS_SLOT = ":defaults"
    private const val DEFAULT_SLOT = "default"
    private const val DEFAULT_CHANNEL = "latest"
    private const val MANIFEST_FORMAT = 1
    private const val REPO_INDEX_FORMAT = 1

    private val lock = Any()

    private lateinit var appContext: Context
    private lateinit var hostClassLoader: ClassLoader
    private lateinit var dexCacheRoot: File
    private lateinit var dexKitPrefs: SharedPreferences
    private lateinit var dexFinderImpl: DexFinder
    private lateinit var pluginsRoot: File
    private lateinit var distRoot: File
    private lateinit var storageRoot: File
    private lateinit var statesRoot: File
    private lateinit var slotsDir: File
    private lateinit var activeSlotFile: File
    private lateinit var oneShotSlotFile: File
    private lateinit var reposRoot: File
    private lateinit var reposFile: File
    private lateinit var indexesDir: File
    private lateinit var sourcesFile: File

    private var discordVersionStr: String = "0.0"

    @Volatile
    private var activeSlotId: String = DEFAULT_SLOT

    @Volatile
    private var bootSlotId: String = DEFAULT_SLOT

    @Volatile
    private var oneShotSlotId: String? = null

    private val slotStates = HashMap<String, MutableMap<String, MutableMap<String, Boolean>>>()
    private val sources = HashMap<String, JSONObject>()
    private val repos = ArrayList<Pair<String, Boolean>>()
    private val pendingUpdates = HashSet<String>()
    private val loadedNativePlugins = ConcurrentHashMap<String, Pair<Plugin, PluginScope>>()
    private val pendingActivityCallbacks = CopyOnWriteArrayList<(Activity) -> Unit>()

    @Volatile
    private var currentActivityRef: WeakReference<Activity>? = null

    fun install(context: Context, classLoader: ClassLoader) {
        appContext = context.applicationContext ?: context
        hostClassLoader = classLoader
        discordVersionStr = runCatching {
            appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName ?: "0.0"
        }.getOrDefault("0.0")

        val filesRoot = File(appContext.filesDir, DiscordConstants.FILES_DIR).apply { mkdirs() }
        dexCacheRoot = File(appContext.codeCacheDir, "valenced/dex").apply { mkdirs() }
        dexKitPrefs = appContext.getSharedPreferences("valenced_dexkit_cache", Context.MODE_PRIVATE)
        dexFinderImpl = createDexFinder(appContext, classLoader)
        registerActivityTracker(appContext)
        pluginsRoot = File(filesRoot, "plugins").apply { mkdirs() }
        distRoot = File(pluginsRoot, "dist").apply { mkdirs() }
        storageRoot = File(pluginsRoot, "storage").apply { mkdirs() }
        statesRoot = File(pluginsRoot, "states").apply { mkdirs() }
        slotsDir = File(statesRoot, "slots").apply { mkdirs() }
        activeSlotFile = File(statesRoot, "active.txt")
        oneShotSlotFile = File(statesRoot, "oneshot.txt")
        reposRoot = File(pluginsRoot, "repos").apply { mkdirs() }
        reposFile = File(reposRoot, "repos.json")
        indexesDir = File(reposRoot, "indexes").apply { mkdirs() }
        sourcesFile = File(pluginsRoot, "sources.json")

        synchronized(lock) {
            loadSlotsLocked()
            loadReposLocked()
            loadSourcesLocked()
            seedDefaultSourcesLocked()
        }

        registerBridgeMethods()
        android.util.Log.i("DiscordValenced", "DiscordValencedPlugins.install: loading native plugins from ${distRoot.absolutePath}")
        loadAllNativePlugins(startedLate = false)
    }

    private fun registerPluginMethod(name: String, handler: (List<Any?>) -> Any?) {
        DiscordValencedBridge.registerMethod(name) { args ->
            try {
                mapOf("result" to handler(args))
            } catch (t: Throwable) {
                mapOf("error" to toPluginErrorMap(t))
            }
        }
    }

    private fun registerPluginAsyncMethod(name: String, handler: suspend (List<Any?>) -> Any?) {
        DiscordValencedBridge.registerAsyncMethod(name) { args ->
            try {
                mapOf("result" to handler(args))
            } catch (t: Throwable) {
                mapOf("error" to toPluginErrorMap(t))
            }
        }
    }

    private fun toPluginErrorMap(t: Throwable): Map<String, Any?> {
        val code = if (t is IllegalArgumentException) "INVALID_ARGUMENT" else "UNKNOWN"
        return mapOf(
            "code" to code,
            "message" to (t.message ?: t.toString()),
            "details" to t.stackTraceToString(),
        )
    }

    private fun registerBridgeMethods() {
        val bridge = DiscordValencedBridge

        registerPluginMethod("valenced.plugins.getConstants") {
            mapOf(
                "storageRootPath" to storageRoot.absolutePath,
                "distRootPath" to distRoot.absolutePath,
                "defaultsOnlySlot" to DEFAULTS_SLOT,
            )
        }

        registerPluginMethod("valenced.plugins.list") {
            synchronized(lock) { buildPluginListPayloadLocked() }
        }

        registerPluginMethod("valenced.plugins.states.read") {
            synchronized(lock) {
                val out = HashMap<String, Any>()
                for ((slotId, map) in slotStates) {
                    val slotOut = HashMap<String, Any>()
                    for ((pluginId, flags) in map) {
                        slotOut[pluginId] = HashMap(flags)
                    }
                    out[slotId] = slotOut
                }
                out
            }
        }

        registerPluginMethod("valenced.plugins.states.getSlots") {
            synchronized(lock) {
                buildMap<String, Any?> {
                    put("active", activeSlotId)
                    oneShotSlotId?.let { put("oneShot", it) }
                    put("slots", slotStates.keys.filter { !it.startsWith(":") }.sorted())
                }
            }
        }

        registerPluginMethod("valenced.plugins.states.setActiveSlot") { args ->
            val slot = args.getOrNull(0) as? String ?: DEFAULT_SLOT
            val oneShot = args.getOrNull(1) == true
            synchronized(lock) {
                if (oneShot) {
                    oneShotSlotId = slot
                    oneShotSlotFile.writeText(slot)
                } else {
                    activeSlotId = slot
                    activeSlotFile.writeText(slot)
                    oneShotSlotId = null
                    oneShotSlotFile.delete()
                }
            }
            null
        }

        registerPluginMethod("valenced.plugins.states.update") { args ->
            val slotId = args.getOrNull(0) as? String ?: bootSlotId
            val pluginId = args.getOrNull(1) as? String ?: return@registerPluginMethod emptyMap<String, Boolean>()
            @Suppress("UNCHECKED_CAST")
            val rawFlags = args.getOrNull(2) as? Map<String, Any?> ?: emptyMap()
            val normalized = normalizeFlags(rawFlags)
            synchronized(lock) {
                val slotMap = slotStates.getOrPut(slotId) { HashMap() }
                slotMap[pluginId] = normalized
                saveSlotLocked(slotId)
            }
            normalized
        }

        registerPluginAsyncMethod("valenced.plugins.setEnabled") { args ->
            val pluginId = args.getOrNull(0) as? String ?: throw IllegalArgumentException("Missing pluginId")
            val enabled = args.getOrNull(1) == true
            val requiredByUser = args.getOrNull(2) as? Boolean
            val newFlags = synchronized(lock) {
                val slotMap = slotStates.getOrPut(bootSlotId) { HashMap() }
                val cur = slotMap.getOrPut(pluginId) { defaultFlags(false) }
                cur["enabled"] = enabled
                if (requiredByUser != null) cur["requiredByUser"] = requiredByUser
                if (!enabled) cur["requiredByUser"] = false
                saveSlotLocked(bootSlotId)
                HashMap(cur)
            }
            newFlags
        }

        registerPluginAsyncMethod("valenced.plugins.stop") { _ -> null }
        registerPluginAsyncMethod("valenced.plugins.restart") { _ -> null }

        registerPluginAsyncMethod("valenced.plugins.uninstall") { args ->
            val pluginId = args.getOrNull(0) as? String ?: throw IllegalArgumentException("Missing pluginId")
            requireValidPluginId(pluginId)
            loadedNativePlugins[pluginId]?.let { (_, scope) -> runCatching { scope.stop() } }
            val restored = synchronized(lock) {
                File(distRoot, pluginId).deleteRecursively()
                for ((slotId, map) in slotStates) {
                    if (map.remove(pluginId) != null) saveSlotLocked(slotId)
                }
                sources.remove(pluginId)
                saveSourcesLocked()
                pendingUpdates.remove(pluginId)
                buildBundledStubsLocked().find { it["id"] == pluginId }?.let { stub ->
                    val defaultSource = stub["source"]
                    if (defaultSource is Map<*, *>) {
                        val obj = JSONObject()
                        obj.put("repo", defaultSource["repo"])
                        obj.put("channel", defaultSource["channel"] ?: DEFAULT_CHANNEL)
                        obj.put("held", defaultSource["held"] == true)
                        sources[pluginId] = obj
                        saveSourcesLocked()
                    }
                    stub
                }
            }
            emitDependenciesUpdated()
            mapOf("restored" to restored)
        }

        registerPluginAsyncMethod("valenced.plugins.setHeld") { args ->
            val pluginId = args.getOrNull(0) as? String ?: throw IllegalArgumentException("Missing pluginId")
            val held = args.getOrNull(1) == true
            synchronized(lock) {
                val src = sources[pluginId] ?: throw IllegalStateException("No source for $pluginId")
                src.put("held", held)
                saveSourcesLocked()
                sourceObjToMap(src)
            }
        }

        // Repositories
        registerPluginAsyncMethod("valenced.plugins.repos.list") {
            synchronized(lock) {
                buildList {
                    add(
                        mapOf(
                            "url" to INTERNAL_REPO_URL,
                            "enabled" to true,
                            "internal" to true,
                            "name" to "Valenced",
                            "description" to "Plugins built into Valenced.",
                            "icon" to null,
                        ),
                    )
                    for ((url, enabled) in repos) {
                        val index = readCachedIndexLocked(url)
                        add(
                            mapOf(
                                "url" to url,
                                "enabled" to enabled,
                                "internal" to false,
                                "name" to index?.optString("name")?.takeIf { it.isNotEmpty() },
                                "description" to index?.optString("description")?.takeIf { it.isNotEmpty() },
                                "icon" to index?.optString("icon")?.takeIf { !it.isNullOrEmpty() },
                            ),
                        )
                    }
                }
            }
        }

        registerPluginAsyncMethod("valenced.plugins.repos.set") { args ->
            val config = args.firstOrNull() as? List<*> ?: throw IllegalArgumentException("Expected config array")
            synchronized(lock) {
                repos.clear()
                for (entry in config) {
                    val map = entry as? Map<*, *> ?: continue
                    val url = map["url"] as? String ?: continue
                    if (url == INTERNAL_REPO_URL) continue
                    val enabled = map["enabled"] as? Boolean ?: true
                    repos.add(url to enabled)
                }
                saveReposLocked()
            }
            null
        }

        registerPluginAsyncMethod("valenced.plugins.repos.refresh") { args ->
            val url = args.firstOrNull() as? String ?: throw IllegalArgumentException("Expected repo URL")
            if (url == INTERNAL_REPO_URL) throw IllegalStateException("Cannot refresh internal repo")
            bridge.emitEvent(
                "valenced.plugins.events.repoStateUpdate",
                mapOf("url" to url, "state" to "refreshing"),
            )
            val index = try {
                val text = httpGetText(url)
                val parsed = JSONObject(text)
                val fmt = parsed.optInt("format", -1)
                require(fmt == REPO_INDEX_FORMAT) { "Unsupported repo index format: $fmt" }
                synchronized(lock) {
                    indexFileFor(url).writeText(text)
                }
                parsed
            } catch (t: Throwable) {
                bridge.emitEvent(
                    "valenced.plugins.events.repoStateUpdate",
                    mapOf("url" to url, "state" to "error", "error" to (t.message ?: "Refresh failed")),
                )
                throw t
            }
            bridge.emitEvent(
                "valenced.plugins.events.repoStateUpdate",
                mapOf("url" to url, "state" to "ready"),
            )
            val enabled = synchronized(lock) { repos.firstOrNull { it.first == url }?.second ?: true }
            mapOf(
                "url" to url,
                "enabled" to enabled,
                "internal" to false,
                "name" to index.optString("name").takeIf { it.isNotEmpty() },
                "description" to index.optString("description").takeIf { it.isNotEmpty() },
                "icon" to index.optString("icon").takeIf { !it.isNullOrEmpty() },
            )
        }

        registerPluginAsyncMethod("valenced.plugins.repos.listPlugins") { args ->
            val url = args.firstOrNull() as? String ?: throw IllegalArgumentException("Expected repo URL")
            if (url == INTERNAL_REPO_URL) {
                return@registerPluginAsyncMethod synchronized(lock) { buildInternalRepoPluginsListingLocked() }
            }
            val index = synchronized(lock) { readCachedIndexLocked(url) }
                ?: throw IllegalStateException("No cached index for '$url'; refresh it first")
            val pluginsObj = index.optJSONObject("plugins") ?: return@registerPluginAsyncMethod emptyList<Map<String, Any?>>()
            val out = ArrayList<Map<String, Any?>>()
            val keys = pluginsObj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                val p = pluginsObj.optJSONObject(id) ?: continue
                val versionsObj = p.optJSONObject("versions") ?: continue
                val versionsMap = HashMap<String, Any?>()
                val versionNames = ArrayList<String>()
                val vKeys = versionsObj.keys()
                while (vKeys.hasNext()) {
                    val vKey = vKeys.next()
                    val vObj = versionsObj.optJSONObject(vKey) ?: continue
                    versionNames.add(vKey)
                    versionsMap[vKey] = mapOf(
                        "url" to vObj.optString("url"),
                        "sha256" to vObj.optString("sha256"),
                        "size" to vObj.optLong("size", 0L),
                        "dependencies" to jsonDepsToMap(vObj.optJSONObject("dependencies")),
                    )
                }
                if (versionsMap.isEmpty()) continue
                val channelsMap = HashMap<String, String>()
                p.optJSONObject("channels")?.let { ch ->
                    val cKeys = ch.keys()
                    while (cKeys.hasNext()) {
                        val c = cKeys.next()
                        channelsMap[c] = ch.optString(c)
                    }
                }
                out.add(
                    mapOf(
                        "id" to id,
                        "name" to p.optString("name", id),
                        "description" to p.optString("description", ""),
                        "author" to p.optString("author", ""),
                        "contributors" to jsonArrayToStrings(p.optJSONArray("contributors")),
                        "icon" to p.optString("icon").takeIf { !it.isNullOrEmpty() },
                        "channels" to channelsMap,
                        "order" to versionNames.sortedWith(::compareVersionsDesc),
                        "versions" to versionsMap,
                    ),
                )
            }
            out
        }

        registerPluginAsyncMethod("valenced.plugins.planInstall") { args ->
            val id = args.getOrNull(0) as? String ?: throw IllegalArgumentException("Expected plugin ID")
            @Suppress("UNCHECKED_CAST")
            val options = args.getOrNull(1) as? Map<String, Any?>
            synchronized(lock) { planInstallLocked(id, options) }
        }

        registerPluginAsyncMethod("valenced.plugins.install") { args ->
            @Suppress("UNCHECKED_CAST")
            val planMap = args.firstOrNull() as? Map<String, Any?> ?: throw IllegalArgumentException("Expected install plan")
            @Suppress("UNCHECKED_CAST")
            val actions = (planMap["actions"] as? List<Map<String, Any?>>).orEmpty()
            executeInstallPlan(actions)
        }

        registerPluginAsyncMethod("valenced.plugins.listUpdates") {
            synchronized(lock) { listUpdatesLocked() }
        }
    }

    private fun planInstallLocked(rootId: String, options: Map<String, Any?>?): Map<String, Any?> {
        @Suppress("UNCHECKED_CAST")
        val filteredRepos = (options?.get("repos") as? List<String>)?.toSet()

        @Suppress("UNCHECKED_CAST")
        val targets = options?.get("targets") as? Map<String, Map<String, Any?>> ?: emptyMap()

        val activeRepos = repos.filter { it.second && (filteredRepos == null || it.first in filteredRepos) }
            .mapNotNull { (url, _) -> readCachedIndexLocked(url)?.let { url to it } }

        val installedVersions = getInstalledVersionsLocked()
        val actions = ArrayList<Map<String, Any?>>()
        val visited = HashSet<String>()

        fun resolveRecursive(id: String) {
            if (!visited.add(id)) return
            if (id == "valenced.api" || id == "discord") return

            val target = targets[id]
            val targetRepo = target?.get("repo") as? String
            val targetChannel = target?.get("channel") as? String
            val targetVersion = target?.get("version") as? String

            val existingSource = sources[id]
            val preferredRepo = targetRepo ?: existingSource?.optString("repo")?.takeIf { it.isNotEmpty() }
            val channel = targetChannel ?: existingSource?.optString("channel")?.takeIf { it.isNotEmpty() } ?: DEFAULT_CHANNEL

            var matched: Triple<String, JSONObject, Pair<String, JSONObject>>? = null
            val orderedRepos = if (preferredRepo != null) {
                activeRepos.sortedByDescending { it.first == preferredRepo }
            } else activeRepos

            for ((repoUrl, index) in orderedRepos) {
                val plugin = index.optJSONObject("plugins")?.optJSONObject(id) ?: continue
                val versions = plugin.optJSONObject("versions") ?: continue
                val chosenVer = targetVersion
                    ?: plugin.optJSONObject("channels")?.optString(channel)?.takeIf { it.isNotEmpty() && versions.has(it) }
                    ?: versions.keys().asSequence().sortedWith(::compareVersionsDesc).firstOrNull()
                    ?: continue
                val verObj = versions.optJSONObject(chosenVer) ?: continue
                matched = Triple(repoUrl, plugin, chosenVer to verObj)
                break
            }

            if (matched == null) {
                if (id == rootId) throw IllegalStateException("Plugin '$id' not found in enabled repositories")
                return
            }

            val (repoUrl, _, verPair) = matched
            val (verStr, verObj) = verPair

            verObj.optJSONObject("dependencies")?.let { deps ->
                val keys = deps.keys()
                while (keys.hasNext()) {
                    val depId = keys.next()
                    val dep = deps.optJSONObject(depId)
                    val optional = dep?.optBoolean("optional", false) == true
                    if (!optional && depId !in installedVersions) {
                        resolveRecursive(depId)
                    }
                }
            }

            val channelVer = matched.second.optJSONObject("channels")?.optString(channel)?.takeIf { it.isNotEmpty() }
            actions.add(
                mapOf(
                    "id" to id,
                    "version" to verStr,
                    "url" to verObj.optString("url"),
                    "sha256" to verObj.optString("sha256"),
                    "size" to verObj.optLong("size", 0L),
                    "repo" to repoUrl,
                    "channel" to channel,
                    "hold" to null,
                    "replaces" to installedVersions[id],
                    "channelVersion" to channelVer?.takeIf { it != verStr },
                    "dependents" to emptyList<Map<String, Any?>>(),
                    "candidates" to emptyMap<String, Any?>(),
                ),
            )
        }

        resolveRecursive(rootId)
        return mapOf("actions" to actions, "warnings" to emptyList<Any?>())
    }

    private suspend fun executeInstallPlan(actions: List<Map<String, Any?>>): Map<String, Any?> {
        val installed = ArrayList<String>()
        val freshPayloads = ArrayList<Map<String, Any?>>()
        val pending = ArrayList<String>()
        val pendingPayloads = ArrayList<Pair<String, String>>()
        val skipped = ArrayList<String>()
        val count = actions.size

        for ((idx, action) in actions.withIndex()) {
            val id = action["id"] as? String ?: continue
            requireValidPluginId(id)
            val version = action["version"] as? String ?: continue
            val url = action["url"] as? String ?: continue
            val expectedSha = (action["sha256"] as? String)?.lowercase() ?: ""
            val size = (action["size"] as? Number)?.toLong() ?: 0L
            val repo = action["repo"] as? String
            val channel = action["channel"] as? String ?: DEFAULT_CHANNEL

            val existingSrc = synchronized(lock) { sources[id] }
            val existingVer = synchronized(lock) { getInstalledVersionsLocked()[id] }
            if (existingVer == version && existingSrc?.optString("hash") == expectedSha && expectedSha.isNotEmpty()) {
                skipped.add(id)
                continue
            }

            val bytes = downloadWithProgress(id, version, repo, url, size, idx, count)
            if (expectedSha.isNotEmpty()) {
                val actualSha = sha256Hex(bytes)
                require(actualSha == expectedSha) {
                    "SHA-256 mismatch for $id@$version: expected $expectedSha, got $actualSha"
                }
            }

            val isUpdate = File(distRoot, id).exists()
            val stagingDir = File(distRoot, ".staging_$id").apply {
                deleteRecursively()
                mkdirs()
            }
            try {
                extractPluginZip(bytes, stagingDir)
                val manifestFile = File(stagingDir, DiscordConstants.MANIFEST_FILE)
                require(manifestFile.isFile) { "Plugin ZIP missing manifest.json" }
                val manifest = JSONObject(manifestFile.readText())
                require(manifest.optInt("format", -1) == MANIFEST_FORMAT) { "Invalid manifest format" }
                require(manifest.optString("id") == id) { "Manifest ID mismatch" }

                val targetDir = File(distRoot, id)
                targetDir.deleteRecursively()
                if (!stagingDir.renameTo(targetDir)) {
                    stagingDir.copyRecursively(targetDir, overwrite = true)
                    stagingDir.deleteRecursively()
                }

                synchronized(lock) {
                    val srcObj = JSONObject().apply {
                        put("repo", repo ?: JSONObject.NULL)
                        put("channel", channel)
                        put("held", false)
                        put("hash", expectedSha)
                    }
                    sources[id] = srcObj
                    saveSourcesLocked()

                    if (isUpdate) {
                        pendingUpdates.add(id)
                        pending.add(id)
                        pendingPayloads.add(id to version)
                    } else {
                        val slotMap = slotStates.getOrPut(bootSlotId) { HashMap() }
                        slotMap.remove(id)
                        saveSlotLocked(bootSlotId)
                        installed.add(id)
                    }
                }
                if (!isUpdate) {
                    runCatching { loadNativePluginIfPresent(targetDir, manifest, startedLate = true) }
                        .onFailure {
                            android.util.Log.e("DiscordValenced", "Failed starting native plugin $id", it)
                            PatcherLog.info(it) { "Discord Valenced: failed starting native plugin $id" }
                        }
                    synchronized(lock) {
                        readExternalPluginPayloadLocked(targetDir, manifest)?.let { freshPayloads.add(it) }
                    }
                }
            } catch (t: Throwable) {
                stagingDir.deleteRecursively()
                throw t
            }
        }

        for (payload in freshPayloads) {
            runCatching {
                DiscordValencedBridge.callJSMethod(
                    "valenced.plugins.events.pluginInstallResult",
                    listOf(mapOf("error" to false, "plugin" to payload)),
                )
            }.onFailure { PatcherLog.info(it) { "Discord Valenced: failed to notify JS of plugin install" } }
        }

        for ((id, version) in pendingPayloads) {
            runCatching {
                DiscordValencedBridge.callJSMethod(
                    "valenced.plugins.events.pluginUpdated",
                    listOf(mapOf("id" to id, "version" to version)),
                )
            }.onFailure { PatcherLog.info(it) { "Discord Valenced: failed to notify JS of plugin update" } }
        }

        emitDependenciesUpdated()
        return mapOf(
            "installed" to installed,
            "pending" to pending,
            "skipped" to skipped,
        )
    }

    private fun listUpdatesLocked(): List<Map<String, Any?>> {
        val installedVersions = getInstalledVersionsLocked()
        val updates = ArrayList<Map<String, Any?>>()
        for ((id, currentVer) in installedVersions) {
            val src = sources[id] ?: continue
            val repoUrl = src.optString("repo").takeIf { it.isNotEmpty() && it != INTERNAL_REPO_URL } ?: continue
            val channel = src.optString("channel", DEFAULT_CHANNEL)
            val held = src.optBoolean("held", false)
            val index = readCachedIndexLocked(repoUrl) ?: continue
            val plugin = index.optJSONObject("plugins")?.optJSONObject(id) ?: continue
            val versions = plugin.optJSONObject("versions") ?: continue
            val latestVer = plugin.optJSONObject("channels")?.optString(channel)?.takeIf { it.isNotEmpty() && versions.has(it) }
                ?: versions.keys().asSequence().sortedWith(::compareVersionsDesc).firstOrNull()
                ?: continue
            val latestObj = versions.optJSONObject(latestVer) ?: continue
            val channelVer = plugin.optJSONObject("channels")?.optString(channel)?.takeIf { it.isNotEmpty() }
            if (compareVersionsDesc(latestVer, currentVer) < 0) {
                val blocker = if (held) {
                    mapOf(
                        "type" to "unresolved",
                        "id" to id,
                        "reason" to "held",
                        "installed" to currentVer,
                        "range" to latestVer,
                    )
                } else null
                updates.add(
                    mapOf(
                        "id" to id,
                        "installed" to currentVer,
                        "available" to latestVer,
                        "channel" to channel,
                        "channelVersion" to channelVer?.takeIf { it != latestVer },
                        "repo" to repoUrl,
                        "size" to latestObj.optLong("size", 0L),
                        "includes" to emptyList<Map<String, Any?>>(),
                        "warnings" to emptyList<Map<String, Any?>>(),
                        "blocker" to blocker,
                    ),
                )
            }
        }
        return updates
    }

    private fun buildPluginListPayloadLocked(): List<Map<String, Any?>> {
        val list = ArrayList<Map<String, Any?>>()
        val manifestObj = DiscordValencedUpdater.readManifestJson()
        val valencedVer = manifestObj.optString("version", DiscordConstants.FALLBACK_VERSION)
        val installedDirs = distRoot.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") }.orEmpty()
        val shadowedIds = installedDirs.map { it.name }.toSet()

        // discord provider
        list.add(
            buildPayloadMap(
                id = "discord",
                name = "Discord",
                description = "Host application.",
                author = "Discord",
                version = discordVersionStr,
                icon = null,
                dependencies = emptyMap(),
                script = null,
                internal = true,
                essential = true,
                enabledByDefault = true,
                api = true,
                source = null,
                hasStub = false,
            ),
        )

        // Bundled/internal plugins from Valenced manifest.json
        val bundledArr = manifestObj.optJSONArray("plugins") ?: JSONArray()
        for (i in 0 until bundledArr.length()) {
            val obj = bundledArr.optJSONObject(i) ?: continue
            val id = obj.optString("id").takeIf { it.isNotEmpty() } ?: continue
            if (id in shadowedIds && obj.has("defaultSource")) continue
            val ver = obj.optString("version").takeIf { it.isNotEmpty() } ?: valencedVer
            val src = sources[id]?.let(::sourceObjToMap)
                ?: obj.optJSONObject("defaultSource")?.let { ds ->
                    mapOf(
                        "repo" to ds.optString("repo"),
                        "channel" to ds.optString("channel", DEFAULT_CHANNEL),
                        "held" to false,
                    )
                }
            list.add(
                buildPayloadMap(
                    id = id,
                    name = obj.optString("name", id),
                    description = obj.optString("description", ""),
                    author = obj.optString("author", "Valenced"),
                    version = ver,
                    icon = obj.optString("icon").takeIf { !it.isNullOrEmpty() },
                    dependencies = jsonDepsToMap(obj.optJSONObject("dependencies")),
                    script = null,
                    internal = true,
                    essential = obj.optBoolean("essential", false),
                    enabledByDefault = obj.optBoolean("enabledByDefault", false),
                    api = id == "valenced.api" || id == "valenced.api.themes",
                    source = src,
                    hasStub = false,
                ),
            )
        }

        // External installed plugins from dist/<id>/
        for (dir in installedDirs) {
            val mf = File(dir, DiscordConstants.MANIFEST_FILE)
            if (!mf.isFile) continue
            runCatching {
                val manifest = JSONObject(mf.readText())
                readExternalPluginPayloadLocked(dir, manifest)?.let { list.add(it) }
            }.onFailure { PatcherLog.info(it) { "Discord Valenced: failed reading plugin ${dir.name}" } }
        }

        return list
    }

    private fun readExternalPluginPayloadLocked(dir: File, manifest: JSONObject): Map<String, Any?>? {
        val id = manifest.optString("id").takeIf { it.isNotEmpty() } ?: return null
        val scriptRel = manifest.optJSONObject("dist")?.optString("script")?.takeIf { it.isNotEmpty() }
            ?: manifest.optString("script").takeIf { it.isNotEmpty() }
            ?: "dist/index.js"
        val scriptFile = File(dir, scriptRel)
        val script = if (scriptFile.isFile) scriptFile.readText() else null
        val hasStub = buildBundledStubsLocked().any {
            (it["manifest"] as? Map<*, *>)?.get("id") == id
        }
        val src = sources[id]?.let(::sourceObjToMap)
        return buildPayloadMap(
            id = id,
            name = manifest.optString("name", id),
            description = manifest.optString("description", ""),
            author = manifest.optString("author", ""),
            contributors = jsonArrayToStrings(manifest.optJSONArray("contributors")),
            version = manifest.optString("version", "0.0.0"),
            icon = manifest.optString("icon").takeIf { !it.isNullOrEmpty() },
            dependencies = jsonDepsToMap(manifest.optJSONObject("dependencies")),
            script = script,
            internal = false,
            essential = false,
            enabledByDefault = false,
            api = id == "valenced.api" || id == "valenced.api.themes",
            source = src,
            hasStub = hasStub,
        )
    }

    private fun buildBundledStubsLocked(): List<Map<String, Any?>> {
        val arr = DiscordValencedUpdater.readManifestJson().optJSONArray("plugins") ?: return emptyList()
        val out = ArrayList<Map<String, Any?>>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            if (!obj.has("defaultSource")) continue
            val id = obj.optString("id").takeIf { it.isNotEmpty() } ?: continue
            val ds = obj.optJSONObject("defaultSource")!!
            out.add(
                buildPayloadMap(
                    id = id,
                    name = obj.optString("name", id),
                    description = obj.optString("description", ""),
                    author = obj.optString("author", "Valenced"),
                    version = obj.optString("version", "0.0.0"),
                    icon = obj.optString("icon").takeIf { !it.isNullOrEmpty() },
                    dependencies = jsonDepsToMap(obj.optJSONObject("dependencies")),
                    script = null,
                    internal = true,
                    essential = obj.optBoolean("essential", false),
                    enabledByDefault = obj.optBoolean("enabledByDefault", false),
                    api = id == "valenced.api.themes",
                    source = mapOf("repo" to ds.optString("repo"), "channel" to DEFAULT_CHANNEL, "held" to false),
                    hasStub = false,
                ),
            )
        }
        return out
    }

    private fun buildInternalRepoPluginsListingLocked(): List<Map<String, Any?>> {
        val manifestObj = DiscordValencedUpdater.readManifestJson()
        val valencedVer = manifestObj.optString("version", DiscordConstants.FALLBACK_VERSION)
        return listOf(
            mapOf(
                "id" to "valenced.api",
                "name" to "Valenced API",
                "description" to "Core Valenced API",
                "author" to "Valenced",
                "contributors" to emptyList<String>(),
                "icon" to null,
                "channels" to mapOf(DEFAULT_CHANNEL to valencedVer),
                "order" to listOf(valencedVer),
                "versions" to mapOf(
                    valencedVer to mapOf(
                        "url" to null,
                        "sha256" to null,
                        "size" to 0,
                        "dependencies" to emptyMap<String, Any?>(),
                    ),
                ),
            ),
        )
    }

    private fun getInstalledVersionsLocked(): Map<String, String> {
        val map = HashMap<String, String>()
        val manifestObj = DiscordValencedUpdater.readManifestJson()
        val valencedVer = manifestObj.optString("version", DiscordConstants.FALLBACK_VERSION)
        map["discord"] = discordVersionStr
        val arr = manifestObj.optJSONArray("plugins")
        if (arr != null) {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("id").takeIf { it.isNotEmpty() } ?: continue
                map[id] = obj.optString("version").takeIf { it.isNotEmpty() } ?: valencedVer
            }
        }
        distRoot.listFiles()?.forEach { dir ->
            if (!dir.isDirectory || dir.name.startsWith(".")) return@forEach
            val mf = File(dir, DiscordConstants.MANIFEST_FILE)
            if (!mf.isFile) return@forEach
            runCatching {
                val obj = JSONObject(mf.readText())
                val id = obj.optString("id")
                val v = obj.optString("version")
                if (id.isNotEmpty() && v.isNotEmpty()) map[id] = v
            }
        }
        return map
    }

    private fun buildPayloadMap(
        id: String,
        name: String,
        description: String,
        author: String,
        contributors: List<String> = emptyList(),
        version: String,
        icon: String?,
        dependencies: Map<String, Any?>,
        script: String?,
        internal: Boolean,
        essential: Boolean,
        enabledByDefault: Boolean,
        api: Boolean,
        source: Map<String, Any?>?,
        hasStub: Boolean,
    ): Map<String, Any?> = mapOf(
        "manifest" to mapOf(
            "format" to MANIFEST_FORMAT,
            "id" to id,
            "name" to name,
            "description" to description,
            "author" to author,
            "contributors" to contributors,
            "icon" to icon,
            "dependencies" to dependencies,
            "version" to parseVersionPayload(version),
        ),
        "script" to script,
        "internal" to internal,
        "essential" to essential,
        "enabledByDefault" to enabledByDefault,
        "api" to api,
        "source" to source,
        "hasStub" to hasStub,
        "unsatisfiedOptionalDependencies" to emptyList<String>(),
        "errors" to emptyList<Any?>(),
    )

    private fun parseVersionPayload(version: String): Map<String, Any?> {
        val dashIdx = version.indexOf('-')
        val core = if (dashIdx >= 0) version.substring(0, dashIdx) else version
        val label = if (dashIdx >= 0) version.substring(dashIdx + 1) else null
        val nums = core.split(".").mapNotNull { it.toIntOrNull() }.ifEmpty { listOf(0) }
        return mapOf("nums" to nums, "label" to label)
    }

    private fun compareVersionsDesc(a: String, b: String): Int {
        val pa = parseVersionCore(a)
        val pb = parseVersionCore(b)
        val maxLen = maxOf(pa.size, pb.size)
        for (i in 0 until maxLen) {
            val va = pa.getOrElse(i) { 0 }
            val vb = pb.getOrElse(i) { 0 }
            if (va != vb) return vb.compareTo(va)
        }
        return 0
    }

    private fun parseVersionCore(v: String): List<Int> =
        v.substringBefore('-').split('.').mapNotNull { it.toIntOrNull() }

    private fun loadSlotsLocked() {
        activeSlotId = if (activeSlotFile.isFile) activeSlotFile.readText().trim().ifEmpty { DEFAULT_SLOT } else DEFAULT_SLOT
        oneShotSlotId = if (oneShotSlotFile.isFile) {
            val s = oneShotSlotFile.readText().trim()
            oneShotSlotFile.delete()
            s.takeIf { it.isNotEmpty() }
        } else null
        bootSlotId = oneShotSlotId ?: activeSlotId

        slotsDir.listFiles { f -> f.isFile && f.extension == "json" }?.forEach { file ->
            val slotId = file.nameWithoutExtension
            runCatching {
                val obj = JSONObject(file.readText())
                val map = HashMap<String, MutableMap<String, Boolean>>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val pluginId = keys.next()
                    val flagsObj = obj.optJSONObject(pluginId) ?: continue
                    map[pluginId] = mutableMapOf(
                        "enabled" to flagsObj.optBoolean("enabled", false),
                        "requiredByUser" to flagsObj.optBoolean("requiredByUser", false),
                        "pendingReload" to false,
                        "startedLate" to false,
                    )
                }
                slotStates[slotId] = map
            }
        }
        slotStates.getOrPut(DEFAULT_SLOT) { HashMap() }
    }

    private fun saveSlotLocked(slotId: String) {
        if (slotId.startsWith(":")) return
        val map = slotStates[slotId] ?: return
        val obj = JSONObject()
        for ((pluginId, flags) in map) {
            obj.put(
                pluginId,
                JSONObject().apply {
                    put("enabled", flags["enabled"] == true)
                    put("requiredByUser", flags["requiredByUser"] == true)
                },
            )
        }
        File(slotsDir, "$slotId.json").writeText(obj.toString())
    }

    private fun loadReposLocked() {
        repos.clear()
        if (!reposFile.isFile) {
            repos.add(DiscordConstants.COMMUNITY_REPO_URL to true)
            saveReposLocked()
            return
        }
        runCatching {
            val arr = JSONArray(reposFile.readText())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val url = obj.optString("url").takeIf { it.isNotEmpty() } ?: continue
                repos.add(url to obj.optBoolean("enabled", true))
            }
        }
    }

    private fun saveReposLocked() {
        val arr = JSONArray()
        for ((url, enabled) in repos) {
            arr.put(JSONObject().put("url", url).put("enabled", enabled))
        }
        reposFile.writeText(arr.toString())
    }

    private fun loadSourcesLocked() {
        sources.clear()
        if (!sourcesFile.isFile) return
        runCatching {
            val obj = JSONObject(sourcesFile.readText())
            val keys = obj.keys()
            while (keys.hasNext()) {
                val id = keys.next()
                obj.optJSONObject(id)?.let { sources[id] = it }
            }
        }
    }

    private fun saveSourcesLocked() {
        val obj = JSONObject()
        for ((id, src) in sources) obj.put(id, src)
        sourcesFile.writeText(obj.toString())
    }

    private fun seedDefaultSourcesLocked() {
        var changed = false
        val arr = DiscordValencedUpdater.readManifestJson().optJSONArray("plugins") ?: return
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val id = obj.optString("id").takeIf { it.isNotEmpty() } ?: continue
            val ds = obj.optJSONObject("defaultSource") ?: continue
            if (id !in sources) {
                sources[id] = JSONObject().apply {
                    put("repo", ds.optString("repo"))
                    put("channel", ds.optString("channel", DEFAULT_CHANNEL))
                    put("held", false)
                }
                changed = true
            }
        }
        if (changed) saveSourcesLocked()
    }

    private fun indexFileFor(url: String): File = File(indexesDir, "${sha256Hex(url.toByteArray())}.json")

    private fun readCachedIndexLocked(url: String): JSONObject? {
        val f = indexFileFor(url)
        if (!f.isFile) return null
        return runCatching { JSONObject(f.readText()) }.getOrNull()
    }

    private fun emitDependenciesUpdated() {
        DiscordValencedBridge.emitEvent(
            "valenced.plugins.events.dependenciesUpdated",
            mapOf("unsatisfiedOptionalDependencies" to emptyMap<String, List<String>>()),
        )
    }

    private fun downloadWithProgress(
        id: String,
        version: String,
        repo: String?,
        url: String,
        totalSize: Long,
        index: Int,
        count: Int,
    ): ByteArray {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "${DiscordConstants.LOADER_NAME}/${DiscordValencedUpdater.getVersion()}")
        }
        val code = conn.responseCode
        require(code in 200..299) { "HTTP $code downloading $id@$version" }
        val buf = ByteArray(8192)
        val out = ByteArrayOutputStream()
        var received = 0L
        conn.inputStream.use { input ->
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                out.write(buf, 0, read)
                received += read
                DiscordValencedBridge.emitEvent(
                    "valenced.plugins.events.downloadProgress",
                    mapOf(
                        "id" to id,
                        "version" to version,
                        "repo" to repo,
                        "received" to received,
                        "total" to totalSize,
                        "index" to index,
                        "count" to count,
                    ),
                )
            }
        }
        return out.toByteArray()
    }

    private fun extractPluginZip(bytes: ByteArray, destDir: File) {
        val destCanonical = destDir.canonicalPath + File.separator
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val name = entry.name.trimStart('/')
                if (name.isEmpty()) continue
                val out = File(destDir, name)
                require(out.canonicalPath.startsWith(destCanonical)) {
                    "ZIP entry escapes target directory: $name"
                }
                if (entry.isDirectory) {
                    out.mkdirs()
                } else {
                    out.parentFile?.mkdirs()
                    out.outputStream().use { fos -> zis.copyTo(fos) }
                }
                zis.closeEntry()
            }
        }
    }

    private fun httpGetText(url: String): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12000
            readTimeout = 20000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "${DiscordConstants.LOADER_NAME}/${DiscordValencedUpdater.getVersion()}")
        }
        val code = conn.responseCode
        require(code in 200..299) { "HTTP $code fetching $url" }
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun requireValidPluginId(id: String) {
        require(id.isNotEmpty() && !id.contains("..") && !id.contains('/') && !id.contains('\\')) {
            "Invalid plugin ID: $id"
        }
    }

    private fun normalizeFlags(raw: Map<String, Any?>): MutableMap<String, Boolean> = mutableMapOf(
        "enabled" to (raw["enabled"] == true),
        "requiredByUser" to (raw["requiredByUser"] == true),
        "pendingReload" to (raw["pendingReload"] == true),
        "startedLate" to (raw["startedLate"] == true),
    )

    private fun defaultFlags(enabled: Boolean): MutableMap<String, Boolean> = mutableMapOf(
        "enabled" to enabled,
        "requiredByUser" to enabled,
        "pendingReload" to false,
        "startedLate" to false,
    )

    private fun sourceObjToMap(obj: JSONObject): Map<String, Any?> = mapOf(
        "repo" to obj.optString("repo").takeIf { it.isNotEmpty() },
        "channel" to obj.optString("channel", DEFAULT_CHANNEL),
        "held" to obj.optBoolean("held", false),
    )

    private fun jsonDepsToMap(obj: JSONObject?): Map<String, Any?> {
        if (obj == null) return emptyMap()
        val out = HashMap<String, Any?>()
        val keys = obj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val dep = obj.optJSONObject(k)
            out[k] = mapOf(
                "version" to (dep?.optString("version")?.takeIf { it.isNotEmpty() } ?: "*"),
                "optional" to (dep?.optBoolean("optional", false) == true),
            )
        }
        return out
    }

    private fun jsonArrayToStrings(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                arr.optString(i).takeIf { it.isNotEmpty() }?.let(::add)
            }
        }
    }

    private fun loadAllNativePlugins(startedLate: Boolean) {
        val dirs = distRoot.listFiles()?.filter { it.isDirectory && !it.name.startsWith(".") } ?: return
        android.util.Log.i("DiscordValenced", "loadAllNativePlugins: dirs=${dirs.map { it.name }}")
        for (dir in dirs) {
            val mf = File(dir, DiscordConstants.MANIFEST_FILE)
            if (!mf.isFile) continue
            runCatching {
                val manifest = JSONObject(mf.readText())
                loadNativePluginIfPresent(dir, manifest, startedLate)
            }.onFailure {
                android.util.Log.e("DiscordValenced", "Failed loading native plugin in ${dir.name}", it)
                PatcherLog.info(it) { "Discord Valenced: failed loading native plugin in ${dir.name}" }
            }
        }
    }

    private fun loadNativePluginIfPresent(dir: File, manifestObj: JSONObject, startedLate: Boolean) {
        val androidObj = manifestObj.optJSONObject("dist")?.optJSONObject("android") ?: return
        val relPath = androidObj.optString("path").takeIf { it.isNotEmpty() } ?: return
        val className = androidObj.optString("class").takeIf { it.isNotEmpty() } ?: return
        val id = manifestObj.optString("id").takeIf { it.isNotEmpty() } ?: return
        if (loadedNativePlugins.containsKey(id)) return

        val jarFile = File(dir, relPath)
        if (!jarFile.isFile) return
        jarFile.setReadOnly()

        val optDir = File(dexCacheRoot, id).apply { mkdirs() }
        val bundleCl = DiscordValencedPlugins::class.java.classLoader
        val parentCl = if (bundleCl != null && bundleCl !== hostClassLoader) {
            CompositeClassLoader(bundleCl, hostClassLoader)
        } else {
            hostClassLoader
        }
        val pluginCl = DexClassLoader(jarFile.absolutePath, optDir.absolutePath, null, parentCl)
        val clazz = pluginCl.loadClass(className)

        val builder = resolvePluginBuilder(clazz)
        val pluginManifest = PluginManifest(
            id = id,
            name = manifestObj.optString("name", id),
            description = manifestObj.optString("description", ""),
            author = manifestObj.optString("author", ""),
            contributors = jsonArrayToStrings(manifestObj.optJSONArray("contributors")),
            icon = manifestObj.optString("icon").takeIf { it.isNotEmpty() },
            dependencies = jsonDepsToMap(manifestObj.optJSONObject("dependencies")),
            version = manifestObj.optString("version", "0.0.0"),
        )
        val plugin = builder.build(pluginManifest)
        val pluginStorage = File(storageRoot, id).apply { mkdirs() }
        val scope = object : PluginScope {
            override val modulePath: String get() = appContext.packageCodePath
            override val appInfo: ApplicationInfo get() = appContext.applicationInfo
            override val classLoader: ClassLoader get() = hostClassLoader
            override val bridge: ValencedBridge get() = DiscordValencedBridge
            override val dexFinder: DexFinder get() = dexFinderImpl
            override val log: Logger = logger("Plugin:$id")
            override val manifest: PluginManifest = pluginManifest
            override val pluginDir: File = dir
            override val storageDir: File = pluginStorage
            override val enabled: Boolean = true
            override val startedLate: Boolean = startedLate
            override val errors: MutableSharedFlow<Throwable> = MutableSharedFlow(extraBufferCapacity = 16)

            override fun withAppContext(block: (Context) -> Unit) {
                block(appContext)
            }

            override fun withAppActivity(block: (Activity) -> Unit) {
                val act = currentActivityRef?.get()?.takeIf { !it.isFinishing && !it.isDestroyed }
                if (act != null) {
                    block(act)
                } else {
                    pendingActivityCallbacks.add(block)
                }
            }

            override fun requireReload() {
                reloadApp(appContext)
            }

            override fun stop() {
                runCatching { plugin.stop(this) }
                    .onFailure { PatcherLog.info(it) { "Discord Valenced: error stopping native plugin $id" } }
                loadedNativePlugins.remove(id)
            }

            override fun disable() {
                synchronized(lock) {
                    val slotMap = slotStates.getOrPut(bootSlotId) { HashMap() }
                    val state = slotMap.getOrPut(id) { HashMap() }
                    state["enabled"] = false
                    saveSlotLocked(bootSlotId)
                }
            }
        }
        plugin.start(scope)
        loadedNativePlugins[id] = plugin to scope
        android.util.Log.i("DiscordValenced", "Started native plugin $id ($className)")
        PatcherLog.info { "Discord Valenced: started native plugin $id ($className)" }
    }

    private fun resolvePluginBuilder(clazz: Class<*>): PluginBuilder {
        val method = clazz.declaredMethods
            .filter { Modifier.isStatic(it.modifiers) && it.parameterCount == 0 && PluginBuilder::class.java.isAssignableFrom(it.returnType) }
            .sortedBy { it.name }
            .firstOrNull()
        if (method != null) {
            method.isAccessible = true
            (method.invoke(null) as? PluginBuilder)?.let { return it }
        }
        val field = clazz.declaredFields
            .filter { Modifier.isStatic(it.modifiers) && PluginBuilder::class.java.isAssignableFrom(it.type) }
            .sortedBy { it.name }
            .firstOrNull()
        if (field != null) {
            field.isAccessible = true
            (field.get(null) as? PluginBuilder)?.let { return it }
        }
        error("No PluginBuilder provider found on ${clazz.name}")
    }

    private fun createDexFinder(context: Context, cl: ClassLoader): DexFinder = object : DexFinder {
        override val classLoader: ClassLoader get() = cl

        override fun <R : Any, T> findValue(
            key: String,
            encode: (R) -> String,
            decode: (String) -> T,
            query: DexKitBridge.() -> R?,
        ): T? {
            val cacheKey = "$discordVersionStr:$key"
            dexKitPrefs.getString(cacheKey, null)?.let { cached ->
                runCatching { return decode(cached) }
            }
            val found = runCatching {
                DexKitBridge.create(context.applicationInfo.sourceDir).use { bridge ->
                    query(bridge)
                }
            }.onFailure {
                PatcherLog.info(it) { "Discord Valenced: DexKit query failed for $key" }
            }.getOrNull() ?: return null

            val encoded = runCatching { encode(found) }.getOrNull() ?: return null
            dexKitPrefs.edit().putString(cacheKey, encoded).apply()
            return runCatching { decode(encoded) }.getOrNull()
        }
    }

    private fun registerActivityTracker(context: Context) {
        val app = context.applicationContext as? Application ?: return
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            override fun onActivityResumed(activity: Activity) {
                currentActivityRef = WeakReference(activity)
                if (pendingActivityCallbacks.isNotEmpty()) {
                    val callbacks = pendingActivityCallbacks.toList()
                    pendingActivityCallbacks.clear()
                    callbacks.forEach { cb ->
                        runCatching { cb(activity) }
                            .onFailure { PatcherLog.info(it) { "Discord Valenced: activity callback failed" } }
                    }
                }
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                if (currentActivityRef?.get() == null) currentActivityRef = WeakReference(activity)
            }

            override fun onActivityStarted(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {}
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {
                if (currentActivityRef?.get() === activity) currentActivityRef = null
            }
        })
    }

    private class CompositeClassLoader(
        private val primary: ClassLoader,
        private val fallback: ClassLoader,
    ) : ClassLoader(primary) {
        override fun loadClass(name: String, resolve: Boolean): Class<*> {
            return try {
                primary.loadClass(name)
            } catch (_: ClassNotFoundException) {
                fallback.loadClass(name)
            }
        }
    }
}
