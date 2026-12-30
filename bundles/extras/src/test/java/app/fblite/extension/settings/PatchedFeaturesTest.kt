package app.fblite.extension.settings

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * In NexFusion each upstream feature patch is a separate user toggle, so its in-app switch must
 * only exist while the patch marked it (upstream's PatchedFeatures behaviour).
 */
class PatchedFeaturesTest {
    private val adsKeys = listOf(
        MorpheSettings.REELS_HIDE_ADS,
        MorpheSettings.STORIES_HIDE_ADS,
    )
    private val videoDownloadKeys = listOf(
        MorpheSettings.VIDEO_DOWNLOAD,
        MorpheSettings.ASK_DOWNLOAD_QUALITY,
        MorpheSettings.AUTO_NEXT_REEL,
    )
    private val otherVideoKeys = listOf(
        MorpheSettings.SHORT_VIDEO_CONTROLS,
        MorpheSettings.DOUBLE_TAP_SEEK,
        MorpheSettings.PICTURE_IN_PICTURE,
        MorpheSettings.PROFILE_WHEN_NO_REELS,
        MorpheSettings.PROFILE_ALWAYS,
    )

    @Test
    fun `feature switches follow the patches that were enabled`() {
        val gated = adsKeys + videoDownloadKeys + otherVideoKeys
        for (key in gated) assertFalse(PatchedFeatures.allowed(key), "$key before any patch")
        // Switches that do not belong to a feature patch are always available.
        assertTrue(PatchedFeatures.allowed(MorpheSettings.DEBUG_LOG))
        assertTrue(PatchedFeatures.allowed(MorpheSettings.HIDE_OVER_COMMENTS))

        // Hide sponsored posts only: its two ad switches appear, every video switch stays hidden.
        adsKeys.forEach(PatchedFeatures::mark)
        adsKeys.forEach { assertTrue(PatchedFeatures.allowed(it), "$it ads-only") }
        (videoDownloadKeys + otherVideoKeys).forEach {
            assertFalse(PatchedFeatures.allowed(it), "$it must stay hidden with ads only")
        }

        // Video download patch only: adds download/quality/auto-next, not the other video switches.
        videoDownloadKeys.forEach(PatchedFeatures::mark)
        videoDownloadKeys.forEach { assertTrue(PatchedFeatures.allowed(it), "$it download patch") }
        otherVideoKeys.forEach {
            assertFalse(PatchedFeatures.allowed(it), "$it must stay hidden until its own patch")
        }

        // Each remaining video feature patch marks its own keys.
        for (key in otherVideoKeys) {
            PatchedFeatures.mark(key)
            assertTrue(PatchedFeatures.allowed(key), "$key after its patch")
        }
    }
}
