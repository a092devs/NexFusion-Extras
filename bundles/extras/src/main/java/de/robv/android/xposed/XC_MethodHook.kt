@file:Suppress("UNUSED")

package de.robv.android.xposed

import java.lang.reflect.Member

open class XC_MethodHook {
    open fun beforeHookedMethod(param: MethodHookParam) {}
    open fun afterHookedMethod(param: MethodHookParam) {}

    class MethodHookParam internal constructor(
        private val delegate: io.github.a092devs.nexfusion.compat.XC_MethodHook.MethodHookParam,
    ) {
        val method: Member
            get() = delegate.method

        var thisObject: Any?
            get() = delegate.thisObject
            set(value) {
                delegate.thisObject = value
            }

        var args: Array<Any?>
            get() = delegate.args
            set(value) {
                delegate.args = value
            }

        var result: Any?
            get() = delegate.result
            set(value) {
                delegate.result = value
            }

        var throwable: Throwable?
            get() = delegate.throwable
            set(value) {
                delegate.throwable = value
            }

        fun hasThrowable(): Boolean = delegate.throwable != null
    }

    class Unhook internal constructor(
        private val unhookFn: () -> Unit,
    ) {
        fun unhook() = unhookFn()
    }
}
