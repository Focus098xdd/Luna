package io.github.focus098xdd.luna.maps;

import android.app.Presentation;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.location.Location;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import androidx.car.app.CarContext;
import androidx.car.app.SurfaceCallback;
import androidx.car.app.SurfaceContainer;
import androidx.car.app.model.Action;
import androidx.car.app.model.ActionStrip;

import io.github.focus098xdd.luna.R;

import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.location.modes.CameraMode;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapLibreMapOptions;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;

/** The map behind Android Auto's templates: a MapLibre view on a virtual display that draws onto the car's surface. */
final class CarMap implements SurfaceCallback {
    private final CarContext car;
    private final Navigator navigator;
    private VirtualDisplay display;
    private Presentation window;
    private MapView view;
    private MapLibreMap map;
    private Style style;
    private TextView credit;
    private boolean resumed;
    private int width;
    private int height;
    /** The part no template covers. */
    private Rect visible = new Rect();

    /** The place and route to show before the trip starts, or null. */
    private Place place;
    private Route preview;
    /** The trip's route on the map. */
    private Route guided;
    private boolean following = true;
    /** The road in 3D, over the map during a trip by car unless the driver asked for the {@link #flat} map. */
    private DriveView driveView;
    private boolean flat;

    CarMap(CarContext car) {
        this.car = car;
        navigator = Navigator.get(car);
    }

    @Override public void onSurfaceAvailable(SurfaceContainer container) {
        if (container.getSurface() == null || container.getWidth() <= 0 || container.getHeight() <= 0) {
            onSurfaceDestroyed(container);
            return;
        }
        boolean resized = container.getWidth() != width || container.getHeight() != height;
        width = container.getWidth();
        height = container.getHeight();
        visible = new Rect(0, 0, width, height);
        following = true;
        // From Luna Auto's dashboard to the whole screen and back: the same map goes on, on another surface. Making
        // a new one each time showed an empty map first, and could hang while the graphics were still starting.
        // Before Android 12 a Presentation closes itself when its display changes size.
        if (display != null && (!resized || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)) {
            if (resized) display.resize(width, height, container.getDpi());
            display.setSurface(container.getSurface());
            resume();
            aim();
            return;
        }
        release();
        display = car.getSystemService(DisplayManager.class).createVirtualDisplay("LunaMaps", width, height,
                container.getDpi(), container.getSurface(), DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY);
        window = new Presentation(car, display.getDisplay());
        MapLibre.getInstance(car.getApplicationContext());
        view = new MapView(window.getContext(), MapLibreMapOptions.createFromAttributes(window.getContext())
                .textureMode(true).logoEnabled(false).compassEnabled(false).attributionEnabled(false)
                .foregroundLoadColor(car.isDarkMode() ? 0xFF26282C : 0xFFF7F4EC)); // MapStyle's land, until it is drawn
        view.onCreate(null);
        FrameLayout frame = new FrameLayout(window.getContext());
        frame.addView(view);
        credit = new TextView(window.getContext()); // the attribution button needs a tap, which a car's map doesn't get
        credit.setText("© OpenStreetMap");
        credit.setTextSize(10);
        credit.setPadding(0, 0, 8, 4);
        frame.addView(credit, new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END));
        window.setContentView(frame);
        window.show();
        view.addOnLayoutChangeListener((v, left, top, right, bottom, wasLeft, wasTop, wasRight, wasBottom) -> {
            v.post(this::coverDriveView);
            if (following && (right - left != wasRight - wasLeft || bottom - top != wasBottom - wasTop)) v.post(this::aim);
        });
        resume();
        updateDriveView();
        view.getMapAsync(ready -> {
            map = ready;
            Location last = new Locator(car).last();
            map.setCameraPosition(new CameraPosition.Builder()
                    .target(last == null ? new LatLng(20, 0) : new LatLng(last.getLatitude(), last.getLongitude()))
                    .zoom(last == null ? 1 : 14).build());
            applyStyle();
        });
    }

    /** Hidden: the map stops drawing, but stays for the next surface until the session ends. */
    @Override public void onSurfaceDestroyed(SurfaceContainer container) {
        if (display == null) return;
        pause();
        display.setSurface(null);
    }

    private void resume() {
        if (resumed) return;
        resumed = true;
        view.onStart();
        view.onResume();
        if (driveView == null) return;
        driveView.setVisibility(View.VISIBLE);
        driveView.onNavigation();
    }

    private void pause() {
        if (!resumed) return;
        resumed = false;
        if (driveView != null) driveView.setVisibility(View.INVISIBLE); // it stops drawing
        view.onPause();
        view.onStop();
    }

    void release() {
        map = null;
        style = null;
        driveView = null; // goes with its window
        if (view != null) {
            pause();
            view.onDestroy();
            view = null;
        }
        if (window != null) window.dismiss();
        window = null;
        if (display != null) display.release();
        display = null;
    }

    /** Light or dark, as the car says. */
    void applyStyle() {
        if (map == null) return;
        style = null;
        MapLibreMap current = map;
        tintCredit();
        map.setStyle(MapTools.style(window.getContext(), car.isDarkMode()), loaded -> {
            if (map != current) return;
            style = loaded;
            draw();
        });
    }

    private void tintCredit() {
        credit.setVisibility(driveView != null ? View.GONE : View.VISIBLE); // it has its own
        credit.setTextColor(car.isDarkMode() ? 0xB3FFFFFF : 0xB3000000);
    }

    @Override public void onVisibleAreaChanged(Rect area) {
        if (area.isEmpty() || area.equals(visible)) return;
        visible = new Rect(area);
        if (credit != null) credit.setPadding(0, 0, width - visible.right + 8, height - visible.bottom + 4);
        coverDriveView();
        if (following) aim();
    }

    // ---- What it shows ----

    /** A place, with the way there once it is known; null for just where the car is. */
    void show(Place shown, Route route) {
        place = shown;
        preview = route;
        following = true;
        draw();
    }

    private boolean isCarTrip() {
        return navigator.isActive() && navigator.mode == MapsApi.Mode.DRIVE;
    }

    /** Puts the road in 3D over the map, or takes it away; the map stays loaded below. */
    private void updateDriveView() {
        boolean wanted = isCarTrip() && !flat;
        if (window == null || wanted == (driveView != null)) return;
        FrameLayout frame = (FrameLayout) view.getParent();
        if (wanted) {
            driveView = new DriveView(window.getContext());
            driveView.addOnLayoutChangeListener((v, left, top, right, bottom, wasLeft, wasTop, wasRight, wasBottom) -> v.post(this::coverDriveView));
            frame.addView(driveView, 1);
            if (!resumed) driveView.setVisibility(View.INVISIBLE);
        } else {
            frame.removeView(driveView);
            driveView = null;
        }
        view.setVisibility(wanted ? View.INVISIBLE : View.VISIBLE);
        tintCredit();
    }

    private void coverDriveView() {
        if (driveView == null || driveView.getWidth() == 0) return;
        driveView.setCovered(visible.left, visible.top, width - visible.right, height - visible.bottom, 0);
    }

    void onNavigation() {
        updateDriveView();
        if (driveView != null) driveView.onNavigation();
        if (guided != navigator.route || !navigator.isActive()) {
            if (navigator.isActive()) following = true;
            draw();
        } else if (driveView == null && style != null && map.getLocationComponent().isLocationComponentActivated()) {
            map.getLocationComponent().forceLocationUpdate(navigator.location);
        }
    }

    void onIncidents() {
        MapTools.showIncidents(style, navigator.incidents);
        if (driveView != null) driveView.onIncidents();
    }

    private void draw() {
        if (style == null) return;
        boolean trip = navigator.isActive();
        guided = trip ? navigator.route : null;
        MapTools.showIncidents(style, navigator.incidents);
        MapTools.showRoute(car, style, trip ? guided : preview, car.isDarkMode());
        MapTools.showPin(window.getContext(), style, trip ? navigator.place : place);
        if (Locator.isAllowed(car)) {
            MapTools.showDot(window.getContext(), map, style);
            MapTools.setNavigating(car, map, trip);
            if (trip) map.getLocationComponent().forceLocationUpdate(navigator.location);
        }
        if (following) aim();
        if (map.getCameraPosition().target != null) {
            navigator.needIncidents(map.getCameraPosition().target.getLatitude(), map.getCameraPosition().target.getLongitude());
        }
    }

    /** Points the camera at what is shown, in the part of the map that can be seen. */
    private void aim() {
        if (style == null) return;
        double[] covered = { visible.left, visible.top, width - visible.right, height - visible.bottom };
        boolean dot = map.getLocationComponent().isLocationComponentActivated();
        if (navigator.isActive() && dot) {
            covered[1] += visible.height() * 0.35; // the arrow stays low: more of the road ahead
            MapTools.follow(map, covered);
            return;
        }
        if (dot && place == null && preview == null) { // also Luna Auto's dashboard: it drives along without a trip
            MapTools.center(map, covered);
            return;
        }
        if (dot) map.getLocationComponent().setCameraMode(CameraMode.NONE);
        int edge = visible.height() / 8;
        if (preview != null) {
            try {
                map.setCameraPosition(new CameraPosition.Builder(map.getCameraPosition()).tilt(0).bearing(0)
                        .padding(0, 0, 0, 0).build());
                map.moveCamera(MapTools.fit(preview, (int) covered[0] + edge, (int) covered[1] + edge,
                        (int) covered[2] + edge, (int) covered[3] + edge));
            } catch (RuntimeException ignored) { } // already there: no box to fit
            return;
        }
        Location last = place == null ? new Locator(car).last() : null;
        if (place == null && last == null) return;
        map.animateCamera(CameraUpdateFactory.newCameraPosition(new CameraPosition.Builder().zoom(15).tilt(0).bearing(0)
                .target(place != null ? new LatLng(place.lat, place.lon) : new LatLng(last.getLatitude(), last.getLongitude()))
                .padding(covered).build()));
    }

    // ---- Touch ----

    @Override public void onScroll(float distanceX, float distanceY) {
        if (map == null || driveView != null) return;
        stopFollowing();
        map.scrollBy(-distanceX, -distanceY);
    }

    @Override public void onScale(float focusX, float focusY, float scaleFactor) {
        if (map == null || driveView != null || scaleFactor <= 0) return;
        stopFollowing();
        map.moveCamera(CameraUpdateFactory.zoomBy(Math.log(scaleFactor) / Math.log(2)));
    }

    private void stopFollowing() {
        if (following && map.getLocationComponent().isLocationComponentActivated()) {
            map.getLocationComponent().setCameraMode(CameraMode.NONE);
        }
        following = false;
    }

    private void zoom(double by) {
        if (map == null) return;
        stopFollowing();
        map.animateCamera(CameraUpdateFactory.zoomBy(by));
    }

    /** The buttons beside the map; Pan also lets cars without a touchscreen move it. */
    ActionStrip buttons(boolean withZoom) {
        ActionStrip.Builder strip = new ActionStrip.Builder().addAction(Action.PAN)
                .addAction(button(R.drawable.ic_maps_locate, () -> {
                    following = true;
                    aim();
                }));
        if (withZoom) {
            strip.addAction(button(R.drawable.ic_nav_zoom_in, () -> zoom(1)))
                    .addAction(button(R.drawable.ic_nav_zoom_out, () -> zoom(-1)));
        }
        return strip.build();
    }

    /** At most two on a trip, more would cover End on a low screen: the switch to the flat map, and there Pan. */
    ActionStrip tripButtons(Runnable changed) {
        if (!isCarTrip()) return buttons(false);
        ActionStrip.Builder strip = new ActionStrip.Builder();
        if (flat) strip.addAction(Action.PAN); // to 3D and back follows the car again
        return strip.addAction(button(flat ? R.drawable.ic_maps_road : R.drawable.ic_maps_flat, () -> {
            flat = !flat;
            following = true;
            updateDriveView();
            draw();
            changed.run();
        })).build();
    }

    private Action button(int icon, Runnable action) {
        return new Action.Builder().setIcon(CarMapsSession.icon(car, icon)).setOnClickListener(action::run).build();
    }
}
