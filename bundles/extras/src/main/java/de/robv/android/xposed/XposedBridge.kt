@file:Suppress("UNUSED")

package de.robv.android.xposed

import java.lang.reflect.Member

object XposedBridge {
    @JvmStatic
    fun hookMethod(hookMethod: Member, callback: XC_MethodHook): XC_MethodHook.Unhook {
        val compatCallback = object : io.github.a092devs.nexfusion.compat.XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                callback.beforeHookedMethod(XC_MethodHook.MethodHookParam(param))
            }

            override fun afterHookedMethod(param: MethodHookParam) {
                callback.afterHookedMethod(XC_MethodHook.MethodHookParam(param))
            }
        }
        val unhook = io.github.a092devs.nexfusion.compat.XposedBridge.hookMethod(hookMethod, compatCallback)
        return XC_MethodHook.Unhook { unhook.unhook() }
    }
}
