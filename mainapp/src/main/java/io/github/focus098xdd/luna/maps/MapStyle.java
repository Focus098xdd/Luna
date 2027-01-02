package io.github.focus098xdd.luna.maps;

import java.util.HashMap;
import java.util.Map;

/**
 * LunaMaps' look: {@code assets/maps/style.json} is a MapLibre style whose colours are names
 * ("@water"); this fills them in for light or dark, with the place symbols and the label language.
 */
final class MapStyle {
    /** Name, light colour, dark colour. */
    private static final String[][] COLORS = {
            { "land", "#f7f4ec", "#26282c" }, { "urban", "#f1ede3", "#2b2d32" }, { "farm", "#f1f0df", "#292c2d" },
            { "wood", "#cfe6bd", "#22372b" }, { "park", "#c5e6b0", "#25402f" }, { "sand", "#f5ebc8", "#3a372d" },
            { "ice", "#eef6fa", "#38414a" }, { "retail", "#f8ecd2", "#35322c" }, { "industrial", "#ebe7de", "#2e3035" },
            { "hospital", "#fbe3e1", "#3b2c30" }, { "school", "#f0e6d4", "#34302b" }, { "water", "#9fd5f3", "#163a57" },
            { "waterText", "#4a8fb8", "#6ea8cf" }, { "aeroway", "#dcdce4", "#3c3e46" },
            { "building", "#ebe5d9", "#33363c" }, { "buildingEdge", "#dcd5c6", "#3f4249" }, { "building3d", "#ece7dc", "#3f434b" },
            { "path", "#d3c7ae", "#4a4d50" }, { "road", "#ffffff", "#464a52" }, { "roadEdge", "#ddd7c9", "#2f3238" },
            { "primary", "#fff3cf", "#545860" }, { "primaryEdge", "#e6d5a3", "#33363c" },
            { "highway", "#fbd77c", "#6f6a58" }, { "highwayEdge", "#e5b04b", "#3f3c33" }, { "roadText", "#5c5a55", "#c5c7cc" },
            { "rail", "#bdb9b0", "#5b5f68" }, { "border", "#a9a3b4", "#73767f" }, { "halo", "#ffffff", "#1c1d20" },
            { "placeText", "#33322f", "#f0f0f2" }, { "areaText", "#8b867b", "#9a9da5" }, { "parkText", "#2e8b45", "#6fcf85" },
            { "transitText", "#0062cc", "#64b0ff" }, { "route", "#0a84ff", "#0a84ff" }, { "routeEdge", "#0058c4", "#5db0ff" },
    };

    /** What the route's line can be drawn in, as maps_route_colors names them; the first is the usual one. */
    static final int[] ROUTE_COLORS = { 0xFF0A84FF, 0xFF64D2FF, 0xFF30D158, 0xFFFFD60A, 0xFFFF9F0A, 0xFFFF6482, 0xFFBF5AF2, 0xFFF2F2F7 };

    private MapStyle() { }

    /** The finished style. {@code language} is a two-letter code; labels fall back to the local name. */
    static String fill(String template, boolean dark, String language) {
        StringBuilder kinds = new StringBuilder();
        StringBuilder kindColors = new StringBuilder();
        for (PlaceKind kind : PlaceKind.values()) {
            if (kind.classes.isEmpty()) continue; // not in the map's own data
            String classes = "[\"" + String.join("\",\"", kind.classes) + "\"],";
            kinds.append(classes).append('"').append(image(kind)).append("\",");
            kindColors.append(classes).append('"').append(textColor(kind, dark)).append("\",");
        }
        Map<String, String> values = new HashMap<>();
        values.put("kinds", kinds + "\"" + image(PlaceKind.OTHER) + '"');
        values.put("kindColors", kindColors + "\"" + textColor(PlaceKind.OTHER, dark) + '"');
        for (String[] color : COLORS) values.put(color[0], '"' + color[dark ? 2 : 1] + '"');

        String style = template.replace("@lang", language.matches("[a-z]{2,3}") ? language : "en");
        for (Map.Entry<String, String> value : values.entrySet()) {
            style = style.replace("\"@" + value.getKey() + '"', value.getValue());
        }
        return style;
    }

    /** The name a kind's badge has in the style. */
    static String image(PlaceKind kind) {
        return kind.name().toLowerCase(java.util.Locale.ROOT);
    }

    /** The kind's colour, darkened on the light map and lightened on the dark one, so small text stays readable. */
    private static String textColor(PlaceKind kind, boolean dark) {
        return String.format(java.util.Locale.ROOT, "#%06x", shade(kind.color, dark) & 0xFFFFFF);
    }

    /** A colour darkened for the light map, or lightened for the dark one. */
    static int shade(int color, boolean dark) {
        int rgb = 0;
        for (int shift = 16; shift >= 0; shift -= 8) {
            int part = color >> shift & 0xFF;
            rgb |= (dark ? part + (255 - part) * 35 / 100 : part * 68 / 100) << shift;
        }
        return 0xFF000000 | rgb;
    }
}
