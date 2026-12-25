package io.github.focus098xdd.luna.calendar;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.LinearLayout;
import android.widget.TextView;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.settings.SettingsUi;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.time.format.TextStyle;
import java.time.temporal.WeekFields;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** A month as a grid of days. Small days show a dot for their events, large ones the titles. Swipe for the next month. */
@SuppressLint("ViewConstructor") // only made in code
final class MonthView extends LinearLayout {
    static final int RED = 0xFFFF3B30;

    /** Hears about taps and swipes. */
    interface Listener {
        void onDay(LocalDate day);

        /** 1 for the next month, -1 for the one before. */
        void onSwipe(int months);
    }

    private final SettingsUi ui;
    private final Listener listener;
    private final int touchSlop;
    private float downX;
    private float downY;

    MonthView(Context context, SettingsUi ui, Listener listener) {
        super(context);
        this.ui = ui;
        this.listener = listener;
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        setOrientation(VERTICAL);
    }

    /** The first day shown for a month: the start of the week its first day is in. */
    static LocalDate firstDay(YearMonth month, DayOfWeek weekStart) {
        LocalDate first = month.atDay(1);
        return first.minusDays((first.getDayOfWeek().getValue() - weekStart.getValue() + 7) % 7);
    }

    /** The first day shown for a month where this device's language is spoken. */
    static LocalDate firstDay(YearMonth month) {
        return firstDay(month, WeekFields.of(Locale.getDefault()).getFirstDayOfWeek());
    }

    /** The last day shown: the end of the week the month's last day is in. */
    static LocalDate lastDay(YearMonth month) {
        LocalDate day = firstDay(month).plusDays(6);
        while (day.isBefore(month.atEndOfMonth())) day = day.plusDays(7);
        return day;
    }

    void show(YearMonth month, LocalDate selected, Map<LocalDate, List<Event>> events) {
        removeAllViews();
        LocalDate day = firstDay(month);
        LinearLayout names = new LinearLayout(getContext());
        for (int i = 0; i < 7; i++) {
            DayOfWeek weekday = day.plusDays(i).getDayOfWeek();
            TextView name = ui.label(weekday.getDisplayName(TextStyle.SHORT, Locale.getDefault()), 12, ui.secondary, true);
            name.setGravity(Gravity.CENTER);
            names.addView(name, new LayoutParams(0, ui.dp(24), 1));
        }
        addView(names);
        for (LocalDate last = lastDay(month); !day.isAfter(last); ) {
            LinearLayout week = new LinearLayout(getContext());
            for (int i = 0; i < 7; i++, day = day.plusDays(1)) {
                List<Event> today = events.get(day);
                week.addView(new Day(getContext(), day, day.equals(selected), YearMonth.from(day).equals(month),
                        today == null ? Collections.emptyList() : today), new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
            }
            addView(week, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        }
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            downX = event.getX();
            downY = event.getY();
        }
        float across = Math.abs(event.getX() - downX);
        return event.getActionMasked() == MotionEvent.ACTION_MOVE
                && across > touchSlop && across > Math.abs(event.getY() - downY);
    }

    @SuppressLint("ClickableViewAccessibility") // the arrows do the same
    @Override public boolean onTouchEvent(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_UP && Math.abs(event.getX() - downX) > ui.dp(40)) {
            listener.onSwipe(event.getX() < downX ? 1 : -1);
        }
        return true;
    }

    /** One day of the grid. */
    private final class Day extends View {
        private final TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final LocalDate day;
        private final boolean selected;
        private final boolean inMonth;
        private final List<Event> events;
        private final Typeface regular;
        private final Typeface bold;

        Day(Context context, LocalDate day, boolean selected, boolean inMonth, List<Event> events) {
            super(context);
            this.day = day;
            this.selected = selected;
            this.inMonth = inMonth;
            this.events = events;
            regular = context.getResources().getFont(R.font.inter);
            bold = Typeface.create(regular, Typeface.BOLD);
            setSelected(selected);
            setContentDescription(day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)) + (events.isEmpty() ? ""
                    : ", " + getResources().getQuantityString(R.plurals.calendar_events, events.size(), events.size())));
            setOnClickListener(view -> listener.onDay(day));
        }

        @Override protected void onDraw(Canvas canvas) {
            boolean today = day.equals(LocalDate.now());
            float middle = getWidth() / 2f;
            paint.setColor(ui.separator);
            canvas.drawRect(0, 0, getWidth(), Math.max(1, ui.dp(0.33f)), paint);
            float radius = ui.dp(15);
            float circle = ui.dp(5) + radius;
            if (selected || today) {
                paint.setColor(today ? RED : ui.text);
                paint.setStyle(selected ? Paint.Style.FILL : Paint.Style.STROKE);
                paint.setStrokeWidth(ui.dp(1.5f));
                canvas.drawCircle(middle, circle, radius - ui.dp(1), paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setTypeface(selected || today ? bold : regular);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(ui.dp(17));
            paint.setColor(selected ? today ? 0xFFFFFFFF : ui.background : today ? RED : inMonth ? ui.text : ui.secondary);
            canvas.drawText(String.valueOf(day.getDayOfMonth()), middle, circle - (paint.ascent() + paint.descent()) / 2, paint);

            float top = circle + radius + ui.dp(4);
            float line = ui.dp(18);
            int room = (int) ((getHeight() - top) / line);
            if (room < 2 || getWidth() < ui.dp(70)) {
                int dots = Math.min(3, events.size());
                for (int i = 0; i < dots; i++) {
                    paint.setColor(events.get(i).color);
                    canvas.drawCircle(middle + (i - (dots - 1) / 2f) * ui.dp(8), top + ui.dp(2), ui.dp(2.5f), paint);
                }
                return;
            }
            paint.setTextAlign(Paint.Align.LEFT);
            paint.setTextSize(ui.dp(11));
            paint.setTypeface(regular);
            for (int i = 0; i < Math.min(room, events.size()); i++, top += line) {
                boolean more = i == room - 1 && events.size() > room;
                Event event = events.get(i);
                if (!more) {
                    paint.setColor(event.color & 0x00FFFFFF | 0x33000000);
                    canvas.drawRoundRect(ui.dp(3), top, getWidth() - ui.dp(3), top + line - ui.dp(2), ui.dp(4), ui.dp(4), paint);
                    paint.setColor(event.color);
                    canvas.drawRoundRect(ui.dp(3), top, ui.dp(6), top + line - ui.dp(2), ui.dp(2), ui.dp(2), paint);
                }
                paint.setColor(more ? ui.secondary : ui.text);
                String text = more ? "+" + (events.size() - i) : CalendarActivity.title(getContext(), event);
                canvas.drawText(TextUtils.ellipsize(text, paint, getWidth() - ui.dp(14), TextUtils.TruncateAt.END).toString(),
                        ui.dp(9), top + (line - ui.dp(2)) / 2 - (paint.ascent() + paint.descent()) / 2, paint);
            }
        }
    }
}
