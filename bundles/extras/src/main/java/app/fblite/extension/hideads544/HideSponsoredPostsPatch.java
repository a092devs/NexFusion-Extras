package app.fblite.extension.hideads544;

import android.app.Application;
import android.content.Context;

/**
 * Entry point of the ported hide-ads extension, called from the NexFusion patch.
 *
 * The Morphe build injected loadDecoder/installReels into Application.attachBaseContext and
 * shadowed X.155 with a replacement class loaded from the primary dex. NexFusion cannot add a
 * class to the app, so the Kotlin patch hooks X.155.A02 itself instead (see
 * FacebookLiteRuntime.hookPropsDecoder) and calls afterDecode after each decoded container.
 */
public final class HideSponsoredPostsPatch {
    private HideSponsoredPostsPatch() {
    }

    public static void init(Context context, Application application) {
        AdLog.init(context);
        SponsoredReels.install(application);
    }
}
