package io.github.focus098xdd.luna.widgets;

import io.github.focus098xdd.luna.R;

/**
 * The weather conditions the widget tells apart, mapped from the WMO weather codes that
 * Open-Meteo returns. Plain Java, unit-tested.
 */
enum WeatherCondition {
    CLEAR(R.string.weather_clear),
    MOSTLY_CLEAR(R.string.weather_mostly_clear),
    PARTLY_CLOUDY(R.string.weather_partly_cloudy),
    CLOUDY(R.string.weather_cloudy),
    FOG(R.string.weather_fog),
    DRIZZLE(R.string.weather_drizzle),
    RAIN(R.string.weather_rain),
    SNOW(R.string.weather_snow),
    THUNDERSTORM(R.string.weather_thunderstorm);

    final int labelRes;

    /** A condition with its name. */
    WeatherCondition(int labelRes) {
        this.labelRes = labelRes;
    }

    /** The condition for a WMO weather interpretation code (0-99). */
    static WeatherCondition fromCode(int code) {
        if (code == 0) return CLEAR;
        if (code == 1) return MOSTLY_CLEAR;
        if (code == 2) return PARTLY_CLOUDY;
        if (code == 3) return CLOUDY;
        if (code == 45 || code == 48) return FOG;
        if (code >= 51 && code <= 57) return DRIZZLE;
        if ((code >= 61 && code <= 67) || (code >= 80 && code <= 82)) return RAIN;
        if ((code >= 71 && code <= 77) || code == 85 || code == 86) return SNOW;
        if (code >= 95) return THUNDERSTORM;
        return CLOUDY;
    }

    /** True if the sky is mostly covered (the widget uses a greyer background). */
    boolean isOvercast() {
        return this != CLEAR && this != MOSTLY_CLEAR && this != PARTLY_CLOUDY;
    }
}
