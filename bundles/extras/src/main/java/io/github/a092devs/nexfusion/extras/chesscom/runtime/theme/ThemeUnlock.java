// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

/*
 * Adapted from hyzor-morphe-patches (GPL-3.0)
 * https://github.com/hyzor/hyzor-morphe-patches
 */

package io.github.a092devs.nexfusion.extras.chesscom.runtime.theme;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.Features;

/** Whether a theme item's lock flag should be ignored (board themes, piece sets, sound sets). */
public final class ThemeUnlock {
    private ThemeUnlock() {}

    public static boolean unlocked(boolean original) {
        return original || (Features.themeUnlockPatched() && Features.isEnabled(Features.THEME_UNLOCK));
    }
}
