package io.github.focus098xdd.luna.widgets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** WMO weather codes (as Open-Meteo returns them) to the widget's conditions. */
public class WeatherConditionTest {
    @Test public void mapsWmoCodes() {
        assertEquals(WeatherCondition.CLEAR, WeatherCondition.fromCode(0));
        assertEquals(WeatherCondition.MOSTLY_CLEAR, WeatherCondition.fromCode(1));
        assertEquals(WeatherCondition.PARTLY_CLOUDY, WeatherCondition.fromCode(2));
        assertEquals(WeatherCondition.CLOUDY, WeatherCondition.fromCode(3));
        assertEquals(WeatherCondition.FOG, WeatherCondition.fromCode(48));
        assertEquals(WeatherCondition.DRIZZLE, WeatherCondition.fromCode(53));
        assertEquals(WeatherCondition.RAIN, WeatherCondition.fromCode(65));
        assertEquals(WeatherCondition.RAIN, WeatherCondition.fromCode(81));
        assertEquals(WeatherCondition.SNOW, WeatherCondition.fromCode(75));
        assertEquals(WeatherCondition.SNOW, WeatherCondition.fromCode(86));
        assertEquals(WeatherCondition.THUNDERSTORM, WeatherCondition.fromCode(96));
    }

    @Test public void overcastConditionsGetTheGreySky() {
        assertFalse(WeatherCondition.PARTLY_CLOUDY.isOvercast());
        assertTrue(WeatherCondition.RAIN.isOvercast());
    }

    @Test public void findsTheCurrentHourAndDay() {
        WeatherStore.Forecast forecast = new WeatherStore.Forecast();
        forecast.hourTime = new long[] { 0, 3600, 7200 };
        forecast.dayTime = new long[] { 0, 86400 };
        assertEquals(1, forecast.hourIndex(3600));
        assertEquals(1, forecast.hourIndex(7199));
        assertEquals(2, forecast.hourIndex(99999));
        assertEquals(0, forecast.hourIndex(-5));
        assertEquals(1, forecast.dayIndex(90000));
    }
}
