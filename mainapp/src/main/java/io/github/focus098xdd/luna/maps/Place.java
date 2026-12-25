package io.github.focus098xdd.luna.maps;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

/** A spot on the map with a name. */
final class Place {
    final String name;
    /** Address or description; may be empty. */
    final String detail;
    final double lat;
    final double lon;
    final PlaceKind kind;

    Place(String name, String detail, double lat, double lon, PlaceKind kind) {
        this.name = name;
        this.detail = detail;
        this.lat = lat;
        this.lon = lon;
        this.kind = kind;
    }

    Place withDetail(String newDetail) {
        return new Place(name, newDetail, lat, lon, kind);
    }

    /** The same spot (within about ten metres) under the same name. */
    boolean isSame(Place other) {
        return name.equals(other.name) && Math.abs(lat - other.lat) < 1e-4 && Math.abs(lon - other.lon) < 1e-4;
    }

    String coordinates() {
        return String.format(Locale.ROOT, "%.5f, %.5f", lat, lon);
    }

    JSONObject toJson() throws JSONException {
        return new JSONObject().put("name", name).put("detail", detail).put("lat", lat).put("lon", lon)
                .put("kind", kind.name());
    }

    static Place fromJson(JSONObject json) throws JSONException {
        PlaceKind kind;
        try {
            kind = PlaceKind.valueOf(json.optString("kind"));
        } catch (IllegalArgumentException e) {
            kind = PlaceKind.OTHER;
        }
        return new Place(json.getString("name"), json.optString("detail"), json.getDouble("lat"), json.getDouble("lon"), kind);
    }
}
