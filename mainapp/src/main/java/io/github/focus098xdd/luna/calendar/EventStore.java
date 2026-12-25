package io.github.focus098xdd.luna.calendar;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.CalendarContract;
import android.provider.CalendarContract.Calendars;
import android.provider.CalendarContract.Events;
import android.provider.CalendarContract.Instances;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * The events in Android's own calendar storage, which every calendar app and account shares. Without an
 * account it makes a calendar that stays on this device. Slow: not for the main thread.
 */
final class EventStore {
    /** A calendar that events can be added to. */
    static final class Target {
        final long id;
        final String name;

        Target(long id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private static final String LOCAL_NAME = "Luna";
    private static final int LOCAL_COLOR = 0xFFFF3B30;

    private final ContentResolver resolver;

    EventStore(Context context) {
        resolver = context.getContentResolver();
    }

    /** Everything from one day to another, both included. */
    List<Event> load(LocalDate from, LocalDate to) {
        // A day more on both sides: all-day events are kept in UTC.
        Uri.Builder range = Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(range, from.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
        ContentUris.appendId(range, to.plusDays(2).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli());
        String[] columns = { Instances.EVENT_ID, Instances.TITLE, Instances.EVENT_LOCATION, Instances.BEGIN, Instances.END,
                Instances.ALL_DAY, Instances.CALENDAR_ID, Instances.CALENDAR_DISPLAY_NAME, Instances.DISPLAY_COLOR,
                Instances.RRULE, Instances.RDATE, Instances.ORIGINAL_ID, Instances.CALENDAR_ACCESS_LEVEL };
        List<Event> events = new ArrayList<>();
        try (Cursor row = resolver.query(range.build(), columns, Instances.VISIBLE + "=1", null, null)) {
            while (row != null && row.moveToNext()) {
                Event event = new Event();
                event.id = row.getLong(0);
                event.title = text(row, 1);
                event.location = text(row, 2);
                event.setTimes(row.getLong(3), row.getLong(4), row.getInt(5) != 0, ZoneId.systemDefault());
                event.calendarId = row.getLong(6);
                event.calendarName = text(row, 7);
                event.color = row.getInt(8) | 0xFF000000;
                event.repeats = !text(row, 9).isEmpty() || !text(row, 10).isEmpty() || !text(row, 11).isEmpty();
                event.writable = row.getInt(12) >= Calendars.CAL_ACCESS_CONTRIBUTOR;
                events.add(event);
            }
        }
        return events;
    }

    private static String text(Cursor row, int column) {
        String value = row.getString(column);
        return value == null ? "" : value;
    }

    /** The calendars that can be written to, the main one first. */
    List<Target> targets() {
        List<Target> targets = new ArrayList<>();
        try (Cursor row = resolver.query(Calendars.CONTENT_URI, new String[] { Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME },
                Calendars.VISIBLE + "=1 AND " + Calendars.CALENDAR_ACCESS_LEVEL + ">=" + Calendars.CAL_ACCESS_CONTRIBUTOR,
                null, Calendars.IS_PRIMARY + " DESC, " + Calendars._ID)) {
            while (row != null && row.moveToNext()) targets.add(new Target(row.getLong(0), text(row, 1)));
        }
        return targets;
    }

    /** Adds or changes an event; false if Android didn't take it. */
    boolean save(Event event) {
        long[] times = event.times(ZoneId.systemDefault());
        ContentValues values = new ContentValues();
        values.put(Events.TITLE, event.title);
        values.put(Events.EVENT_LOCATION, event.location);
        values.put(Events.DTSTART, times[0]);
        values.put(Events.DTEND, times[1]);
        values.put(Events.ALL_DAY, event.allDay ? 1 : 0);
        values.put(Events.EVENT_TIMEZONE, event.allDay ? "UTC" : ZoneId.systemDefault().getId());
        if (event.id != 0) return resolver.update(uri(event), values, null, null) > 0;
        long calendar = event.calendarId != 0 ? event.calendarId : defaultCalendar();
        if (calendar == 0) return false;
        values.put(Events.CALENDAR_ID, calendar);
        return resolver.insert(Events.CONTENT_URI, values) != null;
    }

    /** Deletes an event; a repeating one with all its repeats. */
    boolean delete(Event event) {
        return resolver.delete(uri(event), null, null) > 0;
    }

    private static Uri uri(Event event) {
        return ContentUris.withAppendedId(Events.CONTENT_URI, event.id);
    }

    private long defaultCalendar() {
        List<Target> targets = targets();
        if (!targets.isEmpty()) return targets.get(0).id;
        // Only a "sync adapter" may add calendars; for local ones any app may act as one.
        Uri calendars = Calendars.CONTENT_URI.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(Calendars.ACCOUNT_NAME, LOCAL_NAME)
                .appendQueryParameter(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL).build();
        ContentValues values = new ContentValues();
        values.put(Calendars.ACCOUNT_NAME, LOCAL_NAME);
        values.put(Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL);
        values.put(Calendars.OWNER_ACCOUNT, LOCAL_NAME);
        values.put(Calendars.NAME, LOCAL_NAME);
        values.put(Calendars.CALENDAR_DISPLAY_NAME, LOCAL_NAME);
        values.put(Calendars.CALENDAR_COLOR, LOCAL_COLOR);
        values.put(Calendars.CALENDAR_ACCESS_LEVEL, Calendars.CAL_ACCESS_OWNER);
        values.put(Calendars.VISIBLE, 1);
        values.put(Calendars.SYNC_EVENTS, 1);
        Uri made = resolver.insert(calendars, values);
        return made == null ? 0 : ContentUris.parseId(made);
    }
}
