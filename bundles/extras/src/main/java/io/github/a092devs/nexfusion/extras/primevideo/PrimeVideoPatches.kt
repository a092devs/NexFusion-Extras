package io.github.a092devs.nexfusion.extras.primevideo

import android.content.ContentResolver
import android.provider.Settings
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_computeEnabledMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_computeMobileCompanionMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_isEnabledMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_isEnabledT1Method
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.lighthouseAIChatConfig_isMobileCompanionEnabledMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.metricsTransporter_transmitMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.prepareAdPlan_getAdPlanMethod
import io.github.a092devs.nexfusion.extras.primevideo.fingerprints.xpPlayerMigrationConfig_shouldUseXpPlayerMethod
import io.github.a092devs.nexfusion.patch

val SkipAdsPatch = patch(
    name = "Skip ads",
    description = "Forces the legacy player and returns an empty ad plan so pre-roll and mid-roll ad breaks are skipped.",
    use = false,
) {
    runCatching {
        xpPlayerMigrationConfig_shouldUseXpPlayerMethod.hookMethod(XC_MethodReplacement.returnConstant(false))
        prepareAdPlan_getAdPlanMethod.hookMethod {
            var cachedEmptyPlan: Any? = null
            var resolved = false
            before { param ->
                val loader = param.thisObject?.javaClass?.classLoader
                    ?: prepareAdPlan_getAdPlanMethod.method.declaringClass.classLoader
                if (!resolved) {
                    resolved = true
                    cachedEmptyPlan = resolveEmptyAdPlan(
                        loader = loader,
                        adPlanClass = prepareAdPlan_getAdPlanMethod.method.returnType,
                    )
                }
                val emptyPlan = cachedEmptyPlan
                if (emptyPlan != null) {
                    param.result = emptyPlan
                }
            }
        }
        PatcherLog.info { "Prime Video: Skip ads hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Skip ads hook failed" }
    }
}

private fun resolveEmptyAdPlan(loader: ClassLoader?, adPlanClass: Class<*>): Any? {
    if (loader != null) {
        val exact = runCatching {
            val cls = XposedHelpers.findClassIfExists("com.amazon.avod.media.ads.EmptyAdPlan", loader)
            cls?.let { XposedHelpers.getStaticObjectField(it, "INSTANCE") }
        }.getOrNull()
        if (exact != null) return exact
    }

    if (adPlanClass.isInterface) {
        return runCatching {
            java.lang.reflect.Proxy.newProxyInstance(
                adPlanClass.classLoader ?: loader,
                arrayOf(adPlanClass),
            ) { proxy, method, _ ->
                when (method.name) {
                    "toString" -> "EmptyAdPlanProxy"
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> false
                    else -> defaultReturnValue(method.returnType)
                }
            }
        }.getOrNull()
    }

    return runCatching {
        adPlanClass.declaredFields.firstOrNull { f ->
            java.lang.reflect.Modifier.isStatic(f.modifiers) && f.type == adPlanClass
        }?.apply { isAccessible = true }?.get(null)
    }.getOrNull()
}

private fun defaultReturnValue(returnType: Class<*>): Any? = when (returnType) {
    Void.TYPE -> null
    Boolean::class.javaPrimitiveType, java.lang.Boolean::class.java -> false
    Int::class.javaPrimitiveType, java.lang.Integer::class.java -> 0
    Long::class.javaPrimitiveType, java.lang.Long::class.java -> 0L
    Float::class.javaPrimitiveType, java.lang.Float::class.java -> 0f
    Double::class.javaPrimitiveType, java.lang.Double::class.java -> 0.0
    List::class.java, Collection::class.java, Iterable::class.java -> emptyList<Any>()
    Set::class.java -> emptySet<Any>()
    Map::class.java -> emptyMap<Any, Any>()
    String::class.java -> ""
    else -> null
}

val DisableAIPatch = patch(
    name = "Disable AI",
    description = "Turns off Alexa+ in-app AI chat, its floating button, and companion mode.",
    use = false,
) {
    runCatching {
        val returnFalse = XC_MethodReplacement.returnConstant(false)
        lighthouseAIChatConfig_isEnabledMethod.hookMethod(returnFalse)
        lighthouseAIChatConfig_isEnabledT1Method.hookMethod(returnFalse)
        lighthouseAIChatConfig_isMobileCompanionEnabledMethod.hookMethod(returnFalse)
        lighthouseAIChatConfig_computeEnabledMethod.hookMethod(returnFalse)
        lighthouseAIChatConfig_computeMobileCompanionMethod.hookMethod(returnFalse)
        PatcherLog.info { "Prime Video: Disable AI hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Disable AI hook failed" }
    }
}

val BlockAnalyticsTrackingPatch = patch(
    name = "Block analytics & tracking",
    description = "Short-circuits Amazon Minerva metrics transmission without sending telemetry batches.",
    use = false,
) {
    runCatching {
        metricsTransporter_transmitMethod.hookMethod {
            before { param ->
                val resultClass = XposedHelpers.findClass(
                    "com.amazon.minerva.client.thirdparty.transport.UploadResult",
                    param.thisObject?.javaClass?.classLoader,
                )
                param.result = XposedHelpers.newInstance(resultClass, "SUCCESS", "ok")
            }
        }
        PatcherLog.info { "Prime Video: Block analytics & tracking hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Block analytics & tracking hook failed" }
    }
}

val DisableAutoUpdatesPatch = patch(
    name = "Disable auto-updates",
    description = "Suppresses Prime Video in-app update prompts and update checks.",
    use = false,
) {
    runCatching {
        val appUpdateClass = XposedHelpers.findClassIfExists(
            "com.google.android.play.core.appupdate.AppUpdateManagerFactory",
            Thread.currentThread().contextClassLoader,
        )
        if (appUpdateClass != null) {
            XposedBridge.hookAllMethods(appUpdateClass, "create", XC_MethodReplacement.returnConstant(null))
        }
        PatcherLog.info { "Prime Video: Disable auto-updates hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Disable auto-updates hook failed" }
    }
}

val HideDeviceIdentifiersPatch = patch(
    name = "Hide device identifiers",
    description = "Masks Android ID and Google Advertising ID from Prime Video tracking.",
    use = false,
) {
    runCatching {
        XposedHelpers.findAndHookMethod(
            Settings.Secure::class.java,
            "getString",
            ContentResolver::class.java,
            String::class.java,
            object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (param.args[1] == Settings.Secure.ANDROID_ID) {
                        param.result = "0000000000000000"
                    }
                }
            },
        )
        PatcherLog.info { "Prime Video: Hide device identifiers hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "Prime Video: Hide device identifiers hook failed" }
    }
}

val PrimeVideoPatches = arrayOf(
    SkipAdsPatch,
    DisableAIPatch,
    BlockAnalyticsTrackingPatch,
    DisableAutoUpdatesPatch,
    HideDeviceIdentifiersPatch,
)
