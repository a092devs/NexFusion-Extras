// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.nokoprint.sync

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.patch
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.extras.nokoprint.fingerprints.workManagerInitializer_createMethod

val StopBackgroundSyncPatch = patch(
    name = "Stop Background Sync",
    description = "Stops background tasks, wake locks, and WorkManager that drain battery.",
    use = false,
) {
    runCatching {
        workManagerInitializer_createMethod.hookMethod(XC_MethodReplacement.returnConstant(null))

        PatcherLog.info { "NokoPrint: Stop Background Sync hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "NokoPrint: Stop Background Sync hook failed" }
    }
}