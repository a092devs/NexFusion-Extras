package io.github.a092devs.nexfusion.extras.twitter

import io.github.a092devs.nexfusion.IHook
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.hookMethod

// Ported from crimera/piko & kveld9/kveld-extra-morphe-patches (GPL-3.0).

private val FLAG_REPOSITORY_CLASSES = listOf(
    "com.x.featureswitches.FeatureSwitchesRepositoryImpl",
    "com.x.featureswitches.FeatureSwitchesManagerImpl",
    "com.x.featureswitches.FakeFeatureSwitchesRepository",
    "com.twitter.util.config.UserPreferences",
    "com.twitter.util.config.FeatureSwitches",
)

private val neutralizedFlags = LinkedHashSet<String>()
private val enabledFlags = LinkedHashSet<String>()
private val zeroedIntFlags = LinkedHashSet<String>()
private var hideAllGrokFlags = false
private var flagHookInstalled = false

fun IHook.enableHideAllGrokFlags() {
    hideAllGrokFlags = true
    ensureTwitterFlagHooks()
}

fun IHook.zeroTwitterIntFlags(vararg flags: String) {
    synchronized(zeroedIntFlags) { zeroedIntFlags.addAll(flags) }
    ensureTwitterFlagHooks()
}

fun IHook.neutralizeTwitterFlags(vararg flags: String) {
    synchronized(neutralizedFlags) { neutralizedFlags.addAll(flags) }
    ensureTwitterFlagHooks()
}

fun IHook.enableTwitterFlags(vararg flags: String) {
    synchronized(enabledFlags) { enabledFlags.addAll(flags) }
    ensureTwitterFlagHooks()
}

private fun IHook.ensureTwitterFlagHooks() {
    if (flagHookInstalled) return

    var hooked = 0
    for (className in FLAG_REPOSITORY_CLASSES) {
        val cls = runCatching { classLoader.loadClass(className) }.getOrNull() ?: continue
        for (methodName in listOf("getBoolean", "peekBoolean")) {
            for (method in cls.declaredMethods) {
                if (method.name != methodName) continue
                if (method.parameterTypes.size != 2) continue
                if (method.parameterTypes[0] != String::class.java) continue
                if (method.parameterTypes[1] != Boolean::class.javaPrimitiveType) continue
                if (method.returnType != Boolean::class.javaPrimitiveType) continue
                runCatching {
                    method.hookMethod {
                        before = { param ->
                            val flagName = param.args.getOrNull(0) as? String
                            if (flagName != null) {
                                if ((hideAllGrokFlags && flagName.contains("grok", ignoreCase = true)) ||
                                    synchronized(neutralizedFlags) { neutralizedFlags.contains(flagName) }
                                ) {
                                    param.result = false
                                } else if (synchronized(enabledFlags) { enabledFlags.contains(flagName) }) {
                                    param.result = true
                                }
                            }
                        }
                    }
                }.onSuccess { hooked++ }
            }
        }
        for (method in cls.declaredMethods) {
            if (method.name != "getFeatureSwitchValue") continue
            if (method.parameterTypes.size != 2) continue
            if (method.parameterTypes[0] != String::class.java) continue
            runCatching {
                method.hookMethod {
                    before = { param ->
                        val flagName = param.args.getOrNull(0) as? String
                        if (flagName != null) {
                            if ((hideAllGrokFlags && flagName.contains("grok", ignoreCase = true)) ||
                                synchronized(neutralizedFlags) { neutralizedFlags.contains(flagName) }
                            ) {
                                param.result = false
                            } else if (synchronized(enabledFlags) { enabledFlags.contains(flagName) }) {
                                param.result = true
                            } else if (synchronized(zeroedIntFlags) { zeroedIntFlags.contains(flagName) }) {
                                param.result = 0
                            }
                        }
                    }
                }
            }.onSuccess { hooked++ }
        }
        for (methodName in listOf("getInt", "peekInt")) {
            for (method in cls.declaredMethods) {
                if (method.name != methodName) continue
                if (method.parameterTypes.size != 2) continue
                if (method.parameterTypes[0] != String::class.java) continue
                if (method.parameterTypes[1] != Int::class.javaPrimitiveType) continue
                if (method.returnType != Int::class.javaPrimitiveType) continue
                runCatching {
                    method.hookMethod {
                        before = { param ->
                            val flagName = param.args.getOrNull(0) as? String
                            if (flagName != null &&
                                synchronized(zeroedIntFlags) { zeroedIntFlags.contains(flagName) }
                            ) {
                                param.result = 0
                            }
                        }
                    }
                }.onSuccess { hooked++ }
            }
        }
    }

    if (hooked == 0) {
        PatcherLog.info { "NexFusion: X feature-switch repositories not found; flag overrides inactive" }
    } else {
        flagHookInstalled = true
        PatcherLog.info { "NexFusion: X flag hook installed on $hooked accessor(s)" }
    }
}
