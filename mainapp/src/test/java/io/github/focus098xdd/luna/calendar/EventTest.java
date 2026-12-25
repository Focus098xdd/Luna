package io.github.focus098xdd.luna.calendar;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

public class EventTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 25);

    private static Event event(String title, LocalDateTime start, LocalDateTime end, boolean allDay) {
        Event event = new Event();
        event.title = title;
        event.start = start;
        event.end = end;
        event.allDay = allDay;
        return event;
    }

    @Test public void allDayEventsKeepTheirDayInEveryTimeZone() {
        for (String zone : new String[] { "Asia/Bangkok", "America/Los_Angeles", "UTC" }) {
            Event day = event("", DAY.atTime(9, 30), DAY.atTime(10, 30), true);
            long[] times = day.times(ZoneId.of(zone));
            assertEquals(24 * 3600_000L, times[1] - times[0]);
            Event read = new Event();
            read.setTimes(times[0], times[1], true, ZoneId.of(zone));
            assertEquals(DAY, read.start.toLocalDate());
            assertEquals(DAY, read.lastDay());
        }
    }

    @Test public void timedEventsSurviveSaving() {
        ZoneId zone = ZoneId.of("Asia/Bangkok");
        long[] times = event("", DAY.atTime(9, 30), DAY.atTime(10, 30), false).times(zone);
        Event read = new Event();
        read.setTimes(times[0], times[1], false, zone);
        assertEquals(DAY.atTime(9, 30), read.start);
        assertArrayEquals(times, read.times(zone));
    }

    @Test public void sortsIntoDays() {
        Event late = event("late", DAY.atTime(22, 0), DAY.plusDays(1).atStartOfDay(), false); // ends at midnight
        Event early = event("early", DAY.atTime(8, 0), DAY.atTime(8, 0), false);
        Event trip = event("trip", DAY.minusDays(9).atStartOfDay(), DAY.plusDays(1).atStartOfDay(), true);
        Map<LocalDate, List<Event>> days = Event.byDay(Arrays.asList(late, early, trip), DAY.minusDays(1), DAY.plusDays(5));
        assertEquals(Arrays.asList(trip, early, late), days.get(DAY));
        assertEquals(Arrays.asList(trip), days.get(DAY.plusDays(1)));
        assertNull(days.get(DAY.plusDays(2)));
        assertNull(days.get(DAY.minusDays(2))); // before what is shown
    }

    @Test public void movingTheStartKeepsTheLength() {
        Event event = event("", DAY.atTime(9, 0), DAY.atTime(10, 30), false);
        event.moveStart(DAY.plusDays(1).atTime(23, 0));
        assertEquals(DAY.plusDays(2).atTime(0, 30), event.end);
    }

    @Test public void gridStartsOnTheFirstWeekday() {
        YearMonth december = YearMonth.of(2026, 12); // starts on a Tuesday
        assertEquals(LocalDate.of(2026, 11, 29), MonthView.firstDay(december, DayOfWeek.SUNDAY));
        assertEquals(LocalDate.of(2026, 11, 30), MonthView.firstDay(december, DayOfWeek.MONDAY));
        assertEquals(LocalDate.of(2026, 11, 1), MonthView.firstDay(YearMonth.of(2026, 11), DayOfWeek.SUNDAY));
    }
}
