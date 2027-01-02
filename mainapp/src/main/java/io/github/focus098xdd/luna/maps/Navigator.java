package io.github.focus098xdd.luna.maps;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import io.github.focus098xdd.luna.R;

import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The one trip under way, shared by the phone's screen, the car's and the notification: follows the
 * position along the route, speaks the turns and finds a new way when the driver takes another one.
 * Main thread only. shortcut: lives in memory, so a trip ends if Android kills LunaMaps' process.
 */
final class Navigator {
    interface Listener {
        /** The trip started, moved on or ended. */
        void onNavigation();

        /** {@link #incidents} changed. */
        default void onIncidents() { }
    }

    private static final long REROUTE_EVERY_MS = 10_000;
    private static final double SIMULATED_SPEED = 14;
    /** How much of the road is asked for at once, and how early the next piece. */
    private static final double ROAD_METERS = 20_000;
    private static final double ROAD_AHEAD_METERS = 3_000;
    private static final double SCENERY_AHEAD_METERS = 1_000;
    private static final long ROAD_RETRY_MS = 15_000;
    private static final long INCIDENTS_EVERY_MS = 180_000;
    private static final String KEY_MUTED = "nav_muted";

    @SuppressLint("StaticFieldLeak") // holds the application's context
    private static Navigator instance;

    private final Context context;
    private final MapsApi api = new MapsApi();
    final OsmData osm;
    private final Locator locator;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private Voice voice;
    private long lastReroute;
    /** Whether the last new route was refused, so the next may start in any direction. */
    private boolean anyDirection;
    /** Counts trips, so a late answer never changes a newer one. */
    private int trip;
    private boolean simulated;
    /** When more of {@link #road} was last asked for, or 0; whether an answer is still to come. */
    private long roadAsked;
    private boolean roadLoading;

    Place place;
    MapsApi.Mode mode;
    Route route;
    /** The road along {@link #route} as far as it is known, or null; only loaded on {@link #needRoad}. */
    Road road;
    /** What is beside the road, or null; only loaded on {@link #needScenery}. Stays when the route changes: the place is the same. */
    Scenery scenery;
    private Route sceneryRoute;
    private long sceneryAsked;
    private boolean sceneryLoading;
    /** Null when there is no trip. */
    Guidance guidance;
    /** What blocks or slows roads now, in Thailand. */
    List<Place> incidents = Collections.emptyList();
    private long incidentsAsked;
    boolean rerouting;
    /** Whether the last trip reached its place. */
    boolean arrived;
    boolean muted;
    /** Where to draw the device: on the route while it is followed. */
    Location location;

    private Navigator(Context context) {
        this.context = context;
        locator = new Locator(context);
        osm = new OsmData(context);
        muted = SavedPlaces.prefs(context).getBoolean(KEY_MUTED, false);
    }

    static Navigator get(Context context) {
        if (instance == null) instance = new Navigator(context.getApplicationContext());
        return instance;
    }

    void addListener(Listener listener) {
        listeners.add(listener);
    }

    void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    private void changed() {
        for (Listener listener : listeners) listener.onNavigation();
    }

    boolean isActive() {
        return guidance != null;
    }

    Route.Step nextStep() {
        return route.steps.get(guidance.next);
    }

    String nextText() {
        return Turns.text(context, nextStep(), place.name);
    }

    /** When the trip ends, in milliseconds. */
    long arrivalTime() {
        return System.currentTimeMillis() + Math.round(guidance.secondsLeft * 1000);
    }

    /** Needs the exact location, see {@link Locator#isExactAllowed}. */
    void start(Place to, MapsApi.Mode by, Route way) {
        trip++;
        place = to;
        mode = by;
        arrived = rerouting = anyDirection = simulated = false;
        handler.removeCallbacksAndMessages(null);
        if (voice != null) {
            voice.stop();
            voice.close();
        }
        voice = new Voice(context);
        follow(way);
        try {
            context.startService(new Intent(context, NavigationService.class));
        } catch (IllegalStateException e) { // not allowed from the background; the car keeps the process alive
            Log.w("LunaMaps", "No notification for this trip", e);
        }
        locator.follow(this::onLocation);
        changed();
    }

    private void follow(Route way) {
        route = way;
        road = null;
        roadLoading = false;
        roadAsked = 0;
        guidance = new Guidance(way, mode);
        show(guidance.spot, 0);
    }

    /** Keeps {@link #incidents} up to date while someone looks at this spot; nothing is asked for outside Thailand. */
    void needIncidents(double lat, double lon) {
        long now = SystemClock.elapsedRealtime();
        if (lat < 5.5 || lat > 20.6 || lon < 97.3 || lon > 105.8 || incidentsAsked != 0 && now - incidentsAsked < INCIDENTS_EVERY_MS) return;
        incidentsAsked = now;
        api.incidents(found -> {
            if (found == null) return; // tried again later
            incidents = found;
            for (Listener listener : listeners) listener.onIncidents();
        });
    }

    /** Loads what is known of the road ahead, piece by piece; for DriveView, so the map alone costs no extra data. */
    void needRoad() {
        if (!isActive() || roadLoading) return;
        double from = road == null ? guidance.spot.along : road.end();
        double to = Math.min(guidance.length(), from + ROAD_METERS);
        long now = SystemClock.elapsedRealtime();
        if (to - from < 1 || road != null && guidance.spot.along < from - ROAD_AHEAD_METERS
                || roadAsked != 0 && now - roadAsked < ROAD_RETRY_MS) return;
        roadAsked = now;
        roadLoading = true;
        Route way = route;
        api.road(guidance.line(from, to), from, to, found -> {
            if (way != route) return;
            roadLoading = false;
            if (found == null) return;
            if (road == null) road = found; else road.parts.addAll(found.parts);
            if (isActive()) changed();
        });
    }

    /** Loads what is beside the road ahead, as {@link #needRoad} does for the road. */
    void needScenery() {
        if (!isActive() || sceneryLoading) return;
        double along = guidance.spot.along;
        long now = SystemClock.elapsedRealtime();
        if (sceneryRoute == route && (scenery.to >= guidance.length() || along < scenery.to - SCENERY_AHEAD_METERS)
                || sceneryAsked != 0 && now - sceneryAsked < ROAD_RETRY_MS) return;
        sceneryAsked = now;
        sceneryLoading = true;
        Route way = route;
        osm.load(guidance, along, found -> {
            sceneryLoading = false;
            if (found == null || !isActive()) return;
            scenery = found;
            sceneryRoute = way;
            changed();
        });
    }

    void stop() {
        if (!isActive()) return;
        scenery = null;
        sceneryRoute = null;
        trip++;
        locator.stop();
        handler.removeCallbacksAndMessages(null);
        guidance = null;
        rerouting = false;
        if (!arrived) voice.stop();
        voice.close();
        voice = null;
        changed();
    }

    void setMuted(boolean on) {
        muted = on;
        SavedPlaces.prefs(context).edit().putBoolean(KEY_MUTED, on).apply();
        if (on && voice != null) voice.stop();
        changed();
    }

    /** Drives the route by itself: how Google tests navigation apps in a parked car. */
    void simulate() {
        if (!isActive() || simulated) return;
        simulated = true;
        locator.stop();
        handler.post(new Runnable() {
            @Override public void run() {
                Guidance.Spot to = guidance.at(guidance.spot.along + SIMULATED_SPEED);
                handler.postDelayed(this, 1000); // first: arriving takes it away again
                onLocation(locationAt(to, SIMULATED_SPEED));
            }
        });
    }

    private void onLocation(Location at) {
        if (!isActive()) return;
        needIncidents(at.getLatitude(), at.getLongitude());
        Guidance.Cue cue = guidance.update(at.getLatitude(), at.getLongitude(), at.getSpeed(), at.getAccuracy(),
                at.hasBearing() ? at.getBearing() : Double.NaN);
        if (cue != null) say(Turns.spoken(context, route, cue, place.name));
        if (guidance.arrived) {
            arrived = true;
            stop();
            return;
        }
        if (guidance.offRoute) {
            location = at;
            reroute(at);
        } else {
            rerouting = false;
            show(guidance.spot, at.getSpeed());
        }
        changed();
    }

    private void reroute(Location from) {
        long now = SystemClock.elapsedRealtime();
        if (lastReroute != 0 && now - lastReroute < REROUTE_EVERY_MS) return;
        lastReroute = now;
        if (!rerouting) say(context.getString(R.string.maps_rerouting));
        rerouting = true;
        int current = trip;
        api.route(mode, from.getLatitude(), from.getLongitude(), anyDirection ? Double.NaN : heading(from), place, found -> {
            if (current != trip || !rerouting) return; // ended, or back on the old route
            anyDirection = found == null;
            if (found == null) return; // tried again while still off the route
            rerouting = false;
            follow(found);
            changed();
        });
    }

    /** Which way someone is going, so that a route doesn't begin with a U-turn; NaN when standing. */
    static double heading(Location at) {
        return at.hasBearing() && at.getSpeed() >= Guidance.MOVING ? at.getBearing() : Double.NaN;
    }

    private void say(String text) {
        if (!muted) voice.say(text);
    }

    private void show(Guidance.Spot spot, double speed) {
        location = locationAt(spot, speed);
    }

    private static Location locationAt(Guidance.Spot spot, double speed) {
        Location at = new Location(LocationManager.GPS_PROVIDER);
        at.setLatitude(spot.lat);
        at.setLongitude(spot.lon);
        at.setBearing((float) spot.bearing);
        at.setSpeed((float) speed);
        at.setAccuracy(5);
        at.setTime(System.currentTimeMillis());
        at.setElapsedRealtimeNanos(SystemClock.elapsedRealtimeNanos());
        return at;
    }
}
