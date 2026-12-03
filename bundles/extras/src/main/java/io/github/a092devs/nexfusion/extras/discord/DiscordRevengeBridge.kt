package io.github.a092devs.nexfusion.extras.discord

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

internal typealias BridgeMethodHandler = (args: List<Any?>) -> Any?

/**
 * Port of `RevengeBridgeSupport`, `AdditionalBridgeMethods`, and `Caches` from `revenge-xposed` (GPL-3.0).
 * Bridges JavaScript calls from the Revenge bundle to native Android filesystem, cache, and app helpers.
 */
internal object DiscordRevengeBridge {
    private const val NATIVE_CALL_DATA_KEY = "revenge"
    private const val NATIVE_METHOD_NAME_KEY = "method"
    private const val NATIVE_METHOD_ARGS_KEY = "args"

    private val methods = ConcurrentHashMap<String, BridgeMethodHandler>()
    private val asyncExecutor = Executors.newCachedThreadPool()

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

    fun registerMethod(name: String, handler: BridgeMethodHandler) {
        methods[name] = handler
    }

    fun install(context: Context, classLoader: ClassLoader) {
        methods.clear()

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
            XposedBridge.hookMethod(getBBox, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val callData = param.args.getOrNull(1) ?: return
                    val response = tryDispatchNative(callData) ?: return
                    param.result = runCatching { toNativeObject(response) }.getOrNull()
                }
            })
        }.onFailure { PatcherLog.info(it) { "Discord: RNSVGRenderableManager.getBBox unavailable" } }

        // JS -> native (async) via FileReaderModule.readAsDataURL
        runCatching {
            val fileReaderClass = classLoader.loadClass("com.facebook.react.modules.blob.FileReaderModule")
            val readAsDataURL = fileReaderClass.getMethod("readAsDataURL", readableMapClass, promiseClass)
            XposedBridge.hookMethod(readAsDataURL, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val callData = param.args.getOrNull(0) ?: return
                    val promiseObj = param.args.getOrNull(1) ?: return
                    val handled = tryDispatchNativeAsync(callData) { response ->
                        promiseResolve.invoke(promiseObj, runCatching { toNativeObject(response) }.getOrNull())
                    }
                    if (handled) param.result = null
                }
            })
        }.onFailure { PatcherLog.info(it) { "Discord: FileReaderModule.readAsDataURL unavailable" } }

        // Capture ReactInstance
        XposedBridge.hookAllConstructors(reactInstanceClass, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                param.thisObject?.let { reactInstance = WeakReference(it) }
            }
        })
    }

    private fun registerCoreMethods(context: Context) {
        registerMethod("revenge.info") {
            mapOf(
                "name" to DiscordConstants.LOADER_NAME,
                "version" to DiscordConstants.LOADER_VERSION,
            )
        }

        registerMethod("revenge.app.reload") {
            reloadApp(context)
            null
        }

        registerMethod("revenge.fs.getConstants") {
            mapOf(
                "data" to context.dataDir.absolutePath,
                "files" to context.filesDir.absolutePath,
                "cache" to context.cacheDir.absolutePath,
            )
        }

        registerMethod("revenge.fs.delete") { args ->
            val path = args.firstOrNull() as? String ?: throw IllegalArgumentException("Missing path")
            val file = File(path)
            if (file.isDirectory) file.deleteRecursively() else file.delete()
        }

        registerMethod("revenge.fs.exists") { args ->
            val path = args.firstOrNull() as? String ?: throw IllegalArgumentException("Missing path")
            File(path).exists()
        }

        registerMethod("revenge.fs.read") { args ->
            val path = args.firstOrNull() as? String ?: throw IllegalArgumentException("Missing path")
            val file = File(path)
            if (!file.exists()) throw java.io.FileNotFoundException("File not found: $path")
            if (file.isDirectory) throw IllegalArgumentException("Path is a directory: $path")
            file.bufferedReader().use { it.readText() }
        }

        registerMethod("revenge.fs.write") { args ->
            val path = args.getOrNull(0) as? String ?: throw IllegalArgumentException("Missing path")
            val contents = args.getOrNull(1) as? String ?: ""
            val file = File(path)
            if (file.isDirectory) throw IllegalArgumentException("Path is a directory: $path")
            file.parentFile?.mkdirs()
            file.writeText(contents)
            null
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun registerCacheMethods(context: Context) {
        val cacheDir = File(context.cacheDir, "revenge").apply { mkdirs() }
        val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
        } else {
            @Suppress("DEPRECATION")
            context.packageManager.getPackageInfo(context.packageName, 0).versionCode.toLong()
        }

        val modulesCacheFile = File(cacheDir, "modules.$versionCode")
        val assetsCacheFile = File(cacheDir, "assets.$versionCode")
        var modulesCache: Map<String, Any?>? = null
        var assetsCache: Map<String, Double>? = null

        registerMethod("revenge.caches.modules.read") {
            modulesCache ?: readModulesCache(modulesCacheFile)?.also { modulesCache = it }
        }

        registerMethod("revenge.caches.modules.write") { args ->
            val blacklist = (args.getOrNull(0) as? List<*>)?.mapNotNull { (it as? Number)?.toDouble() } ?: emptyList()
            val finds = (args.getOrNull(1) as? Map<*, *>)?.entries?.associate { (k, v) ->
                val inner = (v as? Map<*, *>)?.entries?.associate { (ik, iv) ->
                    ik.toString() to ((iv as? Number)?.toDouble() ?: 0.0)
                }
                k.toString() to inner
            } ?: emptyMap()
            val map = mapOf("blacklist" to blacklist, "finds" to finds)
            modulesCache = map
            writeModulesCache(modulesCacheFile, blacklist, finds)
            null
        }

        registerMethod("revenge.caches.assets.read") {
            assetsCache ?: readAssetsCache(assetsCacheFile)?.also { assetsCache = it }
        }

        registerMethod("revenge.caches.assets.write") { args ->
            val raw = args.getOrNull(0) as? Map<*, *> ?: emptyMap<String, Double>()
            val map = raw.entries.associate { (k, v) -> k.toString() to ((v as? Number)?.toDouble() ?: 0.0) }
            assetsCache = map
            writeAssetsCache(assetsCacheFile, map)
            null
        }
    }

    private fun readModulesCache(file: File): Map<String, Any?>? {
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            DataInputStream(FileInputStream(file).buffered()).use { dis ->
                val blSize = dis.readInt()
                val blacklist = ArrayList<Double>(blSize)
                repeat(blSize) { blacklist.add(dis.readDouble()) }
                val findsSize = dis.readInt()
                val finds = HashMap<String, Map<String, Double>?>(findsSize)
                repeat(findsSize) {
                    val key = dis.readUTF()
                    val hasVal = dis.readBoolean()
                    if (!hasVal) {
                        finds[key] = null
                    } else {
                        val innerSize = dis.readInt()
                        val inner = HashMap<String, Double>(innerSize)
                        repeat(innerSize) { inner[dis.readUTF()] = dis.readDouble() }
                        finds[key] = inner
                    }
                }
                mapOf("blacklist" to blacklist, "finds" to finds)
            }
        }.getOrNull()
    }

    private fun writeModulesCache(file: File, blacklist: List<Double>, finds: Map<String, Map<String, Double>?>) {
        runCatching {
            file.parentFile?.mkdirs()
            DataOutputStream(FileOutputStream(file).buffered()).use { dos ->
                dos.writeInt(blacklist.size)
                for (id in blacklist) dos.writeDouble(id)
                dos.writeInt(finds.size)
                for ((k, v) in finds) {
                    dos.writeUTF(k)
                    dos.writeBoolean(v != null)
                    if (v != null) {
                        dos.writeInt(v.size)
                        for ((ik, iv) in v) {
                            dos.writeUTF(ik)
                            dos.writeDouble(iv)
                        }
                    }
                }
            }
        }
    }

    private fun readAssetsCache(file: File): Map<String, Double>? {
        if (!file.exists() || file.length() == 0L) return null
        return runCatching {
            DataInputStream(FileInputStream(file).buffered()).use { dis ->
                val size = dis.readInt()
                val map = HashMap<String, Double>(size)
                repeat(size) { map[dis.readUTF()] = dis.readDouble() }
                map
            }
        }.getOrNull()
    }

    private fun writeAssetsCache(file: File, assets: Map<String, Double>) {
        runCatching {
            file.parentFile?.mkdirs()
            DataOutputStream(FileOutputStream(file).buffered()).use { dos ->
                dos.writeInt(assets.size)
                for ((k, v) in assets) {
                    dos.writeUTF(k)
                    dos.writeDouble(v)
                }
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun tryDispatchNative(rawCallData: Any): Map<String, Any?>? {
        val hm = readableMapToHashMap?.invoke(rawCallData) as? HashMap<String, Any?> ?: return null
        val callData = hm[NATIVE_CALL_DATA_KEY] as? HashMap<String, Any?> ?: return null
        return try {
            val name = callData[NATIVE_METHOD_NAME_KEY] as? String
                ?: throw Error("Invalid native bridge call data")
            val handler = methods[name] ?: throw Error("Native bridge method not registered: $name")
            val args = callData[NATIVE_METHOD_ARGS_KEY] as? List<Any?>
                ?: throw Error("Invalid native bridge args (expected List)")
            val res = handler(args)
            mapOf("result" to if (res == Unit) null else res)
        } catch (t: Throwable) {
            mapOf("error" to t.stackTraceToString())
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun tryDispatchNativeAsync(rawCallData: Any, complete: (Map<String, Any?>) -> Unit): Boolean {
        val hm = readableMapToHashMap?.invoke(rawCallData) as? HashMap<String, Any?> ?: return false
        val callData = hm[NATIVE_CALL_DATA_KEY] as? HashMap<String, Any?> ?: return false
        asyncExecutor.execute {
            val response = try {
                val name = callData[NATIVE_METHOD_NAME_KEY] as? String
                    ?: throw Error("Invalid native bridge call data")
                val handler = methods[name] ?: throw Error("Native bridge method not registered: $name")
                val args = callData[NATIVE_METHOD_ARGS_KEY] as? List<Any?>
                    ?: throw Error("Invalid native bridge args (expected List)")
                val res = handler(args)
                mapOf("result" to if (res == Unit) null else res)
            } catch (t: Throwable) {
                mapOf("error" to t.stackTraceToString())
            }
            runCatching { complete(response) }
        }
        return true
    }

    private fun toNativeObject(value: Any?): Any? {
        val fn = makeNativeObject ?: return value
        return fn.invoke(argumentsInstance, if (value == Unit) null else value)
    }

    private fun reloadApp(context: Context) {
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        Runtime.getRuntime().exit(0)
    }
}
