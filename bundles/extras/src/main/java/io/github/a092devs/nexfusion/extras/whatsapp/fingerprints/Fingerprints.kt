package io.github.a092devs.nexfusion.extras.whatsapp.fingerprints

import io.github.a092devs.nexfusion.morphe.findClassDirect
import io.github.a092devs.nexfusion.morphe.findFieldDirect
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.enums.UsingType
import java.lang.reflect.Modifier

val wa_freezeLastSeenMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("presencestatemanager/setAvailable/new-state"), StringMatchType.Contains) }
    }.first()
}

val wa_statusIdxField = findFieldDirect {
    findField {
        matcher {
            type = "int"
            readMethods {
                add {
                    usingStrings(listOf("playbackFragment/setPageActive no-messages "), StringMatchType.Contains)
                }
            }
        }
    }.first()
}

val wa_sendComposingMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("HandleMeComposing/sendComposing"), StringMatchType.Contains) }
    }.first { it.paramTypeNames.any { p -> p == "int" || p == "java.lang.Integer" } }
}

val wa_sendReadReceiptJobClass = findClassDirect {
    findClass {
        matcher { className("SendReadReceiptJob", StringMatchType.EndsWith) }
    }.first()
}

val wa_sendReadReceiptJobMethod = findMethodDirect {
    val jobCls = wa_sendReadReceiptJobClass()
    val inClass = findMethod {
        searchInClass(listOf(jobCls))
        matcher { usingStrings(listOf("receipt"), StringMatchType.Equals) }
    }
    if (inClass.isNotEmpty()) {
        inClass.first()
    } else {
        findMethod {
            searchInClass(listOfNotNull(jobCls.superClass))
            matcher { usingStrings(listOf("receipt"), StringMatchType.Equals) }
        }.first()
    }
}

val wa_protocolTreeNodeClass = findClassDirect {
    findClass {
        matcher { usingStrings(listOf("ProtocolTreeNode/getAttributeJid"), StringMatchType.Contains) }
    }.first()
}

val wa_stanzaWriterMethod = findMethodDirect {
    val nodeCls = wa_protocolTreeNodeClass()
    findMethod {
        matcher {
            paramTypes(nodeCls.name, "int")
            returnType = "void"
            addInvoke {
                declaredClass = "java.util.zip.DeflaterOutputStream"
                name = "<init>"
                paramTypes("java.io.OutputStream")
            }
        }
    }.first()
}

val wa_receiptMethod = findMethodDirect {
    val deviceJid = findClass {
        matcher { className("jid.DeviceJid", StringMatchType.EndsWith) }
    }.first()
    val nodeCls = wa_protocolTreeNodeClass()
    findMethod {
        matcher {
            usingStrings(listOf("receipt"), StringMatchType.Contains)
            returnType = nodeCls.name
        }
    }.first { it.paramTypeNames.contains(deviceJid.name) }
}

val wa_viewOnceMethods = findMethodListDirect {
    val marker = findMethod {
        matcher { usingStrings(listOf("INSERT_VIEW_ONCE_SQL"), StringMatchType.Contains) }
    }.first()
    val iface = marker.invokes.mapNotNull { it.declaredClass }.first {
        Modifier.isInterface(it.modifiers) && it.methods.size in 1..4
    }
    val impls = findClass {
        matcher { interfaces { add(iface.name) } }
    }
    impls.flatMap { cls ->
        cls.methods.filter { m ->
            m.paramCount == 1 && m.paramTypeNames[0] == "int" && m.returnTypeName == "void"
        }
    }
}

val wa_antiRevokeMessageMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("msgstore/edit/revoke"), StringMatchType.Contains) }
    }.firstOrNull() ?: findMethod {
        matcher { usingStrings(listOf("msgstore/revoking/"), StringMatchType.Contains) }
    }.first()
}

val wa_fmessageClass = findClassDirect {
    findClass {
        matcher { usingStrings(listOf("FMessage/getSenderUserJid/key.id"), StringMatchType.Contains) }
    }.first()
}

val wa_forwardTagMethod = findMethodDirect {
    val msgCls = wa_fmessageClass()
    val caller = findMethod {
        matcher { usingStrings(listOf("chatInfo/incrementUnseenImportantMessageCount"), StringMatchType.Contains) }
    }.first()
    caller.invokes.first { m ->
        m.declaredClassName == msgCls.name &&
            m.paramCount == 1 &&
            (m.paramTypeNames[0] == "int" || m.paramTypeNames[0] == "long") &&
            m.returnTypeName == "void"
    }
}

val wa_setPinnedLimitMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("ChatSettingsStore/setPin"), StringMatchType.Contains) }
    }.first()
}

val wa_pinnedInChatMethod = findMethodDirect {
    findMethod {
        matcher {
            usingNumbers(3732)
            returnType = "int"
        }
    }.first()
}

val wa_chatLimitDeleteMethod = findMethodDirect {
    val cls = findClass {
        matcher { usingStrings(listOf("app/time server update processed"), StringMatchType.Contains) }
    }.first()
    cls.methods.first { m -> m.returnTypeName == "long" && Modifier.isStatic(m.modifiers) }
}

val wa_chatLimitDelete2Method = findMethodDirect {
    findMethod {
        matcher {
            usingStrings(listOf("dialog/delete no messages", "pref_delete_media"), StringMatchType.Contains)
        }
    }.first()
}

val wa_processVideoQualityClass = findClassDirect {
    findClass {
        matcher { usingStrings(listOf("ProcessVideoQuality("), StringMatchType.StartsWith) }
    }.first()
}

val wa_multiSelectionLimitInfoClass = findClassDirect {
    findClass {
        matcher { usingStrings(listOf("MultiSelectionLimitInfo"), StringMatchType.Contains) }
    }.first()
}

// Conversation screen Last Seen & Online (WaEnhancer ShowOnline)
val wa_onChangeStatusMethod = findMethodDirect {
    val method = findMethod {
        matcher { usingStrings(listOf("ConversationViewFiller/setParentGroupProfilePhoto"), StringMatchType.Contains) }
    }.first()
    if (method.paramCount >= 6) {
        method
    } else {
        val waContact = findClass {
            matcher { usingStrings(listOf("WaContact/getDisplayName"), StringMatchType.Contains) }
        }.firstOrNull()
        val decl = method.declaredClass!!
        decl.methods.firstOrNull { m ->
            m.paramCount in 6..8 &&
                (waContact == null || (m.paramTypeNames[0] == waContact.name && m.paramTypeNames[1] == waContact.name))
        } ?: method
    }
}

val wa_sendPresenceMethod = findMethodDirect {
    val method = findMethod {
        matcher { usingStrings(listOf("app/send-presence-subscription jid="), StringMatchType.Contains) }
    }.first()
    var callers = method.callers
    if (callers.isEmpty()) {
        val iface = method.declaredClass?.interfaces?.firstOrNull()
        val superM = iface?.methods?.firstOrNull { it.name == method.name }
        if (superM != null) callers = superM.callers
    }
    callers.first { it.paramCount == 4 }
}

val wa_tcTokenMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("GET_RECEIVED_TOKEN_AND_TIMESTAMP_BY_JID"), StringMatchType.Contains) }
    }.first()
}

val wa_absViewHolderClass = findClassDirect {
    findClass {
        matcher { usingStrings(listOf("not recyclable"), StringMatchType.Contains) }
    }.first()
}

val wa_ephemeralInsertDbMethod = findMethodDirect {
    findMethod {
        matcher {
            usingStrings(listOf("expire_timestamp", "ephemeral_initiated_by_me", "ephemeral_trigger"), StringMatchType.Contains)
            returnType = "android.content.ContentValues"
        }
    }.first()
}

val wa_propsBooleanMethod = findMethodDirect {
    findMethod {
        matcher {
            usingStrings(listOf("Unknown BooleanField"), StringMatchType.Contains)
        }
    }.first()
}

val wa_getStatusUserMethod = findMethodDirect {
    findMethod {
        matcher {
            usingNumbers(0x7f12145d)
            returnType = "java.lang.String"
        }
    }.firstOrNull() ?: findMethod {
        matcher { usingNumbers(0x7f12145d) }
    }.first().callers.first { it.paramCount == 3 }
}

val wa_propsIntMethod = findMethodDirect {
    findMethod {
        matcher {
            usingStrings(listOf("Unknown IntField"), StringMatchType.Contains)
        }
    }.first()
}

val wa_antiRevokeFStatusClass = findClassDirect {
    findClass {
        matcher { usingStrings(listOf("RevokeStatusManager/failed"), StringMatchType.Contains) }
    }.first()
}

val wa_mediaViewMenuMethod = findMethodDirect {
    findMethod {
        matcher {
            declaredClass("com.whatsapp.mediaview.MediaViewFragment", StringMatchType.Equals)
            addInvoke {
                declaredClass = "android.view.MenuItem"
                name = "setShowAsAction"
            }
        }
    }.firstOrNull { m ->
        m.paramTypeNames.any { it == "android.view.Menu" }
    } ?: findMethod {
        matcher {
            declaredClass("MediaViewFragment", StringMatchType.EndsWith)
            addInvoke {
                declaredClass = "android.view.MenuItem"
                name = "setShowAsAction"
            }
        }
    }.first { m -> m.paramTypeNames.any { it == "android.view.Menu" } }
}

val wa_abstractMediaMessageClass = findClassDirect {
    findClass {
        matcher { usingStrings(listOf("Field is set but is null in MediaDataV2"), StringMatchType.Contains) }
    }.firstOrNull { c ->
        c.superClass?.name?.contains("17V") == true || c.superClass?.interfaces?.isNotEmpty() == true
    } ?: findClass {
        matcher { usingStrings(listOf("first_viewed_timestamp"), StringMatchType.Contains) }
    }.first()
}

val wa_rootDetectorMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings(listOf("/system/bin/su"), StringMatchType.Contains)
            returnType = "boolean"
        }
    }
}

val wa_checkEmulatorMethod = findMethodDirect {
    findMethod {
        matcher {
            usingStrings(listOf("Android SDK built for x86"), StringMatchType.Contains)
            returnType = "boolean"
        }
    }.first()
}

val wa_checkCustomRomMethod = findMethodDirect {
    findMethod {
        matcher {
            usingStrings(listOf("cyanogen"), StringMatchType.Contains)
            returnType = "boolean"
        }
    }.first()
}

val wa_menuManagerShowMethod = findMethodDirect {
    findMethod {
        matcher {
            usingStrings(listOf("MenuPopupHelper cannot be used without an anchor"), StringMatchType.Contains)
            returnType = "void"
        }
    }.first()
}

val wa_messageEditMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("MessageEditInfoStore/insertEditInfo/missing"), StringMatchType.Contains) }
    }.firstOrNull() ?: findMethod {
        matcher { usingStrings(listOf("MessageEditInfoStore/insertEditInfo"), StringMatchType.Contains) }
    }.first()
}

val wa_sharedMsgProcPlaintextMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("SharedMessageProcessor/handlePlaintext"), StringMatchType.Contains) }
    }.first()
}

val wa_originalKeyMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("FMessageUtil/getOriginalMessageKeyIfEdited"), StringMatchType.Contains) }
    }.firstOrNull() ?: run {
        val fmessageClass = findClass {
            matcher { usingStrings(listOf("FMessage/getSenderUserJid/key.id"), StringMatchType.Contains) }
        }.first()
        val keyClass = findClass {
            matcher {
                fieldCount(3)
                addMethod {
                    usingStrings(listOf("Key("), StringMatchType.Contains)
                    name = "toString"
                }
            }
        }.firstOrNull() ?: findClass {
            matcher {
                fieldCount(3)
                addMethod {
                    usingStrings(listOf("Key"), StringMatchType.Contains)
                    name = "toString"
                }
            }
        }.first()
        findMethod {
            matcher {
                modifiers = Modifier.STATIC
                paramTypes(fmessageClass.name)
                returnType = keyClass.name
                usingFields {
                    add {
                        type = keyClass.name
                        usingType = UsingType.Read
                    }
                }
                addInvoke {
                    declaredClass(fmessageClass.name)
                    returnType = "boolean"
                    paramCount = 0
                }
            }
        }.firstOrNull() ?: findMethod {
            matcher {
                modifiers = Modifier.STATIC
                paramTypes(fmessageClass.name)
                returnType = keyClass.name
                addInvoke {
                    declaredClass(fmessageClass.name)
                    returnType = "boolean"
                    paramCount = 0
                }
            }
        }.first()
    }
}

val wa_channelRecClass = findClassDirect {
    findClass {
        matcher { usingStrings(listOf("hasNewsletterSubscriptions"), StringMatchType.Contains) }
    }.first()
}

val wa_statusPlaybackFinishedMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("playbackPage/onPlaybackContentFinished"), StringMatchType.Contains) }
    }.first()
}

val wa_statusPlaybackActiveMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("playbackPage/pausePlayback"), StringMatchType.Contains) }
    }.firstOrNull() ?: findMethod {
        matcher { usingStrings(listOf("playbackPage/onViewActive"), StringMatchType.Contains) }
    }.firstOrNull() ?: findMethod {
        matcher { usingStrings(listOf("playbackPage/onResume"), StringMatchType.Contains) }
    }.firstOrNull() ?: findMethod {
        matcher { usingStrings(listOf("playbackPage/onPlaybackContentFinished"), StringMatchType.Contains) }
    }.first()
}

val wa_sendPlayedJobClass = findClassDirect {
    findClass {
        matcher { className("SendPlayedReceiptJob", StringMatchType.Contains) }
    }.first()
}

val wa_jobManagerClass = findClassDirect {
    findClass {
        matcher { usingStrings(listOf("WaJobManager/start"), StringMatchType.Contains) }
    }.first()
}

val wa_jobManagerAddMethod = findMethodDirect {
    val cls = wa_jobManagerClass()
    cls.methods.first { m ->
        m.paramCount == 1 && m.paramTypeNames[0] == "org.whispersystems.jobqueue.Job"
    }
}

val wa_senderPlayedBusinessMethod = findMethodDirect {
    val cls = findClass {
        matcher { usingStrings(listOf("sendmethods/sendClearDirty"), StringMatchType.Contains) }
    }.first()
    cls.methods.first { m ->
        m.paramCount > 0 && m.paramTypeNames[0] == "java.util.Set"
    }
}

val wa_callReceivedMethod = findMethodDirect {
    findMethod {
        matcher { usingStrings(listOf("VoiceService:callStateChanged"), StringMatchType.Contains) }
    }.firstOrNull() ?: findMethod {
        matcher { usingStrings(listOf("Voip/call/received"), StringMatchType.Contains) }
    }.first()
}

val wa_statusKeyClass = findClassDirect {
    findClass {
        matcher {
            usingStrings(listOf("Key(id=", "senderJid"), StringMatchType.Contains)
        }
    }.first()
}
