package io.github.focus098xdd.luna.widgets;

/**
 * Where a widget fits on the home grid (pages of 6 x 4 slots, slot = page * 24 + row * 6 +
 * column). A widget covers a rectangle of slots inside one page. Plain Java, unit-tested.
 */
public final class WidgetPlacement {
    public static final int COLUMNS = 6;
    public static final int ROWS = 4;
    public static final int PAGE_SIZE = COLUMNS * ROWS;

    /** Static helpers only. */
    private WidgetPlacement() { }

    /** The slots covered by a columns x rows widget whose top-left cell is slot. */
    public static int[] covered(int slot, int columns, int rows) {
        int[] slots = new int[columns * rows];
        for (int row = 0; row < rows; row++) {
            for (int column = 0; column < columns; column++) {
                slots[row * columns + column] = slot + row * COLUMNS + column;
            }
        }
        return slots;
    }

    /**
     * True if a columns x rows widget can have its top-left cell at slot: it stays inside the
     * page and covers no occupied slot (slots past the end of {@code occupied} are free).
     */
    public static boolean fits(boolean[] occupied, int slot, int columns, int rows) {
        if (slot < 0) return false;
        int inPage = slot % PAGE_SIZE;
        if (inPage % COLUMNS + columns > COLUMNS || inPage / COLUMNS + rows > ROWS) return false;
        for (int covered : covered(slot, columns, rows)) {
            if (covered < occupied.length && occupied[covered]) return false;
        }
        return true;
    }

    /** The first slot (reading order, page by page) where the widget fits; a new page if none. */
    public static int findSlot(boolean[] occupied, int columns, int rows) {
        int slot = 0;
        while (!fits(occupied, slot, columns, rows)) slot++;
        return slot;
    }

    /** The slot nearest to {@code slot} on its page whose rectangle stays inside the page. */
    public static int clampToPage(int slot, int columns, int rows) {
        int page = slot / PAGE_SIZE;
        int inPage = slot % PAGE_SIZE;
        int column = Math.min(inPage % COLUMNS, COLUMNS - columns);
        int row = Math.min(inPage / COLUMNS, ROWS - rows);
        return page * PAGE_SIZE + row * COLUMNS + column;
    }
}
