package io.github.a092devs.nexfusion.extras.protonvpn

import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.Opcode
import io.github.a092devs.nexfusion.morphe.StringComparisonType
import io.github.a092devs.nexfusion.morphe.fieldAccess
import io.github.a092devs.nexfusion.morphe.literal
import io.github.a092devs.nexfusion.morphe.string
import io.github.a092devs.nexfusion.patch

// Ported from hxreborn/morphe-patches (GPL-3.0).

private object VpnTelemetryEventFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    strings = listOf("event added, total: "),
)

private object CoreTelemetryEnqueueFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    strings = listOf("core.telemetry.enqueue"),
)

private object ObservabilityUploadFingerprint : Fingerprint(
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/util/List;", "L"),
    filters = listOf(
        fieldAccess(
            definingClass = "Lme/proton/core/observability/data/api/request/MetricEvent;",
            opcode = Opcode.SGET_OBJECT,
        ),
    ),
)

private object PaymentsObservabilityWorkerFingerprint : Fingerprint(
    name = "runObservabilityWorker",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("L"),
    definingClass = "Lme/proton/android/payment/core/PaymentFfi;",
)

private object NetShieldAvailabilityValuesFingerprint : Fingerprint(
    classFingerprint = Fingerprint(
        name = "<clinit>",
        strings = listOf("AVAILABLE", "UPGRADE_VPN_PLUS"),
    ),
    name = "values",
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    parameters = emptyList(),
)

private object AccountSettingsViewStateToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("AccountSettingsViewState(", comparison = StringComparisonType.STARTS_WITH)),
)

private object ServerGroupsMainScreenStateToStringFingerprint : Fingerprint(
    name = "toString",
    returnType = "Ljava/lang/String;",
    parameters = emptyList(),
    filters = listOf(string("ServerGroupsMainScreenState(", comparison = StringComparisonType.STARTS_WITH)),
)

private object SettingsValueItemFingerprint : Fingerprint(
    returnType = "V",
    parameters = listOf("L", "L", "L", "L", "L", "I"),
    filters = listOf(literal(0x7a5581ca)),
)

val ProtonVpnDisableTelemetry = patch(
    name = "Disable telemetry",
    description = "Stops sending usage statistics and diagnostics to Proton.",
    use = false,
) {
    runCatching {
        VpnTelemetryEventFingerprint.hookMethod {
            before { param -> param.result = Unit }
        }
    }
    runCatching {
        CoreTelemetryEnqueueFingerprint.hookMethod {
            before { param -> param.result = Unit }
        }
    }
    runCatching {
        ObservabilityUploadFingerprint.hookMethod {
            before { param -> param.result = Unit }
        }
    }
    runCatching {
        PaymentsObservabilityWorkerFingerprint.hookMethod {
            before { param -> param.result = Unit }
        }
    }
    runCatching {
        val resClass = android.content.res.Resources::class.java
        val method = resClass.getDeclaredMethod("getBoolean", Int::class.javaPrimitiveType)
        XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val res = param.thisObject as? android.content.res.Resources ?: return
                val id = param.args.firstOrNull() as? Int ?: return
                val name = runCatching { res.getResourceEntryName(id) }.getOrNull() ?: return
                if (name == "core_feature_observability_enabled") {
                    param.result = false
                }
            }
        })
    }
}

val ProtonVpnServerChangeDelay = patch(
    name = "Remove server change delay",
    description = "Removes the wait between server changes on free plans.",
    use = false,
) {
    runCatching {
        val configClass = classLoader.loadClass("com.protonvpn.android.appconfig.AppConfigResponse")
        for (getter in listOf("getChangeServerLongDelayInSeconds", "getChangeServerShortDelayInSeconds")) {
            val method = configClass.declaredMethods.firstOrNull {
                it.name == getter && it.parameterTypes.isEmpty() &&
                    (it.returnType == java.lang.Integer.TYPE || it.returnType == java.lang.Long.TYPE)
            } ?: continue
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.result = 0
                }
            })
        }
    }
}

val ProtonVpnUnlockSettings = patch(
    name = "Unlock advanced settings & NetShield",
    description = "Unlocks NetShield ad and tracker blocking on free plans.",
    use = false,
) {
    runCatching {
        val netShieldEnumClass = runCatching { NetShieldAvailabilityValuesFingerprint.method.declaringClass }.getOrNull()
            ?: runCatching { classLoader.loadClass("com.protonvpn.android.netshield.NetShieldAvailability") }.getOrNull()
        val availableConstant = netShieldEnumClass?.enumConstants?.firstOrNull { (it as Enum<*>).name == "AVAILABLE" }
        if (netShieldEnumClass != null && availableConstant != null) {
            val netShieldManagerClass = runCatching { classLoader.loadClass("com.protonvpn.android.netshield.NetShieldManager") }.getOrNull()
            netShieldManagerClass?.declaredMethods?.filter { it.returnType == netShieldEnumClass }?.forEach { method ->
                XposedBridge.hookMethod(method, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        param.result = availableConstant
                    }
                })
            }
            val upgradeConstant = netShieldEnumClass.enumConstants?.firstOrNull { (it as Enum<*>).name == "UPGRADE_VPN_PLUS" }
            if (upgradeConstant != null) {
                val enumDesc = "L${netShieldEnumClass.name.replace('.', '/')};"
                val netShieldGetterFp = Fingerprint(
                    returnType = enumDesc,
                    filters = listOf(
                        fieldAccess(
                            opcode = Opcode.SGET_OBJECT,
                            definingClass = enumDesc,
                            type = enumDesc,
                        )
                    ),
                )
                netShieldGetterFp.hookMethod {
                    after { param ->
                        if (param.result == upgradeConstant) {
                            param.result = availableConstant
                        }
                    }
                }
            }
        }
    }
}

val ProtonVpnHidePromotions = patch(
    name = "Hide upgrade promotions",
    description = "Hides upgrade dialogs, onboarding prompts, and account upgrade banners.",
    use = false,
) {
    runCatching {
        val launcherClass = classLoader.loadClass("com.protonvpn.android.ui.planupgrade.UpgradeDialogLauncherVM")
        launcherClass.declaredMethods.filter { it.name.startsWith("launch") }.forEach { method ->
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.result = null
                }
            })
        }
    }

    runCatching {
        val dynamicAccountState = runCatching { AccountSettingsViewStateToStringFingerprint.method.declaringClass }.getOrNull()
        val accountStateClasses = buildList {
            if (dynamicAccountState != null) add(dynamicAccountState)
            runCatching { classLoader.loadClass("com.protonvpn.android.settings.AccountSettingsViewState") }
                .getOrNull()?.let { add(it) }
        }.distinct()
        for (accountStateClass in accountStateClasses) {
            accountStateClass.declaredConstructors.forEach { constructor ->
                XposedBridge.hookMethod(constructor, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        for (i in param.args.indices) {
                            if (param.args[i] is Boolean) {
                                param.args[i] = false
                            }
                        }
                    }
                    override fun afterHookedMethod(param: MethodHookParam) {
                        accountStateClass.declaredFields.filter { it.type == java.lang.Boolean.TYPE }.forEach { field ->
                            field.isAccessible = true
                            field.setBoolean(param.thisObject, false)
                        }
                    }
                })
            }
        }
    }

    runCatching {
        val notifClass = classLoader.loadClass("com.protonvpn.android.promooffers.data.ApiNotificationsResponse")
        notifClass.declaredMethods.filter {
            (it.name == "getNotifications" || it.name == "component1") &&
                java.util.List::class.java.isAssignableFrom(it.returnType)
        }.forEach { method ->
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.result = emptyList<Any>()
                }
            })
        }
    }

    runCatching {
        val dynamicServerGroup = runCatching { ServerGroupsMainScreenStateToStringFingerprint.method.declaringClass }.getOrNull()
        val serverGroupClasses = buildList {
            if (dynamicServerGroup != null) add(dynamicServerGroup)
            runCatching { classLoader.loadClass("com.protonvpn.android.servers.ServerGroupsMainScreenState") }
                .getOrNull()?.let { add(it) }
        }.distinct()
        for (serverGroupClass in serverGroupClasses) {
            serverGroupClass.declaredConstructors.forEach { constructor ->
                XposedBridge.hookMethod(constructor, object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        for (i in param.args.indices) {
                            val arg = param.args[i]
                            if (arg is List<*>) {
                                param.args[i] = arg.filterNot { item ->
                                    item != null && item.toString().contains("Banner(type=")
                                }
                            }
                        }
                    }
                })
            }
        }
    }

    runCatching {
        val upgradeUseCase = classLoader.loadClass("com.protonvpn.android.ui.planupgrade.IsInAppUpgradeAllowedUseCase")
        upgradeUseCase.declaredMethods.filter {
            it.name == "invoke" && (it.returnType == java.lang.Boolean.TYPE || it.returnType == java.lang.Boolean::class.java)
        }.forEach { method ->
            XposedBridge.hookMethod(method, object : XC_MethodHook() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    param.result = false
                }
            })
        }
    }

    runCatching {
        val promoActivities = listOf(
            "com.protonvpn.android.promooffers.ui.PromoOfferActivity",
            "com.protonvpn.android.promooffers.ui.PromoOfferIapActivity",
            "com.protonvpn.android.ui.planupgrade.comparison_table.UpgradeDialogActivity",
            "com.protonvpn.android.ui.planupgrade.comparison_table.UpgradeDialogActivityV2",
            "com.protonvpn.android.ui.planupgrade.UpgradeOnboardingDialogActivity",
        )
        for (activityName in promoActivities) {
            val actClass = runCatching { classLoader.loadClass(activityName) }.getOrNull() ?: continue
            XposedBridge.hookAllMethods(actClass, "onCreate", object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? android.app.Activity)?.finish()
                }
            })
        }
    }

    // Hide restricted settings rows (5.22.3.0+)
    runCatching {
        val target = SettingsValueItemFingerprint.method
        val viewStateClass = target.parameterTypes.firstOrNull()
        val isRestrictedField = viewStateClass?.declaredFields?.singleOrNull { it.type == java.lang.Boolean.TYPE }?.apply {
            isAccessible = true
        }
        val isRestrictedGetter = viewStateClass?.declaredMethods?.singleOrNull {
            it.returnType == java.lang.Boolean.TYPE && it.parameterTypes.isEmpty() && !java.lang.reflect.Modifier.isStatic(it.modifiers)
        }?.apply { isAccessible = true }
        XposedBridge.hookMethod(target, object : XC_MethodHook() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                val state = param.args.firstOrNull() ?: return
                val restricted = runCatching {
                    when {
                        isRestrictedGetter != null -> isRestrictedGetter.invoke(state) as? Boolean
                        isRestrictedField != null -> isRestrictedField.getBoolean(state)
                        else -> null
                    }
                }.getOrNull()
                if (restricted == true) {
                    param.result = null
                }
            }
        })
    }
}

val ProtonVpnEnableGuestMode = patch(
    name = "Enable guest mode",
    description = "Adds Continue as guest to the welcome screen.",
    use = false,
) {
    runCatching {
        val resClass = android.content.res.Resources::class.java
        val method = resClass.getDeclaredMethod("getBoolean", Int::class.javaPrimitiveType)
        XposedBridge.hookMethod(method, object : XC_MethodHook() {
            override fun afterHookedMethod(param: MethodHookParam) {
                val res = param.thisObject as? android.content.res.Resources ?: return
                val id = param.args.firstOrNull() as? Int ?: return
                val name = runCatching { res.getResourceEntryName(id) }.getOrNull() ?: return
                if (name == "core_feature_credential_less_enabled") {
                    param.result = true
                }
            }
        })
    }
}

val ProtonVpnPatches = arrayOf(
    ProtonVpnDisableTelemetry,
    ProtonVpnServerChangeDelay,
    ProtonVpnUnlockSettings,
    ProtonVpnHidePromotions,
    ProtonVpnEnableGuestMode,
)
