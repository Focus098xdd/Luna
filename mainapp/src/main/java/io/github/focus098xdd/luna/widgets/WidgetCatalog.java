package io.github.focus098xdd.luna.widgets;

import io.github.focus098xdd.luna.R;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The widgets Luna offers in the widget gallery: each kind has a name, description, icon,
 * tile colour and the sizes it comes in. {@link WidgetViews} creates the view that draws a
 * kind, both for the gallery preview and on the home grid ({@link PlacedWidget}).
 */
public final class WidgetCatalog {
    /**
     * Widget sizes, sitting in the home grid the way app icons do: centred across their
     * columns, from the first row's icon top to the last row's icon bottom (the label line
     * under them stays free). The standard sizes follow 2x2, 3x2 and 3x4 cells; Photos has
     * its own 2x2, 3x2 and 4x2 variants.
     */
    public enum Size {
        SMALL(R.string.widget_size_small, 2, 2, 200f, 200f, 240f),
        MEDIUM(R.string.widget_size_medium, 3, 2, 400f, 200f, 480f),
        LARGE(R.string.widget_size_large, 3, 4, 400f, 460f, 480f),
        // Appended so existing saved enum names remain valid; PHOTOS uses these variants only.
        PHOTO_SMALL(R.string.widget_size_small, 2, 2, 200f, 200f, 240f),
        PHOTO_MEDIUM(R.string.widget_size_medium, 3, 2, 330f, 200f, 360f),
        PHOTO_LARGE(R.string.widget_size_large, 4, 2, 440f, 200f, 480f);

        final int labelRes;
        public final int columns;
        public final int rows;
        /** The size on the home grid, in design units. */
        public final float gridWidth;
        public final float gridHeight;
        /** The width the widget's drawing is laid out for (it draws in units of width / designWidth). */
        final float designWidth;

        /** A size with its label, its cells, its size on the grid and its drawing width. */
        Size(int labelRes, int columns, int rows, float gridWidth, float gridHeight, float designWidth) {
            this.labelRes = labelRes;
            this.columns = columns;
            this.rows = rows;
            this.gridWidth = gridWidth;
            this.gridHeight = gridHeight;
            this.designWidth = designWidth;
        }
    }

    public enum Kind {
        CLOCK(R.string.widget_clock, R.string.widget_clock_description, R.drawable.ic_widget_clock, 0xFFFF9500),
        BATTERY(R.string.widget_battery, R.string.widget_battery_description, R.drawable.ic_widget_battery, 0xFF34C759),
        CALENDAR(R.string.widget_calendar, R.string.widget_calendar_description, R.drawable.ic_widget_calendar, 0xFFFF3B30),
        WEATHER(R.string.widget_weather, R.string.widget_weather_description, R.drawable.ic_widget_weather, 0xFF32ADE6),
        MUSIC(R.string.widget_music, R.string.widget_music_description, R.drawable.ic_track_play, 0xFFFF2D55),
        PHOTOS(R.string.widget_photos, R.string.widget_photos_description, R.drawable.ic_menu_wallpaper, 0xFF5856D6);

        final int nameRes;
        final int descriptionRes;
        final int iconRes;
        final int color;

        /** A widget kind with its name, description, icon and tile colour. */
        Kind(int nameRes, int descriptionRes, int iconRes, int color) {
            this.nameRes = nameRes;
            this.descriptionRes = descriptionRes;
            this.iconRes = iconRes;
            this.color = color;
        }

        /** The sizes this kind comes in. */
        List<Size> sizes() {
            if (this == PHOTOS) {
                return Collections.unmodifiableList(Arrays.asList(
                        Size.PHOTO_SMALL, Size.PHOTO_MEDIUM, Size.PHOTO_LARGE));
            }
            return Collections.unmodifiableList(Arrays.asList(
                    Size.SMALL, Size.MEDIUM, Size.LARGE));
        }
    }

    /** Constants only. */
    private WidgetCatalog() { }
}
