package io.github.focus098xdd.luna.maps;

import android.content.Context;

import androidx.car.app.navigation.model.Maneuver;

import io.github.focus098xdd.luna.R;

import java.util.Locale;

/** How the steps of a route are written, spoken and drawn, the same on the phone and in the car. */
final class Turns {
    /** Text, icon, and what Android Auto calls it. */
    private static final int[][] LOOKS = {
            { R.string.maps_step_depart, R.drawable.ic_nav_straight, Maneuver.TYPE_DEPART },
            { R.string.maps_step_arrive, R.drawable.ic_nav_arrive, Maneuver.TYPE_DESTINATION },
            { R.string.maps_step_left, R.drawable.ic_nav_left, Maneuver.TYPE_TURN_NORMAL_LEFT },
            { R.string.maps_step_right, R.drawable.ic_nav_right, Maneuver.TYPE_TURN_NORMAL_RIGHT },
            { R.string.maps_step_keep_left, R.drawable.ic_nav_keep_left, Maneuver.TYPE_KEEP_LEFT },
            { R.string.maps_step_keep_right, R.drawable.ic_nav_keep_right, Maneuver.TYPE_KEEP_RIGHT },
            { R.string.maps_step_straight, R.drawable.ic_nav_straight, Maneuver.TYPE_STRAIGHT },
            { R.string.maps_step_merge, R.drawable.ic_nav_merge, Maneuver.TYPE_MERGE_SIDE_UNSPECIFIED },
    };

    private Turns() { }

    /** "Turn left onto Main Street". {@code destination} is where the last step arrives. */
    static String text(Context context, Route.Step step, String destination) {
        if (step.textRes == R.string.maps_step_arrive) {
            return context.getString(R.string.maps_step_arrive_at, destination);
        }
        String text = step.textRes == R.string.maps_step_roundabout && step.exit > 0
                ? context.getString(R.string.maps_step_roundabout_exit, step.exit) : context.getString(step.textRes);
        if (step.road.isEmpty()) return text;
        return context.getString(step.textRes == R.string.maps_step_depart ? R.string.maps_step_on : R.string.maps_step_onto,
                text, step.road);
    }

    /** "In 300 meters, turn left onto Main Street, then turn right". */
    static String spoken(Context context, Route route, Guidance.Cue cue, String destination) {
        if (cue.step < 0) return context.getString(R.string.maps_say_continue, distance(context, cue.meters));
        Route.Step step = route.steps.get(cue.step);
        boolean arrival = step.textRes == R.string.maps_step_arrive;
        String text = arrival && cue.meters == 0 ? context.getString(R.string.maps_arrived, destination)
                : text(context, step, destination);
        if (cue.meters > 0) text = context.getString(R.string.maps_say_in, distance(context, cue.meters), lower(text));
        if (cue.then < 0) return text;
        return context.getString(R.string.maps_say_then, text, lower(text(context, route.steps.get(cue.then), destination)));
    }

    private static String lower(String text) {
        return text.substring(0, 1).toLowerCase(Locale.getDefault()) + text.substring(1);
    }

    private static String distance(Context context, double meters) {
        double rounded = round(meters);
        if (rounded < 1000) return context.getString(R.string.maps_say_meters, (int) rounded);
        return rounded == 1000 ? context.getString(R.string.maps_say_kilometer)
                : context.getString(R.string.maps_say_kilometers, kilometers(rounded));
    }

    /** "1.5", but "2" instead of "2.0". */
    static String kilometers(double meters) {
        return meters % 1000 == 0 ? String.valueOf((int) (meters / 1000)) : String.format(Locale.ROOT, "%.1f", meters / 1000);
    }

    /** A distance as someone would say it: 40, 350, 1500 or 12000. */
    static double round(double meters) {
        double unit = meters < 95 ? 10 : meters < 950 ? 50 : meters < 9_950 ? 100 : 1000;
        return Math.max(10, Math.round(meters / unit) * unit);
    }

    static int icon(Route.Step step) {
        if (step.textRes == R.string.maps_step_uturn) {
            return step.keepsLeft ? R.drawable.ic_nav_uturn_right : R.drawable.ic_nav_uturn_left;
        }
        for (int[] look : LOOKS) if (look[0] == step.textRes) return look[1];
        return R.drawable.ic_nav_roundabout;
    }

    /** One of {@link Maneuver}'s types. */
    static int maneuver(Route.Step step) {
        for (int[] look : LOOKS) if (look[0] == step.textRes) return look[2];
        boolean left = step.keepsLeft;
        if (step.textRes == R.string.maps_step_uturn) return left ? Maneuver.TYPE_U_TURN_RIGHT : Maneuver.TYPE_U_TURN_LEFT;
        if (step.textRes == R.string.maps_step_exit_roundabout) {
            return left ? Maneuver.TYPE_ROUNDABOUT_EXIT_CW : Maneuver.TYPE_ROUNDABOUT_EXIT_CCW;
        }
        if (step.exit > 0) {
            return left ? Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW : Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW;
        }
        return left ? Maneuver.TYPE_ROUNDABOUT_ENTER_CW : Maneuver.TYPE_ROUNDABOUT_ENTER_CCW;
    }
}
