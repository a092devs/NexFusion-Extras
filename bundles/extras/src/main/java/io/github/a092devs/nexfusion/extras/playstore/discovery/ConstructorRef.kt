// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.discovery

import java.lang.reflect.Constructor

data class ConstructorRef(
    val className: String,
    val paramTypeNames: List<String>,
) {
    fun resolve(classLoader: ClassLoader): Constructor<*> {
        val declaringClass = classLoader.loadClass(className)
        val parameterTypes = paramTypeNames.map { resolveType(classLoader, it) }.toTypedArray()
        return declaringClass.getDeclaredConstructor(*parameterTypes).apply {
            isAccessible = true
        }
    }
}
