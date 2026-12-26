// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.playstore.discovery.ResolvedTargets
import java.lang.reflect.Method

object SpotlightHeaderFilter {
    fun install(
        classLoader: ClassLoader,
        targets: ResolvedTargets.Resolved,
        spotlight: ResolvedTargets.Spotlight,
    ) {
        val interceptor =
            SpotlightHeaderInterceptor(
                tabDefaultInstance =
                    requireNotNull(
                        spotlight.tabDefaultInstanceField.resolve(classLoader).get(null),
                    ),
                toByteArrayMethod = targets.protobufToByteArrayMethod.resolve(classLoader),
                editor = ProtoEditor.from(classLoader, targets),
            )
        XposedBridge.hookMethod(
            spotlight.tabAccessor.resolve(classLoader),
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val tab = param.result ?: return
                    param.result = interceptor.filterTab(tab)
                }
            },
        )
    }

    internal fun withoutHeaderFields(serializedTab: ByteArray): ByteArray? =
        ProtoWire.withoutFields(serializedTab, HEADER_FIELDS)

    private class SpotlightHeaderInterceptor(
        private val tabDefaultInstance: Any,
        private val toByteArrayMethod: Method,
        private val editor: ProtoEditor,
    ) {
        @Volatile
        private var lastRewrite: TabRewrite? = null

        fun filterTab(tab: Any): Any {
            lastRewrite?.takeIf { rewrite -> rewrite.original === tab }?.let { rewrite ->
                return rewrite.result
            }
            val result =
                try {
                    withoutHeader(tab)
                } catch (exception: Exception) {
                    PatcherLog.error(exception) { "PlayStore: spotlight header removal failed" }
                    return tab
                }
            lastRewrite = TabRewrite(tab, result)
            return result
        }

        private fun withoutHeader(tab: Any): Any {
            val bytes = toByteArrayMethod.invoke(tab) as ByteArray
            val retained = withoutHeaderFields(bytes) ?: return tab
            return editor.parseBytes(tabDefaultInstance, retained)
        }
    }

    private class TabRewrite(
        val original: Any,
        val result: Any,
    )

    private const val INLINE_HEADER_FIELD = 12
    private const val HEADER_REQUEST_FIELD = 15
    private val HEADER_FIELDS = setOf(INLINE_HEADER_FIELD, HEADER_REQUEST_FIELD)
}
