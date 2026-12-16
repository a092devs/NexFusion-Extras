package io.github.a092devs.nexfusion.extras.pulseapp

import android.app.Activity
import android.content.Intent
import android.view.View
import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Proxy
import java.util.Collections
import java.util.WeakHashMap

private val AD_FREE_PREF_NAMES = setOf(
    "hasBuyNoAds",
    "debugPayRemoveAd",
)

private val guideCompleteMethod = findMethodDirect {
    val configClass = findMethod {
        matcher {
            name = "<clinit>"
            usingStrings("hasBuyNoAds", "debugPayRemoveAd", "debugPremium")
        }
    }.single().declaredClass ?: error("PulseApp config class not found")

    configClass.methods.first {
        it.returnTypeName == "boolean" && it.paramCount == 0
    }
}

private val prefGetValueMethod = findMethodDirect {
    val configClass = findMethod {
        matcher {
            name = "<clinit>"
            usingStrings("hasBuyNoAds", "debugPayRemoveAd", "debugPremium")
        }
    }.single().declaredClass ?: error("PulseApp config class not found")

    val boolGetter = configClass.methods.first {
        it.returnTypeName == "boolean" && it.paramCount == 0
    }
    boolGetter.invokes.single {
        it.name == "getValue" &&
            it.paramCount == 2 &&
            it.paramTypeNames.getOrNull(1) == "kotlin.reflect.KProperty"
    }
}

private val adClickLimitMethods = findMethodListDirect {
    findMethod {
        matcher {
            returnType = "void"
            paramTypes("android.content.Context")
            usingStrings("load failed,click limit!")
        }
    }
}

val DisableAds = patch(
    name = "Disable Ads",
    description = "Disables AppLovin MAX, Google Mobile Ads, Bigo ads, and splash ad wait.",
) {
    runCatching {
        ::prefGetValueMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val prop = param.args.getOrNull(1) ?: return
                val name = runCatching {
                    prop.javaClass.getMethod("getName").invoke(prop) as? String
                }.getOrNull() ?: return
                if (name in AD_FREE_PREF_NAMES) {
                    param.result = java.lang.Boolean.TRUE
                }
            }
        })
    }.onFailure {
        PatcherLog.info(it) { "PulseApp: prefGetValueMethod skipped" }
    }
    runCatching {
        val splashClass = classLoader.loadClass("heartratemonitor.heartrate.pulse.pulseapp.ui.SplashActivity")
        val mainClass = classLoader.loadClass("heartratemonitor.heartrate.pulse.pulseapp.ui.MainActivity")
        XposedBridge.hookAllMethods(
            splashClass,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    if (activity.isFinishing || activity.isDestroyed) return
                    val guideComplete = runCatching {
                        val method = ::guideCompleteMethod.method
                        val cfgClass = method.declaringClass
                        val instance = cfgClass.declaredFields
                            .firstOrNull { it.type == cfgClass }
                            ?.apply { isAccessible = true }
                            ?.get(null) ?: return@runCatching false
                        method.invoke(instance) as? Boolean ?: false
                    }.getOrDefault(false)
                    if (!guideComplete) return
                    activity.startActivity(
                        Intent(activity, mainClass).apply {
                            putExtra("isFromSplash", true)
                        },
                    )
                    activity.finish()
                }
            },
        )
    }.onFailure {
        PatcherLog.info(it) { "PulseApp: SplashActivity skip hook skipped" }
    }
    runCatching {
        ::adClickLimitMethods.dexMethodList.forEach { method ->
            method.hookMethod(XC_MethodReplacement.DO_NOTHING)
        }
    }.onFailure {
        PatcherLog.info(it) { "PulseApp: adClickLimitMethods skipped" }
    }

    runCatching {
        val maxAdView = classLoader.loadClass("com.applovin.mediation.ads.MaxAdView")
        XposedBridge.hookAllMethods(maxAdView, "loadAd", XC_MethodReplacement.DO_NOTHING)
        XposedBridge.hookAllConstructors(
            maxAdView,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? View)?.visibility = View.GONE
                }
            },
        )
    }

    runCatching {
        val umpClass = classLoader.loadClass("com.google.android.ump.UserMessagingPlatform")
        val hookedConsentImpls = Collections.synchronizedSet(mutableSetOf<Class<*>>())
        XposedBridge.hookAllMethods(
            umpClass,
            "getConsentInformation",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val info = param.result ?: return
                    val implClass = info.javaClass
                    if (!hookedConsentImpls.add(implClass)) return
                    XposedBridge.hookAllMethods(
                        implClass,
                        "requestConsentInfoUpdate",
                        object : XC_MethodReplacement() {
                            override fun replaceHookedMethod(p: MethodHookParam): Any? {
                                val onSuccess = p.args.getOrNull(2)
                                if (onSuccess != null) {
                                    runCatching {
                                        onSuccess.javaClass.getMethod("onConsentInfoUpdateSuccess").invoke(onSuccess)
                                    }
                                }
                                return null
                            }
                        },
                    )
                }
            },
        )
    }

    val maxListeners = Collections.synchronizedMap(WeakHashMap<Any, Any>())
    val maxErrorIface = runCatching {
        classLoader.loadClass("com.applovin.mediation.MaxError")
    }.getOrNull()
    val maxErrorProxy = if (maxErrorIface != null) {
        runCatching {
            Proxy.newProxyInstance(
                classLoader,
                arrayOf(maxErrorIface),
            ) { _, method, _ ->
                when (method.name) {
                    "getCode", "getMediatedNetworkErrorCode" -> -1
                    "getMessage", "getMediatedNetworkErrorMessage", "getAdLoadFailureInfo" -> "Disabled"
                    "getRequestLatencyMillis" -> 0L
                    "toString" -> "MaxError(-1, Disabled)"
                    else -> null
                }
            }
        }.getOrNull()
    } else {
        null
    }

    listOf(
        "com.applovin.mediation.ads.MaxAppOpenAd",
        "com.applovin.mediation.ads.MaxInterstitialAd",
        "com.applovin.mediation.ads.MaxRewardedAd",
    ).forEach { className ->
        runCatching {
            val clazz = classLoader.loadClass(className)
            XposedBridge.hookAllMethods(
                clazz,
                "setListener",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        val listener = param.args.getOrNull(0) ?: return
                        maxListeners[param.thisObject] = listener
                    }
                },
            )
            XposedBridge.hookAllMethods(
                clazz,
                "loadAd",
                object : XC_MethodReplacement() {
                    override fun replaceHookedMethod(param: MethodHookParam): Any? {
                        val listener = maxListeners[param.thisObject]
                        if (listener != null && maxErrorProxy != null && maxErrorIface != null) {
                            runCatching {
                                val adUnitId = runCatching {
                                    clazz.getMethod("getAdUnitId").invoke(param.thisObject) as? String
                                }.getOrNull() ?: ""
                                listener.javaClass
                                    .getMethod("onAdLoadFailed", String::class.java, maxErrorIface)
                                    .invoke(listener, adUnitId, maxErrorProxy)
                            }
                        }
                        return null
                    }
                },
            )
            XposedBridge.hookAllMethods(clazz, "showAd", XC_MethodReplacement.DO_NOTHING)
        }
    }

    listOf(
        "com.google.android.gms.ads.BaseAdView" to listOf("loadAd"),
        "com.google.android.gms.ads.AdLoader" to listOf("loadAd", "loadAds"),
        "com.google.android.gms.ads.interstitial.InterstitialAd" to listOf("load"),
        "com.google.android.gms.ads.appopen.AppOpenAd" to listOf("load"),
        "com.google.android.gms.ads.rewarded.RewardedAd" to listOf("load"),
        "com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAd" to listOf("load"),
        "sg.bigo.ads.api.AdLoader" to listOf("loadAd"),
    ).forEach { (className, methods) ->
        runCatching {
            val clazz = classLoader.loadClass(className)
            methods.forEach { methodName ->
                XposedBridge.hookAllMethods(clazz, methodName, XC_MethodReplacement.DO_NOTHING)
            }
        }
    }
}

val PulseAppPatches: Array<Patch> = arrayOf(
    DisableAds,
)
