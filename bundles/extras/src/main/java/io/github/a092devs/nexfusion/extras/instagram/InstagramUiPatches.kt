package io.github.a092devs.nexfusion.extras.instagram

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement.returnConstant
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import java.lang.reflect.Field
import java.lang.reflect.Modifier

// UI and UX patches for Instagram.

private val expandCaptionsPair = findMethodListDirect {
    val candidates = findMethod {
        matcher {
            usingStrings(" [...]")
            paramCount = 7
        }
    }
    for (md in candidates) {
        if (!Modifier.isStatic(md.modifiers) || md.returnTypeName == "void") continue
        for (inv in md.invokes) {
            if (!inv.isMethod) continue
            val p = inv.paramTypeNames
            if (Modifier.isStatic(inv.modifiers) &&
                inv.returnTypeName == "java.lang.CharSequence" &&
                p.size == 6 &&
                p[1] == "java.lang.CharSequence" &&
                p[2] == "java.lang.CharSequence" &&
                p[3] == "java.lang.CharSequence" &&
                p[4] == "int" &&
                p[5] == "boolean"
            ) {
                return@findMethodListDirect listOf(md, inv)
            }
        }
    }
    emptyList()
}

val AlwaysShowFullCaptions = igPatch(
    name = "Always show full captions",
    description = "Expands truncated feed captions automatically without needing to tap more.",
    use = false,
) {
    runCatching {
        val pair = ::expandCaptionsPair.dexMethodList
        if (pair.size != 2) return@igPatch
        val inBuilder = ThreadLocal<Int>()
        pair[0].hookMethod {
            before {
                val d = inBuilder.get() ?: 0
                inBuilder.set(d + 1)
            }
            after {
                val d = inBuilder.get() ?: 0
                if (d <= 1) inBuilder.remove() else inBuilder.set(d - 1)
            }
        }
        pair[1].hookMethod {
            before { param ->
                if (inBuilder.get() != null && param.args.getOrNull(4) is Int) {
                    param.args[4] = Int.MAX_VALUE
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: AlwaysShowFullCaptions hook skipped" } }
}

val DisableSwipeToCamera = igPatch(
    name = "Disable swipe to camera",
    description = "Prevents swiping sideways on the home feed from opening the camera.",
    use = false,
) {
    runCatching {
        val pkg = "com.instagram.ui.swipenavigation.container."
        val container = classLoader.loadClass("${pkg}SwipeNavigationContainer")
        val config = classLoader.loadClass("${pkg}PositionConfig")

        var positionField: Field? = null
        val stringFields = mutableListOf<Field>()
        for (f in config.declaredFields) {
            if (Modifier.isStatic(f.modifiers)) continue
            if (f.type == Float::class.javaPrimitiveType) {
                if (positionField != null) return@igPatch
                positionField = f.apply { isAccessible = true }
            } else if (f.type == String::class.java) {
                stringFields += f.apply { isAccessible = true }
            }
        }
        val target = positionField ?: return@igPatch
        val clamped = runCatching {
            container.getDeclaredMethod("getClampedPosition").apply { isAccessible = true }
        }.getOrNull()
        val setInternal = container.getDeclaredMethod("setInternalPosition", config).apply { isAccessible = true }

        setInternal.hookMethod {
            before { param ->
                val cfg = param.args.getOrNull(0) ?: return@before
                if (target.getFloat(cfg) >= 0f) return@before
                if (stringFields.none { it.get(cfg) == "swipe" }) return@before
                if (clamped != null && (clamped.invoke(param.thisObject) as? Float ?: 0f) < 0f) return@before
                target.setFloat(cfg, 0f)
            }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: DisableSwipeToCamera hook skipped" } }
}

private val notesTrayComposeMethods = findMethodListDirect {
    findMethod {
        matcher { usingStrings("NotesTrayComposeItem.<init>.<anonymous> (NotesTrayComposeItem.kt)") }
    }.filter { !it.isConstructor && !it.isStaticInitializer }
}

private val notesTrayTaggedMethods = findMethodListDirect {
    findMethod {
        matcher { usingStrings("DirectInboxNotesTray") }
    }.filter { !it.isConstructor && !it.isStaticInitializer && it.paramCount >= 2 }
}

val HideNotesTray = igPatch(
    name = "Hide Notes tray",
    description = "Hides the Notes tray at the top of the Direct Messages inbox.",
    use = false,
) {
    runCatching {
        ::notesTrayComposeMethods.dexMethodList.forEach { method ->
            method.hookMethod { before { it.result = null } }
        }
        ::notesTrayTaggedMethods.dexMethodList.forEach { method ->
            method.hookMethod { before { it.result = null } }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: HideNotesTray hook skipped" } }
}

private val repostActionMethods = findMethodListDirect {
    val anchors = listOf(
        "android_purge_26_q3_RepostActionHandler_handleRepostButtonTapped",
        "android_purge_26_q3_OnBoardingExperiencesRepostActionHandlerProxy_handleRepostButtonTapped",
        "android_purge_26_q3_RepostActionHandler_performRepostAction",
    )
    anchors.flatMap { anchor ->
        findMethod {
            matcher {
                usingStrings(anchor)
                returnType = "void"
            }
        }
    }
}

val DisableRepostButton = igPatch(
    name = "Disable repost button",
    description = "Prevents accidental reposts from feed posts, Reels, and profile grids.",
    use = false,
) {
    runCatching {
        ::repostActionMethods.dexMethodList.forEach { method ->
            method.hookMethod { before { it.result = null } }
        }
        runCatching {
            val coroutineCls = classLoader.loadClass("com.instagram.reposts.data.RepostsRepository\$postRepost\$2")
            val repoCls = coroutineCls.enclosingClass
            if (repoCls != null) {
                repoCls.declaredMethods.firstOrNull { m ->
                    m.returnType == Void.TYPE && m.parameterTypes.lastOrNull()?.name == "kotlin.jvm.functions.Function1"
                }?.apply { isAccessible = true }?.hookMethod {
                    before { it.result = null }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: DisableRepostButton hook skipped" } }
}

private val communityNotesGetter = findMethodDirect {
    findMethod {
        matcher {
            declaredClass = "com.instagram.api.schemas.ImmutablePandoMediaOverlayPayloadSchema"
            paramCount = 0
            usingNumbers(0xc2d475a)
        }
    }.first()
}

val HideCommunityNotes = igPatch(
    name = "Hide community notes",
    description = "Hides community notes displayed under posts and Reels.",
    use = false,
) {
    runCatching {
        val name = ::communityNotesGetter.method.name
        for (clsName in arrayOf(
            "com.instagram.api.schemas.ImmutablePandoMediaOverlayPayloadSchema",
            "com.instagram.api.schemas.MediaOverlayPayloadSchema",
        )) {
            runCatching {
                classLoader.loadClass(clsName).getDeclaredMethod(name).apply { isAccessible = true }.hookMethod {
                    before { it.result = null }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: HideCommunityNotes hook skipped" } }
}

private val bottomNavHeightMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "int"
            usingStrings("config_showNavigationBar", "_hasNavigationBar_notFound")
        }
    }.firstOrNull { md ->
        val p = md.paramTypeNames
        p.isNotEmpty() && p[0].contains("Activity")
    } ?: findMethod {
        matcher {
            returnType = "int"
            usingStrings("config_showNavigationBar")
        }
    }.first { md ->
        val p = md.paramTypeNames
        p.isNotEmpty() && (p[0].contains("Activity") || p[0] == "android.content.Context")
    }
}

val RemoveBottomTabSpace = igPatch(
    name = "Remove space under tab bar",
    description = "Removes the extra empty space reserved below the bottom navigation bar.",
    use = false,
) {
    runCatching {
        ::bottomNavHeightMethod.hookMethod {
            before { it.result = 0 }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: RemoveBottomTabSpace hook skipped" } }
}

private val reelsAutoScrollMethod = findMethodDirect {
    findMethod {
        matcher {
            usingStrings("android_purge_26_q2_ClipsViewerExperimentUtil_isOptInAutoscrollEnabled")
            returnType = "boolean"
        }
    }.firstOrNull() ?: findMethod {
        matcher {
            usingStrings("auto_scroll")
            modifiers = Modifier.STATIC
            paramTypes("com.instagram.common.session.UserSession", "boolean")
            returnType = "boolean"
        }
    }.first()
}

val ReelsAutoScroll = igPatch(
    name = "Reels auto-scroll",
    description = "Unlocks Instagram's native Auto scroll option in the Reels menu.",
    use = false,
) {
    runCatching {
        ::reelsAutoScrollMethod.hookMethod {
            after { it.result = true }
        }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: ReelsAutoScroll hook skipped" } }
}

private const val USER_SESSION_CLASS = "com.instagram.common.session.UserSession"
private const val MOBILECONFIG_GETTER_CLASS = "com.facebook.mobileconfig.factory.MobileConfigUnsafeContext"

internal val employeeGateMethod = findMethodDirect {
    val stringGate = findMethod {
        matcher { usingStrings("is_employee") }
    }.firstNotNullOfOrNull { ref ->
        ref.invokes.firstOrNull { invoked ->
            invoked.returnTypeName == "boolean" &&
                invoked.paramTypeNames == listOf(USER_SESSION_CLASS)
        }
    }
    if (stringGate != null) return@findMethodDirect stringGate

    val candidates = findMethod {
        matcher {
            returnType = "boolean"
            paramTypes(USER_SESSION_CLASS)
        }
    }
    candidates
        .filter { candidate ->
            candidate.opCodes.size <= 16 &&
                candidate.invokes.any { inv ->
                    inv.declaredClassName == MOBILECONFIG_GETTER_CLASS &&
                        inv.returnTypeName == "boolean" &&
                        inv.paramTypeNames == listOf("long")
                }
        }
        .maxByOrNull { candidate -> candidate.callers.mapTo(HashSet()) { it.className }.size }
        ?: throw NoSuchElementException("Employee gate method not found")
}

internal val devOptionsSettingsGateMethod = findMethodDirect {
    val handler = findMethod {
        matcher { usingStrings("settings_devoptions") }
    }.firstOrNull { m ->
        m.invokes.any { inv ->
            inv.returnTypeName == "boolean" && inv.paramTypeNames == listOf(USER_SESSION_CLASS)
        }
    } ?: throw NoSuchElementException("settings_devoptions handler not found")
    handler.invokes.first { inv ->
        inv.returnTypeName == "boolean" && inv.paramTypeNames == listOf(USER_SESSION_CLASS)
    }
}

internal val devOptionsLauncherMethod = findMethodDirect {
    val handler = findMethod {
        matcher { usingStrings("settings_devoptions") }
    }.firstOrNull { m ->
        m.invokes.any { inv ->
            inv.returnTypeName == "void" &&
                inv.paramTypeNames == listOf(
                    "android.content.Context",
                    "androidx.fragment.app.FragmentActivity",
                    USER_SESSION_CLASS,
                )
        }
    } ?: throw NoSuchElementException("settings_devoptions launcher not found")
    handler.invokes.first { inv ->
        inv.returnTypeName == "void" &&
            inv.paramTypeNames == listOf(
                "android.content.Context",
                "androidx.fragment.app.FragmentActivity",
                USER_SESSION_CLASS,
            )
    }
}

private object DevOptionsHelper {
    @Volatile
    private var cachedSessionMethod: java.lang.reflect.Method? = null

    fun findUserSession(activity: android.app.Activity): Any? {
        val userSessionCls = runCatching {
            activity.classLoader.loadClass(USER_SESSION_CLASS)
        }.getOrNull() ?: return null

        cachedSessionMethod?.let { m ->
            val res = runCatching { m.invoke(activity) }.getOrNull()
            if (res != null && userSessionCls.isInstance(res)) return res
        }

        var cls: Class<*>? = activity.javaClass
        while (cls != null && cls != android.app.Activity::class.java && cls != Any::class.java) {
            for (m in cls.declaredMethods) {
                if (m.parameterCount != 0) continue
                val ret = m.returnType
                if (ret == Any::class.java || ret.isPrimitive || !ret.isAssignableFrom(userSessionCls)) continue
                m.isAccessible = true
                val res = runCatching { m.invoke(activity) }.getOrNull()
                if (res != null && userSessionCls.isInstance(res)) {
                    cachedSessionMethod = m
                    return res
                }
            }
            for (f in cls.declaredFields) {
                val ft = f.type
                if (ft == Any::class.java || ft.isPrimitive || !ft.isAssignableFrom(userSessionCls)) continue
                f.isAccessible = true
                val res = runCatching { f.get(activity) }.getOrNull()
                if (res != null && userSessionCls.isInstance(res)) return res
            }
            cls = cls.superclass
        }
        return null
    }
}

private val isLaunchingDevOptions = ThreadLocal.withInitial { false }

val EnableDeveloperOptions = igPatch(
    name = "Enable developer options",
    description = "Unlocks Instagram's internal Developer Options menu (long-press the Search tab icon to open).",
    use = false,
) {
    val launcher = runCatching {
        ::devOptionsLauncherMethod.method.apply { isAccessible = true }
    }.getOrNull()
    NexFusionInstagramSettings.registerSearchLongPress { activity ->
        if (!NexFusionInstagramSettings.isToggleEnabled("enable_developer_options", activity)) return@registerSearchLongPress
        runCatching {
            val targetLauncher = launcher ?: error("Developer Options launcher unavailable")
            val userSession = DevOptionsHelper.findUserSession(activity)
                ?: error("Active UserSession not found")
            val receiver = if (java.lang.reflect.Modifier.isStatic(targetLauncher.modifiers)) {
                null
            } else {
                val cls = targetLauncher.declaringClass
                cls.declaredFields.firstOrNull {
                    java.lang.reflect.Modifier.isStatic(it.modifiers) && cls.isAssignableFrom(it.type)
                }?.apply { isAccessible = true }?.get(null)
                    ?: cls.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
            }
            isLaunchingDevOptions.set(true)
            try {
                targetLauncher.invoke(receiver, activity, activity, userSession)
            } finally {
                isLaunchingDevOptions.set(false)
            }
        }.onFailure { err ->
            XposedBridge.log("NexFusion DevOptions failed: ${err.stackTraceToString().take(800)}")
            Toast.makeText(activity, "Open Profile → Settings → Internal / Developer Options", Toast.LENGTH_SHORT).show()
        }
    }
    runCatching {
        ::employeeGateMethod.hookMethod {
            before { param ->
                if (isLaunchingDevOptions.get() == true &&
                    NexFusionInstagramSettings.isToggleEnabled("enable_developer_options")
                ) {
                    param.result = true
                }
            }
        }
        runCatching {
            ::devOptionsSettingsGateMethod.hookMethod {
                before { param ->
                    if (isLaunchingDevOptions.get() == true &&
                        NexFusionInstagramSettings.isToggleEnabled("enable_developer_options")
                    ) {
                        param.result = true
                    }
                }
            }
        }
        PatcherLog.info { "NexFusion Instagram: EnableDeveloperOptions hooked" }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: EnableDeveloperOptions hook skipped" } }
}

private object CopyUsernameHelper {
    private const val PROFILE_FRAGMENT = "com.instagram.profile.fragment.UserDetailFragment"
    private const val COPY_ITEM_ID = 0x4E464355

    fun install(classLoader: ClassLoader) {
        val fragmentClass = classLoader.loadClass("androidx.fragment.app.Fragment")
        XposedBridge.hookAllMethods(
            fragmentClass,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val frag = param.thisObject ?: return
                    if (!isProfileFragment(frag)) return
                    val root = runCatching { fragmentClass.getMethod("getView").invoke(frag) as? View }.getOrNull() ?: return
                    root.postDelayed({ attach(frag, root) }, 500L)
                }
            },
        )
    }

    private fun isProfileFragment(fragment: Any): Boolean {
        var c: Class<*>? = fragment.javaClass
        while (c != null && c != Any::class.java) {
            if (c.name == PROFILE_FRAGMENT) return true
            c = c.superclass
        }
        return false
    }

    private fun attach(fragment: Any, root: View) {
        val handle = findHandle(root, profileUsername(fragment)) ?: return
        handle.setOnLongClickListener { view ->
            val value = usernameFromView(view as TextView, profileUsername(fragment)) ?: return@setOnLongClickListener false
            PopupMenu(view.context, view).apply {
                menu.add(0, COPY_ITEM_ID, 0, "Copy username").setOnMenuItemClickListener {
                    val cm = view.context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        ?: return@setOnMenuItemClickListener false
                    cm.setPrimaryClip(ClipData.newPlainText("Instagram username", value))
                    Toast.makeText(view.context, "Copied @$value", Toast.LENGTH_SHORT).show()
                    true
                }
                show()
            }
            true
        }
    }

    private fun findHandle(view: View, known: String?): TextView? {
        if (view is TextView && view.isShown) {
            val text = view.text?.toString()?.trim()?.removePrefix("@").orEmpty()
            if (text.isNotEmpty() && known != null && text.equals(known, ignoreCase = true)) {
                return view
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findHandle(view.getChildAt(i), known)?.let { return it }
            }
        }
        return null
    }

    private fun usernameFromView(tv: TextView, fallback: String?): String? {
        val raw = tv.text?.toString()?.trim()?.removePrefix("@").orEmpty()
        return raw.takeIf { it.isNotEmpty() && !it.contains(' ') } ?: fallback
    }

    private fun profileUsername(fragment: Any): String? = runCatching {
        val args = fragment.javaClass.getMethod("getArguments").invoke(fragment) as? android.os.Bundle ?: return@runCatching null
        for (key in listOf("username", "user_name", "target_username")) {
            val v = args.getString(key)?.trim()?.removePrefix("@")
            if (!v.isNullOrEmpty()) return@runCatching v
        }
        null
    }.getOrNull()
}

val CopyProfileUsername = igPatch(
    name = "Copy profile username",
    description = "Long-press a profile's username handle to copy it to the clipboard.",
    use = false,
) {
    runCatching {
        CopyUsernameHelper.install(classLoader)
        PatcherLog.info { "NexFusion Instagram: CopyProfileUsername hooked" }
    }.onFailure { PatcherLog.info(it) { "NexFusion Instagram: CopyProfileUsername hook skipped" } }
}
