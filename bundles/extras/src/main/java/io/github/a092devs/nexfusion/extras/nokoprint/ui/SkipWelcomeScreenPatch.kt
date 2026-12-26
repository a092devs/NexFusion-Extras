// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.nokoprint.ui

import android.content.Context
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.patch

val SkipWelcomeScreenPatch = patch(
    name = "Skip Welcome Screen",
    description = "Skips the first-launch popup by auto-accepting the privacy notice (the About menu still works).",
    use = false,
) {
    // 1. Auto-return true when NokoPrint checks privacy_accepted in SharedPreferences.
    runCatching {
        val spImpl = Class.forName("android.app.SharedPreferencesImpl", false, classLoader)
        XposedBridge.hookAllMethods(
            spImpl,
            "getBoolean",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.getOrNull(0) == "privacy_accepted") {
                        param.result = true
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "NokoPrint: SharedPreferences privacy_accepted hook skipped" } }

    // 2. Also hook ActivityHome's (boolean): void welcome-dialog helper if present.
    runCatching {
        val activityHomeCls = Class.forName("com.nokoprint.ActivityHome", false, classLoader)
        for (m in activityHomeCls.declaredMethods) {
            if (m.returnType == Void.TYPE && m.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))) {
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val showDialog = param.args.getOrNull(0) as? Boolean ?: return
                            if (!showDialog) {
                                runCatching {
                                    (param.thisObject as? Context)?.getSharedPreferences("nokoprint_prefs", Context.MODE_PRIVATE)
                                        ?.edit()?.putBoolean("privacy_accepted", true)?.apply()
                                }
                                runCatching {
                                    val post = param.thisObject?.javaClass?.getDeclaredMethod("onPrivacyAccepted")
                                    post?.isAccessible = true
                                    post?.invoke(param.thisObject)
                                }
                                param.result = null
                            }
                        }
                    },
                )
            }
        }
    }.onFailure { PatcherLog.info(it) { "NokoPrint: ActivityHome hook skipped" } }

    PatcherLog.info { "NokoPrint: Skip Welcome Screen hooks registered" }
}