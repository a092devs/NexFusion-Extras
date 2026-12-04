package io.github.a092devs.nexfusion.extras.telegram

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

private object TelegramConnectionsState {
    @Volatile var hideSeen = false
    @Volatile var hideTyping = false
    @Volatile var hideStoryViews = false
    @Volatile var hideOnline = false
    @Volatile var disableSponsored = false

    private val hookInstalled = AtomicBoolean(false)

    private val readRequestTypes = setOf(
        "TL_messages_readHistory",
        "TL_channels_readHistory",
        "TL_messages_readEncryptedHistory",
        "TL_messages_readDiscussion",
        "TL_messages_readMessageContents",
        "TL_channels_readMessageContents",
    )

    private val typingRequestTypes = setOf(
        "TL_messages_setTyping",
        "TL_messages_setEncryptedTyping",
    )

    private val storyReadRequestTypes = setOf(
        "TL_stories_readStories",
        "TL_stories_incrementStoryViews",
    )

    private val sponsoredRequestTypes = setOf(
        "TL_messages_getSponsoredMessages",
        "TL_channels_getSponsoredMessages",
        "TL_contacts_getSponsoredPeers",
    )

    private fun sendFakeReadResponse(onComplete: Any?, classLoader: ClassLoader?) {
        if (onComplete == null) return
        runCatching {
            val affectedClass = XposedHelpers.findClassIfExists(
                "org.telegram.tgnet.TLRPC\$TL_messages_affectedMessages",
                classLoader,
            ) ?: return
            val fakeRes = XposedHelpers.newInstance(affectedClass)
            XposedHelpers.setIntField(fakeRes, "pts", -1)
            XposedHelpers.setIntField(fakeRes, "pts_count", 0)
            XposedHelpers.callMethod(onComplete, "run", fakeRes, null)
        }
    }

    fun ensureHooked(classLoader: ClassLoader?) {
        if (!hookInstalled.compareAndSet(false, true)) return
        val cmClass = XposedHelpers.findClassIfExists("org.telegram.tgnet.ConnectionsManager", classLoader) ?: run {
            hookInstalled.set(false)
            return
        }
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val req = param.args?.firstOrNull() ?: return
                val simpleName = req.javaClass.simpleName
                val fullName = req.javaClass.name

                if (disableSponsored && sponsoredRequestTypes.any { simpleName == it || fullName.endsWith(it) }) {
                    param.result = null
                    return
                }
                if (hideOnline && (simpleName == "updateStatus" || fullName.endsWith("TL_account\$updateStatus"))) {
                    runCatching { XposedHelpers.setBooleanField(req, "offline", true) }
                    return
                }
                if (hideSeen && readRequestTypes.any { simpleName == it || fullName.endsWith(it) }) {
                    sendFakeReadResponse(param.args.getOrNull(1), req.javaClass.classLoader)
                    param.result = null
                    return
                }
                if (hideTyping && typingRequestTypes.any { simpleName == it || fullName.endsWith(it) }) {
                    param.result = null
                    return
                }
                if (hideStoryViews && storyReadRequestTypes.any { simpleName == it || fullName.endsWith(it) }) {
                    param.result = null
                    return
                }
            }
        }
        XposedBridge.hookAllMethods(cmClass, "sendRequestInternal", hook)
    }
}

private fun hookAllSafe(className: String, methodName: String, callback: XC_MethodHook) {
    val cls = XposedHelpers.findClassIfExists(className, Thread.currentThread().contextClassLoader)
        ?: XposedHelpers.findClass(className, null)
    XposedBridge.hookAllMethods(cls, methodName, callback)
}

val TelegramLocalPremiumPatch = patch(
    name = "Local Premium",
    description = "Unlocks client-side Telegram Premium UI and local perks.",
    use = false,
) {
    runCatching {
        hookAllSafe("org.telegram.messenger.UserConfig", "isPremium", XC_MethodReplacement.returnConstant(true))
        PatcherLog.info { "Telegram: Local Premium hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Local Premium hook failed" }
    }
}

val TelegramDisableSponsoredMessagesPatch = patch(
    name = "Disable sponsored messages",
    description = "Hides sponsored ad messages in Telegram channels.",
    use = false,
) {
    runCatching {
        TelegramConnectionsState.disableSponsored = true
        TelegramConnectionsState.ensureHooked(Thread.currentThread().contextClassLoader)
        hookAllSafe(
            "org.telegram.messenger.MessagesController",
            "getSponsoredMessages",
            XC_MethodReplacement.returnConstant(null),
        )
        PatcherLog.info { "Telegram: Disable sponsored messages hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Disable sponsored messages hook failed" }
    }
}

val TelegramAllowContentSavingPatch = patch(
    name = "Allow content saving",
    description = "Allows saving and forwarding messages from restricted chats and channels.",
    use = false,
) {
    runCatching {
        hookAllSafe("org.telegram.messenger.MessagesController", "isChatNoForwards", XC_MethodReplacement.returnConstant(false))
        runCatching {
            hookAllSafe("org.telegram.messenger.MessagesController", "isChatNoForwardsWithOverride", XC_MethodReplacement.returnConstant(false))
        }
        runCatching {
            hookAllSafe("org.telegram.messenger.MessagesController", "isUserNoForwards", XC_MethodReplacement.returnConstant(false))
        }
        hookAllSafe("org.telegram.ui.ChatActivity", "hasSelectedNoforwardsMessage", XC_MethodReplacement.returnConstant(false))
        hookAllSafe("org.telegram.messenger.MessageObject", "canForwardMessage", XC_MethodReplacement.returnConstant(true))
        PatcherLog.info { "Telegram: Allow content saving hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Allow content saving hook failed" }
    }
}

val TelegramEnableSavingStoriesPatch = patch(
    name = "Enable saving stories",
    description = "Allows saving and taking screenshots of Telegram stories.",
    use = false,
) {
    runCatching {
        hookAllSafe(
            "org.telegram.ui.Stories.PeerStoriesView\$StoryItemHolder",
            "allowScreenshots",
            XC_MethodReplacement.returnConstant(true),
        )
        PatcherLog.info { "Telegram: Enable saving stories hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Enable saving stories hook failed" }
    }
}

val TelegramHideSeenPatch = patch(
    name = "Hide seen status",
    description = "Prevents sending read receipts for chats, channels, and encrypted chats.",
    use = false,
) {
    runCatching {
        TelegramConnectionsState.hideSeen = true
        TelegramConnectionsState.ensureHooked(Thread.currentThread().contextClassLoader)
        PatcherLog.info { "Telegram: Hide seen status hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Hide seen status hook failed" }
    }
}

val TelegramHideTypingPatch = patch(
    name = "Hide typing status",
    description = "Prevents sending typing and recording activity indicators.",
    use = false,
) {
    runCatching {
        TelegramConnectionsState.hideTyping = true
        TelegramConnectionsState.ensureHooked(Thread.currentThread().contextClassLoader)
        PatcherLog.info { "Telegram: Hide typing status hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Hide typing status hook failed" }
    }
}

val TelegramHideStoryViewsPatch = patch(
    name = "Hide story views",
    description = "Prevents sending story view receipts when watching stories.",
    use = false,
) {
    runCatching {
        TelegramConnectionsState.hideStoryViews = true
        TelegramConnectionsState.ensureHooked(Thread.currentThread().contextClassLoader)
        PatcherLog.info { "Telegram: Hide story views hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Hide story views hook failed" }
    }
}

val TelegramHideOnlinePatch = patch(
    name = "Hide online status",
    description = "Forces account status updates to report offline.",
    use = false,
) {
    runCatching {
        TelegramConnectionsState.hideOnline = true
        TelegramConnectionsState.ensureHooked(Thread.currentThread().contextClassLoader)
        PatcherLog.info { "Telegram: Hide online status hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Hide online status hook failed" }
    }
}

val TelegramPreventSecretMediaPatch = patch(
    name = "Prevent secret media self-destruct",
    description = "Blocks self-destruct read/delete signals for disappearing photos and videos.",
    use = false,
) {
    runCatching {
        hookAllSafe(
            "org.telegram.ui.ChatActivity",
            "sendSecretMessageRead",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.size == 2 && param.args[1] is Boolean) {
                        param.result = null
                    }
                }
            },
        )
        hookAllSafe(
            "org.telegram.ui.ChatActivity",
            "sendSecretMediaDelete",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.size == 1) {
                        param.result = null
                    }
                }
            },
        )
        hookAllSafe(
            "org.telegram.ui.SecretMediaViewer",
            "closePhoto",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args.size == 2 && param.args[0] is Boolean && param.args[1] is Boolean) {
                        runCatching { XposedHelpers.setObjectField(param.thisObject, "onClose", null) }
                    }
                }
            },
        )
        PatcherLog.info { "Telegram: Prevent secret media self-destruct hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Prevent secret media self-destruct hook failed" }
    }
}

val TelegramBoostDownloadSpeedPatch = patch(
    name = "Boost download speed",
    description = "Increases FileLoadOperation chunk size and parallel CDN download requests.",
    use = false,
) {
    runCatching {
        hookAllSafe(
            "org.telegram.messenger.FileLoadOperation",
            "updateParams",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val op = param.thisObject ?: return
                    val chunkSize = 512 * 1024
                    val maxReqs = 8
                    val maxParts = ((2000L * 1024L * 1024L) / chunkSize).toInt()
                    runCatching { XposedHelpers.setIntField(op, "downloadChunkSizeBig", chunkSize) }
                    runCatching { XposedHelpers.setIntField(op, "maxDownloadRequests", maxReqs) }
                    runCatching { XposedHelpers.setIntField(op, "maxDownloadRequestsBig", maxReqs) }
                    runCatching { XposedHelpers.setIntField(op, "maxCdnParts", maxParts) }
                }
            },
        )
        PatcherLog.info { "Telegram: Boost download speed hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Boost download speed hook failed" }
    }
}

val TelegramBoostUploadSpeedPatch = patch(
    name = "Boost upload speed",
    description = "Increases FileUploadOperation chunk size and parallel upload connections.",
    use = false,
) {
    runCatching {
        hookAllSafe(
            "org.telegram.messenger.FileUploadOperation",
            "calcTotalPartsCount",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val op = param.thisObject ?: return
                    val readBuffer = runCatching { XposedHelpers.getObjectField(op, "readBuffer") }.getOrNull()
                    if (readBuffer != null) return
                    val chunkBytes = runCatching { XposedHelpers.getIntField(op, "uploadChunkSize") }.getOrDefault(0)
                    val boostChunk = 256 * 1024
                    if (chunkBytes in (64 * 1024) until boostChunk) {
                        runCatching { XposedHelpers.setIntField(op, "uploadChunkSize", boostChunk) }
                        val oldMaxReq = runCatching { XposedHelpers.getIntField(op, "maxRequestsCount") }.getOrDefault(0)
                        val targetMaxReq = 8192 / (boostChunk / 1024)
                        val newMaxReq = if (oldMaxReq > 0) minOf(oldMaxReq, targetMaxReq) else targetMaxReq
                        runCatching { XposedHelpers.setIntField(op, "maxRequestsCount", newMaxReq) }
                    }
                    val reqPerConn = runCatching { XposedHelpers.getObjectField(op, "uploadRequestsCount") as? IntArray }.getOrNull()
                    val maxConn = if (reqPerConn != null && reqPerConn.isNotEmpty()) minOf(8, reqPerConn.size) else 4
                    val currentConn = runCatching { XposedHelpers.getIntField(op, "uploadConnectionsCount") }.getOrDefault(0)
                    if (currentConn < maxConn) {
                        runCatching { XposedHelpers.setIntField(op, "uploadConnectionsCount", maxConn) }
                    }
                }
            },
        )
        PatcherLog.info { "Telegram: Boost upload speed hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Boost upload speed hook failed" }
    }
}

val TelegramHideUpdatePromptsPatch = patch(
    name = "Hide app update prompts",
    description = "Suppresses Telegram in-app update checks and version banners.",
    use = false,
) {
    runCatching {
        val hook = object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val m = param.method as? Method
                param.result = if (m?.returnType == Void.TYPE) null else false
            }
        }
        hookAllSafe("org.telegram.messenger.SharedConfig", "isAppUpdateAvailable", hook)
        hookAllSafe("org.telegram.messenger.SharedConfig", "setNewAppVersionAvailable", hook)
        PatcherLog.info { "Telegram: Hide app update prompts hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Hide app update prompts hook failed" }
    }
}

val TelegramEnableNewsFeedPatch = patch(
    name = "Enable news feed",
    description = "Enables the News Feed tab on Telegram 13.4 and newer.",
    use = false,
) {
    runCatching {
        runCatching {
            hookAllSafe("org.telegram.messenger.MessagesController", "isNewsFeedAvailable", XC_MethodReplacement.returnConstant(true))
        }
        runCatching {
            hookAllSafe("org.telegram.messenger.MessagesController", "isNewsFeedEnabled", XC_MethodReplacement.returnConstant(true))
        }
        PatcherLog.info { "Telegram: Enable news feed hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Telegram: Enable news feed hook failed" }
    }
}

val TelegramPatches = arrayOf(
    TelegramLocalPremiumPatch,
    TelegramDisableSponsoredMessagesPatch,
    TelegramAllowContentSavingPatch,
    TelegramEnableSavingStoriesPatch,
    TelegramEnableNewsFeedPatch,
    TelegramHideSeenPatch,
    TelegramHideTypingPatch,
    TelegramHideStoryViewsPatch,
    TelegramHideOnlinePatch,
    TelegramPreventSecretMediaPatch,
    TelegramBoostDownloadSpeedPatch,
    TelegramBoostUploadSpeedPatch,
    TelegramHideUpdatePromptsPatch,
)
