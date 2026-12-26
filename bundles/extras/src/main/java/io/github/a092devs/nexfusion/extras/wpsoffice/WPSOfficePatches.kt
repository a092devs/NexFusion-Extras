// Ported from HaiGH-Space/morphe-patches (GPL-3.0).
// https://github.com/HaiGH-Space/morphe-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.wpsoffice

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.extras.wpsoffice.fingerprints.gmsUtil_ensurePlayServicesAvailableMethod
import io.github.a092devs.nexfusion.extras.wpsoffice.fingerprints.gmsUtil_isPlayServicesAvailableMethod
import io.github.a092devs.nexfusion.extras.wpsoffice.fingerprints.wpsPremium_eMethod
import io.github.a092devs.nexfusion.patch

val UnlockPremiumVIPPatch = patch(
    name = "Unlock Premium & VIP",
    description = "Bypasses WPS Office premium and VIP checks to unlock all premium features.",
    use = false,
) {
    runCatching {
        wpsPremium_eMethod.hookMethod(XC_MethodReplacement.returnConstant(true))
        PatcherLog.info { "WPS Office: Unlock Premium & VIP hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "WPS Office: Unlock Premium & VIP hook failed" }
    }
}

val MicroGAuthPatch = patch(
    name = "MicroG Auth & Play Services Bypass",
    description = "Bypasses Google Play Services availability checks so MicroG authentication works.",
    use = false,
) {
    runCatching {
        gmsUtil_isPlayServicesAvailableMethod.hookMethod(XC_MethodReplacement.returnConstant(0))
        gmsUtil_ensurePlayServicesAvailableMethod.hookMethod(XC_MethodReplacement.returnConstant(null))
        PatcherLog.info { "WPS Office: MicroG Auth & Play Services Bypass hooks registered" }
    }.onFailure {
        PatcherLog.error(it) { "WPS Office: MicroG Auth & Play Services Bypass hook failed" }
    }
}

val WPSOfficePatches = arrayOf(
    UnlockPremiumVIPPatch,
    MicroGAuthPatch,
)
