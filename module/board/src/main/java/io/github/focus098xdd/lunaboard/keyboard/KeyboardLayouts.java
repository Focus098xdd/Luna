package io.github.focus098xdd.lunaboard.keyboard;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The iPad-style key layouts: one letters layout per language, plus numbers and symbols. Within a
 * layout every row is exactly {@link Layout#units} key units wide, so the edges line up.
 */
public final class KeyboardLayouts {
    /** One row of keys, starting {@code inset} key units from the left edge. */
    public static final class Row {
        public final float inset;
        public final List<Key> keys;

        /** A row of {@code keys} indented by {@code inset} units. */
        Row(float inset, List<Key> keys) {
            this.inset = inset;
            this.keys = Collections.unmodifiableList(keys);
        }
    }

    /** Rows of keys, all {@code units} wide. */
    public static final class Layout {
        public final float units;
        public final List<Row> rows;

        /** A layout {@code units} wide. */
        Layout(float units, List<Row> rows) {
            this.units = units;
            this.rows = Collections.unmodifiableList(rows);
        }
    }

    /** No instances. */
    private KeyboardLayouts() {
    }

    /** The letters layout of {@code language}, with a flick symbol above each key. */
    public static Layout letters(Language language) {
        switch (language.code) {
            case "th":
                return thai();
            case "es":
                return latin("qwertyuiop", "1234567890", "asdfghjklñ", "@#$&*()'\"¿", "zxcvbnm,.", "%-+=/;:!?");
            case "fr":
                return latin("azertyuiop", "1234567890", "qsdfghjklm", "@#$&*()'\"€", "wxcvbn',.", "%-+=/;:!?");
            case "de":
                return latin("qwertzuiopü", "1234567890+", "asdfghjklöä", "@#$&*()'\"€§", "yxcvbnm,.ß", "%-+=/;:!?_");
            default:
                return latin("qwertyuiop", "1234567890", "asdfghjkl", "@#$&*()'\"", "zxcvbnm,.", "%-+=/;:!?");
        }
    }

    /** Phone letter layout: centre the first two rows and use a backspace key beside the bottom row. */
    public static Layout phoneLetters(Language language) {
        Layout source = letters(language);
        if (source.rows.size() != 4) return source;

        List<Row> rows = new ArrayList<>();
        List<Key> top = new ArrayList<>(source.rows.get(0).keys);
        if (!top.isEmpty() && top.get(top.size() - 1).type == Key.Type.DELETE) {
            top.remove(top.size() - 1);
        }
        rows.add(new Row((source.units - top.size()) / 2f, top));

        List<Key> home = new ArrayList<>(source.rows.get(1).keys);
        if (!home.isEmpty() && home.get(home.size() - 1).type == Key.Type.RETURN) {
            home.remove(home.size() - 1);
        }
        rows.add(new Row((source.units - home.size()) / 2f, home));

        List<Key> bottom = new ArrayList<>();
        for (Key key : source.rows.get(2).keys) {
            if (key.type == Key.Type.CHARACTER && (key.label.equals(",") || key.label.equals("."))) continue;
            if (key.type == Key.Type.SHIFT && key == source.rows.get(2).keys.get(source.rows.get(2).keys.size() - 1)) {
                bottom.add(Key.function(Key.Type.DELETE, "", key.weight));
            } else if (key.type == Key.Type.CHARACTER) {
                bottom.add(key.withWeight(key.weight + 1f / Math.max(1, countCharacters(source.rows.get(2).keys) - 2)));
            } else {
                bottom.add(key);
            }
        }
        rows.add(new Row(0.5f, bottom));
        List<Key> bottomRow = new ArrayList<>();
        bottomRow.add(Key.function(Key.Type.NUMBERS, ".?123", 1.5f));
        bottomRow.add(Key.function(Key.Type.GLOBE, "", 1f));
        bottomRow.add(Key.function(Key.Type.EMOJI, "", 1f));
        bottomRow.add(Key.function(Key.Type.SPACE, "", source.units - 6.5f));
        bottomRow.add(Key.function(Key.Type.RETURN, "return", 3f));
        rows.add(new Row(0f, bottomRow));
        return new Layout(source.units, rows);
    }

    /** Digits and common punctuation (the ".?123" layout). */
    public static Layout numbers() {
        float units = 11.5f;
        List<Row> rows = new ArrayList<>();
        rows.add(row(0f, characters("1234567890", null),
                Key.function(Key.Type.DELETE, "", 1.5f)));
        rows.add(row(0.5f, characters("@#$&*()'\"", null),
                Key.function(Key.Type.RETURN, "return", 2f)));
        rows.add(row(0f, Collections.singletonList(Key.function(Key.Type.SYMBOLS, "#+=", 1f)),
                weightedCharacters("%-+=/;:!?.,", 9f / 11f),
                Key.function(Key.Type.SYMBOLS, "#+=", 1.5f)));
        rows.add(bottomRow(units, Key.Type.LETTERS, "ABC"));
        return new Layout(units, rows);
    }

    /** Less common symbols (the "#+=" layout). */
    public static Layout symbols() {
        float units = 11.5f;
        List<Row> rows = new ArrayList<>();
        rows.add(row(0f, characters("1234567890", null),
                Key.function(Key.Type.DELETE, "", 1.5f)));
        rows.add(row(0.5f, characters("€£¥_^[]{}", null),
                Key.function(Key.Type.RETURN, "return", 2f)));
        rows.add(row(0f, Collections.singletonList(Key.function(Key.Type.NUMBERS, "123", 1f)),
                characters("§|~…\\<>!?", null),
                Key.function(Key.Type.NUMBERS, "123", 1.5f)));
        rows.add(bottomRow(units, Key.Type.LETTERS, "ABC"));
        return new Layout(units, rows);
    }

    /** The accented variants offered when {@code label} is held, or null when there are none. */
    public static String alternates(String label) {
        switch (label) {
            case "a": return "àáâäæãåā";
            case "c": return "çćč";
            case "e": return "èéêëēėę";
            case "i": return "ìíîïīį";
            case "l": return "ł";
            case "n": return "ñń";
            case "o": return "òóôöõœøō";
            case "s": return "ßśš";
            case "u": return "ùúûüū";
            case "y": return "ÿ";
            case "z": return "žźż";
            case "$": return "€£¥₩฿";
            case "-": return "–—•";
            case "?": return "¿";
            case "!": return "¡";
            case "'": return "‘’";
            case "\"": return "“”„«»";
            case ".": return "…";
            case "0": return "°";
            default: return null;
        }
    }

    /**
     * A three-row Latin layout: row 1 ends with delete, row 2 is indented and ends with return, row 3
     * sits between two shift keys. Each row's flick symbols are given character for character.
     */
    private static Layout latin(String top, String topFlicks, String home, String homeFlicks,
            String bottom, String bottomFlicks) {
        float units = top.length() + 1.5f;
        float homeSpare = units - home.length();
        float inset = homeSpare >= 2.5f ? 0.5f : 0.25f;
        float shiftSpare = units - bottom.length();
        List<Row> rows = new ArrayList<>();
        rows.add(row(0f, characters(top, topFlicks),
                Key.function(Key.Type.DELETE, "", 1.5f)));
        rows.add(row(inset, characters(home, homeFlicks),
                Key.function(Key.Type.RETURN, "return", homeSpare - inset)));
        rows.add(row(0f, Collections.singletonList(Key.function(Key.Type.SHIFT, "", 1f)),
                characters(bottom, bottomFlicks),
                Key.function(Key.Type.SHIFT, "", shiftSpare - 1f)));
        rows.add(bottomRow(units, Key.Type.NUMBERS, ".?123"));
        return new Layout(units, rows);
    }

    /** Thai Kedmanee: four rows of characters, each with a second character under shift. */
    private static Layout thai() {
        float units = 13.5f;
        List<Row> rows = new ArrayList<>();
        rows.add(row(0f, shiftedCharacters("ๅ/-ภถุึคตจขช", "+๑๒๓๔ู฿๕๖๗๘๙", 1f),
                Key.function(Key.Type.DELETE, "", 1.5f)));
        rows.add(row(0f, shiftedCharacters("ๆไำพะัีรนยบลฃ", "๐\"ฎฑธํ๊ณฯญฐ,ฅ", units / 13f)));
        rows.add(row(0.5f, shiftedCharacters("ฟหกดเ้่าสวง", "ฤฆฏโฌ็๋ษศซ.", 1f),
                Key.function(Key.Type.RETURN, "return", 2f)));
        rows.add(row(0f, Collections.singletonList(Key.function(Key.Type.SHIFT, "", 1.25f)),
                shiftedCharacters("ผปแอิืทมใฝ", "()ฉฮฺ์?ฒฬฦ", 1f),
                Key.function(Key.Type.SHIFT, "", 2.25f)));
        rows.add(bottomRow(units, Key.Type.NUMBERS, ".?123"));
        return new Layout(units, rows);
    }

    /** The bottom row shared by all layouts; {@code switchType} is the layout its outer keys open. */
    private static Row bottomRow(float units, Key.Type switchType, String switchLabel) {
        return row(0f, Arrays.asList(
                Key.function(switchType, switchLabel, 1.5f),
                Key.function(Key.Type.GLOBE, "", 1f),
                Key.function(Key.Type.EMOJI, "", 1f),
                Key.function(Key.Type.SPACE, "", units - 6f),
                Key.function(switchType, switchLabel, 1.5f),
                Key.function(Key.Type.HIDE, "", 1f)));
    }

    /** One character key per character of {@code labels}, with the matching flick when given. */
    private static List<Key> characters(String labels, String flicks) {
        List<Key> keys = new ArrayList<>();
        for (int i = 0; i < labels.length(); i++) {
            String flick = flicks == null ? null : String.valueOf(flicks.charAt(i));
            keys.add(Key.character(String.valueOf(labels.charAt(i)), flick));
        }
        return keys;
    }

    private static List<Key> weightedCharacters(String labels, float weight) {
        List<Key> keys = new ArrayList<>();
        for (int i = 0; i < labels.length(); i++) {
            keys.add(Key.character(String.valueOf(labels.charAt(i)), null, weight));
        }
        return keys;
    }

    private static int countCharacters(List<Key> keys) {
        int count = 0;
        for (Key key : keys) if (key.type == Key.Type.CHARACTER) count++;
        return count;
    }

    /** One key per character of {@code labels}, typing the matching {@code shifted} character under shift. */
    private static List<Key> shiftedCharacters(String labels, String shifted, float weight) {
        List<Key> keys = new ArrayList<>();
        for (int i = 0; i < labels.length(); i++) {
            keys.add(Key.character(String.valueOf(labels.charAt(i)), String.valueOf(shifted.charAt(i)), weight));
        }
        return keys;
    }

    /** A row of {@code keys} followed by {@code last}. */
    private static Row row(float inset, List<Key> keys, Key last) {
        List<Key> all = new ArrayList<>(keys);
        all.add(last);
        return new Row(inset, all);
    }

    /** A row of {@code first}, then {@code middle}, then {@code last}. */
    private static Row row(float inset, List<Key> first, List<Key> middle, Key last) {
        List<Key> all = new ArrayList<>(first);
        all.addAll(middle);
        all.add(last);
        return new Row(inset, all);
    }

    /** A row of exactly {@code keys}. */
    private static Row row(float inset, List<Key> keys) {
        return new Row(inset, new ArrayList<>(keys));
    }
}
