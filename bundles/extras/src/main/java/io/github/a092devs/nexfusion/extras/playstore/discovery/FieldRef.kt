// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.discovery

import java.lang.reflect.Field

data class FieldRef(
    val className: String,
    val fieldName: String,
) {
    fun resolve(classLoader: ClassLoader): Field =
        classLoader.loadClass(className).getDeclaredField(fieldName).apply {
            isAccessible = true
        }
}
