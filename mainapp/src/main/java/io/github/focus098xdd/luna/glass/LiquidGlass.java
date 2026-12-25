package io.github.focus098xdd.luna.glass;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * Apple-style "Liquid Glass" for Luna's own surfaces (dock, control center modules, context
 * menus, launchpad search, widget gallery): clear glass that bends what is behind it at the
 * edges (with a slight colour split), a 10% frost, saturation 1.2 and soft white inner glows
 * with faint dark inner shadows from the top, after a CSS glass-surface recipe. Drawn by {@link LiquidGlassDrawable} with an AGSL
 * shader, so it needs Android 13; it can be turned off in Luna Settings → Appearance, and
 * everything then keeps its flat translucent look.
 *
 * <p>Android can't sample what is behind a view, so each glass surface samples a
 * {@link Backdrop}: a small, blurred bitmap mapped to screen coordinates.
 * {@link #WALLPAPER} is Luna's wallpaper, cropped like the home wallpaper view (behind the
 * dock, menus); {@link #WALLPAPER_BLURRED} the same, blurred (launchpad); {@link #HOME_SNAPSHOT} is a picture of the home screen itself,
 * taken with {@link #snapshot} as the control center or widget gallery opens, with that
 * overlay's dim baked in, so their glass shows the real (blurred) icons behind it.
 */
public final class LiquidGlass {
    private static final String PREFS = "liquid_glass";
    private static final String KEY_ENABLED = "enabled";
    /** Width of a backdrop bitmap; small keeps the blur cheap and soft. */
    private static final int BACKDROP_WIDTH = 320;
    private static final int BLUR_RADIUS = 5;
    private static final int BLUR_PASSES = 3;

    /** A blurred picture of what lies behind some glass surfaces, in screen coordinates. */
    static final class Backdrop {
        private Bitmap bitmap;
        /** Bitmap pixels → screen pixels. */
        private final Matrix matrix = new Matrix();
        /** Average colour, for the glass tint to lean toward. */
        private int ambient = Color.GRAY;
        private int version;
        private final List<WeakReference<Drawable>> drawables = new ArrayList<>();

        /** The blurred picture, or null before one was set. */
        Bitmap bitmap() {
            return bitmap;
        }

        /** Maps bitmap pixels to screen pixels. */
        Matrix matrix() {
            return matrix;
        }

        /** The picture's average colour. */
        int ambient() {
            return ambient;
        }

        /** Changes whenever the picture changes, so shaders know to rebind it. */
        int version() {
            return version;
        }

        /** Replaces the picture and redraws every glass surface that samples it. */
        private void set(Bitmap newBitmap) {
            bitmap = newBitmap;
            ambient = average(newBitmap);
            version++;
            synchronized (drawables) {
                for (Iterator<WeakReference<Drawable>> it = drawables.iterator(); it.hasNext(); ) {
                    Drawable drawable = it.next().get();
                    if (drawable == null) {
                        it.remove();
                    } else {
                        drawable.invalidateSelf();
                    }
                }
            }
        }

        /** Remembers a glass drawable to redraw when the picture changes. */
        private void register(Drawable drawable) {
            synchronized (drawables) {
                drawables.add(new WeakReference<>(drawable));
            }
        }
    }

    static final Backdrop WALLPAPER = new Backdrop();
    public static final Backdrop WALLPAPER_BLURRED = new Backdrop();
    public static final Backdrop HOME_SNAPSHOT = new Backdrop();

    /** Static helpers only. */
    private LiquidGlass() { }

    /** True on Android 13+, where the glass shader can run. */
    public static boolean isSupported() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU;
    }

    /** The Liquid Glass switch in Luna Settings (on by default). */
    public static boolean isEnabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, true);
    }

    /** Saves the Liquid Glass switch. */
    public static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /**
     * Gives {@code view} a glass background sampling the wallpaper. See
     * {@link #apply(View, float, int, Backdrop, int)}.
     */
    public static boolean apply(View view, float radiusPx, int tintRes) {
        return apply(view, radiusPx, tintRes, WALLPAPER, Color.TRANSPARENT);
    }

    /**
     * Gives {@code view} a glass background with {@code radiusPx} corners (clamped to a pill),
     * tinted with {@code tintRes}, sampling {@code backdrop} under a {@code veil} colour (the
     * dim the surface sits on, if the backdrop doesn't include it). Its current background
     * stays as the fallback. Returns false (and changes nothing) when glass is off or
     * unsupported.
     */
    public static boolean apply(View view, float radiusPx, int tintRes, Backdrop backdrop, int veil) {
        if (view == null || !isSupported() || !isEnabled(view.getContext())) return false;
        LiquidGlassDrawable glass = new LiquidGlassDrawable(view, view.getBackground(), radiusPx,
                view.getContext().getColor(tintRes), backdrop, veil);
        view.setBackground(glass);
        backdrop.register(glass);
        return true;
    }

    /**
     * The wallpaper the home screen shows ({@code null} = flat {@code fallbackColor}) and the
     * screen-space rectangle its view covers, cropped centre like {@code centerCrop}. Fills
     * {@link #WALLPAPER} (sharp: the home wallpaper is sharp, so the glass over it is clear)
     * and {@link #WALLPAPER_BLURRED} (for glass over the blurred launchpad).
     */
    public static void setWallpaper(Bitmap wallpaper, int fallbackColor, int screenLeft, int screenTop,
                             int width, int height) {
        if (width <= 0 || height <= 0) return;
        fillWallpaper(WALLPAPER, wallpaper, fallbackColor, false, screenLeft, screenTop, width, height);
        fillWallpaper(WALLPAPER_BLURRED, wallpaper, fallbackColor, true,
                screenLeft, screenTop, width, height);
    }

    /** Lets go of the pictures, for when glass is switched off. */
    public static void clear() {
        WALLPAPER.set(null);
        WALLPAPER_BLURRED.set(null);
        HOME_SNAPSHOT.set(null);
    }

    /** Puts the wallpaper itself, or a small blurred copy, into backdrop, mapped like centerCrop. */
    private static void fillWallpaper(Backdrop backdrop, Bitmap wallpaper, int fallbackColor,
                                      boolean blurred, int screenLeft, int screenTop, int width, int height) {
        if (wallpaper == null) {
            Bitmap flat = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
            flat.eraseColor(fallbackColor);
            backdrop.matrix.setScale(width, height);
            backdrop.matrix.postTranslate(screenLeft, screenTop);
            backdrop.set(flat);
            return;
        }
        float crop = Math.max(width / (float) wallpaper.getWidth(), height / (float) wallpaper.getHeight());
        Bitmap picture = wallpaper;
        if (blurred) {
            int smallWidth = Math.min(BACKDROP_WIDTH, wallpaper.getWidth());
            int smallHeight = Math.max(1, Math.round(wallpaper.getHeight() * smallWidth / (float) wallpaper.getWidth()));
            picture = Bitmap.createBitmap(smallWidth, smallHeight, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(picture);
            canvas.scale(smallWidth / (float) wallpaper.getWidth(), smallHeight / (float) wallpaper.getHeight());
            canvas.drawBitmap(wallpaper, 0, 0, new Paint(Paint.FILTER_BITMAP_FLAG));
            blur(picture);
        }
        float toWallpaper = wallpaper.getWidth() / (float) picture.getWidth();
        backdrop.matrix.setScale(toWallpaper * crop, toWallpaper * crop);
        backdrop.matrix.postTranslate(screenLeft + (width - wallpaper.getWidth() * crop) / 2f,
                screenTop + (height - wallpaper.getHeight() * crop) / 2f);
        backdrop.set(picture);
    }

    /**
     * Pictures {@code content} (on {@code base}, small, blurred, with {@code veil} drawn over
     * it) into {@code target}, for overlays whose glass floats over the home screen. Cheap
     * enough to run as an overlay opens. Does nothing when glass is off.
     */
    public static void snapshot(View content, Backdrop target, int base, int veil) {
        if (!isSupported() || !isEnabled(content.getContext())) return;
        int width = content.getWidth();
        int height = content.getHeight();
        if (width <= 0 || height <= 0) return;
        float scale = Math.min(1f, BACKDROP_WIDTH / (float) width);
        Bitmap small = Bitmap.createBitmap(Math.max(1, Math.round(width * scale)),
                Math.max(1, Math.round(height * scale)), Bitmap.Config.ARGB_8888);
        small.eraseColor(base);
        Canvas canvas = new Canvas(small);
        canvas.scale(scale, scale);
        content.draw(canvas); // software: glass inside draws its fallback, effects are skipped
        blur(small);
        canvas.setMatrix(null);
        canvas.drawColor(veil);
        int[] location = new int[2];
        content.getLocationOnScreen(location);
        target.matrix.setScale(1f / scale, 1f / scale);
        target.matrix.postTranslate(location[0], location[1]);
        target.set(small);
    }

    /** The average colour of a bitmap. */
    private static int average(Bitmap bitmap) {
        if (bitmap == null) return Color.GRAY;
        Bitmap one = Bitmap.createScaledBitmap(bitmap, 1, 1, true);
        return one.getPixel(0, 0);
    }

    /** A few box-blur passes (≈ gaussian) over a small bitmap, in place. */
    private static void blur(Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] pixels = new int[width * height];
        int[] buffer = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        for (int pass = 0; pass < BLUR_PASSES; pass++) {
            boxBlur(pixels, buffer, width, height, true);
            boxBlur(buffer, pixels, width, height, false);
        }
        bitmap.setPixels(pixels, 0, width, 0, 0, width, height);
    }

    /** One horizontal or vertical running-sum box blur (edges clamped). */
    static void boxBlur(int[] in, int[] out, int width, int height, boolean horizontal) {
        int lines = horizontal ? height : width;
        int length = horizontal ? width : height;
        int window = BLUR_RADIUS * 2 + 1;
        for (int line = 0; line < lines; line++) {
            int a = 0, r = 0, g = 0, b = 0;
            for (int k = -BLUR_RADIUS; k <= BLUR_RADIUS; k++) {
                int pixel = in[index(line, clamp(k, length), width, horizontal)];
                a += pixel >>> 24;
                r += (pixel >> 16) & 0xFF;
                g += (pixel >> 8) & 0xFF;
                b += pixel & 0xFF;
            }
            for (int position = 0; position < length; position++) {
                out[index(line, position, width, horizontal)] =
                        ((a / window) << 24) | ((r / window) << 16) | ((g / window) << 8) | (b / window);
                int leaving = in[index(line, clamp(position - BLUR_RADIUS, length), width, horizontal)];
                int entering = in[index(line, clamp(position + BLUR_RADIUS + 1, length), width, horizontal)];
                a += (entering >>> 24) - (leaving >>> 24);
                r += ((entering >> 16) & 0xFF) - ((leaving >> 16) & 0xFF);
                g += ((entering >> 8) & 0xFF) - ((leaving >> 8) & 0xFF);
                b += (entering & 0xFF) - (leaving & 0xFF);
            }
        }
    }

    /** Clamps a position to 0..length-1 (blur edges repeat the border pixel). */
    private static int clamp(int position, int length) {
        return Math.max(0, Math.min(length - 1, position));
    }

    /** Array index of a pixel along a row (horizontal) or a column. */
    private static int index(int line, int position, int width, boolean horizontal) {
        return horizontal ? line * width + position : position * width + line;
    }
}
