package io.github.a092devs.nexfusion.extras.twitter

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TwitterPatchesTest {

    @Test
    fun `patch list keeps the upstream defaults`() {
        assertEquals(16, TwitterPatches.size)
        for (patch in TwitterPatches) {
            assertEquals(false, patch.use, patch.name)
        }
    }

    @Test
    fun `tracker host matching covers every upstream endpoint`() {
        for (host in BLOCKED_TRACKER_HOSTS) {
            assertTrue(TwitterTelemetryHosts.isBlocked("https://$host/api/v3/thing?x=1"), host)
            assertTrue(TwitterTelemetryHosts.isBlocked(host.uppercase()), host)
        }
        assertFalse(TwitterTelemetryHosts.isBlocked(""))
        assertFalse(TwitterTelemetryHosts.isBlocked("https://api.x.com/1.1/statuses/home_timeline.json"))
        assertFalse(TwitterTelemetryHosts.isBlocked("https://cdn.example.com/img.png"))
    }

    @Test
    fun `download gate scopes overrides to the marked call sites`() {
        assertFalse(TwitterDownloadGate.isInsideSite())
        TwitterDownloadGate.enterSite()
        TwitterDownloadGate.enterSite()
        assertTrue(TwitterDownloadGate.isInsideSite())
        TwitterDownloadGate.exitSite()
        assertTrue(TwitterDownloadGate.isInsideSite())
        TwitterDownloadGate.exitSite()
        assertFalse(TwitterDownloadGate.isInsideSite())
        TwitterDownloadGate.exitSite()
        assertFalse(TwitterDownloadGate.isInsideSite())
    }

    @Test
    fun `promoted-item probes mirror the upstream test sites`() {
        assertEquals(
            listOf(
                // X 12.48+
                "com.x.models.timelines.items.d2",
                // X 12.38+
                "com.x.models.timelines.items.k1",
                "com.x.models.timelines.items.q1",
                "com.x.models.timelines.items.e2",
                "com.x.models.timelines.items.z1",
                "com.x.models.timelines.items.a2",
                // X 12.37
                "com.x.models.timelines.items.l1",
                "com.x.models.timelines.items.r1",
                "com.x.models.timelines.items.f2",
                // X 12.35 - 12.36
                "com.x.models.timelines.items.j1",
                "com.x.models.timelines.items.p1",
                // Shared across versions
                "com.x.models.timelines.items.m0",
                "com.x.models.timelines.items.y1",
                "com.x.models.timelines.items.b2",
            ),
            PROMOTED_ITEM_PROBES.map { it.modelClass },
        )
        assertEquals(
            listOf("h", "e", "j", "h", "a", "h", "e", "j", "h", "e", "j", "a", "a", "h"),
            PROMOTED_ITEM_PROBES.map { it.field },
        )
        assertEquals(
            listOf(null, null, null, null, "b", null, null, null, null, null, null, "a", "b", null),
            PROMOTED_ITEM_PROBES.map { it.call },
        )
    }
}
