package io.github.focus098xdd.luna.maps;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A place another app or the car's assistant asks for: "geo:13.7,100.5", "geo:0,0?q=13.7,100.5(Home)" or "geo:0,0?q=Main+St 5". */
final class GeoLink {
    private static final String NUMBER = "(-?\\d{1,3}(?:\\.\\d+)?)";
    private static final Pattern SPOT = Pattern.compile("\\s*" + NUMBER + "\\s*,\\s*" + NUMBER + "[^(]*(?:\\((.*)\\))?\\s*");

    /** What to search for, or null if the link says where it is. */
    final String query;
    final double lat;
    final double lon;
    /** The name given to the spot, or null. */
    final String name;

    private GeoLink(String query, double lat, double lon, String name) {
        this.query = query;
        this.lat = lat;
        this.lon = lon;
        this.name = name;
    }

    /** Null if it isn't such a link. */
    static GeoLink parse(String link) {
        if (link == null || !link.startsWith("geo:")) return null;
        int mark = link.indexOf('?');
        if (mark >= 0) {
            for (String part : link.substring(mark + 1).split("&")) {
                if (!part.startsWith("q=")) continue;
                String wanted = decode(part.substring(2)).trim();
                if (wanted.isEmpty()) continue;
                GeoLink spot = spot(wanted);
                return spot != null ? spot : new GeoLink(wanted, 0, 0, null);
            }
        }
        return spot(link.substring(4, mark < 0 ? link.length() : mark));
    }

    private static GeoLink spot(String text) {
        Matcher found = SPOT.matcher(text);
        if (!found.matches()) return null;
        double lat = Double.parseDouble(found.group(1));
        double lon = Double.parseDouble(found.group(2));
        if (Math.abs(lat) > 90 || Math.abs(lon) > 180) return null;
        String name = found.group(3);
        return new GeoLink(null, lat, lon, name == null || name.trim().isEmpty() ? null : name.trim());
    }

    private static String decode(String text) {
        try {
            return URLDecoder.decode(text, "UTF-8");
        } catch (UnsupportedEncodingException | IllegalArgumentException e) {
            return text;
        }
    }
}
