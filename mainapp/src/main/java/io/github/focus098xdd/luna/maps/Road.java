package io.github.focus098xdd.luna.maps;

import io.github.focus098xdd.luna.R;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * What is known of the road along a route: lanes, speed limits, traffic lights and side streets. Plain Java, and
 * honest only about the map: which lane the car is in is a guess from the next turn. Metres to the right of the
 * route's line are positive, and "along" is metres from its start, as in {@link Guidance}.
 */
final class Road {
    /** A stretch of it that is the same all along. */
    static final class Part {
        double from;
        double to;
        /** In the direction of the trip. */
        final int lanes;
        final boolean oneWay;
        /** Motorways and the like: lanes are changed earlier. */
        final boolean fast;
        /** In km/h; 0 if unknown. */
        final int limit;
        /** A traffic light at its end. */
        final boolean signal;
        /** Where other roads leave at its end, in degrees from north. */
        final double[] sides;

        Part(double meters, int lanes, boolean oneWay, boolean fast, int limit, boolean signal, double... sides) {
            to = meters;
            this.lanes = lanes;
            this.oneWay = oneWay;
            this.fast = fast;
            this.limit = limit;
            this.signal = signal;
            this.sides = sides;
        }
    }

    static final double LANE = 3.5;
    /** Shorter pieces, as inside a crossing, keep the lanes of the road before them. */
    private static final double SHORT = 30;
    /** How far before a turn the car is in its lane. */
    private static final double TURN_LANE = 250;
    private static final double TURN_LANE_FAST = 900;
    /** Half of the way a lane change takes. */
    private static final double CHANGE = 25;
    /** Countries that paint the middle line yellow. */
    private static final List<String> YELLOW = Arrays.asList("AR", "BR", "CA", "CL", "CN", "CO", "KR", "MX", "NO", "PE", "TH", "TW", "US");
    private static final Part UNKNOWN = new Part(Double.MAX_VALUE, 1, false, false, 0, false);

    /** Traffic keeps left. */
    final boolean left;
    final boolean yellow;
    final List<Part> parts = new ArrayList<>();

    /** {@code country} as two letters, or empty. */
    Road(boolean left, String country) {
        this.left = left;
        yellow = YELLOW.contains(country);
    }

    double end() {
        return parts.isEmpty() ? 0 : parts.get(parts.size() - 1).to;
    }

    /** Adds the parts that lie between two distances; their own lengths may be off a little. */
    void add(List<Part> more, double from, double to) {
        double sum = 0;
        for (Part part : more) sum += part.to;
        if (sum <= 0) return;
        double at = from;
        for (Part part : more) {
            part.from = at;
            at += part.to * (to - from) / sum;
            part.to = at;
            parts.add(part);
        }
    }

    private int index(double along) {
        int low = 0;
        int high = parts.size() - 1;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (parts.get(middle).to < along) low = middle + 1; else high = middle;
        }
        return low;
    }

    /** The stretch there; a plain two-way street where nothing is known. */
    Part at(double along) {
        if (parts.isEmpty() || along > end() || along < parts.get(0).from) return UNKNOWN;
        return parts.get(index(along));
    }

    /** The stretch whose lanes count there. */
    private Part shape(double along) {
        Part here = at(along);
        for (int i = here == UNKNOWN ? 0 : index(along); i > 0 && here.to - here.from < SHORT; ) here = parts.get(--i);
        return here;
    }

    int lanes(double along) {
        return shape(along).lanes;
    }

    boolean isOneWay(double along) {
        return shape(along).oneWay;
    }

    /** The last known speed limit within the last 300 m: short pieces often lack it. 0 if there is none. */
    int limit(double along) {
        if (at(along) == UNKNOWN) return 0;
        for (int i = index(along); i >= 0 && parts.get(i).to > along - 300; i--) {
            if (parts.get(i).limit > 0) return parts.get(i).limit;
        }
        return 0;
    }

    /** The left edge of the whole road. */
    double leftEdge(double along) {
        int lanes = lanes(along);
        return isOneWay(along) ? -lanes * LANE / 2 : -lanes * LANE;
    }

    /** Where the lanes of the trip's direction begin, seen from the left. */
    double ownLeft(double along) {
        return isOneWay(along) || left ? leftEdge(along) : 0;
    }

    /** -1 for a turn to the left, 1 to the right, 0 for neither. */
    static int side(Route.Step step) {
        int text = step.textRes;
        if (text == R.string.maps_step_left || text == R.string.maps_step_keep_left) return -1;
        if (text == R.string.maps_step_right || text == R.string.maps_step_keep_right) return 1;
        if (text == R.string.maps_step_uturn) return step.keepsLeft ? 1 : -1;
        return text == R.string.maps_step_arrive ? step.keepsLeft ? -1 : 1 : 0;
    }

    /** The guess at the car's lane, 0 on the left: the turn's side before a turn, else where one usually drives. */
    int lane(double along, Route route, Guidance guidance) {
        int lanes = lanes(along);
        int turn = guidance.turnAfter(along);
        int side = guidance.stepAt(turn) - along > (shape(along).fast ? TURN_LANE_FAST : TURN_LANE) ? 0 : side(route.steps.get(turn));
        if (side != 0) return side < 0 ? 0 : lanes - 1;
        int fromEdge = lanes > 2 ? 1 : 0; // the outermost of many is for those who get on and off
        return left ? fromEdge : lanes - 1 - fromEdge;
    }

    /** Where the car drives there, in metres to the right of the route's line; lanes are changed smoothly. */
    double path(double along, Route route, Guidance guidance) {
        double sum = 0;
        int count = 0;
        for (double by = -CHANGE; by <= CHANGE; by += CHANGE / 3) {
            double there = Math.max(0, along + by);
            sum += ownLeft(there) + (lane(there, route, guidance) + 0.5) * LANE;
            count++;
        }
        return sum / count;
    }
}
