// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.chesscom.runtime.gamereview;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.window.OnBackInvokedDispatcher;

import androidx.annotation.RequiresApi;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.OverlayDialog;
import io.github.a092devs.nexfusion.extras.chesscom.runtime.UiKit;
import io.github.a092devs.nexfusion.extras.chesscom.runtime.Utils;
import io.github.a092devs.nexfusion.extras.chesscom.runtime.misc.Network;
import io.github.a092devs.nexfusion.extras.chesscom.runtime.settings.Strings;
import io.github.a092devs.nexfusion.extras.chesscom.runtime.theme.Accent;

/**
 * An in-app browser for Lichess, for Lichess reviews without a Lichess account. The game is
 * imported (no account needed) and its page opens here, where Lichess's analysis board looks at
 * it; if the import fails, the analysis board opens with the PGN in its address.
 */
public final class LichessActivity extends Activity {
    private static final String EXTRA_PGN = "morphe_pgn";

    static void open(Context context, String pgn) {
        if (context == null) return;
        Intent intent = new Intent(context, LichessActivity.class).putExtra(EXTRA_PGN, pgn);
        if (!(context instanceof Activity)) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (Throwable throwable) {
            Utils.logError("The app's manifest has no " + LichessActivity.class.getName()
                + "; showing Lichess in a dialog", throwable);
            Activity activity = context instanceof Activity ? (Activity) context : Utils.topActivity();
            if (activity != null && !activity.isFinishing() && !activity.isDestroyed()) {
                new LichessDialog(activity, pgn).open();
            } else {
                Utils.toast("Could not open Lichess");
            }
        }
    }

    private static final class LichessDialog extends OverlayDialog {
        private final String pgn;
        private WebView dialogWeb;

        LichessDialog(Activity activity, String pgn) {
            super(activity);
            this.pgn = pgn;
        }

        void open() {
            Context ctx = getContext();
            int bg = UiKit.bg();
            int barBg = UiKit.surface();

            LinearLayout root = new LinearLayout(ctx);
            root.setOrientation(LinearLayout.VERTICAL);
            root.setBackgroundColor(bg);

            LinearLayout bar = new LinearLayout(ctx);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setBackgroundColor(barBg);
            bar.setPadding(Utils.dp(12), Utils.dp(8), Utils.dp(12), Utils.dp(8));
            bar.addView(UiKit.backButton(ctx, this::dismiss));

            TextView title = new TextView(ctx);
            title.setText("Lichess");
            title.setTextColor(TEXT);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            tp.setMarginStart(Utils.dp(10));
            bar.addView(title, tp);
            root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

            ProgressBar prog = new ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal);
            prog.setIndeterminate(true);
            prog.setIndeterminateTintList(ColorStateList.valueOf(Accent.current() | 0xFF000000));
            root.addView(prog, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Utils.dp(2)));

            FrameLayout content = new FrameLayout(ctx);
            dialogWeb = new WebView(ctx);
            dialogWeb.setBackgroundColor(bg);
            WebSettings settings = dialogWeb.getSettings();
            settings.setJavaScriptEnabled(true);
            settings.setDomStorageEnabled(true);
            dialogWeb.setWebViewClient(new WebViewClient() {
                @Override
                public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    Uri uri = request.getUrl();
                    String host = uri.getHost();
                    if (host != null && (host.equals("lichess.org") || host.endsWith(".lichess.org"))) return false;
                    try { ctx.startActivity(new Intent(Intent.ACTION_VIEW, uri)); } catch (Throwable ignored) {}
                    return true;
                }
            });
            dialogWeb.setWebChromeClient(new WebChromeClient() {
                @Override
                public void onProgressChanged(WebView view, int newProgress) {
                    prog.setIndeterminate(false);
                    prog.setProgress(newProgress);
                    prog.setVisibility(newProgress >= 100 ? View.INVISIBLE : View.VISIBLE);
                }
            });
            content.addView(dialogWeb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TextView st = new TextView(ctx);
            st.setText(pgn == null ? Strings.t("No game to review") : Strings.t("Importing your game to Lichess…"));
            st.setTextColor(TEXT_SECONDARY);
            st.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            st.setGravity(Gravity.CENTER);
            content.addView(st, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

            showFullScreen(root);
            if (pgn != null) {
                new Thread(() -> {
                    String url = importGame(pgn);
                    root.post(() -> {
                        if (dialogWeb == null) return;
                        st.setVisibility(View.GONE);
                        dialogWeb.loadUrl(url);
                    });
                }, "LichessImportDialog").start();
            } else {
                prog.setVisibility(View.INVISIBLE);
            }
        }

        @Override
        protected void onDismissed() {
            if (dialogWeb != null) {
                dialogWeb.destroy();
                dialogWeb = null;
            }
        }
    }

    private static final int TEXT = UiKit.TEXT;
    private static final int TEXT_SECONDARY = UiKit.MUTED;

    private WebView web;
    private ProgressBar progress;
    private TextView status;
    private String pageUrl;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        String pgn = getIntent().getStringExtra(EXTRA_PGN);
        int bg = UiKit.bg();
        int barBg = UiKit.surface();
        getWindow().setStatusBarColor(barBg);
        getWindow().setNavigationBarColor(bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(bg);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(barBg);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        bar.addView(UiKit.backButton(this, this::finish));

        ImageView logo = UiKit.glyph(this, "morphe_logo_lichess", 0);
        if (logo != null) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(22), dp(22));
            lp.setMarginStart(dp(10));
            bar.addView(logo, lp);
        }

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = text("Lichess", 15, TEXT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        titles.addView(title);
        TextView sub = text(Strings.t("Game Review with Lichess"), 11, TEXT_SECONDARY);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(sub);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        tp.setMarginStart(dp(10));
        tp.setMarginEnd(dp(8));
        bar.addView(titles, tp);

        TextView browser = text(Strings.t("Open in browser"), 12, TEXT);
        browser.setTypeface(Typeface.DEFAULT_BOLD);
        browser.setPadding(dp(11), dp(7), dp(11), dp(7));
        browser.setBackground(UiKit.ripple(this, UiKit.elevated(), 10, UiKit.line()));
        browser.setOnClickListener(view -> {
            if (pageUrl != null) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(pageUrl)));
        });
        bar.addView(browser);
        root.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        progress.setProgressTintList(ColorStateList.valueOf(Accent.current() | 0xFF000000));
        progress.setIndeterminateTintList(ColorStateList.valueOf(Accent.current() | 0xFF000000));
        root.addView(progress, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2)));

        FrameLayout content = new FrameLayout(this);
        web = new WebView(this);
        web.setBackgroundColor(bg);
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String host = uri.getHost();
                if (host != null && (host.equals("lichess.org") || host.endsWith(".lichess.org"))) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (Throwable ignored) {
                    // No browser for it.
                }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                pageUrl = url;
            }

            // Android ended the page's renderer (it does when memory runs low): the screen opens again,
            // instead of the WebView taking the whole app down with it.
            @RequiresApi(26)
            @Override
            public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
                view.destroy();
                web = null;
                finish();
                if (pgn != null) open(LichessActivity.this, pgn);
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                progress.setIndeterminate(false);
                progress.setProgress(newProgress);
                progress.setVisibility(newProgress >= 100 ? View.INVISIBLE : View.VISIBLE);
            }
        });
        content.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));
        status = text(Strings.t("Importing your game to Lichess…"), 15, TEXT_SECONDARY);
        status.setGravity(Gravity.CENTER);
        content.addView(status, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT));
        root.addView(content, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.setOnApplyWindowInsetsListener((view, insets) -> {
            int top, bottom;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets bars = insets.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                top = bars.top;
                bottom = bars.bottom;
            } else {
                top = insets.getSystemWindowInsetTop();
                bottom = insets.getSystemWindowInsetBottom();
            }
            bar.setPadding(dp(12), top + dp(8), dp(12), dp(8));
            content.setPadding(0, 0, 0, bottom);
            return insets;
        });
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        }

        if (savedInstanceState != null) {
            web.restoreState(savedInstanceState);
            status.setVisibility(View.GONE);
            return;
        }
        if (pgn == null) {
            status.setText(Strings.t("No game to review"));
            progress.setVisibility(View.INVISIBLE);
            return;
        }
        Thread importer = new Thread(() -> {
            String url = importGame(pgn);
            runOnUiThread(() -> {
                if (isFinishing() || web == null) return;
                status.setVisibility(View.GONE);
                pageUrl = url;
                web.loadUrl(url);
            });
        }, "LichessImport");
        importer.start();
    }

    /** The imported game's page, or the analysis board with the PGN when the import fails. */
    private static String importGame(String pgn) {
        try {
            HttpURLConnection connection = Network.openConnection("https://lichess.org/api/import");
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10_000);
            connection.setReadTimeout(20_000);
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            connection.setRequestProperty("Accept", "application/json");
            try (OutputStream out = connection.getOutputStream()) {
                out.write(("pgn=" + URLEncoder.encode(pgn, "UTF-8")).getBytes("UTF-8"));
            }
            try {
                if (connection.getResponseCode() == HttpURLConnection.HTTP_OK) {
                    try (InputStream in = connection.getInputStream()) {
                        ByteArrayOutputStream body = new ByteArrayOutputStream();
                        byte[] buffer = new byte[8192];
                        for (int read; (read = in.read(buffer)) != -1; ) body.write(buffer, 0, read);
                        String url = new JSONObject(body.toString("UTF-8")).optString("url", null);
                        if (url != null && url.startsWith("https://lichess.org/")) return url;
                    }
                } else {
                    Utils.log("Lichess import answered " + connection.getResponseCode());
                }
            } finally {
                connection.disconnect();
            }
        } catch (Throwable throwable) {
            Utils.logError("Lichess import failed", throwable);
        }
        return "https://lichess.org/analysis/pgn/" + Uri.encode(pgn);
    }

    /** Back walks Lichess's own pages first, then closes this screen. */
    private void back() {
        if (web != null && web.canGoBack()) web.goBack();
        else finish();
    }

    @SuppressLint("GestureBackNavigation")
    @Override
    public void onBackPressed() {
        back();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (web != null) web.saveState(outState);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }

    private TextView text(String value, int sp, int color) {
        TextView text = new TextView(this);
        text.setText(value);
        text.setTextColor(color);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        return text;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
