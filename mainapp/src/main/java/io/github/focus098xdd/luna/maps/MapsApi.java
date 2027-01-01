package io.github.focus098xdd.luna.maps;

import android.location.Location;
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
 * Search and directions from free OpenStreetMap services: Photon (komoot) finds places, Valhalla
 * (FOSSGIS) finds routes. Neither needs a key. Callbacks run on the main thread.
 *
 * shortcut: both are shared public servers with a fair-use policy; use your own before giving LunaMaps to many people.
 */
final class MapsApi {
    private static final String PHOTON = "https://photon.komoot.io/";
    /** Not OSRM: its server takes every country for one that drives on the right, and turns there as if it were. */
    private static final String VALHALLA = "https://valhalla1.openstreetmap.de/";

    private static final double MAX_TO_ROAD_METERS = 10_000;

    /** How to travel. */
    enum Mode {
        DRIVE("auto"), WALK("pedestrian"), CYCLE("bicycle");

        /** What Valhalla calls it. */
        final String costing;

        Mode(String costing) {
            this.costing = costing;
        }
    }

    /** Receives an answer, or null if there was none. */
    interface Callback<T> {
        void onResult(T result);
    }

    private interface Question<T> {
        T ask() throws IOException, JSONException;
    }

    /** How far one can go before asking again which country this is. */
    private static final double SAME_COUNTRY_METERS = 5_000;
    /** The country looked up last and where that was. */
    private static String country = "";
    private static double countryLat = Double.NaN;
    private static double countryLon = Double.NaN;

    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());

    /**
     * Places matching {@code query} in the country the given spot is in, those near it first; elsewhere only
     * if that country has none. The spot is NaN when unknown.
     */
    void search(String query, double lat, double lon, Callback<List<Place>> callback) {
        load(() -> {
            String here = Double.isNaN(lat) ? "" : countryAt(lat, lon);
            List<Place> places = parsePlaces(download(searchUrl(query, lat, lon, here)));
            return places.isEmpty() && !here.isEmpty() ? parsePlaces(download(searchUrl(query, lat, lon, ""))) : places;
        }, callback);
    }

    static String searchUrl(String query, double lat, double lon, String country) {
        // Without the last two a well-known place far away comes before one around the corner.
        return PHOTON + "api/?limit=15&q=" + encode(query) + language()
                + (Double.isNaN(lat) ? "" : at(lat, lon) + "&zoom=16&location_bias_scale=0.1")
                + (country.isEmpty() ? "" : "&countrycode=" + country);
    }

    /** The code of the country at a spot, or an empty text if that can't be told. */
    private static synchronized String countryAt(double lat, double lon) {
        float[] meters = { Float.MAX_VALUE };
        if (!Double.isNaN(countryLat)) Location.distanceBetween(lat, lon, countryLat, countryLon, meters);
        if (meters[0] > SAME_COUNTRY_METERS) {
            try {
                country = parseCountry(download(PHOTON + "reverse?limit=1" + at(lat, lon)));
                countryLat = lat;
                countryLon = lon;
            } catch (IOException | JSONException e) {
                return "";
            }
        }
        return country;
    }

    /** What is at a spot; an empty list for the open sea. */
    void reverse(double lat, double lon, Callback<List<Place>> callback) {
        load(() -> parsePlaces(download(PHOTON + "reverse?limit=1" + at(lat, lon) + language())), callback);
    }

    /** {@code bearing} is the direction to set off in, in degrees; NaN for any. */
    void route(Mode mode, double fromLat, double fromLon, double bearing, Place to, Callback<Route> callback) {
        String start = Double.isNaN(bearing) ? "" : ",\"heading\":" + (int) (bearing + 360) % 360 + ",\"heading_tolerance\":60";
        String question = String.format(Locale.ROOT, "{\"locations\":[{\"lat\":%.6f,\"lon\":%.6f%s},{\"lat\":%.6f,\"lon\":%.6f}],"
                + "\"costing\":\"%s\",\"format\":\"osrm\",\"shape_format\":\"geojson\"}", fromLat, fromLon, start, to.lat, to.lon, mode.costing);
        load(() -> parseRoute(download(VALHALLA + "route?json=" + encode(question))), callback);
    }

    void close() {
        executor.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    private <T> void load(Question<T> question, Callback<T> callback) {
        executor.execute(() -> {
            T result;
            try {
                result = question.ask();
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

    static String parseCountry(String json) throws JSONException {
        JSONArray features = new JSONObject(json).getJSONArray("features");
        return features.length() == 0 ? "" : features.getJSONObject(0).getJSONObject("properties").optString("countrycode");
    }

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

    /** The first route, or null if it doesn't really start or end where asked: the server moves both to the nearest road, even across an ocean. */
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
                String road = part.optString("name").split(";")[0].trim(); // the same name in another spelling may follow
                steps.add(new Route.Step(stepText(maneuver.optString("type"), maneuver.optString("modifier")),
                        road.isEmpty() ? part.optString("ref") : road, part.getDouble("distance"),
                        part.optDouble("duration", 0), maneuver.optInt("exit"),
                        part.optString("driving_side").equals("left")));
            }
        }
        return new Route(route.getDouble("distance"), route.getDouble("duration"), geometry.toString(), points, bounds, steps);
    }

    /** The instruction for one of the server's maneuvers, named as OSRM does. */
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
        boolean keep = type.equals("fork");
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
