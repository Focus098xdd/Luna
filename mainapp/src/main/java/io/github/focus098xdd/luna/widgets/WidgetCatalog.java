package io.github.focus098xdd.luna.widgets;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ProviderInfo;
import android.content.pm.ResolveInfo;
import android.graphics.drawable.Drawable;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.widget.WidgetContract;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * The widgets Luna offers in the widget gallery: each kind has a name, description, icon,
 * tile colour and the sizes it comes in. {@link WidgetViews} creates the view that draws a
 * kind, both for the gallery preview and on the home grid ({@link PlacedWidget}). Other apps can add
 * widgets of their own (module/widget); {@link #entries} lists both.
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
        PHOTOS(R.string.widget_photos, R.string.widget_photos_description, R.drawable.ic_menu_wallpaper, 0xFF5856D6),
        /** A widget from another app (module/widget): its provider says the rest, see {@link #entries}. */
        CUSTOM(0, 0, 0, 0);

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

    /** One row of the gallery: a widget of Luna's own, or one from another app. */
    static final class Entry {
        final Kind kind;
        /** The provider class (package/class) of another app's widget, or null. */
        final String provider;
        final CharSequence name;
        final CharSequence description;
        final Drawable icon;
        final List<Size> sizes;

        Entry(Kind kind, String provider, CharSequence name, CharSequence description, Drawable icon,
              List<Size> sizes) {
            this.kind = kind;
            this.provider = provider;
            this.name = name;
            this.description = description;
            this.icon = icon;
            this.sizes = sizes;
        }
    }

    /** Every widget there is right now: Luna's own, then those of installed apps by name. */
    static List<Entry> entries(Context context) {
        List<Entry> entries = new ArrayList<>();
        for (Kind kind : Kind.values()) {
            if (kind == Kind.CUSTOM) continue;
            entries.add(new Entry(kind, null, context.getString(kind.nameRes),
                    context.getString(kind.descriptionRes), context.getDrawable(kind.iconRes), kind.sizes()));
        }
        PackageManager packages = context.getPackageManager();
        List<Entry> custom = new ArrayList<>();
        for (ResolveInfo found : packages.queryIntentContentProviders(
                new Intent(WidgetContract.ACTION), PackageManager.GET_META_DATA)) {
            ProviderInfo info = found.providerInfo;
            if (!info.exported) continue;
            CharSequence description = info.descriptionRes == 0 ? null
                    : packages.getText(info.packageName, info.descriptionRes, info.applicationInfo);
            custom.add(new Entry(Kind.CUSTOM, new ComponentName(info.packageName, info.name).flattenToString(),
                    info.loadLabel(packages), description == null ? "" : description, info.loadIcon(packages),
                    sizes(info.metaData == null ? null : info.metaData.getString(WidgetContract.META_SIZES))));
        }
        custom.sort((a, b) -> a.name.toString().compareToIgnoreCase(b.name.toString()));
        entries.addAll(custom);
        return entries;
    }

    /** The sizes named in a widget's manifest ("small, medium"); all three if it names none. */
    static List<Size> sizes(String names) {
        List<Size> sizes = new ArrayList<>();
        String wanted = names == null ? "" : names.toUpperCase(Locale.ROOT);
        for (Size size : Kind.CUSTOM.sizes()) {
            if (Arrays.asList(wanted.trim().split("\\s*,\\s*")).contains(size.name())) sizes.add(size);
        }
        return sizes.isEmpty() ? Kind.CUSTOM.sizes() : sizes;
    }

    /** Static members only. */
    private WidgetCatalog() { }
}
