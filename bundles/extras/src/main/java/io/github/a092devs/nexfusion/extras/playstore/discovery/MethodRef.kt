// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.discovery

import java.lang.reflect.Method

data class MethodRef(
    val className: String,
    val methodName: String,
    val returnTypeName: String,
    val paramTypeNames: List<String>,
) {
    fun resolve(classLoader: ClassLoader): Method {
        val declaringClass = classLoader.loadClass(className)
        val parameterTypes = paramTypeNames.map { resolveType(classLoader, it) }.toTypedArray()
        val returnType = resolveType(classLoader, returnTypeName)
        return declaringClass.declaredMethods
            .single { method ->
                method.name == methodName &&
                    method.returnType == returnType &&
                    method.parameterTypes.contentEquals(parameterTypes)
            }.apply {
                isAccessible = true
            }
    }
}
