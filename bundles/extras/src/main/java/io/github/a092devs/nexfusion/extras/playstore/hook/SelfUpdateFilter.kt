// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.playstore.full.SelfUpdateTargets
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSettings
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSwitch
import java.lang.reflect.Method

object SelfUpdateFilter {
    fun install(
        classLoader: ClassLoader,
        settings: FilterSettings,
        targets: SelfUpdateTargets,
    ): Boolean {
        if (!settings.isOn(FilterSwitch.BLOCK_STORE_SELF_UPDATES)) return false
        val scheduler = targets.schedulerMethod.resolve(classLoader)
        XposedBridge.hookMethod(
            scheduler,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (PatcherLog.verbose) {
                        PatcherLog.info { "PlayStore: self-update scheduling skipped" }
                    }
                    param.result = false
                }
            },
        )

        val autoUpdate = targets.autoUpdateMethod?.resolve(classLoader) ?: return true
        val request =
            try {
                AutoUpdateRequest.of(autoUpdate)
            } catch (exception: IllegalArgumentException) {
                PatcherLog.info(exception) { "PlayStore: auto-update requests not filtered" }
                return true
            }
        XposedBridge.hookMethod(
            autoUpdate,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val packages = param.args.getOrNull(request.packages) as? List<*> ?: return
                    if ("com.android.vending" !in packages) return
                    val retained = packages.filterNot { it == "com.android.vending" }
                    if (retained.isNotEmpty()) {
                        param.args[request.packages] = retained
                        if (PatcherLog.verbose) {
                            PatcherLog.info { "PlayStore: removed from an auto-update request" }
                        }
                        return
                    }
                    val callback = param.args.getOrNull(request.callback) ?: return
                    request.completion.invoke(callback, emptySet<String>())
                    if (PatcherLog.verbose) {
                        PatcherLog.info { "PlayStore: auto-update request skipped" }
                    }
                    param.result = null
                }
            },
        )
        return true
    }

    private class AutoUpdateRequest(
        val packages: Int,
        val callback: Int,
        val completion: Method,
    ) {
        companion object {
            fun of(method: Method): AutoUpdateRequest {
                val types = method.parameterTypes
                val packages =
                    requireNotNull(types.indices.singleOrNull { types[it] == List::class.java }) {
                        "auto-update request list parameters"
                    }
                val completions =
                    types.indices.mapNotNull { index ->
                        types[index]
                            .methods
                            .singleOrNull { candidate ->
                                candidate.returnType == Void.TYPE &&
                                    candidate.parameterTypes.contentEquals(arrayOf(Set::class.java))
                            }?.let { completion -> index to completion }
                    }
                val (callback, completion) =
                    requireNotNull(completions.singleOrNull()) {
                        "auto-update request callbacks=${completions.size}"
                    }
                return AutoUpdateRequest(packages, callback, completion)
            }
        }
    }
}
