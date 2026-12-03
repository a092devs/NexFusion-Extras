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
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

private fun isMainProcess(packageName: String): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        return Application.getProcessName() == packageName
    }
    return true
}

val DiscordRevengeLoader = patch(
    name = "Revenge Loader",
    description = "Loads the Revenge client mod bundle into Discord with bridge, filesystem, and cache support.",
    use = false,
) {
    if (!isMainProcess(appContext.packageName)) return@patch

    DiscordRevengeBridge.install(appContext, classLoader)
    DiscordRevengeUpdater.startAsyncDownload(appContext)

    val delegateClass = XposedHelpers.findClassIfExists(
        $$"com.facebook.react.runtime.ReactInstance$loadJSBundle$1",
        classLoader,
    ) ?: runCatching { ::jsBundleLoaderDelegateMethod.method.declaringClass }.getOrNull()

    if (delegateClass == null) {
        PatcherLog.info { "Discord Revenge: unable to find JSBundleLoaderDelegate" }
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
        PatcherLog.info { "Discord Revenge: loadScriptFromFile missing on ${delegateClass.name}" }
        return@patch
    }

    val injected = AtomicBoolean(false)
    val injectBeforeBundle = object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            if (!injected.compareAndSet(false, true)) return
            val thisObj = param.thisObject ?: return
            val sync = param.args.getOrNull(2) ?: false
            val expectedHbcVersion = detectExpectedHermesVersion(param.args)
            injectRevengeScripts(thisObj, loadFromFile, sync, expectedHbcVersion)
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
            val file = java.io.File(first.removePrefix("file://"))
            if (!file.isFile) return@runCatching null
            file.inputStream().use { it.read(header) }
        }
        else -> -1
    }
    parseHermesVersion(header, read)
}.getOrNull()

private fun readHermesBytecodeVersion(file: java.io.File): Int? = runCatching {
    if (!file.isFile || file.length() < 12L) return@runCatching null
    val header = ByteArray(12)
    val read = file.inputStream().use { it.read(header) }
    parseHermesVersion(header, read)
}.getOrNull()

private fun injectRevengeScripts(delegate: Any, loadFromFile: Method, loadSync: Any, expectedHbcVersion: Int?) {
    val (preloads, mainBundle) = DiscordRevengeUpdater.awaitBundleAndGetPaths()
    val payloadPreload = runCatching { DiscordRevengeUpdater.writePayloadPreload() }.getOrNull()
    payloadPreload?.let {
        XposedBridge.invokeOriginalMethod(loadFromFile, delegate, arrayOf(it.absolutePath, it.absolutePath, loadSync))
    }
    for (file in preloads) {
        if (file.name == payloadPreload?.name) continue
        val hbcVer = readHermesBytecodeVersion(file)
        if (expectedHbcVersion != null && hbcVer != null && hbcVer != expectedHbcVersion) {
            PatcherLog.info {
                "Discord Revenge: skipping incompatible Hermes bytecode preload ${file.name} (got $hbcVer, expected $expectedHbcVersion)"
            }
            continue
        }
        runCatching {
            XposedBridge.invokeOriginalMethod(loadFromFile, delegate, arrayOf(file.absolutePath, file.absolutePath, loadSync))
        }
    }
    if (mainBundle != null) {
        val hbcVer = readHermesBytecodeVersion(mainBundle)
        if (expectedHbcVersion != null && hbcVer != null && hbcVer != expectedHbcVersion) {
            PatcherLog.info {
                "Discord Revenge: skipping incompatible Hermes bytecode main bundle ${mainBundle.name} (got $hbcVer, expected $expectedHbcVersion)"
            }
        } else {
            XposedBridge.invokeOriginalMethod(loadFromFile, delegate, arrayOf(mainBundle.absolutePath, mainBundle.absolutePath, loadSync))
        }
    }
}

val DiscordThemes = patch(
    name = "Revenge Themes",
    description = "Enables custom Discord themes via Revenge (current-theme.json).",
    use = false,
) {
    if (!isMainProcess(appContext.packageName)) return@patch
    DiscordAppearance.installThemes(appContext, classLoader)
}

val DiscordFonts = patch(
    name = "Revenge Fonts",
    description = "Enables custom Discord fonts via Revenge (fonts.json).",
    use = false,
) {
    if (!isMainProcess(appContext.packageName)) return@patch
    DiscordAppearance.installFonts(appContext, classLoader)
}

val DiscordSysColors = patch(
    name = "Revenge System Colors",
    description = "Exposes Android 12+ Material You dynamic colors to Revenge themes.",
    use = false,
) {
    if (!isMainProcess(appContext.packageName)) return@patch
    DiscordAppearance.installSysColors(appContext)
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
    XposedBridge.hookMethod(getId, object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            if (param.args.getOrNull(2) == hostPkg) {
                param.args[2] = DiscordConstants.TARGET_PACKAGE
            }
        }
    })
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
    XposedBridge.hookMethod(method, object : XC_MethodHook() {
        override fun beforeHookedMethod(param: MethodHookParam) {
            param.result = true
        }
    })
}

val DiscordPatches = arrayOf(
    DiscordRevengeLoader,
    DiscordThemes,
    DiscordFonts,
    DiscordSysColors,
    DiscordFixResources,
    DiscordDevSupport,
)
