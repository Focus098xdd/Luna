package io.github.focus098xdd.luna.maps;

import io.github.focus098xdd.luna.R;

import java.util.ArrayList;
import java.util.List;

/**
 * Follows a route: from each position it finds the spot on the line, the next turn, what is left, and
 * whether something should be said now. Plain Java, so a whole drive can be tested without a device.
 */
final class Guidance {
    /** Something to say. */
    static final class Cue {
        /** The turn it is about, or -1 for "continue for {@link #meters}". */
        final int step;
        /** How far away it is; 0 for now. */
        final double meters;
        /** The turn right after it, or -1. */
        final int then;

        Cue(int step, double meters, int then) {
            this.step = step;
            this.meters = meters;
            this.then = then;
        }
    }

    /** A spot on the line. */
    static final class Spot {
        double lat;
        double lon;
        /** The line's direction there, in degrees from north. */
        double bearing;
        /** Metres from the start of the line. */
        double along;
        /** Metres between the position and the line. */
        double away = Double.MAX_VALUE;
    }

    private static final double METERS_PER_DEGREE = 111_195;
    /** Slower than this (m/s), a position's direction means nothing. */
    static final double MOVING = 3;
    private static final double OFF_ROUTE_METERS = 35;
    private static final int OFF_ROUTE_FIXES = 4;
    /** How far past a turn it still counts as ahead: positions jump about. */
    private static final double PASSED_METERS = 8;

    private final Route route;
    private final boolean driving;
    /** Metres from the start to each point, and to each step. */
    private final double[] pointAt;
    private final double[] stepAt;
    /** What was said about each step: 0 nothing, 1 early, 2 soon, 3 now. */
    private final int[] said;
    /** The first position may be a car park away from the line: getting closer to it isn't being lost. */
    private double slack = -1;
    private int offFixes;
    private int announced = -1;

    /** Where on the line the device is. */
    Spot spot;
    /** The step coming up; never the first, which is only the start. */
    int next;
    double metersToNext;
    double metersLeft;
    double secondsLeft;
    boolean offRoute;
    boolean arrived;

    Guidance(Route route, MapsApi.Mode mode) {
        this.route = route;
        driving = mode == MapsApi.Mode.DRIVE;
        pointAt = new double[route.points.length];
        for (int i = 1; i < pointAt.length; i++) {
            double[] from = route.points[i - 1];
            double[] to = route.points[i];
            pointAt[i] = pointAt[i - 1] + Math.hypot(east(from, to[1]), north(from, to[0]));
        }
        stepAt = new double[route.steps.size()];
        said = new int[stepAt.length];
        double scale = route.meters > 0 ? length() / route.meters : 1;
        for (int i = 1; i < stepAt.length; i++) stepAt[i] = stepAt[i - 1] + route.steps.get(i - 1).meters * scale;
        stepAt[stepAt.length - 1] = length();
        move(at(0));
    }

    double length() {
        return pointAt[pointAt.length - 1];
    }

    /** Whether something has to be done at a step, rather than just driving on. */
    private boolean isTurn(int index) {
        int text = route.steps.get(index).textRes;
        return index == stepAt.length - 1 || index > 0 && text != R.string.maps_step_straight
                && text != R.string.maps_step_depart && text != R.string.maps_step_exit_roundabout;
    }

    private int turnFrom(int index) {
        while (index < stepAt.length - 1 && !isTurn(index)) index++;
        return index;
    }

    /** The first turn behind this distance. */
    int turnAfter(double along) {
        int step = 1;
        while (step < stepAt.length - 1 && stepAt[step] < along) step++;
        return turnFrom(step);
    }

    /** Metres from the start of the line to a step. */
    double stepAt(int step) {
        return stepAt[step];
    }

    /** The spot of the whole line that is closest to a place. */
    Spot closest(double lat, double lon) {
        return nearest(lat, lon, Double.NaN, 0, length());
    }

    /** The line between two distances: latitudes and longitudes. */
    List<double[]> line(double from, double to) {
        List<double[]> line = new ArrayList<>();
        Spot start = at(from);
        line.add(new double[] { start.lat, start.lon });
        for (int i = 0; i < pointAt.length; i++) if (pointAt[i] > from && pointAt[i] < to) line.add(route.points[i]);
        Spot end = at(to);
        line.add(new double[] { end.lat, end.lon });
        return line;
    }

    /** The turn after {@link #next}, or -1. */
    int afterNext() {
        return next == stepAt.length - 1 ? -1 : turnFrom(next + 1);
    }

    /**
     * A new position: {@code speed} in m/s, {@code accuracy} in metres, {@code bearing} in degrees (only used
     * while moving; NaN if unknown). Answers with what to say, or null.
     */
    Cue update(double lat, double lon, double speed, double accuracy, double bearing) {
        if (arrived) return null;
        double heading = speed >= MOVING ? bearing : Double.NaN;
        // Near the last spot first: a line may cross itself, or come back along the same road.
        Spot found = nearest(lat, lon, heading, spot.along - 60, spot.along + 400);
        double reach = Math.max(OFF_ROUTE_METERS, accuracy + 15);
        if (found.away > Math.max(reach, slack)) {
            Spot anywhere = nearest(lat, lon, heading, 0, length());
            if (anywhere.away <= reach) found = anywhere;
        }
        slack = slack < 0 ? found.away + 20 : Math.min(slack, found.away + 20);
        boolean lost = found.away > Math.max(reach, slack);
        boolean backwards = !Double.isNaN(heading) && difference(heading, found.bearing) > 120;
        offFixes = lost || backwards ? offFixes + 1 : 0;
        offRoute = offFixes >= OFF_ROUTE_FIXES;
        if (lost) return null;
        move(found);
        return backwards ? null : cue(speed);
    }

    private void move(Spot to) {
        spot = to;
        int step = 0;
        while (step < stepAt.length - 1 && stepAt[step + 1] + PASSED_METERS < to.along) step++;
        next = turnFrom(Math.min(step + 1, stepAt.length - 1));
        metersToNext = Math.max(0, stepAt[next] - to.along);
        metersLeft = Math.max(0, length() - to.along);
        double stepLength = step + 1 < stepAt.length ? stepAt[step + 1] - stepAt[step] : 0;
        double done = stepLength > 0 ? Math.max(0, Math.min(1, (to.along - stepAt[step]) / stepLength)) : 1;
        secondsLeft = route.steps.get(step).seconds * (1 - done);
        for (int i = step + 1; i < stepAt.length; i++) secondsLeft += route.steps.get(i).seconds;
    }

    private Cue cue(double speed) {
        if (metersLeft <= (driving ? 25 : 15)) { // even before a last turn into the driveway
            arrived = true;
            return new Cue(stepAt.length - 1, 0, -1);
        }
        double now = Math.max(driving ? 30 : 12, speed * 4);
        double soon = Math.max(driving ? 250 : 60, speed * 15);
        double early = speed > 20 ? 2000 : 0;
        int level = metersToNext <= now && next < stepAt.length - 1 ? 3 : metersToNext <= soon ? 2 : metersToNext <= early ? 1 : 0;
        boolean first = announced < 0;
        boolean changed = announced != next;
        announced = next;
        if (level > said[next]) {
            said[next] = level;
            // Just before the turn itself, one instruction is enough.
            if (level == 2 && !first && metersToNext < now * 1.7) return null;
            return level == 3 ? new Cue(next, 0, closeAfter(speed)) : new Cue(next, metersToNext, -1);
        }
        if (first) return new Cue(next, metersToNext, -1);
        return changed && level == 0 && metersToNext > soon * 2 ? new Cue(-1, metersToNext, -1) : null;
    }

    /** The turn after the next one, if there is no time to say it later. */
    private int closeAfter(double speed) {
        int after = afterNext();
        return after > 0 && stepAt[after] - stepAt[next] <= Math.max(driving ? 80 : 30, speed * 6) ? after : -1;
    }

    /** The spot this far along the line. */
    Spot at(double along) {
        int i = 1;
        int last = pointAt.length - 1;
        while (i < last) {
            int middle = (i + last) >>> 1;
            if (pointAt[middle] < along) i = middle + 1; else last = middle;
        }
        return onSegment(i, pointAt[i] == pointAt[i - 1] ? 0
                : Math.max(0, Math.min(1, (along - pointAt[i - 1]) / (pointAt[i] - pointAt[i - 1]))));
    }

    /** The closest spot between two distances, preferring a stretch that leads the way the device is moving. */
    private Spot nearest(double lat, double lon, double heading, double from, double to) {
        Spot best = null;
        double bestCost = Double.MAX_VALUE;
        for (int i = 1; i < pointAt.length; i++) {
            if (pointAt[i] < from || pointAt[i - 1] > to) continue;
            double[] start = route.points[i - 1];
            double x = east(start, route.points[i][1]);
            double y = north(start, route.points[i][0]);
            double px = east(start, lon);
            double py = north(start, lat);
            double square = x * x + y * y;
            double part = square == 0 ? 0 : Math.max(0, Math.min(1, (px * x + py * y) / square));
            double away = Math.hypot(px - part * x, py - part * y);
            double cost = away;
            if (!Double.isNaN(heading) && square > 0 && difference(heading, direction(x, y)) > 90) cost += 30;
            if (cost >= bestCost) continue;
            bestCost = cost;
            best = onSegment(i, part);
            best.away = away;
        }
        return best == null ? at(from) : best;
    }

    private Spot onSegment(int i, double part) {
        double[] from = route.points[i - 1];
        double[] to = route.points[i];
        Spot result = new Spot();
        result.lat = from[0] + (to[0] - from[0]) * part;
        result.lon = from[1] + (to[1] - from[1]) * part;
        result.bearing = direction(east(from, to[1]), north(from, to[0]));
        result.along = pointAt[i - 1] + (pointAt[i] - pointAt[i - 1]) * part;
        return result;
    }

    private static double east(double[] from, double lon) {
        return (lon - from[1]) * METERS_PER_DEGREE * Math.cos(Math.toRadians(from[0]));
    }

    private static double north(double[] from, double lat) {
        return (lat - from[0]) * METERS_PER_DEGREE;
    }

    private static double direction(double x, double y) {
        return (Math.toDegrees(Math.atan2(x, y)) + 360) % 360;
    }

    /** The angle between two directions, 0 to 180. */
    private static double difference(double a, double b) {
        double angle = Math.abs(a - b) % 360;
        return angle > 180 ? 360 - angle : angle;
    }
}
