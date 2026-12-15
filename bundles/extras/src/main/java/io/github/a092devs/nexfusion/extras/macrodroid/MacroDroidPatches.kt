package io.github.a092devs.nexfusion.extras.macrodroid

import android.os.Build
import android.preference.PreferenceManager
import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.patch

val UnlockPro = patch(
    name = "Unlock Pro",
    description = "Unlocks Pro for MacroDroid - Device Automation.",
) {
    // MacroDroid checks "vcp_count" from default SharedPreferences first in its Pro state resolver;
    // returning 771 (passes > 0 and % 771 == 0) makes it immediately return the PRO state.
    runCatching {
        @Suppress("DEPRECATION")
        val prefsClass = PreferenceManager.getDefaultSharedPreferences(appContext).javaClass
        XposedBridge.hookAllMethods(
            prefsClass,
            "getInt",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.firstOrNull() == "vcp_count") {
                        param.result = 771
                    }
                }
            },
        )
    }.onFailure {
        PatcherLog.error(it) { "MacroDroid: SharedPreferences vcp_count hook failed" }
    }

    // Spoof installer as Google Play Store so Play Store validation checks pass.
    runCatching {
        val appPm = appContext.packageManager
        val pmClass = appPm.javaClass
        val targetPkg = appContext.packageName
        XposedBridge.hookAllMethods(
            pmClass,
            "getInstallerPackageName",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.firstOrNull() == targetPkg) {
                        param.result = "com.android.vending"
                    }
                }
            },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            XposedBridge.hookAllMethods(
                pmClass,
                "getInstallSourceInfo",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (param.args.firstOrNull() == targetPkg && param.result != null) {
                            val orig = param.result
                            runCatching {
                                val ctor = orig.javaClass.getDeclaredConstructor(
                                    String::class.java,
                                    String::class.java,
                                    String::class.java,
                                    String::class.java,
                                )
                                ctor.isAccessible = true
                                param.result = ctor.newInstance(
                                    "com.android.vending",
                                    "com.android.vending",
                                    "com.android.vending",
                                    null,
                                )
                            }
                        }
                    }
                },
            )
        }
    }.onFailure {
        PatcherLog.info(it) { "MacroDroid: installer spoof skipped" }
    }
}

val MacroDroidPatches: Array<Patch> = arrayOf(
    UnlockPro,
)
