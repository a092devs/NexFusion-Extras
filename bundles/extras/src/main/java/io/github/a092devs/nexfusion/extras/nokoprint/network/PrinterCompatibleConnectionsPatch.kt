// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.nokoprint.network

import android.security.NetworkSecurityPolicy
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.patch

val PrinterCompatibleConnectionsPatch = patch(
    name = "Printer-Compatible Connections",
    description = "Keeps HTTP cleartext for LAN printers and driver downloads and trusts user certificates. Less strict than stock; disable for maximum strictness.",
    use = false,
) {
    runCatching {
        XposedBridge.hookAllMethods(
            NetworkSecurityPolicy::class.java,
            "isCleartextTrafficPermitted",
            XC_MethodReplacement.returnConstant(true),
        )
        PatcherLog.info { "NokoPrint: Printer-Compatible Connections hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "NokoPrint: Printer-Compatible Connections hook failed" }
    }
}