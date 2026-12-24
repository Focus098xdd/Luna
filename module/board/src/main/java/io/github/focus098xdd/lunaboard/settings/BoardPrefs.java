package io.github.focus098xdd.lunaboard.settings;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import io.github.focus098xdd.lunaboard.keyboard.Language;

/** The keyboard's options, kept in the "lunaboard" preferences file. */
public final class BoardPrefs {
    public static final String AUTO_CAPITALIZE = "auto_capitalize";
    public static final String AUTO_CORRECT = "auto_correct";
    public static final String PREDICTIVE = "predictive";
    public static final String DOUBLE_SPACE = "double_space";
    public static final String FLICKS = "flicks";
    public static final String SOUND = "sound";
    public static final String HAPTICS = "haptics";

    public static final int THEME_SYSTEM = 0;
    public static final int THEME_LIGHT = 1;
    public static final int THEME_DARK = 2;

    private static final String FILE = "lunaboard";
    private static final String THEME = "theme";
    private static final String LANGUAGES = "languages";
    private static final String LANGUAGE = "language";

    private final SharedPreferences prefs;

    /** The options stored for this app. */
    public BoardPrefs(Context context) {
        prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** An on/off option; everything is on by default except key clicks. */
    public boolean isOn(String key) {
        return prefs.getBoolean(key, !SOUND.equals(key));
    }

    /** Turns an on/off option on or off. */
    public void set(String key, boolean on) {
        prefs.edit().putBoolean(key, on).apply();
    }

    /** One of THEME_SYSTEM, THEME_LIGHT or THEME_DARK. */
    public int theme() {
        return prefs.getInt(THEME, THEME_SYSTEM);
    }

    /** Chooses the keyboard's theme. */
    public void setTheme(int theme) {
        prefs.edit().putInt(THEME, theme).apply();
    }

    /** The languages turned on, in settings order; never empty (English by default, plus the device's). */
    public List<Language> languages() {
        String stored = prefs.getString(LANGUAGES, null);
        List<String> codes = stored == null
                ? Arrays.asList("en", Locale.getDefault().getLanguage())
                : Arrays.asList(stored.split(","));
        List<Language> result = new ArrayList<>();
        for (Language language : Language.all()) {
            if (codes.contains(language.code)) result.add(language);
        }
        if (result.isEmpty()) result.add(Language.ENGLISH);
        return result;
    }

    /** Turns a language on or off; false (and no change) when it is the last one left on. */
    public boolean setLanguageOn(Language language, boolean on) {
        List<Language> enabled = languages();
        if (on == enabled.contains(language)) return true;
        if (!on && enabled.size() == 1) return false;
        StringBuilder codes = new StringBuilder();
        for (Language each : Language.all()) {
            boolean keep = each == language ? on : enabled.contains(each);
            if (keep) codes.append(codes.length() == 0 ? "" : ",").append(each.code);
        }
        prefs.edit().putString(LANGUAGES, codes.toString()).apply();
        return true;
    }

    /** The language being typed: the last one chosen with the globe key, if it is still turned on. */
    public Language language() {
        List<Language> enabled = languages();
        Language current = Language.find(prefs.getString(LANGUAGE, ""));
        return enabled.contains(current) ? current : enabled.get(0);
    }

    /** Remembers the language being typed. */
    public void setLanguage(Language language) {
        prefs.edit().putString(LANGUAGE, language.code).apply();
    }

    /** True when the keyboard should be dark: the chosen theme, or the system's when automatic. */
    public boolean isDark(Context context) {
        int theme = theme();
        if (theme != THEME_SYSTEM) return theme == THEME_DARK;
        int night = context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return night == Configuration.UI_MODE_NIGHT_YES;
    }
}
