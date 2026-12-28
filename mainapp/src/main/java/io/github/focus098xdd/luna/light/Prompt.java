package io.github.focus098xdd.luna.light;

import static io.github.focus098xdd.luna.light.Adjust.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads a wish such as "make the sky more dramatic and the red car darker" as slider changes, for the whole photo or for
 * a part that SAM 3 finds by its name. No model reads it: a look has to be in {@link #LOOKS}, and any other word that
 * is not grammar names a part.
 * shortcut: English, and only the looks below; use a language model on the device once wishes need more than that.
 */
final class Prompt {
    /** What one part, or the whole photo, gets. */
    static final class Step {
        /** The part's name for SAM 3; null for the whole photo. */
        final String part;
        /** It is for everything but the part. */
        final boolean around;
        /** Added to the sliders, except for hues, which replace the old one. */
        final float[] change = new float[COUNT];

        private Step(String part, boolean around) {
            this.part = part;
            this.around = around;
        }

        /** Moves the sliders of the photo or the part's mask, as far as they go. */
        void addTo(float[] values) {
            for (Adjust adjust : Adjust.values()) {
                int i = adjust.ordinal();
                if (change[i] == 0 || adjust.max == 360 || part != null && !adjust.local) continue;
                float old = values[i];
                if (i > 0 && Adjust.values()[i - 1].max == 360) { // a colour's strength: its hue is the one before it
                    boolean same = Math.abs((values[i - 1] - change[i - 1] + 540) % 360 - 180) < 30;
                    if (change[i] < 0 && !same) continue; // "less blue" has nothing to take from a pink overlay
                    if (!same) old = 0;
                    if (change[i] > 0) values[i - 1] = change[i - 1];
                }
                float steps = adjust == EXPOSURE ? 20 : 1;
                values[i] = Math.max(adjust.min, Math.min(adjust.max, Math.round((old + change[i]) * steps) / steps));
            }
        }
    }

    final List<Step> steps = new ArrayList<>();
    /** What seems to say how it should look, but isn't known; or null. */
    String unknown;
    /** A part that nothing was said about, or null. */
    String open;
    /** It only asks for a better photo, which is what Auto Enhance's Natural does. */
    boolean auto;

    /** Words that mean the same, then their sliders in pairs. Colours are for a part; the whole photo gets half of them. */
    private static final Object[][] LOOKS = {
            // light
            { "bright light luminous radiant illuminated exposure", EXPOSURE, 0.6f },
            { "dark dim shady", EXPOSURE, -0.6f },
            { "deep", EXPOSURE, -0.3f, VIBRANCE, 20, CONTRAST, 8 },
            { "contrast contrasty contrasted", CONTRAST, 30 },
            { "flat", CONTRAST, -30 },
            { "harsh hard", CONTRAST, 30, CLARITY, 25 },
            { "glow glowing glowy shine shiny shining gleaming", EXPOSURE, 0.35f, HIGHLIGHTS, 25, CLARITY, -25, VIBRANCE, 15 },
            { "overexposed", EXPOSURE, -0.6f, HIGHLIGHTS, -40 }, // said to have it corrected
            { "underexposed", EXPOSURE, 0.6f, SHADOWS, 25 },
            { "airy fresh spring", EXPOSURE, 0.35f, SHADOWS, 25, HIGHLIGHTS, -15, VIBRANCE, 12, TEMP, -6 },
            { "hdr", SHADOWS, 40, HIGHLIGHTS, -50, CLARITY, 35, VIBRANCE, 15 },
            { "silhouette", EXPOSURE, -1, SHADOWS, -60, BLACKS, -50, CONTRAST, 30 },
            // sharpness and air
            { "soft gentle delicate fluffy", CLARITY, -35, CONTRAST, -12, TEXTURE, -15 },
            { "smooth silky", TEXTURE, -50, CLARITY, -20, NOISE, 25 },
            { "sharp crisp detail detailed texture textured clarity defined focused", SHARPEN, 40, TEXTURE, 25, CLARITY, 20 },
            { "rough gritty rugged", TEXTURE, 40, CLARITY, 40, CONTRAST, 15 },
            { "clear clean dehaze transparent visible", DEHAZE, 35, CLARITY, 12 },
            { "hazy haze foggy fog misty mist smoky", DEHAZE, -80, CONTRAST, -18, CLARITY, -15 },
            { "noise noisy grain grainy", GRAIN, 30, NOISE, -30 },
            { "vignette vignetting", VIGNETTE, -35 },
            // moods
            { "dramatic drama epic intense powerful majestic striking bold", EXPOSURE, -0.3f, CONTRAST, 25, HIGHLIGHTS, -45, CLARITY, 45, DEHAZE, 25, VIBRANCE, 12 },
            { "stormy storm thunderous gloomy gloom grim bleak ominous scary creepy spooky evil horror apocalyptic",
                    EXPOSURE, -0.8f, CONTRAST, 28, HIGHLIGHTS, -50, CLARITY, 55, DEHAZE, 25, SATURATION, -40, TEMP, -12 },
            { "moody mood mysterious sad lonely melancholic melancholy serious", EXPOSURE, -0.35f, CONTRAST, 15, HIGHLIGHTS, -40, CLARITY, 15, SATURATION, -25, TEMP, -6 },
            { "cloudy overcast", EXPOSURE, -0.25f, HIGHLIGHTS, -30, CLARITY, 25, SATURATION, -25, TEMP, -8 },
            { "calm peaceful serene quiet relaxing mellow", CONTRAST, -15, CLARITY, -15, SATURATION, -8, HIGHLIGHTS, -15, TEMP, -5 },
            { "dreamy dream magical magic ethereal romantic fairytale heavenly surreal", EXPOSURE, 0.2f, CLARITY, -45, CONTRAST, -10, TINT, 12, VIBRANCE, 12 },
            { "happy cheerful joyful fun playful lively alive energetic", EXPOSURE, 0.25f, VIBRANCE, 35, SATURATION, 10, TEMP, 8, CONTRAST, 8 },
            { "cinematic cinema movie hollywood", CONTRAST, 22, HIGHLIGHTS, -35, BLACKS, -12, CLARITY, 12, SATURATION, -10, TEMP, -10, VIGNETTE, -18 },
            { "vintage retro old nostalgic film analog antique polaroid kodak", CONTRAST, -10, SATURATION, -20, TEMP, 18, BLACKS, 25, FADE, 25, GRAIN, 20 },
            { "matte faded fade aesthetic", CONTRAST, -18, BLACKS, 45, SATURATION, -15, FADE, 30 },
            { "luxurious luxury elegant classy expensive premium", CONTRAST, 18, HIGHLIGHTS, -20, BLACKS, -10, SATURATION, -10, TEMP, 8, CLARITY, 10 },
            { "cyberpunk neon futuristic", EXPOSURE, -0.2f, CONTRAST, 22, VIBRANCE, 45, TINT, 30, TEMP, -25, CLARITY, 15 },
            // seasons and times
            { "sunny sunlit summery summer tropical day daytime", EXPOSURE, 0.3f, TEMP, 24, VIBRANCE, 25, DEHAZE, 10, HIGHLIGHTS, -10 },
            { "golden gold", COLOR_HUE, 33, COLOR_TONE, 65, TEMP, 28, EXPOSURE, 0.1f, VIBRANCE, 12 },
            { "sunset sunrise dusk dawn", COLOR_HUE, 22, COLOR_TONE, 78, TEMP, 25, EXPOSURE, 0.1f, VIBRANCE, 20, CONTRAST, 8 },
            { "fiery burning blazing", COLOR_HUE, 14, COLOR_TONE, 80, TEMP, 30, CONTRAST, 20, SATURATION, 20 },
            { "night nighttime midnight", EXPOSURE, -2, HIGHLIGHTS, -40, COLOR_HUE, 222, COLOR_TONE, 30, TEMP, -20, SATURATION, -25 },
            { "twilight evening", EXPOSURE, -0.6f, COLOR_HUE, 232, COLOR_TONE, 30, TEMP, -20, HIGHLIGHTS, -20 },
            { "wintry winter icy frosty frozen snowy", TEMP, -35, EXPOSURE, 0.15f, SATURATION, -15, CLARITY, 10 },
            { "autumn autumnal fall", TEMP, 30, TINT, 8, SATURATION, 12, COLOR_HUE, 28, COLOR_TONE, 40 },
            // colour
            { "warm warmth cozy cosy temperature", TEMP, 35, TINT, 4 },
            { "cool cold chilly", TEMP, -35 },
            { "vivid vibrant vibrance colorful colourful rich lush juicy delicious tasty yummy", VIBRANCE, 40, SATURATION, 15 },
            { "saturated saturation saturate", SATURATION, 30 },
            { "pop punchy", CONTRAST, 18, CLARITY, 18, VIBRANCE, 35, SATURATION, 6 },
            { "muted dull desaturated desaturate subdued washed pale boring", VIBRANCE, -30, SATURATION, -20 },
            { "pastel", EXPOSURE, 0.3f, CONTRAST, -25, VIBRANCE, 12, SATURATION, -12, CLARITY, -15 },
            { "natural normal realistic neutral", SATURATION, -15, CONTRAST, -8, CLARITY, -10 },
            { "monochrome colorless colourless", SATURATION, -100, CONTRAST, 10 },
            { "gray grey silver", SATURATION, -65 },
            { "white", SATURATION, -45, EXPOSURE, 0.35f, WHITES, 30 },
            { "black", SATURATION, -45, EXPOSURE, -1.2f, BLACKS, -40 },
            { "red crimson scarlet ruby", COLOR_HUE, 0, COLOR_TONE, 65, TEMP, 10, TINT, 14, SATURATION, 12 },
            { "orange peach amber", COLOR_HUE, 27, COLOR_TONE, 72, TEMP, 28, SATURATION, 10 },
            { "yellow", COLOR_HUE, 50, COLOR_TONE, 68, TEMP, 25, TINT, -6 },
            { "green emerald", COLOR_HUE, 112, COLOR_TONE, 50, TINT, -25, SATURATION, 12 },
            { "teal turquoise cyan aqua", COLOR_HUE, 182, COLOR_TONE, 42, TEMP, -22, TINT, -10 },
            { "blue azure navy", COLOR_HUE, 212, COLOR_TONE, 42, TEMP, -24, SATURATION, 14, EXPOSURE, -0.15f },
            { "purple violet lavender lilac", COLOR_HUE, 272, COLOR_TONE, 42, TINT, 22, TEMP, -10 },
            { "pink magenta rose", COLOR_HUE, 332, COLOR_TONE, 45, TINT, 24, TEMP, 8 },
            { "brown sepia", COLOR_HUE, 30, COLOR_TONE, 65, TEMP, 25, SATURATION, -35 },
    };
    /** What "better" means for a part; for the whole photo Auto Enhance knows more. Any other look in a sentence wins. */
    private static final Object[] BETTER = { "", CONTRAST, 8, HIGHLIGHTS, -20, SHADOWS, 12, VIBRANCE, 22, CLARITY, 15, DEHAZE, 8 };
    private static final Set<String> BETTER_WORDS = words("better nice good great best awesome amazing beautiful pretty perfect "
            + "professional improve improved enhance enhanced enhancement fix auto");
    /** Asked for often, and not to be taken for a typo or a part: a sharp photo can't be made to look out of focus here. */
    private static final Set<String> CANNOT = words("blur blurry blurred blurrier bokeh");
    private static final Map<String, Object[]> KNOWN = new HashMap<>();

    static {
        for (Object[] look : LOOKS) for (String word : words((String) look[0])) KNOWN.put(word, look);
        for (String word : BETTER_WORDS) KNOWN.put(word, BETTER);
    }

    private static final Map<String, Adjust> TONES = Map.of("shadow", SHADOWS, "shadows", SHADOWS, "highlight", HIGHLIGHTS,
            "highlights", HIGHLIGHTS, "whites", WHITES, "blacks", BLACKS);
    private static final Set<String> LESS = words("less reduce decrease lower remove removes without no not never too minus drop cut down "
            + "weaken fewer don't dont isn't isnt overly");
    private static final Set<String> LITTLE = words("slightly little bit tad touch subtle subtly somewhat hint barely");
    private static final Set<String> MUCH = words("much lot lots very super really extremely strongly strong totally way far heavily extra ultra insanely");
    private static final Set<String> WHOLE = words("photo picture image pic photograph shot everything everywhere all whole entire overall scene");
    private static final Set<String> REST = words("rest else background surroundings backdrop");
    private static final Set<String> EXCEPT = words("except excluding besides around outside");
    private static final Set<String> PEOPLE = words("me him her us them myself subject model");
    /** May stand inside a part's name: "woman in the red dress". */
    private static final Set<String> JOINING = words("the a an of in on at with near behind under my his her their this that these those");
    /** A word after one of these says how it should look. */
    private static final Set<String> BEFORE_LOOK = words("look looks looking looked more be is are was like feel feels very it less too as appear appears become becomes");
    private static final Set<String> GRAMMAR = words("make makes making made let turn change set give gives add put want need would i i'd id you can could please "
            + "it's its am been to for from by so just some even still up into onto out get have has do does bring back increase increased boost raise "
            + "lift adjust edit apply recover keep only lighting tone tones color colors colour colours coloring vibe vibes style effect atmosphere "
            + "feeling kind sort bright-looking there here now again bit level levels value percent hey hi ok okay thanks thank help try we our your "
            + "if when than there's which who what how maybe should will must one ones thing things");
    /** Looks that are things too: "the sunset" is a part, "like a sunset" is a look. */
    private static final Set<String> THINGS = words("sunset sunrise night fog mist");

    private static final String[][] PHRASES = {
            { "black (?:and|&|n) white|b ?& ?w|bw", "monochrome" },
            { "teal (?:and|&) orange", "cinematic" },
            { "golden hour", "golden" },
            { "day(?:time)? (?:in)?to night(?:time)?", "night" },
            { "night(?:time)? (?:in)?to day(?:time)?", "day" },
            { "blue hour", "twilight" },
            { "washed[- ]out", "faded" },
            { "stands? out|pops? out|pops", "pop" },
            { "(?:dark|darker|darkest) (?:areas?|parts?|spots?)", "shadows" },
            { "(?:bright|brighter|brightest) (?:areas?|parts?|spots?)", "highlights" },
            { "but not (?:too|so|that|overly)(?: \\w+)?", "slightly" },
            { "everything but", "everything except" },
    };
    private static final Pattern CLAUSES = Pattern.compile("[,;:!?\\n]+|\\.(?!\\d)|\\b(?:and|but|then|also|while|plus)\\b|&");
    private static final Pattern WORDS = Pattern.compile("[\\p{L}\\p{M}][\\p{L}\\p{M}'-]*|[+-]?\\d+(?:\\.\\d+)?");
    private static final String[] ENDS = { "er", "est", "en", "ens", "ish", "ly", "ness", "ing", "ed", "s" };

    private Prompt() { }

    static Prompt read(String text) {
        Prompt prompt = readWords(text);
        String word = prompt.unknown != null ? prompt.unknown : prompt.open == null ? "" : prompt.open; // "the sky dramtic" reads like one name
        word = word.substring(word.lastIndexOf(' ') + 1);
        String meant = CANNOT.contains(word) ? null : closest(word);
        if (meant == null) return prompt;
        String all = text.toLowerCase(Locale.ROOT);
        String typo = "\\b" + Pattern.quote(word) + "\\b";
        if (Pattern.compile("\\b(?:the|an?|my|his|her|their|this|that)\\s+" + typo).matcher(all).find()) return prompt; // "the building" is a thing, not "burning"
        String corrected = all.replaceAll(typo, meant);
        return corrected.equals(all) ? prompt : read(corrected); // there may be another one
    }

    private static Prompt readWords(String text) {
        Prompt prompt = new Prompt();
        String all = text.toLowerCase(Locale.ROOT).replace('’', '\'');
        for (String[] phrase : PHRASES) all = all.replaceAll("\\b(?:" + phrase[0] + ")\\b", phrase[1]);
        List<Step> waiting = new ArrayList<>(); // "the sky and the sea darker": the sky waits for its look
        Step last = null;
        boolean onlyBetter = true;
        for (String part : CLAUSES.split(all)) {
            Clause clause = new Clause(part);
            Step named = null;
            if (clause.name != null) {
                named = prompt.step(clause.name, clause.around);
            } else if (clause.rest) {
                named = last == null || last.part == null ? prompt.step("person", true) : prompt.step(last.part, !last.around);
            }
            boolean nothing = clause.looks.isEmpty() && clause.tone == null;
            if (clause.unknown != null && (nothing || CANNOT.contains(clause.unknown))) prompt.unknown = clause.unknown;
            if (nothing) {
                if (named != null) waiting.add(named);
                continue;
            }
            List<Step> targets = new ArrayList<>(waiting);
            waiting.clear();
            if (named != null) targets.add(named);
            else if (targets.isEmpty()) targets.add(last != null && !clause.whole ? last : prompt.step(null, false));
            for (Step target : targets) clause.addTo(target, prompt);
            last = targets.get(targets.size() - 1);
            onlyBetter &= last.part == null && clause.tone == null && clause.looks.size() == 1
                    && clause.looks.get(0) == BETTER && !clause.less.get(0);
        }
        prompt.steps.removeIf(step -> Arrays.equals(step.change, new float[COUNT]));
        prompt.auto = onlyBetter && prompt.steps.size() == 1;
        if (!waiting.isEmpty()) prompt.open = waiting.get(waiting.size() - 1).part;
        return prompt;
    }

    private Step step(String part, boolean around) {
        for (Step step : steps) if (step.around == around && (part == null ? step.part == null : part.equals(step.part))) return step;
        Step step = new Step(part, around);
        steps.add(step);
        return step;
    }

    /** One wish: at most one part, and how it should look. */
    private static final class Clause {
        String name;
        boolean around;
        boolean rest;
        boolean whole;
        String unknown;
        final List<Object[]> looks = new ArrayList<>();
        /** For each look, whether there should be less of it. */
        final List<Boolean> less = new ArrayList<>();
        Adjust tone;
        private boolean fewer;
        private boolean recover;
        private float strength = 1;
        private Float number;

        Clause(String text) {
            List<String> words = new ArrayList<>();
            for (Matcher matcher = WORDS.matcher(text); matcher.find(); ) words.add(matcher.group());
            int count = words.size();
            Object[][] look = new Object[count][];
            boolean[] named = new boolean[count];
            boolean colours = false;
            for (int i = 0; i < count; i++) {
                String word = words.get(i);
                if (Character.isDigit(word.charAt(word.length() - 1))) number = Float.valueOf(word);
                else if (LITTLE.contains(word)) strength = 0.5f;
                else if (MUCH.contains(word)) strength = 1.6f;
                else if (EXCEPT.contains(word)) around = true;
                else if (REST.contains(word)) rest = true;
                else if (WHOLE.contains(word)) whole = true;
                else if (TONES.containsKey(word)) tone = TONES.get(word);
                else if (word.equals("recover")) recover = true;
                else if (CANNOT.contains(word)) unknown = word;
                else if (word.matches("colou?rs?")) colours = true;
                else if (LESS.contains(word) || BEFORE_LOOK.contains(word) || GRAMMAR.contains(word)) continue;
                else if (PEOPLE.contains(word) && !(word.equals("her") && i + 1 < count && isName(words.get(i + 1)))) {
                    named[i] = true;
                    words.set(i, "person");
                } else if (!JOINING.contains(word)) {
                    look[i] = word.equals("lights") ? null : look(word);
                    named[i] = look[i] == null;
                }
            }
            nameLooks(words, look, named);

            boolean fewerNow = false;
            boolean open = false; // a "less" that no look followed yet
            for (int i = 0; i < count; i++) {
                if (LESS.contains(words.get(i))) fewer = fewerNow = open = true;
                else if (words.get(i).equals("more")) fewerNow = false;
                if (look[i] == null) continue;
                looks.add(look[i]);
                less.add(fewerNow);
                open = false;
            }
            if (open) for (int i = 0; i < less.size(); i++) less.set(i, true); // "the blue is too much"
            if (looks.isEmpty() && colours && (fewer || text.matches(".*\\b(more|increase|boost|raise|add)\\b.*"))) { // "more colour"
                looks.add(KNOWN.get("vivid"));
                less.add(fewer);
            }
            for (int i = looks.size() - 1; i >= 0 && looks.size() > 1; i--) {
                if (looks.get(i) != BETTER) continue; // "enhance the contrast"
                looks.remove(i);
                less.remove(i);
            }

            for (int i = 0; i < count; i++) {
                if (!named[i]) continue;
                int from = i;
                int to = i;
                for (int j = i + 1; j < count && (named[j] || JOINING.contains(words.get(j))); j++) if (named[j]) to = j;
                int before = from - 1;
                while (before >= 0 && JOINING.contains(words.get(before))) before--;
                String found = String.join(" ", words.subList(from, to + 1));
                if (before >= 0 && BEFORE_LOOK.contains(words.get(before))) unknown = found;
                else if (name == null) name = found;
                i = to;
            }
            if (name != null) rest = false;
            around &= name != null;
        }

        private static boolean isName(String word) {
            return look(word) == null && !LESS.contains(word) && !BEFORE_LOOK.contains(word) && !GRAMMAR.contains(word)
                    && !LITTLE.contains(word) && !MUCH.contains(word);
        }

        /** Looks that belong to a part's name: "the red car darker", "the night sky brighter", "the sunset more orange", "the reds darker". */
        private static void nameLooks(List<String> words, Object[][] look, boolean[] named) {
            int lastLook = -1;
            for (int i = 0; i < look.length; i++) if (look[i] != null) lastLook = i;
            for (int i = look.length - 1; i >= 0; i--) {
                if (look[i] == null) continue;
                boolean colour = Arrays.asList(look[i]).contains(COLOR_HUE) || words.get(i).matches("black|white|gr[ae]y");
                if (!KNOWN.containsKey(words.get(i)) && !(colour && words.get(i).endsWith("s"))) continue; // "darker" is no name
                boolean beforeName = i + 1 < look.length && named[i + 1];
                boolean other = false;
                for (int j = 0; j < i; j++) other |= look[j] != null;
                boolean thing = i > 0 && JOINING.contains(words.get(i - 1)) && !(i > 1 && BEFORE_LOOK.contains(words.get(i - 2)));
                if (thing && words.get(i).equals("light") && lastLook > i && !beforeName) look[i] = null; // "the light warmer"
                thing &= colour || THINGS.contains(words.get(i));
                if (look[i] == null) continue;
                if (beforeName && (lastLook > i || colour && other) || thing && lastLook > i) {
                    look[i] = null;
                    named[i] = true;
                }
            }
        }

        void addTo(Step target, Prompt prompt) {
            boolean darker = false;
            boolean brighter = false;
            boolean coloured = false;
            for (int i = 0; i < looks.size(); i++) {
                Object[] look = looks.get(i);
                float by = strength * (less.get(i) ? -1 : 1);
                if (number != null && look.length == 3) {
                    float wanted = look[1] == EXPOSURE && Math.abs(number) > 5 ? number / 50 : number; // "20% darker"
                    by = wanted * (less.get(i) ? -1 : 1) / Math.abs(((Number) look[2]).floatValue());
                }
                List<Object> pairs = Arrays.asList(look);
                int hue = pairs.indexOf(COLOR_HUE);
                int light = pairs.indexOf(EXPOSURE);
                if (tone != null && hue < 0 && light > 0) { // "darker shadows"
                    boolean up = ((Number) look[light + 1]).floatValue() * by > 0;
                    brighter |= up;
                    darker |= !up;
                    continue;
                }
                if (hue > 0 && target.part == null && (tone == SHADOWS || tone == HIGHLIGHTS)) { // "blue shadows"
                    int split = (tone == SHADOWS ? SHADOW_HUE : HIGHLIGHT_HUE).ordinal();
                    target.change[split] = ((Number) look[hue + 1]).floatValue();
                    target.change[split + 1] += 30 * by;
                    coloured = true;
                    continue;
                }
                boolean local = false;
                for (int j = 1; j < look.length; j += 2) local |= ((Adjust) look[j]).local;
                Step step = local ? target : prompt.step(null, false); // only the whole photo can have a vignette
                for (int j = 1; j < look.length; j += 2) {
                    int slider = ((Adjust) look[j]).ordinal();
                    float value = ((Number) look[j + 1]).floatValue();
                    if (look[j] == COLOR_TONE && step.part == null) value /= 2;
                    if (look[j] == COLOR_HUE) step.change[slider] = value;
                    else if (look[j] == COLOR_TONE && by > 0) step.change[slider] = Math.max(step.change[slider], value * by); // the last colour counts
                    else step.change[slider] += value * by;
                }
            }
            if (tone == null || coloured) return;
            // Who wants fewer shadows wants them brighter; for the others less is less.
            boolean down = darker || !brighter && tone != SHADOWS && (fewer || recover);
            target.change[tone.ordinal()] += number != null ? (down ? -Math.abs(number) : number) : (down ? -40 : 40) * strength;
        }
    }

    // ---- Words ----

    private static Object[] look(String word) {
        Object[] look = KNOWN.get(word);
        for (int i = 0; look == null && i < ENDS.length; i++) {
            int length = word.length() - ENDS[i].length();
            if (length < 3 || !word.endsWith(ENDS[i])) continue;
            String stem = word.substring(0, length);
            look = look(stem);
            if (look == null) look = KNOWN.get(stem + "e"); // bluer
            if (look == null && stem.endsWith("i")) look = KNOWN.get(stem.substring(0, length - 1) + "y"); // hazier
            if (look == null && stem.charAt(length - 1) == stem.charAt(length - 2)) look = KNOWN.get(stem.substring(0, length - 1)); // redder
        }
        return look;
    }

    /** The look that {@code word} almost is, or null. */
    private static String closest(String word) {
        if (word.length() < 5 || word.endsWith("s")) return null; // food is not good, and clouds are not cloudy
        int best = word.length() < 8 ? 2 : 3; // one letter is wrong, or two of a long word
        String closest = null;
        for (String known : KNOWN.keySet()) {
            if (known.length() < 4 || known.charAt(0) != word.charAt(0)) continue; // a beach is not peach
            for (String form : new String[] { known, known + "er" }) { // softr
                int distance = form.length() < 5 ? best : distance(word, form);
                if (distance >= best) continue;
                best = distance;
                closest = form;
            }
        }
        return closest;
    }

    /** How many letters to add, drop or change to get from one word to the other. */
    private static int distance(String a, String b) {
        int[] row = new int[b.length() + 1];
        for (int j = 0; j < row.length; j++) row[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int corner = row[0];
            row[0] = i;
            for (int j = 1; j < row.length; j++) {
                int next = Math.min(Math.min(row[j], row[j - 1]) + 1, corner + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
                corner = row[j];
                row[j] = next;
            }
        }
        return row[b.length()];
    }

    private static Set<String> words(String text) {
        return new HashSet<>(Arrays.asList(text.split(" ")));
    }
}
