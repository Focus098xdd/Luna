package io.github.focus098xdd.luna.calendar;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.ContentObserver;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.CalendarContract;
import android.provider.Settings;
import android.text.InputType;
import android.text.format.DateFormat;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.settings.SettingsUi;
import io.github.focus098xdd.luna.ui.AppWindow;
import io.github.focus098xdd.luna.ui.IosDialog;
import io.github.focus098xdd.luna.ui.LunaTheme;
import io.github.focus098xdd.luna.ui.WheelView;

import java.text.DateFormatSymbols;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * LunaCalendar: an iPad style calendar on the events Android already has ({@link EventStore}). The month and
 * the chosen day's events, below each other on a phone and side by side on a tablet; an event opens on top.
 *
 * shortcut: a repeating event can be seen and deleted but not made or changed, and there are no alerts; add
 * both (RRULE, an EVENT_REMINDER receiver) when it should replace the device's own calendar app.
 */
public final class CalendarActivity extends Activity {
    private static final String TAG = "LunaCalendar";
    private static final int REQUEST_CALENDAR = 1;
    private static final float WIDE_DP = 700f;
    private static final String STATE_DAY = "day";
    private static final String[] PERMISSIONS = { Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR };

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private EventStore store;
    private SettingsUi ui;
    private boolean dark;

    private FrameLayout root;
    private LinearLayout page;
    private TextView monthTitle;
    private MonthView monthView;
    private LinearLayout agenda;
    /** The event or editor on top, or null. */
    private View panel;

    private LocalDate selected = LocalDate.now();
    private YearMonth month = YearMonth.now();
    private Map<LocalDate, List<Event>> events = Collections.emptyMap();
    /** Counts the loads, so a slow one never replaces a newer one. */
    private int generation;

    private final Runnable reload = this::load;
    private final ContentObserver observer = new ContentObserver(handler) {
        @Override public void onChange(boolean selfChange) { // a sync changes many rows at once
            handler.removeCallbacks(reload);
            handler.postDelayed(reload, 300);
        }
    };

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(LunaTheme.override(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new SettingsUi(this);
        dark = LunaTheme.isDark(this);
        store = new EventStore(this);
        if (state != null) {
            selected = LocalDate.ofEpochDay(state.getLong(STATE_DAY));
            month = YearMonth.from(selected);
        }
        root = new FrameLayout(this);
        root.setBackgroundColor(ui.background);
        buildPage();
        AppWindow.show(this, root);
        AppWindow.onBack(this, this::handleBack);
        if (state == null && !hasPermission()) requestPermissions(PERMISSIONS, REQUEST_CALENDAR);
    }

    // ---- Page ----

    /** Builds the month and the day's list for the window's shape. */
    private void buildPage() {
        if (page != null) root.removeView(page);
        boolean wide = getResources().getConfiguration().screenWidthDp >= WIDE_DP;
        page = new LinearLayout(this);
        page.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        LinearLayout left = new LinearLayout(this);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(buildBar());
        monthView = new MonthView(this, ui, new MonthView.Listener() {
            @Override public void onDay(LocalDate day) { select(day); }

            @Override public void onSwipe(int months) { turn(months); }
        });
        monthView.setPadding(ui.dp(8), 0, ui.dp(8), ui.dp(8));
        left.addView(monthView, new LinearLayout.LayoutParams(-1, 0, 1));
        agenda = new LinearLayout(this);
        agenda.setOrientation(LinearLayout.VERTICAL);
        agenda.setPadding(0, 0, 0, ui.dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(agenda);
        page.addView(left, wide ? new LinearLayout.LayoutParams(0, -1, 1) : new LinearLayout.LayoutParams(-1, 0, 1.15f));
        View line = new View(this);
        line.setBackgroundColor(ui.separator);
        int hair = Math.max(1, ui.dp(0.33f));
        page.addView(line, wide ? new LinearLayout.LayoutParams(hair, -1) : new LinearLayout.LayoutParams(-1, hair));
        page.addView(scroll, wide ? new LinearLayout.LayoutParams(ui.dp(340), -1) : new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(page, 0, new FrameLayout.LayoutParams(-1, -1));
        refresh();
    }

    /** The month's name, the arrows, Today and the plus. */
    private View buildBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(ui.dp(16), ui.dp(8), ui.dp(8), ui.dp(4));
        monthTitle = ui.label("", 26, ui.text, true);
        monthTitle.setMaxLines(1);
        monthTitle.setGravity(Gravity.CENTER_VERTICAL);
        monthTitle.setAutoSizeTextTypeUniformWithConfiguration(14, 26, 1, TypedValue.COMPLEX_UNIT_SP); // "September 2026" fits too
        bar.addView(monthTitle, new LinearLayout.LayoutParams(0, ui.dp(44), 1));
        ImageView back = barIcon(R.drawable.ic_settings_chevron, R.string.calendar_previous, 15, () -> turn(-1));
        back.setRotation(180);
        bar.addView(back);
        TextView today = barText(R.string.calendar_today, false, () -> {
            month = YearMonth.now();
            select(LocalDate.now());
        });
        today.setPadding(ui.dp(2), 0, ui.dp(2), 0);
        bar.addView(today);
        bar.addView(barIcon(R.drawable.ic_settings_chevron, R.string.calendar_next, 15, () -> turn(1)));
        bar.addView(barIcon(R.drawable.ic_calendar_add, R.string.calendar_new, 10, () -> withPermission(this::addEvent)));
        return bar;
    }

    private ImageView barIcon(int iconRes, int nameRes, float paddingDp, Runnable onClick) {
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setImageTintList(ColorStateList.valueOf(MonthView.RED));
        int padding = ui.dp(paddingDp);
        icon.setPadding(padding, padding, padding, padding);
        icon.setContentDescription(getString(nameRes));
        icon.setOnClickListener(view -> onClick.run());
        icon.setLayoutParams(new LinearLayout.LayoutParams(ui.dp(44), ui.dp(44)));
        return icon;
    }

    private TextView barText(int textRes, boolean strong, Runnable onClick) {
        TextView text = ui.label(getString(textRes), 17, MonthView.RED, strong);
        text.setGravity(Gravity.CENTER);
        text.setMinHeight(ui.dp(44));
        text.setOnClickListener(view -> onClick.run());
        return text;
    }

    private void select(LocalDate day) {
        selected = day;
        boolean turned = !YearMonth.from(day).equals(month);
        month = YearMonth.from(day);
        refresh();
        load();
        if (turned) slideIn(1);
    }

    /** Another month, on today if that is in it, else on its first day. */
    private void turn(int months) {
        month = month.plusMonths(months);
        selected = month.equals(YearMonth.now()) ? LocalDate.now() : month.atDay(1);
        refresh();
        load();
        slideIn(months);
    }

    private void slideIn(int direction) {
        monthView.setAlpha(0);
        monthView.setTranslationX(direction * ui.dp(60));
        monthView.animate().alpha(1).translationX(0).setDuration(220).start();
    }

    /** Draws what is known now. */
    private void refresh() {
        monthTitle.setText(format("yMMMM", month.atDay(1).atStartOfDay()));
        monthView.show(month, selected, events);
        agenda.removeAllViews();
        TextView title = ui.label(format("EEEEdMMMM", selected.atStartOfDay()), 17, ui.text, true);
        title.setPadding(ui.dp(20), ui.dp(18), ui.dp(20), ui.dp(12));
        agenda.addView(title);
        if (!hasPermission()) {
            LinearLayout group = ui.group();
            ui.addRow(group, ui.actionRow(getString(R.string.settings_apple_allow), false,
                    () -> withPermission(this::load)), SettingsUi.inset(false));
            agenda.addView(group, ui.groupParams());
            agenda.addView(ui.footer(getString(R.string.calendar_permission)));
            return;
        }
        List<Event> today = events.get(selected);
        if (today == null) {
            TextView none = ui.label(getString(R.string.calendar_none), 17, ui.secondary, false);
            none.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), 0);
            agenda.addView(none);
            return;
        }
        LinearLayout group = ui.group();
        for (Event event : today) ui.addRow(group, eventRow(event), SettingsUi.inset(false) + 14);
        agenda.addView(group, ui.groupParams());
    }

    /** A coloured bar, the title and place, and the times on the right. */
    private View eventRow(Event event) {
        LinearLayout row = ui.baseRow(() -> showEvent(event));
        row.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
        View bar = new View(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(event.color);
        shape.setCornerRadius(ui.dp(2));
        bar.setBackground(shape);
        LinearLayout.LayoutParams barParams = new LinearLayout.LayoutParams(ui.dp(4), ui.dp(36));
        barParams.setMarginEnd(ui.dp(10));
        row.addView(bar, barParams);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(ui.label(title(this, event), 17, ui.text, false));
        if (!event.location.isEmpty()) {
            TextView place = ui.label(event.location, 14, ui.secondary, false);
            place.setPadding(0, ui.dp(4), 0, 0);
            texts.addView(place);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        boolean starts = event.start.toLocalDate().equals(selected);
        boolean ends = event.end.toLocalDate().equals(selected);
        String times = event.allDay || !starts && !ends ? getString(R.string.calendar_all_day)
                : (starts ? time(event.start) : "…") + "\n" + (ends ? time(event.end) : "…");
        TextView when = ui.label(times, 14, ui.secondary, false);
        when.setGravity(Gravity.END);
        when.setLineSpacing(ui.dp(3), 1);
        row.addView(when);
        return row;
    }

    /** An event's title, or "New Event" for one without. */
    static String title(Context context, Event event) {
        return event.title.isEmpty() ? context.getString(R.string.calendar_untitled) : event.title;
    }

    private String format(String skeleton, LocalDateTime at) {
        Locale locale = Locale.getDefault();
        return at.format(DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale));
    }

    private String time(LocalDateTime at) {
        return format(DateFormat.is24HourFormat(this) ? "Hm" : "hma", at);
    }

    // ---- Panel: an event, or the editor ----

    /** Opens a page on top with a left and a right button; returns where its content goes. */
    private LinearLayout openPanel(int leftRes, int titleRes, int rightRes, Runnable onRight) {
        closePanel();
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundColor(ui.background);
        sheet.setClickable(true); // touches don't reach the month below
        FrameLayout bar = new FrameLayout(this);
        bar.setPadding(ui.dp(20), ui.dp(6), ui.dp(20), 0);
        bar.addView(barText(leftRes, false, this::closePanel), new FrameLayout.LayoutParams(-2, -2, Gravity.START));
        TextView title = ui.label(getString(titleRes), 17, ui.text, true);
        bar.addView(title, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        if (rightRes != 0) {
            bar.addView(barText(rightRes, true, onRight), new FrameLayout.LayoutParams(-2, -2, Gravity.END));
        }
        sheet.addView(bar);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, ui.dp(12), 0, ui.dp(24));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(content);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(-1, -1);
        panel = sheet;
        root.addView(sheet, params);
        sheet.setAlpha(0);
        sheet.setTranslationY(ui.dp(40));
        sheet.animate().alpha(1).translationY(0).setDuration(200).start();
        return content;
    }

    private void closePanel() {
        if (panel == null) return;
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(panel.getWindowToken(), 0);
        root.removeView(panel);
        panel = null;
    }

    private void showEvent(Event event) {
        boolean canEdit = event.writable && !event.repeats;
        LinearLayout content = openPanel(R.string.calendar_close, R.string.calendar_event,
                canEdit ? R.string.calendar_edit : 0, () -> edit(event));
        TextView title = ui.label(title(this, event), 24, ui.text, true);
        title.setPadding(ui.dp(20), ui.dp(4), ui.dp(20), ui.dp(16));
        content.addView(title);
        LinearLayout about = ui.group();
        float inset = SettingsUi.inset(false);
        ui.addRow(about, ui.row(0, 0, getString(R.string.calendar_starts), moment(event.start, event.allDay), null), inset);
        ui.addRow(about, ui.row(0, 0, getString(R.string.calendar_ends), moment(event.end, event.allDay), null), inset);
        if (!event.location.isEmpty()) {
            LinearLayout place = ui.baseRow(null); // may need several lines
            place.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
            place.addView(ui.label(event.location, 17, ui.text, false));
            ui.addRow(about, place, inset);
        }
        ui.addRow(about, ui.row(0, 0, getString(R.string.calendar_calendar), event.calendarName, null), inset);
        content.addView(about, ui.groupParams());
        if (event.repeats) content.addView(ui.footer(getString(R.string.calendar_repeats)));
        if (!event.writable) return;
        LinearLayout actions = ui.group();
        ui.addRow(actions, ui.actionRow(getString(R.string.calendar_delete), true, () -> new IosDialog(this)
                .title(getString(event.repeats ? R.string.calendar_delete_all : R.string.calendar_delete_one))
                .button(R.string.calendar_delete, IosDialog.Style.DESTRUCTIVE, () -> change(() -> store.delete(event)))
                .button(R.string.settings_cancel, IosDialog.Style.STRONG, null).show()), inset);
        LinearLayout.LayoutParams params = ui.groupParams();
        params.topMargin = ui.dp(24);
        content.addView(actions, params);
    }

    private String moment(LocalDateTime at, boolean allDay) {
        return format("EEEdMMMy", at) + (allDay ? "" : "  " + time(at));
    }

    /** A new event on the chosen day, at the next full hour. */
    private void addEvent() {
        Event event = new Event();
        event.start = selected.atTime(LocalTime.now().truncatedTo(ChronoUnit.HOURS)).plusHours(1);
        if (!event.start.toLocalDate().equals(selected)) event.start = selected.atTime(23, 0);
        event.end = event.start.plusHours(1);
        edit(event);
    }

    /** The editor. It works on a copy, so Cancel leaves the event alone. */
    private void edit(Event original) {
        Event event = new Event();
        event.id = original.id;
        event.title = original.title;
        event.location = original.location;
        event.start = original.start;
        event.end = original.end;
        event.allDay = original.allDay;
        event.calendarId = original.calendarId;

        EditText title = field(R.string.calendar_title, event.title);
        EditText place = field(R.string.calendar_location, event.location);
        boolean isNew = event.id == 0;
        LinearLayout content = openPanel(R.string.settings_cancel, isNew ? R.string.calendar_new : R.string.calendar_edit_event,
                isNew ? R.string.calendar_add : R.string.widget_done, () -> {
                    event.title = title.getText().toString().trim();
                    event.location = place.getText().toString().trim();
                    selected = event.start.toLocalDate();
                    month = YearMonth.from(selected);
                    change(() -> store.save(event));
                });
        float inset = SettingsUi.inset(false);
        LinearLayout names = ui.group();
        ui.addRow(names, title, inset);
        ui.addRow(names, place, inset);
        content.addView(names, ui.groupParams());
        LinearLayout times = ui.group();
        LinearLayout.LayoutParams params = ui.groupParams();
        params.topMargin = ui.dp(24);
        content.addView(times, params);
        fillTimes(times, event);
        if (!isNew) return;
        load(store::targets, targets -> {
            if (targets.size() < 2 || !content.isAttachedToWindow()) return;
            LinearLayout calendars = ui.group();
            content.addView(ui.header(getString(R.string.calendar_calendar)));
            content.addView(calendars, ui.groupParams());
            fillCalendars(calendars, targets, event);
        });
    }

    private EditText field(int hintRes, String value) {
        EditText field = new EditText(this);
        field.setHint(hintRes);
        field.setText(value);
        field.setBackground(null);
        field.setTextSize(17);
        field.setTextColor(ui.text);
        field.setHintTextColor(ui.secondary);
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(12));
        return field;
    }

    /** All-day, and the dates and times; drawn again after each change. */
    private void fillTimes(LinearLayout group, Event event) {
        group.removeAllViews();
        float inset = SettingsUi.inset(false);
        ui.addRow(group, ui.switchRow(0, 0, getString(R.string.calendar_all_day), event.allDay, on -> {
            event.allDay = on;
            if (!on && !event.end.isAfter(event.start)) event.end = event.start.plusHours(1);
            group.post(() -> fillTimes(group, event));
        }), inset);
        Consumer<LocalDateTime> setStart = event::moveStart;
        Consumer<LocalDateTime> setEnd = to -> event.end = to.isBefore(event.start) ? event.start : to;
        addMoment(group, R.string.calendar_starts, event.start, setStart, event);
        addMoment(group, R.string.calendar_ends, event.end, setEnd, event);
    }

    private void addMoment(LinearLayout group, int nameRes, LocalDateTime at, Consumer<LocalDateTime> set, Event event) {
        float inset = SettingsUi.inset(false);
        ui.addRow(group, ui.row(0, 0, getString(nameRes), format("EEEdMMMy", at), () -> pickDate(at.toLocalDate(), day -> {
            set.accept(day.atTime(at.toLocalTime()));
            fillTimes(group, event);
        })), inset);
        if (event.allDay) return;
        ui.addRow(group, ui.row(0, 0, getString(R.string.calendar_time), time(at), () -> pickTime(at.toLocalTime(), to -> {
            set.accept(at.toLocalDate().atTime(to));
            fillTimes(group, event);
        })), inset);
    }

    /** A month to pick a day from, with arrows and swipes for other months. */
    private void pickDate(LocalDate chosen, Consumer<LocalDate> then) {
        IosDialog dialog = new IosDialog(this).width(340);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = ui.label("", 17, ui.text, true);
        YearMonth[] shown = { YearMonth.from(chosen) };
        MonthView[] grid = new MonthView[1];
        Consumer<Integer> turn = months -> {
            shown[0] = shown[0].plusMonths(months);
            name.setText(format("yMMMM", shown[0].atDay(1).atStartOfDay()));
            grid[0].show(shown[0], chosen, Collections.emptyMap());
        };
        grid[0] = new MonthView(this, ui, new MonthView.Listener() {
            @Override public void onDay(LocalDate day) {
                dialog.dismiss();
                then.accept(day);
            }

            @Override public void onSwipe(int months) { turn.accept(months); }
        });
        bar.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView back = barIcon(R.drawable.ic_settings_chevron, R.string.calendar_previous, 15, () -> turn.accept(-1));
        back.setRotation(180);
        bar.addView(back);
        bar.addView(barIcon(R.drawable.ic_settings_chevron, R.string.calendar_next, 15, () -> turn.accept(1)));
        content.addView(bar);
        content.addView(grid[0], new LinearLayout.LayoutParams(-1, ui.dp(280)));
        turn.accept(0);
        dialog.view(content).cancel().show();
    }

    /** Wheels for the hour and the minute, and for AM or PM where the device shows those. */
    private void pickTime(LocalTime chosen, Consumer<LocalTime> then) {
        boolean full = DateFormat.is24HourFormat(this);
        String[] hours = new String[full ? 24 : 12];
        for (int i = 0; i < hours.length; i++) hours[i] = full ? String.format(Locale.getDefault(), "%02d", i) : String.valueOf(i == 0 ? 12 : i);
        String[] minutes = new String[60];
        for (int i = 0; i < minutes.length; i++) minutes[i] = String.format(Locale.getDefault(), "%02d", i);
        WheelView hour = new WheelView(this, ui, hours, chosen.getHour() % hours.length);
        WheelView minute = new WheelView(this, ui, minutes, chosen.getMinute());
        WheelView half = new WheelView(this, ui, DateFormatSymbols.getInstance().getAmPmStrings(), chosen.getHour() / 12);
        FrameLayout content = new FrameLayout(this);
        View middle = new View(this); // marks the chosen row
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(getColor(R.color.menu_pressed));
        shape.setCornerRadius(ui.dp(8));
        middle.setBackground(shape);
        content.addView(middle, new FrameLayout.LayoutParams(-1, ui.dp(36), Gravity.CENTER));
        LinearLayout wheels = new LinearLayout(this);
        for (WheelView wheel : full ? new WheelView[] { hour, minute } : new WheelView[] { hour, minute, half }) {
            wheels.addView(wheel, new LinearLayout.LayoutParams(0, wheel.wheelHeight(), 1));
        }
        content.addView(wheels);
        new IosDialog(this).title(getString(R.string.calendar_time)).view(content).cancel()
                .button(R.string.widget_done, IosDialog.Style.STRONG, () -> then.accept(LocalTime.of(
                        hour.selected() + (full ? 0 : 12 * half.selected()), minute.selected()))).show();
    }

    private void fillCalendars(LinearLayout group, List<EventStore.Target> targets, Event event) {
        group.removeAllViews();
        if (event.calendarId == 0) event.calendarId = targets.get(0).id;
        for (EventStore.Target target : targets) {
            ui.addRow(group, ui.checkRow(target.name, target.id == event.calendarId, () -> {
                event.calendarId = target.id;
                fillCalendars(group, targets, event);
            }), SettingsUi.inset(false));
        }
    }

    // ---- Events ----

    /** Reads the shown weeks again. */
    private void load() {
        if (!hasPermission()) return;
        LocalDate from = MonthView.firstDay(month);
        LocalDate to = MonthView.lastDay(month);
        int request = ++generation;
        load(() -> Event.byDay(store.load(from, to), from, to), loaded -> {
            if (request != generation) return;
            events = loaded;
            refresh();
        });
    }

    /** Saves or deletes, and closes the panel if that worked. */
    private void change(Supplier<Boolean> action) {
        load(action, done -> {
            if (done) closePanel();
            else Toast.makeText(this, R.string.calendar_failed, Toast.LENGTH_LONG).show();
            refresh();
            load();
        });
    }

    /** Runs {@code work} off the main thread and gives its answer to {@code then}. */
    private <T> void load(Supplier<T> work, Consumer<T> then) {
        worker.execute(() -> {
            T result;
            try {
                result = work.get();
            } catch (RuntimeException e) { // no calendar storage, or the permission was just taken away
                Log.w(TAG, "Calendar storage failed", e);
                handler.post(() -> Toast.makeText(this, R.string.calendar_failed, Toast.LENGTH_LONG).show());
                return;
            }
            handler.post(() -> then.accept(result));
        });
    }

    // ---- Permission ----

    private boolean hasPermission() {
        for (String permission : PERMISSIONS) {
            if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    private void withPermission(Runnable action) {
        if (hasPermission()) action.run();
        else requestPermissions(PERMISSIONS, REQUEST_CALENDAR);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQUEST_CALENDAR || results.length == 0) return;
        if (!hasPermission() && !shouldShowRequestPermissionRationale(PERMISSIONS[0])) { // Android won't ask again
            startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", getPackageName(), null)));
        }
        watch();
        refresh();
        load();
    }

    // ---- Lifecycle ----

    private void handleBack() {
        if (panel != null) closePanel();
        else finish();
    }

    @SuppressLint("GestureBackNavigation") // Android 13+ uses AppWindow.onBack
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        handleBack();
    }

    @Override protected void onStart() {
        super.onStart();
        if (dark != LunaTheme.isDark(this)) { // changed in Luna Settings meanwhile
            recreate();
            return;
        }
        watch();
        refresh(); // the date may have changed
        load();
    }

    /** Hears about changes by other apps and syncs; Android refuses that without the permission. */
    private void watch() {
        if (hasPermission()) getContentResolver().registerContentObserver(CalendarContract.CONTENT_URI, true, observer);
    }

    @Override protected void onStop() {
        getContentResolver().unregisterContentObserver(observer);
        super.onStop();
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        buildPage();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putLong(STATE_DAY, selected.toEpochDay());
    }

    @Override protected void onDestroy() {
        worker.shutdown();
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }
}
