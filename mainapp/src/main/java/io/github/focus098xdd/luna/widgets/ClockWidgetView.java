package io.github.focus098xdd.luna.widgets;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.text.format.DateFormat;

import io.github.focus098xdd.luna.R;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Clock widget. Small: an analog face with a sweeping second hand. Medium: the face on the
 * left with the time, weekday and date in text beside it. Large: a big face with the date
 * under it. The card is dark in both themes, the face follows Luna's theme.
 */
final class ClockWidgetView extends WidgetView {
    private static final int SECOND_HAND = 0xFFFF9500;
    private static final int TEXT = 0xFFFFFFFF;
    private static final int TEXT_SECONDARY = 0xFF98989F;
    private static final String[] NUMERALS = { "1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11", "12" };

    private final Calendar calendar = Calendar.getInstance();
    private final int cardColor;
    private final int faceColor;
    private final int inkColor;
    /** The texts beside / under the face, re-made once a minute rather than on every frame. */
    private long textMinute = -1;
    private String weekdayText;
    private String timeText;
    private String dateText;
    /** The minute marks and the five-minute ones, as lines for a face at markX, markY of markRadius. */
    private final float[] minuteMarks = new float[48 * 4];
    private final float[] hourMarks = new float[12 * 4];
    private float markX;
    private float markY;
    private float markRadius;

    /** A clock of the given size. */
    ClockWidgetView(Context context, WidgetCatalog.Size size) {
        super(context, size);
        cardColor = context.getColor(R.color.widget_clock_card);
        faceColor = context.getColor(R.color.widget_clock_face);
        inkColor = context.getColor(R.color.widget_clock_ink);
    }

    /** The second hand sweeps in small steps, like a mechanical watch: every step redraws the home screen. */
    @Override long tickInterval() {
        return 100;
    }

    /** Draws the card, the face and (medium / large) the date text. */
    @Override protected void onDraw(Canvas canvas) {
        fillCard(canvas, cardColor);
        calendar.setTimeInMillis(System.currentTimeMillis());
        float width = getWidth();
        float height = getHeight();
        if (size != WidgetCatalog.Size.SMALL) updateTexts();
        switch (size) {
            case SMALL:
                drawFace(canvas, width / 2f, height / 2f, Math.min(width, height) / 2f - 12 * u);
                break;
            case MEDIUM: {
                float radius = height / 2f - 14 * u;
                drawFace(canvas, 14 * u + radius, height / 2f, radius);
                float left = 28 * u + radius * 2f + 14 * u;
                float room = width - left - 20 * u;
                font(20, SECOND_HAND, true, Paint.Align.LEFT);
                drawLine(canvas, weekdayText, left, height / 2f - 46 * u, room);
                font(60, TEXT, true, Paint.Align.LEFT);
                drawLine(canvas, timeText, left - 3 * u, height / 2f + 22 * u, room);
                font(20, TEXT_SECONDARY, false, Paint.Align.LEFT);
                drawLine(canvas, dateText, left, height / 2f + 56 * u, room);
                break;
            }
            case LARGE:
            default: {
                float radius = Math.min(width, height * 0.82f) / 2f - 16 * u;
                float centerY = 18 * u + radius;
                drawFace(canvas, width / 2f, centerY, radius);
                font(24, TEXT, true, Paint.Align.CENTER);
                drawLine(canvas, weekdayText + ", " + dateText, width / 2f,
                        (centerY + radius + height) / 2f + 9 * u, width - 40 * u);
                break;
            }
        }
    }

    /** Formats the weekday, time and date texts when the minute has changed. */
    private void updateTexts() {
        long minute = calendar.getTimeInMillis() / 60_000L;
        if (minute == textMinute) return;
        textMinute = minute;
        Date now = calendar.getTime();
        Locale locale = Locale.getDefault();
        weekdayText = new SimpleDateFormat("EEEE", locale).format(now);
        timeText = new SimpleDateFormat(DateFormat.is24HourFormat(getContext()) ? "HH:mm" : "h:mm", locale).format(now);
        dateText = new SimpleDateFormat(size == WidgetCatalog.Size.LARGE ? "d MMMM" : "d MMMM yyyy", locale).format(now);
    }

    /** An analog face of the given radius (px) centred on (cx, cy), showing the time now. */
    private void drawFace(Canvas canvas, float cx, float cy, float radius) {
        fill(faceColor);
        canvas.drawCircle(cx, cy, radius, paint);

        // Minute marks, heavier every five minutes.
        placeMarks(cx, cy, radius);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.BUTT);
        paint.setStrokeWidth(radius * 0.008f);
        paint.setColor(withAlpha(inkColor, 0x70));
        canvas.drawLines(minuteMarks, paint);
        paint.setStrokeWidth(radius * 0.016f);
        paint.setColor(withAlpha(inkColor, 0xFF));
        canvas.drawLines(hourMarks, paint);

        // Numerals.
        font(0, inkColor, true, Paint.Align.CENTER);
        text.setTextSize(radius * 0.20f);
        float lift = (text.descent() + text.ascent()) / 2f;
        for (int hour = 1; hour <= 12; hour++) {
            double angle = Math.toRadians(hour * 30);
            canvas.drawText(NUMERALS[hour - 1], cx + (float) Math.sin(angle) * radius * 0.73f,
                    cy - (float) Math.cos(angle) * radius * 0.73f - lift, text);
        }

        float seconds = calendar.get(Calendar.SECOND) + calendar.get(Calendar.MILLISECOND) / 1000f;
        float minutes = calendar.get(Calendar.MINUTE) + seconds / 60f;
        float hours = calendar.get(Calendar.HOUR) + minutes / 60f;
        drawHand(canvas, cx, cy, hours * 30f, radius * 0.50f, radius * 0.070f, radius);
        drawHand(canvas, cx, cy, minutes * 6f, radius * 0.80f, radius * 0.055f, radius);

        // Second hand: a thin orange needle with a short tail, pinned by a dot.
        double angle = Math.toRadians(seconds * 6f);
        float sin = (float) Math.sin(angle);
        float cos = (float) Math.cos(angle);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(radius * 0.016f);
        paint.setColor(SECOND_HAND);
        canvas.drawLine(cx - sin * radius * 0.16f, cy + cos * radius * 0.16f,
                cx + sin * radius * 0.86f, cy - cos * radius * 0.86f, paint);
        fill(SECOND_HAND);
        canvas.drawCircle(cx, cy, radius * 0.035f, paint);
        fill(faceColor);
        canvas.drawCircle(cx, cy, radius * 0.014f, paint);
    }

    /** Works out where the marks are, when the face has moved or changed size. */
    private void placeMarks(float cx, float cy, float radius) {
        if (cx == markX && cy == markY && radius == markRadius) return;
        markX = cx;
        markY = cy;
        markRadius = radius;
        int minutes = 0;
        int hours = 0;
        for (int mark = 0; mark < 60; mark++) {
            double angle = Math.toRadians(mark * 6);
            float sin = (float) Math.sin(angle) * radius;
            float cos = (float) Math.cos(angle) * radius;
            boolean hour = mark % 5 == 0;
            float[] lines = hour ? hourMarks : minuteMarks;
            int at = hour ? 4 * hours++ : 4 * minutes++;
            lines[at] = cx + sin * 0.90f;
            lines[at + 1] = cy - cos * 0.90f;
            lines[at + 2] = cx + sin * 0.96f;
            lines[at + 3] = cy - cos * 0.96f;
        }
    }

    /** An hour / minute hand: a thin stem from the centre, then a thick rounded bar. */
    private void drawHand(Canvas canvas, float cx, float cy, float degrees, float length, float width,
                          float radius) {
        double angle = Math.toRadians(degrees);
        float sin = (float) Math.sin(angle);
        float cos = (float) Math.cos(angle);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(inkColor);
        paint.setStrokeWidth(width * 0.4f);
        canvas.drawLine(cx, cy, cx + sin * radius * 0.14f, cy - cos * radius * 0.14f, paint);
        paint.setStrokeWidth(width);
        canvas.drawLine(cx + sin * radius * 0.14f, cy - cos * radius * 0.14f,
                cx + sin * length, cy - cos * length, paint);
        fill(inkColor);
        canvas.drawCircle(cx, cy, radius * 0.05f, paint);
    }
}
