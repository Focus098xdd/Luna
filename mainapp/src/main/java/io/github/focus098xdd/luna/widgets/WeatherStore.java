package io.github.focus098xdd.luna.widgets;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * The weather widgets' data: a manually chosen city or the user's opted-in approximate
 * location, and its forecast from the free, keyless Open-Meteo forecast API. The city name
 * and coordinates used for the forecast leave the device. The last forecast is kept in the
 * "widget_weather" preferences, so widgets show something right away and offline.
 */
public final class WeatherStore {
    /** A forecast is fetched again once it is this old. */
    private static final long STALE_MS = 30 * 60_000L;
    private static final String PREFS = "widget_weather";
    private static final String KEY_CITY = "city";
    private static final String KEY_LATITUDE = "latitude";
    private static final String KEY_LONGITUDE = "longitude";
    private static final String KEY_TRACK_LOCATION = "track_location";
    private static final String KEY_FORECAST = "forecast";
    private static final String KEY_FETCHED = "fetched";
    private static final String GEOCODE_URL = "https://geocoding-api.open-meteo.com/v1/search?count=1&format=json";
    private static final String FORECAST_URL = "https://api.open-meteo.com/v1/forecast"
            + "?current=temperature_2m,weather_code,is_day"
            + "&hourly=temperature_2m,weather_code,is_day"
            + "&daily=weather_code,temperature_2m_max,temperature_2m_min"
            + "&timezone=auto&timeformat=unixtime&forecast_days=7";

    /** A parsed forecast. Times are Unix seconds; add {@link #utcOffset} for the city's local time. */
    static final class Forecast {
        int utcOffset;
        double temperature;
        int code;
        boolean day;
        long[] hourTime;
        double[] hourTemperature;
        int[] hourCode;
        boolean[] hourDay;
        long[] dayTime;
        int[] dayCode;
        double[] dayHigh;
        double[] dayLow;

        /** Index of the hour that contains {@code nowSeconds} (the first one if it is before them all). */
        int hourIndex(long nowSeconds) {
            int index = 0;
            while (index + 1 < hourTime.length && hourTime[index + 1] <= nowSeconds) index++;
            return index;
        }

        /** Index of the day that contains {@code nowSeconds}. */
        int dayIndex(long nowSeconds) {
            int index = 0;
            while (index + 1 < dayTime.length && dayTime[index + 1] <= nowSeconds) index++;
            return index;
        }
    }

    /** Called on the main thread when a city lookup ends. */
    interface CityCallback {
        /** {@code found} is false if no such city exists or there was no connection. */
        void onResult(boolean found);
    }

    private static WeatherStore instance;

    private final SharedPreferences prefs;
    private final Context appContext;
    private final Executor executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private Forecast forecast;
    private boolean loading;
    private long lastAttempt;
    private long lastLocationAttempt;
    private boolean locationPending;
    private LocationListener locationListener;

    /** Loads the saved city and forecast. */
    private WeatherStore(Context context) {
        appContext = context.getApplicationContext();
        prefs = appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String saved = prefs.getString(KEY_FORECAST, null);
        if (saved != null) {
            try {
                forecast = parse(saved);
            } catch (JSONException ignored) { }
        }
    }

    /** The one store shared by every weather widget. */
    static synchronized WeatherStore get(Context context) {
        if (instance == null) instance = new WeatherStore(context);
        return instance;
    }

    /** The chosen city's name, or null if none was chosen yet. */
    String city() {
        return prefs.getString(KEY_CITY, null);
    }

    /** Starts location-based weather; the caller asks for permission first. */
    void useCurrentLocation(Context context) {
        prefs.edit().putBoolean(KEY_TRACK_LOCATION, true).apply();
        refreshLocation(context, true);
    }

    /** Remembers the choice while the activity presents Android's location permission prompt. */
    void beginLocationTracking() {
        prefs.edit().putBoolean(KEY_TRACK_LOCATION, true).apply();
    }

    boolean isTrackingLocation() {
        return prefs.getBoolean(KEY_TRACK_LOCATION, false);
    }

    /** Refreshes a saved location mode after the app returns from the system permission prompt. */
    public static void refreshTrackedLocation(Context context) {
        WeatherStore store = get(context);
        if (store.prefs.getBoolean(KEY_TRACK_LOCATION, false)) {
            store.refreshLocation(context, false);
        }
    }

    /** The last forecast for the city, or null. */
    Forecast forecast() {
        return forecast;
    }

    /** True while a forecast is being fetched. */
    boolean isLoading() {
        return loading;
    }

    /** {@code listener} runs on the main thread whenever the city or forecast changes. */
    void addListener(Runnable listener) {
        if (!listeners.contains(listener)) listeners.add(listener);
    }

    /** Stops calling {@code listener}. */
    void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    /** Looks a city up by name and, if it exists, makes it the widgets' city and fetches its forecast. */
    void setCity(String name, CityCallback callback) {
        String language = Locale.getDefault().getLanguage();
        executor.execute(() -> {
            boolean found = false;
            try {
                String url = GEOCODE_URL + "&language=" + URLEncoder.encode(language, "UTF-8")
                        + "&name=" + URLEncoder.encode(name.trim(), "UTF-8");
                JSONArray results = new JSONObject(download(url)).optJSONArray("results");
                if (results != null && results.length() > 0) {
                    JSONObject place = results.getJSONObject(0);
                    prefs.edit().putBoolean(KEY_TRACK_LOCATION, false).apply();
                    cancelLocationRequest();
                    prefs.edit().putBoolean(KEY_TRACK_LOCATION, false)
                            .putString(KEY_CITY, place.getString("name"))
                            .putString(KEY_LATITUDE, String.valueOf(place.getDouble("latitude")))
                            .putString(KEY_LONGITUDE, String.valueOf(place.getDouble("longitude")))
                            .remove(KEY_FORECAST).remove(KEY_FETCHED).apply();
                    found = true;
                }
            } catch (IOException | JSONException ignored) { }
            boolean result = found;
            main.post(() -> {
                if (result) {
                    forecast = null;
                    lastAttempt = 0;
                    notifyListeners();
                    refresh(true);
                }
                callback.onResult(result);
            });
        });
    }

    /** Fetches the forecast if there is a city and the saved one is stale (or {@code force}). */
    void refresh(boolean force) {
        if (prefs.getBoolean(KEY_TRACK_LOCATION, false)) {
            refreshLocation(appContext, force);
            return;
        }
        refreshForecast(force);
    }

    /** Uses the best cached network location immediately and requests one fresh coarse fix. */
    private void refreshLocation(Context context, boolean force) {
        if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                != PackageManager.PERMISSION_GRANTED) return;
        long now = System.currentTimeMillis();
        if (locationPending || (!force && now - lastLocationAttempt < 2 * 60_000L)) return;
        lastLocationAttempt = now;
        LocationManager manager = (LocationManager) context.getSystemService(Context.LOCATION_SERVICE);
        if (manager == null) return;

        Location cached = null;
        try {
            if (manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                cached = manager.getLastKnownLocation(LocationManager.NETWORK_PROVIDER);
            }
        } catch (SecurityException | IllegalArgumentException ignored) { }
        if (cached != null) updateLocation(cached, force);

        // A network-provider fix is sufficient for a weather forecast and avoids continuous GPS.
        try {
            if (!manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) return;
            LocationListener listener = new LocationListener() {
                @Override public void onLocationChanged(Location location) {
                    clearLocationRequest(manager, this);
                    updateLocation(location, false);
                }

                @Override public void onStatusChanged(String provider, int status, Bundle extras) { }
                @Override public void onProviderEnabled(String provider) { }
                @Override public void onProviderDisabled(String provider) { }
            };
            locationListener = listener;
            locationPending = true;
            manager.requestSingleUpdate(LocationManager.NETWORK_PROVIDER, listener, main.getLooper());
        } catch (SecurityException | IllegalArgumentException ignored) {
            locationPending = false;
            locationListener = null;
        }
    }

    private void clearLocationRequest(LocationManager manager, LocationListener listener) {
        try {
            manager.removeUpdates(listener);
        } catch (SecurityException | IllegalArgumentException ignored) { }
        if (locationListener == listener) {
            locationListener = null;
            locationPending = false;
        }
    }

    private void cancelLocationRequest() {
        if (locationListener == null) return;
        LocationManager manager = (LocationManager) appContext.getSystemService(Context.LOCATION_SERVICE);
        if (manager != null) clearLocationRequest(manager, locationListener);
    }

    private void updateLocation(Location location, boolean force) {
        String latitude = String.valueOf(location.getLatitude());
        String longitude = String.valueOf(location.getLongitude());
        String previousLatitude = prefs.getString(KEY_LATITUDE, null);
        String previousLongitude = prefs.getString(KEY_LONGITUDE, null);
        boolean changed = previousLatitude == null || previousLongitude == null;
        if (!changed) {
            try {
                float[] distance = new float[1];
                Location.distanceBetween(Double.parseDouble(previousLatitude),
                        Double.parseDouble(previousLongitude), location.getLatitude(),
                        location.getLongitude(), distance);
                changed = distance[0] >= 1000f;
            } catch (NumberFormatException ignored) {
                changed = true;
            }
        }
        if (!changed) {
            latitude = previousLatitude;
            longitude = previousLongitude;
        }
        prefs.edit().putBoolean(KEY_TRACK_LOCATION, true)
                .putString(KEY_CITY, appContext.getString(io.github.focus098xdd.luna.R.string.weather_current_location))
                .putString(KEY_LATITUDE, latitude).putString(KEY_LONGITUDE, longitude)
                .apply();
        if (changed) {
            forecast = null;
            prefs.edit().remove(KEY_FORECAST).remove(KEY_FETCHED).apply();
            notifyListeners();
        }
        refreshForecast(force || changed);
    }

    /** Fetches the forecast for the currently saved coordinates. */
    private void refreshForecast(boolean force) {
        String latitude = prefs.getString(KEY_LATITUDE, null);
        String longitude = prefs.getString(KEY_LONGITUDE, null);
        long now = System.currentTimeMillis();
        if (latitude == null || longitude == null || loading) return;
        if (!force) {
            boolean fresh = forecast != null && now - prefs.getLong(KEY_FETCHED, 0) < STALE_MS;
            // After a failure, wait a minute before trying again.
            if (fresh || now - lastAttempt < 60_000L) return;
        }
        loading = true;
        lastAttempt = now;
        notifyListeners();
        executor.execute(() -> {
            Forecast fetched = null;
            String body = null;
            try {
                body = download(FORECAST_URL + "&latitude=" + latitude + "&longitude=" + longitude);
                fetched = parse(body);
            } catch (IOException | JSONException ignored) { }
            Forecast result = fetched;
            String json = body;
            main.post(() -> {
                loading = false;
                // Ignore a forecast for a city that was replaced while it was on its way.
                if (result != null && latitude.equals(prefs.getString(KEY_LATITUDE, null))
                        && longitude.equals(prefs.getString(KEY_LONGITUDE, null))) {
                    forecast = result;
                    prefs.edit().putString(KEY_FORECAST, json).putLong(KEY_FETCHED, System.currentTimeMillis()).apply();
                }
                notifyListeners();
            });
        });
    }

    /** Tells every listener that something changed. */
    private void notifyListeners() {
        for (Runnable listener : listeners) listener.run();
    }

    /** Reads an Open-Meteo forecast response (requested with timeformat=unixtime). */
    static Forecast parse(String json) throws JSONException {
        JSONObject root = new JSONObject(json);
        Forecast forecast = new Forecast();
        forecast.utcOffset = root.optInt("utc_offset_seconds", 0);
        JSONObject current = root.getJSONObject("current");
        forecast.temperature = current.getDouble("temperature_2m");
        forecast.code = current.getInt("weather_code");
        forecast.day = current.optInt("is_day", 1) != 0;

        JSONObject hourly = root.getJSONObject("hourly");
        JSONArray hourTime = hourly.getJSONArray("time");
        JSONArray hourTemperature = hourly.getJSONArray("temperature_2m");
        JSONArray hourCode = hourly.getJSONArray("weather_code");
        JSONArray hourDay = hourly.getJSONArray("is_day");
        int hours = hourTime.length();
        forecast.hourTime = new long[hours];
        forecast.hourTemperature = new double[hours];
        forecast.hourCode = new int[hours];
        forecast.hourDay = new boolean[hours];
        for (int index = 0; index < hours; index++) {
            forecast.hourTime[index] = hourTime.getLong(index);
            forecast.hourTemperature[index] = hourTemperature.optDouble(index, 0);
            forecast.hourCode[index] = hourCode.optInt(index, 0);
            forecast.hourDay[index] = hourDay.optInt(index, 1) != 0;
        }

        JSONObject daily = root.getJSONObject("daily");
        JSONArray dayTime = daily.getJSONArray("time");
        JSONArray dayCode = daily.getJSONArray("weather_code");
        JSONArray dayHigh = daily.getJSONArray("temperature_2m_max");
        JSONArray dayLow = daily.getJSONArray("temperature_2m_min");
        int days = dayTime.length();
        if (hours == 0 || days == 0) throw new JSONException("Empty forecast");
        forecast.dayTime = new long[days];
        forecast.dayCode = new int[days];
        forecast.dayHigh = new double[days];
        forecast.dayLow = new double[days];
        for (int index = 0; index < days; index++) {
            forecast.dayTime[index] = dayTime.getLong(index);
            forecast.dayCode[index] = dayCode.optInt(index, 0);
            forecast.dayHigh[index] = dayHigh.optDouble(index, 0);
            forecast.dayLow[index] = dayLow.optDouble(index, 0);
        }
        return forecast;
    }

    /** GETs a URL and returns the response body as text. */
    private static String download(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(10_000);
        try {
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + connection.getResponseCode());
            }
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[16 * 1024];
                int read;
                while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
                return out.toString("UTF-8");
            }
        } finally {
            connection.disconnect();
        }
    }
}
