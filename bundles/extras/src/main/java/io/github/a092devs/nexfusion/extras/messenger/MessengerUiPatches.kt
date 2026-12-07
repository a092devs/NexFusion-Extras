package io.github.a092devs.nexfusion.extras.messenger

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import app.hushmessenger.extension.NoteLimit
import app.hushmessenger.extension.RefreshRate
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import io.github.a092devs.nexfusion.patch
import org.luckypray.dexkit.query.enums.StringMatchType

private val msg_pymkMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("PeopleYouMayKnowSectionDataSource"), StringMatchType.Contains)
        }
    }
}

private val msg_metaAiSearchMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("meta_ai_search"), StringMatchType.Contains)
        }
    }
}

private val msg_storiesTrayMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("stories_tray_inbox"), StringMatchType.Contains)
        }
    }
}

private val msg_tabBadgeMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("tab_badge_count"), StringMatchType.Contains)
        }
    }
}

val MessengerHidePeopleYouMayKnowPatch = patch(
    name = "Hide People You May Know",
    description = "Hides suggested people in Messenger chats, search, stories, and tabs.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_pymkMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == java.util.List::class.java) param.result = emptyList<Any>()
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: HidePYMK hook skipped" } }
}

val MessengerHideStoriesAndNotesPatch = patch(
    name = "Hide stories and notes",
    description = "Hides the stories and notes row above your chats in Messenger.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_storiesTrayMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == java.util.List::class.java) param.result = emptyList<Any>()
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: HideStoriesAndNotes hook skipped" } }
}

val MessengerHideMetaAiPatch = patch(
    name = "Hide Meta AI clutter",
    description = "Hides Meta AI buttons, search prompts, and AI suggestions in Messenger.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_metaAiSearchMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == Boolean::class.javaPrimitiveType) param.result = false
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: HideMetaAI hook skipped" } }
}

val MessengerHideTabBadgesPatch = patch(
    name = "Hide tab & unread badges",
    description = "Hides unread count badges on Messenger navigation tabs.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_tabBadgeMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == Int::class.javaPrimitiveType) param.result = 0
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: HideTabBadges hook skipped" } }
}

val MessengerLongerNotesPatch = patch(
    name = "Longer Messenger notes",
    description = "Increases the character limit for Messenger status notes.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        val lengthFilter = XposedHelpers.findClass("android.text.InputFilter\$LengthFilter", classLoader)
        for (m in lengthFilter.declaredMethods) {
            if (m.name == "getMax") {
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            val stock = param.result as? Int ?: return
                            param.result = NoteLimit.raise(null, stock)
                        }
                    },
                )
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: LongerNotes hook skipped" } }
}

val MessengerAmoledThemePatch = patch(
    name = "AMOLED dark theme",
    description = "Applies pure black AMOLED backgrounds in Messenger dark mode.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val nightMask = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                    if (nightMask == Configuration.UI_MODE_NIGHT_YES) {
                        activity.window?.apply {
                            setBackgroundDrawable(ColorDrawable(Color.BLACK))
                            @Suppress("DEPRECATION")
                            statusBarColor = Color.BLACK
                            @Suppress("DEPRECATION")
                            navigationBarColor = Color.BLACK
                        }
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "Messenger: AmoledTheme hook skipped" } }
}

val MessengerSystemFontPatch = patch(
    name = "Use system font",
    description = "Uses your device system font instead of Messenger's bundled font.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        val tf = Typeface::class.java
        for (m in tf.declaredMethods) {
            if (m.name == "createFromAsset") {
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            param.result = Typeface.DEFAULT
                        }
                    },
                )
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: SystemFont hook skipped" } }
}

val MessengerRefreshRatePatch = patch(
    name = "High screen refresh rate",
    description = "Requests the highest available screen refresh rate inside Messenger.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    RefreshRate.resumed(activity)
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "Messenger: RefreshRate hook skipped" } }
}

val MessengerOpenLinksExternallyPatch = patch(
    name = "Open links in external browser",
    description = "Opens web links in your default browser instead of Messenger's in-app browser.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "startActivity",
            Intent::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val intent = param.args.firstOrNull() as? Intent ?: return
                    val cls = intent.component?.className.orEmpty()
                    if (cls.contains("BrowserLiteActivity") || cls.contains("InAppBrowser")) {
                        val uri = intent.data ?: intent.getStringExtra("url")?.let { Uri.parse(it) } ?: return
                        if (uri.scheme?.startsWith("http") == true) {
                            param.args[0] = Intent(Intent.ACTION_VIEW, uri)
                        }
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "Messenger: OpenLinksExternally hook skipped" } }
}
