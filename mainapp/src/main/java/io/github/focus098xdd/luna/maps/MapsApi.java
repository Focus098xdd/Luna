package io.github.focus098xdd.luna.maps;

import android.os.Handler;
import android.os.Looper;

import io.github.focus098xdd.luna.R;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Search and directions from free OpenStreetMap services: Photon (komoot) finds places, OSRM (FOSSGIS)
 * finds routes. Neither needs a key. Callbacks run on the main thread.
 *
 * shortcut: both are shared public servers with a fair-use policy; use your own before giving LunaMaps to many people.
 */
final class MapsApi {
    private static final String PHOTON = "https://photon.komoot.io/";
    private static final String OSRM = "https://routing.openstreetmap.de/";

    private static final double MAX_TO_ROAD_METERS = 10_000;

    /** How to travel. */
    enum Mode {
        DRIVE("routed-car"), WALK("routed-foot"), CYCLE("routed-bike");

        final String server;

        Mode(String server) {
            this.server = server;
        }
    }

    /** Receives an answer, or null if there was none. */
    interface Callback<T> {
        void onResult(T result);
    }

    private interface Parser<T> {
        T parse(String json) throws JSONException;
    }

    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());

    /** Places matching {@code query}, those near the given spot first. */
    void search(String query, double lat, double lon, Callback<List<Place>> callback) {
        load(PHOTON + "api/?limit=15&q=" + encode(query) + at(lat, lon) + language(), MapsApi::parsePlaces, callback);
    }

    /** What is at a spot; an empty list for the open sea. */
    void reverse(double lat, double lon, Callback<List<Place>> callback) {
        load(PHOTON + "reverse?limit=1" + at(lat, lon) + language(), MapsApi::parsePlaces, callback);
    }

    /** {@code bearing} is the direction to set off in, in degrees; NaN for any. */
    void route(Mode mode, double fromLat, double fromLon, double bearing, Place to, Callback<Route> callback) {
        String start = Double.isNaN(bearing) ? "" : "&bearings=" + (int) (bearing + 360) % 360 + ",60;";
        load(String.format(Locale.ROOT, "%s%s/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=true",
                OSRM, mode.server, fromLon, fromLat, to.lon, to.lat) + start, MapsApi::parseRoute, callback);
    }

    void close() {
        executor.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    private <T> void load(String url, Parser<T> parser, Callback<T> callback) {
        executor.execute(() -> {
            T result;
            try {
                result = parser.parse(download(url));
            } catch (IOException | JSONException e) {
                result = null;
            }
            T answer = result;
            main.post(() -> callback.onResult(answer));
        });
    }

    private static String at(double lat, double lon) {
        return String.format(Locale.ROOT, "&lat=%.5f&lon=%.5f", lat, lon);
    }

    /** Photon refuses languages it has no data for; without one it answers in the local language. */
    private static String language() {
        String language = Locale.getDefault().getLanguage();
        return Arrays.asList("en", "de", "fr").contains(language) ? "&lang=" + language : "";
    }

    private static String encode(String text) {
        try {
            return URLEncoder.encode(text, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    private static String download(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(20_000);
        connection.setRequestProperty("User-Agent", "LunaMaps"); // the services ask apps to say who they are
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

    // ---- Answers ----

    static List<Place> parsePlaces(String json) throws JSONException {
        JSONArray features = new JSONObject(json).getJSONArray("features");
        List<Place> places = new ArrayList<>();
        for (int i = 0; i < features.length(); i++) {
            JSONObject feature = features.getJSONObject(i);
            JSONObject about = feature.getJSONObject("properties");
            JSONArray at = feature.getJSONObject("geometry").getJSONArray("coordinates");
            String street = (about.optString("housenumber") + " " + about.optString("street")).trim();
            String name = about.optString("name");
            if (name.isEmpty()) name = street;
            if (name.isEmpty()) continue;
            List<String> address = new ArrayList<>();
            for (String part : new String[] { street, about.optString("district"), about.optString("city"),
                    about.optString("state"), about.optString("country") }) {
                if (!part.isEmpty() && !part.equals(name) && !address.contains(part)) address.add(part);
            }
            Place place = new Place(name, String.join(", ", address), at.getDouble(1), at.getDouble(0),
                    PlaceKind.of(about.optString("osm_value")));
            boolean known = false;
            for (Place other : places) known |= other.isSame(place);
            if (!known) places.add(place);
        }
        return places;
    }

    /** The first route, or null if it doesn't really start or end where asked: OSRM moves both to the nearest road, even across an ocean. */
    static Route parseRoute(String json) throws JSONException {
        JSONObject answer = new JSONObject(json);
        JSONArray ends = answer.getJSONArray("waypoints");
        for (int i = 0; i < ends.length(); i++) {
            if (ends.getJSONObject(i).getDouble("distance") > MAX_TO_ROAD_METERS) return null;
        }
        JSONObject route = answer.getJSONArray("routes").getJSONObject(0);
        JSONObject geometry = route.getJSONObject("geometry");
        JSONArray line = geometry.getJSONArray("coordinates");
        double[] bounds = { 90, 180, -90, -180 };
        double[][] points = new double[line.length()][];
        for (int i = 0; i < line.length(); i++) {
            double lon = line.getJSONArray(i).getDouble(0);
            double lat = line.getJSONArray(i).getDouble(1);
            points[i] = new double[] { lat, lon };
            bounds[0] = Math.min(bounds[0], lat);
            bounds[1] = Math.min(bounds[1], lon);
            bounds[2] = Math.max(bounds[2], lat);
            bounds[3] = Math.max(bounds[3], lon);
        }
        if (points.length < 2) return null; // already there
        List<Route.Step> steps = new ArrayList<>();
        JSONArray legs = route.getJSONArray("legs");
        for (int i = 0; i < legs.length(); i++) {
            JSONArray parts = legs.getJSONObject(i).getJSONArray("steps");
            for (int j = 0; j < parts.length(); j++) {
                JSONObject part = parts.getJSONObject(j);
                JSONObject maneuver = part.getJSONObject("maneuver");
                String road = part.optString("name");
                steps.add(new Route.Step(stepText(maneuver.optString("type"), maneuver.optString("modifier")),
                        road.isEmpty() ? part.optString("ref") : road, part.getDouble("distance"),
                        part.optDouble("duration", 0), maneuver.optInt("exit")));
            }
        }
        return new Route(route.getDouble("distance"), route.getDouble("duration"), geometry.toString(), points, bounds, steps);
    }

    /** The instruction for one of OSRM's maneuvers. */
    static int stepText(String type, String modifier) {
        switch (type) {
            case "depart": return R.string.maps_step_depart;
            case "arrive": return R.string.maps_step_arrive;
            case "roundabout":
            case "rotary":
            case "roundabout turn": return R.string.maps_step_roundabout;
            case "exit roundabout":
            case "exit rotary": return R.string.maps_step_exit_roundabout;
            case "merge": return R.string.maps_step_merge;
            default: break;
        }
        boolean keep = type.equals("fork") || type.equals("off ramp") || type.equals("on ramp");
        switch (modifier) {
            case "uturn": return R.string.maps_step_uturn;
            case "sharp left":
            case "left": return keep ? R.string.maps_step_keep_left : R.string.maps_step_left;
            case "sharp right":
            case "right": return keep ? R.string.maps_step_keep_right : R.string.maps_step_right;
            case "slight left": return R.string.maps_step_keep_left;
            case "slight right": return R.string.maps_step_keep_right;
            default: return R.string.maps_step_straight;
        }
    }

    /** "850 m", "3.4 km" or "27 km". */
    static String distance(double meters) {
        if (meters < 995) return Math.round(meters / 10) * 10 + " m";
        return meters < 10_000 ? String.format(Locale.ROOT, "%.1f km", meters / 1000) : Math.round(meters / 1000) + " km";
    }

    /** "8 min" or "1 hr 5 min". */
    static String duration(double seconds) {
        long minutes = Math.max(1, Math.round(seconds / 60));
        if (minutes < 60) return minutes + " min";
        return minutes / 60 + " hr" + (minutes % 60 == 0 ? "" : " " + minutes % 60 + " min");
    }
}
