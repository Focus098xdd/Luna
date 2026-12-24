package io.github.focus098xdd.luna.apps;

import android.content.Context;
import android.content.SharedPreferences;

/** Persists Luna's launcher icon size and mask choices. */
public final class LauncherIconPreferences {
    private static final String FILE_NAME = "MainActivity";
    private static final String SIZE_KEY = "home_icon_size_design_px";
    private static final String SHAPE_KEY = "home_icon_mask_shape";
    private static final String RADIUS_KEY = "home_icon_corner_radius_design_px";

    private final SharedPreferences preferences;

    /** Reads and writes the icon settings stored in the "MainActivity" preferences. */
    public LauncherIconPreferences(Context context) {
        preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE);
    }

    /** Icon size in design units (32 to 80). */
    public float getSizeDesignPx() {
        return clamp(preferences.getFloat(SIZE_KEY, 70f), 32f, 80f);
    }

    /** Icon mask shape (rounded square if unset or unknown). */
    public AppIconView.MaskShape getMaskShape() {
        try {
            return AppIconView.MaskShape.valueOf(preferences.getString(SHAPE_KEY, "ROUNDED_SQUARE"));
        } catch (IllegalArgumentException ignored) {
            return AppIconView.MaskShape.ROUNDED_SQUARE;
        }
    }

    /** Rounded-square corner radius in design units (0 to 35). */
    public float getCornerRadiusDesignPx() {
        return clamp(preferences.getFloat(RADIUS_KEY, 15f), 0f, 35f);
    }

    /** Saves the icon size, clamped to 32 to 80. */
    public void setSizeDesignPx(float size) {
        if (size >= 32f && size <= 80f) preferences.edit().putFloat(SIZE_KEY, size).apply();
    }

    /** Saves the icon mask shape. */
    public void setMaskShape(AppIconView.MaskShape shape) {
        if (shape != null) preferences.edit().putString(SHAPE_KEY, shape.name()).apply();
    }

    /** Saves the corner radius, clamped to 0 to 35. */
    public void setCornerRadiusDesignPx(float radius) {
        if (radius >= 0f && radius <= 35f) preferences.edit().putFloat(RADIUS_KEY, radius).apply();
    }

    /** Limits value to the range min..max. */
    private float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
