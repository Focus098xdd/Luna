package io.github.focus098xdd.luna.maps;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;
import android.widget.FrameLayout;

import net.prototux.aare.car.RearCarView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Drive View: the trip's road in 3D from behind the user's car, always dark. Everything in it comes from the map
 * ({@link Road}), the route and the position; other traffic can't be known, so none is drawn. Runs along between two
 * positions at the speed of the last one.
 */
final class DriveView extends FrameLayout {
    /** The camera, in metres: this far behind the car and above the road. */
    static final float BACK = 20;
    static final float HIGH = 9.4f;
    /** The nearest and farthest road drawn, in metres from the car, and the distance between two cuts through it. */
    private static final float NEAR = -17;
    private static final float FAR = 500;
    private static final float STEP = 3;
    private static final int CUTS = (int) ((FAR - NEAR) / STEP) + 1;
    /** One degree of latitude in metres. */
    static final double DEGREE = 111_195;
    private static final float CAR_METERS = 4.6f;
    private static final long FRAME_MS = 33;
    /** A position is trusted this long; then the car stops rather than driving on by itself. */
    private static final double TRUST_S = 2.5;
    /** From this far on the road sinks into the dark, and its lines end, in metres. */
    private static final float FOG = 160;
    private static final float LINES = 260;

    private static final int GROUND = 0xFF15161A;
    private static final int KERB = 0xFF3C3E45;
    private static final int LINE = 0xFFE6E7EA;
    private static final int YELLOW_LINE = 0xFFE8C51C;

    private final Navigator navigator;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pathPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fog = new Paint();
    private int pathColor;
    private final Path shape = new Path();
    private final RectF badge = new RectF();
    private final RearCarView car;
    private final MiniMap miniMap;
    private final SceneryPainter painter = new SceneryPainter();
    private final float density;

    /** The road's middle at each cut, in metres right of and ahead of the car's spot on the line, and its direction's right. */
    private final double[] midX = new double[CUTS];
    private final double[] midY = new double[CUTS];
    private final double[] rightX = new double[CUTS];
    private final double[] rightY = new double[CUTS];
    private final double[] leftEdge = new double[CUTS];
    private final double[] rightEdge = new double[CUTS];
    /** The line between a two-way road's directions is the route's own. */
    private final double[] middle = new double[CUTS];
    private final double[] spare = new double[CUTS];
    private final double[] lane = new double[CUTS];

    /** The part of the view nothing covers. */
    private float freeLeft;
    private float freeTop;
    private float freeRight;
    private float freeBottom;
    /** Pixels per metre at one metre away, and where the camera looks at. */
    private float focus;
    private float centerX;
    private float horizon;
    /** The car's own distance from the line, which the camera follows. */
    private double cameraX;
    /** Where the car looks, in degrees from north. */
    private double heading;

    private Route route;
    /** What is reported along the route, by distance from its start. */
    private final TreeMap<Double, Place> incidentsAt = new TreeMap<>();
    private List<Place> found;
    /** What {@link #crossings} was made from. */
    private Scenery scenery;
    /** Zebra crossings on the route, in metres from its start. */
    private final List<Double> crossings = new ArrayList<>();
    private Bitmap sign;
    private PlaceKind signKind;
    private double along;
    private double target;
    private double speed;
    private long targetAt;
    private long frameAt;

    DriveView(Context context) {
        super(context);
        navigator = Navigator.get(context);
        density = getResources().getDisplayMetrics().density;
        setWillNotDraw(false);
        setBackgroundColor(Color.BLACK);
        setClickable(true); // touches don't reach the map below
        setContentDescription(context.getString(io.github.focus098xdd.luna.R.string.maps_drive_view));
        Typeface font = getResources().getFont(net.prototux.aare.R.font.source_sans);
        paint.setTypeface(font);
        car = new RearCarView(context);
        car.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        miniMap = new MiniMap(context, this::invalidate);
        addView(car, new LayoutParams(RearCarView.SIZE, RearCarView.SIZE));
        onNavigation();
    }

    /**
     * How much of each side something else covers, in pixels.
     *
     * @param corner how wide the buttons at the top right are
     */
    void setCovered(float left, float top, float right, float bottom, float corner) {
        if (freeLeft == left && freeTop == top && freeRight == getWidth() - right && freeBottom == getHeight() - bottom) return;
        freeLeft = left;
        freeTop = top;
        freeRight = getWidth() - right;
        freeBottom = getHeight() - bottom;
        float width = freeRight - freeLeft;
        float height = freeBottom - freeTop;
        if (width <= 0 || height <= 0) return;
        focus = Math.min(height * 0.62f * BACK / HIGH, width * 1.7f);
        centerX = freeLeft + width / 2;
        horizon = freeTop + height * 0.8f - focus * HIGH / BACK;
        fog.setShader(new LinearGradient(0, horizon, 0, horizon + focus * HIGH / FOG, Color.BLACK, Color.TRANSPARENT, Shader.TileMode.CLAMP));
        colorPath();
        miniMap.place(freeRight - corner - 8 * density, freeTop,
                Math.min(150 * density, Math.min(height * 0.5f, (width - corner) * 0.42f)));
        float scale = focus / BACK * CAR_METERS * RearCarView.CAR_LENGTHS / RearCarView.SIZE;
        car.setScaleX(scale);
        car.setScaleY(scale);
        car.setTranslationX(centerX - RearCarView.SIZE / 2f);
        car.setTranslationY(horizon + focus * (HIGH - 0.7f) / BACK - RearCarView.SIZE / 2f);
        invalidate();
    }

    /** In the user's colour, and fading out far ahead. */
    private void colorPath() {
        pathColor = SavedPlaces.routeColor(getContext());
        pathPaint.setShader(new LinearGradient(0, horizon + focus * HIGH / 400, 0, horizon + focus * HIGH / 150,
                pathColor & 0xFFFFFF, pathColor, Shader.TileMode.CLAMP));
    }

    /** Finds those on the route: within 40 m of it, since the reports don't say which side of the road. */
    void onIncidents() {
        found = navigator.incidents;
        incidentsAt.clear();
        for (Place place : found) {
            Guidance.Spot spot = navigator.guidance.closest(place.lat, place.lon);
            if (spot.away < 40) incidentsAt.put(spot.along, place);
        }
        invalidate();
    }

    /** The trip moved on. */
    void onNavigation() {
        if (!navigator.isActive()) return;
        navigator.needRoad();
        navigator.needScenery();
        target = navigator.guidance.spot.along;
        targetAt = SystemClock.elapsedRealtime();
        speed = navigator.guidance.offRoute || navigator.location == null ? 0 : navigator.location.getSpeed();
        if (route != navigator.route || Math.abs(target - along) > 120) {
            route = navigator.route;
            along = target;
            scenery = null; // its crossings are somewhere else along this route
            onIncidents();
        }
        if (found != navigator.incidents) onIncidents();
        if (navigator.scenery != null && scenery != navigator.scenery) {
            scenery = navigator.scenery;
            crossings.clear();
            for (double[] at : scenery.crossings) {
                Guidance.Spot spot = navigator.guidance.closest(at[0], at[1]);
                if (spot.away < 5) crossings.add(spot.along);
            }
        }
        if (pathColor != SavedPlaces.routeColor(getContext())) colorPath(); // changed on the phone during the trip
        frameAt = 0;
        invalidate();
    }

    /** No position for a while, as in a tunnel: how fast the car is isn't known. */
    private boolean isLate() {
        return SystemClock.elapsedRealtime() - targetAt > 5000;
    }

    /** Moves the car to where it should be by now; false once it stands still. */
    private boolean move() {
        long now = SystemClock.elapsedRealtime();
        double passed = frameAt == 0 ? 0 : Math.min(0.2, (now - frameAt) / 1000.0);
        frameAt = now;
        double since = (now - targetAt) / 1000.0;
        double rolling = since < TRUST_S ? speed : 0;
        double ahead = target + speed * Math.min(since, TRUST_S);
        double step = rolling * passed + (ahead - along) * Math.min(1, passed * 1.5);
        // Never backwards for a position that was a little behind.
        along = Math.min(navigator.guidance.length(), along + (speed > 0 ? Math.max(0, step) : step));
        return rolling > 0 || Math.abs(ahead - along) > 0.05;
    }

    @Override protected void onDraw(Canvas canvas) {
        if (!navigator.isActive() || focus <= 0) return;
        if (move() && isShown()) postInvalidateDelayed(FRAME_MS);
        else if (!isLate()) postInvalidateDelayed(1000);
        Road road = navigator.road != null ? navigator.road : new Road(navigator.nextStep().keepsLeft, "");
        cut(road);
        paint.setColor(GROUND);
        canvas.drawRect(0, horizon, getWidth(), getHeight(), paint);
        strip(canvas, leftEdge, -1.9, rightEdge, 1.9, KERB);
        if (scenery == null) {
            sides(canvas, road, KERB, 1.2);
            sides(canvas, road, Color.BLACK, 0);
        } else {
            painter.look(cameraX, focus, centerX, horizon);
            painter.drawStreets(canvas, scenery, KERB);
        }
        strip(canvas, leftEdge, -0.3, rightEdge, 0.3, Color.BLACK);
        lines(canvas, road);
        canvas.drawRect(0, horizon - 1, getWidth(), horizon + focus * HIGH / FOG, fog);
        if (scenery != null) painter.drawBuildings(canvas, scenery);
        drawPath(canvas); // over the buildings: it must be seen around a corner, too
        lights(canvas, road);
        Guidance.Spot here = navigator.guidance.at(along);
        miniMap.draw(canvas, navigator.route, here.lat, here.lon, heading, pathColor);
        values(canvas, road);
        incident(canvas);
        paint.setColor(0xB3FFFFFF);
        paint.setFontVariationSettings("'wght' 400");
        paint.setTextAlign(Paint.Align.RIGHT);
        paint.setTextSize(10 * density);
        canvas.drawText("© OpenStreetMap", freeRight - 6 * density, freeBottom - 4 * density, paint);
    }

    @Override protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        miniMap.stop();
    }

    // ---- The road around the car ----

    private double distance(int cut) {
        return NEAR + cut * STEP;
    }

    /** Lays the road's cuts out around the car, which looks along {@code y}. */
    private void cut(Road road) {
        Guidance guidance = navigator.guidance;
        Guidance.Spot here = guidance.at(along);
        double north = DEGREE;
        double east = north * Math.cos(Math.toRadians(here.lat));
        for (int i = 0; i < CUTS; i++) {
            // The middle of a few spots: corners become curves.
            double x = 0;
            double y = 0;
            for (int by = -1; by <= 1; by++) {
                double there = along + distance(i) + by * 6;
                Guidance.Spot spot = guidance.at(there);
                // Before the start and behind the end the line goes straight on.
                double beyond = there < 0 ? there : Math.max(0, there - guidance.length());
                x += (spot.lon - here.lon) * east + Math.sin(Math.toRadians(spot.bearing)) * beyond;
                y += (spot.lat - here.lat) * north + Math.cos(Math.toRadians(spot.bearing)) * beyond;
            }
            midX[i] = x / 3;
            midY[i] = y / 3;
        }
        int car = Math.round(-NEAR / STEP);
        double aheadX = midX[car + 3] - midX[car - 2];
        double aheadY = midY[car + 3] - midY[car - 2];
        double length = Math.max(1e-6, Math.hypot(aheadX, aheadY));
        heading = Math.toDegrees(Math.atan2(aheadX, aheadY));
        double sin = aheadX / length;
        double cos = aheadY / length;
        double part = -NEAR / STEP - (int) (-NEAR / STEP);
        double carX = midX[car] * (1 - part) + midX[car + 1] * part;
        double carY = midY[car] * (1 - part) + midY[car + 1] * part;
        painter.turn(here.lat, here.lon, carX, carY, sin, cos);
        for (int i = 0; i < CUTS; i++) {
            double x = midX[i] - carX;
            double y = midY[i] - carY;
            midX[i] = x * cos - y * sin;
            midY[i] = x * sin + y * cos;
        }
        for (int i = 0; i < CUTS; i++) {
            int before = Math.max(0, i - 1);
            int after = Math.min(CUTS - 1, i + 1);
            double x = midX[after] - midX[before];
            double y = midY[after] - midY[before];
            double size = Math.max(1e-6, Math.hypot(x, y));
            rightX[i] = y / size;
            rightY[i] = -x / size;
            double there = Math.max(0, along + distance(i));
            leftEdge[i] = road.leftEdge(there);
            rightEdge[i] = leftEdge[i] + (road.isOneWay(there) ? 1 : 2) * road.lanes(there) * Road.LANE;
            lane[i] = road.path(there, route, guidance);
        }
        // A lane more or less doesn't begin with a step.
        for (int pass = 0; pass < 2; pass++) {
            soften(leftEdge);
            soften(rightEdge);
            soften(lane);
        }
        cameraX = between(lane, 0);
    }

    /** Each value becomes the middle of those up to 12 m away. */
    private void soften(double[] values) {
        System.arraycopy(values, 0, spare, 0, CUTS);
        for (int i = 0; i < CUTS; i++) {
            double sum = 0;
            for (int by = -4; by <= 4; by++) sum += spare[Math.max(0, Math.min(CUTS - 1, i + by))];
            values[i] = sum / 9;
        }
    }

    /** A cut's value at a distance from the car. */
    private static double between(double[] values, double distance) {
        double at = Math.max(0, Math.min(CUTS - 1.001, (distance - NEAR) / STEP));
        int i = (int) at;
        return values[i] + (values[i + 1] - values[i]) * (at - i);
    }

    private float screenX(double x, double y) {
        return (float) (centerX + focus * (x - cameraX) / (y + BACK));
    }

    private float screenY(double y, double high) {
        return (float) (horizon + focus * (HIGH - high) / (y + BACK));
    }

    /** Whether a spot is before the camera. */
    private static boolean isVisible(double y) {
        return y + BACK > 2.5;
    }

    private boolean isVisible(int cut, double from, double to) {
        return isVisible(midY[cut] + Math.min(0, Math.min(rightY[cut] * from, rightY[cut] * to)));
    }

    // ---- Drawing ----

    private void point(double x, double y, boolean first) {
        if (first) shape.moveTo(screenX(x, y), screenY(y, 0)); else shape.lineTo(screenX(x, y), screenY(y, 0));
    }

    /** The surface between two lines along the road, until it bends out of sight. */
    private void strip(Canvas canvas, double[] from, double plusFrom, double[] to, double plusTo, int color) {
        paint.setColor(color);
        strip(canvas, from, plusFrom, to, plusTo, 0, CUTS - 1, paint);
    }

    private void strip(Canvas canvas, double[] from, double plusFrom, double[] to, double plusTo, int first, int last, Paint with) {
        shape.rewind();
        while (first <= last && !isVisible(first, from[first] + plusFrom, to[first] + plusTo)) first++; // behind, before a turn
        int end = first;
        while (end <= last && isVisible(end, from[end] + plusFrom, to[end] + plusTo)) end++;
        if (end - first < 2) return;
        for (int i = first; i < end; i++) point(midX[i] + rightX[i] * (from[i] + plusFrom), midY[i] + rightY[i] * (from[i] + plusFrom), i == first);
        for (int i = end - 1; i >= first; i--) point(midX[i] + rightX[i] * (to[i] + plusTo), midY[i] + rightY[i] * (to[i] + plusTo), false);
        shape.close();
        canvas.drawPath(shape, with);
    }

    /** Other streets, as far as the map says where they leave. */
    private void sides(Canvas canvas, Road road, int color, double wider) {
        paint.setColor(color);
        double bearing = navigator.guidance.at(along).bearing;
        for (Road.Part part : road.parts) {
            double at = part.to - along;
            if (at < NEAR || part.sides.length == 0) continue;
            if (at > FAR - 20) break;
            double x = between(midX, at);
            double y = between(midY, at);
            for (double side : part.sides) {
                double angle = Math.toRadians(side - bearing);
                double alongX = Math.sin(angle);
                double alongY = Math.cos(angle);
                double half = Road.LANE + wider;
                double[][] corners = { { 0, -half }, { 45, -half }, { 45, half }, { 0, half } };
                boolean visible = true;
                for (double[] corner : corners) visible &= isVisible(y + alongY * corner[0] - alongX * corner[1]);
                if (!visible) continue;
                shape.rewind();
                for (double[] corner : corners) {
                    point(x + alongX * corner[0] + alongY * corner[1], y + alongY * corner[0] - alongX * corner[1], corner == corners[0]);
                }
                shape.close();
                canvas.drawPath(shape, paint);
            }
        }
    }

    private void lines(Canvas canvas, Road road) {
        // The edges, open where a street leaves.
        int start = 0;
        for (int i = 0; i <= CUTS; i++) {
            if (i < CUTS && !isCrossing(road, distance(i))) continue;
            if (i - start > 1) {
                paint.setColor(LINE);
                strip(canvas, leftEdge, 0, leftEdge, 0.16, start, i - 1, paint);
                strip(canvas, rightEdge, -0.16, rightEdge, 0, start, i - 1, paint);
                if (!road.isOneWay(along + distance((start + i) / 2))) middleLine(canvas, road, start, i - 1);
            }
            start = i + 1;
        }
        // Zebra crossings: half a metre of paint, half a metre of road.
        paint.setColor(LINE);
        for (double there : crossings) {
            double at = there - along;
            if (at < NEAR || at > LINES) continue;
            for (double off = between(leftEdge, at) + 0.5; off < between(rightEdge, at) - 0.3; off += 1) dash(canvas, at - 1.5, off, 0.25);
        }
        // Between the lanes: 3 m of line every 12, fixed to the road.
        paint.setColor(LINE);
        for (double there = Math.ceil((along + NEAR) / 12) * 12; there < along + LINES; there += 12) {
            double at = there - along;
            if (there < 0 || isCrossing(road, at)) continue;
            int lanes = road.lanes(there);
            double own = road.ownLeft(there);
            for (int i = 1; i < lanes; i++) {
                dash(canvas, at, own + i * Road.LANE);
                if (!road.isOneWay(there)) dash(canvas, at, (road.left ? 0 : -lanes * Road.LANE) + i * Road.LANE);
            }
        }
    }

    /** Solid and double between wide roads' directions, else dashed. */
    private void middleLine(Canvas canvas, Road road, int first, int last) {
        int color = road.yellow ? YELLOW_LINE : LINE;
        paint.setColor(color);
        if (road.lanes(along + distance((first + last) / 2)) > 1) {
            strip(canvas, middle, -0.28, middle, -0.1, first, last, paint);
            strip(canvas, middle, 0.1, middle, 0.28, first, last, paint);
            return;
        }
        for (double there = Math.ceil((along + distance(first)) / 12) * 12; there < along + Math.min(LINES, distance(last) - 3); there += 12) {
            dash(canvas, there - along, between(middle, there - along));
        }
    }

    private void dash(Canvas canvas, double at, double beside) {
        dash(canvas, at, beside, 0.08);
    }

    /** Three metres of paint along the road. */
    private void dash(Canvas canvas, double at, double beside, double half) {
        shape.rewind();
        for (int i = 0; i < 4; i++) {
            double there = at + (i == 1 || i == 2 ? 3 : 0);
            double off = beside + (i < 2 ? -half : half);
            double y = between(midY, there) + between(rightY, there) * off;
            if (!isVisible(y)) return;
            point(between(midX, there) + between(rightX, there) * off, y, i == 0);
        }
        shape.close();
        canvas.drawPath(shape, paint);
    }

    private boolean isCrossing(Road road, double at) {
        double there = along + at;
        for (double by = -5; by <= 5; by += 10) {
            Road.Part part = road.at(Math.max(0, there + by));
            if (part.sides.length > 0 && Math.abs(part.to - there) < 5.5) return true;
        }
        return false;
    }

    /** Where to drive, from the car's nose on. */
    private void drawPath(Canvas canvas) {
        int first = (int) Math.ceil((CAR_METERS / 2 + 0.6 - NEAR) / STEP);
        double left = navigator.guidance.length() - along;
        int last = Math.min(CUTS - 1, (int) ((left - NEAR) / STEP));
        if (last > first) strip(canvas, lane, -0.95, lane, 0.95, first, last, pathPaint);
    }

    /** Traffic lights stand where the map has them; their colour isn't known, so all three lamps stay dark. */
    private void lights(Canvas canvas, Road road) {
        for (Road.Part part : road.parts) {
            double at = part.to - along;
            if (!part.signal || at < 0) continue;
            if (at > 180) break;
            double beside = road.left ? between(leftEdge, at) - 1.2 : between(rightEdge, at) + 1.2;
            double y = between(midY, at) + between(rightY, at) * beside;
            if (!isVisible(y)) continue;
            float scale = (float) (focus / (y + BACK));
            float x = screenX(between(midX, at) + between(rightX, at) * beside, y);
            paint.setColor(0xFF6B6E76);
            canvas.drawRect(x - 0.07f * scale, screenY(y, 3.4), x + 0.07f * scale, screenY(y, 0), paint);
            paint.setColor(0xFF2B2D33);
            canvas.drawRoundRect(x - 0.28f * scale, screenY(y, 4.9), x + 0.28f * scale, screenY(y, 3.4), 0.1f * scale, 0.1f * scale, paint);
            paint.setColor(0xFF8D9099);
            for (int i = 0; i < 3; i++) canvas.drawCircle(x, screenY(y, 3.67 + i * 0.48), 0.16f * scale, paint);
        }
    }

    /** The next thing reported on the route: a sign over the road, and from 2 km on what it is and how far. */
    private void incident(Canvas canvas) {
        Map.Entry<Double, Place> next = incidentsAt.ceilingEntry(along);
        double at = next == null ? Double.MAX_VALUE : next.getKey() - along;
        if (at > 2000) return;
        Place place = next.getValue();
        if (at < FAR - 20 && isVisible(between(midY, at))) {
            double y = between(midY, at) + between(rightY, at) * between(lane, at);
            float x = screenX(between(midX, at) + between(rightX, at) * between(lane, at), y);
            float size = Math.max(28 * density, Math.min(64 * density, (float) (focus * 1.6 / (y + BACK))));
            badge.set(x - size / 2, screenY(y, 2.4) - size / 2, x + size / 2, screenY(y, 2.4) + size / 2);
            if (signKind != place.kind) sign = place.kind.badge(Math.round(64 * density));
            signKind = place.kind;
            canvas.drawBitmap(sign, null, badge, null);
        }
        String text = MapsApi.distance(at) + "  " + place.name;
        paint.setFontVariationSettings("'wght' 600");
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(16 * density);
        float widest = freeRight - freeLeft - 60 * density;
        int fits = paint.breakText(text, true, widest, null);
        if (fits < text.length()) text = text.substring(0, Math.max(1, fits - 1)) + "…";
        float left = freeLeft + 16 * density;
        float bottom = freeBottom - 14 * density;
        paint.setColor(place.kind.color);
        canvas.drawRoundRect(left, bottom - 38 * density, left + paint.measureText(text) + 28 * density, bottom, 12 * density, 12 * density, paint);
        paint.setColor(Color.WHITE);
        canvas.drawText(text, left + 14 * density, bottom - 13.5f * density, paint);
    }

    /** The speed and its limit, at the top left. */
    private void values(Canvas canvas, Road road) {
        float x = freeLeft + 18 * density;
        float y = freeTop + 62 * density;
        paint.setColor(Color.WHITE);
        paint.setFontVariationSettings("'wght' 500");
        paint.setTextAlign(Paint.Align.LEFT);
        paint.setTextSize(64 * density);
        canvas.drawText(isLate() ? "–" : String.format(Locale.getDefault(), "%d", Math.round(speed * 3.6)), x, y, paint);
        paint.setTextSize(15 * density);
        paint.setColor(0xFFA7A9B0);
        canvas.drawText(getContext().getString(io.github.focus098xdd.luna.R.string.maps_speed_unit), x + 2 * density, y + 20 * density, paint);
        int limit = road.limit(along);
        if (limit == 0) return;
        float radius = 21 * density;
        float centerX = x + radius;
        float centerY = y + 34 * density + radius;
        paint.setColor(0xFFD8232A);
        canvas.drawCircle(centerX, centerY, radius, paint);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(centerX, centerY, radius * 0.8f, paint);
        paint.setColor(Color.BLACK);
        paint.setFontVariationSettings("'wght' 700");
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTextSize(radius * (limit > 99 ? 0.75f : 0.95f));
        canvas.drawText(String.valueOf(limit), centerX, centerY + radius * 0.3f, paint);
    }
}
