// Ported from HaiGH-Space/morphe-patches (GPL-3.0).
// https://github.com/HaiGH-Space/morphe-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.wpsoffice.fingerprints

import io.github.a092devs.nexfusion.morphe.Fingerprint

object wpsPremium_eMethod : Fingerprint(
    definingClass = "Lcn/wps/moffice/common/premium/PremiumUtil;",
    name = "e",
    parameters = emptyList(),
    returnType = "Z",
)

object gmsUtil_isPlayServicesAvailableMethod : Fingerprint(
    definingClass = "Lcom/google/android/gms/common/GooglePlayServicesUtilLight;",
    name = "isGooglePlayServicesAvailable",
    parameters = listOf("Landroid/content/Context;", "I"),
    returnType = "I",
)

object gmsUtil_ensurePlayServicesAvailableMethod : Fingerprint(
    definingClass = "Lcom/google/android/gms/common/GooglePlayServicesUtilLight;",
    name = "ensurePlayServicesAvailable",
    parameters = listOf("Landroid/content/Context;", "I"),
    returnType = "V",
)
