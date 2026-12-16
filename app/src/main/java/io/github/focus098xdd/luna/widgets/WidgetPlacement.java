package io.github.focus098xdd.luna.widgets;

/**
 * Where a widget fits on the home grid (pages of 24 slots, slot = page * 24 + row * columns +
 * column). A widget covers a rectangle of slots inside one page. The grid is 6 x 4 on a tablet
 * and 4 x 6 on a phone, so it is set once per process by {@link #setGrid}. Plain Java,
 * unit-tested.
 */
public final class WidgetPlacement {
    public static final int PAGE_SIZE = 24;
    /** Cells across and down; {@link #setGrid} sets these from the design canvas. */
    public static int COLUMNS = 6;
    public static int ROWS = 4;

    /** Static helpers only. */
    private WidgetPlacement() { }

    /** Sets the grid shape (4 x 6 on a phone, 6 x 4 on a tablet); the page size stays 24. */
    public static void setGrid(int columns, int rows) {
        if (columns < 1 || rows < 1 || columns * rows != PAGE_SIZE) return;
        COLUMNS = columns;
        ROWS = rows;
    }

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
