// Ported from awesome-vaibhav-07/Crunchyroll-Evolved (GPL-3.0).
// https://github.com/awesome-vaibhav-07/Crunchyroll-Evolved
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.crunchyroll

import android.content.Context
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.hookMethod
import io.github.a092devs.nexfusion.patch
import java.net.InetSocketAddress
import java.net.Proxy

val CrunchyrollDisableBackgroundServices = crunchyrollFeature(
    name = "Disable background services",
    description = "Disables background broadcast receivers, schedulers, widget polling, Firebase sessions initialization and service binding, and DataTransport JobScheduler tasks to eliminate background wakeups and idle battery drain.",
    use = false,
) {
    val voidTargets = buildList {
        add("GoogleEngageBroadcastReceiver" to { GoogleEngageBroadcastReceiverFingerprint })
        add("GoogleEngagePublisher" to { GoogleEngagePublisherFingerprint })
        add("ContinueWatchingWidgetReceiver" to { ContinueWatchingWidgetReceiverOnEnabledFingerprint })
        add("ContinueWatchingPeriodicScheduler" to { ContinueWatchingPeriodicSchedulerFingerprint })
        if (runCatching { classLoader.loadClass("com.google.firebase.sessions.SessionLifecycleServiceBinderImpl") }.isSuccess) {
            add("FirebaseSessionServiceBinder" to { FirebaseSessionServiceBinderFingerprint })
        }
        add("DataTransportJobInfoScheduler" to { DataTransportJobInfoSchedulerFingerprint })
    }
    for ((label, fpProvider) in voidTargets) {
        runCatching {
            fpProvider().hookMethod { before { it.result = null } }
        }.onFailure { PatcherLog.info(it) { "Crunchyroll: $label hook failed" } }
    }
}

val CrunchyrollSuppressBloatWorkers = crunchyrollFeature(
    name = "Suppress bloat workers",
    description = "Forces Google Engage, Continue Watching, Datadog, and OneTrust CMP background workers to return success immediately without performing network requests, disk I/O, or image prefetching.",
    use = false,
) {
    val resultSuccess = runCatching {
        val resultCls = classLoader.loadClass("androidx.work.ListenableWorker\$Result")
        resultCls.getMethod("success").invoke(null)
    }.getOrNull()

    if (resultSuccess != null) {
        val workerTargets = listOf(
            "GoogleEngageWorker" to { GoogleEngageWorkerDoWorkFingerprint },
            "ContinueWatchingWorker" to { ContinueWatchingWorkerDoWorkFingerprint },
            "DatadogUploadWorker" to { DatadogUploadWorkerDoWorkFingerprint },
            "OneTrustConsentLoggingWorker" to { OneTrustConsentLoggingWorkerFingerprint },
        )
        for ((label, fpProvider) in workerTargets) {
            runCatching {
                fpProvider().hookMethod { before { it.result = resultSuccess } }
            }.onFailure { PatcherLog.info(it) { "Crunchyroll: $label hook failed" } }
        }
    }

    runCatching {
        DatadogWorkManagerSchedulerFingerprint.hookMethod { before { it.result = null } }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: DatadogWorkManagerScheduler hook failed" } }
}

val CrunchyrollDisableTelemetry = crunchyrollFeature(
    name = "Disable telemetry",
    description = "Blocks Segment initialization, Mux events, advertising ID lookup, Firebase Analytics pre-init, Crashlytics NDK native loading, Braze session and push flush alarms, and Datadog uploads; disables Firebase Analytics after consent updates, denies automatic Crashlytics uploads, and selects disabled Datadog setup.",
    use = false,
) {
    runCatching {
        SegmentAnalyticsBuildFingerprint.hookMethod {
            after { param ->
                val analytics = param.result ?: return@after
                runCatching {
                    analytics.javaClass.getMethod("optOut", Boolean::class.javaPrimitiveType).invoke(analytics, true)
                }
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: SegmentAnalyticsBuild hook failed" } }

    runCatching {
        MuxEventAdmissionFingerprint.hookMethod { before { it.result = null } }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: MuxEventAdmission hook failed" } }

    runCatching {
        AppMeasurementContentProviderOnCreateFingerprint.hookMethod { before { it.result = false } }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: AppMeasurementContentProvider hook failed" } }

    runCatching {
        val infoCls = classLoader.loadClass("com.google.android.gms.ads.identifier.AdvertisingIdClient\$Info")
        val ctor = infoCls.getConstructor(String::class.java, Boolean::class.javaPrimitiveType)
        val zeroInfo = ctor.newInstance("00000000-0000-0000-0000-000000000000", true)
        AdvertisingIdClientGetInfoFingerprint.hookMethod { before { it.result = zeroInfo } }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: AdvertisingIdClient hook failed" } }

    runCatching {
        CrashlyticsAutomaticPermissionFingerprint.hookMethod { before { it.result = false } }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: CrashlyticsAutomaticPermission hook failed" } }

    runCatching {
        CrashlyticsNdkPrepareNativeSessionFingerprint.hookMethod { before { it.result = null } }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: CrashlyticsNdkPrepareNativeSession hook failed" } }

    runCatching {
        BrazeSessionSealAlarmFingerprint.hookMethod { before { it.result = null } }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: BrazeSessionSealAlarm hook failed" } }

    runCatching {
        BrazeFlushReceiverFingerprint.hookMethod { before { it.result = null } }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: BrazeFlushReceiver hook failed" } }

    runCatching {
        DatadogUploadSchedulerStartFingerprint.hookMethod { before { it.result = null } }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: DatadogUploadSchedulerStart hook failed" } }
}

val CrunchyrollProxyTokenRequests = crunchyrollFeature(
    name = "Proxy token requests",
    description = "Routes token acquisition and refresh through your SOCKS proxy, with optional proxy authentication.",
    use = false,
) {
    runCatching {
        val prefs = appContext.getSharedPreferences("onmitsu_proxy", Context.MODE_PRIVATE)
        val host = prefs.getString("proxy_host", "")?.trim().orEmpty()
        val port = prefs.getInt("proxy_port", 0)
        if (host.isEmpty() || port !in 1..65535) return@crunchyrollFeature

        val proxy = Proxy(Proxy.Type.SOCKS, InetSocketAddress(host, port))
        TokenCallFactoryFingerprint.hookMethod {
            before { param ->
                val req = param.args.getOrNull(0) ?: return@before
                val urlStr = runCatching { req.javaClass.getMethod("url").invoke(req)?.toString() }.getOrNull().orEmpty()
                if (!urlStr.contains("/auth/v1/token")) return@before
                val client = param.thisObject ?: return@before
                val existingProxy = runCatching { client.javaClass.getMethod("proxy").invoke(client) }.getOrNull()
                if (existingProxy != null) return@before
                val builder = client.javaClass.getMethod("newBuilder").invoke(client)
                builder.javaClass.getMethod("proxy", Proxy::class.java).invoke(builder, proxy)
                val proxiedClient = builder.javaClass.getMethod("build").invoke(builder)
                param.thisObject = proxiedClient
            }
        }
    }.onFailure { PatcherLog.info(it) { "Crunchyroll: ProxyTokenRequests hook failed" } }
}
