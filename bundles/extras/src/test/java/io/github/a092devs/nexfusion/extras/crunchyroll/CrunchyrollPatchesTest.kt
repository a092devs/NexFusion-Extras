package io.github.a092devs.nexfusion.extras.crunchyroll

import io.github.a092devs.nexfusion.extras.ExtrasPatches
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class CrunchyrollPatchesTest {

    @Test
    fun `bundle includes all expected crunchyroll patches`() {
        assertEquals(24, CrunchyrollPatches.size)
        val names = CrunchyrollPatches.map { it.name }.toSet()
        assertTrue(names.contains("Picture-in-Picture"))
        assertTrue(names.contains("Hide Cast"))
        assertTrue(names.contains("Hide feed & show promos"))
        assertTrue(names.contains("Suppress modals & prompts"))
        assertTrue(names.contains("Allow screenshots"))
        assertTrue(names.contains("Skip animated splash"))
        assertTrue(names.contains("Disable background services"))
        assertTrue(names.contains("Suppress bloat workers"))
        assertTrue(names.contains("Proxy token requests"))
        assertTrue(names.contains("Auto-skip segments"))
        assertTrue(names.contains("Playback speed"))
        assertTrue(names.contains("ASS subtitle style & margin override"))
        assertTrue(names.contains("Player gestures"))
        assertTrue(names.contains("Screen & orientation lock"))
        assertTrue(names.contains("Remaining time toggle"))
        assertTrue(names.contains("Aspect mode cycle & persistence"))
        assertTrue(names.contains("Keep downloads alive on screen off"))
    }

    @Test
    fun `NexFusion bundle declares crunchyroll with universal dynamic architecture`() {
        val crApp = ExtrasPatches().apps.firstOrNull { it.packageName == "com.crunchyroll.crunchyroid" }
        assertNotNull(crApp)
        assertEquals("Crunchyroll", crApp.appName)
        assertEquals(24, crApp.patches.size)
        assertTrue(crApp.targets.isEmpty(), "Crunchyroll uses universal dynamic hooks")
    }
}
