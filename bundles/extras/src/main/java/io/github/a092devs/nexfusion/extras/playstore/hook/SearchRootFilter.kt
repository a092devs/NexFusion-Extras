// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import io.github.a092devs.nexfusion.extras.playstore.discovery.ResolvedTargets
import io.github.a092devs.nexfusion.extras.playstore.full.SearchResultOrdering
import io.github.a092devs.nexfusion.extras.playstore.full.SearchRootTargets
import io.github.a092devs.nexfusion.extras.playstore.full.SearchStreamOwners
import io.github.a092devs.nexfusion.extras.playstore.full.SearchStreamRefresh

internal object SearchRootFilter {
    fun install(
        hooks: SearchSortInstallation,
        classLoader: ClassLoader,
        targets: ResolvedTargets.Resolved,
        root: SearchRootTargets,
        ordering: SearchResultOrdering,
        owners: SearchStreamOwners,
        refresh: SearchStreamRefresh,
    ) {
        val constructor = root.snapshotConstructor.resolve(classLoader)
        val refreshChild = root.refreshChild.resolve(classLoader)
        val rootClass = classLoader.loadClass(root.rootClassName)
        val childHandlers = targets.childHandlersField.resolve(classLoader)
        val childId = targets.childIdField.resolve(classLoader)
        val node = targets.nodeField.resolve(classLoader)
        require(childHandlers.declaringClass.isAssignableFrom(rootClass))
        require(childHandlers.type.isArray)
        val childHandlerClass = requireNotNull(childHandlers.type.componentType)
        require(childId.declaringClass.isAssignableFrom(childHandlerClass))
        require(node.declaringClass.isAssignableFrom(childHandlerClass))
        val ownerIndexes =
            constructor.parameterTypes.indices.filter { index ->
                val type = constructor.parameterTypes[index]
                type != Any::class.java && type.isAssignableFrom(rootClass)
            }
        val listIndexes =
            constructor.parameterTypes.indices.filter { index ->
                constructor.parameterTypes[index] == List::class.java
            }
        val ownerIndex = ownerIndexes.single()
        val listIndex = listIndexes.single()
        val keyIndex = 0
        val pendingOrder = ThreadLocal<Pair<SearchResultOrdering.ReorderedRoot, Any>?>()

        hooks.hookConstructor(
            constructor,
            before = { param ->
                pendingOrder.set(null)
                val owner = param.args[ownerIndex]
                val children = param.args[listIndex] as? List<*>
                val key = param.args[keyIndex]
                if (owner != null && rootClass.isInstance(owner) && children != null) {
                    val search = key?.let { owners.bindRootFromStream(owner, it) }
                    if (search != null) refresh.observeRootSnapshot(owner, children)
                    if (search != null && refresh.isCurrentRoot(owner) &&
                        children.none { it == null }
                    ) {
                        val reordered =
                            ordering.reorderRootWithPlan(
                                owner,
                                ordering.orderFor(owner),
                                children.filterNotNull(),
                            )
                        if (reordered != null) {
                            param.args[listIndex] = reordered.children
                            pendingOrder.set(reordered to owner)
                        }
                    }
                }
            },
            after = { param ->
                val pending = pendingOrder.get()
                pendingOrder.set(null)
                val snapshot = param.thisObject
                if (pending != null && snapshot != null && hooks.isActive()) {
                    val (reordered, rootNode) = pending
                    ordering.markPublished(rootNode, reordered)
                    refresh.onReordered(rootNode, snapshot, reordered.plan)
                }
            },
        )
        hooks.hook(refreshChild) { chain ->
            val result = chain.proceed()
            try {
                chain.thisObject?.let(refresh::observeGroupProgress)
            } catch (exception: Exception) {
                hooks.disable(exception)
            }
            result
        }
    }
}
