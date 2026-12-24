package io.github.focus098xdd.lunaboard.keyboard;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.DisplayMetrics;
import android.util.SparseArray;
import android.view.MotionEvent;
import android.view.View;

import java.util.Locale;

/**
 * The keys, drawn on one canvas. Handles multi-touch typing, swipe-down key flicks, held-key
 * accent popups, delete repeat and space-bar cursor dragging, and reports the result to a
 * {@link Listener}.
 */
public final class KeyboardView extends View {
    /** Receives what the user typed. */
    public interface Listener {
        /** A key went down (for sound and haptics). */
        void onPress(Key.Type type);

        /** A character key, flick or accent was typed. */
        void onText(String text);

        /** A function key was used: SHIFT, DELETE, RETURN, SPACE, EMOJI, GLOBE or HIDE. */
        void onAction(Key.Type type);

        /** A function key was held (only GLOBE). */
        void onLongPress(Key.Type type);

        /** The space bar was dragged {@code steps} characters (negative = left). */
        void onCursorMove(int steps);
    }

    /** The key layout being shown. */
    public enum Mode { LETTERS, NUMBERS, SYMBOLS }

    public static final int SHIFT_OFF = 0;
    public static final int SHIFT_ON = 1;
    public static final int SHIFT_CAPS = 2;

    private static final int LONG_PRESS_MS = 380;
    private static final int REPEAT_START_MS = 420;
    private static final int REPEAT_MS = 55;

    /** One finger on the keyboard. */
    private static final class Touch {
        final Key key;
        final float downX;
        final float downY;
        float lastX;
        /** 0..1: how far the key's flick has been pulled down. */
        float flick;
        /** True once a space-bar drag has started moving the cursor. */
        boolean cursor;
        /** True once the touch has typed its key; lifting the finger then does nothing. */
        boolean done;

        /** A touch that went down on {@code key}. */
        Touch(Key key, float x, float y) {
            this.key = key;
            downX = x;
            downY = y;
            lastX = x;
        }
    }

    private final float density;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SparseArray<Touch> touches = new SparseArray<>();

    private KeyboardTheme theme = KeyboardTheme.of(false);
    private Listener listener;
    private Mode mode = Mode.LETTERS;
    private Language language = Language.ENGLISH;
    private KeyboardLayouts.Layout layout = KeyboardLayouts.letters(language);
    private String spaceLabel = "";
    private int shift = SHIFT_OFF;
    private boolean flicks = true;
    private boolean lettersAfterSpace = true;
    private String returnLabel = "return";
    private boolean returnAccent;
    private int overflowTop;

    private float rowHeight;
    private float gap;
    private float radius;

    private Touch longTouch;
    private Touch repeatTouch;
    private Touch popupTouch;
    private String[] popupItems;
    private int popupIndex;
    private float popupLeft;
    private float popupTop;
    private float popupCell;
    private float popupHeight;

    private final Runnable longPress = this::onLongPress;
    private final Runnable repeat = this::onRepeat;

    /** A keyboard showing the letters layout. */
    public KeyboardView(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(KeyboardTheme.typeface(context));
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeCap(Paint.Cap.ROUND);
        icon.setStrokeJoin(Paint.Join.ROUND);
    }

    /** Who receives the typing. */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Switches between the light and dark palette. */
    public void setTheme(KeyboardTheme theme) {
        this.theme = theme;
        invalidate();
    }

    /** Shows the letters, numbers or symbols layout. */
    public void setMode(Mode mode) {
        this.mode = mode;
        boolean phone = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density < 600f;
        layout = mode == Mode.LETTERS
                ? (phone ? KeyboardLayouts.phoneLetters(language) : KeyboardLayouts.letters(language))
                : mode == Mode.NUMBERS ? KeyboardLayouts.numbers() : KeyboardLayouts.symbols();
        cancelTouches();
        requestLayout();
        invalidate();
    }

    /** Switches the letters layout to {@code language}. */
    public void setLanguage(Language language) {
        this.language = language;
        setMode(mode);
    }

    /** The text on the space bar ("" for none): the language's name when there are several. */
    public void setSpaceLabel(String label) {
        spaceLabel = label;
        invalidate();
    }

    /** One of SHIFT_OFF, SHIFT_ON or SHIFT_CAPS. */
    public void setShift(int shift) {
        if (this.shift == shift) return;
        this.shift = shift;
        invalidate();
    }

    /** Whether swiping down on a key types the grey symbol above it. */
    public void setFlicks(boolean flicks) {
        this.flicks = flicks;
        invalidate();
    }

    /** Whether typing a space on the numbers or symbols layout goes back to letters. */
    public void setLettersAfterSpace(boolean lettersAfterSpace) {
        this.lettersAfterSpace = lettersAfterSpace;
    }

    /** The return key's text, and whether it is the blue action key. */
    public void setReturnKey(String label, boolean accent) {
        returnLabel = label;
        returnAccent = accent;
        invalidate();
    }

    /** How far above its own top edge the view may draw accent popups. */
    public void setOverflowTop(int pixels) {
        overflowTop = pixels;
    }

    /** Full width; phone keys use a little more vertical room, while tablet sizing stays compact. */
    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        int count = layout.rows.size();
        float unit = width / layout.units;
        boolean phone = metrics.widthPixels / metrics.density < 600f;
        float wanted = clamp(unit * (phone ? 0.90f : 0.74f),
                (phone ? 56f : 46f) * density, (phone ? 72f : 74f) * density);
        float screenShare = phone ? 0.68f : 0.50f;
        float most = (metrics.heightPixels * screenShare - 48f * density) / count;
        rowHeight = Math.max((phone ? 44f : 38f) * density, Math.min(wanted, most));
        if (phone) rowHeight += 80f / count;
        gap = clamp(unit * 0.11f, 4f * density, 12f * density);
        radius = clamp(rowHeight * 0.11f, 4f * density, 8f * density);
        setMeasuredDimension(width, Math.round(rowHeight * count + gap));
    }

    /** Re-places the keys after every layout pass (new size, layout or language). */
    @Override protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        layoutKeys();
    }

    /** Gives every key its rectangle: rows top to bottom, keys left to right by weight. */
    private void layoutKeys() {
        if (getWidth() == 0) return;
        float cell = (getWidth() - gap) / layout.units;
        float half = gap / 2f;
        DisplayMetrics metrics = getResources().getDisplayMetrics();
        boolean phone = metrics.widthPixels / metrics.density < 600f;
        float y = half;
        for (KeyboardLayouts.Row row : layout.rows) {
            float flexibleWeight = 0f;
            float reclaimed = 0f;
            for (Key key : row.keys) {
                if (key.type == Key.Type.CHARACTER || key.type == Key.Type.SPACE) flexibleWeight += key.weight;
                else if (phone && key.type == Key.Type.DELETE) reclaimed += Math.min(0.25f, key.weight - 1f);
                else if (phone && key.type == Key.Type.RETURN) reclaimed += Math.min(0.5f, key.weight - 1.25f);
            }
            float x = half + row.inset * cell;
            for (Key key : row.keys) {
                float weight = key.weight;
                if (phone && key.type == Key.Type.DELETE) weight -= Math.min(0.25f, weight - 1f);
                else if (phone && key.type == Key.Type.RETURN) weight -= Math.min(0.5f, weight - 1.25f);
                else if (phone && (key.type == Key.Type.CHARACTER || key.type == Key.Type.SPACE)
                        && flexibleWeight > 0f) {
                    weight += reclaimed * key.weight / flexibleWeight;
                }
                float width = weight * cell;
                key.setBounds(x + half, y + half, x + width - half, y + rowHeight - half);
                x += width;
            }
            y += rowHeight;
        }
    }

    /**
     * Draws every key and the accent popup. The background comes from the parent: this view isn't
     * clipped (popups rise above it), so filling the canvas here would paint over the suggestion bar.
     */
    @Override protected void onDraw(Canvas canvas) {
        icon.setStrokeWidth(Math.max(1.5f * density, rowHeight * 0.03f));
        for (KeyboardLayouts.Row row : layout.rows) {
            for (Key key : row.keys) {
                drawKey(canvas, key, activeTouch(key));
            }
        }
        if (popupTouch != null) drawPopup(canvas);
    }

    /** The touch currently holding {@code key} down, or null. */
    private Touch activeTouch(Key key) {
        for (int i = 0; i < touches.size(); i++) {
            Touch touch = touches.valueAt(i);
            if (touch.key == key && !touch.done) return touch;
        }
        return null;
    }

    /** Draws one key: shadow, body, then its label or icon. */
    private void drawKey(Canvas canvas, Key key, Touch touch) {
        boolean pressed = touch != null;
        boolean plain = key.type == Key.Type.CHARACTER || key.type == Key.Type.SPACE;
        int body = plain ? (pressed ? theme.keyPressed : theme.key)
                : (pressed ? theme.functionPressed : theme.function);
        int ink = theme.text;
        boolean phone = getResources().getDisplayMetrics().widthPixels
                / getResources().getDisplayMetrics().density < 600f;
        if (key.type == Key.Type.RETURN && (returnAccent || phone)) {
            body = pressed ? theme.accentPressed : theme.accent;
            ink = theme.accentText;
        } else if (key.type == Key.Type.SHIFT && shift != SHIFT_OFF && mode == Mode.LETTERS) {
            body = theme.functionPressed;
        }

        fill.setColor(theme.shadow);
        canvas.drawRoundRect(key.left, key.top + density, key.right, key.bottom + density, radius, radius, fill);
        fill.setColor(body);
        canvas.drawRoundRect(key.left, key.top, key.right, key.bottom, radius, radius, fill);

        float cx = (key.left + key.right) / 2f;
        float cy = (key.top + key.bottom) / 2f;
        float h = Math.min(rowHeight * 0.19f, key.width() * 0.3f);
        icon.setColor(ink);
        switch (key.type) {
            case CHARACTER:
                drawCharacter(canvas, key, touch);
                break;
            case SHIFT:
                KeyIcons.shift(canvas, cx, cy, h, icon, shift != SHIFT_OFF, shift == SHIFT_CAPS);
                break;
            case DELETE:
                KeyIcons.delete(canvas, cx, cy, h, icon);
                break;
            case GLOBE:
                KeyIcons.globe(canvas, cx, cy, h, icon);
                break;
            case EMOJI:
                KeyIcons.emoji(canvas, cx, cy, h, icon);
                break;
            case HIDE:
                KeyIcons.hide(canvas, cx, cy, h, icon);
                break;
            case RETURN:
                if (phone) KeyIcons.enter(canvas, cx, cy, h, icon);
                else drawReturnLabel(canvas, key, ink, cx, cy);
                break;
            case SPACE:
                if (spaceLabel.isEmpty()) break;
                text.setColor(theme.flickText);
                text.setTextSize(rowHeight * 0.24f);
                drawText(canvas, spaceLabel, cx, cy);
                break;
            default:
                String label = key.type == Key.Type.RETURN ? returnLabel : key.label;
                text.setColor(ink);
                text.setTextSize(Math.min(rowHeight * 0.27f, key.width() * 1.5f / Math.max(3, label.length())));
                drawText(canvas, label, cx, cy);
                break;
        }
    }

    private void drawReturnLabel(Canvas canvas, Key key, int ink, float cx, float cy) {
        String label = returnLabel;
        text.setColor(ink);
        text.setTextSize(Math.min(rowHeight * 0.27f, key.width() * 1.5f / Math.max(3, label.length())));
        drawText(canvas, label, cx, cy);
    }

    /** Draws a character key: the letter, with its grey flick symbol above sliding in as it's pulled. */
    private void drawCharacter(Canvas canvas, Key key, Touch touch) {
        float cx = (key.left + key.right) / 2f;
        float height = key.height();
        float big = rowHeight * 0.38f;
        if (!hasFlick(key)) {
            text.setColor(theme.text);
            text.setTextSize(big);
            drawText(canvas, display(key), cx, key.top + height * 0.5f);
            return;
        }
        float pull = touch == null ? 0f : touch.flick;
        canvas.save();
        canvas.clipRect(key.left, key.top, key.right, key.bottom);
        text.setColor(theme.text);
        text.setAlpha(Math.round(255 * (1f - pull)));
        text.setTextSize(big * 0.92f);
        drawText(canvas, display(key), cx, key.top + height * (0.63f + 0.5f * pull));
        text.setColor(blend(theme.flickText, theme.text, pull));
        text.setTextSize(rowHeight * 0.2f + (big - rowHeight * 0.2f) * pull);
        drawText(canvas, key.flick, cx, key.top + height * (0.25f + 0.25f * pull));
        canvas.restore();
    }

    /** Draws the row of accents above the held key, with the chosen one highlighted. */
    private void drawPopup(Canvas canvas) {
        float width = popupCell * popupItems.length;
        fill.setColor(theme.shadow);
        canvas.drawRoundRect(popupLeft, popupTop + density, popupLeft + width, popupTop + popupHeight + density,
                radius, radius, fill);
        fill.setColor(theme.popup);
        canvas.drawRoundRect(popupLeft, popupTop, popupLeft + width, popupTop + popupHeight, radius, radius, fill);
        text.setTextSize(popupHeight * 0.48f);
        float inset = 3f * density;
        for (int i = 0; i < popupItems.length; i++) {
            float left = popupLeft + i * popupCell;
            if (i == popupIndex) {
                fill.setColor(theme.accent);
                canvas.drawRoundRect(left + inset, popupTop + inset, left + popupCell - inset,
                        popupTop + popupHeight - inset, radius, radius, fill);
            }
            text.setColor(i == popupIndex ? theme.accentText : theme.text);
            drawText(canvas, popupItems[i], left + popupCell / 2f, popupTop + popupHeight / 2f);
        }
    }

    /**
     * Draws {@code value} centred on (cx, cy) with the current text paint. A lone combining mark
     * (Thai vowels and tone marks) is put on a no-break space so it sits in the middle of the key.
     */
    private void drawText(Canvas canvas, String value, float cx, float cy) {
        boolean mark = value.length() == 1 && Character.getType(value.charAt(0)) == Character.NON_SPACING_MARK;
        if (mark) value = " " + value;
        canvas.drawText(value, cx, cy - (text.ascent() + text.descent()) / 2f, text);
    }

    /** True while shift is on in the letters layout. */
    private boolean shifted() {
        return mode == Mode.LETTERS && shift != SHIFT_OFF;
    }

    /** What a character key types right now: its shift character or upper case while shift is on. */
    private String display(Key key) {
        if (!shifted()) return key.label;
        if (key.shifted != null) return key.shifted;
        if (!language.hasCase) return key.label;
        String upper = key.label.toUpperCase(Locale.ROOT);
        return upper.length() == key.label.length() ? upper : key.label;
    }

    /** True when the key shows a flick symbol: not while shift already shows that same character. */
    private boolean hasFlick(Key key) {
        return flicks && key.flick != null && !(shifted() && key.shifted != null);
    }

    /** What lifting the finger types: the flick symbol once fully pulled, else the key itself. */
    private String output(Touch touch) {
        return hasFlick(touch.key) && touch.flick >= 1f ? touch.key.flick : display(touch.key);
    }

    /** Routes each finger's down, move and up. */
    @Override public boolean onTouchEvent(MotionEvent event) {
        int index = event.getActionIndex();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                down(event.getPointerId(index), event.getX(index), event.getY(index));
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getPointerCount(); i++) {
                    move(event.getPointerId(i), event.getX(i), event.getY(i));
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                up(event.getPointerId(index));
                break;
            case MotionEvent.ACTION_CANCEL:
                cancelTouches();
                break;
            default:
                break;
        }
        invalidate();
        return true;
    }

    /** A finger landed: types what other fingers were holding, then presses the key under it. */
    private void down(int id, float x, float y) {
        commitHeld();
        Key key = findKey(x, y);
        if (key == null) return;
        Touch touch = new Touch(key, x, y);
        touches.put(id, touch);
        if (listener != null) listener.onPress(key.type);
        removeCallbacks(longPress);
        longTouch = null;
        if (key.type == Key.Type.DELETE) {
            if (listener != null) listener.onAction(Key.Type.DELETE);
            touch.done = false;
            repeatTouch = touch;
            removeCallbacks(repeat);
            postDelayed(repeat, REPEAT_START_MS);
        } else if (key.type == Key.Type.SHIFT) {
            if (listener != null) listener.onAction(Key.Type.SHIFT);
        } else if (key.type == Key.Type.CHARACTER || key.type == Key.Type.GLOBE) {
            longTouch = touch;
            postDelayed(longPress, LONG_PRESS_MS);
        }
    }

    /** A finger moved: picks an accent, drags the cursor from the space bar, or pulls a flick. */
    private void move(int id, float x, float y) {
        Touch touch = touches.get(id);
        if (touch == null || touch.done) return;
        if (touch == popupTouch) {
            int index = (int) Math.floor((x - popupLeft) / popupCell);
            popupIndex = Math.max(0, Math.min(popupItems.length - 1, index));
        } else if (touch.key.type == Key.Type.SPACE) {
            if (!touch.cursor && Math.abs(x - touch.downX) > 14f * density) {
                touch.cursor = true;
                touch.lastX = x;
            }
            float step = 9f * density;
            int steps = touch.cursor ? (int) ((x - touch.lastX) / step) : 0;
            if (steps != 0) {
                touch.lastX += steps * step;
                if (listener != null) listener.onCursorMove(steps);
            }
        } else if (touch.key.type == Key.Type.CHARACTER && hasFlick(touch.key)) {
            touch.flick = clamp((y - touch.downY) / (rowHeight * 0.45f), 0f, 1f);
            if (touch.flick > 0.3f && touch == longTouch) {
                removeCallbacks(longPress);
                longTouch = null;
            }
        }
    }

    /** A finger lifted: types its key, unless it already did. */
    private void up(int id) {
        Touch touch = touches.get(id);
        touches.remove(id);
        if (touch == null) return;
        if (touch == longTouch) {
            removeCallbacks(longPress);
            longTouch = null;
        }
        if (touch == repeatTouch) {
            removeCallbacks(repeat);
            repeatTouch = null;
        }
        if (touch.done) return;
        if (touch == popupTouch) {
            String accent = popupItems[popupIndex];
            popupTouch = null;
            if (listener != null) listener.onText(accent);
            return;
        }
        switch (touch.key.type) {
            case CHARACTER:
                if (listener != null) listener.onText(output(touch));
                break;
            case SPACE:
                if (touch.cursor) break;
                if (listener != null) listener.onAction(Key.Type.SPACE);
                if (lettersAfterSpace && mode != Mode.LETTERS) setMode(Mode.LETTERS);
                break;
            case LETTERS:
                setMode(Mode.LETTERS);
                break;
            case NUMBERS:
                setMode(Mode.NUMBERS);
                break;
            case SYMBOLS:
                setMode(Mode.SYMBOLS);
                break;
            case DELETE:
            case SHIFT:
                break;
            default:
                if (listener != null) listener.onAction(touch.key.type);
                break;
        }
    }

    /** Types every character key still held, so fast overlapping taps keep their order. */
    private void commitHeld() {
        for (int i = 0; i < touches.size(); i++) {
            Touch touch = touches.valueAt(i);
            if (touch.done || touch.key.type != Key.Type.CHARACTER) continue;
            touch.done = true;
            String typed = touch == popupTouch ? popupItems[popupIndex] : output(touch);
            if (touch == popupTouch) popupTouch = null;
            if (listener != null) listener.onText(typed);
        }
    }

    /** The key was held: opens its accents, or reports a held globe key. */
    private void onLongPress() {
        Touch touch = longTouch;
        longTouch = null;
        if (touch == null || touch.done) return;
        if (touch.key.type == Key.Type.GLOBE) {
            touch.done = true;
            if (listener != null) listener.onLongPress(Key.Type.GLOBE);
        } else {
            openPopup(touch);
        }
        invalidate();
    }

    /** Deletes again while the delete key stays down. */
    private void onRepeat() {
        if (repeatTouch == null) return;
        if (listener != null) listener.onAction(Key.Type.DELETE);
        postDelayed(repeat, REPEAT_MS);
    }

    /** Shows the key's accents in a row above it, the key's own character first. */
    private void openPopup(Touch touch) {
        Key key = touch.key;
        String alternates = KeyboardLayouts.alternates(key.label);
        if (alternates == null) return;
        boolean upper = shifted() && language.hasCase;
        popupItems = new String[alternates.length() + 1];
        popupItems[0] = display(key);
        for (int i = 0; i < alternates.length(); i++) {
            String accent = String.valueOf(alternates.charAt(i));
            popupItems[i + 1] = upper ? accent.toUpperCase(Locale.ROOT) : accent;
        }
        float room = getWidth() - gap;
        popupCell = Math.min(key.width() + gap, room / popupItems.length);
        float width = popupCell * popupItems.length;
        popupLeft = clamp(key.left - gap / 2f, gap / 2f, Math.max(gap / 2f, getWidth() - gap / 2f - width));
        popupHeight = rowHeight * 0.8f;
        popupTop = Math.max(key.top - popupHeight - gap / 2f, 2f * density - overflowTop);
        popupIndex = 0;
        popupTouch = touch;
        touch.flick = 0f;
    }

    /** Forgets every finger without typing anything. */
    private void cancelTouches() {
        touches.clear();
        removeCallbacks(longPress);
        removeCallbacks(repeat);
        longTouch = null;
        repeatTouch = null;
        popupTouch = null;
    }

    /** Stops timers when the keyboard goes away. */
    @Override protected void onDetachedFromWindow() {
        cancelTouches();
        super.onDetachedFromWindow();
    }

    /** The key nearest to the point: its row by height, then the closest key in that row. */
    private Key findKey(float x, float y) {
        if (rowHeight <= 0f) return null;
        int index = (int) ((y - gap / 2f) / rowHeight);
        KeyboardLayouts.Row row = layout.rows.get(Math.max(0, Math.min(layout.rows.size() - 1, index)));
        Key nearest = null;
        float best = Float.MAX_VALUE;
        for (Key key : row.keys) {
            float distance = x < key.left ? key.left - x : x > key.right ? x - key.right : 0f;
            if (distance < best) {
                best = distance;
                nearest = key;
            }
        }
        return nearest;
    }

    /** {@code value} limited to [low, high]. */
    private static float clamp(float value, float low, float high) {
        return Math.max(low, Math.min(high, value));
    }

    /** The colour {@code amount} (0..1) of the way from {@code from} to {@code to}. */
    private static int blend(int from, int to, float amount) {
        int a = Math.round((from >>> 24) + ((to >>> 24) - (from >>> 24)) * amount);
        int r = Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * amount);
        int g = Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * amount);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * amount);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
