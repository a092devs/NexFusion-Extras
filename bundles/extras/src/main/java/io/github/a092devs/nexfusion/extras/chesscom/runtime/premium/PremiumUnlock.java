// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.chesscom.runtime.premium;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.Features;

/** The account's premium tier, as the app's own session check sees it. */
public final class PremiumUnlock {
    private PremiumUnlock() {}

    public static boolean enabled() {
        return Features.premiumUnlockPatched() && Features.isEnabled(Features.PREMIUM_UNLOCK);
    }
}
