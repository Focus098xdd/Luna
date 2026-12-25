package io.github.focus098xdd.luna.ui;

import android.content.Context;
import android.content.res.Configuration;

/**
 * Luna's own light / dark theme (light by default), chosen with the Dark Mode switch in the
 * home screen's long-press menu and independent of the system setting. MainActivity applies
 * it as a night-mode override, so colours and drawables come from values/ or values-night/.
 */
public final class LunaTheme {
    private static final String PREFS = "luna_theme";
    private static final String KEY_DARK = "dark";

    /** Static helpers only. */
    private LunaTheme() { }

    /** True if Luna's dark theme is chosen. LunaMaps asks from its own process, so changes are read again. */
    @SuppressWarnings("deprecation")
    public static boolean isDark(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_MULTI_PROCESS).getBoolean(KEY_DARK, false);
    }

    /** Saves Luna's theme choice. */
    public static void setDark(Context context, boolean dark) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_DARK, dark).apply();
    }

    /** A configuration override that forces the chosen theme's night mode. */
    public static Configuration override(Context context) {
        Configuration config = new Configuration();
        config.uiMode = (context.getResources().getConfiguration().uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | (isDark(context) ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO);
        return config;
    }
}
