package io.github.focus098xdd.luna.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.TextUtils;

/**
 * What a widget draws on. Everything is in widget units ({@link WidgetSize}), never pixels: (0, 0) is the
 * top left corner and ({@link #width}, {@link #height}) the bottom right one. Luna rounds the corners.
 */
public final class WidgetCanvas {
    /** Android's own canvas, already scaled to widget units, for anything the helpers below don't do. */
    public final Canvas canvas;
    public final WidgetSize size;
    public final int width;
    public final int height;
    /** The same for one widget on the home screen for as long as it is there. "preview" in the gallery. */
    public final String id;
    /** True while Luna's dark theme is on (it can differ from the system's). */
    public final boolean dark;
    /** True in Luna's widget gallery: show sample content if you have none yet. */
    public final boolean preview;

    /** The colours of Luna's own widgets, for the current theme. */
    public final int cardColor;
    public final int textColor;
    public final int secondaryColor;

    private final Context context;

    WidgetCanvas(Context context, Canvas canvas, WidgetSize size, String id, boolean dark, boolean preview) {
        this.context = context;
        this.canvas = canvas;
        this.size = size;
        width = size.width;
        height = size.height;
        this.id = id;
        this.dark = dark;
        this.preview = preview;
        cardColor = dark ? 0xFF2C2C2E : 0xFFFFFFFF;
        textColor = dark ? 0xFFFFFFFF : 0xFF000000;
        secondaryColor = dark ? 0xFF98989F : 0xFF8E8E93;
    }

    /** Fills the whole widget. Without this it has Luna's normal card colour. */
    public void background(int color) {
        canvas.drawColor(color);
    }

    /** A paint that fills shapes with a colour, for {@link #canvas}. */
    public Paint fill(int color) {
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(color);
        return paint;
    }

    /** A paint that draws lines with round ends, for {@link #canvas}. */
    public Paint stroke(int color, float lineWidth) {
        Paint paint = fill(color);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(lineWidth);
        return paint;
    }

    /** One line of text standing on {@code baseline}, cut with "…" where it is wider than {@code maxWidth}. */
    public void text(CharSequence text, float x, float baseline, float maxWidth, float textSize, int color,
                     boolean bold, Paint.Align align) {
        TextPaint paint = textPaint(textSize, color, bold);
        paint.setTextAlign(align);
        CharSequence fitted = TextUtils.ellipsize(text, paint, maxWidth, TextUtils.TruncateAt.END);
        canvas.drawText(fitted, 0, fitted.length(), x, baseline, paint);
    }

    /** Text over several lines, from the top of {@code area}, cut with "…" where it doesn't fit. */
    public void paragraph(CharSequence text, RectF area, float textSize, int color, boolean bold) {
        TextPaint paint = textPaint(textSize, color, bold);
        int lines = Math.max(1, (int) (area.height() / paint.getFontSpacing()));
        StaticLayout layout = StaticLayout.Builder
                .obtain(text, 0, text.length(), paint, Math.max(1, (int) area.width()))
                .setMaxLines(lines).setEllipsize(TextUtils.TruncateAt.END).setIncludePad(false).build();
        canvas.save();
        canvas.translate(area.left, area.top);
        layout.draw(canvas);
        canvas.restore();
    }

    /** A drawable of your app in one colour, {@code iconSize} wide and high, centred on (x, y). */
    public void icon(int drawableRes, float x, float y, float iconSize, int color) {
        Drawable icon = context.getDrawable(drawableRes).mutate();
        icon.setTint(color);
        // Drawables have whole-number bounds, so the exact place comes from the canvas.
        int side = Math.max(1, Math.round(iconSize));
        icon.setBounds(0, 0, side, side);
        canvas.save();
        canvas.translate(x - iconSize / 2f, y - iconSize / 2f);
        icon.draw(canvas);
        canvas.restore();
    }

    private static TextPaint textPaint(float textSize, int color, boolean bold) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
        paint.setTextSize(textSize);
        paint.setColor(color);
        paint.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        return paint;
    }
}
