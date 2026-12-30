// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.chesscom.runtime.settings;

import android.app.Activity;
import android.content.SharedPreferences;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.Features;
import io.github.a092devs.nexfusion.extras.chesscom.runtime.UiKit;

/**
 * The welcome screens open once per patch version, the first time chess.com's Home shows after
 * installing or updating to a new NexFusion Patches release.
 */
public final class Welcome {
    private static final String HOME_SCREEN = "com.chess.home.HomeActivity";
    private static final String SHOWN_PREFIX = "welcome_shown_";

    private Welcome() {}

    public static void onScreenShown(Activity activity) {
        // Disabled in NexFusion Extras: users configure patches from NexFusion Manager.
    }
}
