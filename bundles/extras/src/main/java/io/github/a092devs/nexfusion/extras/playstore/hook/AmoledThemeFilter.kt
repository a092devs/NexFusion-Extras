// Ported from hxreborn/playstore-adblock (GPL-3.0).
// https://github.com/hxreborn/playstore-adblock
// Copyright (C) 2026 hxreborn and contributors
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.playstore.hook

import android.app.Activity
import android.app.Application
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Bundle
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers

internal object AmoledThemeFilter {
    private const val ELEVATED_SURFACE_BLACK = 0xFF0A0A0A.toInt()

    fun install(appContext: Application) {
        fun isNightMode(): Boolean =
            (appContext.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                Configuration.UI_MODE_NIGHT_YES

        XposedBridge.hookAllMethods(
            Activity::class.java,
            "onCreate",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!isNightMode()) return
                    val activity = param.thisObject as? Activity ?: return
                    val window = activity.window ?: return
                    window.setBackgroundDrawable(ColorDrawable(Color.BLACK))
                    @Suppress("DEPRECATION")
                    runCatching {
                        window.statusBarColor = Color.BLACK
                        window.navigationBarColor = Color.BLACK
                    }
                }
            },
        )

        val paintSetColorInt = XposedHelpers.findMethodExact(
            Paint::class.java,
            "setColor",
            Int::class.javaPrimitiveType,
        )
        XposedBridge.hookMethod(
            paintSetColorInt,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!isNightMode()) return
                    val color = param.args[0] as? Int ?: return
                    val mapped = mapDarkSurface(color)
                    if (mapped != color) {
                        param.args[0] = mapped
                    }
                }
            },
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching {
                val paintSetColorLong = XposedHelpers.findMethodExact(
                    Paint::class.java,
                    "setColor",
                    Long::class.javaPrimitiveType,
                )
                XposedBridge.hookMethod(
                    paintSetColorLong,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!isNightMode()) return
                            val colorLong = param.args[0] as? Long ?: return
                            if (!Color.isSrgb(colorLong)) return
                            val argb = Color.toArgb(colorLong)
                            val mapped = mapDarkSurface(argb)
                            if (mapped != argb) {
                                param.args[0] = Color.pack(mapped)
                            }
                        }
                    },
                )
            }
        }

        XposedBridge.hookMethod(
            XposedHelpers.findMethodExact(
                Resources::class.java,
                "getColor",
                Int::class.javaPrimitiveType,
                Resources.Theme::class.java,
            ),
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!isNightMode()) return
                    val color = param.result as? Int ?: return
                    val mapped = mapDarkSurface(color)
                    if (mapped != color) {
                        param.result = mapped
                    }
                }
            },
        )

        PatcherLog.info { "PlayStore: AmoledThemeFilter installed" }
    }

    private fun mapDarkSurface(color: Int): Int {
        if ((color ushr 24) != 0xFF) return color
        val r = (color ushr 16) and 0xFF
        val g = (color ushr 8) and 0xFF
        val b = color and 0xFF
        val max = maxOf(r, g, b)
        if (max > 42 || max == 0) return color
        val min = minOf(r, g, b)
        if (max - min > 14) return color
        return if (max <= 26) Color.BLACK else ELEVATED_SURFACE_BLACK
    }
}
