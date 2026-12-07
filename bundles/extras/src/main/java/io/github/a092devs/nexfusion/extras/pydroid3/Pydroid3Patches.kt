package io.github.a092devs.nexfusion.extras.pydroid3

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.MenuItem
import io.github.a092devs.nexfusion.Patch
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.morphe.AccessFlags
import io.github.a092devs.nexfusion.morphe.Fingerprint
import io.github.a092devs.nexfusion.morphe.InstructionLocation
import io.github.a092devs.nexfusion.morphe.Opcode
import io.github.a092devs.nexfusion.morphe.methodCall
import io.github.a092devs.nexfusion.morphe.opcode
import io.github.a092devs.nexfusion.patch

private val editorNavigationFingerprint = Fingerprint(
    strings = listOf("show_get_premium_side_nav"),
)

private val premiumUserFingerprint = Fingerprint(
    classFingerprint = editorNavigationFingerprint,
    accessFlags = listOf(AccessFlags.PUBLIC),
    returnType = "Z",
    parameters = emptyList(),
    filters = listOf(
        opcode(Opcode.IGET_BOOLEAN, InstructionLocation.MatchFirst()),
        opcode(Opcode.RETURN, InstructionLocation.MatchAfterImmediately()),
    ),
)

private val moreIdesMenuItemFingerprint = Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC, AccessFlags.STATIC),
    returnType = "V",
    parameters = listOf("L", "Landroid/view/MenuItem;"),
    strings = listOf("more_ide_promo"),
)

private val consentInfoUpdateFingerprint = Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC),
    returnType = "V",
    parameters = emptyList(),
    strings = listOf("onCreate"),
    filters = listOf(
        methodCall(
            definingClass = "Lcom/google/ads/consent/ConsentInformation;",
            parameters = listOf("[Ljava/lang/String;", "Lcom/google/ads/consent/ConsentInfoUpdateListener;"),
            returnType = "V",
        ),
    ),
)

private val enableFirebaseFingerprint = Fingerprint(
    accessFlags = listOf(AccessFlags.PUBLIC),
    returnType = "V",
    parameters = listOf("Z"),
    strings = listOf("enableFirebase: "),
)

val UnlockPremiumPatch = patch(
    name = "Unlock premium",
    description = "Unlocks Pydroid 3 premium features and removes ads.",
    use = true,
) {
    runCatching {
        premiumUserFingerprint.hookMethod {
            before { param -> param.result = true }
        }
    }.onFailure { PatcherLog.info(it) { "Pydroid3: PremiumUser hook skipped" } }

    runCatching {
        moreIdesMenuItemFingerprint.hookMethod {
            before { param ->
                (param.args.getOrNull(1) as? MenuItem)?.isVisible = false
                param.result = null
            }
        }
    }.onFailure { PatcherLog.info(it) { "Pydroid3: MoreIdesMenuItem hook skipped" } }

    runCatching {
        consentInfoUpdateFingerprint.hookMethod {
            before { param -> param.result = null }
        }
    }.onFailure { PatcherLog.info(it) { "Pydroid3: ConsentInfoUpdate hook skipped" } }

    runCatching {
        val mobileAds = XposedHelpers.findClass("com.google.android.gms.ads.MobileAds", classLoader)
        for (m in mobileAds.declaredMethods) {
            if (m.name == "initialize") {
                XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(null))
            }
        }
    }.onFailure { PatcherLog.info(it) { "Pydroid3: MobileAds.initialize hook skipped" } }

    runCatching {
        val adView = XposedHelpers.findClass("com.google.android.gms.ads.BaseAdView", classLoader)
        for (m in adView.declaredMethods) {
            if (m.name == "loadAd") {
                XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(null))
            }
        }
    }.onFailure { PatcherLog.info(it) { "Pydroid3: BaseAdView.loadAd hook skipped" } }
}

val DisableTrackingPatch = patch(
    name = "Disable tracking",
    description = "Stops Firebase Analytics from collecting usage data.",
    use = true,
) {
    runCatching {
        enableFirebaseFingerprint.hookMethod {
            before { param ->
                if (param.args.isNotEmpty() && param.args[0] is Boolean) {
                    param.args[0] = false
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Pydroid3: EnableFirebase hook skipped" } }
}

val AmoledThemePatch = patch(
    name = "AMOLED dark theme",
    description = "Applies pure black AMOLED backgrounds when dark theme is active.",
    use = false,
) {
    runCatching {
        XposedHelpers.findAndHookMethod(
            Activity::class.java,
            "onResume",
            object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val nightMask = activity.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
                    if (nightMask == Configuration.UI_MODE_NIGHT_YES) {
                        activity.window?.apply {
                            setBackgroundDrawable(ColorDrawable(Color.BLACK))
                            @Suppress("DEPRECATION")
                            statusBarColor = Color.BLACK
                            @Suppress("DEPRECATION")
                            navigationBarColor = Color.BLACK
                        }
                    }
                }
            },
        )
    }.onFailure { PatcherLog.info(it) { "Pydroid3: AmoledTheme hook skipped" } }
}

val Pydroid3Patches: Array<Patch> = arrayOf(
    UnlockPremiumPatch,
    DisableTrackingPatch,
    AmoledThemePatch,
)
