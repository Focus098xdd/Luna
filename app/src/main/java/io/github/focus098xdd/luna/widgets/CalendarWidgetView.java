package io.github.focus098xdd.luna.widgets;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;

import io.github.focus098xdd.luna.R;

import java.text.DateFormatSymbols;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;

/**
 * Calendar widget (dates only, no events). Small: the weekday in red over a big day number.
 * Medium: that plus this month's grid. Large: the month and year over a big month grid.
 */
final class CalendarWidgetView extends WidgetView {
    private static final int RED = 0xFFFF3B30;

    private final int cardColor;
    private final int textColor;
    private final int secondaryColor;

    /** A calendar of the given size. */
    CalendarWidgetView(Context context, WidgetCatalog.Size size) {
        super(context, size);
        cardColor = context.getColor(R.color.widget_card);
        textColor = context.getColor(R.color.widget_text);
        secondaryColor = context.getColor(R.color.widget_secondary);
    }

    /** Checks once a minute so the date turns over at midnight. */
    @Override long tickInterval() {
        return 60_000;
    }

    /** Draws today's date and, when there is room, the month grid. */
    @Override protected void onDraw(Canvas canvas) {
        fillCard(canvas, cardColor);
        Calendar today = Calendar.getInstance();
        Date now = today.getTime();
        Locale locale = Locale.getDefault();
        float width = getWidth();
        float height = getHeight();
        if (size == WidgetCatalog.Size.LARGE) {
            font(26, RED, true, Paint.Align.LEFT);
            drawLine(canvas, new SimpleDateFormat("MMMM", locale).format(now), 26 * u, 50 * u, width * 0.6f);
            font(26, secondaryColor, false, Paint.Align.RIGHT);
            drawLine(canvas, new SimpleDateFormat("yyyy", locale).format(now), width - 26 * u, 50 * u, width * 0.3f);
            drawMonth(canvas, today, 18 * u, 74 * u, width - 36 * u, height - 92 * u, 22);
            return;
        }
        font(17, RED, true, Paint.Align.LEFT);
        drawLine(canvas, new SimpleDateFormat("EEEE", locale).format(now).toUpperCase(locale),
                20 * u, 40 * u, 200 * u);
        font(96, textColor, false, Paint.Align.LEFT);
        drawLine(canvas, String.valueOf(today.get(Calendar.DAY_OF_MONTH)), 16 * u, 134 * u, 200 * u);
        font(17, secondaryColor, false, Paint.Align.LEFT);
        drawLine(canvas, new SimpleDateFormat("MMMM yyyy", locale).format(now), 20 * u, height - 26 * u, 200 * u);
        if (size == WidgetCatalog.Size.MEDIUM) {
            drawMonth(canvas, today, 250 * u, 16 * u, width - 266 * u, height - 30 * u, 15);
        }
    }

    /** This month as a 7-column grid in the given pixel frame, today circled in red. */
    private void drawMonth(Canvas canvas, Calendar today, float left, float top, float width, float height,
                           float textUnits) {
        Calendar month = (Calendar) today.clone();
        month.set(Calendar.DAY_OF_MONTH, 1);
        int firstDay = month.getFirstDayOfWeek();
        int offset = (month.get(Calendar.DAY_OF_WEEK) - firstDay + 7) % 7;
        int days = month.getActualMaximum(Calendar.DAY_OF_MONTH);
        int weeks = (offset + days + 6) / 7;
        float cellWidth = width / 7f;
        float cellHeight = height / (weeks + 1);
        String[] names = DateFormatSymbols.getInstance(Locale.getDefault()).getShortWeekdays();

        font(textUnits * 0.8f, secondaryColor, true, Paint.Align.CENTER);
        float lift = (text.descent() + text.ascent()) / 2f;
        for (int column = 0; column < 7; column++) {
            String name = names[(firstDay - 1 + column) % 7 + 1];
            canvas.drawText(name.substring(0, 1).toUpperCase(Locale.getDefault()),
                    left + cellWidth * (column + 0.5f), top + cellHeight * 0.5f - lift, text);
        }
        int todayNumber = today.get(Calendar.DAY_OF_MONTH);
        for (int day = 1; day <= days; day++) {
            int index = offset + day - 1;
            float cx = left + cellWidth * (index % 7 + 0.5f);
            float cy = top + cellHeight * (index / 7 + 1.5f);
            boolean isToday = day == todayNumber;
            if (isToday) {
                fill(RED);
                canvas.drawCircle(cx, cy, Math.min(cellWidth, cellHeight) * 0.44f, paint);
            }
            font(textUnits, isToday ? 0xFFFFFFFF : textColor, isToday, Paint.Align.CENTER);
            canvas.drawText(String.valueOf(day), cx, cy - (text.descent() + text.ascent()) / 2f, text);
        }
    }
}
