package io.github.a092devs.nexfusion.extras.facebooklite

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Pins the ported patch list and their default switch states against the upstream bundle. */
class FacebookLitePatchesTest {
    @Test
    fun `ported patches match the upstream names and defaults`() {
        val expected = linkedMapOf(
            "NexFusion settings" to true,
            "Hide sponsored posts" to true,
            "Disable in-app browser" to true,
            "Use system font" to false,
            "Use system font in feed" to false,
            "Seek bar for short videos" to true,
            "Double tap to seek" to true,
            "Open profile when no reels" to true,
            "Skip creator's Reels page" to true,
            "Video download and auto next reel" to true,
        )
        val visible = FacebookLitePatches.filter { it.name.isNotBlank() }
        assertEquals(expected.keys, visible.map { it.name }.toSet())
        for (patch in visible) {
            assertEquals(expected[patch.name], patch.use, "${patch.name} default")
            assertTrue(patch.description.isNotBlank(), "${patch.name} description")
        }
    }

    @Test
    fun `internal patches stay hidden and the font cleanup runs last`() {
        assertEquals("", fbLiteVideoFeaturesBase.name)
        assertTrue(fbLiteVideoFeaturesBase.use)
        assertFalse(FacebookLitePatches.contains(fbLiteVideoFeaturesBase))

        assertEquals("", fbLiteFontCleanup.name)
        assertTrue(fbLiteFontCleanup.use)
        // Cleanup is listed after the visible "Use system font" patch; its actual check is deferred
        // to the main looper so it runs after both startup phases (covered by FontBlockState tests).
        assertTrue(FacebookLitePatches.last() === fbLiteFontCleanup)
        val fontIndex = FacebookLitePatches.indexOfFirst { it.name == "Use system font" }
        assertTrue(fontIndex in 0 until FacebookLitePatches.lastIndex)
    }
}
