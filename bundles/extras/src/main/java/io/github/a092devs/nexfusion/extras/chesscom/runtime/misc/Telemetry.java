// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.chesscom.runtime.misc;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.Features;

/** Runtime toggle for blocking background analytics and telemetry SDKs. */
public final class Telemetry {
    private Telemetry() {}

    public static boolean blocked() {
        return Features.telemetryPatched() && Features.isEnabled(Features.DISABLE_TELEMETRY);
    }

    public static boolean allowCollection(boolean original) {
        return !blocked() && original;
    }

    public static Boolean allowCollectionObj(Boolean original) {
        return blocked() ? Boolean.FALSE : original;
    }
}
