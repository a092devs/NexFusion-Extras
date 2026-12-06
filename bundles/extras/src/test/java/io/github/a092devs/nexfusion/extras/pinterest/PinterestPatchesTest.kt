package io.github.a092devs.nexfusion.extras.pinterest

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PinterestPatchesTest {

    @Test
    fun `all pinterest patches default to disabled`() {
        assertEquals(8, PinterestPatches.size)
        for (patch in PinterestPatches) {
            assertFalse(patch.use, patch.name)
        }
    }

    @Test
    fun `media store selects highest resolution image and best mp4 video`() {
        val pin = mapOf(
            "id" to "999",
            "images" to mapOf(
                "236x" to mapOf("url" to "https://i.pinimg.com/236x/a.jpg", "width" to 236),
                "orig" to mapOf("url" to "https://i.pinimg.com/originals/a.jpg", "width" to 1200),
            ),
            "videos" to mapOf(
                "video_list" to mapOf(
                    "V_360P" to mapOf("url" to "https://v.pinimg.com/videos/360p.mp4", "width" to 360),
                    "V_720P" to mapOf("url" to "https://v.pinimg.com/videos/720p.mp4", "width" to 720),
                    "V_HLSV4" to mapOf("url" to "https://v.pinimg.com/videos/hls.m3u8", "width" to 1080),
                ),
            ),
        )
        assertEquals("https://i.pinimg.com/originals/a.jpg", PinterestMediaStore.bestImageUrl(pin))
        assertEquals("https://v.pinimg.com/videos/720p.mp4", PinterestMediaStore.bestVideoUrlFromPin(pin))
    }

    @Test
    fun `ad detector recognizes sponsored maps and leaves organic items`() {
        assertTrue(PinterestAdDetector.isAd(mapOf("is_promoted" to true)))
        assertTrue(PinterestAdDetector.isAd(mapOf("ad_destination_url" to "https://example.com")))
        assertTrue(PinterestAdDetector.isAd(mapOf("ad_data" to Any())))
        assertFalse(PinterestAdDetector.isAd(mapOf("is_promoted" to false, "id" to "123")))
    }

    @Test
    fun `link sanitizer strips tracking parameters on pinterest domains only`() {
        assertEquals(
            "https://www.pinterest.com/pin/123456/?q=art",
            sanitizePinterestText("https://www.pinterest.com/pin/123456/?utm_source=share&q=art&sender=abc"),
        )
        assertEquals(
            "https://example.com/?utm_source=keep",
            sanitizePinterestText("https://example.com/?utm_source=keep"),
        )
    }
}
