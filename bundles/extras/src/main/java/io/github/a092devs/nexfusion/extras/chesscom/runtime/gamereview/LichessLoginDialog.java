// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.chesscom.runtime.gamereview;

import android.app.Activity;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.OverlayDialog;
import io.github.a092devs.nexfusion.extras.chesscom.runtime.Utils;

/** Lichess's login page in a dialog, for a root mount, where no new activity can be started. */
final class LichessLoginDialog extends OverlayDialog {
    private LichessLoginScreen screen;

    private LichessLoginDialog(Activity activity) {
        super(activity);
    }

    static boolean show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return false;
        try {
            new LichessLoginDialog(activity).open();
            return true;
        } catch (Throwable throwable) {
            Utils.logError("Could not show the Lichess login dialog", throwable);
            return false;
        }
    }

    private void open() {
        screen = new LichessLoginScreen(getContext());
        screen.onClose(this::dismiss);
        showFullScreen(screen.create());
    }

    @Override
    protected void onDismissed() {
        if (screen != null) {
            screen.destroy();
            screen = null;
        }
    }
}
