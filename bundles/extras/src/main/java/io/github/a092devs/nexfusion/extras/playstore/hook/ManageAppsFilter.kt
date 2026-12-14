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
        settings: FilterSettings,
        targets: ManageAppsTargets,
    ): Boolean {
        targets.unresolved.forEach { reason ->
            PatcherLog.info { "PlayStore: manage apps unresolved reason=$reason" }
        }
        val hiddenRows =
            buildSet {
                if (settings.isOn(FilterSwitch.HIDE_PLAY_PROTECT)) {
                    addAll(targets.playProtectRowClassNames)
                }
                if (settings.isOn(FilterSwitch.HIDE_RATINGS_AND_REVIEWS)) {
                    targets.ratingsRowClassName?.let(::add)
                }
                if (settings.isOn(FilterSwitch.HIDE_CONTRIBUTIONS)) {
                    targets.contributionsRowClassName?.let(::add)
                }
                if (settings.isOn(FilterSwitch.HIDE_DEVICE_SYNC)) {
                    targets.deviceSyncRowClassName?.let(::add)
                }
            }.mapNotNullTo(mutableSetOf()) { name -> loadOrNull(classLoader, name) }
        // The visual categories cluster (VE 7567) only appears on the
        // Search landing page (checked on the Apps home and Categories too).
        val searchLandingItem =
            if (settings.isOn(FilterSwitch.MINIMAL_SEARCH_HOME)) {
                targets.searchLandingItemClassName?.let { name -> loadOrNull(classLoader, name) }
            } else {
                null
            }
        if (hiddenRows.isEmpty() && searchLandingItem == null) return false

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
