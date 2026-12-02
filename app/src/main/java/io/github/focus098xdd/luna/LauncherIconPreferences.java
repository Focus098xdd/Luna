package io.github.focus098xdd.luna;

import android.content.Context;
import android.content.SharedPreferences;

/** Persists Luna's launcher icon size and mask choices. */
public final class LauncherIconPreferences {
    private static final String FILE_NAME = "MainActivity";
    private static final String SIZE_KEY = "home_icon_size_design_px";
    private static final String SHAPE_KEY = "home_icon_mask_shape";
    private static final String RADIUS_KEY = "home_icon_corner_radius_design_px";

    private final SharedPreferences preferences;

    public LauncherIconPreferences(Context context) {
        preferences = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE);
    }

    public float getSizeDesignPx() {
        return clamp(preferences.getFloat(SIZE_KEY, 70f), 32f, 80f);
    }

    public AppIconView.MaskShape getMaskShape() {
        try {
            return AppIconView.MaskShape.valueOf(preferences.getString(SHAPE_KEY, "ROUNDED_SQUARE"));
        } catch (IllegalArgumentException ignored) {
            return AppIconView.MaskShape.ROUNDED_SQUARE;
        }
    }

    public float getCornerRadiusDesignPx() {
        return clamp(preferences.getFloat(RADIUS_KEY, 15f), 0f, 35f);
    }

    public void setSizeDesignPx(float size) {
        if (size >= 32f && size <= 80f) preferences.edit().putFloat(SIZE_KEY, size).apply();
    }

    public void setMaskShape(AppIconView.MaskShape shape) {
        if (shape != null) preferences.edit().putString(SHAPE_KEY, shape.name()).apply();
    }

    public void setCornerRadiusDesignPx(float radius) {
        if (radius >= 0f && radius <= 35f) preferences.edit().putFloat(RADIUS_KEY, radius).apply();
    }

    private float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}
