package io.github.a092devs.nexfusion.extras.messenger

import android.app.Notification
import android.app.NotificationChannel
import android.content.Context
import android.net.Uri
import android.view.WindowManager
import app.hushmessenger.extension.ChatHeadVideo
import app.hushmessenger.extension.ChatPopups
import app.hushmessenger.extension.QuietMode
import app.hushmessenger.extension.VoiceMessages
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import io.github.a092devs.nexfusion.patch
import org.luckypray.dexkit.query.enums.StringMatchType

private val msg_markReadMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("mark_thread_read"), StringMatchType.Contains)
        }
    }
}

private val msg_typingMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("setTypingIndicatorForThreadWithThreadIdentifier"), StringMatchType.Contains)
        }
    }
}

private val msg_storyReadMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("MontageMsysMarkReadHandler"), StringMatchType.Contains)
        }
    }
}

private val msg_canSaveStoryMethods = findMethodListDirect {
    findMethod {
        matcher {
            returnType = "boolean"
            usingStrings(listOf("can_save_story"), StringMatchType.Contains)
        }
    }
}

private val msg_audioClipMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("audio_clip_play"), StringMatchType.Contains)
        }
    }
}

private val msg_unsendMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("delete_message_delta"), StringMatchType.Contains)
        }
    }
}

private val msg_screenshotDetectMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("screenshot_detection"), StringMatchType.Contains)
        }
    }
}

private val msg_chatHeadVideoMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("groot_video_texture"), StringMatchType.Contains)
        }
    }
}

private val msg_analyticsMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("inbox_visibility_event"), StringMatchType.Contains)
        }
    }
}

@Volatile
private var messengerInitialized = false

internal fun PatchExecutor.ensureMessengerContext() {
    if (!messengerInitialized) {
        messengerInitialized = true
        runCatching { app.hushmessenger.extension.Settings.initialize(appContext) }
            .onFailure { PatcherLog.info(it) { "Messenger: Settings.initialize failed" } }
    }
}

internal fun PatchExecutor.hookAllConst(className: String, methodName: String, value: Any?): Int = runCatching {
    val clazz = XposedHelpers.findClass(className, classLoader)
    var count = 0
    for (m in clazz.declaredMethods) {
        if (m.name == methodName) {
            XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(value))
            count++
        }
    }
    count
}.getOrElse {
    PatcherLog.info(it) { "Messenger: hookAllConst skipped ($className.$methodName)" }
    0
}

val MessengerHideReadReceiptsPatch = patch(
    name = "Hide read receipts",
    description = "Prevents senders from seeing when you have read their messages in Messenger.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_markReadMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == Void.TYPE) param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: HideReadReceipts hook skipped" } }
}

val MessengerHideTypingIndicatorPatch = patch(
    name = "Hide typing indicator",
    description = "Prevents others from seeing when you are typing in Messenger.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_typingMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == Void.TYPE) param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: HideTypingIndicator hook skipped" } }
}

val MessengerViewStoriesAnonymouslyPatch = patch(
    name = "View stories anonymously",
    description = "Opens other people's Messenger stories without adding you to their viewer list.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_storyReadMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == Void.TYPE) param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: ViewStoriesAnonymously hook skipped" } }
}

val MessengerSaveAnyStoryPatch = patch(
    name = "Save any story",
    description = "Unlocks saving photos and videos from Messenger stories.",
    use = true,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_canSaveStoryMethods.dexMethodList) {
            dm.hookMethod {
                before { param -> param.result = true }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: SaveAnyStory hook skipped" } }
}

val MessengerSaveVoiceMessagesPatch = patch(
    name = "Save voice messages",
    description = "Captures played voice clips so you can save audio messages locally.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_audioClipMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    val uri = param.args.firstOrNull { it is Uri } as? Uri ?: return@before
                    VoiceMessages.played(uri)
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: SaveVoiceMessages hook skipped" } }
}

val MessengerKeepUnsentMessagesPatch = patch(
    name = "Keep unsent messages",
    description = "Prevents Messenger from deleting messages after the sender unsends them.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_unsendMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == Void.TYPE) param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: KeepUnsentMessages hook skipped" } }
}

val MessengerAllowScreenshotsPatch = patch(
    name = "Allow screenshots & screen recording",
    description = "Removes FLAG_SECURE restrictions in Messenger so you can take screenshots anywhere.",
    use = true,
) {
    ensureMessengerContext()
    runCatching {
        val window = XposedHelpers.findClass("android.view.Window", classLoader)
        for (m in window.declaredMethods) {
            if (m.name == "setFlags" || m.name == "addFlags") {
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (param.args.isNotEmpty() && param.args[0] is Int) {
                                param.args[0] = (param.args[0] as Int) and WindowManager.LayoutParams.FLAG_SECURE.inv()
                            }
                        }
                    },
                )
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: AllowScreenshots hook skipped" } }
}

val MessengerBlockScreenshotDetectionPatch = patch(
    name = "Block screenshot detection",
    description = "Prevents Messenger from notifying others when you screenshot a chat or story.",
    use = true,
) {
    ensureMessengerContext()
    runCatching {
        val actCls = XposedHelpers.findClass("android.app.Activity", classLoader)
        for (m in actCls.declaredMethods) {
            if (m.name == "registerScreenCaptureCallback") {
                XposedBridge.hookMethod(m, XC_MethodReplacement.DO_NOTHING)
            }
        }
    }
    runCatching {
        for (dm in ::msg_screenshotDetectMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == Void.TYPE) param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: BlockScreenshotDetection hook skipped" } }
}

val MessengerKeepChatPopupsPatch = patch(
    name = "Keep chat pop-ups",
    description = "Stops Messenger from disabling message notification pop-ups when chat heads are active.",
    use = true,
) {
    ensureMessengerContext()
    runCatching {
        val nmClass = XposedHelpers.findClass("android.app.NotificationManager", classLoader)
        for (m in nmClass.declaredMethods) {
            if (m.name == "createNotificationChannel") {
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val ch = param.args.firstOrNull() as? NotificationChannel ?: return
                            ChatPopups.raiseChannel(ch)
                        }
                    },
                )
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: KeepChatPopups hook skipped" } }
}

val MessengerFixChatHeadVideoPatch = patch(
    name = "Fix videos in chat heads",
    description = "Draws chat head videos on a regular layer to fix black-box artifacts.",
    use = true,
) {
    ensureMessengerContext()
    runCatching {
        for (dm in ::msg_chatHeadVideoMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    val ctx = param.args.firstOrNull { it is Context } as? Context ?: appContext
                    param.result = ChatHeadVideo.textureView(ctx, true)
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: FixChatHeadVideo hook skipped" } }
}

val MessengerOriginalPhotoPatch = patch(
    name = "Send & view original quality photos",
    description = "Disables aggressive photo compression when viewing or sending images in Messenger.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        val transcoder = XposedHelpers.findClassIfExists(
            "com.facebook.msys.mci.transcoder.DefaultMediaTranscoder",
            classLoader,
        )
        if (transcoder != null) {
            for (m in transcoder.declaredMethods) {
                if (m.name == "transcodeImage" || m.name == "transcodeImageAsync") {
                    XposedBridge.hookMethod(
                        m,
                        object : XC_MethodHook() {
                            override fun beforeHookedMethod(param: MethodHookParam) {
                                for (i in param.args.indices) {
                                    if (param.args[i] is Double && (param.args[i] as Double) in 512.0..2560.0) {
                                        param.args[i] = 4096.0
                                    }
                                }
                            }
                        },
                    )
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: OriginalPhoto hook skipped" } }
}

val MessengerQuietModePatch = patch(
    name = "Quiet mode notifications",
    description = "Silences and strips intrusive notification behavior during quiet mode.",
    use = false,
) {
    ensureMessengerContext()
    runCatching {
        val nmClass = XposedHelpers.findClass("android.app.NotificationManager", classLoader)
        for (m in nmClass.declaredMethods) {
            if (m.name == "notify") {
                XposedBridge.hookMethod(
                    m,
                    object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            val idx = param.args.indexOfFirst { it is Notification }
                            if (idx >= 0) {
                                param.args[idx] = QuietMode.message(param.args[idx] as Notification)
                            }
                        }
                    },
                )
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: QuietMode hook skipped" } }
}

val MessengerDisableAnalyticsPatch = patch(
    name = "Disable analytics & telemetry",
    description = "Blocks Messenger analytics, dwell tracking, and attribution uploads.",
    use = true,
) {
    ensureMessengerContext()
    hookAllConst("com.facebook.analytics2.logger.UploadService", "onStartCommand", 2)
    runCatching {
        for (dm in ::msg_analyticsMethods.dexMethodList) {
            dm.hookMethod {
                before { param ->
                    if ((param.method as? java.lang.reflect.Method)?.returnType == Void.TYPE) param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Messenger: DisableAnalytics hook skipped" } }
}
