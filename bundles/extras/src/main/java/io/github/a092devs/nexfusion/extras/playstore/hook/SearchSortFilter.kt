// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import android.os.Handler
import android.os.Looper
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.playstore.discovery.ResolvedTargets
import io.github.a092devs.nexfusion.extras.playstore.full.SearchOrder
import io.github.a092devs.nexfusion.extras.playstore.full.SearchResultScroll
import io.github.a092devs.nexfusion.extras.playstore.full.SearchRootTargets
import io.github.a092devs.nexfusion.extras.playstore.full.SearchScopeState
import io.github.a092devs.nexfusion.extras.playstore.full.SearchSortChip
import io.github.a092devs.nexfusion.extras.playstore.full.SearchSortChipTargets
import io.github.a092devs.nexfusion.extras.playstore.full.SearchSortState
import io.github.a092devs.nexfusion.extras.playstore.full.SearchStreamOwners
import io.github.a092devs.nexfusion.extras.playstore.full.SearchStreamRefresh
import io.github.a092devs.nexfusion.extras.playstore.full.WeakIdentityMap
import io.github.a092devs.nexfusion.extras.playstore.full.requestGeneration
import java.lang.ref.WeakReference
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

internal object SearchSortFilter {
    fun install(
        hooks: SearchSortInstallation,
        classLoader: ClassLoader,
        targets: ResolvedTargets.Resolved,
        chip: SearchSortChipTargets,
        state: SearchSortState,
        scopes: SearchScopeState,
        owners: SearchStreamOwners,
        root: SearchRootTargets,
        streamRefresh: SearchStreamRefresh,
    ): Boolean {
        val page = chip.pageMethod.resolve(classLoader)
        val filter = chip.filterMethod.resolve(classLoader)
        val analytics = chip.analyticsMethod.resolve(classLoader)
        val lifecycle = chip.lifecycleMethod.resolve(classLoader)
        if (!scopes.configure(
                lifecycle.parameterTypes.first(),
                chip.scopeCancellationMethod?.resolve(classLoader),
            )
        ) {
            return false
        }
        val selectionMethod = chip.selectionMethod.resolve(classLoader)
        require(selectionMethod.returnType == Void.TYPE)
        val ownerField = chip.selectionOwnerField.resolve(classLoader)
        val idField = chip.selectionIdField.resolve(classLoader)
        val filterCallers = chip.filterCallers.map { it.resolve(classLoader) }
        val streamConstructor = chip.streamConstructor.resolve(classLoader)
        val keyType = root.snapshotConstructor.paramTypeNames.first()
        val keyIndex = chip.streamConstructor.paramTypeNames.indexOf(keyType)
        val streamScopes =
            chip.streamScopes.map {
                it.method.resolve(classLoader) to
                    it.ownerField.resolve(classLoader)
            }
        val scrollTarget = root.scroll ?: return false
        if (scrollTarget.renderer == null || scrollTarget.listLayout == null) return false
        val scrollBinding =
            try {
                SearchRendererBinding.resolve(
                    classLoader,
                    scrollTarget,
                    classLoader.loadClass(root.snapshotConstructor.className),
                )
            } catch (exception: Exception) {
                PatcherLog.error(exception) { "PlayStore: search renderer discovery failed" }
                return false
            }
        val bytesMethod = targets.protobufToByteArrayMethod.resolve(classLoader)
        val editor = ProtoEditor.from(classLoader, targets)
        val analyticsListIndex = chip.analyticsMethod.paramTypeNames.indexOf("java.util.List")
        val mainHandler = Handler(Looper.getMainLooper())
        require(analyticsListIndex >= 0 && keyIndex >= 0)
        val xi = XposedBridge.getXposedInterface()
        fun deopt(method: Method): Boolean = xi?.let { runCatching { it.deoptimize(method) }.getOrDefault(false) } ?: true
        if (!deopt(selectionMethod) || filterCallers.any { !deopt(it) } ||
            streamScopes.any { !deopt(it.first) } ||
            !deopt(scrollBinding.modelCaller) ||
            scrollBinding.rendererCallers.any { !deopt(it) }
        ) {
            PatcherLog.info { "PlayStore: search sort caller deoptimization failed" }
            return false
        }
        val constructors =
            streamScopes
                .flatMap { (method, field) ->
                    method.declaringClass.declaredConstructors
                        .filter { constructor ->
                            constructor.parameterTypes.count { it == field.type } == 1
                        }.map { it to field.type }
                }.distinctBy { it.first }
        if (constructors.map { it.first.declaringClass }.toSet() !=
            streamScopes.map { it.first.declaringClass }.toSet()
        ) {
            return false
        }
        val scopeGenerations = WeakIdentityMap<Any, Long>()
        val filterOrigins = WeakIdentityMap<Any, Pair<WeakReference<Any>, Long>>()
        val currentFilter = ThreadLocal<Pair<Any, Long>>()
        val currentOwner = ThreadLocal<Pair<Any, Long>>()
        filterCallers
            .map { it.declaringClass }
            .distinct()
            .flatMap { type ->
                type.declaredConstructors.filter { constructor ->
                    constructor.parameterTypes.count { it == filter.declaringClass } == 1
                }
            }.forEach { constructor ->
                val index = constructor.parameterTypes.indexOf(filter.declaringClass)
                val pendingOrigin = ThreadLocal<Pair<Any, Long>?>()
                hooks.hookConstructor(
                    constructor,
                    before = { param ->
                        val owner = param.args[index]
                        val current = currentFilter.get()
                        val generation = requestGeneration(owner, current, state::nativeGeneration)
                        pendingOrigin.set(if (owner != null && generation != null) owner to generation else null)
                    },
                    after = { param ->
                        val origin = pendingOrigin.get()
                        pendingOrigin.set(null)
                        val continuation = param.thisObject
                        if (continuation != null && origin != null) {
                            synchronized(filterOrigins) {
                                filterOrigins[continuation] = WeakReference(origin.first) to origin.second
                            }
                        }
                    },
                )
            }
        filterCallers.forEach { method ->
            hooks.hook(method) { chain ->
                val previous = currentFilter.get()
                val continuation = chain.thisObject
                val origin =
                    continuation?.let { synchronized(filterOrigins) { filterOrigins[it] } }
                val owner = origin?.first?.get()
                if (owner != null) currentFilter.set(owner to origin.second)
                try {
                    chain.proceed()
                } finally {
                    if (previous == null) currentFilter.remove() else currentFilter.set(previous)
                }
            }
        }
        constructors.forEach { (constructor, ownerType) ->
            val index = constructor.parameterTypes.indexOf(ownerType)
            val pendingGen = ThreadLocal<Long?>()
            hooks.hookConstructor(
                constructor,
                before = { param ->
                    val owner = param.args[index]
                    val current = currentFilter.get() ?: currentOwner.get()
                    pendingGen.set(requestGeneration(owner, current, state::nativeGeneration))
                },
                after = { param ->
                    val generation = pendingGen.get()
                    pendingGen.set(null)
                    val scope = param.thisObject
                    if (scope != null && generation != null) {
                        synchronized(scopeGenerations) { scopeGenerations[scope] = generation }
                    }
                },
            )
        }
        streamScopes.forEach { (method, field) ->
            hooks.hook(method) { chain ->
                val previous = currentOwner.get()
                val owner =
                    try {
                        chain.thisObject?.let(field::get)
                    } catch (exception: Exception) {
                        hooks.disable(exception)
                        null
                    }
                val scope = chain.thisObject
                val generation =
                    scope?.let { synchronized(scopeGenerations) { scopeGenerations[it] } }
                currentOwner.set(
                    if (owner != null &&
                        generation != null
                    ) {
                        owner to generation
                    } else {
                        null
                    },
                )
                try {
                    chain.proceed()
                } finally {
                    if (previous == null) currentOwner.remove() else currentOwner.set(previous)
                }
            }
        }
        val listKeyIndex =
            streamConstructor.parameterTypes.indices
                .filter { streamConstructor.parameterTypes[it] == String::class.java }
                .singleOrNull()
        val scroll =
            SearchResultScroll(
                { delay, action -> mainHandler.postDelayed({ hooks.run(action) }, delay) },
                scrollBinding::isAttached,
                { list -> scrollBinding.scroll.invoke(list, 0, 0, true) },
                { error ->
                    if (error is InvocationTargetException) {
                        PatcherLog.error(error) { "PlayStore: native search result scroll failed" }
                    } else {
                        hooks.disable(error)
                    }
                },
            )
        val renderingModel = ThreadLocal<Any>()
        hooks.hook(scrollBinding.modelCaller) { chain ->
            val previous = renderingModel.get()
            val model = chain.getArg(scrollBinding.modelIndex)
            if (model == null) renderingModel.remove() else renderingModel.set(model)
            try {
                chain.proceed()
            } finally {
                if (previous == null) renderingModel.remove() else renderingModel.set(previous)
            }
        }
        hooks.hook(scrollBinding.provider) { chain ->
            val result = chain.proceed()
            try {
                val model = renderingModel.get()
                if (model != null && result != null) scroll.observe(model, result)
            } catch (exception: Exception) {
                hooks.disable(exception)
            }
            result
        }
        hooks.hook(scrollBinding.renderer) { chain ->
            val result = chain.proceed()
            try {
                val receiver = chain.thisObject
                if (receiver != null) {
                    scrollBinding.rendered(receiver)?.let { (snapshot, model) ->
                        scroll.rendered(snapshot, model)
                    }
                }
            } catch (exception: Exception) {
                hooks.disable(exception)
            }
            result
        }
        hooks.hookConstructor(
            streamConstructor,
            before = { param ->
                val key = param.args[keyIndex]
                val binding = currentOwner.get()
                if (key != null && binding != null) {
                    owners.bindStream(
                        key,
                        binding.first,
                        binding.second,
                        listKeyIndex?.let { param.args[it] as? String },
                    )
                }
            },
        )

        fun scheduleRefresh(
            owner: Any,
            generation: Long,
        ) {
            val search = WeakReference(owner)
            if (state.queueRefresh(owner, generation)) {
                mainHandler.post {
                    hooks.run {
                        val current = search.get() ?: return@run
                        if (state.consumeRefresh(current, generation) == null) return@run
                        val ownerRef = WeakReference(current)
                        streamRefresh.refreshSearch(current) {
                            ownerRef.get()?.let { state.filtersAtGeneration(it, generation) } !=
                                null
                        }
                    }
                }
            }
        }

        fun scheduleUnappliedNotice(
            owner: Any,
            attempt: Long,
        ) {
            val search = WeakReference(owner)
            mainHandler.postDelayed({
                hooks.run {
                    val current = search.get() ?: return@run
                    val selected = state.unappliedOrder(current, attempt) ?: return@run
                    streamRefresh.reportUnapplied(current, selected, attempt)
                }
            }, 95_000L)
        }

        fun sanitize(
            chain: HookChain,
            index: Int,
            id: (Any?) -> String?,
        ): Any? {
            val values = chain.getArg(index) as? List<*> ?: return chain.proceed()
            val filtered = values.filterNot { SearchSortChip.isSortOption(id(it)) }
            if (filtered.size == values.size) return chain.proceed()
            val args = chain.args.copyOf()
            args[index] = filtered
            return chain.proceed(args)
        }

        hooks.hook(analytics, {
            sanitize(it, analyticsListIndex) { value -> value as? String }
        }) { chain ->
            val original = chain.getArg(analyticsListIndex) as? List<*>
            val strings = original?.filterIsInstance<String>()
            if (original == null || strings?.size != original.size) {
                chain.proceed()
            } else {
                val filtered = SearchSortChip.selection(strings).filters
                if (filtered.size == original.size) {
                    chain.proceed()
                } else {
                    val args = chain.args.copyOf()
                    args[analyticsListIndex] = filtered
                    PatcherLog.info { "PlayStore: search sort removed local selection from analytics" }
                    chain.proceed(args)
                }
            }
        }
        hooks.hook(lifecycle) { chain ->
            chain.thisObject?.let { search ->
                state.activate(search)
                val scope = chain.getArg(0)
                if (scope != null) {
                    scopes.bind(search, scope)
                    mainHandler.post {
                        hooks.run {
                            if (scopes.resolveJob(search)) streamRefresh.resumeVisible()
                        }
                    }
                }
                streamRefresh.refreshDirtyRoots(search)
            }
            chain.proceed()
        }
        hooks.hook(selectionMethod, {
            sanitize(it, 0) { value -> value?.let(idField::get) as? String }
        }) { chain ->
            val callback = chain.thisObject
            val values = chain.getArg(0) as? List<*>
            val owner = callback?.let(ownerField::get)
            if (owner != null && values != null) {
                val ids = values.mapNotNull { value -> value?.let(idField::get) as? String }
                val selection = SearchSortChip.selection(ids)
                val order = selection.order
                if (order == null) {
                    state.setFilters(owner, selection.filters)
                } else {
                    val update = state.updateSelection(owner, order, selection.filters)
                    if (!update.accepted) return@hook null
                    val attempt =
                        if (order == SearchOrder.RELEVANCE) {
                            state.attempt(owner)
                        } else {
                            state.beginAttempt(owner)
                        }
                    if (update.orderChanged) streamRefresh.invalidate(owner)
                    if (!update.nativeFiltersChanged &&
                        (update.orderChanged || order != SearchOrder.RELEVANCE)
                    ) {
                        PatcherLog.info { "PlayStore: search sort selected order=$order" }
                        scheduleRefresh(owner, update.generation)
                    }
                    if (order != SearchOrder.RELEVANCE) {
                        scheduleUnappliedNotice(owner, attempt)
                    }
                    if (!update.nativeFiltersChanged) return@hook null
                }
                if (selection.filters.size != ids.size) {
                    val args = chain.args.copyOf()
                    args[0] =
                        values.filterNot { value ->
                            SearchSortChip.isSortOption(value?.let(idField::get) as? String)
                        }
                    return@hook chain.proceed(args)
                }
            }
            chain.proceed()
        }
        hooks.hook(filter, { sanitize(it, 1) { value -> value as? String } }) { chain ->
            val owner = chain.thisObject
            val original = chain.getArg(0)
            val values = chain.getArg(1) as? List<*>
            val strings = values?.filterIsInstance<String>()
            val previous = currentFilter.get()
            val filters =
                strings
                    ?.takeIf { it.size == values.size }
                    ?.let { SearchSortChip.selection(it).filters }
            if (owner != null && original != null && filters != null) {
                currentFilter.set(owner to state.filterRequestGeneration(owner, filters, previous))
            } else if (owner != null && previous?.first !== owner) {
                currentFilter.set(owner to state.nativeGeneration(owner))
            }
            try {
                if (owner != null && original != null && filters != null) {
                    proceedWithSortChip(
                        chain,
                        original,
                        state.orderFor(owner),
                        bytesMethod,
                        editor,
                        filters.takeIf { it.size != strings.size },
                    )
                } else {
                    chain.proceed()
                }
            } finally {
                if (previous == null) currentFilter.remove() else currentFilter.set(previous)
            }
        }
        hooks.hook(page) { chain ->
            val owner = chain.thisObject
            val original = chain.getArg(0)
            if (owner == null || original == null) {
                chain.proceed()
            } else {
                proceedWithSortChip(chain, original, state.orderFor(owner), bytesMethod, editor)
            }
        }
        val previousReordered = streamRefresh.onReordered
        val previousPublished = streamRefresh.onPublished
        hooks.onRollback {
            streamRefresh.onReordered = previousReordered
            streamRefresh.onPublished = previousPublished
        }
        streamRefresh.onReordered = { rootNode, snapshot, plan ->
            val owner = owners.nodeOwner(rootNode)
            if (owner != null) scroll.associate(rootNode, snapshot, plan, state.attempt(owner))
        }
        streamRefresh.onPublished = { rootNode, snapshot, attempt, current ->
            val owner = owners.nodeOwner(rootNode)
            if (owner != null && state.attempt(owner) == attempt) {
                val generation = state.generation(owner)
                val selected = state.orderFor(owner)
                val plan = streamRefresh.publishedPlan(rootNode, selected)
                val ownerRef = WeakReference(owner)
                val rootRef = WeakReference(rootNode)
                if (selected != SearchOrder.RELEVANCE && plan != null) {
                    val planRef = WeakReference(plan)
                    scroll.publish(owner, rootNode, snapshot, attempt, plan) {
                        val liveOwner = ownerRef.get()
                        val liveRoot = rootRef.get()
                        val livePlan = planRef.get()
                        liveOwner != null && liveRoot != null && livePlan != null && current() &&
                            state.isActive(liveOwner) && state.attempt(liveOwner) == attempt &&
                            state.generation(liveOwner) == generation &&
                            state.orderFor(liveOwner) == selected &&
                            streamRefresh.publishedPlan(liveRoot, selected) === livePlan
                    }
                }
            }
        }
        return true
    }

    private fun proceedWithSortChip(
        chain: HookChain,
        page: Any,
        order: SearchOrder,
        bytesMethod: Method,
        editor: ProtoEditor,
        filters: List<String>? = null,
    ): Any? {
        val replacement = pageWithSortChip(page, order, bytesMethod, editor)
        val args = sortChipArguments(chain.args, replacement, filters)
        return if (args == null) chain.proceed() else chain.proceed(args)
    }

    private fun pageWithSortChip(
        page: Any,
        order: SearchOrder,
        bytesMethod: Method,
        editor: ProtoEditor,
    ): Any? {
        val bytes = bytesMethod.invoke(page) as ByteArray
        val updated = SearchSortChip.addToPage(bytes, order) ?: return null
        return editor.parseBytes(page, updated)
    }
}

internal fun sortChipArguments(
    original: Array<Any?>,
    page: Any?,
    filters: List<String>?,
): Array<Any?>? {
    if (page == null && filters == null) return null
    val args = original.copyOf()
    if (page != null) args[0] = page
    if (filters != null) args[1] = filters
    return args
}
