package io.github.focus098xdd.luna.widgets;

/**
 * A widget on the home grid: its kind and size, and the grid slot of its top-left cell
 * (slot = page * 24 + row * 6 + column, like app icons).
 */
public final class PlacedWidget {
    private static final String SEPARATOR = "\t";

    public final WidgetCatalog.Kind kind;
    public final WidgetCatalog.Size size;
    public final int slot;

    /** A widget of kind and size whose top-left cell is slot. */
    public PlacedWidget(WidgetCatalog.Kind kind, WidgetCatalog.Size size, int slot) {
        this.kind = kind;
        this.size = size;
        this.slot = slot;
    }

    /** The same widget at another slot. */
    public PlacedWidget movedTo(int newSlot) {
        return new PlacedWidget(kind, size, newSlot);
    }

    /** The grid slots this widget covers. */
    public int[] slots() {
        return WidgetPlacement.covered(slot, size.columns, size.rows);
    }

    /** One line for the saved layout: kind, size and slot. */
    public String encode() {
        return kind.name() + SEPARATOR + size.name() + SEPARATOR + slot;
    }

    /** Reads a line written by {@link #encode}; null if it is not one. */
    public static PlacedWidget decode(String line) {
        String[] parts = line.split(SEPARATOR);
        if (parts.length != 3) return null;
        try {
            int slot = Integer.parseInt(parts[2]);
            if (slot < 0) return null;
            return new PlacedWidget(WidgetCatalog.Kind.valueOf(parts[0]), WidgetCatalog.Size.valueOf(parts[1]), slot);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
