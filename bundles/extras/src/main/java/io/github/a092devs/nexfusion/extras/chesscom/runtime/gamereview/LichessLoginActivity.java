// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.chesscom.runtime.gamereview;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.Utils;

/** Lichess's own login page, shown once so Lichess reviews can use the user's Lichess account. */
public final class LichessLoginActivity extends Activity {
    private LichessLoginScreen screen;

    /** Opens the login page: its own screen on a normal install, a dialog on a root mount. */
    public static boolean show(Activity context) {
        if (context == null) return false;
        try {
            context.startActivity(new Intent(context, LichessLoginActivity.class));
            return true;
        } catch (Throwable throwable) {
            Utils.logError("The app's manifest has no " + LichessLoginActivity.class.getName()
                + "; showing the login in a dialog", throwable);
            return LichessLoginDialog.show(context);
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        screen = new LichessLoginScreen(this);
        screen.onClose(this::finish);
        getWindow().setStatusBarColor(screen.background());
        getWindow().setNavigationBarColor(screen.background());
        setContentView(screen.create());
    }

    @Override
    protected void onDestroy() {
        screen.destroy();
        super.onDestroy();
    }
}
