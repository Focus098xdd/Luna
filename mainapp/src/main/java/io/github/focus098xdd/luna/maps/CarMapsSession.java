package io.github.focus098xdd.luna.maps;

import android.content.Intent;
import android.content.res.Configuration;

import androidx.car.app.AppManager;
import androidx.car.app.CarContext;
import androidx.car.app.CarToast;
import androidx.car.app.Screen;
import androidx.car.app.ScreenManager;
import androidx.car.app.Session;
import androidx.car.app.model.CarIcon;
import androidx.car.app.model.Distance;
import androidx.car.app.navigation.NavigationManager;
import androidx.car.app.navigation.NavigationManagerCallback;
import androidx.car.app.navigation.model.Maneuver;
import androidx.car.app.navigation.model.Step;
import androidx.car.app.navigation.model.TravelEstimate;
import androidx.car.app.navigation.model.Trip;
import androidx.core.graphics.drawable.IconCompat;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import io.github.focus098xdd.luna.R;

import java.time.Instant;
import java.time.ZoneId;

/** LunaMaps on one car screen: its map, and the trip as the car should know it. */
final class CarMapsSession extends Session implements Navigator.Listener {
    private Navigator navigator;
    private NavigationManager manager;
    private CarMap map;
    /** Whether the car was told about the trip. */
    private boolean guiding;

    @Override public Screen onCreateScreen(Intent intent) {
        CarContext car = getCarContext();
        navigator = Navigator.get(car);
        map = new CarMap(car);
        car.getCarService(AppManager.class).setSurfaceCallback(map);
        manager = car.getCarService(NavigationManager.class);
        manager.setNavigationManagerCallback(new NavigationManagerCallback() {
            /** Another navigation app took over. */
            @Override public void onStopNavigation() {
                navigator.stop();
            }

            @Override public void onAutoDriveEnabled() {
                navigator.simulate();
            }
        });
        getLifecycle().addObserver(new DefaultLifecycleObserver() {
            @Override public void onDestroy(LifecycleOwner owner) {
                navigator.removeListener(CarMapsSession.this); // the trip goes on, on the phone
                if (guiding) manager.navigationEnded();
                manager.clearNavigationManagerCallback();
                map.release();
            }
        });
        navigator.addListener(this);

        Screen start = new CarPlacesScreen(car, map);
        Screen asked = navigator.isActive() ? new CarTripScreen(car, map) : screenFor(intent);
        if (navigator.isActive()) tellCar();
        if (asked == null) return start;
        car.getCarService(ScreenManager.class).push(start); // what Back leads to
        return asked;
    }

    /** What the assistant or another app asks for, or null. */
    private Screen screenFor(Intent intent) {
        GeoLink link = intent == null ? null : GeoLink.parse(intent.getDataString());
        if (link == null) return null;
        CarContext car = getCarContext();
        if (link.query != null) return new CarSearchScreen(car, map, link.query);
        return new CarRouteScreen(car, map, new Place(link.name == null ? car.getString(R.string.maps_dropped_pin) : link.name,
                "", link.lat, link.lon, PlaceKind.OTHER));
    }

    @Override public void onNewIntent(Intent intent) {
        Screen asked = screenFor(intent);
        if (asked == null) return;
        navigator.stop(); // a new destination replaces the old one
        getCarContext().getCarService(ScreenManager.class).push(asked);
    }

    @Override public void onCarConfigurationChanged(Configuration configuration) {
        map.applyStyle();
    }

    @Override public void onIncidents() {
        map.onIncidents();
    }

    @Override public void onNavigation() {
        ScreenManager screens = getCarContext().getCarService(ScreenManager.class);
        if (navigator.isActive()) {
            boolean started = !guiding;
            tellCar();
            if (started) screens.push(new CarTripScreen(getCarContext(), map)); // started here or on the phone
            else screens.getTop().invalidate();
        } else if (guiding) {
            guiding = false;
            manager.navigationEnded();
            if (navigator.arrived) {
                CarToast.makeText(getCarContext(), getCarContext().getString(R.string.maps_arrived, navigator.place.name),
                        CarToast.LENGTH_LONG).show();
            }
            screens.popToRoot();
        }
        map.onNavigation();
    }

    private void tellCar() {
        if (!guiding) manager.navigationStarted();
        guiding = true;
        Trip.Builder trip = new Trip.Builder();
        if (navigator.rerouting) {
            trip.setLoading(true);
        } else {
            Guidance guidance = navigator.guidance;
            trip.addStep(step(getCarContext(), navigator, guidance.next), estimate(guidance.metersToNext,
                    guidance.metersLeft > 0 ? guidance.secondsLeft * guidance.metersToNext / guidance.metersLeft : 0));
        }
        manager.updateTrip(trip.build());
    }

    // ---- The trip in the car's words, also for CarTripScreen ----

    static Step step(CarContext car, Navigator navigator, int index) {
        Route.Step step = navigator.route.steps.get(index);
        int type = Turns.maneuver(step);
        Maneuver.Builder maneuver = new Maneuver.Builder(type).setIcon(icon(car, Turns.icon(step)));
        if (type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW || type == Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CCW) {
            maneuver.setRoundaboutExitNumber(step.exit);
        }
        Step.Builder builder = new Step.Builder(Turns.text(car, step, navigator.place.name)).setManeuver(maneuver.build());
        if (!step.road.isEmpty()) builder.setRoad(step.road);
        return builder.build();
    }

    static TravelEstimate estimate(double meters, double seconds) {
        long left = Math.round(seconds);
        return new TravelEstimate.Builder(distance(meters), Instant.now().plusSeconds(left).atZone(ZoneId.systemDefault()))
                .setRemainingTimeSeconds(left).build();
    }

    static Distance distance(double meters) {
        if (meters < 995) return Distance.create(Math.round(meters / 10) * 10, Distance.UNIT_METERS);
        return Distance.create(meters / 1000, meters < 10_000 ? Distance.UNIT_KILOMETERS_P1 : Distance.UNIT_KILOMETERS);
    }

    static CarIcon icon(CarContext car, int res) {
        return new CarIcon.Builder(IconCompat.createWithResource(car, res)).build();
    }
}
