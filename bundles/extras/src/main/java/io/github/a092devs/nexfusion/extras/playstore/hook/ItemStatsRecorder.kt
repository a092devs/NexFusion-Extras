// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import io.github.a092devs.nexfusion.extras.playstore.full.ItemStatsIndex
import io.github.a092devs.nexfusion.extras.playstore.full.ItemStatsStore
import io.github.a092devs.nexfusion.extras.playstore.full.SearchOrderTargets
import java.lang.reflect.Method

internal object ItemStatsRecorder {
    fun install(
        hooks: SearchSortInstallation,
        classLoader: ClassLoader,
        targets: SearchOrderTargets,
        protobufToByteArrayMethod: Method,
        itemStats: ItemStatsIndex,
        itemStatsStore: ItemStatsStore,
    ) {
        val methods = targets.itemPrefetchMethods.map { method -> method.resolve(classLoader) }
        val messageClass = protobufToByteArrayMethod.declaringClass
        val recorder =
            Recorder(
                hooks = hooks,
                messageClass = messageClass,
                protobufToByteArrayMethod = protobufToByteArrayMethod,
                itemStats = itemStats,
                itemStatsStore = itemStatsStore,
            )
        methods.forEach { method ->
            hooks.hook(method) { chain -> recorder.intercept(chain) }
        }
    }

    private class Recorder(
        private val hooks: SearchSortInstallation,
        private val messageClass: Class<*>,
        private val protobufToByteArrayMethod: Method,
        private val itemStats: ItemStatsIndex,
        private val itemStatsStore: ItemStatsStore,
    ) {
        fun intercept(chain: HookChain): Any? {
            var changed = false
            (chain.getArg(0) as? List<*>)?.forEach { item ->
                if (item != null && messageClass.isInstance(item)) {
                    try {
                        val bytes = protobufToByteArrayMethod.invoke(item) as? ByteArray
                        if (bytes != null && itemStats.record(bytes)) changed = true
                    } catch (exception: Exception) {
                        hooks.disable(exception)
                    }
                }
            }
            if (changed) {
                try {
                    itemStatsStore.scheduleWrite()
                } catch (exception: Exception) {
                    hooks.disable(exception)
                }
            }
            return chain.proceed()
        }
    }
}
