// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.playstore.full.ManageAppsTargets
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSettings
import io.github.a092devs.nexfusion.extras.playstore.settings.prefs.FilterSwitch

object ManageAppsFilter {
    fun install(
        classLoader: ClassLoader,
        settingsProvider: () -> FilterSettings,
        targets: ManageAppsTargets,
    ): Boolean {
        targets.unresolved.forEach { reason ->
            PatcherLog.info { "PlayStore: manage apps unresolved reason=$reason" }
        }
        val playProtectClasses = targets.playProtectRowClassNames.mapNotNull { loadOrNull(classLoader, it) }.toSet()
        val ratingsClass = targets.ratingsRowClassName?.let { loadOrNull(classLoader, it) }
        val contributionsClass = targets.contributionsRowClassName?.let { loadOrNull(classLoader, it) }
        val deviceSyncClass = targets.deviceSyncRowClassName?.let { loadOrNull(classLoader, it) }
        val searchLandingClass = targets.searchLandingItemClassName?.let { loadOrNull(classLoader, it) }

        val constructors =
            classLoader
                .loadClass(targets.manageListClassName)
                .declaredConstructors
                .filter { constructor ->
                    constructor.parameterTypes.count { type -> type == List::class.java } == 1
                }
        constructors.forEach { constructor ->
            constructor.isAccessible = true
            val itemsIndex = constructor.parameterTypes.indexOf(List::class.java)
            XposedBridge.hookMethod(
                constructor,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val settings = settingsProvider()
                        val hiddenRows = buildSet {
                            if (settings.isOn(FilterSwitch.HIDE_PLAY_PROTECT)) addAll(playProtectClasses)
                            if (settings.isOn(FilterSwitch.HIDE_RATINGS_AND_REVIEWS)) ratingsClass?.let(::add)
                            if (settings.isOn(FilterSwitch.HIDE_CONTRIBUTIONS)) contributionsClass?.let(::add)
                            if (settings.isOn(FilterSwitch.HIDE_DEVICE_SYNC)) deviceSyncClass?.let(::add)
                        }
                        val searchLandingItem =
                            if (settings.isOn(FilterSwitch.MINIMAL_SEARCH_HOME)) searchLandingClass else null
                        if (hiddenRows.isEmpty() && searchLandingItem == null) return

                        val original = param.args.getOrNull(itemsIndex) as? List<*> ?: return
                        val retained =
                            if (searchLandingItem != null &&
                                original.any(searchLandingItem::isInstance)
                            ) {
                                emptyList<Any?>()
                            } else {
                                original.filterNot { item ->
                                    item != null &&
                                        item.javaClass in hiddenRows
                                }
                            }
                        if (retained.size == original.size) return
                        if (PatcherLog.verbose) {
                            PatcherLog.info { "PlayStore: manage list removed=${original.size - retained.size}" }
                        }
                        param.args[itemsIndex] = retained
                    }
                },
            )
        }
        return constructors.isNotEmpty()
    }

    private fun loadOrNull(
        classLoader: ClassLoader,
        name: String,
    ): Class<*>? =
        try {
            classLoader.loadClass(name)
        } catch (exception: ClassNotFoundException) {
            PatcherLog.info(exception) { "PlayStore: manage apps row class $name not loadable" }
            null
        }
}
