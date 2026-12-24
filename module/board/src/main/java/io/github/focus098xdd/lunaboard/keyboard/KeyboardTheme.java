package io.github.focus098xdd.lunaboard.keyboard;

import android.content.Context;
import android.graphics.Typeface;

/** The keyboard's colours (light or dark) and its typeface. */
public final class KeyboardTheme {
    public final boolean dark;
    public final int background;
    public final int key;
    public final int keyPressed;
    public final int function;
    public final int functionPressed;
    public final int text;
    public final int flickText;
    public final int shadow;
    public final int accent;
    public final int accentPressed;
    public final int accentText;
    public final int popup;
    public final int divider;
    public final int barIcon;

    private static Typeface typeface;

    /** Fills in the light or dark palette. */
    private KeyboardTheme(boolean dark) {
        this.dark = dark;
        background = dark ? 0xFF2B2B2D : 0xFFD1D4DA;
        key = dark ? 0xFF6B6B6D : 0xFFFFFFFF;
        keyPressed = dark ? 0xFF4A4A4C : 0xFFB7BBC4;
        function = dark ? 0xFF464648 : 0xFFABAFBA;
        functionPressed = dark ? 0xFF6B6B6D : 0xFFFFFFFF;
        text = dark ? 0xFFFFFFFF : 0xFF000000;
        flickText = dark ? 0xFFB4B4B8 : 0xFF8A8D93;
        shadow = dark ? 0xFF161616 : 0xFF888A8D;
        accent = dark ? 0xFF0A84FF : 0xFF007AFF;
        accentPressed = dark ? 0xFF0066CC : 0xFF0062CC;
        accentText = 0xFFFFFFFF;
        popup = dark ? 0xFF6B6B6D : 0xFFFFFFFF;
        divider = dark ? 0x33FFFFFF : 0x33000000;
        barIcon = dark ? 0xFFEBEBF5 : 0xFF3C3C43;
    }

    /** The light or dark keyboard palette. */
    public static KeyboardTheme of(boolean dark) {
        return new KeyboardTheme(dark);
    }

    /** Inter, loaded once from assets; the system font if that fails. */
    public static Typeface typeface(Context context) {
        if (typeface == null) {
            try {
                typeface = Typeface.createFromAsset(context.getAssets(), "inter_regular.ttf");
            } catch (RuntimeException e) {
                typeface = Typeface.DEFAULT;
            }
        }
        return typeface;
    }
}
