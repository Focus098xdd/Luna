package io.github.focus098xdd.lunaboard.suggest;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Word completions for the suggestion bar in one language: a built-in list of common words (most
 * frequent first) plus the words the user keeps typing, and a small table of English corrections.
 */
public final class Suggestions {
    /** How often a new word must be typed before it is suggested. */
    public static final int LEARN_THRESHOLD = 2;

    private static final String PREFS = "learned_words_";
    private static final Map<String, String> CORRECTIONS = new HashMap<>();

    static {
        String[] pairs = {
                "i", "I", "im", "I'm", "ive", "I've", "dont", "don't", "cant", "can't", "wont", "won't",
                "didnt", "didn't", "doesnt", "doesn't", "isnt", "isn't", "wasnt", "wasn't", "arent", "aren't",
                "couldnt", "couldn't", "wouldnt", "wouldn't", "shouldnt", "shouldn't", "havent", "haven't",
                "hasnt", "hasn't", "youre", "you're", "theyre", "they're", "thats", "that's", "whats", "what's",
                "theres", "there's", "teh", "the", "adn", "and", "recieve", "receive", "wich", "which",
        };
        for (int i = 0; i < pairs.length; i += 2) CORRECTIONS.put(pairs[i], pairs[i + 1]);
    }

    private final List<String> words;
    private final Set<String> known = new HashSet<>();
    private final Map<String, Integer> learned = new HashMap<>();
    private SharedPreferences store;

    /** Suggestions from {@code words}, ordered most frequent first. */
    public Suggestions(List<String> words) {
        this.words = new ArrayList<>(words);
        for (String word : words) known.add(word.toLowerCase(Locale.ROOT));
    }

    /**
     * Loads a language's built-in word list ({@code words_<code>.txt}, when there is one) and the
     * words learned for it on this device.
     */
    public static Suggestions load(Context context, String code) {
        List<String> words = new ArrayList<>();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                context.getAssets().open("words_" + code + ".txt"), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) words.add(line);
            }
        } catch (IOException e) {
            // No word list: only learned words are suggested.
        }
        Suggestions suggestions = new Suggestions(words);
        suggestions.store = context.getSharedPreferences(PREFS + code, Context.MODE_PRIVATE);
        for (Map.Entry<String, ?> entry : suggestions.store.getAll().entrySet()) {
            if (entry.getValue() instanceof Integer) {
                suggestions.learned.put(entry.getKey(), (Integer) entry.getValue());
            }
        }
        return suggestions;
    }

    /** Up to {@code max} words starting with {@code prefix}: learned words first, then by frequency. */
    public List<String> complete(String prefix, int max) {
        List<String> result = new ArrayList<>();
        if (prefix.isEmpty() || max <= 0) return result;
        String lower = prefix.toLowerCase(Locale.ROOT);

        List<String> mine = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : learned.entrySet()) {
            if (entry.getValue() >= LEARN_THRESHOLD && entry.getKey().startsWith(lower)) mine.add(entry.getKey());
        }
        mine.sort((a, b) -> {
            int byCount = learned.get(b) - learned.get(a);
            return byCount != 0 ? byCount : a.compareTo(b);
        });
        for (String word : mine) {
            if (result.size() >= max) return result;
            add(result, matchCase(word, prefix), prefix);
        }
        for (String word : words) {
            if (result.size() >= max) break;
            if (word.toLowerCase(Locale.ROOT).startsWith(lower)) add(result, matchCase(word, prefix), prefix);
        }
        return result;
    }

    /** Counts a typed word; true once it is new to the built-in list and has just been counted. */
    public boolean learn(String word) {
        if (word.length() < 2 || word.length() > 24) return false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (!Character.isLetter(c) && c != '\'') return false;
        }
        String lower = word.toLowerCase(Locale.ROOT);
        if (known.contains(lower)) return false;
        int count = learned.containsKey(lower) ? learned.get(lower) + 1 : 1;
        learned.put(lower, count);
        if (store != null) store.edit().putInt(lower, count).apply();
        return true;
    }

    /** The automatic correction for a finished word ("dont" → "don't"), or null to leave it alone. */
    public static String autocorrect(String word) {
        String fix = CORRECTIONS.get(word.toLowerCase(Locale.ROOT));
        if (fix == null || fix.equals(word)) return null;
        boolean capital = word.length() > 1 && Character.isUpperCase(word.charAt(0));
        return capital ? capitalize(fix) : fix;
    }

    /** Adds {@code word} unless it's already there or is exactly what was typed. */
    private static void add(List<String> result, String word, String typed) {
        if (!word.equals(typed) && !result.contains(word)) result.add(word);
    }

    /** Gives {@code word} the typed prefix's capitalisation, keeping words that have their own ("I'm"). */
    private static String matchCase(String word, String prefix) {
        if (!word.equals(word.toLowerCase(Locale.ROOT))) return word;
        boolean allCaps = prefix.length() > 1 && prefix.equals(prefix.toUpperCase(Locale.ROOT))
                && !prefix.equals(prefix.toLowerCase(Locale.ROOT));
        if (allCaps) return word.toUpperCase(Locale.ROOT);
        return Character.isUpperCase(prefix.charAt(0)) ? capitalize(word) : word;
    }

    /** {@code word} with its first letter in upper case. */
    private static String capitalize(String word) {
        return word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1);
    }
}
