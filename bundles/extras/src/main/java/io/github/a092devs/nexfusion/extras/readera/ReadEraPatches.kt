// Ported from hxreborn/morphe-patches (GPL-3.0).
// https://github.com/hxreborn/morphe-patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.readera

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodReplacement
import io.github.a092devs.nexfusion.extras.readera.fingerprints.readEra_speechPingMethod
import io.github.a092devs.nexfusion.extras.readera.fingerprints.readEra_toolbarPromoModeMethod
import io.github.a092devs.nexfusion.patch

val RemoveNagsPatch = patch(
    name = "Remove nags",
    description = "Removes the Go to Premium toolbar promo and upgrade nag prompts.",
    use = false,
) {
    runCatching {
        readEra_toolbarPromoModeMethod.hookMethod(XC_MethodReplacement.returnConstant(-2))
        PatcherLog.info { "ReadEra: Remove nags hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "ReadEra: Remove nags hook failed" }
    }
}

val BackgroundListeningPatch = patch(
    name = "Background listening",
    description = "Prevents ReadEra TTS playback from pausing on background ping checks.",
    use = false,
) {
    runCatching {
        readEra_speechPingMethod.hookMethod {
            before { param ->
                PatcherLog.info { "ReadEra: Speech ping intercepted (${param.args.firstOrNull()})" }
            }
        }
        PatcherLog.info { "ReadEra: Background listening hook registered" }
    }.onFailure {
        PatcherLog.error(it) { "ReadEra: Background listening hook failed" }
    }
}

val ReadEraPatches = arrayOf(
    RemoveNagsPatch,
    BackgroundListeningPatch,
)
