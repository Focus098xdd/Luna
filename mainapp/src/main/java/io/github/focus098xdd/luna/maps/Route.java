package io.github.focus098xdd.luna.maps;

import java.util.List;

/** A way to a place: how long it is, its line and its turns. */
final class Route {
    /** One instruction, and how far it is until the next. */
    static final class Step {
        final int textRes;
        /** The road it leads onto; may be empty. */
        final String road;
        final double meters;

        Step(int textRes, String road, double meters) {
            this.textRes = textRes;
            this.road = road;
            this.meters = meters;
        }
    }

    final double meters;
    final double seconds;
    /** The line as a GeoJSON geometry. */
    final String geometry;
    /** The box around the line: south, west, north, east. */
    final double[] bounds;
    final List<Step> steps;

    Route(double meters, double seconds, String geometry, double[] bounds, List<Step> steps) {
        this.meters = meters;
        this.seconds = seconds;
        this.geometry = geometry;
        this.bounds = bounds;
        this.steps = steps;
    }
}
