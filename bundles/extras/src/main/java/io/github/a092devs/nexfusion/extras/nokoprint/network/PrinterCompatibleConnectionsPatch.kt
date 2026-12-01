package io.github.a092devs.nexfusion.extras.nokoprint.network

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.patch
import io.github.a092devs.nexfusion.extras.nokoprint.fingerprints.networkSecurityPolicy_isCleartextTrafficPermittedMethod

val PrinterCompatibleConnectionsPatch = patch(
    name = "Printer-Compatible Connections",
    description = "Keeps HTTP cleartext for LAN printers and driver downloads and trusts user certificates. Less strict than stock; disable for maximum strictness.",
    use = false,
) {
    runCatching {
        networkSecurityPolicy_isCleartextTrafficPermittedMethod.hookMethod {
            before { param ->
                // Allow cleartext for all domains (printers use HTTP)
                param.result = true
            }
        }

        PatcherLog.info { "NokoPrint: Printer-Compatible Connections hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "NokoPrint: Printer-Compatible Connections hook failed" }
    }
}

// Fingerprint for NetworkSecurityPolicy.isCleartextTrafficPermitted
internal object networkSecurityPolicy_isCleartextTrafficPermittedMethod : io.github.a092devs.nexfusion.morphe.Fingerprint(
    definingClass = "Landroid/security/NetworkSecurityPolicy;",
    name = "isCleartextTrafficPermitted",
    parameters = listOf("Ljava/lang/String;"),
    returnType = "Z",
)