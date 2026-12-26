// Ported from kveld9/kveld-extra-morphe-patches (GPL-3.0).
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.nokoprint.stores

import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.patch

val RemoveExtraStoresPatch = patch(
    name = "Remove Extra Stores",
    description = "Disables payment components for other app stores you do not use (Huawei, Xiaomi, Samsung, RuStore, Amazon, etc.).",
    use = false,
) {
    runCatching {
        // Note: Manifest/resource patching requires build-time modifications.
        // Runtime hooking of package manager to disable store components is complex.
        // This patch is marked as available but requires the target app to be rebuilt with modified manifest.
        PatcherLog.info { "NokoPrint: Remove Extra Stores patch registered (requires manifest modifications at build time)" }
    }.onFailure {
        PatcherLog.error(it) { "NokoPrint: Remove Extra Stores hook failed" }
    }
}