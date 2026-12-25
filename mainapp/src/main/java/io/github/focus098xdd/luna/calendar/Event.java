package io.github.focus098xdd.luna.calendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** One appointment; a repeating one gives an Event for each time it happens. */
final class Event {
    /** The row in Android's calendar, or 0 for one that isn't saved yet. */
    long id;
    String title = "";
    String location = "";
    /** The first and last moment, in local time. An all-day event counts whole days, the last one included. */
    LocalDateTime start;
    LocalDateTime end;
    boolean allDay;
    /** The calendar it is in, or 0 to let {@link EventStore} choose. */
    long calendarId;
    String calendarName = "";
    int color;
    boolean repeats;
    /** Whether its calendar can be changed from here. */
    boolean writable = true;

    /** Reads Android's times: all-day events are kept as midnights in UTC, with the day after as their end. */
    void setTimes(long begin, long finish, boolean wholeDays, ZoneId zone) {
        allDay = wholeDays;
        ZoneId from = wholeDays ? ZoneOffset.UTC : zone;
        start = LocalDateTime.ofInstant(Instant.ofEpochMilli(begin), from);
        end = LocalDateTime.ofInstant(Instant.ofEpochMilli(finish), from);
        if (wholeDays) end = end.minusDays(1);
        if (end.isBefore(start)) end = start;
    }

    /** The times as Android keeps them: begin and end. */
    long[] times(ZoneId zone) {
        if (allDay) {
            return new long[] { start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
                    end.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() };
        }
        return new long[] { start.atZone(zone).toInstant().toEpochMilli(), end.atZone(zone).toInstant().toEpochMilli() };
    }

    /** The last day it touches; ending at midnight doesn't count as the next day. */
    LocalDate lastDay() {
        LocalDate day = end.toLocalDate();
        boolean atMidnight = !allDay && end.isAfter(start) && end.toLocalTime().toSecondOfDay() == 0;
        return atMidnight ? day.minusDays(1) : day;
    }

    /** Moves the start and keeps the length. */
    void moveStart(LocalDateTime to) {
        end = to.plus(java.time.Duration.between(start, end));
        start = to;
    }

    /** What happens on each day from {@code from} to {@code to}: all-day events first, then by time. */
    static Map<LocalDate, List<Event>> byDay(List<Event> events, LocalDate from, LocalDate to) {
        List<Event> sorted = new ArrayList<>(events);
        sorted.sort(Comparator.comparing((Event event) -> !event.allDay).thenComparing(event -> event.start)
                .thenComparing(event -> event.title));
        Map<LocalDate, List<Event>> days = new HashMap<>();
        for (Event event : sorted) {
            LocalDate day = event.start.toLocalDate().isBefore(from) ? from : event.start.toLocalDate();
            LocalDate last = event.lastDay().isAfter(to) ? to : event.lastDay();
            for (; !day.isAfter(last); day = day.plusDays(1)) {
                days.computeIfAbsent(day, key -> new ArrayList<>()).add(event);
            }
        }
        return days;
    }
}
