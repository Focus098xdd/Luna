package io.github.focus098xdd.luna.controlcenter;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Elapsed / remaining time labels of the Now Playing view. */
public class MediaPanelTimeTest {
    @Test public void minutesAndSeconds() {
        assertEquals("0:00", MediaPanel.time(0));
        assertEquals("0:09", MediaPanel.time(9_999));
        assertEquals("3:25", MediaPanel.time(205_000));
        assertEquals("59:59", MediaPanel.time(3_599_000));
    }

    @Test public void hoursWhenLong() {
        assertEquals("1:00:00", MediaPanel.time(3_600_000));
        assertEquals("2:05:07", MediaPanel.time(7_507_000));
    }
}
