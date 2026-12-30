package app.fblite.extension.feedfont;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.SparseIntArray;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.text.Normalizer;
import java.util.WeakHashMap;

import app.fblite.extension.Host;

/**
 * NexFusion runtime port of the Morphe "Use system font in feed" replacement for Facebook Lite's
 * server glyph rasterizer X.0eI (544.0.0.11.106).
 *
 * The Morphe extension ships a class named X.0eI in the primary dex that shadows the app's
 * rasterizer. NexFusion cannot add a class to the app, so instead the helper is attached to each
 * X.0eI instance by a constructor hook and the A03 hook returns the glyph the shadow class used
 * to draw. The algorithm is the same as the upstream X.$0eI class; only the access to the app's
 * atlas classes (X.0e3, X.17Y, X.17a, X.17b, X.0eJ, X.0Dp) goes through reflection, because
 * those classes are not in the bundle's class loader.
 *
 * Icons (private use characters), color glyphs, wide non-letter punctuation, and characters the
 * system font lacks still go to the app's own rasterizer (a second copy of X.0eI loaded from the
 * secondary dex, see OriginalRasterizer).
 */
public final class SystemRasterizer {
    /** The server font is Roboto with an em of about 0.755 x the glyph box height. */
    private static final float ROBOTO_EM_PER_BOX_HEIGHT = 0.755f;

    /** Stock Roboto calibration characters and their exact advance/em ratios (Regular and Bold). */
    private static final String CALIB_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    private static final float[] ROBOTO_REGULAR_ADV = {
            0.5439f, 0.5610f, 0.5234f, 0.5640f, 0.5298f, 0.3472f, 0.5610f, 0.5508f, 0.2427f, 0.2388f,
            0.5068f, 0.2427f, 0.8765f, 0.5518f, 0.5703f, 0.5610f, 0.5684f, 0.3384f, 0.5156f, 0.3267f,
            0.5513f, 0.4844f, 0.7515f, 0.4956f, 0.4731f, 0.4956f, 0.6523f, 0.6226f, 0.6509f, 0.6558f,
            0.5684f, 0.5527f, 0.6812f, 0.7129f, 0.2720f, 0.5518f, 0.6270f, 0.5381f, 0.8730f, 0.7129f,
            0.6875f, 0.6309f, 0.6875f, 0.6157f, 0.5933f, 0.5967f, 0.6484f, 0.6362f, 0.8872f, 0.6270f,
            0.6006f, 0.5986f, 0.5615f, 0.5615f, 0.5615f, 0.5615f, 0.5615f, 0.5615f, 0.5615f, 0.5615f,
            0.5615f, 0.5615f,
    };

    private static final float[] ROBOTO_BOLD_ADV = {
            0.5361f, 0.5630f, 0.5215f, 0.5635f, 0.5405f, 0.3584f, 0.5708f, 0.5596f, 0.2651f, 0.2598f,
            0.5342f, 0.2651f, 0.8657f, 0.5601f, 0.5654f, 0.5630f, 0.5649f, 0.3647f, 0.5142f, 0.3379f,
            0.5596f, 0.5054f, 0.7349f, 0.5088f, 0.5020f, 0.5088f, 0.6729f, 0.6382f, 0.6543f, 0.6499f,
            0.5625f, 0.5479f, 0.6812f, 0.7065f, 0.2915f, 0.5586f, 0.6348f, 0.5415f, 0.8760f, 0.7061f,
            0.6904f, 0.6450f, 0.6904f, 0.6382f, 0.6147f, 0.6187f, 0.6582f, 0.6538f, 0.8745f, 0.6353f,
            0.6182f, 0.6060f, 0.5737f, 0.5737f, 0.5737f, 0.5737f, 0.5737f, 0.5737f, 0.5737f, 0.5737f,
            0.5737f, 0.5737f,
    };

    /** Share of calibration characters whose ink should fit their Roboto box without horizontal scaling. */
    private static final float FIT_SHARE = 0.90f;

    private static float regularEmPerBoxHeight = -1;
    private static float boldEmPerBoxHeight = -1;
    private static int croppedLogged;

    /** Below this horizontal squeeze the server's own glyph is used for non-letter/non-digit characters. */
    private static final float MIN_SCALE_X = 0.8f;

    /** Minimum horizontal scale on narrow cells so vertical stems do not look crushed. */
    private static final float MIN_NARROW_SCALE_X = 0.82f;
    private static final SparseIntArray COLOR_GLYPHS = new SparseIntArray();

    /** Per-instance state of the app's X.0eI objects. */
    private static final WeakHashMap<Object, State> STATES = new WeakHashMap<>();

    /** Resolved app classes and members, filled on first use through the app's class loader. */
    private static boolean resolved;
    private static Class<?> atlasClass, slotClass, glyphClass, dpClass, pageClass;
    private static Constructor<?> atlasCtor, glyphCtor;
    private static Method allocSlot, pageOf, dpLookup;
    private static Field pageCanvasField;
    private static Field slotLeftField, slotTopField, slotRightField, slotBottomField;

    private SystemRasterizer() {
    }

    // ---------------------------------------------------------------- hooked entry points

    /** Called by the constructor hook after an X.0eI instance was created. */
    public static void attach(Object instance, Object[] constructorArgs) {
        if (instance == null || constructorArgs == null || constructorArgs.length < 9) return;
        try {
            State state = new State(constructorArgs);
            synchronized (STATES) {
                STATES.put(instance, state);
            }
        } catch (Throwable t) {
            OriginalRasterizer.debug("Could not attach to X.0eI: " + t);
        }
    }

    /** Whether the instance was seen by the constructor hook and can be rendered here. */
    public static boolean canHandle(Object instance) {
        if (instance == null) return false;
        synchronized (STATES) {
            return STATES.containsKey(instance);
        }
    }

    /**
     * Called by the A03 hook; returns the glyph object ($17b), or null when the glyph has no box.
     * Throws when the replacement rendering itself fails, so the hook leaves the original A03 to run.
     */
    public static Object rasterize(Object instance, byte[] data, char c) {
        State state;
        synchronized (STATES) {
            state = STATES.get(instance);
        }
        if (state == null) throw new IllegalStateException("X.0eI instance was not attached");
        try {
            return state.rasterize(data, c);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    // ---------------------------------------------------------------- reflection helpers

    private static synchronized boolean resolve() {
        if (resolved) return true;
        try {
            ClassLoader app = Host.appClassLoader();
            atlasClass = Class.forName("X.17Y", false, app);
            slotClass = Class.forName("X.17a", false, app);
            glyphClass = Class.forName("X.17b", false, app);
            pageClass = Class.forName("X.0eJ", false, app);
            dpClass = Class.forName("X.0Dp", false, app);
            atlasCtor = atlasClass.getConstructor(int.class, int.class, boolean.class, int.class);
            glyphCtor = glyphClass.getConstructor(atlasClass, slotClass);
            allocSlot = atlasClass.getMethod("A01", int.class, int.class);
            pageOf = atlasClass.getMethod("A00");
            dpLookup = dpClass.getMethod("A01", int.class, int.class);
            pageCanvasField = findField(pageClass, "A04");
            pageCanvasField.setAccessible(true);
            slotLeftField = findField(slotClass, "A01");
            slotTopField = findField(slotClass, "A03");
            slotRightField = findField(slotClass, "A02");
            slotBottomField = findField(slotClass, "A00");
            for (Field f : new Field[] {slotLeftField, slotTopField, slotRightField, slotBottomField}) {
                f.setAccessible(true);
            }
            resolved = true;
        } catch (Throwable t) {
            OriginalRasterizer.debug("System rasterizer classes not resolved yet: " + t);
        }
        return resolved;
    }

    private static Field findField(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
                // Look in the superclass.
            }
        }
        throw new NoSuchFieldException(type.getName() + "." + name);
    }

    private static int dpA01(int key, int fallback) {
        try {
            return (Integer) dpLookup.invoke(null, key, fallback);
        } catch (Throwable t) {
            return fallback;
        }
    }

    // ---------------------------------------------------------------- calibration

    private static void measureInkBounds(Paint p, String text, Path path, RectF out, Rect fallback) {
        path.rewind();
        p.getTextPath(text, 0, text.length(), 0f, 0f, path);
        path.computeBounds(out, true);
        if (out.width() <= 0f) {
            p.getTextBounds(text, 0, text.length(), fallback);
            out.set(fallback);
        }
    }

    /**
     * Text size per box height for this device's system font (calibrated separately for Regular and
     * Bold against hardcoded stock Roboto advance widths so replacing /system/fonts/Roboto-* does
     * not defeat calibration).
     */
    private static synchronized float emPerBoxHeight(boolean bold) {
        float cached = bold ? boldEmPerBoxHeight : regularEmPerBoxHeight;
        if (cached > 0) return cached;
        float result = ROBOTO_EM_PER_BOX_HEIGHT;
        try {
            float[] robotoAdv = bold ? ROBOTO_BOLD_ADV : ROBOTO_REGULAR_ADV;
            Paint system = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
            system.setTypeface(Typeface.create(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL));
            system.setTextSize(100f);

            Path path = new Path();
            RectF out = new RectF();
            Rect fallback = new Rect();
            float[] ratios = new float[CALIB_CHARS.length()];
            int count = 0;
            for (int i = 0; i < CALIB_CHARS.length(); i++) {
                String c = CALIB_CHARS.substring(i, i + 1);
                measureInkBounds(system, c, path, out, fallback);
                float inkPerEm = out.width() / 100f;
                if (inkPerEm > 0f) ratios[count++] = robotoAdv[i] / inkPerEm;
            }
            if (count > 0) {
                java.util.Arrays.sort(ratios, 0, count);
                float ratio = ratios[(int) ((1f - FIT_SHARE) * (count - 1))];
                // Never larger than the server's size: a narrower font just gets a little more room.
                result = ROBOTO_EM_PER_BOX_HEIGHT * Math.min(1f, ratio);
                OriginalRasterizer.debug("System font (bold=" + bold + ") vs stock Roboto ratio " + ratio + ", em per box height " + result);
            }
        } catch (Throwable ignored) {
            // Keep the server's size (or regular calibration for bold).
            if (bold) result = emPerBoxHeight(false);
        }
        if (bold) boldEmPerBoxHeight = result;
        else regularEmPerBoxHeight = result;
        return result;
    }

    // ---------------------------------------------------------------- per-instance state

    private static final class State {
        final Object atlasHolder;
        final Object windowManager;
        final int boxHeight;
        final int underlineY;
        final boolean underline;
        final boolean bold;
        final float emScale;
        final Object[] args;
        final Object lock = new Object();
        final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        final Paint linePaint = new Paint();
        final Rect bounds = new Rect();
        final Path glyphPath = new Path();
        final RectF pathBounds = new RectF();
        final char[] one = new char[1];
        OriginalRasterizer original;

        // Members of the app's atlas holder and window manager, read once.
        Field atlasField;
        Field lockField;
        Field flagField;
        Field flagsStaticField;
        Field windowHeightFieldLocal;
        Field windowWidthFieldLocal;

        State(Object[] args) {
            this.args = args;
            this.atlasHolder = args[0];
            this.windowManager = args[1];
            this.boxHeight = ((Number) args[2]).intValue();
            this.underlineY = ((Number) args[5]).intValue();
            this.bold = Boolean.TRUE.equals(args[6]);
            this.underline = Boolean.TRUE.equals(args[8]);
            this.emScale = emPerBoxHeight(bold);

            // The atlas is an alpha mask, the app tints it when drawing.
            paint.setColor(0xFF000000);
            paint.setTypeface(Typeface.create(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL));
            linePaint.setColor(0xFF000000);
            linePaint.setStyle(Paint.Style.STROKE);
            linePaint.setStrokeWidth(Math.min(boxHeight / 18.0f, 3.0f));

            if (atlasHolder != null) {
                try {
                    atlasField = findField(atlasHolder.getClass(), "A00");
                    lockField = findField(atlasHolder.getClass(), "A02");
                    flagField = findField(atlasHolder.getClass(), "A03");
                    flagsStaticField = findField(atlasHolder.getClass(), "A04");
                    atlasField.setAccessible(true);
                    lockField.setAccessible(true);
                    flagField.setAccessible(true);
                    flagsStaticField.setAccessible(true);
                } catch (Throwable t) {
                    OriginalRasterizer.debug("Atlas holder fields not found: " + t);
                }
            }
            if (windowManager != null) {
                try {
                    windowHeightFieldLocal = findField(windowManager.getClass(), "A0G");
                    windowWidthFieldLocal = findField(windowManager.getClass(), "A0F");
                    windowHeightFieldLocal.setAccessible(true);
                    windowWidthFieldLocal.setAccessible(true);
                } catch (Throwable t) {
                    OriginalRasterizer.debug("Window size fields not found: " + t);
                }
            }
        }

        Object rasterize(byte[] data, char c) throws Exception {
            synchronized (lock) {
                if (data == null || data.length < 2) return null;

                // Header: type, width, [4 bytes if type 8]. Types 1, 3 and 6 are cropped boxes and go on with
                // big-endian shorts height and y offset, then left and right bearings: the app places the box
                // at x = pen + left bearing, y = line top + (line height - height) + y offset, and advances by
                // left bearing + width + right bearing. Type 2 boxes are the whole cell.
                int type = data[0];
                int width = data[1];
                int pos = type == 8 ? 6 : 2;
                int height = boxHeight;
                int offsetY = 0, leftBearing = 0, rightBearing = 0;
                if ((type == 1 || type == 3 || type == 6) && data.length >= pos + 6) {
                    height = (short) ((data[pos] << 8) | (data[pos + 1] & 0xFF));
                    offsetY = (short) ((data[pos + 2] << 8) | (data[pos + 3] & 0xFF));
                    leftBearing = data[pos + 4];
                    rightBearing = data[pos + 5];
                }
                if (width <= 0 || height <= 0) return null;
                if (type == 1 || type == 3 || type == 6) {
                    if (croppedLogged < 40) {
                        croppedLogged++;
                        OriginalRasterizer.debug("cropped glyph U+" + Integer.toHexString(c) + " '" + c + "' type=" + type
                                + " w=" + width + " h=" + height + " dy=" + offsetY + " bearings=" + leftBearing + "," + rightBearing
                                + " line=" + boxHeight);
                    }
                }

                int cellWidth = leftBearing + width + rightBearing;
                if (cellWidth <= 0) cellWidth = width;

                // Some glyphs are asked for by their data alone, with no character: only the app can draw those.
                if (c == 0) return rasterizeWithOriginal(data, c);

                String text = c == ' ' ? " " : drawableText(c);
                if (c != ' ' && !drawsWell(c, text, cellWidth)) {
                    // The callers do not cache null and ask again on the next draw, so a glyph the original
                    // could not draw yet shows up once it can, instead of a cached tofu box. If the original
                    // is gone for good, characters the system font has are still drawn with it.
                    Object glyph = rasterizeWithOriginal(data, c);
                    if (glyph != null || text == null || !OriginalRasterizer.unavailable()) return glyph;
                }

                if (!resolve() || atlasField == null || lockField == null) return null;

                Object atlas;
                Object slot;
                Object atlasLock = lockField.get(atlasHolder);
                synchronized (atlasLock != null ? atlasLock : this) {
                    atlas = atlasField.get(atlasHolder);
                    slot = atlas != null ? allocSlot.invoke(atlas, width, height) : null;
                    if (slot == null) {
                        // Same sizing as the original when the atlas is missing or full.
                        int wmHeight = windowHeightFieldLocal != null ? windowHeightFieldLocal.getInt(windowManager) : 0;
                        int wmWidth = windowWidthFieldLocal != null ? windowWidthFieldLocal.getInt(windowManager) : 0;
                        int side = Math.max(wmHeight, wmWidth);
                        int rows = (Math.min(dpA01(92, 8) * height, side) / height) * height;
                        Integer flags = (Integer) flagsStaticField.get(null);
                        boolean holderFlag = flagField != null && flagField.getBoolean(atlasHolder);
                        atlas = atlasCtor.newInstance(side, rows, holderFlag, flags != null ? flags : 0);
                        atlasField.set(atlasHolder, atlas);
                        slot = allocSlot.invoke(atlas, width, height);
                        if (slot == null) return null;
                    }
                }

                Canvas canvas = (Canvas) pageCanvasField.get(pageOf.invoke(atlas));
                if (canvas == null) return null;
                int left = slotLeftField.getInt(slot);
                int top = slotTopField.getInt(slot);
                int right = slotRightField.getInt(slot);
                int bottom = slotBottomField.getInt(slot);
                canvas.save();
                canvas.clipRect(left, top, right, bottom);
                canvas.drawColor(0, PorterDuff.Mode.CLEAR);
                if (c != ' ') drawChar(canvas, text, left, top, width, height, offsetY, leftBearing, rightBearing);
                if (underline) canvas.drawLine(left, top + underlineY, right, top + underlineY, linePaint);
                canvas.restore();
                return glyphCtor.newInstance(atlas, slot);
            }
        }

        /** Whether the system font draws c acceptably in a cell of this width. */
        private boolean drawsWell(char c, String text, int cellWidth) {
            if (text == null) return false;
            if (Character.isLetterOrDigit(c)) return true;
            if (c >= 0x80 && isColorGlyph(c)) return false;
            paint.setTextScaleX(1f);
            paint.setTextSize(boxHeight * emScale);
            measureInkBounds(paint, text, glyphPath, pathBounds, bounds);
            return pathBounds.width() * MIN_SCALE_X <= cellWidth;
        }

        /**
         * Returns the string to render for c in the system font, or null if the system font lacks it
         * (or it is a surrogate / private-use icon). Falls back to NFD decomposition for precomposed
         * letters that a font only supports via base + combining marks, where Paint.hasGlyph(singleChar)
         * returns false.
         */
        private String drawableText(char c) {
            // Icons use the private use area, and the server also maps some letters there (for example ĩ).
            if (Character.isSurrogate(c) || (c >= 0xE000 && c <= 0xF8FF)) return null;
            one[0] = c;
            String s = new String(one);
            if (paint.hasGlyph(s)) return s;
            if (Character.isLetter(c)) {
                String nfd = Normalizer.normalize(s, Normalizer.Form.NFD);
                if (nfd.length() > 1) {
                    boolean allSupported = true;
                    for (int i = 0; i < nfd.length(); i++) {
                        if (!paint.hasGlyph(nfd.substring(i, i + 1))) {
                            allSupported = false;
                            break;
                        }
                    }
                    if (allSupported) return nfd;
                }
            }
            return null;
        }

        private Object rasterizeWithOriginal(byte[] data, char c) {
            if (original == null) {
                original = OriginalRasterizer.create(args);
                if (original == null) return null;
            }
            return original.rasterize(data, c);
        }

        /**
         * Draws text as it would sit in its whole cell (advance x line height), shifted so that the part
         * inside the glyph's box lands in the atlas slot at (left, top). Uses float path ink bounds so
         * narrow letters keep natural proportions, and caps horizontal squeeze on narrow cells so stems
         * stay sturdy with slight horizontal padding between neighbors.
         */
        private void drawChar(Canvas canvas, String text, int left, int top, int width, int height,
                              int offsetY, int leftBearing, int rightBearing) {
            int cellWidth = leftBearing + width + rightBearing;
            if (cellWidth <= 0) cellWidth = width;
            paint.setTextScaleX(1f);
            paint.setTextSize(boxHeight * emScale);
            Paint.FontMetrics metrics = paint.getFontMetrics();
            float advance = paint.measureText(text);
            measureInkBounds(paint, text, glyphPath, pathBounds, bounds);
            float inkWidth = pathBounds.width();
            float x = (cellWidth - advance) / 2f;
            boolean trimmed = false;
            boolean needsInkFit = inkWidth > 0f
                    && (advance > cellWidth || x + pathBounds.left < 0f || x + pathBounds.right > cellWidth);
            if (needsInkFit) {
                if (inkWidth > cellWidth) {
                    float scaleX = cellWidth / inkWidth;
                    if (cellWidth < boxHeight * 0.45f && scaleX < MIN_NARROW_SCALE_X) {
                        scaleX = MIN_NARROW_SCALE_X;
                        trimmed = true;
                    }
                    paint.setTextScaleX(scaleX);
                    measureInkBounds(paint, text, glyphPath, pathBounds, bounds);
                    inkWidth = pathBounds.width();
                }
                x = (cellWidth - inkWidth) / 2f - pathBounds.left;
            }
            // Cell coordinates of the text, then of the box's top-left corner.
            float baseline = (boxHeight - (metrics.descent - metrics.ascent)) / 2f - metrics.ascent;
            float boxX = leftBearing;
            float boxY = boxHeight - height + offsetY;
            float drawX = left + x - boxX;
            float drawY = top + baseline - boxY;
            if (trimmed && leftBearing == 0 && rightBearing == 0 && width > 4 && inkWidth > width * 1.10f) {
                float pad = Math.max(1f, width * 0.10f);
                canvas.save();
                canvas.clipRect(left + pad, top, left + width - pad, top + height);
                canvas.drawText(text, drawX, drawY, paint);
                canvas.restore();
            } else {
                canvas.drawText(text, drawX, drawY, paint);
            }
        }
    }

    /** Draws c once into a small bitmap: text glyphs keep the black paint color, emoji have their own colors. */
    private static synchronized boolean isColorGlyph(char c) {
        int cached = COLOR_GLYPHS.get(c, -1);
        if (cached != -1) return cached == 1;
        boolean color = false;
        try {
            Bitmap bitmap = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888);
            Paint probe = new Paint(Paint.ANTI_ALIAS_FLAG);
            probe.setColor(0xFF000000);
            probe.setTypeface(Typeface.DEFAULT);
            probe.setTextSize(36);
            new Canvas(bitmap).drawText(String.valueOf(c), 4, 38, probe);
            int[] pixels = new int[48 * 48];
            bitmap.getPixels(pixels, 0, 48, 0, 0, 48, 48);
            bitmap.recycle();
            for (int pixel : pixels) {
                if ((pixel >>> 24) > 32 && ((pixel >> 16 & 0xFF) + (pixel >> 8 & 0xFF) + (pixel & 0xFF)) > 96) {
                    color = true;
                    break;
                }
            }
        } catch (Throwable ignored) {
            // Treat as text.
        }
        COLOR_GLYPHS.put(c, color ? 1 : 0);
        return color;
    }
}
