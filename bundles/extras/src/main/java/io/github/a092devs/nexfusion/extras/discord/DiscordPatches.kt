// Integrates Valenced/valenced (GPL-3.0).
// https://github.com/Valenced/valenced
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.discord

import android.app.Application
import android.content.res.AssetManager
import android.content.res.Resources
import android.os.Build
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.patch
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

private fun isMainProcess(packageName: String): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return Application.getProcessName() == packageName
    }
    return true
}

val DiscordValencedLoader = patch(
    name = "Valenced Loader",
    description = "Loads the Valenced client mod bundle into Discord with bridge, plugin repository, filesystem, and cache support.",
    use = false,
) {
    if (!isMainProcess(appContext.packageName)) return@patch

    DiscordValencedBridge.install(appContext, classLoader)
    DiscordValencedPlugins.install(appContext, classLoader)
    DiscordValencedUpdater.startAsyncDownload(appContext)

    val delegateClass = XposedHelpers.findClassIfExists(
        $$"com.facebook.react.runtime.ReactInstance$loadJSBundle$1",
        classLoader,
    ) ?: runCatching { ::jsBundleLoaderDelegateMethod.method.declaringClass }.getOrNull()

    if (delegateClass == null) {
        PatcherLog.info { "Discord Valenced: unable to find JSBundleLoaderDelegate" }
        return@patch
    }

    val loadFromAssets = runCatching {
        delegateClass.getDeclaredMethod(
            "loadScriptFromAssets",
            AssetManager::class.java,
            String::class.java,
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }
    }.getOrNull()

    val loadFromFile = runCatching {
        delegateClass.getDeclaredMethod(
            "loadScriptFromFile",
            String::class.java,
            String::class.java,
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }
    }.getOrNull()

    if (loadFromFile == null) {
        PatcherLog.info { "Discord Valenced: loadScriptFromFile missing on ${delegateClass.name}" }
        return@patch
    }

    val injected = AtomicBoolean(false)
    val injectBeforeBundle = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            if (!injected.compareAndSet(false, true)) return
            val thisObj = param.thisObject ?: return
            val sync = param.args.getOrNull(2) ?: false
            val expectedHbcVersion = detectExpectedHermesVersion(param.args)
            injectValencedBundle(thisObj, loadFromFile, sync, expectedHbcVersion)
        }
    }

    XposedBridge.hookMethod(loadFromFile, injectBeforeBundle)
    if (loadFromAssets != null) {
        XposedBridge.hookMethod(loadFromAssets, injectBeforeBundle)
    }
}

private val HERMES_MAGIC = byteArrayOf(
    0xC6.toByte(), 0x1F, 0xBC.toByte(), 0x03,
    0xC1.toByte(), 0x03, 0x19, 0x1F,
)

private fun parseHermesVersion(header: ByteArray, length: Int): Int? {
    if (length < 12) return null
    for (i in HERMES_MAGIC.indices) {
        if (header[i] != HERMES_MAGIC[i]) return null
    }
    return (header[8].toInt() and 0xFF) or
        ((header[9].toInt() and 0xFF) shl 8) or
        ((header[10].toInt() and 0xFF) shl 16) or
        ((header[11].toInt() and 0xFF) shl 24)
}

private fun detectExpectedHermesVersion(args: Array<Any?>?): Int? = runCatching {
    val first = args?.getOrNull(0)
    val second = args?.getOrNull(1) as? String ?: return@runCatching null
    val header = ByteArray(12)
    val read = when (first) {
        is AssetManager -> {
            val assetPath = second.removePrefix("assets://")
            first.open(assetPath).use { it.read(header) }
        }
        is String -> {
            val file = File(first.removePrefix("file://"))
            if (!file.isFile) return@runCatching null
            file.inputStream().use { it.read(header) }
        }
        else -> -1
    }
    parseHermesVersion(header, read)
}.getOrNull()

private fun readHermesBytecodeVersion(file: File): Int? = runCatching {
    if (!file.isFile || file.length() < 12L) return@runCatching null
    val header = ByteArray(12)
    val read = file.inputStream().use { it.read(header) }
    parseHermesVersion(header, read)
}.getOrNull()

private fun injectValencedBundle(delegate: Any, loadFromFile: Method, loadSync: Any, expectedHbcVersion: Int?) {
    val mainBundle = DiscordValencedUpdater.awaitBundle() ?: run {
        PatcherLog.info { "Discord Valenced: bundle not available yet" }
        return
    }
    val hbcVer = readHermesBytecodeVersion(mainBundle)
    if (expectedHbcVersion != null && hbcVer != null && hbcVer != expectedHbcVersion) {
        PatcherLog.info {
            "Discord Valenced: skipping incompatible Hermes bytecode bundle ${mainBundle.name} (got $hbcVer, expected $expectedHbcVersion)"
        }
        return
    }
    XposedBridge.invokeOriginalMethod(
        loadFromFile,
        delegate,
        arrayOf(mainBundle.absolutePath, mainBundle.absolutePath, loadSync),
    )
}

val DiscordFixResources = patch(
    name = "Fix Repackaged Resources",
    description = "Rewrites Resources.getIdentifier package lookups to com.discord when Discord is repackaged.",
    use = false,
) {
    val hostPkg = appContext.packageName
    if (hostPkg == DiscordConstants.TARGET_PACKAGE) return@patch

    val getId = Resources::class.java.getMethod(
        "getIdentifier",
        String::class.java,
        String::class.java,
        String::class.java,
    )
    XposedBridge.hookMethod(
        getId,
        object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (param.args.getOrNull(2) == hostPkg) {
                    param.args[2] = DiscordConstants.TARGET_PACKAGE
                }
            }
        },
    )
}

val DiscordDevSupport = patch(
    name = "Enable Developer Support",
    description = "Enables React Native developer support in Discord.",
    use = false,
) {
    if (!isMainProcess(appContext.packageName)) return@patch
    val hostClass = XposedHelpers.findClassIfExists("com.discord.bridge.DCDReactNativeHost", classLoader) ?: return@patch
    val method = hostClass.declaredMethods.firstOrNull { it.name == "getUseDeveloperSupport" } ?: return@patch
    method.isAccessible = true
    XposedBridge.hookMethod(
        method,
        object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.result = true
            }
        },
    )
}

val DiscordPatches = arrayOf(
    DiscordValencedLoader,
    DiscordFixResources,
    DiscordDevSupport,
)
