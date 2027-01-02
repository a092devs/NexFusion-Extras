// Ported from ImNoammm/Noams-Morphe-Patches (GPL-3.0).
// https://github.com/ImNoammm/Noams-Morphe-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.chesscom

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import io.github.a092devs.nexfusion.PatchExecutor
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.chesscom.runtime.Features
import io.github.a092devs.nexfusion.extras.chesscom.runtime.Utils
import io.github.a092devs.nexfusion.extras.chesscom.runtime.ads.Ads
import io.github.a092devs.nexfusion.extras.chesscom.runtime.arrows.Arrows
import io.github.a092devs.nexfusion.extras.chesscom.runtime.board.BoardViews
import io.github.a092devs.nexfusion.extras.chesscom.runtime.botunlock.BotUnlock
import io.github.a092devs.nexfusion.extras.chesscom.runtime.coach.Coach
import io.github.a092devs.nexfusion.extras.chesscom.runtime.gamereview.GameReview
import io.github.a092devs.nexfusion.extras.chesscom.runtime.gamereview.GameReviewExtension
import io.github.a092devs.nexfusion.extras.chesscom.runtime.gamereview.ReviewChooser
import io.github.a092devs.nexfusion.extras.chesscom.runtime.lichesspuzzle.LichessPuzzles
import io.github.a092devs.nexfusion.extras.chesscom.runtime.premium.PremiumUnlock
import io.github.a092devs.nexfusion.extras.chesscom.runtime.settings.MoreEntry
import io.github.a092devs.nexfusion.extras.chesscom.runtime.stockfish.Analysis
import io.github.a092devs.nexfusion.extras.chesscom.runtime.theme.ThemeUnlock
import io.github.a092devs.nexfusion.extras.common.installScreenshotBypass
import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.findClassDirect
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.morphe.string
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Method

private var chessInitialized = false
private var boardCoreHooked = false

private const val NEXFUSION_SETTINGS_TITLE_ID = 0x7F7E0001

private object MoreMenuStateToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = listOf(),
    strings = listOf("MoreMenuUiState(items="),
)

private val MoreMenuUiStateClass = findClassDirect { MoreMenuStateToStringFingerprint().declaredClass!! }

private val HomeMoreMenuClickMethods = io.github.a092devs.nexfusion.morphe.findMethodListDirect {
    findClass {
        matcher {
            className("com.chess.home.more.", org.luckypray.dexkit.query.enums.StringMatchType.StartsWith)
        }
    }.flatMap { cls ->
        cls.findMethod {
            matcher {
                returnType = "void"
                paramTypes("com.chess.home.more.MoreMenuItemKey")
            }
        }
    }
}

private fun PatchExecutor.ensureChessInit() {
    if (chessInitialized) return
    chessInitialized = true
    runCatching {
        Utils.onApplicationCreate(appContext as? Application)
    }.onFailure { PatcherLog.info(it) { "Chess.com: Utils.onApplicationCreate skipped" } }

    runCatching {
        val homeAct = classLoader.loadClass("com.chess.home.HomeActivity")
        XposedHelpers.findAndHookMethod(
            homeAct,
            "onCreate",
            Bundle::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    Utils.onApplicationCreate(activity.application)
                }
            }
        )
    }.onFailure { PatcherLog.info(it) { "Chess.com: HomeActivity.onCreate hook skipped" } }

    // Add "NexFusion Patches" row at the top of the More tab (opens SettingsDialog).
    runCatching {
        val keyCls = classLoader.loadClass("com.chess.home.more.MoreMenuItemKey")
        val constants = keyCls.enumConstants ?: emptyArray()
        val trackingField = keyCls.declaredFields.firstOrNull { it.type == String::class.java }
            ?.apply { isAccessible = true }
        val titleField = keyCls.declaredFields.firstOrNull { it.name.contains("title", ignoreCase = true) }
            ?.apply { isAccessible = true }
        val iconField = keyCls.declaredFields.firstOrNull { it.name.contains("icon", ignoreCase = true) }
            ?.apply { isAccessible = true }

        val targetKey = constants.firstOrNull { c ->
            (trackingField?.get(c) as? String) == "other_apps"
        } ?: constants.firstOrNull { c ->
            (trackingField?.get(c) as? String) == "membership"
        }
        val iconKey = constants.firstOrNull { c ->
            (trackingField?.get(c) as? String) == "enhanced_review"
        } ?: constants.firstOrNull { c ->
            (trackingField?.get(c) as? String) == "settings"
        }

        if (targetKey != null) {
            MoreEntry.setTargetKey(targetKey)
            val customIconRes = iconKey?.let { iconField?.getInt(it) }
            titleField?.setInt(targetKey, NEXFUSION_SETTINGS_TITLE_ID)
            if (customIconRes != null && customIconRes != 0) {
                iconField?.setInt(targetKey, customIconRes)
            }

            // Also hook int-returning getters on MoreMenuItemKey in case title/icon are read via getter
            keyCls.declaredMethods.filter { it.parameterTypes.isEmpty() && it.returnType == Int::class.javaPrimitiveType }
                .forEach { m ->
                    XposedBridge.hookMethod(m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (param.thisObject !== targetKey) return
                            if (m.name == "c" || m.name.contains("title", ignoreCase = true)) {
                                param.result = NEXFUSION_SETTINGS_TITLE_ID
                            } else if ((m.name == "a" || m.name.contains("icon", ignoreCase = true)) &&
                                customIconRes != null && customIconRes != 0
                            ) {
                                param.result = customIconRes
                            }
                        }
                    })
                }

            // Intercept Resources.getString / getText for our sentinel title resource ID
            val resCls = android.content.res.Resources::class.java
            XposedHelpers.findAndHookMethod(
                resCls,
                "getString",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (param.args[0] == NEXFUSION_SETTINGS_TITLE_ID) {
                            param.result = "NexFusion Patches"
                        }
                    }
                },
            )
            XposedHelpers.findAndHookMethod(
                resCls,
                "getText",
                Int::class.javaPrimitiveType,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (param.args[0] == NEXFUSION_SETTINGS_TITLE_ID) {
                            param.result = "NexFusion Patches"
                        }
                    }
                },
            )

            // Prepend our row in MoreMenuUiState.<init>(List, ...)
            ::MoreMenuUiStateClass.clazz.declaredConstructors.firstOrNull {
                it.parameterTypes.firstOrNull() == List::class.java
            }?.let { ctor ->
                XposedBridge.hookMethod(ctor, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val list = param.args.getOrNull(0) as? List<*> ?: return
                        param.args[0] = MoreEntry.items(list)
                    }
                })
            }

            // Intercept More row click
            ::HomeMoreMenuClickMethods.dexMethodList.forEach { dexMethod ->
                dexMethod.hookMethod {
                    before { param ->
                        if (MoreEntry.onClick(param.args.getOrNull(0))) {
                            param.result = null
                        }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: MoreEntry settings hook skipped" } }
}

private object ShowDialogDirectionFingerprint : Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC, AccessFlags.FINAL),
    returnType = "V",
    parameters = listOf(
        "L",
        "Lcom/chess/navigationinterface/NavigationDialogDirections;",
        "Landroidx/fragment/app/FragmentManager;",
    ),
    strings = listOf("fragmentManager"),
)

private object NavigateFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf(
        "Landroidx/fragment/app/FragmentActivity;",
        "Lcom/chess/navigationinterface/NavigationDirections;",
    ),
    strings = listOf("activity", "directions"),
)

private val SessionStorePremiumStatusMethods = io.github.a092devs.nexfusion.morphe.findMethodListDirect {
    findClass {
        matcher {
            interfaces {
                add("com.chess.net.v1.users.SessionStore")
            }
        }
    }.flatMap { cls ->
        cls.findMethod {
            matcher {
                returnType = "com.chess.entities.PremiumStatus"
            }
        }
    }
}

private val V2PiecesClass = findClassDirect {
    findClass {
        matcher {
            className("com.chess.chessboard.v2.")
            superClass("android.view.ViewGroup")
        }
    }.firstOrNull { cls ->
        cls.methods.any { it.methodName == "setPiecesGraphics" }
    }!!
}

private val GameReviewV2V0DMethod = findMethodDirect {
    findClass {
        matcher { className("com.chess.gamereview.v2.") }
    }.firstNotNullOf { cls ->
        cls.findMethod {
            matcher {
                paramCount = 2
                returnType("com.chess.gamereview.api.")
            }
        }.firstOrNull { m ->
            val p = m.paramTypeNames
            p.size == 2 &&
                p[0].startsWith("com.chess.chessboard.variants.") &&
                p[1].endsWith("\$AnalyzedPosition\$Eval")
        }
    }
}

private val GameReviewV2V0JMethod = findMethodDirect {
    findClass {
        matcher { className("com.chess.gamereview.v2.") }
    }.firstNotNullOf { cls ->
        cls.findMethod {
            matcher {
                paramCount = 4
                returnType("com.chess.gamereview.api.")
            }
        }.firstOrNull { m ->
            val p = m.paramTypeNames
            p.size == 4 &&
                p[0].endsWith("\$AnalyzedPosition") &&
                p[1].startsWith("com.chess.chessboard.history.") &&
                p[2] == "com.chess.entities.GameAnalysisPermissions" &&
                p[3] == "boolean"
        }
    }
}

private val GameAnalysisServiceImplGetPermissionsMethod = findMethodDirect {
    findClass {
        matcher { className("com.chess.net.v1.analysis.") }
    }.filter { cls ->
        !java.lang.reflect.Modifier.isInterface(cls.modifiers)
    }.firstNotNullOf { cls ->
        cls.findMethod {
            matcher {
                name = "a"
                paramCount = 2
                returnType = "java.lang.Object"
            }
        }.firstOrNull { m ->
            m.paramTypeNames.getOrNull(0) == "com.chess.entities.CompatGameIdAndType"
        }
    }
}

private fun PatchExecutor.ensureBoardCoreHooks() {
    if (boardCoreHooked) return
    boardCoreHooked = true

    // V1 ChessBoardView: touch, flip, and PieceView init attachment (zero DexKit).
    runCatching {
        val boardCls = classLoader.loadClass("com.chess.chessboard.view.ChessBoardView")
        XposedHelpers.findAndHookMethod(
            boardCls,
            "onTouchEvent",
            MotionEvent::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    val event = param.args.getOrNull(0) as? MotionEvent ?: return
                    if (Arrows.onTouch(view, event)) {
                        param.result = true
                    }
                }
            }
        )
        boardCls.declaredMethods.firstOrNull {
            it.name == "setFlipBoard" && it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))
        }?.let { m ->
            XposedBridge.hookMethod(m, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    val flipped = param.args.getOrNull(0) as? Boolean ?: return
                    BoardViews.onFlipped(view, flipped)
                }
            })
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: v1 ChessBoardView hooks skipped" } }

    runCatching {
        val pieceViewCls = classLoader.loadClass("com.chess.chessboard.view.viewlayers.PieceView")
        pieceViewCls.declaredMethods.firstOrNull { m ->
            m.returnType == Void.TYPE &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0].name.startsWith("com.chess.chessboard.")
        }?.let { m ->
            XposedBridge.hookMethod(m, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? ViewGroup ?: return
                    Arrows.attach(view)
                }
            })
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: PieceView attach hook skipped" } }

    // V2 ChessBoardView: touch, constructor attachment, and flip (zero DexKit).
    runCatching {
        BoardViews.setV2PiecesType(::V2PiecesClass.clazz.name)
    }.onFailure { PatcherLog.info(it) { "Chess.com: V2PiecesClass lookup skipped" } }
    runCatching {
        val v2BoardCls = classLoader.loadClass("com.chess.chessboard.v2.ChessBoardView")
        XposedHelpers.findAndHookMethod(
            v2BoardCls,
            "onTouchEvent",
            MotionEvent::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    val event = param.args.getOrNull(0) as? MotionEvent ?: return
                    if (Arrows.onTouch(view, event)) {
                        param.result = true
                    }
                }
            }
        )
        v2BoardCls.declaredConstructors.forEach { ctor ->
            XposedBridge.hookMethod(ctor, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? ViewGroup ?: return
                    Arrows.attachBoard(view)
                }
            })
        }
        v2BoardCls.declaredMethods.firstOrNull {
            it.name == "setBoardFlipped" && it.parameterTypes.contentEquals(arrayOf(Boolean::class.javaPrimitiveType))
        }?.let { m ->
            XposedBridge.hookMethod(m, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val view = param.thisObject as? View ?: return
                    val flipped = param.args.getOrNull(0) as? Boolean ?: return
                    BoardViews.onFlipped(view, flipped)
                }
            })
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: v2 ChessBoardView hooks skipped" } }
}

private fun forceFalseStateFlows(instance: Any?) {
    if (instance == null) return
    runCatching {
        for (f in instance.javaClass.declaredFields) {
            f.isAccessible = true
            val v = f.get(instance) ?: continue
            if (v.javaClass.name == "kotlinx.coroutines.flow.StateFlowImpl") {
                val getVal = v.javaClass.methods.firstOrNull {
                    it.name == "getValue" && it.parameterTypes.isEmpty()
                }?.invoke(v)
                if (getVal is Boolean) {
                    v.javaClass.methods.firstOrNull {
                        it.name == "setValue" && it.parameterTypes.size == 1
                    }?.invoke(v, java.lang.Boolean.FALSE)
                }
            }
        }
    }
}

val ChessComNoAds = patch(
    name = "No ads",
    description = "Disables banner, full-screen, and game-over ads and Remove Ads links.",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.NO_ADS)

    runCatching {
        val loginData = classLoader.loadClass("com.chess.net.model.LoginData")
        XposedHelpers.findAndHookMethod(
            loginData,
            "getShow_ads",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val orig = param.result as? Boolean ?: return
                    param.result = Ads.showAds(orig)
                }
            }
        )
    }.onFailure { PatcherLog.info(it) { "Chess.com: LoginData.getShow_ads hook skipped" } }

    runCatching {
        val cls = classLoader.loadClass("com.chess.internal.ads.AditudeAdsInitializer")
        cls.declaredConstructors.forEach { ctor ->
            XposedBridge.hookMethod(ctor, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (Ads.enabled()) {
                        forceFalseStateFlows(param.thisObject)
                    }
                }
            })
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: AditudeAdsInitializer ctor hook skipped" } }
}

val ChessComDisableFlagSecure = patch(
    name = "Disable FLAG_SECURE",
    description = "Allows screenshots and screen recording across all screens.",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.DISABLE_FLAG_SECURE)
    installScreenshotBypass("Chess.com", classLoader)
}

val ChessComPremiumUnlock = patch(
    name = "Unlock Premium & Puzzles",
    description = "Spoofs client-side Premium tier to Diamond for lessons, drills, puzzles, insights, and themes.",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.PREMIUM_UNLOCK)

    runCatching {
        val statusCls = classLoader.loadClass("com.chess.entities.PremiumStatus")
        val diamond = statusCls.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == "DIAMOND" }
        if (diamond != null) {
            val diamondCode = statusCls.declaredMethods.firstOrNull {
                it.parameterTypes.isEmpty() && it.returnType == Int::class.javaPrimitiveType
            }?.invoke(diamond) as? Int ?: 5

            val loginData = classLoader.loadClass("com.chess.net.model.LoginData")
            XposedHelpers.findAndHookMethod(
                loginData,
                "getPremium_status",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (PremiumUnlock.enabled()) {
                            param.result = diamondCode
                        }
                    }
                }
            )
            loginData.declaredMethods.forEach { m ->
                if (m.returnType == statusCls && m.parameterTypes.isEmpty()) {
                    XposedBridge.hookMethod(m, object : XC_MethodHook() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            if (PremiumUnlock.enabled()) {
                                param.result = diamond
                            }
                        }
                    })
                }
            }

            ::SessionStorePremiumStatusMethods.dexMethodList.forEach { dexMethod ->
                dexMethod.hookMethod {
                    before { param ->
                        if (PremiumUnlock.enabled()) {
                            param.result = diamond
                        }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: PremiumUnlock hook skipped" } }
}

private val ThemeItemCtors = io.github.a092devs.nexfusion.morphe.findMethodListDirect {
    findClass {
        matcher {
            className("com.chess.themes.", org.luckypray.dexkit.query.enums.StringMatchType.StartsWith)
        }
    }.flatMap { cls ->
        cls.findMethod {
            matcher {
                name = "<init>"
                paramCount = 2
                returnType = "void"
            }
        }.filter { m ->
            val p = m.paramTypeNames
            p.size == 2 && p[0].startsWith("com.chess.themes.") && p[1] == "boolean"
        }
    }
}

val ChessComThemeUnlock = patch(
    name = "Unlock all themes",
    description = "Unlocks all board themes, piece sets, backgrounds, and sound sets in More -> Theme.",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.THEME_UNLOCK)

    // 1. Force unlocked = true on all com.chess.themes.* item wrappers (survives R8 renames)
    runCatching {
        ::ThemeItemCtors.dexMethodList.forEach { dexMethod ->
            dexMethod.hookMethod {
                before { param ->
                    val unlocked = param.args.getOrNull(1) as? Boolean ?: return@before
                    param.args[1] = ThemeUnlock.unlocked(unlocked)
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: ThemeItemCtors hook skipped" } }

    // 2. Clear UnlockablePreview lock metadata on chesscom.themes.v2.* protos
    listOf(
        "chesscom.themes.v2.Background",
        "chesscom.themes.v2.BoardStyle",
        "chesscom.themes.v2.PieceSet",
        "chesscom.themes.v2.SoundSet",
    ).forEach { clsName ->
        runCatching {
            val cls = classLoader.loadClass(clsName)
            XposedHelpers.findAndHookMethod(
                cls,
                "getUnlockable_preview",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (ThemeUnlock.unlocked(false)) {
                            param.result = null
                        }
                    }
                },
            )
        }.onFailure { PatcherLog.info(it) { "Chess.com: $clsName unlockable hook skipped" } }
    }
}

val ChessComBotUnlock = patch(
    name = "Unlock all bots",
    description = "Unlocks all bots in Versus Bots, including Premium-only bots.",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.BOT_UNLOCK)

    runCatching {
        val protoCls = classLoader.loadClass("chesscom.bots.v1.BotPersonality")
        XposedHelpers.findAndHookMethod(
            protoCls,
            "getCan_play",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (BotUnlock.enabled()) param.result = java.lang.Boolean.TRUE
                }
            }
        )
        XposedHelpers.findAndHookMethod(
            protoCls,
            "getEnabled",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (BotUnlock.enabled()) param.result = true
                }
            }
        )
        XposedHelpers.findAndHookMethod(
            protoCls,
            "getPremium",
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (BotUnlock.enabled()) param.result = java.lang.Boolean.FALSE
                }
            }
        )
    }.onFailure { PatcherLog.info(it) { "Chess.com: BotPersonality hook skipped" } }

    runCatching {
        val lockedCls = classLoader.loadClass("com.chess.features.versusbots.ui.d2")
        val botCls = classLoader.loadClass("com.chess.features.versusbots.Bot")
        lockedCls.declaredMethods.firstOrNull {
            it.returnType == Boolean::class.javaPrimitiveType &&
                it.parameterTypes.contentEquals(arrayOf(botCls))
        }?.let { m ->
            XposedBridge.hookMethod(m, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (BotUnlock.enabled()) param.result = false
                }
            })
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: LockedBotsCheck hook skipped" } }

    runCatching {
        val personalityBot = classLoader.loadClass("com.chess.features.versusbots.Bot\$PersonalityBot")
        // Constructor: (..., z: Boolean, map, z2: Boolean [canPlay?], str, z3: Boolean [isPremium?], ...)
        personalityBot.declaredMethods.firstOrNull {
            it.name == "e" && it.parameterTypes.isEmpty() && it.returnType == Boolean::class.javaPrimitiveType
        }?.let { m ->
            XposedBridge.hookMethod(m, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (BotUnlock.enabled()) param.result = false
                }
            })
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: PersonalityBot hook skipped" } }
}

val ChessComUnlimitedCoach = patch(
    name = "Unlimited Play Coach",
    description = "Removes the daily free game limit on Play Coach.",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.UNLIMITED_COACH)

    runCatching {
        val quotaCls = classLoader.loadClass("com.chess.features.versusbots.coach.CoachGamesQuotaServiceImpl")
        quotaCls.declaredMethods.forEach { m ->
            if (m.name == "b" && m.parameterTypes.size == 1 && m.returnType == Any::class.java) {
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (Coach.enabled()) param.result = java.lang.Boolean.TRUE
                    }
                })
            } else if (m.name == "c" && m.parameterTypes.size == 2 && m.parameterTypes[0] == String::class.java) {
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (Coach.enabled()) param.result = Unit
                    }
                })
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: UnlimitedCoach hook skipped" } }
}

val ChessComGameReview = patch(
    name = "Unlimited analysis",
    description = "Unlocks unlimited Game Review and analysis permissions.",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.GAME_REVIEW)
    Features.markPatched(Features.GREAT_MOVES)

    runCatching {
        val permsCls = classLoader.loadClass("com.chess.entities.GameAnalysisPermissions")
        listOf(
            "getCanCreate",
            "getCanMoveFeedback",
            "getCanMoveStrength",
            "getCanViewAccuracyAndMoves",
            "getCanViewCoachCommentary",
        ).forEach { name ->
            permsCls.declaredMethods.firstOrNull {
                it.name == name && it.parameterTypes.isEmpty() && it.returnType == Boolean::class.javaPrimitiveType
            }?.let { m ->
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (GameReview.enabled()) {
                            param.result = true
                        }
                    }
                })
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: GameAnalysisPermissions hook skipped" } }

    runCatching {
        listOf(NavigateFingerprint, ShowDialogDirectionFingerprint).forEach { fp ->
            fp.hookMethod {
                before { param ->
                    val p0 = param.args.getOrNull(0)
                    val p1 = param.args.getOrNull(1)
                    if (ReviewChooser.intercept(param.method as? Method, param.thisObject, p0, p1)) {
                        param.result = null
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: GameReview navigation hook skipped" } }

    runCatching {
        val repoCls = classLoader.loadClass("com.chess.gamereview.repository.GameAnalysisRepositoryImpl")
        val repoMethod = repoCls.declaredMethods.firstOrNull { m ->
            m.parameterTypes.size in 7..9 &&
                m.parameterTypes.any { it.name == "com.chess.entities.AnalysisDepth" } &&
                m.parameterTypes.any { it.name == "com.chess.entities.AnalysisEngine" }
        }
        if (repoMethod != null) {
            val configIdx = repoMethod.parameterTypes.indexOfFirst {
                it.name == "com.chess.entities.ComputerAnalysisConfiguration"
            }
            val sideIdx = repoMethod.parameterTypes.indexOfFirst {
                it.name == "com.chess.entities.UserSide"
            }
            XposedBridge.hookMethod(
                repoMethod,
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (!GameReview.local()) return
                        if (sideIdx >= 0) {
                            GameReviewExtension.noteUserSide(param.args.getOrNull(sideIdx))
                        }
                        val config = param.args.getOrNull(if (configIdx >= 0) configIdx else 0)
                        param.result = GameReviewExtension.getLocalAnalysisFlowForConfig(
                            repoMethod.returnType,
                            config,
                        )
                    }
                },
            )
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: GameAnalysisRepositoryImpl hook skipped" } }

    runCatching {
        ::GameReviewV2V0DMethod.hookMethod {
            before { param ->
                if (GameReview.local()) {
                    param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: GameReviewV2V0D hook skipped" } }

    runCatching {
        ::GameReviewV2V0JMethod.hookMethod {
            before { param ->
                val p0 = param.args.getOrNull(0)
                val p1 = param.args.getOrNull(1)
                if (GameReviewExtension.shouldUseDummyMove(p0, p1)) {
                    val retType = (param.method as? Method)?.returnType ?: return@before
                    GameReviewExtension.buildDummyMoveResult(retType, p1)?.let {
                        param.result = it
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: GameReviewV2V0J hook skipped" } }

    runCatching {
        ::GameAnalysisServiceImplGetPermissionsMethod.hookMethod {
            before { param ->
                if (GameReview.localPermissions()) {
                    GameReviewExtension.getFullGameAnalysisPermissions()?.let {
                        param.result = it
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: GameAnalysisServiceImpl permissions hook skipped" } }
}

val ChessComStockfish = patch(
    name = "Stockfish engine",
    description = "Shows best-move arrows and eval bar in analysis and finished games (uses Lichess Cloud Eval if native Stockfish is absent).",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.STOCKFISH)
    ensureBoardCoreHooks()

    runCatching {
        val v2Board = classLoader.loadClass("com.chess.chessboard.v2.ChessBoardView")
        val getPosition = v2Board.declaredMethods.singleOrNull {
            it.name == "getPosition" && it.parameterTypes.isEmpty()
        }
        if (getPosition != null) {
            val posType = getPosition.returnType
            val fenGetter = posType.declaredMethods.singleOrNull {
                it.parameterTypes.isEmpty() && it.returnType == String::class.java && it.name != "toString"
            }
            if (fenGetter != null) {
                Analysis.setFenMethod(fenGetter.name)
            }
            v2Board.declaredMethods.singleOrNull {
                it.name == "setPosition" && it.parameterTypes.size == 1 && it.parameterTypes[0] == posType
            }?.let { m ->
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        Analysis.onPosition(param.args.getOrNull(0))
                    }
                })
            }
        }
        val oldBoard = classLoader.loadClass("com.chess.chessboard.view.ChessBoardView")
        oldBoard.declaredMethods.filter {
            it.name == "setPosition" && it.returnType == Void.TYPE && it.parameterTypes.size == 1
        }.forEach { m ->
            XposedBridge.hookMethod(m, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    Analysis.onBoardState(param.args.getOrNull(0))
                }
            })
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: Stockfish hook skipped" } }
}

val ChessComArrows = patch(
    name = "Arrows in games",
    description = "Adds board arrow drawing and square marking controls in games.",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.ARROWS)
    Features.markPatched(Features.ARROWS_REVIEWS)
    ensureBoardCoreHooks()
}

val ChessComCoordinates = patch(
    name = "All-square coordinates",
    description = "Shows subtle a1-h8 coordinates on every square of the board.",
    use = false,
) {
    ensureChessInit()
    Features.markPatched(Features.COORDINATES)
    ensureBoardCoreHooks()
}

private val LichessPuzzlesBigButtonClickMethod = findMethodDirect {
    val cls = findClass {
        matcher {
            className = "com.chess.palette.components.menu.PathRootMenuKt\$PathRootMenu\$4\$6\$4\$primaryCtaButton\$1\$1\$1"
        }
    }.firstOrNull()
    cls?.findMethod {
        matcher {
            name = "invoke"
            paramCount = 0
        }
    }?.firstOrNull()!!
}

private val LichessPuzzlesTabListenerSolveMethod = findMethodDirect {
    val clickMethodName = LichessPuzzlesBigButtonClickMethod(this).invokes.firstOrNull {
        it.className == "com.chess.palette.components.menu.a"
    }?.methodName ?: error("solveMethod not found")
    val candidates = findClass {
        matcher {
            className("com.chess.features.puzzles.home.")
        }
    }.mapNotNull { cls ->
        if (cls.interfaces.isEmpty()) null
        else cls.findMethod {
            matcher {
                name = clickMethodName
                paramCount = 0
                returnType = "void"
            }
        }.firstOrNull()
    }
    candidates.firstOrNull { it.className.contains("HomePuzzlesMenuScreenKt\$") }
        ?: candidates.single()
}

private val LichessPuzzlesPathRootMenuStateCtor = findMethodDirect {
    val tabCls = findClass {
        matcher {
            className = "com.chess.features.puzzles.home.ui.HomePuzzlePathRootContentKt"
        }
    }.first()
    val stateInit = tabCls.methods.flatMap { it.invokes }.first { inv ->
        inv.isConstructor &&
            inv.paramCount >= 7 &&
            inv.paramTypeNames.getOrNull(1) == "int" &&
            inv.paramTypeNames.getOrNull(3) == "java.util.List" &&
            inv.paramTypeNames.getOrNull(5) == "com.chess.palette.core.style.ButtonSize"
    }
    stateInit
}

private val LichessPuzzlesRepoScoreMethod = findMethodDirect {
    val sourceType = "com.chess.features.puzzles.db.model.ProblemSource"
    val tacticsType = "com.chess.net.model.TacticsProblem"
    val repoCls = findClass {
        matcher {
            className = "com.chess.internal.puzzles.RatedPuzzleRepositoryImpl"
        }
    }.firstOrNull() ?: findClass {
        matcher {
            className("com.chess.internal.puzzles.")
        }
    }.first { cls ->
        cls.methods.any { m ->
            m.invokes.any { inv ->
                inv.paramTypeNames == listOf(tacticsType, sourceType, "long")
            }
        }
    }
    repoCls.methods.first { m ->
        m.paramCount == 4 &&
            m.paramTypeNames[0] == "java.util.List" &&
            m.paramTypeNames[1].startsWith("com.chess.features.puzzles.db.model.") &&
            m.paramTypeNames[2] == "boolean"
    }
}

private val LichessPuzzlesRepoRefillMethod = findMethodDirect {
    val score = LichessPuzzlesRepoScoreMethod(this)
    val repoCls = score.declaredClass!!
    val tacticsType = "com.chess.net.model.TacticsProblem"
    val sourceType = "com.chess.features.puzzles.db.model.ProblemSource"
    repoCls.methods.first { m ->
        m.paramCount == 1 && m.returnTypeName == "java.lang.Object" &&
            m.invokes.any { it.paramTypeNames == listOf(tacticsType, sourceType, "long") }
    }
}

private val LichessPuzzlesViewModelNextMethod = findMethodDirect {
    val vmCls = findClass {
        matcher {
            className = "com.chess.features.puzzles.rated.RatedPuzzlesGameViewModel"
        }
    }.first()
    vmCls.methods.first { m ->
        m.paramCount in 1..2 &&
            m.paramTypeNames[0] == "long" &&
            m.returnTypeName == "void" &&
            m.invokes.any { it.className.contains("onNextClicked\$2") }
    }
}

val ChessComLichessPuzzles = patch(
    name = "Lichess Puzzles",
    description = "Adds unlimited offline Lichess puzzles to the Puzzles tab (download puzzle packs in NexFusion Patches -> Lichess Puzzles).",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.LICHESS_PUZZLES)

    // 1. Puzzles tab big button & listener
    runCatching {
        val solveDex = LichessPuzzlesTabListenerSolveMethod
        val solveMethod = ::LichessPuzzlesTabListenerSolveMethod.method
        LichessPuzzles.setStub("solveMethod", solveMethod.name)

        // Resolve routerClass and directionsType from solveMethod's DexKit invokes
        val dirCtor = solveMethod.declaringClass // placeholder; find via classLoader
        val listenerCls = solveMethod.declaringClass
        listenerCls.declaredConstructors.forEach { ctor ->
            XposedBridge.hookMethod(ctor, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    LichessPuzzles.onListener(param.thisObject)
                }
            })
        }

        // Resolve routerClass and directionsType dynamically from the listener's fields / PathPuzzlesMode
        val modeCls = classLoader.loadClass("com.chess.navigationinterface.PathPuzzlesMode")
        val navDirsCls = classLoader.loadClass("com.chess.navigationinterface.NavigationDirections")
        val guestModeName = modeCls.enumConstants?.firstOrNull { (it as? Enum<*>)?.name == "GUEST" }
            ?.let { (it as Enum<*>).name } ?: "GUEST"
        val directionsSub = navDirsCls.declaredClasses.firstOrNull { sub ->
            sub.declaredConstructors.any { c ->
                val p = c.parameterTypes
                (p.size == 1 && p[0] == modeCls) || (p.size == 2 && p[0] == modeCls && p[1] == Int::class.javaPrimitiveType)
            }
        }
        val directionsDesc = directionsSub?.let { "L${it.name.replace('.', '/')};" } ?: ""
        listenerCls.declaredFields.forEach { f ->
            f.type.interfaces.firstOrNull { iface ->
                iface.declaredMethods.any { m ->
                    m.parameterTypes.size == 2 &&
                        m.parameterTypes[0].name == "androidx.fragment.app.FragmentActivity" &&
                        m.parameterTypes[1] == navDirsCls
                }
            }?.let { LichessPuzzles.setStub("routerClass", it.name) }
        }

        XposedBridge.hookMethod(solveMethod, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                if (directionsDesc.isNotEmpty() &&
                    LichessPuzzles.interceptBigButton(param.thisObject, directionsDesc, guestModeName)
                ) {
                    param.result = null
                }
            }
        })
    }.onFailure { PatcherLog.info(it) { "Chess.com: LichessPuzzles listener hook skipped" } }

    // 2. Puzzles tab menu (PathRootMenuState constructor)
    runCatching {
        val stateCtor = ::LichessPuzzlesPathRootMenuStateCtor.constructor
        XposedBridge.hookMethod(stateCtor, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val text = param.args.getOrNull(1) as? Int ?: return
                val secondary = param.args.getOrNull(2)
                @Suppress("UNCHECKED_CAST")
                val buttons = param.args.getOrNull(3) as? List<Any> ?: return
                param.args[3] = LichessPuzzles.buttons(text, secondary, buttons)
                param.args[2] = LichessPuzzles.secondary(text, secondary, buttons)
                param.args[1] = LichessPuzzles.bigButtonText(text)
            }
        })
    }.onFailure { PatcherLog.info(it) { "Chess.com: LichessPuzzles PathRootMenuState hook skipped" } }

    // 3. RatedPuzzleRepositoryImpl: score, refill, guest seeding, stubs
    runCatching {
        val scoreMethod = ::LichessPuzzlesRepoScoreMethod.method
        val refillMethod = ::LichessPuzzlesRepoRefillMethod.method
        val repoCls = scoreMethod.declaringClass
        val solutionCls = scoreMethod.parameterTypes[1]
        val scoreReturnCls = scoreMethod.returnType

        // Populate resultClass / scoreClass / problemIdGetter stubs
        val idGetter = solutionCls.declaredMethods.firstOrNull {
            it.parameterTypes.isEmpty() && it.returnType == Long::class.javaPrimitiveType
        }?.name ?: solutionCls.declaredFields.firstOrNull {
            it.type == Long::class.javaPrimitiveType
        }?.name
        if (idGetter != null) LichessPuzzles.setStub("problemIdGetter", idGetter)
        LichessPuzzles.setStub("resultClass", scoreReturnCls.name)

        // Hook score(List, Solution, boolean, Continuation)
        XposedBridge.hookMethod(scoreMethod, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val res = LichessPuzzles.solved(param.thisObject, param.args.getOrNull(1))
                if (res != null) {
                    param.result = res
                }
            }
        })

        // Hook refill(Continuation) for guest seeding + skipping server refill during session
        XposedBridge.hookMethod(refillMethod, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                LichessPuzzles.onGuestPuzzles(param.thisObject)
                if (LichessPuzzles.session()) {
                    param.result = kotlin.Unit
                }
            }
        })

        // Seed from RatedPuzzlesGameViewModel.<init> if modern guest flow exists
        val vmCls = classLoader.loadClass("com.chess.features.puzzles.rated.RatedPuzzlesGameViewModel")
        vmCls.declaredConstructors.forEach { ctor ->
            XposedBridge.hookMethod(ctor, object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    LichessPuzzles.onGuestPuzzlesFrom(param.thisObject)
                }
            })
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: LichessPuzzles repository hook skipped" } }

    // 4. Next puzzle button in RatedPuzzlesGameViewModel
    runCatching {
        ::LichessPuzzlesViewModelNextMethod.hookMethod {
            before { param ->
                if (LichessPuzzles.onNext()) {
                    param.result = null
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: LichessPuzzles onNext hook skipped" } }

    // 5. Intercept PuzzlesLimitDialog so users never get trapped on the "Go Diamond" paywall
    runCatching {
        val limitDlgCls = classLoader.loadClass("com.chess.features.puzzles.limit.PuzzlesLimitDialog")
        XposedHelpers.findAndHookMethod(
            limitDlgCls,
            "onCreateView",
            android.view.LayoutInflater::class.java,
            ViewGroup::class.java,
            Bundle::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val dlg = param.thisObject ?: return
                    val ctx = runCatching {
                        dlg.javaClass.getMethod("getContext").invoke(dlg) as? android.content.Context
                    }.getOrNull()
                    if (ctx != null) {
                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                            runCatching {
                                android.widget.Toast.makeText(
                                    ctx,
                                    "Chess.com daily limit reached — tap \"Puzzles from Lichess\" for unlimited puzzles",
                                    android.widget.Toast.LENGTH_LONG,
                                ).show()
                            }
                            runCatching {
                                dlg.javaClass.getMethod("dismissAllowingStateLoss").invoke(dlg)
                            }.onFailure {
                                runCatching { dlg.javaClass.getMethod("dismiss").invoke(dlg) }
                            }
                        }
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "Chess.com: PuzzlesLimitDialog hook skipped" } }
}

val ChessComPatches = arrayOf(
    ChessComNoAds,
    ChessComDisableFlagSecure,
    ChessComPremiumUnlock,
    ChessComThemeUnlock,
    ChessComBotUnlock,
    ChessComUnlimitedCoach,
    ChessComGameReview,
    ChessComStockfish,
    ChessComArrows,
    ChessComCoordinates,
    ChessComLichessPuzzles,
)
