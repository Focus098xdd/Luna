package io.github.focus098xdd.luna.overlay;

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
}
