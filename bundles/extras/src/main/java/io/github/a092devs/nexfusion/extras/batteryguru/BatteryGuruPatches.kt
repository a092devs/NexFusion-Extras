package io.github.a092devs.nexfusion.extras.batteryguru

import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.morphe.findMethodDirect
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Modifier

private val subscriptionPlanToStringMethod = findMethodDirect {
    findMethod {
        matcher {
            name = "toString"
            returnType = "java.lang.String"
            usingStrings("SubscriptionPlan(productId=", ", isOneDay=", ", isFortyEightHour=", ", isPurchased=")
        }
    }.single()
}

private val subscriptionsSetterMethod = findMethodDirect {
    val subsClass = findMethod {
        matcher {
            name = "<init>"
            usingStrings("one_month_subscription", "one_year_subscription", "one_week_subscription")
        }
    }.single().declaredClass ?: error("Subscriptions class not found")

    subsClass.methods.single {
        it.returnTypeName == "void" && it.paramCount == 1 && it.paramTypeNames.singleOrNull() == "java.lang.Boolean"
    }
}

private val gmsAvailabilityMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "int"
            paramTypes("android.content.Context", "int")
            usingStrings("GooglePlayServicesUtil", "com.google.android.gms.version")
        }
    }.single()
}

private val umpConsentCheckMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "boolean"
            paramTypes("java.lang.String", "org.json.JSONObject")
            usingStrings("UserMessagingPlatform", "written_values")
        }
    }.single()
}

private val umpConsentProcessMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            paramTypes("java.util.Queue", "int", "int", "java.lang.String")
            usingStrings("UserMessagingPlatform", "com.google.android.gms.ads.APPLICATION_ID", "UMP_eids")
        }
    }.single()
}

private val updatePromptMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "java.lang.Object"
            usingStrings(
                "https://paget96projects.com/api/static/uploads/battery_guru/battery-guru.apk",
                "snackbar_dismiss_time",
            )
        }
    }.single()
}

private val updateCheckMethod = findMethodDirect {
    findMethod {
        matcher {
            name = "invokeSuspend"
            returnType = "java.lang.Object"
            usingStrings("https://paget96projects.com/api/apps/last_battery_guru_version")
        }
    }.single()
}

private val analyticsDeepLinkMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            usingStrings("google_analytics_deferred_deep_link_enabled", "previous_os_version")
        }
    }.single()
}

private val analyticsAppIdMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            usingStrings("runtime_google_app_id", "com.google.android.gms.measurement.prefs")
        }
    }.single()
}

private val analyticsAdIdMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            usingStrings("google_analytics_adid_collection_enabled", "ADID collection is disabled from Manifest. Skipping")
        }
    }.single()
}

private val analyticsDeactivatedMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "boolean"
            usingStrings("firebase_analytics_collection_deactivated")
        }
    }.single()
}

private val analyticsScreenReportingMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "boolean"
            usingStrings("google_analytics_automatic_screen_reporting_enabled")
        }
    }.single()
}

private val crashlyticsCollectionMethod = findMethodDirect {
    findMethod {
        matcher {
            paramTypes("boolean")
            usingStrings("firebase_crashlytics_collection_enabled")
        }
    }.single { Modifier.isStatic(it.modifiers) }
}

private val crashlyticsArbiterMethod = findMethodDirect {
    val arbiterClass = findMethod {
        matcher {
            returnType = "void"
            paramTypes("boolean")
            usingStrings("firebase_crashlytics_collection_enabled manifest flag", "Crashlytics automatic data collection ")
        }
    }.single().declaredClass ?: error("Crashlytics arbiter class not found")

    arbiterClass.methods.single {
        it.returnTypeName == "boolean" && it.paramCount == 0
    }
}

private val crashGuardStartMethod = findMethodDirect {
    findMethod {
        matcher {
            returnType = "void"
            usingStrings("CrashGuard ")
            addInvoke {
                declaredClass = "crashguard.android.library.CrashGuard"
                name = "start"
            }
        }
    }.single { Modifier.isStatic(it.modifiers) }
}

val UnlockPremium = patch(
    name = "Unlock Premium",
    description = "Changes local subscription plan flags and subscription state.",
) {
    runCatching {
        val planClass = ::subscriptionPlanToStringMethod.method.declaringClass
        val ctor = planClass.declaredConstructors.single {
            val params = it.parameterTypes
            params.size == 8 &&
                params[0] == String::class.java &&
                params[1] == Int::class.javaPrimitiveType &&
                params[2] == Integer::class.java &&
                params[3] == Float::class.javaPrimitiveType &&
                params[5] == Boolean::class.javaPrimitiveType &&
                params[6] == Boolean::class.javaPrimitiveType &&
                params[7] == Boolean::class.javaPrimitiveType
        }
        ctor.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.args[5] = true
                param.args[6] = true
                param.args[7] = true
            }
        })
    }.onFailure {
        PatcherLog.error(it) { "BatteryGuru: SubscriptionPlan hook failed" }
    }

    runCatching {
        ::subscriptionsSetterMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.args[0] = java.lang.Boolean.TRUE
            }
        })
    }.onFailure {
        PatcherLog.error(it) { "BatteryGuru: Subscriptions setter hook failed" }
    }
}

val DisableAds = patch(
    name = "Disable Ads",
    description = "Disables RTB ad loading entry points and Google Play services availability check.",
) {
    runCatching {
        val rtbClass = classLoader.loadClass("com.google.android.gms.ads.mediation.rtb.RtbAdapter")
        val names = setOf(
            "loadRtbBannerAd",
            "loadRtbInterstitialAd",
            "loadRtbNativeAd",
            "loadRtbRewardedAd",
            "loadRtbRewardedInterstitialAd",
        )
        rtbClass.declaredMethods
            .filter { it.name in names && it.returnType == Void.TYPE }
            .forEach { it.hookMethod(XC_MethodReplacement.DO_NOTHING) }
    }.onFailure {
        PatcherLog.info(it) { "BatteryGuru: RtbAdapter hook skipped" }
    }

    runCatching {
        ::gmsAvailabilityMethod.hookMethod(XC_MethodReplacement.returnConstant(0))
    }.onFailure {
        PatcherLog.info(it) { "BatteryGuru: gmsAvailabilityMethod skipped" }
    }

    listOf(
        "com.google.android.gms.ads.BaseAdView" to listOf("loadAd"),
        "com.google.android.gms.ads.AdLoader" to listOf("loadAd", "loadAds"),
        "com.google.android.gms.ads.interstitial.InterstitialAd" to listOf("load"),
        "com.google.android.gms.ads.appopen.AppOpenAd" to listOf("load"),
        "com.google.android.gms.ads.rewarded.RewardedAd" to listOf("load"),
        "com.google.android.gms.ads.rewardedinterstitial.RewardedInterstitialAd" to listOf("load"),
        "com.google.android.gms.ads.MobileAds" to listOf("initialize"),
    ).forEach { (className, methods) ->
        runCatching {
            val clazz = classLoader.loadClass(className)
            methods.forEach { methodName ->
                XposedBridge.hookAllMethods(clazz, methodName, XC_MethodReplacement.DO_NOTHING)
            }
        }
    }
}

val DisableAdConsent = patch(
    name = "Disable Ad Consent",
    description = "Disables the UMP advertising consent processing entry points.",
) {
    dependsOn(DisableAds)

    runCatching {
        ::umpConsentCheckMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
    }.onFailure {
        PatcherLog.info(it) { "BatteryGuru: umpConsentCheckMethod skipped" }
    }

    runCatching {
        ::umpConsentProcessMethod.hookMethod(XC_MethodReplacement.DO_NOTHING)
    }.onFailure {
        PatcherLog.info(it) { "BatteryGuru: umpConsentProcessMethod skipped" }
    }
}

val DisableUpdateCheck = patch(
    name = "Disable Update Check",
    description = "Disables the in-app update check and download prompt.",
) {
    val kotlinUnit = runCatching {
        classLoader.loadClass("kotlin.Unit").getField("INSTANCE").get(null)
    }.getOrNull() ?: Unit

    runCatching {
        ::updatePromptMethod.hookMethod(XC_MethodReplacement.returnConstant(kotlinUnit))
    }.onFailure {
        PatcherLog.info(it) { "BatteryGuru: updatePromptMethod skipped" }
    }

    runCatching {
        ::updateCheckMethod.hookMethod(XC_MethodReplacement.returnConstant(kotlinUnit))
    }.onFailure {
        PatcherLog.info(it) { "BatteryGuru: updateCheckMethod skipped" }
    }
}

val DisableAnalytics = patch(
    name = "Disable Analytics",
    description = "Disables Firebase Analytics collection and reporting.",
) {
    runCatching { ::analyticsDeepLinkMethod.hookMethod(XC_MethodReplacement.DO_NOTHING) }
    runCatching { ::analyticsAppIdMethod.hookMethod(XC_MethodReplacement.DO_NOTHING) }
    runCatching { ::analyticsAdIdMethod.hookMethod(XC_MethodReplacement.DO_NOTHING) }
    runCatching { ::analyticsDeactivatedMethod.hookMethod(XC_MethodReplacement.returnConstant(true)) }
    runCatching { ::analyticsScreenReportingMethod.hookMethod(XC_MethodReplacement.returnConstant(false)) }
}

val DisableCrashReporting = patch(
    name = "Disable Crash Reporting",
    description = "Disables Firebase Crashlytics automatic collection and exception reporting.",
) {
    runCatching {
        ::crashlyticsCollectionMethod.hookMethod(object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                param.args[0] = false
            }
        })
    }
    runCatching {
        ::crashlyticsArbiterMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
    }
    runCatching {
        val crashlytics = classLoader.loadClass("com.google.firebase.crashlytics.FirebaseCrashlytics")
        XposedBridge.hookAllMethods(crashlytics, "recordException", XC_MethodReplacement.DO_NOTHING)
    }
}

val DisableCrashGuard = patch(
    name = "Disable CrashGuard",
    description = "Disables CrashGuard native crash library initialization.",
) {
    runCatching {
        val cgClass = classLoader.loadClass("crashguard.android.library.CrashGuard")
        XposedBridge.hookAllMethods(cgClass, "initialize", XC_MethodReplacement.returnConstant(null))
        XposedBridge.hookAllMethods(cgClass, "start", XC_MethodReplacement.DO_NOTHING)
    }
    runCatching {
        ::crashGuardStartMethod.hookMethod(XC_MethodReplacement.DO_NOTHING)
    }
}

val BatteryGuruPatches: Array<Patch> = arrayOf(
    UnlockPremium,
    DisableAds,
    DisableAdConsent,
    DisableUpdateCheck,
    DisableAnalytics,
    DisableCrashReporting,
    DisableCrashGuard,
)
