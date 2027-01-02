package io.github.focus098xdd.luna.maps;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

/** The favorites and recent places, for the phone and the car. */
final class SavedPlaces {
    static final String RECENTS = "recents";
    static final String FAVORITES = "favorites";
    static final String ROUTE_COLOR = "route_color";
    private static final int MAX_RECENTS = 12;

    private final SharedPreferences prefs;

    SavedPlaces(Context context) {
        prefs = prefs(context);
    }

    /** All of LunaMaps' own settings. */
    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("luna_maps", Context.MODE_PRIVATE);
    }

    /** The colour of the route's line, on the map and in Drive View. */
    static int routeColor(Context context) {
        return prefs(context).getInt(ROUTE_COLOR, MapStyle.ROUTE_COLORS[0]);
    }

    void remember(Place visited) {
        List<Place> recents = read(RECENTS);
        recents.removeIf(visited::isSame);
        recents.add(0, visited);
        write(RECENTS, recents.subList(0, Math.min(recents.size(), MAX_RECENTS)));
    }

    void toggleFavorite(Place which) {
        List<Place> favorites = read(FAVORITES);
        if (!favorites.removeIf(which::isSame)) favorites.add(0, which);
        write(FAVORITES, favorites);
    }

    boolean isFavorite(Place which) {
        return read(FAVORITES).stream().anyMatch(which::isSame);
    }

    List<Place> read(String key) {
        List<Place> places = new ArrayList<>();
        try {
            JSONArray saved = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < saved.length(); i++) places.add(Place.fromJson(saved.getJSONObject(i)));
        } catch (JSONException ignored) { } // keep what could be read
        return places;
    }

    void write(String key, List<Place> places) {
        JSONArray saved = new JSONArray();
        try {
            for (Place each : places) saved.put(each.toJson());
        } catch (JSONException e) {
            return;
        }
        prefs.edit().putString(key, saved.toString()).apply();
    }
}
