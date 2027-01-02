package io.github.focus098xdd.luna.maps;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;

import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.maps.Style;
import org.maplibre.android.snapshotter.MapSnapshotter;

/**
 * The flat map in Drive View's corner: the streets and the route around the car, which drives upwards. It has no
 * frame: the land is black, which adds nothing to what is below, and the streets fade out around it. A picture of the
 * map is taken now and then and only moved and turned in between, because a second live map would cost too much.
 */
final class MiniMap {
    /** How much of the world the square shows, in metres, and how far down the car is in it. */
    private static final double METERS = 1200;
    private static final float CAR_DOWN = 0.74f;
    /** The picture is this much larger than the square: it must reach its corners in every direction until the next one. */
    private static final float LARGER = 2.8f;
    private static final double DEGREE = 111_319.5;
    private static final long RETRY_MS = 10_000;

    private final Context context;
    private final Runnable changed;
    private final float density;
    private final RectF box = new RectF();
    private final RectF pictureBox = new RectF();
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint lighten = new Paint();
    private final Paint fade = new Paint();
    private final Path arrow = new Path();

    /** What is drawn: the map's picture, the route's line on it, and the spot in its middle. */
    private Bitmap picture;
    private Path line = new Path();
    private double lat;
    private double lon;
    private Route route;
    /** The next picture, until it is ready. */
    private MapSnapshotter shooting;
    private long failedAt;

    /** @param changed called when there is something new to draw */
    MiniMap(Context context, Runnable changed) {
        this.context = context;
        this.changed = changed;
        density = context.getResources().getDisplayMetrics().density;
        lighten.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.LIGHTEN));
        fade.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.DST_IN));
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        arrow.moveTo(0, -9 * density);
        arrow.lineTo(6.5f * density, 7 * density);
        arrow.lineTo(0, 3.5f * density);
        arrow.lineTo(-6.5f * density, 7 * density);
        arrow.close();
    }

    /** Where it is in the view, in pixels: a square this wide, with its top right corner there; hidden if it is too small. */
    void place(float right, float top, float size) {
        if (box.right == right && box.top == top && box.width() == size) return;
        stop();
        picture = null;
        route = null; // the line is as large as the square, too
        if (size < 60 * density) { // no room, as while a phone is being turned
            box.setEmpty();
            return;
        }
        box.set(right - size, top, right, top + size);
        float radius = size / 2;
        fade.setShader(new RadialGradient(box.centerX(), box.centerY(), radius,
                new int[] { Color.BLACK, Color.BLACK, Color.TRANSPARENT }, new float[] { 0, 0.72f, 1 }, Shader.TileMode.CLAMP));
    }

    /** Ends the picture under way. */
    void stop() {
        if (shooting != null) shooting.cancel();
        shooting = null;
    }

    void draw(Canvas canvas, Route trip, double carLat, double carLon, double heading, int color) {
        if (box.isEmpty()) return;
        if (route != trip) {
            stop();
            route = trip;
            picture = null;
            settle(carLat, carLon, null);
        }
        float scale = (float) (box.width() / METERS);
        double east = DEGREE * Math.cos(Math.toRadians(lat));
        float x = (float) ((carLon - lon) * east * scale);
        float y = (float) ((lat - carLat) * DEGREE * scale);
        boolean far = Math.hypot(x, y) > box.width() * (LARGER / 2 - 0.9f); // 0.9: from the car to the square's corner
        if (shooting == null && (far || picture == null && SystemClock.elapsedRealtime() - failedAt > RETRY_MS)) shoot(carLat, carLon);

        float carX = box.centerX();
        float carY = box.top + box.height() * CAR_DOWN;
        canvas.saveLayer(box, lighten);
        canvas.save();
        canvas.translate(carX, carY);
        canvas.rotate((float) -heading);
        canvas.translate(-x, -y);
        paint.setColor(Color.BLACK);
        if (picture != null) {
            float half = box.width() * LARGER / 2;
            pictureBox.set(-half, -half, half, half);
            canvas.drawBitmap(picture, null, pictureBox, paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(4.5f * density);
        paint.setColor(color);
        canvas.drawPath(line, paint);
        canvas.restore();
        paint.setStyle(Paint.Style.FILL);
        canvas.drawPaint(fade); // not a rectangle: its soft edge would leave a line
        canvas.restore();

        canvas.save();
        canvas.translate(carX, carY);
        paint.setColor(Color.WHITE);
        canvas.drawPath(arrow, paint);
        canvas.restore();
    }

    /** Takes the map's picture around a spot; without a network there is only the route's line. */
    private void shoot(double aroundLat, double aroundLon) {
        float size = box.width() / density;
        double zoom = Math.log(DEGREE * 360 / 512 * Math.cos(Math.toRadians(aroundLat)) * size / METERS) / Math.log(2);
        int side = Math.round(size * LARGER);
        MapSnapshotter next = new MapSnapshotter(context, new MapSnapshotter.Options(side, side)
                .withPixelRatio(Math.min(2, density)).withLogo(false).withAttribution(false) // Drive View names the source
                .withStyleBuilder(new Style.Builder().fromJson(MapTools.streets(context)))
                .withCameraPosition(new CameraPosition.Builder().target(new LatLng(aroundLat, aroundLon)).zoom(zoom).tilt(0).bearing(0).build()));
        shooting = next;
        next.start(ready -> {
            if (shooting != next) return;
            shooting = null;
            settle(aroundLat, aroundLon, ready.getBitmap());
            changed.run();
        }, error -> {
            if (shooting != next) return;
            shooting = null;
            failedAt = SystemClock.elapsedRealtime();
            settle(aroundLat, aroundLon, null);
            changed.run();
        });
    }

    /** From now on everything is drawn around this spot. */
    private void settle(double aroundLat, double aroundLon, Bitmap map) {
        lat = aroundLat;
        lon = aroundLon;
        picture = map;
        line = new Path();
        double scale = box.width() / METERS;
        double east = DEGREE * Math.cos(Math.toRadians(lat)) * scale;
        double reach = box.width() * LARGER;
        boolean drawing = false;
        double[] before = null;
        for (double[] point : route.points) {
            double[] spot = { (point[1] - lon) * east, (lat - point[0]) * DEGREE * scale };
            // Only the part near here: a long trip has many thousands of points.
            boolean near = before != null && Math.min(before[0], spot[0]) < reach && Math.max(before[0], spot[0]) > -reach
                    && Math.min(before[1], spot[1]) < reach && Math.max(before[1], spot[1]) > -reach;
            if (near && !drawing) line.moveTo((float) before[0], (float) before[1]);
            if (near) line.lineTo((float) spot[0], (float) spot[1]);
            drawing = near;
            before = spot;
        }
    }
}
