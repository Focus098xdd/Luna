package io.github.focus098xdd.luna.widgets;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

/**
 * A widget on the home grid: its kind and size, and the grid slot of its top-left cell
 * (slot = page * 24 + row * 6 + column, like app icons).
 */
public final class PlacedWidget {
    private static final String SEPARATOR = "\t";

    public final WidgetCatalog.Kind kind;
    public final WidgetCatalog.Size size;
    public final int slot;
    /** Stable identity lets each Photos widget keep its own selected image when moved. */
    public final String id;
    /** The provider class of a {@link WidgetCatalog.Kind#CUSTOM} widget (package/class); null for Luna's own. */
    public final String provider;

    /** A widget of kind and size whose top-left cell is slot. */
    public PlacedWidget(WidgetCatalog.Kind kind, WidgetCatalog.Size size, int slot) {
        this(kind, size, slot, null);
    }

    /** The same, from another app's provider if that isn't null. */
    public PlacedWidget(WidgetCatalog.Kind kind, WidgetCatalog.Size size, int slot, String provider) {
        this(kind, size, slot, UUID.randomUUID().toString(), provider);
    }

    private PlacedWidget(WidgetCatalog.Kind kind, WidgetCatalog.Size size, int slot, String id, String provider) {
        this.kind = kind;
        this.size = size;
        this.slot = slot;
        this.id = id;
        this.provider = provider;
    }

    /** The same widget at another slot. */
    public PlacedWidget movedTo(int newSlot) {
        return new PlacedWidget(kind, size, newSlot, id, provider);
    }

    /** The grid slots this widget covers. */
    public int[] slots() {
        return WidgetPlacement.covered(slot, size.columns, size.rows);
    }

    /** One line for the saved layout: kind, size, slot, id and, for a custom widget, its provider. */
    public String encode() {
        return kind.name() + SEPARATOR + size.name() + SEPARATOR + slot + SEPARATOR + id
                + (provider == null ? "" : SEPARATOR + provider);
    }

    /** Reads a line written by {@link #encode}; null if it is not one. */
    public static PlacedWidget decode(String line) {
        String[] parts = line.split(SEPARATOR);
        if (parts.length < 3 || parts.length > 5) return null;
        try {
            int slot = Integer.parseInt(parts[2]);
            if (slot < 0) return null;
            WidgetCatalog.Kind kind = WidgetCatalog.Kind.valueOf(parts[0]);
            WidgetCatalog.Size size = WidgetCatalog.Size.valueOf(parts[1]);
            if ((kind == WidgetCatalog.Kind.CUSTOM) != (parts.length == 5)) return null;
            String id = parts.length >= 4 && !parts[3].isEmpty()
                    ? parts[3] : UUID.nameUUIDFromBytes(line.getBytes(StandardCharsets.UTF_8)).toString();
            if (kind == WidgetCatalog.Kind.PHOTOS) {
                // Keep old saved Photos widgets while moving them to Photos' own size family.
                if (size == WidgetCatalog.Size.SMALL) size = WidgetCatalog.Size.PHOTO_SMALL;
                else if (size == WidgetCatalog.Size.MEDIUM) size = WidgetCatalog.Size.PHOTO_MEDIUM;
                else if (size == WidgetCatalog.Size.LARGE) size = WidgetCatalog.Size.PHOTO_LARGE;
                slot = WidgetPlacement.clampToPage(slot, size.columns, size.rows);
            }
            return new PlacedWidget(kind, size, slot, id, parts.length == 5 ? parts[4] : null);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
