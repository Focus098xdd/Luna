package io.github.focus098xdd.luna.widgets;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Where widgets fit on the 6 x 4 home grid, and how they are saved. */
public class WidgetPlacementTest {
    /** A page with the given slots taken. */
    private static boolean[] page(int... taken) {
        boolean[] occupied = new boolean[WidgetPlacement.PAGE_SIZE];
        for (int slot : taken) occupied[slot] = true;
        return occupied;
    }

    @Test public void coveredSlotsFormARectangle() {
        assertArrayEquals(new int[] { 7, 8, 13, 14 }, WidgetPlacement.covered(7, 2, 2));
    }

    @Test public void firstFreeSpaceOnAnEmptyPageIsTheTopLeft() {
        assertEquals(0, WidgetPlacement.findSlot(page(), 2, 2));
        assertEquals(0, WidgetPlacement.findSlot(page(), 4, 4));
    }

    @Test public void skipsOccupiedSlotsAndNeverWrapsRows() {
        // Slot 1 is taken, so a 2 x 2 widget starts at column 2; a 4-wide one cannot start at
        // column 2 of a row whose first slots are blocked without sticking out past column 5.
        assertEquals(2, WidgetPlacement.findSlot(page(1), 2, 2));
        assertEquals(2, WidgetPlacement.findSlot(page(1), 4, 2));
        assertFalse(WidgetPlacement.fits(page(), 3, 4, 2));
        assertFalse(WidgetPlacement.fits(page(), 18, 2, 2)); // would leave the bottom of the page
        assertTrue(WidgetPlacement.fits(page(), 16, 2, 2));
    }

    @Test public void aFullPageSendsTheWidgetToANewPage() {
        // The default layout: apps in the bottom row leave no room for a 4 x 4 widget.
        assertEquals(WidgetPlacement.PAGE_SIZE, WidgetPlacement.findSlot(page(18, 19, 20), 4, 4));
        assertEquals(0, WidgetPlacement.findSlot(page(18, 19, 20), 4, 2));
    }

    @Test public void clampPullsAWidgetBackInsideItsPage() {
        assertEquals(4, WidgetPlacement.clampToPage(5, 2, 2));
        assertEquals(24 + 12 + 2, WidgetPlacement.clampToPage(24 + 23, 4, 2));
        assertEquals(8, WidgetPlacement.clampToPage(8, 2, 2));
    }

    @Test public void placedWidgetSurvivesEncoding() {
        PlacedWidget widget = new PlacedWidget(WidgetCatalog.Kind.WEATHER, WidgetCatalog.Size.MEDIUM, 30);
        PlacedWidget decoded = PlacedWidget.decode(widget.encode());
        assertNotNull(decoded);
        assertEquals(WidgetCatalog.Kind.WEATHER, decoded.kind);
        assertEquals(WidgetCatalog.Size.MEDIUM, decoded.size);
        assertEquals(30, decoded.slot);
        assertNull(PlacedWidget.decode("NOPE\tSMALL\t3"));
        assertNull(PlacedWidget.decode("CLOCK\tSMALL"));
    }
}
