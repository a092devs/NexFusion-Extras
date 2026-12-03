package io.github.a092devs.nexfusion.extras.discord

import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Port of `Themes`, `Fonts`, and `SysColors` from `revenge-xposed` (GPL-3.0).
 */
internal object DiscordAppearance {
    private val fontExecutor = Executors.newSingleThreadExecutor()

    fun installThemes(context: Context, classLoader: ClassLoader) {
        val themeFile = File(File(context.filesDir, DiscordConstants.FILES_DIR), "current-theme.json")
        if (!themeFile.exists()) {
            DiscordRevengeUpdater.contributePayload("hasThemeSupport", true)
            DiscordRevengeUpdater.contributePayload("storedTheme", null)
            return
        }

        val themeJson = runCatching {
            val text = themeFile.readText().trim()
            if (text.isEmpty() || text == "{}" || text == "null") null else JSONObject(text)
        }.getOrNull()

        DiscordRevengeUpdater.contributePayload("hasThemeSupport", true)
        DiscordRevengeUpdater.contributePayload("storedTheme", themeJson)
        if (themeJson == null) return

        val data = themeJson.optJSONObject("data") ?: return
        val semanticColors = data.optJSONObject("semanticColors")
        val rawColors = data.optJSONObject("rawColors")

        val darkTheme = XposedHelpers.findClassIfExists("com.discord.theme.DarkerTheme", classLoader)
        val lightTheme = XposedHelpers.findClassIfExists("com.discord.theme.LightTheme", classLoader)

        if (semanticColors != null && (darkTheme != null || lightTheme != null)) {
            val keys = semanticColors.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val values = semanticColors.optJSONArray(key) ?: continue
                val methodName = "get" + key.split("_").joinToString("") { part ->
                    part.lowercase().replaceFirstChar { it.uppercase() }
                }
                for (i in 0 until minOf(values.length(), 2)) {
                    val colorStr = values.optString(i).takeIf { it.isNotEmpty() } ?: continue
                    val target = (if (i == 0) darkTheme else lightTheme) ?: continue
                    val colorInt = parseHexColor(colorStr) ?: continue
                    runCatching {
                        val method = target.getDeclaredMethod(methodName)
                        XposedBridge.hookMethod(method, object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                param.result = colorInt
                            }
                        })
                    }
                }
            }
        }

        if (rawColors != null && rawColors.length() > 0) {
            val rawMap = HashMap<String, Int>()
            val keys = rawColors.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                parseHexColor(rawColors.optString(k))?.let { rawMap[k.lowercase()] = it }
            }
            if (rawMap.isNotEmpty()) {
                val colorUtils = XposedHelpers.findClassIfExists("com.discord.theme.utils.ColorUtilsKt", classLoader)
                if (colorUtils != null) {
                    val hook = object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val arg0 = param.args.getOrNull(0) ?: return
                            val res = if (arg0 is Context) arg0.resources else (arg0 as? Resources) ?: return
                            val resId = param.args.getOrNull(1) as? Int ?: return
                            val entryName = runCatching { res.getResourceEntryName(resId) }.getOrNull() ?: return
                            rawMap[entryName]?.let { param.result = it }
                        }
                    }
                    runCatching {
                        XposedBridge.hookMethod(
                            colorUtils.getMethod("getColorCompat", Resources::class.java, Int::class.javaPrimitiveType, Resources.Theme::class.java),
                            hook,
                        )
                    }
                    runCatching {
                        XposedBridge.hookMethod(
                            colorUtils.getMethod("getColorCompat", Context::class.java, Int::class.javaPrimitiveType),
                            hook,
                        )
                    }
                }
            }
        }
    }

    fun installFonts(context: Context, classLoader: ClassLoader) {
        DiscordRevengeUpdater.contributePayload("fontPatch", 2)

        val filesRoot = File(context.filesDir, DiscordConstants.FILES_DIR).apply { mkdirs() }
        val fontDefFile = File(filesRoot, "fonts.json")
        var fontsAbsPath: String? = null

        if (fontDefFile.exists()) {
            runCatching {
                val def = JSONObject(fontDefFile.readText())
                val setName = def.optString("name").takeIf { it.isNotBlank() }
                val main = def.optJSONObject("main")
                if (setName != null && main != null) {
                    val setDir = File(File(filesRoot, "downloads/fonts"), setName).apply { mkdirs() }
                    fontsAbsPath = setDir.absolutePath + "/"
                    fontExecutor.execute {
                        val keys = main.keys()
                        while (keys.hasNext()) {
                            val fontName = keys.next()
                            val url = main.optString(fontName).takeIf { it.isNotBlank() } ?: continue
                            val ext = url.substringAfterLast('.', "ttf").substringBefore('?')
                            val outFile = File(setDir, "$fontName.$ext")
                            if (!outFile.exists()) {
                                runCatching {
                                    val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                                        connectTimeout = 8000
                                        readTimeout = 8000
                                    }
                                    if (conn.responseCode == HttpURLConnection.HTTP_OK) {
                                        outFile.writeBytes(conn.inputStream.use { it.readBytes() })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        val fontManager = XposedHelpers.findClassIfExists("com.facebook.react.common.assets.ReactFontManager\$Companion", classLoader)
            ?: XposedHelpers.findClassIfExists("com.facebook.react.views.text.ReactFontManager\$Companion", classLoader)
            ?: return

        runCatching {
            val createAssetTypeface = fontManager.getMethod(
                "createAssetTypeface",
                String::class.java,
                Int::class.javaPrimitiveType,
                AssetManager::class.java,
            )
            XposedBridge.hookMethod(createAssetTypeface, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val dir = fontsAbsPath ?: return
                    val family = param.args.getOrNull(0)?.toString() ?: return
                    val match = File(dir).listFiles()?.firstOrNull {
                        it.isFile && it.nameWithoutExtension.equals(family, ignoreCase = true)
                    } ?: return
                    runCatching {
                        val tf = Typeface.createFromFile(match)
                        val style = param.args.getOrNull(1) as? Int ?: Typeface.NORMAL
                        param.result = Typeface.create(tf, style)
                    }
                }
            })
        }.onFailure { PatcherLog.info(it) { "Discord Fonts: createAssetTypeface hook failed" } }
    }

    fun installSysColors(context: Context) {
        val supported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        DiscordRevengeUpdater.contributePayload("isSysColorsSupported", supported)
        if (!supported) return

        val accents = arrayOf("accent1", "accent2", "accent3", "neutral1", "neutral2")
        val shades = arrayOf(0, 10, 50, 100, 200, 300, 400, 500, 600, 700, 800, 900, 1000)
        val sysColors = JSONObject()
        for (accent in accents) {
            val arr = JSONArray()
            for (shade in shades) {
                val name = "system_${accent}_$shade"
                val resId = runCatching { android.R.color::class.java.getField(name).getInt(null) }.getOrElse { 0 }
                val rgb = if (resId != 0) context.getColor(resId) else 0
                arr.put(String.format("#%06X", 0xFFFFFF and rgb))
            }
            sysColors.put(accent, arr)
        }
        DiscordRevengeUpdater.contributePayload("sysColors", sysColors)
    }

    private fun parseHexColor(hex: String): Int? = runCatching {
        if (hex.length == 9 && hex.startsWith("#")) {
            val alpha = hex.substring(7, 9)
            val rrggbb = hex.substring(1, 7)
            Color.parseColor("#$alpha$rrggbb")
        } else {
            Color.parseColor(hex)
        }
    }.getOrNull()
}
