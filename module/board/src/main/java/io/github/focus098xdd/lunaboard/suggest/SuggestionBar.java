package io.github.focus098xdd.lunaboard.suggest;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

import io.github.focus098xdd.lunaboard.keyboard.KeyIcons;
import io.github.focus098xdd.lunaboard.keyboard.KeyboardTheme;

/**
 * The strip above the keys: up to three word suggestions, and on wide screens the iPad shortcut
 * buttons (undo, redo, paste) on the left.
 */
public final class SuggestionBar extends View {
    /** Receives taps on the bar. */
    public interface Listener {
        /** A suggestion was tapped; {@code typed} is true for the quoted "keep what I typed" slot. */
        void onSuggestion(String word, boolean typed);

        /** The undo button. */
        void onUndo();

        /** The redo button. */
        void onRedo();

        /** The paste button. */
        void onPaste();
    }

    private static final int SLOTS = 3;
    private static final int TOOLS = 3;
    private static final float HEIGHT_DP = 44f;
    private static final float TOOL_DP = 40f;
    /** Leave a small minimum width for suggestions beside the shortcut buttons. */
    private static final float TOOLS_MIN_WIDTH_DP = 320f;

    private final float density;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint icon = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final List<String> words = new ArrayList<>();
    private boolean firstIsTyped;
    private KeyboardTheme theme = KeyboardTheme.of(false);
    private Listener listener;
    /** The pressed region: 0..2 tools, 100..102 suggestion slots, -1 none. */
    private int pressed = -1;

    /** An empty bar. */
    public SuggestionBar(Context context) {
        super(context);
        density = context.getResources().getDisplayMetrics().density;
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(KeyboardTheme.typeface(context));
        text.setTextSize(17f * density);
        icon.setStyle(Paint.Style.STROKE);
        icon.setStrokeWidth(1.7f * density);
        icon.setStrokeCap(Paint.Cap.ROUND);
        icon.setStrokeJoin(Paint.Join.ROUND);
    }

    /** The bar's height in pixels. */
    public static int heightPx(Context context) {
        return Math.round(HEIGHT_DP * context.getResources().getDisplayMetrics().density);
    }

    /** Who receives taps. */
    public void setListener(Listener listener) {
        this.listener = listener;
    }

    /** Switches between the light and dark palette. */
    public void setTheme(KeyboardTheme theme) {
        this.theme = theme;
        invalidate();
    }

    /** Shows up to three words; with {@code firstIsTyped} the first is what the user typed, in quotes. */
    public void setSuggestions(List<String> suggestions, boolean firstIsTyped) {
        words.clear();
        for (String word : suggestions) {
            if (words.size() < SLOTS) words.add(word);
        }
        this.firstIsTyped = firstIsTyped;
        invalidate();
    }

    /** Full width, fixed height. */
    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), heightPx(getContext()));
    }

    /** Draws the shortcut buttons and the suggestion slots with hairlines between them. */
    @Override protected void onDraw(Canvas canvas) {
        canvas.drawColor(theme.background);
        float height = getHeight();
        float cy = height / 2f;
        float round = 6f * density;
        float inset = 5f * density;

        if (hasTools()) {
            float tool = TOOL_DP * density;
            icon.setColor(theme.barIcon);
            for (int i = 0; i < TOOLS; i++) {
                float cx = tool * (i + 0.5f);
                if (pressed == i) {
                    fill.setColor(theme.divider);
                    canvas.drawRoundRect(tool * i + inset, inset, tool * (i + 1) - inset, height - inset,
                            round, round, fill);
                }
                float h = 9f * density;
                if (i == 0) KeyIcons.undo(canvas, cx, cy, h, icon, false);
                else if (i == 1) KeyIcons.undo(canvas, cx, cy, h, icon, true);
                else KeyIcons.paste(canvas, cx, cy, h, icon);
            }
        }

        if (words.isEmpty()) return;
        float start = slotsStart();
        float slot = (getWidth() - start) / SLOTS;
        text.setColor(theme.text);
        fill.setColor(theme.divider);
        for (int i = 0; i < SLOTS; i++) {
            float left = start + slot * i;
            if (i > 0) canvas.drawRect(left, height * 0.26f, left + Math.max(1f, density * 0.6f), height * 0.74f, fill);
            if (i >= words.size()) continue;
            if (pressed == 100 + i) {
                canvas.drawRoundRect(left + inset, inset, left + slot - inset, height - inset, round, round, fill);
            }
            String label = i == 0 && firstIsTyped ? "“" + words.get(i) + "”" : words.get(i);
            CharSequence shown = TextUtils.ellipsize(label, text, slot - 16f * density, TextUtils.TruncateAt.END);
            canvas.drawText(shown, 0, shown.length(), left + slot / 2f,
                    cy - (text.ascent() + text.descent()) / 2f, text);
        }
    }

    /** Highlights the touched region and reports it when the finger lifts inside it. */
    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                pressed = regionAt(event.getX());
                break;
            case MotionEvent.ACTION_MOVE:
                if (regionAt(event.getX()) != pressed) pressed = -1;
                break;
            case MotionEvent.ACTION_UP:
                int region = pressed;
                pressed = -1;
                if (region >= 0 && region == regionAt(event.getX())) click(region);
                break;
            default:
                pressed = -1;
                break;
        }
        invalidate();
        return true;
    }

    /** Tells the listener which button or suggestion was tapped. */
    private void click(int region) {
        if (listener == null) return;
        if (region == 0) listener.onUndo();
        else if (region == 1) listener.onRedo();
        else if (region == 2) listener.onPaste();
        else listener.onSuggestion(words.get(region - 100), region == 100 && firstIsTyped);
    }

    /** The region under x: 0..2 for a shortcut button, 100..102 for a filled suggestion slot, else -1. */
    private int regionAt(float x) {
        if (hasTools() && x < TOOLS * TOOL_DP * density) return (int) (x / (TOOL_DP * density));
        float start = slotsStart();
        float slot = (getWidth() - start) / SLOTS;
        if (x < start || x >= getWidth() - start) return -1;
        int index = (int) ((x - start) / slot);
        return index < words.size() ? 100 + index : -1;
    }

    /** True on screens wide enough to show shortcut buttons and useful suggestion slots. */
    private boolean hasTools() {
        return getWidth() >= TOOLS_MIN_WIDTH_DP * density;
    }

    /** Where the suggestion slots begin, after the shortcut buttons when they fit. */
    private float slotsStart() {
        return hasTools() ? TOOLS * TOOL_DP * density : 0f;
    }
}
