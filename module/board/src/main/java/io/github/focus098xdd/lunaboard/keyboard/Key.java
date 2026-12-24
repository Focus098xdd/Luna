package io.github.focus098xdd.lunaboard.keyboard;

/** One key: what it does, what it shows, and where it sits on the keyboard. */
public final class Key {
    /** What a key does when it is tapped. */
    public enum Type {
        CHARACTER, SHIFT, DELETE, RETURN, SPACE, NUMBERS, SYMBOLS, LETTERS, EMOJI, GLOBE, HIDE
    }

    public final Type type;
    /** The character it types, or the text on a function key ("" when it shows an icon). */
    public final String label;
    /** The character typed while shift is on; null means the upper-case label (when there is one). */
    public final String shifted;
    /** The grey symbol typed by swiping down on the key, or null. */
    public final String flick;
    /** Width in key units (a letter key is usually 1). */
    public final float weight;

    float left;
    float top;
    float right;
    float bottom;

    /** A key with every field given. */
    private Key(Type type, String label, String shifted, String flick, float weight) {
        this.type = type;
        this.label = label;
        this.shifted = shifted;
        this.flick = flick;
        this.weight = weight;
    }

    /** A one-unit key that types {@code label}, and {@code flick} (may be null) on a swipe down. */
    static Key character(String label, String flick) {
        return new Key(Type.CHARACTER, label, null, flick, 1f);
    }

    /** A key with its own shift character, which a swipe down types too. */
    static Key character(String label, String shifted, float weight) {
        return new Key(Type.CHARACTER, label, shifted, shifted, weight);
    }

    /** A function key {@code weight} units wide. */
    static Key function(Type type, String label, float weight) {
        return new Key(type, label, null, null, weight);
    }

    /** Places the key's drawn rectangle. */
    void setBounds(float left, float top, float right, float bottom) {
        this.left = left;
        this.top = top;
        this.right = right;
        this.bottom = bottom;
    }

    /** Width of the drawn rectangle. */
    float width() {
        return right - left;
    }

    /** Height of the drawn rectangle. */
    float height() {
        return bottom - top;
    }

    /** Copies this key with a different layout width. */
    Key withWeight(float weight) {
        return new Key(type, label, shifted, flick, weight);
    }
}
