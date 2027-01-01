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
        final double seconds;
        /** Which way out of a roundabout, counted from 1; 0 if it isn't one, or isn't known. */
        final int exit;

        /** Whether traffic there keeps left: U-turns and roundabouts go the other way round. */
        final boolean keepsLeft;

        Step(int textRes, String road, double meters, double seconds, int exit, boolean keepsLeft) {
            this.textRes = textRes;
            this.road = road;
            this.meters = meters;
            this.seconds = seconds;
            this.exit = exit;
            this.keepsLeft = keepsLeft;
        }
    }

    final double meters;
    final double seconds;
    /** The line as a GeoJSON geometry. */
    final String geometry;
    /** The line's points, each latitude and longitude. */
    final double[][] points;
    /** The box around the line: south, west, north, east. */
    final double[] bounds;
    final List<Step> steps;

    Route(double meters, double seconds, String geometry, double[][] points, double[] bounds, List<Step> steps) {
        this.meters = meters;
        this.seconds = seconds;
        this.geometry = geometry;
        this.points = points;
        this.bounds = bounds;
        this.steps = steps;
    }
}
