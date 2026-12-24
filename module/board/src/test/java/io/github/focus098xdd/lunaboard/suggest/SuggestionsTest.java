package io.github.focus098xdd.lunaboard.suggest;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

/** Completions, learning and automatic corrections. */
public class SuggestionsTest {
    private final Suggestions suggestions =
            new Suggestions(Arrays.asList("the", "that", "I", "they", "there", "I'm", "Monday", "more"));

    /** Completions come back in list (frequency) order, without the word already typed. */
    @Test public void completesInFrequencyOrder() {
        assertEquals(Arrays.asList("the", "that"), suggestions.complete("th", 2));
        assertEquals(Arrays.asList("they", "there"), suggestions.complete("the", 2));
    }

    /** A capitalised or all-caps prefix capitalises the completions the same way. */
    @Test public void followsTypedCase() {
        assertEquals(Collections.singletonList("The"), suggestions.complete("Th", 1));
        assertEquals(Collections.singletonList("THE"), suggestions.complete("TH", 1));
    }

    /** Words with their own capitals keep them, whatever was typed. */
    @Test public void keepsProperCase() {
        assertEquals(Arrays.asList("I", "I'm"), suggestions.complete("i", 2));
        assertEquals(Arrays.asList("Monday", "more"), suggestions.complete("mo", 2));
    }

    /** Nothing is suggested for an empty prefix or an unknown one. */
    @Test public void emptyWhenNothingMatches() {
        assertTrue(suggestions.complete("", 3).isEmpty());
        assertTrue(suggestions.complete("zz", 3).isEmpty());
    }

    /** A new word is suggested, ahead of the built-in ones, once it has been typed twice. */
    @Test public void learnsRepeatedWords() {
        assertTrue(suggestions.learn("thorium"));
        assertFalse(suggestions.complete("th", 3).contains("thorium"));
        assertTrue(suggestions.learn("Thorium"));
        assertEquals("thorium", suggestions.complete("th", 3).get(0));
    }

    /** Built-in words, single letters and anything with digits are not learned. */
    @Test public void ignoresWhatIsNotANewWord() {
        assertFalse(suggestions.learn("the"));
        assertFalse(suggestions.learn("x"));
        assertFalse(suggestions.learn("abc123"));
    }

    /** Common slips are corrected, keeping a leading capital; other words are left alone. */
    @Test public void autocorrects() {
        assertEquals("don't", Suggestions.autocorrect("dont"));
        assertEquals("Don't", Suggestions.autocorrect("Dont"));
        assertEquals("I", Suggestions.autocorrect("i"));
        assertNull(Suggestions.autocorrect("I"));
        assertNull(Suggestions.autocorrect("hello"));
    }
}
