package io.github.focus098xdd.luna.light;

import io.github.focus098xdd.luna.R;

/** The sliders of LunaLight. The order is the one develop.frag reads them in. */
enum Adjust {
    EXPOSURE(Group.LIGHT, R.string.light_exposure, -5, 5, true),
    CONTRAST(Group.LIGHT, R.string.light_contrast, -100, 100, true),
    HIGHLIGHTS(Group.LIGHT, R.string.light_highlights, -100, 100, true),
    SHADOWS(Group.LIGHT, R.string.light_shadows, -100, 100, true),
    WHITES(Group.LIGHT, R.string.light_whites, -100, 100, true),
    BLACKS(Group.LIGHT, R.string.light_blacks, -100, 100, true),
    TEMP(Group.COLOR, R.string.light_temp, -100, 100, true),
    TINT(Group.COLOR, R.string.light_tint, -100, 100, true),
    VIBRANCE(Group.COLOR, R.string.light_vibrance, -100, 100, true),
    SATURATION(Group.COLOR, R.string.light_saturation, -100, 100, true),
    TEXTURE(Group.EFFECTS, R.string.light_texture, -100, 100, true),
    CLARITY(Group.EFFECTS, R.string.light_clarity, -100, 100, true),
    DEHAZE(Group.EFFECTS, R.string.light_dehaze, -100, 100, true),
    VIGNETTE(Group.EFFECTS, R.string.light_vignette, -100, 100, false),
    GRAIN(Group.EFFECTS, R.string.light_grain, 0, 100, false),
    SHARPEN(Group.DETAIL, R.string.light_sharpen, 0, 100, true),
    NOISE(Group.DETAIL, R.string.light_noise, 0, 100, true),
    // New ones go to the end: a saved edit is a list in this order.
    CURVE_BLACKS(Group.CURVE, R.string.light_blacks, -100, 100, false),
    CURVE_DARKS(Group.CURVE, R.string.light_darks, -100, 100, false),
    CURVE_MIDTONES(Group.CURVE, R.string.light_midtones, -100, 100, false),
    CURVE_LIGHTS(Group.CURVE, R.string.light_lights, -100, 100, false),
    CURVE_WHITES(Group.CURVE, R.string.light_whites, -100, 100, false),
    SHADOW_HUE(Group.COLOR, R.string.light_shadow_hue, 0, 360, false),
    SHADOW_TONE(Group.COLOR, R.string.light_shadow_tone, 0, 100, false),
    HIGHLIGHT_HUE(Group.COLOR, R.string.light_highlight_hue, 0, 360, false),
    HIGHLIGHT_TONE(Group.COLOR, R.string.light_highlight_tone, 0, 100, false),
    FADE(Group.EFFECTS, R.string.light_fade, 0, 100, false),
    COLOR_HUE(Group.COLOR, R.string.light_color_hue, 0, 360, true),
    COLOR_TONE(Group.COLOR, R.string.light_color_tone, 0, 100, true);

    /** AUTO has no sliders: it sets the others' (see {@link AutoEnhance}). */
    enum Group { AUTO, LIGHT, CURVE, COLOR, EFFECTS, DETAIL }

    static final int COUNT = values().length;

    final Group group;
    final int label;
    final float min;
    final float max;
    /** Whether a mask can have it too. */
    final boolean local;

    Adjust(Group group, int label, float min, float max, boolean local) {
        this.group = group;
        this.label = label;
        this.min = min;
        this.max = max;
        this.local = local;
    }

    /** What the shader gets: stops for the exposure, up to 1 for the rest. */
    static float[] forShader(float[] values) {
        float[] out = values.clone();
        for (int i = 1; i < COUNT; i++) out[i] /= values()[i].max;
        return out;
    }
}
