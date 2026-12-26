// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.nokoprint.telemetry

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.patch

val BlockTrackersPatch = patch(
    name = "Block Trackers",
    description = "Blocks analytics and ad tracking including Firebase, Google Analytics, TikTok, and Crashlytics.",
    use = false,
) {
    val sdkMethods = listOf(
        "com.google.firebase.analytics.FirebaseAnalytics" to "logEvent",
        "com.google.firebase.analytics.FirebaseAnalytics" to "a",
        "com.google.android.gms.measurement.AppMeasurement" to "logEventInternal",
        "com.tiktok.TikTokBusinessSdk" to "initializeSdk",
        "com.tiktok.TikTokBusinessSdk" to "startTrack",
        "com.google.firebase.crashlytics.FirebaseCrashlytics" to "recordException",
        "com.google.firebase.crashlytics.FirebaseCrashlytics" to "log",
        "com.google.firebase.crashlytics.FirebaseCrashlytics" to "setCrashlyticsCollectionEnabled",
    )
    for ((clsName, methodName) in sdkMethods) {
        runCatching {
            val cls = Class.forName(clsName, false, classLoader)
            XposedBridge.hookAllMethods(cls, methodName, XC_MethodReplacement.DO_NOTHING)
        }
    }

    runCatching {
        val appCls = Class.forName("com.nokoprint.App", false, classLoader)
        for (m in appCls.declaredMethods) {
            if (m.returnType == Void.TYPE && (
                    m.parameterTypes.contentEquals(arrayOf(Exception::class.java)) ||
                        m.parameterTypes.contentEquals(arrayOf(String::class.java, Throwable::class.java))
                    )
            ) {
                XposedBridge.hookMethod(m, XC_MethodReplacement.DO_NOTHING)
            }
        }
    }.onFailure { PatcherLog.info(it) { "NokoPrint: App crashlytics methods skipped" } }

    PatcherLog.info { "NokoPrint: Block Trackers hooks registered" }
}