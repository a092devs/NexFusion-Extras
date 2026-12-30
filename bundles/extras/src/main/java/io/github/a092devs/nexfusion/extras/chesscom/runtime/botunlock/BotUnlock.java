// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

/*
 * Copyright 2026 PrathxmOp
 * https://github.com/PrathxmOp/Prathxm-Patches
 *
 * Ported into Noam's chess.com patches (GPL-3.0).
 */

package io.github.a092devs.nexfusion.extras.chesscom.runtime.botunlock;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.Features;

/** Versus Bots: every bot, including ones only Premium members may play, can be played. */
public final class BotUnlock {
    private BotUnlock() {}

    public static boolean enabled() {
        return Features.botUnlockPatched() && Features.isEnabled(Features.BOT_UNLOCK);
    }
}
