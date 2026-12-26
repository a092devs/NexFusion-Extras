// Ported from awesome-vaibhav-07/Crunchyroll-Evolved (GPL-3.0).
// https://github.com/awesome-vaibhav-07/Crunchyroll-Evolved
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.crunchyroll

import android.app.Activity
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.extras.common.installScreenshotBypass
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.patch
import java.util.concurrent.atomic.AtomicBoolean

val CrunchyrollHideCast = crunchyrollFeature(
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

val CrunchyrollHideFeedPromos = crunchyrollFeature(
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
            "PromoBanner",
            "BannerCarousel",
        )
        ::HomeFeedItemVisibilityFilterFingerprint.hookMethod {
            before { param ->
                val item = param.args.firstOrNull() ?: return@before
                val s = item.toString()
                if (suppressedPrefixes.any { s.startsWith(it, ignoreCase = true) } ||
                    s.contains("Trending Anime", ignoreCase = true) ||
                    s.contains("Most Popular", ignoreCase = true)
                ) {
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

val CrunchyrollSuppressModals = crunchyrollFeature(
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

val CrunchyrollAllowScreenshots = crunchyrollFeature(
    name = "Allow screenshots",
    description = "Removes FLAG_SECURE, SurfaceView/SurfaceControl secure flags, and Android 14+ screen capture detection so screenshots work in player, membership card, and reader.",
    use = false,
) {
    installScreenshotBypass(tag = "Crunchyroll", classLoader = classLoader, downgradeMediaDrmToL3 = true)
}

val CrunchyrollSkipAnimatedSplash = crunchyrollFeature(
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

    runCatching {
        val splashCls = listOf(
            "com.ellation.crunchyroll.startup.presentation.AnimatedSplashActivity",
            "com.ellation.crunchyroll.presentation.startup.AnimatedSplashActivity",
        ).firstNotNullOfOrNull { runCatching { classLoader.loadClass(it) }.getOrNull() }
        if (splashCls != null) {
            XposedBridge.hookAllMethods(
                splashCls,
                "onCreate",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        (param.thisObject as? Activity)?.finish()
                    }
                },
            )
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: AnimatedSplashActivity skip skipped" } }
}
