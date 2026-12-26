// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.playstore.discovery.HookGroup
import io.github.a092devs.nexfusion.extras.playstore.discovery.ResolvedTargets
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.IdentityHashMap

object StreamCacheFilter {
    fun install(
        classLoader: ClassLoader,
        targets: ResolvedTargets.Resolved,
        classifier: RemovalPolicy,
    ) {
        val positions =
            requireNotNull(HookGroup.cacheArguments(targets)) {
                "cache assembly arguments not derivable from " +
                    "${targets.cacheAssemblyMethod.paramTypeNames}"
            }
        val method = targets.cacheAssemblyMethod.resolve(classLoader)
        val nodeClass = classLoader.loadClass(targets.presentationAccessor.className)
        val editor = ProtoEditor.from(classLoader, targets)
        val transformer =
            CacheGraphTransformer(
                nodeClass = nodeClass,
                presentationAccessor = targets.presentationAccessor.resolve(classLoader),
                nodeChildrenField = targets.cacheNodeChildrenField.resolve(classLoader),
                pageBoundariesField =
                    targets.cachePageBoundariesField.resolve(classLoader),
                pageBoundariesCopyMethod =
                    targets.cachePageBoundariesCopyMethod.resolve(classLoader),
                childIdsField = targets.childIdsField.resolve(classLoader),
                childPresenceField = targets.childPresenceField.resolve(classLoader),
                childContinuationField =
                    targets.childContinuationField.resolve(classLoader),
                childKeyMethod = targets.childKeyMethod.resolve(classLoader),
                classifier = classifier,
                editor = editor,
            )
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val replacement = runCatching {
                        transformer.transform(
                            root = param.args.getOrNull(positions.root),
                            rootChildren = param.args.getOrNull(positions.rootChildren),
                            nodes = param.args.getOrNull(positions.nodes),
                        )
                    }.onFailure {
                        PatcherLog.error(it) { "PlayStore: stream cache filtering failed" }
                    }.getOrNull() ?: return
                    param.args[positions.root] = replacement.root
                    param.args[positions.rootChildren] = replacement.rootChildren
                    param.args[positions.nodes] = replacement.nodes
                }
            },
        )
    }

    private class CacheGraphTransformer(
        private val nodeClass: Class<*>,
        private val presentationAccessor: Method,
        private val nodeChildrenField: Field,
        private val pageBoundariesField: Field,
        private val pageBoundariesCopyMethod: Method,
        private val childIdsField: Field,
        private val childPresenceField: Field,
        private val childContinuationField: Field,
        private val childKeyMethod: Method,
        private val classifier: RemovalPolicy,
        private val editor: ProtoEditor,
    ) {
        fun transform(
            root: Any?,
            rootChildren: Any?,
            nodes: Any?,
        ): Replacement? {
            if (root == null || !nodeClass.isInstance(root)) return null
            val rootList = rootChildren as? List<*> ?: return null
            val nodeMap = nodes as? Map<*, *> ?: return null
            if (nodeMap.isEmpty()) return null
            if (nodeMap.entries.any { entry ->
                    entry.key !is String || !nodeClass.isInstance(entry.value)
                }
            ) {
                return null
            }

            val keyCache = IdentityHashMap<Any, String>()
            val keyFor = { child: Any ->
                keyCache[child]
                    ?: (childKeyMethod.invoke(null, child) as String).also { key ->
                        keyCache[child] = key
                    }
            }
            val records =
                nodeMap.entries.associate { entry ->
                    val key = entry.key as String
                    val node = requireNotNull(entry.value)
                    key to record(node, keyFor)
                }
            val removableCasesByKey = LinkedHashMap<String, Int>()
            val presentationRewrites = HashMap<String, Pair<Field, Any>>()
            for ((key, record) in records) {
                val presentation = presentationAccessor.invoke(record.node) ?: continue
                val case = classifier.classify(presentation)
                if (classifier.isRemovable(case)) {
                    removableCasesByKey[key] = case
                } else {
                    classifier.strippedPresentation(presentation, editor)?.let { stripped ->
                        presentationField(record.node, presentation)?.let { field ->
                            presentationRewrites[key] = field to stripped
                        }
                    }
                }
            }
            val rootCase = presentationAccessor.invoke(root)?.let(classifier::classify) ?: 0
            if (classifier.isRemovable(rootCase)) {
                PatcherLog.info {
                    "PlayStore: cache assembly root is removable case=${classifier.caseName(rootCase)} " +
                        "and cannot be removed by rewriting this call"
                }
            }
            if (removableCasesByKey.isEmpty() && presentationRewrites.isEmpty()) return null

            val rootRecord = record(root, keyFor)
            val parentMap =
                records.mapValues { (_, record) ->
                    RemovableNodes.Parent(
                        record.childKeys,
                        record.hasContinuation,
                    )
                }
            var removableKeys = RemovableNodes.select(removableCasesByKey.keys, parentMap)
            if (rootList.isNotEmpty() &&
                rootList.all { child -> child != null && keyFor(child) in removableKeys }
            ) {
                // An empty first page makes the Apps tab show "No results found" instead of
                // fetching more, so one shelf the person filtered stays.
                val isUserFilter = { key: String ->
                    classifier.isUserFilter(removableCasesByKey[key] ?: 0)
                }
                val rootKeys = rootList.mapNotNull { child -> child?.let(keyFor) }.toSet()
                val keep =
                    RemovableNodes.topmost(
                        removableCasesByKey.keys.filter { it in rootKeys && isUserFilter(it) },
                        removableCasesByKey.keys,
                        parentMap,
                    )
                if (keep != null) {
                    removableKeys =
                        RemovableNodes.selectKeeping(
                            removableCasesByKey.keys,
                            keep,
                            parentMap,
                            isUserFilter,
                        )
                }
            }

            val filteredRootChildren =
                rootList.filterNot { child ->
                    child != null && keyFor(child) in removableKeys
                }
            var replacementRoot = root
            val filteredRootNode = filterNode(rootRecord, removableKeys)
            if (filteredRootNode != null) replacementRoot = filteredRootNode

            val replacementNodes = LinkedHashMap<Any?, Any?>(nodeMap)
            var changedNodes = replacementNodes.keys.removeAll(removableKeys)
            for ((key, record) in records) {
                if (key in removableKeys) continue
                val filteredNode = filterNode(record, removableKeys)
                val replacementNode =
                    presentationRewrites[key]?.let { (field, stripped) ->
                        try {
                            editor.copy(filteredNode ?: record.node) { mutableNode ->
                                field.set(mutableNode, stripped)
                            }
                        } catch (exception: Exception) {
                            PatcherLog.info(exception) { "PlayStore: cache presentation rewrite skipped" }
                            filteredNode
                        }
                    } ?: filteredNode ?: continue
                replacementNodes[key] = replacementNode
                changedNodes = true
            }
            if (filteredRootChildren.size == rootList.size &&
                replacementRoot === root &&
                !changedNodes
            ) {
                return null
            }

            if (PatcherLog.verbose) {
                PatcherLog.info {
                    "PlayStore: cache removal removable=${removableKeys.size} " +
                        "strippedPresentations=${presentationRewrites.size} " +
                        "children=${rootList.size}->${filteredRootChildren.size} " +
                        "nodes=${nodeMap.size}"
                }
            }
            return Replacement(replacementRoot, filteredRootChildren, replacementNodes)
        }

        private val resolvedPresentationField =
            if (classifier is PresentationClassifier) {
                null
            } else {
                nodeClass.declaredFields
                    .filter { field ->
                        !Modifier.isStatic(field.modifiers) &&
                            (
                                field.type == Any::class.java ||
                                    field.type == presentationAccessor.returnType
                            )
                    }.singleOrNull()
                    ?.apply { isAccessible = true }
            }

        private fun presentationField(
            node: Any,
            presentation: Any,
        ): Field? = resolvedPresentationField?.takeIf { it.get(node) === presentation }

        private fun record(
            node: Any,
            keyFor: (Any) -> String,
        ): NodeRecord {
            val children = nodeChildrenField.get(node)
            val childIds =
                (children?.let(childIdsField::get) as? List<*>)
                    .orEmpty()
                    .filterNotNull()
            val pageBoundaries =
                (pageBoundariesField.get(node) as? List<*>)
                    .orEmpty()
                    .map { value -> value as Int }
            val hasContinuation =
                children != null &&
                    (
                        childPresenceField.getInt(children) and CONTINUATION_PRESENT != 0 ||
                            !(childContinuationField.get(children) as? String).isNullOrEmpty()
                    )
            return NodeRecord(
                node = node,
                children = children,
                childIds = childIds,
                childKeys = childIds.map(keyFor),
                pageBoundaries = pageBoundaries,
                hasContinuation = hasContinuation,
            )
        }

        private fun filterNode(
            record: NodeRecord,
            removableKeys: Set<String>,
        ): Any? {
            val children = record.children ?: return null
            if (record.childKeys.none(removableKeys::contains)) return null
            val retained =
                record.childIds.filterIndexed { index, _ ->
                    record.childKeys[index] !in removableKeys
                }
            val replacementChildren =
                editor.copy(children) { mutableChildren ->
                    editor.replaceList(mutableChildren, childIdsField, retained)
                }
            val replacementBoundaries = remapBoundaries(record, removableKeys)
            return editor.copy(record.node) { mutableNode ->
                nodeChildrenField.set(mutableNode, replacementChildren)
                editor.replaceList(
                    owner = mutableNode,
                    field = pageBoundariesField,
                    values = replacementBoundaries,
                    copyMethod = pageBoundariesCopyMethod,
                )
            }
        }

        private fun remapBoundaries(
            record: NodeRecord,
            removableKeys: Set<String>,
        ): List<Int> {
            var previous = 0
            var retained = 0
            return record.pageBoundaries.map { boundary ->
                require(boundary in previous..record.childIds.size)
                for (index in previous until boundary) {
                    if (record.childKeys[index] !in removableKeys) retained++
                }
                previous = boundary
                retained
            }
        }
    }

    private data class NodeRecord(
        val node: Any,
        val children: Any?,
        val childIds: List<Any>,
        val childKeys: List<String>,
        val pageBoundaries: List<Int>,
        val hasContinuation: Boolean,
    )

    private data class Replacement(
        val root: Any,
        val rootChildren: List<*>,
        val nodes: Map<Any?, Any?>,
    )

    private const val CONTINUATION_PRESENT = 1
}
