// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

/*
 * Copyright 2026 PrathxmOp
 * https://github.com/PrathxmOp/Prathxm-Patches
 *
 * Ported into Noam's chess.com patches (GPL-3.0).
 */

package io.github.a092devs.nexfusion.extras.chesscom.runtime.coach;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.Features;

/** Play Coach's one-free-game-per-day quota never runs out, and playing one is not reported. */
public final class Coach {
    private Coach() {}

    public static boolean enabled() {
        return Features.unlimitedCoachPatched() && Features.isEnabled(Features.UNLIMITED_COACH);
    }
}
