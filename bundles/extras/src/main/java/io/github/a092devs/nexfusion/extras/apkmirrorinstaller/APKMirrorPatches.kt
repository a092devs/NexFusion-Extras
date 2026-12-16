package io.github.a092devs.nexfusion.extras.apkmirrorinstaller

import android.content.Context
import android.view.View
import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.findMethodListDirect
import io.github.a092devs.nexfusion.patch
import java.lang.reflect.Modifier

private val rewardedInstallHandlerFingerprint = Fingerprint(
    definingClass = "Lcom/apkmirror/presentation/installer/InstallerActivity;",
    returnType = "Ls9/u2;",
    parameters = listOf(
        "Lmb/r0;",
        "Lcom/apkmirror/presentation/installer/InstallerActivity;",
        "Landroidx/compose/runtime/MutableState;",
        "Landroidx/compose/runtime/State;",
        "Landroidx/compose/material3/SnackbarHostState;",
        "Landroidx/compose/runtime/MutableState;",
    ),
)

private val premiumManagerBillingDataFingerprint = Fingerprint(
    definingClass = "Ly0/f\$l;",
    name = "invokeSuspend",
    returnType = "Ljava/lang/Object;",
    parameters = listOf("Ljava/lang/Object;"),
)

private val tierOneCheckMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings("monthly_1", "yearly_1")
            returnType = "boolean"
        }
    }
}

private val billingMapperMethods = findMethodListDirect {
    findMethod {
        matcher {
            usingStrings("premium_", "d.MM.yyyy")
            paramTypes("java.util.List", "java.util.List")
        }
    }
}

private val subscriptionToStringMethods = findMethodListDirect {
    findMethod {
        matcher {
            name = "toString"
            usingStrings("Subscription(sku=")
            returnType = "java.lang.String"
        }
    }
}

val UnlockUltimate = patch(
    name = "Unlock Ultimate",
    description = "Unlocks Ultimate Ad-Free and Android TV features.",
) {
    // Legacy 2.0.3 hooks (InstallerActivity / x0.c / y0.f$l)
    runCatching {
        val adMgrClass = classLoader.loadClass("x0.c")
        val adMgrInstance = runCatching { adMgrClass.getField("a").get(null) }.getOrNull()
        val unitInstance = classLoader.loadClass("s9.u2").getField("a").get(null)

        adMgrClass.declaredMethods.filter {
            !Modifier.isStatic(it.modifiers) &&
                it.returnType == Void.TYPE &&
                it.parameterTypes.contentEquals(arrayOf(Context::class.java))
        }.forEach { method ->
            method.hookMethod(XC_MethodReplacement.DO_NOTHING)
        }

        val hMethod = runCatching { adMgrClass.getMethod("h") }.getOrNull()
        rewardedInstallHandlerFingerprint.hookMethod(object : XC_MethodReplacement() {
            override fun replaceHookedMethod(param: MethodHookParam): Any? {
                val activity = param.args.getOrNull(1)
                if (activity != null) {
                    runCatching {
                        val vm = activity.javaClass.getMethod("F0").invoke(activity)
                        vm?.javaClass?.getMethod("o")?.invoke(vm)
                    }
                }
                if (adMgrInstance != null && hMethod != null) {
                    runCatching { hMethod.invoke(adMgrInstance) }
                }
                return unitInstance
            }
        })
    }.onFailure {
        PatcherLog.info(it) { "APKMirror Installer: 2.0.3 ad bypass skipped" }
    }

    runCatching {
        val tierClass = classLoader.loadClass("y0.e\$c")
        val tierCtor = tierClass.getConstructor(
            String::class.java,
            String::class.java,
            String::class.java,
            String::class.java,
        )
        val resultClass = classLoader.loadClass("y0.c\$c")
        val wrapB = resultClass.getMethod("b", Any::class.java)
        val wrapA = resultClass.getMethod("a", Any::class.java)

        premiumManagerBillingDataFingerprint.hookMethod(object : XC_MethodReplacement() {
            override fun replaceHookedMethod(param: MethodHookParam): Any? {
                val tier = tierCtor.newInstance("yearly_3", "$99.99", "Yearly Tier 3", "P1Y")
                return wrapA.invoke(null, wrapB.invoke(null, tier))
            }
        })
    }.onFailure {
        PatcherLog.info(it) { "APKMirror Installer: 2.0.3 billing hook skipped" }
    }

    // 3.0.2+ hooks (billing mapper + tier check + Vungle/AdMob ad suppression)
    runCatching {
        ::tierOneCheckMethods.dexMethodList.forEach { method ->
            method.hookMethod(XC_MethodReplacement.returnConstant(false))
        }
    }.onFailure {
        PatcherLog.info(it) { "APKMirror Installer: tierOneCheckMethods skipped" }
    }

    runCatching {
        val activeSubscription = runCatching {
            ::subscriptionToStringMethods.dexMethodList.firstOrNull()
                ?.getMethodInstance(classLoader)
                ?.declaringClass
                ?.getConstructor(String::class.java)
                ?.newInstance("yearly_3")
        }.getOrNull()

        ::billingMapperMethods.dexMethodList.forEach { method ->
            method.hookMethod(object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    if (activeSubscription != null) {
                        param.result = activeSubscription
                        return
                    }
                    val res = param.result ?: return
                    res.javaClass.declaredFields.forEach { field ->
                        if (field.type == Boolean::class.javaPrimitiveType) {
                            runCatching {
                                field.isAccessible = true
                                field.setBoolean(res, true)
                            }
                        }
                    }
                }
            })
        }
    }.onFailure {
        PatcherLog.info(it) { "APKMirror Installer: billingMapperMethods skipped" }
    }

    // Block Vungle & Google Mobile Ads loading across versions
    runCatching {
        val vungleRewarded = classLoader.loadClass("com.vungle.ads.RewardedAd")
        XposedBridge.hookAllMethods(vungleRewarded, "load", XC_MethodReplacement.DO_NOTHING)
        XposedBridge.hookAllMethods(vungleRewarded, "play", XC_MethodReplacement.DO_NOTHING)
    }
    runCatching {
        val vungleBanner = classLoader.loadClass("com.vungle.ads.VungleBannerView")
        XposedBridge.hookAllMethods(vungleBanner, "load", XC_MethodReplacement.DO_NOTHING)
        XposedBridge.hookAllConstructors(
            vungleBanner,
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    (param.thisObject as? View)?.visibility = View.GONE
                }
            },
        )
    }
}

val APKMirrorInstallerPatches: Array<Patch> = arrayOf(
    UnlockUltimate,
)
