// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Member
import java.lang.reflect.Method

internal interface HookChain {
    val thisObject: Any?
    val args: Array<Any?>
    fun getArg(index: Int): Any? = args[index]
    fun proceed(): Any?
    fun proceed(args: Array<Any?>): Any?
}

internal class SearchSortInstallation(
    private val reportRollbackFailure: (Throwable) -> Unit,
) {
    @Volatile
    private var active = false

    @Volatile
    var activated = false
        private set

    private var release: (() -> Unit)? = null
    private val undo = mutableListOf<() -> Unit>()

    @Synchronized
    fun install(
        startAfterActivation: () -> Unit = {},
        register: () -> Boolean,
    ): Boolean {
        try {
            activated = register()
            active = activated
            if (active) startAfterActivation()
            return active
        } catch (error: Throwable) {
            active = false
            activated = false
            throw error
        } finally {
            if (!active) {
                undo.asReversed().forEach { unhook ->
                    try {
                        unhook()
                    } catch (error: Throwable) {
                        report(error)
                    }
                }
            }
            undo.clear()
        }
    }

    fun onRollback(action: () -> Unit) {
        undo.add(action)
    }

    private fun report(error: Throwable) {
        runCatching { reportRollbackFailure(error) }
    }

    fun onDisable(action: () -> Unit) {
        release = action
    }

    fun disable(error: Throwable) {
        if (error is InvocationTargetException) {
            if (isActive()) runCatching { PatcherLog.error(error) { "PlayStore: native search sort call failed" } }
            return
        }
        val cleanup =
            synchronized(this) {
                if (!active) return
                active = false
                release.also { release = null }
            }
        report(error)
        runCatching { cleanup?.invoke() }.onFailure(::report)
    }

    fun run(action: () -> Unit) {
        if (!active) return
        try {
            action()
        } catch (error: Throwable) {
            disable(error)
        }
    }

    fun isActive(): Boolean = active

    fun guarded(
        shouldDisable: () -> Boolean = { true },
        action: () -> Unit,
    ): Runnable =
        Runnable {
            if (!isActive()) return@Runnable
            try {
                action()
            } catch (error: Throwable) {
                if (runCatching(shouldDisable).getOrDefault(false)) disable(error)
            }
        }

    fun <T> proceedRewrite(
        native: () -> T,
        rewritten: () -> T,
    ): T = if (active) rewritten() else native()

    fun <T> dispatch(
        native: () -> T,
        unchangedFailure: () -> Throwable? = { null },
        sort: (() -> Unit) -> T,
    ): T {
        if (!active) return native()
        var proceeded = false
        return try {
            sort { proceeded = true }
        } catch (error: Throwable) {
            if (error === unchangedFailure()) throw error
            disable(error)
            if (proceeded) throw error
            native()
        }
    }
}

internal fun SearchSortInstallation.hook(
    method: Method,
    fallback: (HookChain) -> Any? = { it.proceed() },
    hooker: (HookChain) -> Any?,
) {
    val parameterTypes = method.parameterTypes
    val unhook =
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                private fun unwrap(error: Throwable): Throwable =
                    if (error is java.lang.reflect.InvocationTargetException && error.targetException != null) {
                        error.targetException
                    } else {
                        error
                    }

                override fun beforeHookedMethod(param: MethodHookParam) {
                    var nativeFailure: Throwable? = null
                    val origArgs = param.args ?: emptyArray()
                    val isAzdeB = method.name == "b" &&
                        parameterTypes.size == 2 &&
                        parameterTypes[0].name == "cozq"
                    val native =
                        object : HookChain {
                            override val thisObject: Any? get() = param.thisObject
                            override val args: Array<Any?> get() = origArgs
                            override fun proceed(): Any? =
                                try {
                                    XposedBridge.invokeOriginalMethod(method, param.thisObject, origArgs)
                                } catch (error: Throwable) {
                                    val cause = unwrap(error)
                                    if (isAzdeB && cause is NullPointerException && cause.message?.contains("cozq.a") == true) {
                                        runCatching {
                                            method.declaringClass.classLoader
                                                ?.loadClass("cozx")
                                                ?.getField("a")
                                                ?.get(null)
                                        }.getOrNull()
                                    } else {
                                        nativeFailure = cause
                                        throw cause
                                    }
                                }

                            override fun proceed(args: Array<Any?>): Any? =
                                try {
                                    XposedBridge.invokeOriginalMethod(method, param.thisObject, args)
                                } catch (error: Throwable) {
                                    val cause = unwrap(error)
                                    if (isAzdeB && cause is NullPointerException && cause.message?.contains("cozq.a") == true) {
                                        runCatching {
                                            method.declaringClass.classLoader
                                                ?.loadClass("cozx")
                                                ?.getField("a")
                                                ?.get(null)
                                        }.getOrNull()
                                    } else {
                                        nativeFailure = cause
                                        throw cause
                                    }
                                }
                        }
                    try {
                        param.result =
                            dispatch({
                                if (activated) fallback(native) else native.proceed()
                            }, { nativeFailure }) { proceeded ->
                                val tracked =
                                    object : HookChain {
                                        override val thisObject: Any? get() = param.thisObject
                                        override val args: Array<Any?> get() = origArgs
                                        override fun proceed(): Any? {
                                            proceeded()
                                            return fallback(native)
                                        }

                                        override fun proceed(args: Array<Any?>): Any? {
                                            require(args.size == parameterTypes.size)
                                            parameterTypes.forEachIndexed { index, type ->
                                                if (!type.isPrimitive && args[index] != null) {
                                                    require(type.isInstance(args[index]))
                                                }
                                            }
                                            proceeded()
                                            return proceedRewrite({ fallback(native) }) {
                                                try {
                                                    XposedBridge.invokeOriginalMethod(method, param.thisObject, args)
                                                } catch (error: Throwable) {
                                                    throw unwrap(error)
                                                }
                                            }
                                        }
                                    }
                                hooker(tracked)
                            }
                    } catch (error: Throwable) {
                        param.throwable = unwrap(error)
                    }
                }
            },
        )
    onRollback(unhook::unhook)
}

internal fun SearchSortInstallation.hookAfter(
    method: Method,
    after: (Any?) -> Unit,
) {
    val unhook =
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!isActive() || !activated) return
                    runCatching { after(param.thisObject) }
                        .onFailure { error -> disable(error) }
                }
            },
        )
    onRollback(unhook::unhook)
}

internal fun SearchSortInstallation.hookConstructor(
    constructor: Constructor<*>,
    before: (XC_MethodHook.MethodHookParam) -> Unit = {},
    after: (XC_MethodHook.MethodHookParam) -> Unit = {},
) {
    val unhook =
        XposedBridge.hookMethod(
            constructor as Member,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!isActive()) return
                    try {
                        before(param)
                    } catch (error: Throwable) {
                        disable(error)
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!isActive()) return
                    try {
                        after(param)
                    } catch (error: Throwable) {
                        disable(error)
                    }
                }
            },
        )
    onRollback(unhook::unhook)
}
