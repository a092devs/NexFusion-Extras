// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.discovery

internal fun resolveType(
    classLoader: ClassLoader,
    typeName: String,
): Class<*> =
    when (typeName) {
        "boolean" -> Boolean::class.javaPrimitiveType!!
        "byte" -> Byte::class.javaPrimitiveType!!
        "byte[]" -> ByteArray::class.java
        "char" -> Char::class.javaPrimitiveType!!
        "double" -> Double::class.javaPrimitiveType!!
        "float" -> Float::class.javaPrimitiveType!!
        "int" -> Int::class.javaPrimitiveType!!
        "long" -> Long::class.javaPrimitiveType!!
        "short" -> Short::class.javaPrimitiveType!!
        "void" -> Void.TYPE
        else -> classLoader.loadClass(typeName)
    }
