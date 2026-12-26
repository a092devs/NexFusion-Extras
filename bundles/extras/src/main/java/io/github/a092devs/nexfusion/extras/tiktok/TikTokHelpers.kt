// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.tiktok

import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers

internal const val TIKTOK_LITE_PACKAGE = "com.tiktok.lite.go"

internal fun PatchExecutor.isTikTokLite(): Boolean =
    appContext.packageName == TIKTOK_LITE_PACKAGE

internal fun PatchExecutor.hookAllByNameConst(
    className: String,
    methodName: String,
    value: Any?,
): Int = runCatching {
    val clazz = XposedHelpers.findClass(className, classLoader)
    var count = 0
    for (m in clazz.declaredMethods) {
        if (m.name == methodName) {
            XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(value))
            count++
        }
    }
    count
}.getOrElse {
    PatcherLog.info(it) { "TikTok: hookAllByNameConst skipped ($className.$methodName)" }
    0
}

internal fun PatchExecutor.hookAllByName(
    className: String,
    methodName: String,
    onBefore: ((XC_MethodHook.MethodHookParam) -> Unit)? = null,
    onAfter: ((XC_MethodHook.MethodHookParam) -> Unit)? = null,
): Int = runCatching {
    val clazz = XposedHelpers.findClass(className, classLoader)
    var count = 0
    for (m in clazz.declaredMethods) {
        if (m.name == methodName) {
            XposedBridge.hookMethod(
                m,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        onBefore?.invoke(param)
                    }

                    override fun afterHookedMethod(param: MethodHookParam) {
                        onAfter?.invoke(param)
                    }
                },
            )
            count++
        }
    }
    count
}.getOrElse {
    PatcherLog.info(it) { "TikTok: hookAllByName skipped ($className.$methodName)" }
    0
}
