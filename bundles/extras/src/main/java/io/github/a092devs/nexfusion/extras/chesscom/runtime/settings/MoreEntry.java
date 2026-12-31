// Ported from Showshin/Showshin-Patches (GPL-3.0).
// https://github.com/Showshin/Showshin-Patches
// Modified by a092devs for NexFusion Extras, December 2026.

package io.github.a092devs.nexfusion.extras.chesscom.runtime.settings;

import android.content.Context;

import java.lang.reflect.Constructor;
import java.util.ArrayList;
import java.util.List;

import io.github.a092devs.nexfusion.extras.chesscom.runtime.Utils;

/**
 * The NexFusion Patches row atop the More tab. The patch adds a SHOWSHIN_PATCHES More key (title and icon
 * from {@link #titleRes()} and {@link #iconRes()}), puts the row first and sends its taps here.
 */
public final class MoreEntry {
    public static final String KEY = "SHOWSHIN_PATCHES";
    private static final String KEY_CLASS = "com.chess.home.more.MoreMenuItemKey";
    private static final String ROW_PRINT = "MoreMenuItemUiModel(";

    private static Object key;
    private static boolean looked;

    private MoreEntry() {}

    /** The row's title: the "NexFusion Patches" string the patch adds. */
    public static int titleRes() {
        int id = Utils.resourceId("morphe_settings_title", "string");
        return id != 0 ? id : android.R.string.untitled;
    }

    /** The row's icon: the glowing sparkle the patch adds. */
    public static int iconRes() {
        int id = Utils.resourceId("morphe_patches_icon", "drawable");
        return id != 0 ? id : android.R.drawable.ic_menu_preferences;
    }

    public static void setTargetKey(Object targetKey) {
        key = targetKey;
        looked = true;
    }

    /** The SHOWSHIN_PATCHES key, or null when the patch could not add it. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    static Object key() {
        if (!looked) {
            looked = true;
            try {
                key = Enum.valueOf((Class) Class.forName(KEY_CLASS), KEY);
            } catch (Throwable throwable) {
                key = null;
            }
        }
        return key;
    }

    /** The More list (MoreMenuUiState items), with our row first. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static List items(List items) {
        if (items == null || items.isEmpty()) return items;
        try {
            Object ourKey = key();
            if (ourKey == null) return items;
            String targetName = ourKey instanceof Enum ? ((Enum<?>) ourKey).name() : KEY;
            Class<?> rowClass = null;
            List result = new ArrayList(items.size() + 1);
            for (Object item : items) {
                String printed = String.valueOf(item);
                if (rowClass == null && printed.startsWith(ROW_PRINT)) rowClass = item.getClass();
                if (!printed.startsWith(ROW_PRINT + "key=" + targetName + ",")) {
                    result.add(item);
                }
            }
            if (rowClass == null) return items;
            Object row = row(rowClass, ourKey);
            if (row != null) {
                result.add(0, row);
                return result;
            }
        } catch (Throwable throwable) {
            Utils.logError("Could not add the NexFusion Patches row", throwable);
        }
        return items;
    }

    /**
     * The model's row for the key. 4.10.18 has the plain constructor (key, enabled, badge,
     * chipData, imageUrl); 4.10.23 keeps only Kotlin's synthetic one, whose last parameter is the
     * default mask, so the extra fields are filled from its defaults.
     */
    private static Object row(Class<?> rowClass, Object key) {
        Constructor<?> masked = null;
        for (Constructor<?> constructor : rowClass.getConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            if (types.length < 3 || types[0] != key.getClass() || types[1] != boolean.class) continue;
            boolean hasMask = types.length >= 4 && types[types.length - 1] == int.class;
            if (!hasMask) {
                Object[] args = new Object[types.length];
                args[0] = key;
                args[1] = true;
                for (int i = 2; i < types.length; i++) {
                    if (types[i].isPrimitive()) throw new IllegalArgumentException("Unexpected row field");
                    args[i] = null;
                }
                try {
                    return constructor.newInstance(args);
                } catch (Throwable throwable) {
                    Utils.logError("Could not build the NexFusion Patches row", throwable);
                }
            } else {
                masked = constructor;
            }
        }
        if (masked == null) return null;
        Class<?>[] types = masked.getParameterTypes();
        int end = types.length - 1;
        Object[] args = new Object[types.length];
        args[0] = key;
        args[1] = true;
        int defaults = 0;
        for (int i = 2; i < end; i++) {
            // A primitive field cannot take null; its zero is what the model's own rows use.
            args[i] = java.lang.reflect.Array.get(java.lang.reflect.Array.newInstance(types[i], 1), 0);
            if (!types[i].isPrimitive()) defaults |= 1 << i;
        }
        args[end] = defaults;
        try {
            return masked.newInstance(args);
        } catch (Throwable throwable) {
            Utils.logError("Could not build the NexFusion Patches row", throwable);
            return null;
        }
    }

    /** A tapped More row; true when it was ours. */
    public static boolean onClick(Object clickedKey) {
        Object ourKey = key();
        if (clickedKey == null || (clickedKey != ourKey && (!(clickedKey instanceof Enum) || !KEY.equals(((Enum<?>) clickedKey).name())))) {
            return false;
        }
        Context context = Utils.resumedActivity();
        if (context == null) context = Utils.context();
        if (context == null) return true;
        ChessComSettingsActivity.show(context, null);
        return true;
    }
}
