package io.github.a092devs.nexfusion.extras.jiohotstar

import android.app.Activity
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.SurfaceView
import android.view.Window
import android.view.WindowManager
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.jiohotstar.fingerprints.abConfig_getUseSecureViewMethod
import io.github.a092devs.nexfusion.extras.jiohotstar.fingerprints.downloadInfo_getIsPremiumMethod
import io.github.a092devs.nexfusion.extras.jiohotstar.fingerprints.hdr_isDolbyVisionSupportedMethod
import io.github.a092devs.nexfusion.extras.jiohotstar.fingerprints.jiohotstar_signatureCheckMethod
import io.github.a092devs.nexfusion.extras.jiohotstar.fingerprints.liveAdsManager_processMethod
import io.github.a092devs.nexfusion.extras.jiohotstar.fingerprints.myPageData_getIsSubscribedMethod
import io.github.a092devs.nexfusion.extras.jiohotstar.fingerprints.sgaiPrefetcher_getAdMethod
import io.github.a092devs.nexfusion.extras.jiohotstar.fingerprints.watchLiveAdsViewModel_initMethod
import io.github.a092devs.nexfusion.patch

val PremiumUnlockPatch = patch(
    name = "Premium unlock",
    description = "Unlocks JioHotstar client-side subscription and premium download entitlements.",
    use = false,
) {
    runCatching {
        val returnTrue = XC_MethodReplacement.returnConstant(true)
        myPageData_getIsSubscribedMethod.hookMethod(returnTrue)
        downloadInfo_getIsPremiumMethod.hookMethod(returnTrue)
        PatcherLog.info { "JioHotstar: Premium unlock hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "JioHotstar: Premium unlock hook failed" }
    }
}

val RemoveAdsPatch = patch(
    name = "Remove ads",
    description = "Blocks JioHotstar live ads, SGAI prefetcher, and ad-cue processing.",
    use = false,
) {
    runCatching {
        val returnNull = XC_MethodReplacement.returnConstant(null)
        watchLiveAdsViewModel_initMethod.hookMethod(returnNull)
        sgaiPrefetcher_getAdMethod.hookMethod(returnNull)
        liveAdsManager_processMethod.hookMethod(returnNull)
        PatcherLog.info { "JioHotstar: Remove ads hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "JioHotstar: Remove ads hook failed" }
    }
}

val EnableScreenshotsPatch = patch(
    name = "Enable screenshots",
    description = "Disables FLAG_SECURE and SurfaceView secure flag restrictions for screenshots and screen recording.",
    use = false,
) {
    runCatching {
        abConfig_getUseSecureViewMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        XposedHelpers.findAndHookMethod(
            Window::class.java,
            "setFlags",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val flags = param.args[0] as Int
                    val mask = param.args[1] as Int
                    param.args[0] = flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
                    param.args[1] = mask and WindowManager.LayoutParams.FLAG_SECURE.inv()
                }
            },
        )
        XposedHelpers.findAndHookMethod(
            SurfaceView::class.java,
            "setSecure",
            Boolean::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.args[0] = false
                }
            },
        )
        PatcherLog.info { "JioHotstar: Enable screenshots hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "JioHotstar: Enable screenshots hook failed" }
    }
}

val ForceHDR10Patch = patch(
    name = "Force HDR10",
    description = "Forces Dolby Vision / HDR10 support check to return true.",
    use = false,
) {
    runCatching {
        hdr_isDolbyVisionSupportedMethod.hookMethod(XC_MethodReplacement.returnConstant(true))
        PatcherLog.info { "JioHotstar: Force HDR10 hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "JioHotstar: Force HDR10 hook failed" }
    }
}

val BypassSignatureCheckPatch = patch(
    name = "Bypass signature check",
    description = "Bypasses JioHotstar app signature verification to allow API access.",
    use = false,
) {
    runCatching {
        jiohotstar_signatureCheckMethod.hookMethod(XC_MethodReplacement.returnConstant("GnwgdTsKCP54v02ZSST5iA"))
        PatcherLog.info { "JioHotstar: Bypass signature check hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "JioHotstar: Bypass signature check hook failed" }
    }
}

val EnableScreenMirroringPatch = patch(
    name = "Enable screen mirroring",
    description = "Bypasses external display detection so screen mirroring and casting are not blocked.",
    use = false,
) {
    runCatching {
        XposedBridge.hookAllMethods(
            DisplayManager::class.java,
            "getDisplays",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val displays = param.result as? Array<*> ?: return
                    if (displays.size > 1 && param.args.isEmpty()) {
                        val first = displays[0] as? Display ?: return
                        param.result = arrayOf(first)
                    }
                }
            },
        )
        PatcherLog.info { "JioHotstar: Enable screen mirroring hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "JioHotstar: Enable screen mirroring hook failed" }
    }
}

val DisableNotificationPromptPatch = patch(
    name = "Disable notification permission prompt",
    description = "Prevents JioHotstar from requesting POST_NOTIFICATIONS runtime permission.",
    use = false,
) {
    runCatching {
        XposedBridge.hookAllMethods(
            Activity::class.java,
            "requestPermissions",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val perms = param.args.getOrNull(0) as? Array<*> ?: return
                    if (perms.any { it == "android.permission.POST_NOTIFICATIONS" }) {
                        val filtered = perms.filter { it != "android.permission.POST_NOTIFICATIONS" }
                            .mapNotNull { it as? String }
                            .toTypedArray()
                        if (filtered.isEmpty()) {
                            param.result = null
                        } else {
                            param.args[0] = filtered
                        }
                    }
                }
            },
        )
        PatcherLog.info { "JioHotstar: Disable notification permission prompt hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "JioHotstar: Disable notification permission prompt hook failed" }
    }
}

val ProxyStateBypassPatch = patch(
    name = "Bypass proxy/VPN security block",
    description = "Stops the network security block screen when JioHotstar detects a VPN or proxy.",
    use = false,
) {
    runCatching {
        val targetClasses = listOf(
            "com.hotstar.persistencestore.impl.data.remote.ProxyStateInterceptor\$intercept\$2\$1",
            "com.hotstar.persistencestore.impl.PersistenceStoreImpl\$launchEnrichServiceRefreshment\$1",
            "com.hotstar.persistencestore.impl.PersistenceStoreImpl\$launchLocationServiceRefreshment\$1",
        )
        var hooked = 0
        for (clsName in targetClasses) {
            val cls = XposedHelpers.findClassIfExists(clsName, classLoader) ?: continue
            val m = cls.declaredMethods.firstOrNull {
                it.name == "invokeSuspend" && it.parameterCount == 1
            } ?: continue
            XposedBridge.hookMethod(
                m,
                object : XC_MethodReplacement() {
                    override fun replaceHookedMethod(param: MethodHookParam): Any? {
                        val unitCls = runCatching {
                            XposedHelpers.findClass("kotlin.Unit", cls.classLoader)
                        }.getOrNull()
                        return if (unitCls != null) {
                            runCatching { XposedHelpers.getStaticObjectField(unitCls, "INSTANCE") }.getOrNull() ?: Unit
                        } else {
                            Unit
                        }
                    }
                },
            )
            hooked++
        }
        if (hooked > 0) {
            PatcherLog.info { "JioHotstar: Proxy/VPN security bypass hooks registered ($hooked)" }
        }
    }.onFailure {
        PatcherLog.error(it) { "JioHotstar: Proxy/VPN security bypass hook failed" }
    }
}

val SpoofSecurityStatePatch = patch(
    name = "Spoof security state",
    description = "Reports clean root, VPN, proxy, debugger, and port checks to JioHotstar.",
    use = false,
) {
    runCatching {
        val lazyChecks = listOf(
            "com.hotstar.securityLib.AppSuiteType\$vpnEnabled\$2",
            "com.hotstar.securityLib.AppSuiteType\$proxyEnabled\$2",
            "com.hotstar.securityLib.AppSuiteType\$debuggerAttached\$2",
            "com.hotstar.securityLib.AppSuiteType\$fileExists\$2",
            "com.hotstar.securityLib.AppSuiteType\$portOpened\$2",
        )
        var hooked = 0
        val returnFalse = XC_MethodReplacement.returnConstant(java.lang.Boolean.FALSE)
        for (clsName in lazyChecks) {
            val cls = XposedHelpers.findClassIfExists(clsName, classLoader) ?: continue
            val m = cls.declaredMethods.firstOrNull {
                it.name == "invoke" && it.parameterCount == 0
            } ?: continue
            XposedBridge.hookMethod(m, returnFalse)
            hooked++
        }
        val rootedCls = XposedHelpers.findClassIfExists(
            "com.hotstar.securityLib.AppSuiteImpl\$getIsRooted\$1",
            classLoader,
        )
        val rootedMethod = rootedCls?.declaredMethods?.firstOrNull {
            it.name == "invokeSuspend" && it.parameterCount == 1
        }
        if (rootedMethod != null) {
            XposedBridge.hookMethod(rootedMethod, returnFalse)
            hooked++
        }
        if (hooked > 0) {
            PatcherLog.info { "JioHotstar: Spoof security state hooks registered ($hooked)" }
        }
    }.onFailure {
        PatcherLog.error(it) { "JioHotstar: Spoof security state hook failed" }
    }
}

val JioHotstarPatches = arrayOf(
    PremiumUnlockPatch,
    RemoveAdsPatch,
    EnableScreenshotsPatch,
    ForceHDR10Patch,
    BypassSignatureCheckPatch,
    EnableScreenMirroringPatch,
    DisableNotificationPromptPatch,
    ProxyStateBypassPatch,
    SpoofSecurityStatePatch,
)
