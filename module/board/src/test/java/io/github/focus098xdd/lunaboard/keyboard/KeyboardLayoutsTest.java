package io.github.focus098xdd.lunaboard.keyboard;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** The shape of the key layouts, for every language. */
public class KeyboardLayoutsTest {
    /** Every row of every layout is exactly as wide as its layout, so the edges line up. */
    @Test public void rowsFillTheWidth() {
        for (KeyboardLayouts.Layout layout : allLayouts()) {
            for (KeyboardLayouts.Row row : layout.rows) {
                float width = row.inset;
                for (Key key : row.keys) width += key.weight;
                assertEquals(layout.units, width, 0.01f);
            }
        }
    }

    /** The English layout types all 26 letters, each with a flick symbol. */
    @Test public void englishHasEveryLetterAndFlick() {
        String typed = characters(KeyboardLayouts.letters(Language.ENGLISH));
        for (char c = 'a'; c <= 'z'; c++) {
            assertTrue("missing " + c, typed.indexOf(c) >= 0);
        }
        for (KeyboardLayouts.Row row : KeyboardLayouts.letters(Language.ENGLISH).rows) {
            for (Key key : row.keys) {
                if (key.type == Key.Type.CHARACTER) assertNotNull(key.flick);
            }
        }
    }

    /** Each language's layout has its own letters, and no key twice. */
    @Test public void languagesHaveTheirLetters() {
        assertTrue(characters(KeyboardLayouts.letters(Language.SPANISH)).contains("ñ"));
        assertTrue(characters(KeyboardLayouts.letters(Language.GERMAN)).contains("üöäß".substring(0, 1)));
        assertTrue(characters(KeyboardLayouts.letters(Language.GERMAN)).contains("ß"));
        assertTrue(characters(KeyboardLayouts.letters(Language.FRENCH)).startsWith("azerty"));
        for (Language language : Language.all()) {
            String typed = characters(KeyboardLayouts.letters(language));
            Set<Character> seen = new HashSet<>();
            for (char c : typed.toCharArray()) assertTrue(language.code + " repeats " + c, seen.add(c));
        }
    }

    /** Thai has five rows, all 44 consonants, and a different character under shift on every key. */
    @Test public void thaiHasConsonantsAndShiftLayer() {
        KeyboardLayouts.Layout thai = KeyboardLayouts.letters(Language.THAI);
        assertEquals(5, thai.rows.size());
        StringBuilder all = new StringBuilder();
        for (KeyboardLayouts.Row row : thai.rows) {
            for (Key key : row.keys) {
                if (key.type != Key.Type.CHARACTER) continue;
                assertNotNull(key.shifted);
                assertFalse(key.shifted.equals(key.label));
                all.append(key.label).append(key.shifted);
            }
        }
        for (char c = 'ก'; c <= 'ฮ'; c++) {
            assertTrue("missing " + c, all.indexOf(String.valueOf(c)) >= 0);
        }
    }

    /** Every layout can delete, return, type a space, switch language and reach another layout. */
    @Test public void everyLayoutHasTheEssentials() {
        for (KeyboardLayouts.Layout layout : allLayouts()) {
            assertTrue(has(layout, Key.Type.DELETE));
            assertTrue(has(layout, Key.Type.RETURN));
            assertTrue(has(layout, Key.Type.SPACE));
            assertTrue(has(layout, Key.Type.GLOBE));
            assertTrue(has(layout, Key.Type.LETTERS) || has(layout, Key.Type.NUMBERS));
        }
    }

    /** Language codes are unique and can be looked up. */
    @Test public void languagesAreFoundByCode() {
        for (Language language : Language.all()) {
            assertEquals(language, Language.find(language.code));
        }
        assertEquals(null, Language.find("xx"));
    }

    /** Every language's letters, plus numbers and symbols. */
    private static List<KeyboardLayouts.Layout> allLayouts() {
        List<KeyboardLayouts.Layout> layouts = new ArrayList<>();
        for (Language language : Language.all()) layouts.add(KeyboardLayouts.letters(language));
        layouts.add(KeyboardLayouts.numbers());
        layouts.add(KeyboardLayouts.symbols());
        return layouts;
    }

    /** The labels of the layout's character keys, in order. */
    private static String characters(KeyboardLayouts.Layout layout) {
        StringBuilder typed = new StringBuilder();
        for (KeyboardLayouts.Row row : layout.rows) {
            for (Key key : row.keys) {
                if (key.type == Key.Type.CHARACTER) typed.append(key.label);
            }
        }
        return typed.toString();
    }

    /** True when the layout contains a key of {@code type}. */
    private static boolean has(KeyboardLayouts.Layout layout, Key.Type type) {
        for (KeyboardLayouts.Row row : layout.rows) {
            for (Key key : row.keys) {
                if (key.type == type) return true;
            }
        }
        return false;
    }
}
