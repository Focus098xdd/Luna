package io.github.focus098xdd.luna.widgets;

import io.github.focus098xdd.luna.R;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The widgets Luna offers in the widget gallery. UI only for now: each kind has a name,
 * description, icon, tile colour and the sizes it comes in; the gallery draws a sample
 * preview from that. Placing a widget on the home screen is not implemented yet
 * ({@link WidgetGalleryController.Listener#onAddWidget}).
 */
public final class WidgetCatalog {
    /** Widget sizes in home-grid cells (6 x 4 grid). */
    public enum Size {
        SMALL(R.string.widget_size_small, 2, 2),
        MEDIUM(R.string.widget_size_medium, 4, 2),
        LARGE(R.string.widget_size_large, 4, 4);

        final int labelRes;
        final int columns;
        final int rows;

        /** A size with its label and its width and height in grid cells. */
        Size(int labelRes, int columns, int rows) {
            this.labelRes = labelRes;
            this.columns = columns;
            this.rows = rows;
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
            return Collections.unmodifiableList(Arrays.asList(Size.values()));
        }
    }

    /** Constants only. */
    private WidgetCatalog() { }
}
