package io.github.a092devs.nexfusion.extras.facebooklite

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Pure-JVM checks of the runtime decisions (the Android hook bodies are verified on device). */
class FacebookLiteRuntimeLogicTest {
    @Test
    fun `null or failed glyph renders fall back to the original A03`() {
        assertNull(glyphOrFallback { null })
        assertNull(glyphOrFallback { throw IllegalStateException("reflection failed") })
        val glyph = Any()
        assertTrue(glyphOrFallback { glyph } === glyph)
    }

    @Test
    fun `only http links to in-app browser activities are redirected`() {
        val browsers = listOf(
            "com.facebook.browser.lite.BrowserLiteInMainProcessActivity",
            "com.facebook.lite.inappbrowser.common.BrowserLiteProxyActivity",
            "com.facebook.browser.lite.BrowserLiteActivity",
            "com.facebook.lite.inappbrowser.activity.FBLiteBrowserLiteInMainProcessActivity",
            "com.facebook.lite.inappbrowser.activity.FBLiteBrowserLiteActivity",
        )
        for (cls in browsers) {
            assertTrue(FacebookLiteRuntime.isInAppBrowserRedirect("https://example.com/a", cls), cls)
            assertTrue(FacebookLiteRuntime.isInAppBrowserRedirect("HTTP://example.com/a", cls), cls)
        }
        assertFalse(FacebookLiteRuntime.isInAppBrowserRedirect("https://example.com", "com.facebook.lite.MainActivity"))
        assertFalse(FacebookLiteRuntime.isInAppBrowserRedirect("fb://profile/1", browsers[0]))
        assertFalse(FacebookLiteRuntime.isInAppBrowserRedirect("javascript:alert(1)", browsers[0]))
        assertFalse(FacebookLiteRuntime.isInAppBrowserRedirect(null, browsers[0]))
        assertFalse(FacebookLiteRuntime.isInAppBrowserRedirect("https://example.com", null))
    }

    @Test
    fun `settings shortcut is recognised by action or extra`() {
        assertTrue(FacebookLiteRuntime.isSettingsLaunchIntent("io.github.a092devs.nexfusion.extras.facebooklite.OPEN_SETTINGS", false))
        assertTrue(FacebookLiteRuntime.isSettingsLaunchIntent("android.intent.action.MAIN", true))
        assertFalse(FacebookLiteRuntime.isSettingsLaunchIntent("android.intent.action.MAIN", false))
        assertFalse(FacebookLiteRuntime.isSettingsLaunchIntent(null, false))
    }

    @Test
    fun `font cleanup restores fonts only when the named blocking patch did not run`() {
        // Cleanup is posted to the main looper; the deferred named patches run first.
        // Phase 1 (heavy startup): the internal patch is applied before the named one.
        val state = FontBlockState()
        // Phase 2: the named "Use system font" patch runs and marks the state (if it is selected).
        state.markBlockRequested()
        // Phase 3: the posted cleanup check runs after that.
        assertFalse(state.shouldRestoreBlockedFonts())

        // When the patch is not selected the mark never happens and cleanup restores the font slots.
        val unselected = FontBlockState()
        assertTrue(unselected.shouldRestoreBlockedFonts())
    }
}
