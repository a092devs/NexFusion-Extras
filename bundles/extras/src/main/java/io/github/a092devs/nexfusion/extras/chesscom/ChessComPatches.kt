// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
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
import io.github.a092devs.nexfusion.extras.chesscom.runtime.gamereview.ReviewChooser
import io.github.a092devs.nexfusion.extras.chesscom.runtime.premium.PremiumUnlock
import io.github.a092devs.nexfusion.extras.chesscom.runtime.stockfish.Analysis
import io.github.a092devs.nexfusion.extras.chesscom.runtime.theme.ThemeUnlock
import io.github.a092devs.nexfusion.extras.common.installScreenshotBypass
import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.findClassDirect
import io.github.a092devs.nexfusion.morphe.string
import io.github.a092devs.nexfusion.patch

private var chessInitialized = false
private var boardCoreHooked = false

private fun PatchExecutor.ensureChessInit() {
    if (chessInitialized) return
    chessInitialized = true
    runCatching {
        Utils.onApplicationCreate(appContext as? Application)
    }.onFailure { PatcherLog.info(it) { "Chess.com: Utils.onApplicationCreate skipped" } }

    runCatching {
        val mainAct = classLoader.loadClass("com.chess.main.MainActivity")
        XposedHelpers.findAndHookMethod(
            mainAct,
            "onCreate",
            Bundle::class.java,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    Utils.onApplicationCreate(activity.application)
                }
            }
        )
    }.onFailure { PatcherLog.info(it) { "Chess.com: MainActivity.onCreate hook skipped" } }
}

private object ThemeItemToStringFingerprint : Fingerprint(
    definingClass = "Lcom/chess/themes/",
    name = "toString",
    returnType = "Ljava/lang/String;",
    filters = listOf(string("ThemeItem(")),
)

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

private val ThemeItemClass = findClassDirect { ThemeItemToStringFingerprint().declaredClass!! }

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

            listOf(
                "com.chess.net.v1.users.SessionStore",
                "com.chess.net.v1.users.SessionStore\$DefaultImpls",
            ).forEach { clsName ->
                runCatching {
                    val cls = classLoader.loadClass(clsName)
                    cls.declaredMethods.forEach { m ->
                        if (m.returnType == statusCls && m.parameterTypes.size <= 1) {
                            XposedBridge.hookMethod(m, object : XC_MethodHook() {
                                override fun beforeHookedMethod(param: MethodHookParam) {
                                    if (PremiumUnlock.enabled()) {
                                        param.result = diamond
                                    }
                                }
                            })
                        }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: PremiumUnlock hook skipped" } }
}

val ChessComThemeUnlock = patch(
    name = "Unlock all themes",
    description = "Unlocks all board themes, piece sets, and sound sets in More -> Theme.",
    use = true,
) {
    ensureChessInit()
    Features.markPatched(Features.THEME_UNLOCK)

    runCatching {
        val cls = ::ThemeItemClass.clazz
        cls.declaredConstructors.singleOrNull {
            it.parameterTypes.size == 2 && it.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }?.let { ctor ->
            XposedBridge.hookMethod(ctor, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val unlocked = param.args.getOrNull(1) as? Boolean ?: return
                    param.args[1] = ThemeUnlock.unlocked(unlocked)
                }
            })
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: ThemeUnlock hook skipped" } }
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
        listOf("i", "k", "h").forEach { name ->
            personalityBot.declaredMethods.firstOrNull {
                it.name == name && it.parameterTypes.isEmpty() && it.returnType == Boolean::class.javaPrimitiveType
            }?.let { m ->
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (BotUnlock.enabled()) param.result = true
                    }
                })
            }
        }
        listOf("E", "B", "s").forEach { name ->
            personalityBot.declaredMethods.firstOrNull {
                it.name == name && it.parameterTypes.isEmpty() && it.returnType == Boolean::class.javaPrimitiveType
            }?.let { m ->
                XposedBridge.hookMethod(m, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        if (BotUnlock.enabled()) param.result = false
                    }
                })
            }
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
                    if (ReviewChooser.intercept(param.thisObject, p0, p1)) {
                        param.result = null
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Chess.com: GameReview navigation hook skipped" } }
}

val ChessComStockfish = patch(
    name = "Stockfish engine",
    description = "Shows best-move arrows and eval bar in analysis and finished games (uses Lichess Cloud Eval if native Stockfish is absent).",
    use = false,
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
)
