// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.chesscom.runtime;

import android.app.Activity;
import android.app.Application;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

/**
 * A screen in a full-screen dialog over the activity in front. A root mount bind-mounts the
 * patched APK over the stock app, but Android keeps the manifest it parsed from the stock APK, so
 * an activity a patch adds is never declared and cannot be started there; a dialog needs no entry
 * in the manifest. The dialog goes away together with the activity under it.
 */
public abstract class OverlayDialog extends Dialog {
    private final Activity owner;
    private Application.ActivityLifecycleCallbacks lifecycle;

    protected OverlayDialog(Activity owner) {
        super(owner, android.R.style.Theme_Material_Dialog_NoActionBar);
        this.owner = owner;
        requestWindowFeature(Window.FEATURE_NO_TITLE);
    }

    /** Shows the content inside a NexFusion-style rounded, padded popup card over the activity. */
    protected void showFullScreen(View content) {
        FrameLayout wrapper = new FrameLayout(owner);
        int padH = Utils.dp(16);
        int padV = Utils.dp(24);
        wrapper.setPadding(padH, padV, padH, padV);

        FrameLayout card = new FrameLayout(owner);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(UiKit.bg());
        bg.setCornerRadius(Utils.dp(24));
        bg.setStroke(Utils.dp(1), UiKit.line());
        card.setBackground(bg);
        card.setClipToOutline(true);
        card.setPadding(0, Utils.dp(4), 0, Utils.dp(4));
        card.addView(content, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        FrameLayout.LayoutParams cardLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER);
        wrapper.addView(card, cardLp);

        Window window = getWindow();
        if (window != null) {
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            window.setDimAmount(0.65f);
            window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        setContentView(wrapper);
        watchOwner();
        show();
    }

    /** Dismisses the dialog when the activity it is shown over goes away. */
    private void watchOwner() {
        lifecycle = new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) {}
            @Override public void onActivityStarted(Activity activity) {}
            @Override public void onActivityResumed(Activity activity) {}
            @Override public void onActivityPaused(Activity activity) {}
            @Override public void onActivityStopped(Activity activity) {}
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) {}
            @Override public void onActivityDestroyed(Activity activity) {
                if (activity == owner) dismiss();
            }
        };
        owner.getApplication().registerActivityLifecycleCallbacks(lifecycle);
    }

    @Override
    public void dismiss() {
        if (lifecycle != null) {
            owner.getApplication().unregisterActivityLifecycleCallbacks(lifecycle);
            lifecycle = null;
        }
        onDismissed();
        if (!isShowing()) return;
        try {
            super.dismiss();
        } catch (Throwable throwable) {
            Utils.logError("Could not dismiss a screen", throwable);
        }
    }

    /** The screen's own cleanup; the window goes after this. */
    protected void onDismissed() {}
}
