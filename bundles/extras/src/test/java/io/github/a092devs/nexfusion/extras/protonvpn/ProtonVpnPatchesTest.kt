package io.github.a092devs.nexfusion.extras.protonvpn

import io.github.a092devs.nexfusion.extras.ExtrasPatches
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ProtonVpnPatchesTest {

    @Test
    fun `bundle includes all expected proton vpn patches`() {
        assertEquals(5, ProtonVpnPatches.size)
        val names = ProtonVpnPatches.map { it.name }.toSet()
        assertTrue(names.contains("Disable telemetry"))
        assertTrue(names.contains("Remove server change delay"))
        assertTrue(names.contains("Unlock advanced settings & NetShield"))
        assertTrue(names.contains("Hide upgrade promotions"))
        assertTrue(names.contains("Enable guest mode"))
    }

    @Test
    fun `NexFusion bundle declares proton vpn with universal dynamic architecture`() {
        val protonApp = ExtrasPatches().apps.firstOrNull { it.packageName == "ch.protonvpn.android" }
        assertNotNull(protonApp)
        assertEquals("Proton VPN", protonApp.appName)
        assertEquals(5, protonApp.patches.size)
        assertTrue(protonApp.targets.isEmpty(), "Proton VPN uses universal dynamic hooks")
    }
}
