package io.github.focus098xdd.luna.maps;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;

/**
 * What OpenStreetMap knows beside a stretch of a route: buildings, other streets, water and zebra crossings, for
 * {@link DriveView}. Filled by {@link OsmFile} or {@link OsmTile}. Plain Java.
 */
final class Scenery {
    /** A line or an outline, whose last point is not its first again. */
    static final class Shape {
        final double[] lat;
        final double[] lon;
        /** A building's height or half a street's width, in metres; 0 if unknown. */
        final double size;
        /** Of its box. */
        final double middleLat;
        final double middleLon;

        Shape(double[] lat, double[] lon, double size) {
            this.lat = lat;
            this.lon = lon;
            this.size = size;
            middleLat = (least(lat) - least(negative(lat))) / 2;
            middleLon = (least(lon) - least(negative(lon))) / 2;
        }

        private static double least(double[] values) {
            double least = Double.MAX_VALUE;
            for (double value : values) least = Math.min(least, value);
            return least;
        }

        private static double[] negative(double[] values) {
            double[] negative = new double[values.length];
            for (int i = 0; i < values.length; i++) negative[i] = -values[i];
            return negative;
        }
    }

    private static final double CELL = 0.0005; // 55 m
    private static final double DEGREE = 111_195;
    /** What stands closer to the route's line is over the road: a footbridge, a station. */
    private static final double ON_ROAD = 4;

    /** The route here, as latitude and longitude. */
    private final double[][] line;
    private final double south;
    private final double west;
    private final int columns;
    private final int rows;
    /** The squares of a grid that are within about 110 m of the line, and those within about 55. */
    private final BitSet around = new BitSet();
    private final BitSet beside = new BitSet();

    final List<Shape> buildings = new ArrayList<>();
    final List<Shape> streets = new ArrayList<>();
    final List<Shape> water = new ArrayList<>();
    /** Latitude and longitude. */
    final List<double[]> crossings = new ArrayList<>();
    /** How far along the route it reaches, in metres. */
    final double to;

    Scenery(double[][] line, double to) {
        this.line = line;
        this.to = to;
        double least = 90;
        double most = -90;
        double first = 180;
        double last = -180;
        for (double[] point : line) {
            least = Math.min(least, point[0]);
            most = Math.max(most, point[0]);
            first = Math.min(first, point[1]);
            last = Math.max(last, point[1]);
        }
        south = least - 3 * CELL;
        west = first - 3 * CELL;
        rows = (int) ((most - south) / CELL) + 4;
        columns = (int) ((last - west) / CELL) + 4;
        for (int i = 0; i + 1 < line.length; i++) {
            double[] a = line[i];
            double[] b = line[i + 1];
            int steps = 1 + (int) (Math.max(Math.abs(b[0] - a[0]), Math.abs(b[1] - a[1])) / CELL * 2);
            for (int step = 0; step <= steps; step++) {
                int row = (int) ((a[0] + (b[0] - a[0]) * step / steps - south) / CELL);
                int column = (int) ((a[1] + (b[1] - a[1]) * step / steps - west) / CELL);
                for (int r = row - 2; r <= row + 2; r++) {
                    around.set(r * columns + column - 2, r * columns + column + 3);
                    if (Math.abs(r - row) < 2) beside.set(r * columns + column - 1, r * columns + column + 2);
                }
            }
        }
    }

    /** Whether something there matters. */
    boolean isAround(double lat, double lon) {
        return is(around, lat, lon);
    }

    private boolean is(BitSet cells, double lat, double lon) {
        if (lat < south || lon < west) return false;
        int row = (int) ((lat - south) / CELL);
        int column = (int) ((lon - west) / CELL);
        return row < rows && column < columns && cells.get(row * columns + column);
    }

    /** @param height 0 if unknown */
    void addBuilding(double[] lat, double[] lon, double height) {
        if (lat.length < 3) return;
        Shape shape = new Shape(lat, lon, height);
        if (is(beside, shape.middleLat, shape.middleLon) && !isOnRoad(shape)) add(buildings, shape);
    }

    void addWater(double[] lat, double[] lon) {
        if (lat.length < 3) return;
        for (int i = 0; i < lat.length; i++) {
            if (!isAround(lat[i], lon[i])) continue;
            add(water, new Shape(lat, lon, 0));
            return;
        }
    }

    /** Only its parts around the route; NaN is a point that isn't known. */
    void addStreet(double[] lat, double[] lon, double halfWidth) {
        int start = -1;
        for (int i = 0; i <= lat.length; i++) {
            boolean in = i < lat.length && isAround(lat[i], lon[i]);
            if (in && start < 0) start = i;
            if (in || start < 0) continue;
            // One point more on both sides, or a long straight street would end early.
            int from = start > 0 && !Double.isNaN(lat[start - 1]) ? start - 1 : start;
            int end = i < lat.length && !Double.isNaN(lat[i]) ? i + 1 : i;
            if (end - from > 1) {
                add(streets, new Shape(java.util.Arrays.copyOfRange(lat, from, end), java.util.Arrays.copyOfRange(lon, from, end), halfWidth));
            }
            start = -1;
        }
    }

    void addCrossing(double lat, double lon) {
        if (away(lat, lon) > ON_ROAD) return;
        synchronized (crossings) {
            crossings.add(new double[] { lat, lon });
        }
    }

    private static void add(List<Shape> to, Shape shape) {
        synchronized (to) { // OsmFile reads with several threads
            to.add(shape);
        }
    }

    /** Half the width of a kind of street in metres; 0 for what no car drives on. */
    static double halfWidth(String kind) {
        switch (kind) {
            case "motorway":
            case "trunk": return 5.5;
            case "primary":
            case "secondary": return 4;
            case "tertiary": return 3.5;
            case "motorway_link":
            case "trunk_link":
            case "primary_link":
            case "secondary_link":
            case "tertiary_link": return 2.3;
            case "residential":
            case "unclassified":
            case "living_street": return 2.8;
            case "service": return 2;
            default: return 0;
        }
    }

    private double away(double lat, double lon) {
        double least = Double.MAX_VALUE;
        double east = DEGREE * Math.cos(Math.toRadians(lat));
        for (int i = 0; i + 1 < line.length; i++) least = Math.min(least, away(lat, lon, line[i], line[i + 1], east));
        return least;
    }

    private static double away(double lat, double lon, double[] a, double[] b, double east) {
        double x = (b[1] - a[1]) * east;
        double y = (b[0] - a[0]) * DEGREE;
        double px = (lon - a[1]) * east;
        double py = (lat - a[0]) * DEGREE;
        double square = x * x + y * y;
        double part = square == 0 ? 0 : Math.max(0, Math.min(1, (px * x + py * y) / square));
        return Math.hypot(px - part * x, py - part * y);
    }

    private boolean isOnRoad(Shape shape) {
        double east = DEGREE * Math.cos(Math.toRadians(shape.middleLat));
        double reachLat = 0;
        double reachLon = 0;
        for (int i = 0; i < shape.lat.length; i++) {
            reachLat = Math.max(reachLat, Math.abs(shape.lat[i] - shape.middleLat));
            reachLon = Math.max(reachLon, Math.abs(shape.lon[i] - shape.middleLon));
        }
        reachLat += ON_ROAD / DEGREE;
        reachLon += ON_ROAD / east;
        for (int i = 0; i + 1 < line.length; i++) {
            double[] a = line[i];
            double[] b = line[i + 1];
            if (Math.min(a[0], b[0]) > shape.middleLat + reachLat || Math.max(a[0], b[0]) < shape.middleLat - reachLat
                    || Math.min(a[1], b[1]) > shape.middleLon + reachLon || Math.max(a[1], b[1]) < shape.middleLon - reachLon) continue;
            for (int j = 0; j < shape.lat.length; j++) {
                int next = (j + 1) % shape.lat.length;
                if (away(shape.lat[j], shape.lon[j], a, b, east) < ON_ROAD) return true;
                if (side(a, b, shape.lat[j], shape.lon[j]) != side(a, b, shape.lat[next], shape.lon[next])
                        && side(shape, j, next, a) != side(shape, j, next, b)) return true;
            }
        }
        return false;
    }

    private static boolean side(double[] a, double[] b, double lat, double lon) {
        return (b[0] - a[0]) * (lon - a[1]) > (b[1] - a[1]) * (lat - a[0]);
    }

    private static boolean side(Shape shape, int from, int to, double[] point) {
        return side(new double[] { shape.lat[from], shape.lon[from] }, new double[] { shape.lat[to], shape.lon[to] }, point[0], point[1]);
    }
}
