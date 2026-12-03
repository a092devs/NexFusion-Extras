package io.github.a092devs.nexfusion.extras.crunchyroll

import android.app.Activity
import android.view.Window
import android.view.WindowManager
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.patch
import java.util.concurrent.atomic.AtomicBoolean

val CrunchyrollHideCast = patch(
    name = "Hide Cast",
    description = "Hides Google Cast / Chromecast buttons, player overlays, and mini-controller UI.",
    use = false,
) {
    runCatching {
        PlayServicesStatusCheckerIsCastApiAvailableFingerprint.hookMethod {
            before { it.result = false }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: PlayServicesStatusCheckerIsCastApiAvailable hook failed" } }

    runCatching {
        CastDependenciesCtorGateFingerprint.hookMethod {
            after { param ->
                val obj = param.thisObject ?: return@after
                for (f in obj.javaClass.declaredFields) {
                    if (f.type == Boolean::class.javaPrimitiveType) {
                        f.isAccessible = true
                        runCatching { f.setBoolean(obj, false) }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: CastDependenciesCtorGate hook failed" } }
}

val CrunchyrollHideFeedPromos = patch(
    name = "Hide feed & show promos",
    description = "Hides promotional cards, vertical promo rows, floating action buttons, and show-page promo banners.",
    use = false,
) {
    runCatching {
        HomeFeedArcInjectFingerprint.hookMethod {
            before { param ->
                param.result = param.args.firstOrNull()
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: HomeFeedArcInject hook failed" } }

    runCatching {
        val suppressedPrefixes = listOf(
            "GamePromoCardFeedItem(",
            "MediaCardItem(",
            "GamesCollectionFeedItem(",
            "MangaCollectionFeedItem(",
        )
        ::HomeFeedItemVisibilityFilterFingerprint.hookMethod {
            before { param ->
                val item = param.args.firstOrNull() ?: return@before
                val s = item.toString()
                if (suppressedPrefixes.any { s.startsWith(it) }) {
                    param.result = false
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: HomeFeedItemVisibilityFilter hook failed" } }

    runCatching {
        GoPremiumButtonViewFingerprint.hookMethod {
            before { it.result = null }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: GoPremiumButtonView hook failed" } }

    runCatching {
        PromotionalFabRenderFingerprint.hookMethod {
            before { it.result = null }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: PromotionalFabRender hook failed" } }

    runCatching {
        SeriesPromoLoadFingerprint.hookMethod {
            before { param ->
                param.result = Unit
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: SeriesPromoLoad hook failed" } }
}

val CrunchyrollSuppressModals = patch(
    name = "Suppress modals & prompts",
    description = "Suppresses Braze in-app message overlays, Play in-app review prompts, Play in-app update prompts, and the startup notification permission prompt.",
    use = false,
) {
    runCatching {
        val discardOp = runCatching {
            val opClass = classLoader.loadClass("com.braze.ui.inappmessage.InAppMessageOperation")
            opClass.getField("DISCARD").get(null)
        }.getOrNull()
        if (discardOp != null) {
            BrazeBeforeInAppMessageDisplayedFingerprint.hookMethod {
                before { it.result = discardOp }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: Braze IAM discard hook failed" } }

    runCatching {
        InAppReviewBindToLifecycleFingerprint.hookMethod {
            before { it.result = null }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: InAppReview hook failed" } }

    runCatching {
        InAppUpdatesModuleInitFingerprint.hookMethod {
            after { param ->
                val obj = param.thisObject ?: return@after
                for (f in obj.javaClass.declaredFields) {
                    if (f.type == Boolean::class.javaPrimitiveType) {
                        f.isAccessible = true
                        runCatching { f.setBoolean(obj, false) }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: InAppUpdatesModuleInit hook failed" } }

    runCatching {
        XposedBridge.hookAllMethods(Activity::class.java, "requestPermissions", object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val perms = param.args.getOrNull(0) as? Array<*> ?: return
                if (perms.size == 1 && perms[0] == "android.permission.POST_NOTIFICATIONS") {
                    param.result = null
                }
            }
        })
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: Notification prompt suppression failed" } }
}

val CrunchyrollAllowScreenshots = patch(
    name = "Allow screenshots",
    description = "Removes FLAG_SECURE from membership card and Compose dialogs to permit screenshots and disables Android 14+ screen capture detection in the Arc reader.",
    use = false,
) {
    runCatching {
        XposedBridge.hookMethod(
            Window::class.java.getDeclaredMethod("setFlags", Int::class.javaPrimitiveType, Int::class.javaPrimitiveType),
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val flags = param.args.getOrNull(0) as? Int ?: return
                    val mask = param.args.getOrNull(1) as? Int ?: return
                    if ((flags and WindowManager.LayoutParams.FLAG_SECURE) != 0) {
                        param.args[0] = flags and WindowManager.LayoutParams.FLAG_SECURE.inv()
                    }
                    if ((mask and WindowManager.LayoutParams.FLAG_SECURE) != 0 && (flags and WindowManager.LayoutParams.FLAG_SECURE) != 0) {
                        param.args[1] = mask and WindowManager.LayoutParams.FLAG_SECURE.inv()
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: Window.setFlags FLAG_SECURE hook failed" } }

    runCatching {
        if (android.os.Build.VERSION.SDK_INT >= 34) {
            XposedBridge.hookAllMethods(Activity::class.java, "registerScreenCaptureCallback", XC_MethodReplacement.DO_NOTHING)
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: registerScreenCaptureCallback hook failed" } }
}

val CrunchyrollSkipAnimatedSplash = patch(
    name = "Skip animated splash",
    description = "Skips the animated startup splash video and its audio focus request, and skips cold-start checkout WebView preloading.",
    use = false,
) {
    runCatching {
        val hooked = AtomicBoolean(false)
        AnimatedSplashViewModelConstructorFingerprint.hookMethod {
            before { param ->
                if (!hooked.compareAndSet(false, true)) return@before
                val provider = param.args.getOrNull(2) ?: return@before
                for (m in provider.javaClass.declaredMethods) {
                    if (m.returnType == Boolean::class.javaPrimitiveType && m.parameterCount == 0) {
                        runCatching {
                            XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(true))
                        }
                    }
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: SkipAnimatedSplash hook failed" } }

    runCatching {
        RazorPayPreloadFingerprint.hookMethod {
            before { it.result = null }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: RazorPayPreload hook failed" } }
}
