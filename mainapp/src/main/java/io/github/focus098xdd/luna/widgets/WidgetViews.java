package io.github.focus098xdd.luna.widgets;

import android.content.Context;

/** Creates the view that draws a widget kind (for the home grid and the gallery preview). */
public final class WidgetViews {
    /** Static factory only. */
    private WidgetViews() { }

    /** A new view for a widget: provider is set for CUSTOM ones, widgetId is null in the gallery. */
    public static WidgetView create(Context context, WidgetCatalog.Kind kind, WidgetCatalog.Size size,
                                    String provider, String widgetId) {
        switch (kind) {
            case CLOCK:
                return new ClockWidgetView(context, size);
            case BATTERY:
                return new BatteryWidgetView(context, size);
            case CALENDAR:
                return new CalendarWidgetView(context, size);
            case WEATHER:
                return new WeatherWidgetView(context, size);
            case MUSIC:
                return new MusicWidgetView(context, size);
            case CUSTOM:
                return new CustomWidgetView(context, size, provider, widgetId);
            case PHOTOS:
            default:
                return new PhotosWidgetView(context, size, widgetId);
        }
    }
}
