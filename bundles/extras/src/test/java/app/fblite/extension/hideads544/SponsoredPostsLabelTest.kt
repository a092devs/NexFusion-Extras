package app.fblite.extension.hideads544

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The feed's sponsored label parser, ported unchanged from facebook-lite-morphe. */
class SponsoredPostsLabelTest {
    @Test
    fun `sponsored labels are recognised after markup cleanup`() {
        for (label in listOf(
            "Sponsored",
            "sponsored",
            "Sponsored · Paid for by Acme",
            "Ad",
            "Advertisement",
            // Facebook Lite style markup: a backslash followed by one control character.
            "\\\u0003Sponsored\\\u0001",
            "patrocinado",
            "Được tài trợ",
        )) {
            assertTrue(SponsoredPosts.isLabel(label), "expected a label: $label")
        }
    }

    @Test
    fun `ordinary texts and lowercase ad are not labels`() {
        for (text in listOf(
            "ad",
            "Sponsored by Nike",
            "hello world",
            "Add a comment...",
            "",
            null,
        )) {
            assertFalse(SponsoredPosts.isLabel(text), "not a label: ${text ?: "null"}")
        }
    }
}
