package io.github.focus098xdd.luna.light;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns a description into the numbers SAM 3's text encoder reads: CLIP's byte pair encoding. */
final class ClipTokenizer {
    static final int LENGTH = 32;
    private static final int START = 49406;
    private static final int END = 49407;
    private static final Pattern WORDS = Pattern.compile("'s|'t|'re|'ve|'m|'ll|'d|\\p{L}+|\\p{N}|[^\\s\\p{L}\\p{N}]+");

    private final String[] byteNames = new String[256];
    private final Map<String, Integer> ids = new HashMap<>();
    /** The order the pairs are joined in, by "left right". */
    private final Map<String, Integer> ranks = new HashMap<>();

    /** @param merges the pairs, one "left right" per line; every id follows from their order */
    ClipTokenizer(InputStream merges) throws IOException {
        List<Integer> order = new ArrayList<>();
        for (int b = 0; b < 256; b++) if (printable(b)) order.add(b);
        for (int b : order) byteNames[b] = String.valueOf((char) b);
        int next = 256;
        for (int b = 0; b < 256; b++) {
            if (printable(b)) continue;
            byteNames[b] = String.valueOf((char) next++);
            order.add(b);
        }
        for (int b : order) ids.put(byteNames[b], ids.size());
        for (int b : order) ids.put(byteNames[b] + "</w>", ids.size());
        BufferedReader reader = new BufferedReader(new InputStreamReader(merges, StandardCharsets.UTF_8));
        for (String line; (line = reader.readLine()) != null; ) {
            ranks.put(line, ranks.size());
            ids.put(line.replace(" ", ""), ids.size());
        }
    }

    private static boolean printable(int b) {
        return (b >= '!' && b <= '~') || (b >= 0xA1 && b <= 0xAC) || (b >= 0xAE);
    }

    /** {@link #LENGTH} ids: the start, the words, the end, and the end again as filling. */
    long[] encode(String text) {
        long[] out = new long[LENGTH];
        Arrays.fill(out, END);
        out[0] = START;
        int count = 1;
        Matcher words = WORDS.matcher(text.toLowerCase(Locale.ROOT));
        while (words.find()) {
            for (String piece : split(words.group())) {
                if (count < LENGTH - 1) out[count++] = ids.getOrDefault(piece, END);
            }
        }
        return out;
    }

    /** 1 for the start, the words and the first end, 0 for the filling. */
    static long[] mask(long[] ids) {
        long[] mask = new long[ids.length];
        for (int i = 0; i < ids.length; i++) {
            mask[i] = 1;
            if (ids[i] == END) break;
        }
        return mask;
    }

    private List<String> split(String word) {
        List<String> parts = new ArrayList<>();
        for (byte b : word.getBytes(StandardCharsets.UTF_8)) parts.add(byteNames[b & 0xFF]);
        parts.set(parts.size() - 1, parts.get(parts.size() - 1) + "</w>");
        while (true) {
            int best = -1;
            int rank = Integer.MAX_VALUE;
            for (int i = 0; i + 1 < parts.size(); i++) {
                Integer found = ranks.get(parts.get(i) + " " + parts.get(i + 1));
                if (found != null && found < rank) {
                    rank = found;
                    best = i;
                }
            }
            if (best < 0) return parts;
            parts.set(best, parts.get(best) + parts.remove(best + 1));
        }
    }
}
