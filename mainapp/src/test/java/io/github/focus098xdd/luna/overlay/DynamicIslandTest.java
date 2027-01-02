package io.github.focus098xdd.luna.overlay;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Notification;

import org.junit.Test;

public class DynamicIslandTest {
    @Test public void onlyACallThatRingsCounts() {
        assertTrue(DynamicIsland.isRinging(Notification.CATEGORY_CALL, Notification.CallStyle.CALL_TYPE_INCOMING, true, false));
        assertTrue(DynamicIsland.isRinging(null, Notification.CallStyle.CALL_TYPE_INCOMING, false, true));
        assertFalse(DynamicIsland.isRinging(null, Notification.CallStyle.CALL_TYPE_INCOMING, false, false)); // open in the phone app
        assertFalse(DynamicIsland.isRinging(Notification.CATEGORY_CALL, Notification.CallStyle.CALL_TYPE_ONGOING, true, true)); // answered
        // Apps that don't use Android's own call notification
        assertTrue(DynamicIsland.isRinging(Notification.CATEGORY_CALL, Notification.CallStyle.CALL_TYPE_UNKNOWN, true, false));
        assertFalse(DynamicIsland.isRinging(Notification.CATEGORY_CALL, Notification.CallStyle.CALL_TYPE_UNKNOWN, false, false));
        assertFalse(DynamicIsland.isRinging(Notification.CATEGORY_ALARM, Notification.CallStyle.CALL_TYPE_UNKNOWN, true, false)); // wants the screen, too
    }

    @Test public void onlyACallUnderWayIsTimed() {
        assertTrue(DynamicIsland.isOngoing(null, Notification.CallStyle.CALL_TYPE_ONGOING, false));
        assertFalse(DynamicIsland.isOngoing(Notification.CATEGORY_CALL, Notification.CallStyle.CALL_TYPE_INCOMING, true));
        assertTrue(DynamicIsland.isOngoing(Notification.CATEGORY_CALL, Notification.CallStyle.CALL_TYPE_UNKNOWN, true));
        assertFalse(DynamicIsland.isOngoing(Notification.CATEGORY_CALL, Notification.CallStyle.CALL_TYPE_UNKNOWN, false)); // a missed call
        assertFalse(DynamicIsland.isOngoing(null, Notification.CallStyle.CALL_TYPE_UNKNOWN, true)); // a stopwatch
    }

    @Test public void aMovedPillStaysOnTheScreen() {
        assertEquals(0, DynamicIsland.keepOnScreen(0, 300, 1000, 10));
        assertEquals(200, DynamicIsland.keepOnScreen(200, 300, 1000, 10));
        assertEquals(-340, DynamicIsland.keepOnScreen(-500, 300, 1000, 10));
        assertEquals(0, DynamicIsland.keepOnScreen(50, 990, 1000, 10)); // fills the screen
    }

    @Test public void theTextStaysBelowTheCameraAtEverySize() {
        assertEquals(16, DynamicIsland.cameraRoom(44, 28, 24, 1f));
        assertEquals(44, DynamicIsland.cameraRoom(44, 34, 24, .5f)); // the middle stays 24 below 44
        assertEquals(8, DynamicIsland.cameraRoom(44, 28, 24, 2f));
        assertEquals(0, DynamicIsland.cameraRoom(44, 90, 24, 1f)); // moved below it
    }

    @Test public void theBatteryIsToldLowOnceAt20AndAt10() {
        assertTrue(DynamicIsland.isLow(21, 20));
        assertFalse(DynamicIsland.isLow(20, 19));
        assertTrue(DynamicIsland.isLow(11, 10));
        assertTrue(DynamicIsland.isLow(50, 5));
        assertFalse(DynamicIsland.isLow(-1, 5)); // Luna has just started
        assertFalse(DynamicIsland.isLow(21, -1));
    }
}
