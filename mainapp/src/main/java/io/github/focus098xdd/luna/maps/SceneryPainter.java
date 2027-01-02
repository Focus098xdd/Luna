package io.github.focus098xdd.luna.maps;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Draws a {@link Scenery} as {@link DriveView}'s camera sees it: water and streets on the ground, buildings as blocks. */
final class SceneryPainter {
    /** How far ahead and to the side something is drawn, in metres. */
    private static final double AHEAD = 260;
    private static final double ASIDE = 160;
    private static final double NEAREST = 2.6 - DriveView.BACK;
    /** A building whose height isn't known is a low block; towers end here, or they would hide the speed and the map. */
    private static final double LOW = 4;
    private static final double HIGHEST = 12;

    private static final int WATER = 0xFF12304A;
    private static final int FRONT = 0xFF3A3E47;
    private static final int SIDE = 0xFF2C2F36;
    private static final int ROOF = 0xFF4C515C;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path shape = new Path();
    private final Path second = new Path();
    private final List<Scenery.Shape> seen = new ArrayList<>();
    private double[] xs = new double[64];
    private double[] ys = new double[64];

    private double lat;
    private double lon;
    private double east;
    private double carX;
    private double carY;
    private double sin;
    private double cos;
    private double cameraX;
    private float focus;
    private float centerX;
    private float horizon;

    /** The spot on the route, the car's place beside it in metres and the direction it looks. */
    void turn(double lat, double lon, double carX, double carY, double sin, double cos) {
        this.lat = lat;
        this.lon = lon;
        this.carX = carX;
        this.carY = carY;
        this.sin = sin;
        this.cos = cos;
        east = DriveView.DEGREE * Math.cos(Math.toRadians(lat));
    }

    void look(double cameraX, float focus, float centerX, float horizon) {
        this.cameraX = cameraX;
        this.focus = focus;
        this.centerX = centerX;
        this.horizon = horizon;
    }

    private double x(double atLat, double atLon) {
        return ((atLon - lon) * east - carX) * cos - ((atLat - lat) * DriveView.DEGREE - carY) * sin;
    }

    private double y(double atLat, double atLon) {
        return ((atLon - lon) * east - carX) * sin + ((atLat - lat) * DriveView.DEGREE - carY) * cos;
    }

    /** Puts a shape's points into {@link #xs} and {@link #ys}; false if none of it can be seen. */
    private boolean place(Scenery.Shape from) {
        int count = from.lat.length;
        if (xs.length < count * 2) {
            xs = new double[count * 2];
            ys = new double[count * 2];
        }
        boolean left = true;
        boolean right = true;
        boolean behind = true;
        boolean far = true;
        for (int i = 0; i < count; i++) {
            xs[i] = x(from.lat[i], from.lon[i]);
            ys[i] = y(from.lat[i], from.lon[i]);
            left &= xs[i] < -ASIDE;
            right &= xs[i] > ASIDE;
            behind &= ys[i] < NEAREST;
            far &= ys[i] > AHEAD;
        }
        return !left && !right && !behind && !far;
    }

    private void streets(Canvas canvas, Scenery scenery, int color, double wider) {
        paint.setColor(color);
        for (Scenery.Shape street : scenery.streets) {
            if (!place(street)) continue;
            int count = street.lat.length;
            double half = street.size + wider;
            // To the left side on the way there, and back along the right one.
            double[] lineX = java.util.Arrays.copyOf(xs, count);
            double[] lineY = java.util.Arrays.copyOf(ys, count);
            for (int i = 0; i < count; i++) {
                int before = Math.max(0, i - 1);
                int after = Math.min(count - 1, i + 1);
                double alongX = lineX[after] - lineX[before];
                double alongY = lineY[after] - lineY[before];
                double length = Math.max(1e-6, Math.hypot(alongX, alongY));
                alongX *= half / length;
                alongY *= half / length;
                // A little longer at its ends, so that streets meet without a gap.
                double beyond = i == 0 ? -0.5 : i == count - 1 ? 0.5 : 0;
                xs[i] = lineX[i] + alongX * beyond - alongY;
                ys[i] = lineY[i] + alongY * beyond + alongX;
                xs[2 * count - 1 - i] = lineX[i] + alongX * beyond + alongY;
                ys[2 * count - 1 - i] = lineY[i] + alongY * beyond - alongX;
            }
            shape.rewind();
            outline(shape, count * 2, 0);
            canvas.drawPath(shape, paint);
        }
    }

    void drawStreets(Canvas canvas, Scenery scenery, int kerb) {
        paint.setColor(WATER);
        for (Scenery.Shape water : scenery.water) {
            if (!place(water)) continue;
            shape.rewind();
            outline(shape, water.lat.length, 0);
            canvas.drawPath(shape, paint);
        }
        streets(canvas, scenery, kerb, 0.8);
        streets(canvas, scenery, Color.BLACK, 0);
    }

    void drawBuildings(Canvas canvas, Scenery scenery) {
        seen.clear();
        for (Scenery.Shape building : scenery.buildings) {
            double x = x(building.middleLat, building.middleLon);
            double y = y(building.middleLat, building.middleLon);
            if (Math.abs(x) < ASIDE && y > NEAREST - 40 && y < AHEAD) seen.add(building);
        }
        seen.sort(Comparator.comparingDouble(building -> -away(building)));
        for (Scenery.Shape building : seen) {
            if (!place(building)) continue;
            int count = building.lat.length;
            double high = building.size > 0 ? Math.max(2.5, Math.min(HIGHEST, building.size)) : LOW;
            double area = 0;
            for (int i = 0, before = count - 1; i < count; before = i++) area += xs[before] * ys[i] - xs[i] * ys[before];
            shape.rewind();
            second.rewind();
            for (int i = 0, before = count - 1; i < count; before = i++) {
                double alongX = xs[i] - xs[before];
                double alongY = ys[i] - ys[before];
                // Only the walls that face the camera.
                double facing = alongX * (-DriveView.BACK - ys[before]) - alongY * (cameraX - xs[before]);
                if (facing > 0 != area < 0) continue;
                wall(Math.abs(alongX) > Math.abs(alongY) ? shape : second, before, i, high);
            }
            int alpha = (int) (255 * Math.max(0, Math.min(1, (AHEAD - away(building)) / 120)));
            fill(canvas, second, SIDE, alpha);
            fill(canvas, shape, FRONT, alpha);
            if (high >= DriveView.HIGH) continue; // its roof is above the camera
            shape.rewind();
            outline(shape, count, high);
            fill(canvas, shape, ROOF, alpha);
        }
    }

    private void fill(Canvas canvas, Path with, int color, int alpha) {
        if (with.isEmpty()) return;
        paint.setColor(color);
        paint.setAlpha(alpha);
        canvas.drawPath(with, paint);
        paint.setAlpha(255);
    }

    private double away(Scenery.Shape building) {
        return Math.hypot(x(building.middleLat, building.middleLon) - cameraX, y(building.middleLat, building.middleLon) + DriveView.BACK);
    }

    private void wall(Path into, int from, int to, double high) {
        double fromX = xs[from];
        double fromY = ys[from];
        double toX = xs[to];
        double toY = ys[to];
        if (fromY < NEAREST && toY < NEAREST) return;
        if (fromY < NEAREST) {
            fromX += (toX - fromX) * (NEAREST - fromY) / (toY - fromY);
            fromY = NEAREST;
        } else if (toY < NEAREST) {
            toX += (fromX - toX) * (NEAREST - toY) / (fromY - toY);
            toY = NEAREST;
        }
        into.moveTo(screenX(fromX, fromY), screenY(fromY, 0));
        into.lineTo(screenX(toX, toY), screenY(toY, 0));
        into.lineTo(screenX(toX, toY), screenY(toY, high));
        into.lineTo(screenX(fromX, fromY), screenY(fromY, high));
        into.close();
    }

    /** Adds the shape placed last, this high, without what is behind the camera. */
    private void outline(Path into, int count, double high) {
        boolean first = true;
        for (int i = 0, before = count - 1; i < count; before = i++) {
            if (ys[i] < NEAREST != ys[before] < NEAREST) {
                double x = xs[before] + (xs[i] - xs[before]) * (NEAREST - ys[before]) / (ys[i] - ys[before]);
                point(into, x, NEAREST, high, first);
                first = false;
            }
            if (ys[i] < NEAREST) continue;
            point(into, xs[i], ys[i], high, first);
            first = false;
        }
        if (!first) into.close();
    }

    private void point(Path into, double x, double y, double high, boolean first) {
        if (first) into.moveTo(screenX(x, y), screenY(y, high)); else into.lineTo(screenX(x, y), screenY(y, high));
    }

    private float screenX(double x, double y) {
        return (float) (centerX + focus * (x - cameraX) / (y + DriveView.BACK));
    }

    private float screenY(double y, double high) {
        return (float) (horizon + focus * (DriveView.HIGH - high) / (y + DriveView.BACK));
    }
}
