package io.github.focus098xdd.luna.apps;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;

import io.github.focus098xdd.luna.R;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/** LunaCalendar's icon with today's weekday and date. Same measures as ic_calendar_app, a 48 x 48 page. */
final class DateIcon extends Drawable {
    private static final int RED = 0xFFE92424;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.SUBPIXEL_TEXT_FLAG);
    private final int pageColor;
    private final int dayColor;
    private final String weekday;
    private final String day;

    /** Today, in the colours of {@code context}'s theme. */
    DateIcon(Context context) {
        pageColor = context.getColor(R.color.calendar_icon_page);
        dayColor = context.getColor(R.color.calendar_icon_day);
        LocalDate today = LocalDate.now();
        weekday = today.format(DateTimeFormatter.ofPattern("EEE")).toUpperCase(Locale.getDefault());
        day = String.valueOf(today.getDayOfMonth());
        paint.setTypeface(context.getResources().getFont(net.prototux.aare.R.font.source_sans));
        paint.setTextAlign(Paint.Align.CENTER);
    }

    @Override public void draw(Canvas canvas) {
        int save = canvas.save();
        canvas.translate(getBounds().left, getBounds().top);
        canvas.scale(getBounds().width() / 48f, getBounds().height() / 48f);
        paint.setColor(pageColor);
        canvas.drawRect(0, 0, 48, 48, paint);
        text(canvas, weekday, 12, 400, 13, RED);
        text(canvas, day, 32, 300, 40, dayColor);
        canvas.restoreToCount(save);
    }

    /** Centred text, made smaller if a language's weekday is too long for the page. */
    private void text(Canvas canvas, String text, float size, int weight, float baseline, int color) {
        paint.setFontVariationSettings("'wght' " + weight);
        paint.setTextSize(size);
        paint.setTextSize(size * Math.min(1, 40 / paint.measureText(text)));
        paint.setColor(color);
        canvas.drawText(text, 24, baseline, paint);
    }

    @Override public void setAlpha(int alpha) { }

    @Override public void setColorFilter(ColorFilter filter) { }

    @SuppressWarnings("deprecation") // still abstract in Drawable
    @Override public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
