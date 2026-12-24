package io.github.focus098xdd.lunaboard.keyboard;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** A typing language: its letters layout (see {@link KeyboardLayouts#letters}) and what it supports. */
public final class Language {
    public static final Language ENGLISH = new Language("en", "English", "English", true, true);
    public static final Language THAI = new Language("th", "ไทย", "Thai", false, false);
    public static final Language SPANISH = new Language("es", "Español", "Spanish", true, true);
    public static final Language FRENCH = new Language("fr", "Français", "French", true, true);
    public static final Language GERMAN = new Language("de", "Deutsch", "German", true, true);

    private static final List<Language> ALL =
            Collections.unmodifiableList(Arrays.asList(ENGLISH, THAI, SPANISH, FRENCH, GERMAN));

    /** ISO 639 code; also names the word list ({@code words_<code>.txt}) and the stored settings. */
    public final String code;
    /** The language's name in the language itself. */
    public final String name;
    /** The language's name in English. */
    public final String englishName;
    /** True when the script has upper and lower case (shift capitalises, sentences auto-capitalise). */
    public final boolean hasCase;
    /** True when words are separated by spaces, so they can be completed and learned. */
    public final boolean spacedWords;

    /** A language with every field given. */
    private Language(String code, String name, String englishName, boolean hasCase, boolean spacedWords) {
        this.code = code;
        this.name = name;
        this.englishName = englishName;
        this.hasCase = hasCase;
        this.spacedWords = spacedWords;
    }

    /** Every language LunaBoard can type, in the order they are listed in settings. */
    public static List<Language> all() {
        return ALL;
    }

    /** The language with this code, or null when LunaBoard doesn't have it. */
    public static Language find(String code) {
        for (Language language : ALL) {
            if (language.code.equals(code)) return language;
        }
        return null;
    }
}
