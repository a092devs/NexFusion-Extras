package io.github.a092devs.nexfusion.extras.common

import android.app.Activity
import android.media.MediaDrm
import android.os.Build
import android.view.SurfaceView
import android.view.Window
import android.view.WindowManager
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers

/**
 * Installs runtime screenshot / screen-recording bypass hooks (FLAG_SECURE, SurfaceView.setSecure,
 * SurfaceControl.Transaction.setSecure, WindowManagerGlobal, Android 14+ screen capture detection,
 * and optional Widevine L1 -> L3 fallback so SurfaceFlinger does not black out DRM video frames).
 */
internal fun installScreenshotBypass(
    tag: String,
    classLoader: ClassLoader,
    downgradeMediaDrmToL3: Boolean = true,
    shouldEnable: () -> Boolean = { true },
) {
    val secureFlag = WindowManager.LayoutParams.FLAG_SECURE

    runCatching {
        XposedHelpers.findAndHookMethod(
            Window::class.java,
            "setFlags",
            Int::class.javaPrimitiveType,
            Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!shouldEnable()) return
                    val flags = param.args[0] as? Int ?: return
                    val mask = param.args[1] as? Int ?: return
                    if ((flags and secureFlag) != 0) {
                        param.args[0] = flags and secureFlag.inv()
                    }
                    if ((mask and secureFlag) != 0 && (flags and secureFlag) != 0) {
                        param.args[1] = mask and secureFlag.inv()
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "$tag: Window.setFlags hook failed" } }

    runCatching {
        XposedHelpers.findAndHookMethod(
            Window::class.java,
            "addFlags",
            Int::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!shouldEnable()) return
                    val flags = param.args[0] as? Int ?: return
                    if ((flags and secureFlag) != 0) {
                        param.args[0] = flags and secureFlag.inv()
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "$tag: Window.addFlags hook failed" } }

    runCatching {
        val wmgClass = Class.forName("android.view.WindowManagerGlobal", false, classLoader)
        val stripLayoutParams = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (!shouldEnable()) return
                for (arg in param.args) {
                    if (arg is WindowManager.LayoutParams && (arg.flags and secureFlag) != 0) {
                        arg.flags = arg.flags and secureFlag.inv()
                    }
                }
            }
        }
        XposedBridge.hookAllMethods(wmgClass, "addView", stripLayoutParams)
        XposedBridge.hookAllMethods(wmgClass, "updateViewLayout", stripLayoutParams)
    }.onFailure { PatcherLog.info(it) { "$tag: WindowManagerGlobal hook failed" } }

    runCatching {
        XposedHelpers.findAndHookMethod(
            SurfaceView::class.java,
            "setSecure",
            Boolean::class.javaPrimitiveType,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!shouldEnable()) return
                    param.args[0] = false
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "$tag: SurfaceView.setSecure hook failed" } }

    runCatching {
        val txClass = Class.forName("android.view.SurfaceControl\$Transaction", false, classLoader)
        XposedBridge.hookAllMethods(
            txClass,
            "setSecure",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!shouldEnable()) return
                    if (param.args.size >= 2 && param.args[1] is Boolean) {
                        param.args[1] = false
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "$tag: SurfaceControl.Transaction.setSecure hook failed" } }

    if (Build.VERSION.SDK_INT >= 34) {
        runCatching {
            XposedBridge.hookAllMethods(
                Activity::class.java,
                "registerScreenCaptureCallback",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (shouldEnable()) param.result = null
                    }
                },
            )
        }.onFailure { PatcherLog.info(it) { "$tag: registerScreenCaptureCallback hook failed" } }
    }

    if (Build.VERSION.SDK_INT >= 35) {
        runCatching {
            val wmiClass = Class.forName("android.view.WindowManagerImpl", false, classLoader)
            val skipCallback = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (shouldEnable()) param.result = null
                }
            }
            XposedBridge.hookAllMethods(wmiClass, "addScreenRecordingCallback", skipCallback)
            XposedBridge.hookAllMethods(wmiClass, "removeScreenRecordingCallback", skipCallback)
        }.onFailure { PatcherLog.info(it) { "$tag: WindowManagerImpl screen recording callback hook failed" } }
    }

    if (downgradeMediaDrmToL3) {
        runCatching {
            XposedBridge.hookAllConstructors(
                MediaDrm::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!shouldEnable()) return
                        val drm = param.thisObject as? MediaDrm ?: return
                        runCatching { drm.setPropertyString("securityLevel", "L3") }
                    }
                },
            )
            XposedHelpers.findAndHookMethod(
                MediaDrm::class.java,
                "getPropertyString",
                String::class.java,
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!shouldEnable()) return
                        if (param.args.getOrNull(0) == "securityLevel" && param.result == "L1") {
                            param.result = "L3"
                        }
                    }
                },
            )
            XposedHelpers.findAndHookMethod(
                MediaDrm::class.java,
                "setPropertyString",
                String::class.java,
                String::class.java,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!shouldEnable()) return
                        if (param.args.getOrNull(0) == "securityLevel" && param.args.getOrNull(1) == "L1") {
                            param.args[1] = "L3"
                        }
                    }
                },
            )
        }.onFailure { PatcherLog.info(it) { "$tag: MediaDrm L3 fallback hook failed" } }
    }
}
