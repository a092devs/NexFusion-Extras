// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.playstore.discovery.ResolvedTargets
import java.lang.reflect.Field
import java.lang.reflect.Modifier

object SearchSuggestionFilter {
    fun install(
        classLoader: ClassLoader,
        targets: ResolvedTargets.Suggestion,
    ) {
        val constructor = targets.constructor.resolve(classLoader)
        val adInfoField = targets.adInfoField.resolve(classLoader)
        val fieldCount =
            constructor.declaringClass.declaredFields.count { field ->
                !Modifier.isStatic(field.modifiers)
            }
        val defaultMaskIndex = fieldCount.takeIf { constructor.parameterCount > fieldCount }
        val interceptor = SearchSuggestionInterceptor(adInfoField, defaultMaskIndex)
        XposedBridge.hookMethod(
            constructor,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val replacement = runCatching {
                        interceptor.filterArgs(param.args)
                    }.onFailure {
                        PatcherLog.error(it) { "PlayStore: search suggestion filtering failed" }
                    }.getOrNull() ?: return
                    for (i in replacement.indices) {
                        param.args[i] = replacement[i]
                    }
                }
            },
        )
    }

    private class SearchSuggestionInterceptor(
        private val adInfoField: Field,
        private val defaultMaskIndex: Int?,
    ) {
        fun filterArgs(args: Array<Any?>): Array<Any?>? {
            val suggestions = args.getOrNull(SUGGESTION_LIST_INDEX) as? List<*> ?: return null
            if (suggestions.isEmpty()) return null
            val adCount = args.getOrNull(AD_COUNT_INDEX) as? Int
            val matched = BooleanArray(suggestions.size)
            var matchCount = 0
            for (index in suggestions.indices) {
                val suggestion = suggestions[index]
                if (suggestion != null &&
                    adInfoField.declaringClass.isInstance(suggestion) &&
                    adInfoField.get(suggestion) != null
                ) {
                    matched[index] = true
                    matchCount++
                }
            }
            if (matchCount == 0) return null

            if (adCount == null || adCount != matchCount) return null
            if (defaultMaskIndex != null) {
                val mask = args.getOrNull(defaultMaskIndex) as? Int ?: return null
                if ((mask and AD_COUNT_DEFAULT_BIT) != 0) return null
            }

            val filtered = ArrayList<Any?>(suggestions.size - matchCount)
            for (index in suggestions.indices) {
                if (!matched[index]) filtered += suggestions[index]
            }
            val arguments = args.copyOf()
            arguments[SUGGESTION_LIST_INDEX] = filtered
            arguments[AD_COUNT_INDEX] = 0
            return arguments
        }
    }

    private const val SUGGESTION_LIST_INDEX = 0
    private const val AD_COUNT_INDEX = 2
    private const val AD_COUNT_DEFAULT_BIT = 1 shl AD_COUNT_INDEX
}
