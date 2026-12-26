// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.playstore.discovery.ResolvedTargets
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

object StreamNodeFilter {
    fun install(
        classLoader: ClassLoader,
        targets: ResolvedTargets.Resolved,
        classifier: RemovalPolicy,
    ) {
        val method = targets.streamDataMethod.resolve(classLoader)
        val streamChildrenField = targets.streamChildrenField.resolve(classLoader)
        val childHandlersField = targets.childHandlersField.resolve(classLoader)
        val childIdField = targets.childIdField.resolve(classLoader)
        val nodeField = targets.nodeField.resolve(classLoader)
        val presentationAccessor = targets.presentationAccessor.resolve(classLoader)
        val streamDataClass = classLoader.loadClass(targets.streamDataMethod.returnTypeName)
        val streamDataConstructor = targets.streamDataConstructor.resolve(classLoader)
        val hasMoreField =
            streamDataClass.declaredFields
                .single { field ->
                    !Modifier.isStatic(field.modifiers) &&
                        field.type == Boolean::class.javaPrimitiveType
                }.apply { isAccessible = true }
        val interceptor =
            StreamNodeInterceptor(
                streamChildrenField = streamChildrenField,
                childHandlersField = childHandlersField,
                childIdField = childIdField,
                nodeField = nodeField,
                presentationAccessor = presentationAccessor,
                classifier = classifier,
                streamDataConstructor = streamDataConstructor,
                hasMoreField = hasMoreField,
            )
        XposedBridge.hookMethod(
            method,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val result = param.result ?: return
                    param.result = runCatching {
                        interceptor.filter(param.thisObject, result, param.args.getOrNull(0))
                    }.onFailure {
                        PatcherLog.error(it) { "PlayStore: stream filtering failed" }
                    }.getOrDefault(result)
                }
            },
        )
    }

    internal class StreamNodeInterceptor(
        private val streamChildrenField: Field,
        private val childHandlersField: Field,
        private val childIdField: Field,
        private val nodeField: Field,
        private val presentationAccessor: Method,
        private val classifier: RemovalPolicy,
        private val streamDataConstructor: Constructor<*>,
        private val hasMoreField: Field,
        private val reportReorder: (Int) -> Unit = { count ->
            PatcherLog.info { "PlayStore: stream children reordered=$count" }
        },
        private val reportOrderingFailure: (Exception) -> Unit = {
            PatcherLog.error(it) { "PlayStore: search result ordering failed" }
        },
    ) {

        internal fun filter(
            parent: Any?,
            result: Any,
            failure: Any?,
        ): Any {
            parent ?: return result
            val children = streamChildrenField.get(result) as? List<*> ?: return result
            if (children.isEmpty()) return result
            val handlers = childHandlersField.get(parent) as? Array<*> ?: return result
            if (handlers.isEmpty()) return result

            val orderingContext = classifier.orderingContext(parent)
            val removableIds = HashSet<Any>()
            val nodesById = HashMap<Any, Any>()
            val handlersById = HashMap<Any, Any>()
            for (handler in handlers) {
                if (handler == null) continue
                val childId = childIdField.get(handler) ?: continue
                val node = nodeField.get(handler)
                if (classifier.isRemovable(presentationCase(node))) removableIds += childId
                if (orderingContext != null && node != null) {
                    nodesById[childId] = node
                    handlersById[childId] = handler
                }
            }
            if (removableIds.isEmpty() && orderingContext == null) return result

            val filtered = children.filterNotTo(ArrayList(children.size), removableIds::contains)
            if (filtered.size == children.size && orderingContext == null) return result

            val parentId = childIdField.get(parent)
            val parentNode = nodeField.get(parent)
            val parentPresentation = presentationAccessor.invoke(parentNode)
            val ordered =
                if (orderingContext != null && parentId != null && filtered.none { it == null }) {
                    safeOrder(reportOrderingFailure) {
                        classifier.orderedChildren(
                            orderingContext,
                            parentId,
                            parentPresentation,
                            filtered.filterNotNull(),
                            nodesById::get,
                        ) { childId -> nestedNodes(handlersById[childId]) }
                    }
                } else {
                    null
                }
            if (filtered.size == children.size && ordered == null) return result
            val hasMore = hasMoreField.getBoolean(result)
            val replacement =
                streamDataConstructor.newInstance(
                    parentId,
                    parentPresentation,
                    ordered ?: filtered,
                    hasMore,
                    failure,
                )
            if (ordered != null) reportReorder(ordered.size)
            return replacement
        }

        private fun nestedNodes(handler: Any?): List<Any?> {
            val nested = handler?.let(childHandlersField::get) as? Array<*>
            return nested.orEmpty().map { it?.let(nodeField::get) }
        }

        private fun presentationCase(node: Any?): Int {
            if (node == null) return 0
            val presentation = presentationAccessor.invoke(node) ?: return 0
            return classifier.classify(presentation)
        }
    }

    internal fun safeOrder(
        report: (Exception) -> Unit,
        order: () -> List<Any>?,
    ): List<Any>? =
        try {
            order()
        } catch (exception: Exception) {
            report(exception)
            null
        }
}
