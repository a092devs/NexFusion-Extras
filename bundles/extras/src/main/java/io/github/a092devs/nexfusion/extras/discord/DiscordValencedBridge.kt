// Integrates Valenced/valenced (GPL-3.0).
// https://github.com/Valenced/valenced
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.discord

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.widget.Toast
import app.valenced.bridge.ValencedBridge
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap

internal typealias BridgeMethodHandler = (args: List<Any?>) -> Any?
internal typealias AsyncBridgeMethodHandler = suspend (args: List<Any?>) -> Any?

/**
 * Bidirectional JS <-> Native bridge for Valenced (`ValencedBridge`).
 * Supports sync calls via `RNSVGRenderableManager.getBBox`, async calls via
 * `FileReaderModule.readAsDataURL`, and native -> JS calls via `ReactInstance.callFunctionOnModule`.
 */
internal object DiscordValencedBridge : ValencedBridge {
    private const val JS_CALLABLE_MODULE_NAME = "ValencedBridge"
    private const val NATIVE_CALL_DATA_KEY = "valenced"
    private const val NATIVE_METHOD_NAME_KEY = "method"
    private const val NATIVE_METHOD_ARGS_KEY = "args"
    private const val CACHE_VERSION = 3
    private const val ASSETS_CACHE_VERSION = 2

    private val methods = ConcurrentHashMap<String, BridgeMethodHandler>()
    private val asyncMethods = ConcurrentHashMap<String, AsyncBridgeMethodHandler>()
    private val dispatchScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jsCallableReturnQueue = ArrayDeque<CompletableDeferred<Any?>>()
    private val jsCallableLock = Any()

    @Volatile
    private var reactInstance: WeakReference<Any>? = null

    @Volatile
    private var callFunctionOnModule: Method? = null

    @Volatile
    private var argumentsInstance: Any? = null

    @Volatile
    private var makeNativeObject: Method? = null

    @Volatile
    private var readableMapToHashMap: Method? = null

    override val isReady: Boolean
        get() = callFunctionOnModule != null && reactInstance?.get() != null

    override fun registerMethod(name: String, handler: BridgeMethodHandler) {
        if (name.startsWith("valenced.themes")) {
            android.util.Log.i("DiscordValenced", "registerMethod: $name")
        }
        methods[name] = handler
    }

    override fun registerAsyncMethod(name: String, handler: AsyncBridgeMethodHandler) {
        asyncMethods[name] = handler
    }

    fun emitEvent(name: String, payload: Any?) {
        val callFn = callFunctionOnModule ?: return
        val instance = reactInstance?.get() ?: return
        dispatchScope.launch {
            runCatching {
                val argsArray = toNativeObject(listOf(payload))
                callFn.invoke(instance, JS_CALLABLE_MODULE_NAME, name, argsArray)
            }.onFailure { PatcherLog.info(it) { "Discord Valenced: failed to emit $name" } }
        }
    }

    override suspend fun callJSMethod(name: String, args: List<Any?>): Any? {
        val callFn = callFunctionOnModule
            ?: error("ValencedBridge not ready: missing callFunctionOnModule")
        val instance = reactInstance?.get()
            ?: error("ValencedBridge not ready: missing ReactInstance")

        val deferred = CompletableDeferred<Any?>()
        synchronized(jsCallableLock) {
            jsCallableReturnQueue.addLast(deferred)
            try {
                callFn.invoke(instance, JS_CALLABLE_MODULE_NAME, name, toNativeObject(args))
            } catch (t: Throwable) {
                jsCallableReturnQueue.remove(deferred)
                throw t
            }
        }
        return deferred.await()
    }

    fun install(context: Context, classLoader: ClassLoader) {
        methods.clear()
        asyncMethods.clear()

        val argumentsClass = classLoader.loadClass("com.facebook.react.bridge.Arguments")
        val readableMapClass = classLoader.loadClass("com.facebook.react.bridge.ReadableMap")
        val promiseClass = classLoader.loadClass("com.facebook.react.bridge.Promise")
        val reactInstanceClass = classLoader.loadClass("com.facebook.react.runtime.ReactInstance")
        val nativeArrayClass = classLoader.loadClass("com.facebook.react.bridge.NativeArray")

        val promiseResolve = promiseClass.getMethod("resolve", Any::class.java)
        makeNativeObject = argumentsClass.getDeclaredMethod("makeNativeObject", Any::class.java).apply {
            isAccessible = true
        }
        readableMapToHashMap = readableMapClass.getMethod("toHashMap")
        argumentsInstance = runCatching { XposedHelpers.getStaticObjectField(argumentsClass, "INSTANCE") }.getOrNull()
        callFunctionOnModule = runCatching {
            reactInstanceClass.getDeclaredMethod(
                "callFunctionOnModule",
                String::class.java,
                String::class.java,
                nativeArrayClass,
            ).apply { isAccessible = true }
        }.getOrNull()

        registerCoreMethods(context)
        registerCacheMethods(context)

        // JS -> native (sync) via RNSVGRenderableManager.getBBox
        runCatching {
            val svgClass = classLoader.loadClass("com.horcrux.svg.RNSVGRenderableManager")
            val getBBox = svgClass.getMethod("getBBox", Double::class.javaObjectType, readableMapClass)
            XposedBridge.hookMethod(
                getBBox,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val callData = param.args.getOrNull(1) ?: return
                        val response = tryDispatchNative(callData) ?: return
                        param.result = runCatching { toNativeObject(response) }.getOrNull()
                    }
                },
            )
        }.onFailure { PatcherLog.info(it) { "Discord Valenced: RNSVGRenderableManager.getBBox unavailable" } }

        // JS -> native (async) via FileReaderModule.readAsDataURL
        runCatching {
            val fileReaderClass = classLoader.loadClass("com.facebook.react.modules.blob.FileReaderModule")
            val readAsDataURL = fileReaderClass.getMethod("readAsDataURL", readableMapClass, promiseClass)
            XposedBridge.hookMethod(
                readAsDataURL,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val callData = param.args.getOrNull(0) ?: return
                        val promiseObj = param.args.getOrNull(1) ?: return
                        val handled = tryDispatchNativeAsync(callData) { response ->
                            promiseResolve.invoke(promiseObj, runCatching { toNativeObject(response) }.getOrNull())
                        }
                        if (handled) param.result = null
                    }
                },
            )
        }.onFailure { PatcherLog.info(it) { "Discord Valenced: FileReaderModule.readAsDataURL unavailable" } }

        // Capture ReactInstance
        XposedBridge.hookAllConstructors(
            reactInstanceClass,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    param.thisObject?.let { reactInstance = WeakReference(it) }
                }
            },
        )
    }

    private fun registerCoreMethods(context: Context) {
        registerMethod("valenced.info") {
            mapOf(
                "name" to DiscordConstants.LOADER_NAME,
                "version" to DiscordValencedUpdater.getVersion(),
            )
        }

        registerMethod("valenced.__callableReturn") { args ->
            @Suppress("UNCHECKED_CAST")
            val data = args.firstOrNull() as? Map<String, Any?> ?: emptyMap()
            val deferred = synchronized(jsCallableLock) { jsCallableReturnQueue.removeFirstOrNull() }
            if (deferred != null) {
                val err = data["error"]
                if (err != null) deferred.completeExceptionally(Error("JS returned error: $err"))
                else deferred.complete(data["result"])
            }
            null
        }

        registerMethod("valenced.app.reload") {
            reloadApp(context)
            null
        }

        registerMethod("valenced.alertError") { args ->
            val message = args.firstOrNull() as? String ?: "Valenced failed to load."
            android.util.Log.e("DiscordValenced", "alertError: $message")
            PatcherLog.error { "Discord Valenced error: $message" }
            Handler(Looper.getMainLooper()).post {
                Toast.makeText(context, "Valenced: $message", Toast.LENGTH_LONG).show()
            }
            null
        }

        registerMethod("valenced.fs.getConstants") {
            mapOf(
                "data" to context.dataDir.absolutePath,
                "files" to context.filesDir.absolutePath,
                "cache" to context.cacheDir.absolutePath,
            )
        }

        registerMethod("valenced.fs.delete") { args ->
            val path = args.firstOrNull() as? String ?: throw IllegalArgumentException("Missing path")
            val file = File(path)
            if (file.isDirectory) file.deleteRecursively() else file.delete()
        }

        registerMethod("valenced.fs.exists") { args ->
            val path = args.firstOrNull() as? String ?: throw IllegalArgumentException("Missing path")
            File(path).exists()
        }

        registerMethod("valenced.fs.read") { args ->
            val path = args.firstOrNull() as? String ?: throw IllegalArgumentException("Missing path")
            val file = File(path)
            if (!file.exists()) throw java.io.FileNotFoundException("No such file: $path")
            if (file.isDirectory) throw IllegalArgumentException("Path is a directory: $path")
            file.bufferedReader().use { it.readText() }
        }

        registerMethod("valenced.fs.write") { args ->
            val path = args.getOrNull(0) as? String ?: throw IllegalArgumentException("Missing path")
            val contents = args.getOrNull(1) as? String ?: throw IllegalArgumentException("Missing contents")
            val file = File(path)
            if (file.isDirectory) throw IllegalArgumentException("Path is a directory: $path")
            file.parentFile?.mkdirs()
            file.writeText(contents)
            null
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun registerCacheMethods(context: Context) {
        val cacheDir = File(context.cacheDir, DiscordConstants.CACHE_DIR).apply { mkdirs() }
        val versionCode = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
        }.getOrDefault(0L)

        val modulesFile = File(cacheDir, "modules.$versionCode")
        val assetsFile = File(cacheDir, "assets.$versionCode")

        registerMethod("valenced.caches.modules.read") { readModulesCache(modulesFile) }
        registerMethod("valenced.caches.modules.write") { args ->
            val blacklist = (args.getOrNull(0) as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() } ?: emptyList()
            val finds = args.getOrNull(1) as? Map<String, Map<String, Double>?> ?: emptyMap()
            writeModulesCache(modulesFile, blacklist, finds)
            null
        }

        registerMethod("valenced.caches.assets.read") { readAssetsCache(assetsFile) }
        registerMethod("valenced.caches.assets.write") { args ->
            val data = args.getOrNull(0) as? Map<String, Map<String, Double>> ?: emptyMap()
            writeAssetsCache(assetsFile, data)
            null
        }
    }

    private fun readModulesCache(file: File): Map<String, Any>? {
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            DataInputStream(BufferedInputStream(AtomicFile(file).openRead())).use { input ->
                val ver = input.readInt()
                if (ver != CACHE_VERSION) return@runCatching null
                val blacklistSize = input.readInt()
                val blacklist = ArrayList<Double>(blacklistSize)
                repeat(blacklistSize) { blacklist.add(input.readInt().toDouble()) }
                val findsSize = input.readInt()
                val finds = HashMap<String, Map<String, Double>?>(findsSize)
                repeat(findsSize) {
                    val filter = input.readUTF()
                    if (!input.readBoolean()) {
                        finds[filter] = null
                    } else {
                        val matchCount = input.readInt()
                        val matches = HashMap<String, Double>(matchCount)
                        repeat(matchCount) {
                            matches[input.readInt().toString()] = input.readInt().toDouble()
                        }
                        finds[filter] = matches
                    }
                }
                mapOf("blacklist" to blacklist, "finds" to finds, "version" to CACHE_VERSION)
            }
        }.onFailure { file.delete() }.getOrNull()
    }

    private fun writeModulesCache(file: File, blacklist: List<Double>, finds: Map<String, Map<String, Double>?>) {
        val atomic = AtomicFile(file)
        var fos: FileOutputStream? = null
        try {
            fos = atomic.startWrite()
            val out = DataOutputStream(BufferedOutputStream(fos))
            out.writeInt(CACHE_VERSION)
            out.writeInt(blacklist.size)
            for (n in blacklist) out.writeInt(n.toInt())
            out.writeInt(finds.size)
            for ((filter, matches) in finds) {
                out.writeUTF(filter)
                if (matches == null) {
                    out.writeBoolean(false)
                } else {
                    out.writeBoolean(true)
                    out.writeInt(matches.size)
                    for ((id, flag) in matches) {
                        out.writeInt(id.toDouble().toInt())
                        out.writeInt(flag.toInt())
                    }
                }
            }
            out.flush()
            atomic.finishWrite(fos)
        } catch (t: Throwable) {
            if (fos != null) atomic.failWrite(fos)
            PatcherLog.info(t) { "Discord Valenced: failed to save modules cache" }
        }
    }

    private fun readAssetsCache(file: File): Map<String, Any>? {
        if (!file.exists() || file.length() <= 0L) return null
        return runCatching {
            DataInputStream(BufferedInputStream(AtomicFile(file).openRead())).use { input ->
                val ver = input.readInt()
                if (ver != ASSETS_CACHE_VERSION) return@runCatching null
                val count = input.readInt()
                val data = HashMap<String, Map<String, Double>>(count)
                repeat(count) {
                    val name = input.readUTF()
                    val innerCount = input.readInt()
                    val inner = HashMap<String, Double>(innerCount)
                    repeat(innerCount) {
                        inner[input.readUTF()] = input.readInt().toDouble()
                    }
                    data[name] = inner
                }
                mapOf("data" to data, "version" to ASSETS_CACHE_VERSION)
            }
        }.onFailure { file.delete() }.getOrNull()
    }

    private fun writeAssetsCache(file: File, data: Map<String, Map<String, Double>>) {
        val atomic = AtomicFile(file)
        var fos: FileOutputStream? = null
        try {
            fos = atomic.startWrite()
            val out = DataOutputStream(BufferedOutputStream(fos))
            out.writeInt(ASSETS_CACHE_VERSION)
            out.writeInt(data.size)
            for ((name, inner) in data) {
                out.writeUTF(name)
                out.writeInt(inner.size)
                for ((k, v) in inner) {
                    out.writeUTF(k)
                    out.writeInt(v.toInt())
                }
            }
            out.flush()
            atomic.finishWrite(fos)
        } catch (t: Throwable) {
            if (fos != null) atomic.failWrite(fos)
            PatcherLog.info(t) { "Discord Valenced: failed to save assets cache" }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun tryDispatchNative(rawCallData: Any): Map<String, Any?>? {
        val hm = readableMapToHashMap?.invoke(rawCallData) as? HashMap<String, Any?> ?: return null
        val callData = hm[NATIVE_CALL_DATA_KEY] as? HashMap<String, Any?> ?: return null
        return try {
            val name = callData[NATIVE_METHOD_NAME_KEY] as? String
                ?: throw Error("Invalid native bridge call data")
            val handler = methods[name] ?: throw Error(
                if (asyncMethods.containsKey(name)) "Native bridge method is async-only: $name"
                else "Native bridge method not registered: $name",
            )
            val args = callData[NATIVE_METHOD_ARGS_KEY] as? List<Any?>
                ?: throw Error("Invalid native bridge args (expected List)")
            mapOf("result" to toNativeObject(handler(args)))
        } catch (t: Throwable) {
            mapOf("error" to t.stackTraceToString())
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun tryDispatchNativeAsync(rawCallData: Any, complete: (Map<String, Any?>) -> Unit): Boolean {
        val hm = readableMapToHashMap?.invoke(rawCallData) as? HashMap<String, Any?> ?: return false
        val callData = hm[NATIVE_CALL_DATA_KEY] as? HashMap<String, Any?> ?: return false
        try {
            val name = callData[NATIVE_METHOD_NAME_KEY] as? String
                ?: throw Error("Invalid native bridge call data")
            val args = callData[NATIVE_METHOD_ARGS_KEY] as? List<Any?>
                ?: throw Error("Invalid native bridge args (expected List)")

            val asyncHandler = asyncMethods[name]
            if (asyncHandler != null) {
                dispatchScope.launch {
                    val response = try {
                        mapOf("result" to toNativeObject(asyncHandler(args)))
                    } catch (t: Throwable) {
                        mapOf("error" to t.stackTraceToString())
                    }
                    runCatching { complete(response) }
                        .onFailure { PatcherLog.info(it) { "Discord Valenced: async reply failed for $name" } }
                }
            } else {
                val handler = methods[name] ?: throw Error("Native bridge method not registered: $name")
                complete(mapOf("result" to toNativeObject(handler(args))))
            }
        } catch (t: Throwable) {
            complete(mapOf("error" to t.stackTraceToString()))
        }
        return true
    }

    private fun sanitizeForNative(value: Any?): Any? = when (value) {
        null, Unit -> null
        is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else value.toDouble()
        is Float -> value.toDouble()
        is Short, is Byte -> (value as Number).toInt()
        is Map<*, *> -> value.entries.associate { (k, v) -> k.toString() to sanitizeForNative(v) }
        is Iterable<*> -> value.map { sanitizeForNative(it) }
        is Array<*> -> value.map { sanitizeForNative(it) }
        else -> value
    }

    private fun toNativeObject(value: Any?): Any? {
        val v = sanitizeForNative(value)
        val method = makeNativeObject ?: return v
        return method.invoke(argumentsInstance, v)
    }

    private fun reloadApp(context: Context) {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage(context.packageName) ?: return
        val component = intent.component ?: return
        val mainIntent = Intent.makeRestartActivityTask(component)
        Handler(Looper.getMainLooper()).post {
            runCatching { context.startActivity(mainIntent) }
            Runtime.getRuntime().exit(0)
        }
    }
}
