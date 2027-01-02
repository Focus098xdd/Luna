package io.github.focus098xdd.luna.maps;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Reads OpenStreetMap's own vector tiles (Mapbox Vector Tile, Shortbread schema) into a {@link Scenery}. Plain Java. */
final class OsmTile {
    /** The most detailed there is, and the only one with buildings. */
    static final int ZOOM = 14;

    private OsmTile() { }

    static int x(double lon) {
        return (int) ((lon + 180) / 360 * (1 << ZOOM));
    }

    static int y(double lat) {
        double angle = Math.toRadians(lat);
        return (int) ((1 - Math.log(Math.tan(angle) + 1 / Math.cos(angle)) / Math.PI) / 2 * (1 << ZOOM));
    }

    private static double lon(double x) {
        return x / (1 << ZOOM) * 360 - 180;
    }

    private static double lat(double y) {
        return Math.toDegrees(Math.atan(Math.sinh(Math.PI * (1 - 2 * y / (1 << ZOOM)))));
    }

    static void read(byte[] tile, int x, int y, Scenery into) throws IOException {
        Proto layers = new Proto(tile, 0, tile.length);
        while (layers.next()) {
            if (layers.field != 3) layers.skip();
            else layer(layers.inside(), x, y, into);
        }
    }

    private static void layer(Proto layer, int x, int y, Scenery into) throws IOException {
        String name = "";
        int extent = 4096;
        List<String> keys = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        List<Proto> features = new ArrayList<>();
        while (layer.next()) {
            switch (layer.field) {
                case 1: name = layer.text(); break;
                case 2: features.add(layer.inside()); break;
                case 3: keys.add(layer.text()); break;
                case 4: values.add(value(layer.inside())); break;
                case 5: extent = (int) layer.varint(); break;
                default: layer.skip();
            }
        }
        boolean streets = name.equals("streets");
        if (extent <= 0 || !streets && !name.equals("buildings") && !name.equals("water_polygons")) return;
        for (Proto feature : features) {
            Proto geometry = null;
            String kind = "";
            boolean link = false;
            boolean hidden = false;
            while (feature.next()) {
                if (feature.field == 4) {
                    geometry = feature.inside();
                } else if (feature.field == 2) {
                    Proto tags = feature.inside();
                    while (tags.hasMore()) {
                        int key = (int) tags.varint();
                        int value = (int) tags.varint();
                        if (key < 0 || key >= keys.size() || value < 0 || value >= values.size()) throw new IOException("Broken tile");
                        Object is = values.get(value);
                        switch (keys.get(key)) {
                            case "kind": kind = String.valueOf(is); break;
                            case "link": link = Boolean.TRUE.equals(is); break;
                            // shortcut: everything lies on the ground, so what goes over or under is left out
                            case "rail":
                            case "tunnel":
                            case "bridge": hidden |= Boolean.TRUE.equals(is); break;
                            default:
                        }
                    }
                } else {
                    feature.skip();
                }
            }
            double width = streets ? Scenery.halfWidth(link ? kind + "_link" : kind) : 0;
            if (geometry == null || streets && (hidden || width == 0)) continue;
            shapes(geometry, name, x, y, extent, width, into);
        }
    }

    private static Object value(Proto value) throws IOException {
        Object is = "";
        while (value.next()) {
            if (value.field == 1) is = value.text();
            else if (value.field == 7) is = value.varint() != 0;
            else value.skip();
        }
        return is;
    }

    private static void shapes(Proto geometry, String layer, int x, int y, int extent, double width, Scenery into) throws IOException {
        double[] lat = new double[16];
        double[] lon = new double[16];
        int count = 0;
        int cursorX = 0;
        int cursorY = 0;
        long area = 0;
        while (geometry.hasMore()) {
            int command = (int) geometry.varint();
            int kind = command & 7;
            if (kind == 7) continue; // closed; what is next starts anew
            if (kind != 1 && kind != 2) throw new IOException("Broken tile");
            for (int i = command >>> 3; i > 0; i--) {
                int fromX = cursorX;
                int fromY = cursorY;
                cursorX += (int) geometry.signed();
                cursorY += (int) geometry.signed();
                if (kind == 1) {
                    finish(layer, lat, lon, count, area, width, into);
                    count = 0;
                    area = 0;
                } else {
                    area += (long) fromX * cursorY - (long) cursorX * fromY;
                }
                if (count == lat.length) {
                    lat = Arrays.copyOf(lat, count * 2);
                    lon = Arrays.copyOf(lon, count * 2);
                }
                lat[count] = lat(y + (double) cursorY / extent);
                lon[count++] = lon(x + (double) cursorX / extent);
            }
        }
        finish(layer, lat, lon, count, area, width, into);
    }

    private static void finish(String layer, double[] lat, double[] lon, int count, long area, double width, Scenery into) {
        if (count < 2) return;
        double[] lats = Arrays.copyOf(lat, count);
        double[] lons = Arrays.copyOf(lon, count);
        if (layer.equals("streets")) into.addStreet(lats, lons, width);
        else if (layer.equals("buildings")) into.addBuilding(lats, lons, 0);
        else into.addWater(lats, lons);
    }
}
