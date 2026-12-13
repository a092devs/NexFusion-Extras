package io.github.a092devs.nexfusion.extras.telegram

import android.content.Context
import android.view.View
import android.view.Window
import android.view.WindowManager
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

private object TelegramBootstrap {
    private val coreHooked = AtomicBoolean(false)
    private const val KEY_DELETED_IDS = "tg_deleted_msg_keys"
    private val deletedKeys: MutableSet<String> = java.util.Collections.synchronizedSet(LinkedHashSet())
    @Volatile private var deletedLoaded = false

    private fun ensureDeletedLoaded(context: Context) {
        if (deletedLoaded) return
        deletedLoaded = true
        runCatching {
            val saved = TelegramPrefs.init(context).getStringSet(KEY_DELETED_IDS, null)
            if (!saved.isNullOrEmpty()) deletedKeys.addAll(saved)
        }
    }

    private fun recordDeleted(context: Context?, channelId: Long?, ids: Collection<*>) {
        if (ids.isEmpty()) return
        val added = mutableListOf<String>()
        for (raw in ids) {
            val id = (raw as? Number)?.toInt() ?: continue
            val key = if (channelId != null && channelId != 0L) "c:$channelId:$id" else "m:$id"
            if (deletedKeys.add(key)) added += key
        }
        if (added.isNotEmpty() && context != null) {
            synchronized(deletedKeys) {
                while (deletedKeys.size > 500) {
                    val first = deletedKeys.firstOrNull() ?: break
                    deletedKeys.remove(first)
                }
                TelegramPrefs.init(context).edit()
                    .putStringSet(KEY_DELETED_IDS, HashSet(deletedKeys))
                    .apply()
            }
        }
    }

    private fun isDeletedMessage(dialogId: Long?, msgId: Int): Boolean {
        if (deletedKeys.isEmpty()) return false
        if (dialogId != null && dialogId < 0L) {
            val channelId = -dialogId
            if (deletedKeys.contains("c:$channelId:$msgId")) return true
        }
        return deletedKeys.contains("m:$msgId")
    }

    private val privateReadRequestTypes = setOf(
        "TL_messages_readHistory",
        "TL_messages_readEncryptedHistory",
        "TL_messages_readMessageContents",
    )

    private val groupReadRequestTypes = setOf(
        "TL_channels_readHistory",
        "TL_channels_readMessageContents",
        "TL_messages_readDiscussion",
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

    private fun hookAllSafe(classLoader: ClassLoader, className: String, methodName: String, callback: XC_MethodHook) {
        val cls = XposedHelpers.findClassIfExists(className, classLoader)
            ?: XposedHelpers.findClassIfExists(className, Thread.currentThread().contextClassLoader)
            ?: return
        XposedBridge.hookAllMethods(cls, methodName, callback)
    }

    fun ensureAllHooks(executor: PatchExecutor, classLoader: ClassLoader, appContext: Context) {
        TelegramFeatureState.syncFromPrefs(appContext)
        ensureDeletedLoaded(appContext)
        TelegramSettingsInjector.ensureHooked(classLoader)
        if (!coreHooked.compareAndSet(false, true)) return

        // 1. ConnectionsManager network filter (seen, typing, story views, online, sponsored)
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.tgnet.ConnectionsManager",
                "sendRequestInternal",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val req = param.args?.firstOrNull() ?: return
                        val simpleName = req.javaClass.simpleName
                        val fullName = req.javaClass.name

                        if (TelegramFeatureState.disableSponsored &&
                            sponsoredRequestTypes.any { simpleName == it || fullName.endsWith(it) }
                        ) {
                            val ret = (param.method as? java.lang.reflect.Method)?.returnType
                            param.result = if (ret == Int::class.javaPrimitiveType) 0 else null
                            return
                        }
                        if (TelegramFeatureState.hideOnline &&
                            (simpleName == "updateStatus" || fullName.endsWith("TL_account\$updateStatus"))
                        ) {
                            runCatching { XposedHelpers.setBooleanField(req, "offline", true) }
                            return
                        }
                        if (TelegramFeatureState.hideSeenPrivate &&
                            privateReadRequestTypes.any { simpleName == it || fullName.endsWith(it) }
                        ) {
                            sendFakeReadResponse(param.args.getOrNull(1), req.javaClass.classLoader)
                            param.result = null
                            return
                        }
                        if (TelegramFeatureState.hideSeenGroups &&
                            groupReadRequestTypes.any { simpleName == it || fullName.endsWith(it) }
                        ) {
                            sendFakeReadResponse(param.args.getOrNull(1), req.javaClass.classLoader)
                            param.result = null
                            return
                        }
                        if (TelegramFeatureState.hideTyping &&
                            typingRequestTypes.any { simpleName == it || fullName.endsWith(it) }
                        ) {
                            param.result = null
                            return
                        }
                        if (TelegramFeatureState.hideStoryViews &&
                            storyReadRequestTypes.any { simpleName == it || fullName.endsWith(it) }
                        ) {
                            param.result = null
                            return
                        }
                    }
                },
            )
        }

        // 2. Local Premium (UserConfig.isPremium + currentUser.premium + MessagesController)
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.UserConfig",
                "isPremium",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.localPremium) param.result = true
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.UserConfig",
                "hasPremiumOnAccounts",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.localPremium) param.result = true
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.UserConfig",
                "getCurrentUser",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.localPremium) return
                        val user = param.result ?: return
                        runCatching { XposedHelpers.setBooleanField(user, "premium", true) }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesController",
                "isPremiumFeaturesBlocked",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.localPremium) param.result = false
                    }
                },
            )
        }

        // 3. Disable Sponsored Messages (MessagesController + ChatActivity)
        runCatching {
            val nullIfDisabled = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.disableSponsored) param.result = null
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "getSponsoredMessages", nullIfDisabled)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "loadSponsoredMessages", nullIfDisabled)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "checkSponsoredMessages", nullIfDisabled)
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesController",
                "getSponsoredMessagesCount",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.disableSponsored) param.result = 0
                    }
                },
            )
            hookAllSafe(classLoader, "org.telegram.ui.ChatActivity", "addSponsoredMessages", nullIfDisabled)
            hookAllSafe(classLoader, "org.telegram.ui.ChatActivity", "showSponsoredMessages", nullIfDisabled)
        }

        // 4. Allow Content Saving & Forwarding
        runCatching {
            val falseIfSaving = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.allowContentSaving) param.result = false
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isChatNoForwards", falseIfSaving)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isChatNoForwardsWithOverride", falseIfSaving)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isUserNoForwards", falseIfSaving)
            hookAllSafe(classLoader, "org.telegram.ui.ChatActivity", "hasSelectedNoforwardsMessage", falseIfSaving)
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessageObject",
                "canForwardMessage",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.allowContentSaving) param.result = true
                    }
                },
            )
        }

        // 5. Enable Saving Stories
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.ui.Stories.PeerStoriesView\$StoryItemHolder",
                "allowScreenshots",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.enableSavingStories) param.result = true
                    }
                },
            )
        }

        // 6. Global Allow Screenshots (strip FLAG_SECURE)
        runCatching {
            val secureMask = WindowManager.LayoutParams.FLAG_SECURE
            XposedBridge.hookAllMethods(
                Window::class.java,
                "setFlags",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.allowScreenshots) return
                        val flags = param.args.getOrNull(0) as? Int ?: return
                        val mask = param.args.getOrNull(1) as? Int ?: return
                        if ((flags and secureMask) != 0) {
                            param.args[0] = flags and secureMask.inv()
                        }
                        if ((mask and secureMask) != 0) {
                            param.args[1] = mask and secureMask.inv()
                        }
                    }
                },
            )
            XposedBridge.hookAllMethods(
                Window::class.java,
                "addFlags",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.allowScreenshots) return
                        val flags = param.args.getOrNull(0) as? Int ?: return
                        if ((flags and secureMask) != 0) {
                            param.args[0] = flags and secureMask.inv()
                        }
                    }
                },
            )
        }

        // 7. Anti-Delete & Anti-Disappearing Messages / Media
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesStorage",
                "markMessagesAsDeleted",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.antiDelete || TelegramFeatureState.antiDisappearing) {
                            val dialogId = param.args.firstOrNull { it is Long } as? Long
                            val channelId = if (dialogId != null && dialogId < 0L) -dialogId else null
                            val ids = param.args.firstOrNull { it is Collection<*> } as? Collection<*>
                            if (ids != null) recordDeleted(appContext, channelId, ids)
                            param.result = null
                        }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesController",
                "processUpdateArray",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.antiDelete && !TelegramFeatureState.antiDisappearing) return
                        val updates = param.args.getOrNull(0) as? MutableList<*> ?: return
                        val it = updates.iterator()
                        while (it.hasNext()) {
                            val upd = it.next() ?: continue
                            val name = upd.javaClass.simpleName
                            if (name == "TL_updateDeleteMessages" || name == "TL_updateDeleteChannelMessages") {
                                val msgs = runCatching {
                                    XposedHelpers.getObjectField(upd, "messages") as? Collection<*>
                                }.getOrNull()
                                val channelId = if (name == "TL_updateDeleteChannelMessages") {
                                    runCatching { XposedHelpers.getLongField(upd, "channel_id") }.getOrNull()
                                } else null
                                if (msgs != null) recordDeleted(appContext, channelId, msgs)
                                it.remove()
                            }
                        }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.ui.Cells.ChatMessageCell",
                "setMessageObject",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val cell = param.thisObject as? View ?: return
                        if (!TelegramFeatureState.antiDelete && !TelegramFeatureState.antiDisappearing) {
                            if (cell.alpha != 1f) cell.alpha = 1f
                            return
                        }
                        val msgObj = param.args.firstOrNull() ?: return
                        val msgId = runCatching { XposedHelpers.callMethod(msgObj, "getId") as? Int }.getOrNull() ?: return
                        val dialogId = runCatching { XposedHelpers.callMethod(msgObj, "getDialogId") as? Long }.getOrNull()
                        cell.alpha = if (isDeletedMessage(dialogId, msgId)) 0.55f else 1f
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesStorage",
                "emptyMessagesMedia",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (TelegramFeatureState.antiDisappearing) {
                            param.result = null
                        }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.MessagesController",
                "deleteMessages",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.antiDisappearing) return
                        val caller = Throwable().stackTrace.any {
                            it.methodName.contains("ttl", ignoreCase = true) ||
                                it.methodName.contains("Secret", ignoreCase = true) ||
                                it.methodName.contains("Expir", ignoreCase = true)
                        }
                        if (caller) param.result = null
                    }
                },
            )
        }

        // 8. Prevent Secret Media Self-Destruct & Screenshot Notifications
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.ui.ChatActivity",
                "sendSecretMessageRead",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if ((TelegramFeatureState.preventSecretMedia || TelegramFeatureState.antiDisappearing) &&
                            param.args.size == 2 &&
                            param.args[1] is Boolean
                        ) {
                            param.result = null
                        }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.ui.ChatActivity",
                "sendSecretMediaDelete",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if ((TelegramFeatureState.preventSecretMedia || TelegramFeatureState.antiDisappearing) &&
                            param.args.size == 1
                        ) {
                            param.result = null
                        }
                    }
                },
            )
            hookAllSafe(
                classLoader,
                "org.telegram.ui.SecretMediaViewer",
                "closePhoto",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if ((TelegramFeatureState.preventSecretMedia || TelegramFeatureState.antiDisappearing) &&
                            param.args.size == 2 &&
                            param.args[0] is Boolean &&
                            param.args[1] is Boolean
                        ) {
                            runCatching { XposedHelpers.setObjectField(param.thisObject, "onClose", null) }
                        }
                    }
                },
            )
            val blockScreenshotNotify = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.noScreenshotNotify) param.result = null
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.SendMessagesHelper", "sendScreenshotMessage", blockScreenshotNotify)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "sendScreenshotMessage", blockScreenshotNotify)
        }

        // 9. Hide Phone Number
        runCatching {
            val userConfigCls = XposedHelpers.findClassIfExists("org.telegram.messenger.UserConfig", classLoader)
            hookAllSafe(
                classLoader,
                "org.telegram.PhoneFormat.PhoneFormat",
                "format",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.hidePhoneNumber || userConfigCls == null) return
                        val raw = param.args.getOrNull(0) as? String ?: return
                        val digits = raw.filter { it.isDigit() }
                        if (digits.length < 6) return
                        val activeAccount = runCatching {
                            XposedHelpers.getStaticIntField(userConfigCls, "selectedAccount")
                        }.getOrDefault(0)
                        val uc = runCatching {
                            XposedHelpers.callStaticMethod(userConfigCls, "getInstance", activeAccount)
                        }.getOrNull() ?: return
                        val user = runCatching { XposedHelpers.callMethod(uc, "getCurrentUser") }.getOrNull() ?: return
                        val myPhone = runCatching { XposedHelpers.getObjectField(user, "phone") as? String }.getOrNull()
                            ?.filter { it.isDigit() } ?: return
                        if (myPhone.isNotEmpty() && digits == myPhone) {
                            param.result = "+••• ••• ••••"
                        }
                    }
                },
            )
        }

        // 10. Boost Download Speed
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.FileLoadOperation",
                "updateParams",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.boostDownload) return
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
        }

        // 11. Boost Upload Speed
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.FileUploadOperation",
                "calcTotalPartsCount",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.boostUpload) return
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
        }

        // 12. Show Seconds in Timestamps
        runCatching {
            hookAllSafe(
                classLoader,
                "org.telegram.messenger.time.FastDateFormat",
                "getInstance",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!TelegramFeatureState.showSeconds) return
                        val pattern = param.args.getOrNull(0) as? String ?: return
                        when (pattern) {
                            "HH:mm" -> param.args[0] = "HH:mm:ss"
                            "h:mm a" -> param.args[0] = "h:mm:ss a"
                            "H:mm" -> param.args[0] = "H:mm:ss"
                        }
                    }
                },
            )
        }

        // 13. Hide App Update Prompts
        runCatching {
            val updateHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (!TelegramFeatureState.hideUpdatePrompts) return
                    val m = param.method as? Method
                    param.result = if (m?.returnType == Void.TYPE) null else false
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.SharedConfig", "isAppUpdateAvailable", updateHook)
            hookAllSafe(classLoader, "org.telegram.messenger.SharedConfig", "setNewAppVersionAvailable", updateHook)
        }

        // 14. Enable News Feed
        runCatching {
            val newsHook = object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (TelegramFeatureState.enableNewsFeed) param.result = true
                }
            }
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isNewsFeedAvailable", newsHook)
            hookAllSafe(classLoader, "org.telegram.messenger.MessagesController", "isNewsFeedEnabled", newsHook)
        }

        PatcherLog.state { "Telegram: NexFusion core hooks registered" }
    }
}

val TelegramNexFusionSettingsPatch = patch(
    name = "NexFusion settings",
    description = "Adds a NexFusion settings menu inside the app to toggle features and restart quickly.",
    use = true,
) {
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramLocalPremiumPatch = patch(
    name = "Local Premium",
    description = "Unlocks client-side Telegram Premium UI and local perks.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_local_premium")
    TelegramFeatureState.localPremium = TelegramPrefs.getBool(appContext, "tg_local_premium", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramDisableSponsoredMessagesPatch = patch(
    name = "Disable sponsored messages",
    description = "Hides sponsored ad messages in Telegram channels.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_disable_sponsored")
    TelegramFeatureState.disableSponsored = TelegramPrefs.getBool(appContext, "tg_disable_sponsored", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramAllowContentSavingPatch = patch(
    name = "Allow content saving",
    description = "Allows saving and forwarding messages from restricted chats and channels.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_allow_content_saving")
    TelegramFeatureState.allowContentSaving = TelegramPrefs.getBool(appContext, "tg_allow_content_saving", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramEnableSavingStoriesPatch = patch(
    name = "Enable saving stories",
    description = "Allows saving and taking screenshots of Telegram stories.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_enable_saving_stories")
    TelegramFeatureState.enableSavingStories = TelegramPrefs.getBool(appContext, "tg_enable_saving_stories", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramAllowScreenshotsPatch = patch(
    name = "Allow screenshots everywhere",
    description = "Removes FLAG_SECURE screenshot restrictions across Telegram.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_allow_screenshots")
    TelegramFeatureState.allowScreenshots = TelegramPrefs.getBool(appContext, "tg_allow_screenshots", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideSeenPatch = patch(
    name = "Hide seen status",
    description = "Prevents sending read receipts for private chats, groups, and channels.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_seen_private")
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_seen_groups")
    TelegramFeatureState.hideSeenPrivate = TelegramPrefs.getBool(appContext, "tg_hide_seen_private", true)
    TelegramFeatureState.hideSeenGroups = TelegramPrefs.getBool(appContext, "tg_hide_seen_groups", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideTypingPatch = patch(
    name = "Hide typing status",
    description = "Prevents sending typing and recording activity indicators.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_typing")
    TelegramFeatureState.hideTyping = TelegramPrefs.getBool(appContext, "tg_hide_typing", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideStoryViewsPatch = patch(
    name = "Hide story views",
    description = "Prevents sending story view receipts when watching stories.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_story_views")
    TelegramFeatureState.hideStoryViews = TelegramPrefs.getBool(appContext, "tg_hide_story_views", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideOnlinePatch = patch(
    name = "Hide online status",
    description = "Forces account status updates to report offline.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_online")
    TelegramFeatureState.hideOnline = TelegramPrefs.getBool(appContext, "tg_hide_online", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHidePhoneNumberPatch = patch(
    name = "Hide phone number",
    description = "Masks your phone number in Telegram drawer and settings.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_phone_number")
    TelegramFeatureState.hidePhoneNumber = TelegramPrefs.getBool(appContext, "tg_hide_phone_number", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramAntiDeletePatch = patch(
    name = "Anti-delete messages",
    description = "Prevents deleted messages from disappearing from your local chat history.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_anti_delete")
    TelegramFeatureState.antiDelete = TelegramPrefs.getBool(appContext, "tg_anti_delete", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramAntiDisappearingPatch = patch(
    name = "Anti-disappearing messages & media",
    description = "Prevents expiring TTL messages and view-once media from being removed locally.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_anti_disappearing")
    TelegramFeatureState.antiDisappearing = TelegramPrefs.getBool(appContext, "tg_anti_disappearing", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramNoScreenshotNotifyPatch = patch(
    name = "Disable screenshot notifications",
    description = "Prevents sending screenshot notifications in secret chats.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_no_screenshot_notify")
    TelegramFeatureState.noScreenshotNotify = TelegramPrefs.getBool(appContext, "tg_no_screenshot_notify", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramPreventSecretMediaPatch = patch(
    name = "Prevent secret media self-destruct",
    description = "Blocks self-destruct read/delete signals for disappearing photos and videos.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_prevent_secret_media")
    TelegramFeatureState.preventSecretMedia = TelegramPrefs.getBool(appContext, "tg_prevent_secret_media", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramBoostDownloadSpeedPatch = patch(
    name = "Boost download speed",
    description = "Increases FileLoadOperation chunk size and parallel CDN download requests.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_boost_download")
    TelegramFeatureState.boostDownload = TelegramPrefs.getBool(appContext, "tg_boost_download", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramBoostUploadSpeedPatch = patch(
    name = "Boost upload speed",
    description = "Increases FileUploadOperation chunk size and parallel upload connections.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_boost_upload")
    TelegramFeatureState.boostUpload = TelegramPrefs.getBool(appContext, "tg_boost_upload", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramShowSecondsPatch = patch(
    name = "Show seconds in timestamps",
    description = "Displays seconds (HH:mm:ss) in message timestamps.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_show_seconds")
    TelegramFeatureState.showSeconds = TelegramPrefs.getBool(appContext, "tg_show_seconds", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramHideUpdatePromptsPatch = patch(
    name = "Hide app update prompts",
    description = "Suppresses Telegram in-app update checks and version banners.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_hide_update_prompts")
    TelegramFeatureState.hideUpdatePrompts = TelegramPrefs.getBool(appContext, "tg_hide_update_prompts", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramEnableNewsFeedPatch = patch(
    name = "Enable news feed",
    description = "Enables the News Feed tab on Telegram 13.4 and newer.",
    use = false,
) {
    TelegramPrefs.markPatchEnabled(appContext, "tg_enable_news_feed")
    TelegramFeatureState.enableNewsFeed = TelegramPrefs.getBool(appContext, "tg_enable_news_feed", true)
    TelegramBootstrap.ensureAllHooks(this, classLoader, appContext)
}

val TelegramPatches = arrayOf(
    TelegramNexFusionSettingsPatch,
    TelegramLocalPremiumPatch,
    TelegramDisableSponsoredMessagesPatch,
    TelegramAllowContentSavingPatch,
    TelegramEnableSavingStoriesPatch,
    TelegramAllowScreenshotsPatch,
    TelegramHideSeenPatch,
    TelegramHideTypingPatch,
    TelegramHideStoryViewsPatch,
    TelegramHideOnlinePatch,
    TelegramHidePhoneNumberPatch,
    TelegramAntiDeletePatch,
    TelegramAntiDisappearingPatch,
    TelegramNoScreenshotNotifyPatch,
    TelegramPreventSecretMediaPatch,
    TelegramBoostDownloadSpeedPatch,
    TelegramBoostUploadSpeedPatch,
    TelegramShowSecondsPatch,
    TelegramHideUpdatePromptsPatch,
    TelegramEnableNewsFeedPatch,
)
