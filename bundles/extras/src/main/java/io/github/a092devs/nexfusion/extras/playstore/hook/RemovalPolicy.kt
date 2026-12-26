// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

interface RemovalPolicy {
    fun classify(presentation: Any): Int

    fun isRemovable(case: Int): Boolean

    fun caseName(case: Int): String

    // Cases that come from the person's own filter switches, as opposed to ads.
    fun isUserFilter(case: Int): Boolean = false

    fun orderingContext(parent: Any): Any? = null

    fun strippedPresentation(
        presentation: Any,
        editor: ProtoEditor,
    ): Any? = null

    fun orderedChildren(
        context: Any,
        nodeId: Any,
        presentation: Any?,
        childIds: List<Any>,
        nodeFor: (Any) -> Any?,
        childNodesFor: (Any) -> List<Any?> = { emptyList() },
    ): List<Any>? = null
}
