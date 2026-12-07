package io.github.a092devs.nexfusion.extras.facebook

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.view.WindowManager
import app.morphe.extension.facebook.misc.LinkCleaner
import app.morphe.extension.facebook.settings.Settings
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.patch

val HideReadReceiptsPatch = patch(
    name = "Hide read receipts",
    description = "Prevents senders from seeing when you read chats inside Facebook.",
    use = false,
) {
    ensureFacebookContext()
    Settings.HIDE_READ_RECEIPTS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_read_receipts",
        "Hide read receipts",
        "Hides seen receipts in in-app chats.",
        "Chats & Comments",
    ) { Settings.HIDE_READ_RECEIPTS.save(it) }
}

val HideTypingIndicatorPatch = patch(
    name = "Hide typing indicator",
    description = "Hides your typing status in in-app chats and comment boxes.",
    use = false,
) {
    ensureFacebookContext()
    Settings.HIDE_CHAT_TYPING.save(true)
    Settings.HIDE_COMMENT_TYPING.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_typing",
        "Hide typing indicator",
        "Hides typing status in chats and comments.",
        "Chats & Comments",
    ) { enabled ->
        Settings.HIDE_CHAT_TYPING.save(enabled)
        Settings.HIDE_COMMENT_TYPING.save(enabled)
    }
}

val OriginalChatMediaPatch = patch(
    name = "Send chat photos and videos at original quality",
    description = "Sends photos and videos in Facebook chats at original quality.",
    use = false,
) {
    ensureFacebookContext()
    Settings.ORIGINAL_CHAT_MEDIA.save(true)
    NexFusionFacebookSettings.registerToggle(
        "original_chat_media",
        "Original chat media quality",
        "Sends chat photos and videos without downscaling.",
        "Chats & Comments",
    ) { Settings.ORIGINAL_CHAT_MEDIA.save(it) }
}

val SanitizeSharingLinksPatch = patch(
    name = "Sanitize sharing links",
    description = "Strips Facebook tracking parameters (sfnsn, ref, etc.) from shared and copied links.",
    use = true,
) {
    NexFusionFacebookSettings.registerToggle(
        "sanitize_links",
        "Sanitize sharing links",
        "Removes tracking parameters from shared Facebook links.",
        "Privacy & UI",
    )
    runCatching {
        Fingerprint(strings = listOf("sfnsn")).hookMethod {
            after { param ->
                val url = param.result as? String ?: return@after
                if (NexFusionFacebookSettings.isEnabled(appContext, "sanitize_links")) {
                    param.result = LinkCleaner.sanitizeShared(url)
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Facebook: SanitizeLinks hook skipped" } }
}

val OpenLinksExternallyPatch = patch(
    name = "Open links in external browser",
    description = "Opens web links in your default browser instead of Facebook's in-app browser.",
    use = false,
) {
    ensureFacebookContext()
    NexFusionFacebookSettings.registerToggle(
        "external_browser",
        "Open links externally",
        "Opens web links in your default browser.",
        "Privacy & UI",
    )
    runCatching {
        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "startActivity",
            Intent::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!NexFusionFacebookSettings.isEnabled(appContext, "external_browser", false)) return
                    val activity = param.thisObject as? Activity ?: return
                    val intent = param.args.firstOrNull() as? Intent ?: return
                    val targetCls = intent.component?.className.orEmpty()
                    if (targetCls.contains("BrowserLiteActivity") || targetCls.contains("InAppBrowser")) {
                        val uri = intent.data ?: intent.getStringExtra("url")?.let { Uri.parse(it) } ?: return
                        if (uri.scheme?.startsWith("http") == true) {
                            param.args[0] = Intent(Intent.ACTION_VIEW, uri)
                        }
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "Facebook: OpenLinksExternally hook skipped" } }
}

val AllowScreenshotsPatch = patch(
    name = "Allow screenshots",
    description = "Removes FLAG_SECURE restrictions so you can take screenshots and screen recordings anywhere.",
    use = true,
) {
    ensureFacebookContext()
    Settings.ALLOW_SCREENSHOTS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "allow_screenshots",
        "Allow screenshots",
        "Removes FLAG_SECURE screenshot restrictions.",
        "Privacy & UI",
    ) { Settings.ALLOW_SCREENSHOTS.save(it) }
    runCatching {
        val window = XposedHelpers.findClass("android.view.Window", classLoader)
        for (m in window.declaredMethods) {
            if (m.name == "setFlags" || m.name == "addFlags") {
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (!Settings.ALLOW_SCREENSHOTS.get()) return
                            if (param.args.isNotEmpty() && param.args[0] is Int) {
                                param.args[0] = (param.args[0] as Int) and WindowManager.LayoutParams.FLAG_SECURE.inv()
                            }
                        }
                    },
                )
            }
        }
    }.onFailure { PatcherLog.info(it) { "Facebook: AllowScreenshots hook skipped" } }
}

val BlockScreenshotDetectionPatch = patch(
    name = "Block screenshot detection",
    description = "Stops Facebook from detecting screenshots and screen recordings.",
    use = true,
) {
    ensureFacebookContext()
    Settings.BLOCK_SCREENSHOT_DETECTION.save(true)
    NexFusionFacebookSettings.registerToggle(
        "block_screenshot_detection",
        "Block screenshot detection",
        "Stops Facebook from detecting screenshots.",
        "Privacy & UI",
    ) { Settings.BLOCK_SCREENSHOT_DETECTION.save(it) }
}

val DontSaveSearchHistoryPatch = patch(
    name = "Don't save search history",
    description = "Stops Facebook from saving your search queries and opened search results.",
    use = false,
) {
    ensureFacebookContext()
    Settings.DONT_SAVE_SEARCH_HISTORY.save(true)
    NexFusionFacebookSettings.registerToggle(
        "dont_save_search",
        "Don't save search history",
        "Stops Facebook from saving your search history.",
        "Privacy & UI",
    ) { Settings.DONT_SAVE_SEARCH_HISTORY.save(it) }
}

val HideMetaAiInSearchPatch = patch(
    name = "Hide Meta AI in search",
    description = "Removes Meta AI answers, prompts, and suggestions from search.",
    use = false,
) {
    ensureFacebookContext()
    Settings.HIDE_META_AI_IN_SEARCH.save(true)
    Settings.HIDE_META_AI_SEARCH_TAB.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_meta_ai_search",
        "Hide Meta AI in search",
        "Removes Meta AI answers and tabs from search.",
        "Privacy & UI",
    ) { enabled ->
        Settings.HIDE_META_AI_IN_SEARCH.save(enabled)
        Settings.HIDE_META_AI_SEARCH_TAB.save(enabled)
    }
}

val AmoledThemePatch = patch(
    name = "AMOLED black theme",
    description = "Applies pure black backgrounds in Facebook's dark mode.",
    use = false,
) {
    ensureFacebookContext()
    Settings.AMOLED_FLAT_CARDS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "amoled_theme",
        "AMOLED black theme",
        "Applies pure black backgrounds in dark mode.",
        "Privacy & UI",
    ) { Settings.AMOLED_FLAT_CARDS.save(it) }
    runCatching {
        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (!Settings.AMOLED_FLAT_CARDS.get()) return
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
    }.onFailure { PatcherLog.info(it) { "Facebook: AmoledTheme hook skipped" } }
}

val TurnOffHapticsPatch = patch(
    name = "Turn off haptics",
    description = "Disables tactile vibration feedback when tapping and swiping in Facebook.",
    use = false,
) {
    ensureFacebookContext()
    Settings.TURN_OFF_HAPTICS.save(true)
    NexFusionFacebookSettings.registerToggle(
        "turn_off_haptics",
        "Turn off haptics",
        "Disables vibration feedback on taps and swipes.",
        "Privacy & UI",
    ) { Settings.TURN_OFF_HAPTICS.save(it) }
    hookAllConst("android.view.View", "performHapticFeedback", false)
}

val HideReelsTabPatch = patch(
    name = "Hide the Reels tab",
    description = "Removes the Reels/Video tab from Facebook's navigation bar.",
    use = false,
) {
    ensureFacebookContext()
    Settings.HIDE_REELS_TAB.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_reels_tab",
        "Hide Reels tab",
        "Removes the Reels tab from the navigation bar.",
        "Privacy & UI",
    ) { Settings.HIDE_REELS_TAB.save(it) }
}

val HideTabBadgesPatch = patch(
    name = "Hide tab badges",
    description = "Removes unread notification dots and counts from Facebook's tabs.",
    use = false,
) {
    ensureFacebookContext()
    Settings.HIDE_REELS_TAB_DOT.save(true)
    Settings.HIDE_HOME_TAB_BADGE.save(true)
    Settings.HIDE_FRIENDS_TAB_BADGE.save(true)
    Settings.HIDE_MARKETPLACE_TAB_BADGE.save(true)
    Settings.HIDE_NOTIFICATIONS_TAB_BADGE.save(true)
    Settings.HIDE_MENU_TAB_BADGE.save(true)
    Settings.HIDE_GROUPS_TAB_BADGE.save(true)
    NexFusionFacebookSettings.registerToggle(
        "hide_tab_badges",
        "Hide tab badges",
        "Removes unread dots and counts from navigation tabs.",
        "Privacy & UI",
    ) { enabled ->
        Settings.HIDE_REELS_TAB_DOT.save(enabled)
        Settings.HIDE_HOME_TAB_BADGE.save(enabled)
        Settings.HIDE_FRIENDS_TAB_BADGE.save(enabled)
        Settings.HIDE_MARKETPLACE_TAB_BADGE.save(enabled)
        Settings.HIDE_NOTIFICATIONS_TAB_BADGE.save(enabled)
        Settings.HIDE_MENU_TAB_BADGE.save(enabled)
        Settings.HIDE_GROUPS_TAB_BADGE.save(enabled)
    }
}

val FacebookNexFusionSettingsPatch = patch(
    name = "NexFusion Settings",
    description = "Adds an in-app Facebook-styled NexFusion Settings menu (long-press the Facebook logo, Home, or Menu tab).",
    use = true,
) {
    NexFusionFacebookSettings.ensureEntryPointHook(appContext)
}
