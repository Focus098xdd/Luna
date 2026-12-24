package io.github.focus098xdd.lunaboard.keyboard;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;

/** The keyboard's icons, drawn as paths around a centre point; {@code h} is half the icon's size. */
public final class KeyIcons {
    private static final Path PATH = new Path();
    private static final RectF OVAL = new RectF();

    /** No instances. */
    private KeyIcons() {
    }

    /** The shift arrow: outlined when off, filled when on, with a bar underneath for caps lock. */
    static void shift(Canvas canvas, float cx, float cy, float h, Paint paint, boolean on, boolean caps) {
        float stem = caps ? 0.5f : 0.8f;
        PATH.rewind();
        PATH.moveTo(cx, cy - h);
        PATH.lineTo(cx + h, cy);
        PATH.lineTo(cx + h * 0.45f, cy);
        PATH.lineTo(cx + h * 0.45f, cy + h * stem);
        PATH.lineTo(cx - h * 0.45f, cy + h * stem);
        PATH.lineTo(cx - h * 0.45f, cy);
        PATH.lineTo(cx - h, cy);
        PATH.close();
        paint.setStyle(on ? Paint.Style.FILL_AND_STROKE : Paint.Style.STROKE);
        canvas.drawPath(PATH, paint);
        if (caps) {
            canvas.drawRect(cx - h * 0.45f, cy + h * 0.8f, cx + h * 0.45f, cy + h, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
    }

    /** The delete key: a tag pointing left with a cross inside. */
    public static void delete(Canvas canvas, float cx, float cy, float h, Paint paint) {
        PATH.rewind();
        PATH.moveTo(cx - h * 1.1f, cy);
        PATH.lineTo(cx - h * 0.45f, cy - h * 0.7f);
        PATH.lineTo(cx + h * 1.1f, cy - h * 0.7f);
        PATH.lineTo(cx + h * 1.1f, cy + h * 0.7f);
        PATH.lineTo(cx - h * 0.45f, cy + h * 0.7f);
        PATH.close();
        canvas.drawPath(PATH, paint);
        float x = cx + h * 0.3f;
        float arm = h * 0.28f;
        canvas.drawLine(x - arm, cy - arm, x + arm, cy + arm, paint);
        canvas.drawLine(x - arm, cy + arm, x + arm, cy - arm, paint);
    }

    /** The globe that switches to the next keyboard. */
    static void globe(Canvas canvas, float cx, float cy, float h, Paint paint) {
        canvas.drawCircle(cx, cy, h, paint);
        OVAL.set(cx - h * 0.45f, cy - h, cx + h * 0.45f, cy + h);
        canvas.drawOval(OVAL, paint);
        canvas.drawLine(cx - h, cy, cx + h, cy, paint);
        float half = h * 0.866f;
        canvas.drawLine(cx - half, cy - h * 0.5f, cx + half, cy - h * 0.5f, paint);
        canvas.drawLine(cx - half, cy + h * 0.5f, cx + half, cy + h * 0.5f, paint);
    }

    /** The smiling face that opens the emoji panel. */
    static void emoji(Canvas canvas, float cx, float cy, float h, Paint paint) {
        canvas.drawCircle(cx, cy, h, paint);
        OVAL.set(cx - h * 0.55f, cy - h * 0.55f, cx + h * 0.55f, cy + h * 0.55f);
        canvas.drawArc(OVAL, 25f, 130f, false, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(cx - h * 0.36f, cy - h * 0.28f, h * 0.11f, paint);
        canvas.drawCircle(cx + h * 0.36f, cy - h * 0.28f, h * 0.11f, paint);
        paint.setStyle(Paint.Style.STROKE);
    }

    /** A small keyboard with a chevron under it: hides the keyboard. */
    static void hide(Canvas canvas, float cx, float cy, float h, Paint paint) {
        float radius = h * 0.18f;
        OVAL.set(cx - h * 1.1f, cy - h * 0.95f, cx + h * 1.1f, cy + h * 0.2f);
        canvas.drawRoundRect(OVAL, radius, radius, paint);
        canvas.drawLine(cx - h * 0.45f, cy - h * 0.12f, cx + h * 0.45f, cy - h * 0.12f, paint);
        paint.setStyle(Paint.Style.FILL);
        for (int i = -2; i <= 2; i++) {
            canvas.drawCircle(cx + i * h * 0.36f, cy - h * 0.58f, h * 0.07f, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        PATH.rewind();
        PATH.moveTo(cx - h * 0.4f, cy + h * 0.6f);
        PATH.lineTo(cx, cy + h);
        PATH.lineTo(cx + h * 0.4f, cy + h * 0.6f);
        canvas.drawPath(PATH, paint);
    }

    /** A U-turn arrow pointing left (undo); mirrored it points right (redo). */
    public static void undo(Canvas canvas, float cx, float cy, float h, Paint paint, boolean mirrored) {
        canvas.save();
        if (mirrored) canvas.scale(-1f, 1f, cx, cy);
        PATH.rewind();
        PATH.moveTo(cx - h * 0.9f, cy - h * 0.3f);
        PATH.lineTo(cx + h * 0.3f, cy - h * 0.3f);
        OVAL.set(cx - h * 0.2f, cy - h * 0.3f, cx + h * 0.8f, cy + h * 0.7f);
        PATH.arcTo(OVAL, -90f, 180f);
        PATH.lineTo(cx - h * 0.5f, cy + h * 0.7f);
        PATH.moveTo(cx - h * 0.45f, cy - h * 0.75f);
        PATH.lineTo(cx - h * 0.9f, cy - h * 0.3f);
        PATH.lineTo(cx - h * 0.45f, cy + h * 0.15f);
        canvas.drawPath(PATH, paint);
        canvas.restore();
    }

    /** The corner-down-right return arrow used on the phone key. */
    public static void enter(Canvas canvas, float cx, float cy, float h, Paint paint) {
        float previousStroke = paint.getStrokeWidth();
        paint.setStrokeWidth(2f);
        canvas.save();
        float scale = h * 2f / 24f;
        canvas.translate(cx - h, cy - h);
        canvas.scale(scale, scale);
        PATH.rewind();
        PATH.moveTo(6f, 6f);
        PATH.lineTo(6f, 12f);
        OVAL.set(6f, 9f, 12f, 15f);
        PATH.arcTo(OVAL, 180f, -90f);
        PATH.lineTo(19f, 15f);
        PATH.lineTo(15f, 11f);
        PATH.moveTo(15f, 19f);
        PATH.lineTo(19f, 15f);
        canvas.drawPath(PATH, paint);
        canvas.restore();
        paint.setStrokeWidth(previousStroke);
    }

    /** A clipboard (paste). */
    public static void paste(Canvas canvas, float cx, float cy, float h, Paint paint) {
        float radius = h * 0.15f;
        OVAL.set(cx - h * 0.7f, cy - h * 0.75f, cx + h * 0.7f, cy + h);
        canvas.drawRoundRect(OVAL, radius, radius, paint);
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        OVAL.set(cx - h * 0.3f, cy - h, cx + h * 0.3f, cy - h * 0.6f);
        canvas.drawRoundRect(OVAL, radius, radius, paint);
        paint.setStyle(Paint.Style.STROKE);
    }
}
