package io.github.focus098xdd.luna.maps;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedDispatcher;

import androidx.coordinatorlayout.widget.CoordinatorLayout;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.NestedScrollView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.settings.SettingsUi;
import io.github.focus098xdd.luna.ui.LunaTheme;

import org.json.JSONArray;
import org.json.JSONException;
import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.geometry.LatLngBounds;
import org.maplibre.android.location.LocationComponent;
import org.maplibre.android.location.LocationComponentActivationOptions;
import org.maplibre.android.location.modes.CameraMode;
import org.maplibre.android.location.modes.RenderMode;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.Property;
import org.maplibre.android.style.layers.PropertyFactory;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.geojson.Feature;
import org.maplibre.geojson.FeatureCollection;
import org.maplibre.geojson.Point;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * LunaMaps: an Apple Maps style map app on OpenStreetMap data, without Google services. The map is drawn
 * by MapLibre from OpenFreeMap's tiles ({@link MapStyle}); {@link MapsApi} finds places and routes. The
 * sheet (at the bottom of a phone, on the left of a tablet) shows the search, a place or a route.
 *
 * <p>Runs in its own process, so the map's memory, or a crash in it, never takes the home screen down.
 */
public final class MapsActivity extends Activity {
    private static final int REQUEST_LOCATION = 1;
    private static final int MAX_RECENTS = 12;
    private static final long SEARCH_DELAY_MS = 350;
    private static final long LOCATION_TIMEOUT_MS = 20_000;
    private static final float WIDE_DP = 600f;
    private static final float SHEET_WIDTH_DP = 380f;
    private static final String KEY_RECENTS = "recents";
    private static final String KEY_FAVORITES = "favorites";
    private static final String KEY_CAMERA = "camera";
    private static final String NO_FEATURES = "{\"type\":\"FeatureCollection\",\"features\":[]}";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MapsApi api = new MapsApi();
    private SettingsUi ui;
    private SharedPreferences prefs;
    private boolean dark;

    private MapView mapView;
    /** Null until the map is ready. */
    private MapLibreMap map;
    /** Null until its style is loaded. */
    private Style style;
    private boolean is3d;

    private LinearLayout controls;
    private TextView dimensionButton;
    private ImageView locateButton;
    private LinearLayout sheet;
    private BottomSheetBehavior<LinearLayout> behavior;
    private EditText search;
    private View searchRow;
    private TextView cancelSearch;
    private NestedScrollView scroll;
    private LinearLayout content;
    private Insets bars = Insets.NONE;
    private int keyboard;

    /** The place whose card or route is shown, or null while searching. */
    private Place place;
    /** Whether the route to {@link #place} is shown instead of its card. */
    private boolean routing;
    private MapsApi.Mode mode = MapsApi.Mode.DRIVE;
    /** Counts what is shown, so a late answer never replaces something newer. */
    private int generation;
    /** What waits for the location permission. */
    private Runnable afterPermission;
    /** Ends a running one-time location request, or null. */
    private Runnable stopLocating;
    private final Runnable searchNow = this::runSearch;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(LunaTheme.override(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new SettingsUi(this);
        prefs = getSharedPreferences("luna_maps", MODE_PRIVATE);
        dark = LunaTheme.isDark(this);
        MapLibre.getInstance(this);

        CoordinatorLayout root = new CoordinatorLayout(this);
        root.setBackgroundColor(dark ? 0xFF26282C : 0xFFF7F4EC);
        mapView = new MapView(this);
        mapView.onCreate(state);
        root.addView(mapView, new CoordinatorLayout.LayoutParams(-1, -1));
        root.addView(buildControls());
        root.addView(buildSheet());
        setContentView(root);

        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().setNavigationBarColor(Color.TRANSPARENT);
        WindowInsetsControllerCompat barsControl = WindowCompat.getInsetsController(getWindow(), root);
        barsControl.setAppearanceLightStatusBars(!dark);
        barsControl.setAppearanceLightNavigationBars(!dark);
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            keyboard = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            layoutForWindow();
            return WindowInsetsCompat.CONSUMED;
        });
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::handleBack);
        }
        showSearch();
        mapView.getMapAsync(this::onMapReady);
    }

    // ---- Map ----

    private void onMapReady(MapLibreMap ready) {
        map = ready;
        map.getUiSettings().setLogoEnabled(false);
        map.getUiSettings().setAttributionTintColor(ui.secondary);
        restoreCamera();
        layoutForWindow();
        map.addOnMapClickListener(this::onMapTapped);
        map.addOnMapLongClickListener(point -> {
            showPlace(new Place(getString(R.string.maps_dropped_pin), "", point.getLatitude(), point.getLongitude(),
                    PlaceKind.OTHER), false);
            return true;
        });
        map.addOnCameraMoveStartedListener(reason -> {
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) setTracking(false);
        });

        Style.Builder builder = new Style.Builder()
                .fromJson(MapStyle.fill(readStyle(), dark, Locale.getDefault().getLanguage()));
        for (PlaceKind kind : PlaceKind.values()) builder.withImage(MapStyle.image(kind), kind.badge(ui.dp(20)));
        builder.withImage("shield", shield());
        map.setStyle(builder, loaded -> {
            style = loaded;
            if (place != null) showPin(place);
            if (hasLocationPermission()) startLocation();
        });
    }

    private String readStyle() {
        try (InputStream in = getAssets().open("maps/style.json")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
            return out.toString("UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException("LunaMaps' style is missing from the app", e);
        }
    }

    /** The background of road numbers. */
    private Bitmap shield() {
        int size = ui.dp(12);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFF4B6A9B);
        new Canvas(bitmap).drawRoundRect(0, 0, size, size, ui.dp(4), ui.dp(4), paint);
        return bitmap;
    }

    /** Where the map was left, else where the device last was, else the whole world. */
    private void restoreCamera() {
        String[] saved = prefs.getString(KEY_CAMERA, "").split(",");
        try {
            map.setCameraPosition(new CameraPosition.Builder()
                    .target(new LatLng(Double.parseDouble(saved[0]), Double.parseDouble(saved[1])))
                    .zoom(Double.parseDouble(saved[2])).tilt(0).build());
            return;
        } catch (IndexOutOfBoundsException | IllegalArgumentException ignored) { } // never saved
        Location last = lastLocation();
        map.setCameraPosition(new CameraPosition.Builder()
                .target(last == null ? new LatLng(20, 0) : new LatLng(last.getLatitude(), last.getLongitude()))
                .zoom(last == null ? 1 : 14).build());
    }

    /** Opens the place under the finger, or closes the open one. */
    private boolean onMapTapped(LatLng point) {
        hideKeyboard();
        PointF at = map.getProjection().toScreenLocation(point);
        float reach = ui.dp(14);
        List<Feature> hits = map.queryRenderedFeatures(new RectF(at.x - reach, at.y - reach, at.x + reach, at.y + reach),
                "poi", "poi-transit", "airport", "peak");
        for (Feature hit : hits) {
            String name = text(hit, "name:" + Locale.getDefault().getLanguage());
            if (name.isEmpty()) name = text(hit, "name");
            if (name.isEmpty() || !(hit.geometry() instanceof Point)) continue;
            Point spot = (Point) hit.geometry();
            String type = text(hit, "class");
            showPlace(new Place(name, describe(type), spot.latitude(), spot.longitude(), PlaceKind.of(type)), false);
            return true;
        }
        if (place != null && !routing) showSearch();
        return true;
    }

    private static String text(Feature feature, String property) {
        return feature.hasNonNullValueForProperty(property) ? feature.getStringProperty(property) : "";
    }

    /** "fast_food" as "Fast food". */
    private static String describe(String type) {
        if (type.isEmpty()) return "";
        return type.substring(0, 1).toUpperCase(Locale.ROOT) + type.substring(1).replace('_', ' ');
    }

    private void showPin(Place at) {
        if (style == null) return;
        GeoJsonSource source = style.getSourceAs("pin");
        if (source == null) return;
        if (at == null) {
            source.setGeoJson(NO_FEATURES);
            return;
        }
        style.addImage("pin", at.kind.pin(ui.dp(44)));
        source.setGeoJson(FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(at.lon, at.lat))));
    }

    private void showLine(String geometry) {
        GeoJsonSource source = style == null ? null : style.getSourceAs("route");
        if (source == null) return;
        source.setGeoJson(geometry == null ? NO_FEATURES
                : "{\"type\":\"Feature\",\"properties\":{},\"geometry\":" + geometry + "}");
    }

    private void moveTo(double lat, double lon, double minZoom) {
        if (map == null) return;
        map.animateCamera(CameraUpdateFactory.newCameraPosition(new CameraPosition.Builder(map.getCameraPosition())
                .target(new LatLng(lat, lon)).zoom(Math.max(minZoom, map.getCameraPosition().zoom))
                .padding(coveredBySheet()).build()), 900);
    }

    /** How much of the map the half-open sheet covers: left, top, right, bottom. */
    private double[] coveredBySheet() {
        if (isWide()) return new double[] { ui.dp(SHEET_WIDTH_DP + 16), 0, 0, 0 };
        return new double[] { 0, bars.top, 0, mapView.getHeight() * 0.42 };
    }

    // ---- Controls ----

    /** The buttons at the top right: 3D and My Location. */
    private View buildControls() {
        controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setBackground(rounded(ui.dp(10), ui.dp(10)));
        controls.setElevation(ui.dp(3));
        controls.setClipToOutline(true);

        dimensionButton = ui.label("3D", 16, ui.accent, true);
        dimensionButton.setGravity(Gravity.CENTER);
        dimensionButton.setBackground(ui.rowHighlight());
        dimensionButton.setContentDescription(getString(R.string.maps_3d));
        dimensionButton.setOnClickListener(view -> set3d(!is3d));
        controls.addView(dimensionButton, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
        View line = new View(this);
        line.setBackgroundColor(ui.separator);
        controls.addView(line, new LinearLayout.LayoutParams(ui.dp(46), 1));
        locateButton = icon(R.drawable.ic_maps_locate, ui.accent, 12);
        locateButton.setBackground(ui.rowHighlight());
        locateButton.setContentDescription(getString(R.string.maps_locate));
        locateButton.setOnClickListener(view -> withPermission(this::locate));
        controls.addView(locateButton, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));

        CoordinatorLayout.LayoutParams params = new CoordinatorLayout.LayoutParams(-2, -2);
        params.gravity = Gravity.TOP | Gravity.END;
        controls.setLayoutParams(params);
        return controls;
    }

    /** Tilts the map and raises the buildings, or lays both flat. */
    private void set3d(boolean on) {
        if (map == null || style == null) return;
        is3d = on;
        dimensionButton.setText(on ? "2D" : "3D");
        if (style.getLayer("building-3d") != null) {
            style.getLayer("building-3d").setProperties(
                    PropertyFactory.visibility(on ? Property.VISIBLE : Property.NONE));
        }
        CameraPosition now = map.getCameraPosition();
        map.animateCamera(CameraUpdateFactory.newCameraPosition(new CameraPosition.Builder(now)
                .tilt(on ? 60 : 0).zoom(on && !routing ? Math.max(now.zoom, 15.8) : now.zoom).build()), 700);
    }

    // ---- Location ----

    private boolean hasLocationPermission() {
        return checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void withPermission(Runnable action) {
        if (hasLocationPermission()) {
            action.run();
            return;
        }
        afterPermission = action;
        requestPermissions(new String[] { Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION }, REQUEST_LOCATION);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        Runnable action = afterPermission;
        afterPermission = null;
        if (requestCode != REQUEST_LOCATION || action == null) return;
        if (!hasLocationPermission()) {
            Toast.makeText(this, R.string.maps_location_denied, Toast.LENGTH_LONG).show();
            return;
        }
        startLocation();
        action.run();
    }

    /** Shows the blue dot. */
    @SuppressLint("MissingPermission") // callers check hasLocationPermission
    private void startLocation() {
        if (style == null) return;
        LocationComponent dot = map.getLocationComponent();
        if (!dot.isLocationComponentActivated()) {
            dot.activateLocationComponent(LocationComponentActivationOptions.builder(this, style).build());
        }
        dot.setLocationComponentEnabled(true);
        dot.setRenderMode(RenderMode.COMPASS);
    }

    /** Moves to where the device is and follows it. */
    private void locate() {
        startLocation();
        findLocation(at -> {
            if (at == null) {
                Toast.makeText(this, R.string.maps_no_location, Toast.LENGTH_LONG).show();
                return;
            }
            moveTo(at.getLatitude(), at.getLongitude(), 15.5);
            handler.postDelayed(() -> setTracking(true), 950); // after the move, which would end it
        });
    }

    @SuppressLint("MissingPermission")
    private void setTracking(boolean on) {
        locateButton.setImageResource(on ? R.drawable.ic_maps_locate_on : R.drawable.ic_maps_locate);
        if (map == null || !map.getLocationComponent().isLocationComponentActivated()) return;
        map.getLocationComponent().setCameraMode(on ? CameraMode.TRACKING : CameraMode.NONE);
    }

    /** The newest position any app asked for, or null. */
    @SuppressLint("MissingPermission")
    private Location lastLocation() {
        if (!hasLocationPermission()) return null;
        LocationManager manager = getSystemService(LocationManager.class);
        Location best = null;
        for (String provider : manager.getProviders(true)) {
            try {
                Location at = manager.getLastKnownLocation(provider);
                if (at != null && (best == null || at.getTime() > best.getTime())) best = at;
            } catch (SecurityException ignored) { } // GPS with only approximate location allowed
        }
        return best;
    }

    /** Answers with where the device is: a position of the last minute, else the next one; null if there is none in time. */
    @SuppressLint("MissingPermission")
    private void findLocation(MapsApi.Callback<Location> callback) {
        if (stopLocating != null) stopLocating.run();
        Location last = lastLocation();
        if (last != null && System.currentTimeMillis() - last.getTime() < 60_000) {
            callback.onResult(last);
            return;
        }
        LocationManager manager = getSystemService(LocationManager.class);
        LocationListener[] listener = new LocationListener[1];
        Runnable timeout = () -> {
            stopLocating.run();
            callback.onResult(last);
        };
        stopLocating = () -> {
            manager.removeUpdates(listener[0]);
            handler.removeCallbacks(timeout);
            stopLocating = null;
        };
        listener[0] = new LocationListener() {
            @Override public void onLocationChanged(Location at) {
                if (stopLocating == null) return;
                stopLocating.run();
                callback.onResult(at);
            }

            // Android 10 and older call these, and crash if they are missing.
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }

            @Override public void onProviderEnabled(String provider) { }

            @Override public void onProviderDisabled(String provider) { }
        };
        boolean asked = false;
        for (String provider : manager.getProviders(true)) {
            if (provider.equals(LocationManager.PASSIVE_PROVIDER)) continue;
            try {
                manager.requestLocationUpdates(provider, 0, 0, listener[0], Looper.getMainLooper());
                asked = true;
            } catch (SecurityException ignored) { } // GPS with only approximate location allowed
        }
        handler.postDelayed(timeout, asked ? LOCATION_TIMEOUT_MS : 0);
    }

    // ---- Sheet ----

    private View buildSheet() {
        sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(rounded(ui.dp(14), 0));
        sheet.setElevation(ui.dp(8));
        sheet.setClickable(true); // touches don't reach the map below

        View grabber = new View(this);
        GradientDrawable bar = new GradientDrawable();
        bar.setColor(ui.separator);
        bar.setCornerRadius(ui.dp(3));
        grabber.setBackground(bar);
        LinearLayout.LayoutParams grabberParams = new LinearLayout.LayoutParams(ui.dp(36), ui.dp(5));
        grabberParams.gravity = Gravity.CENTER_HORIZONTAL;
        grabberParams.topMargin = ui.dp(6);
        grabberParams.bottomMargin = ui.dp(8);
        sheet.addView(grabber, grabberParams);
        sheet.addView(searchRow = buildSearchRow());

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll = new NestedScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToPadding(false);
        scroll.addView(content);
        sheet.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        behavior = new BottomSheetBehavior<>();
        behavior.setFitToContents(false);
        behavior.setHalfExpandedRatio(0.45f);
        behavior.setMaxWidth(-1);
        behavior.setGestureInsetBottomIgnored(true);
        behavior.addBottomSheetCallback(new BottomSheetBehavior.BottomSheetCallback() {
            @Override public void onStateChanged(View view, int state) { }

            @Override public void onSlide(View view, float offset) {
                fadeList();
            }
        });
        CoordinatorLayout.LayoutParams params = new CoordinatorLayout.LayoutParams(-1, -1);
        params.setBehavior(behavior);
        sheet.setLayoutParams(params);
        return sheet;
    }

    private View buildSearchRow() {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(10));
        LinearLayout pill = new LinearLayout(this);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(dark ? 0xFF2C2C2E : 0xFFE3E3E9);
        shape.setCornerRadius(ui.dp(11));
        pill.setBackground(shape);
        pill.addView(icon(R.drawable.ic_maps_search, ui.secondary, 10), new LinearLayout.LayoutParams(ui.dp(40), ui.dp(40)));
        search = new EditText(this);
        search.setBackground(null);
        search.setPadding(0, 0, ui.dp(12), 0);
        search.setHint(R.string.maps_search);
        search.setTextSize(17);
        search.setTextColor(ui.text);
        search.setHintTextColor(ui.secondary);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        search.setOnFocusChangeListener((view, focused) -> {
            cancelSearch.setVisibility(focused || search.length() > 0 ? View.VISIBLE : View.GONE);
            if (focused) behavior.setState(BottomSheetBehavior.STATE_EXPANDED);
        });
        search.setOnEditorActionListener((view, action, event) -> {
            handler.removeCallbacks(searchNow);
            runSearch();
            hideKeyboard();
            return true;
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }

            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }

            @Override public void afterTextChanged(Editable text) {
                handler.removeCallbacks(searchNow);
                handler.postDelayed(searchNow, SEARCH_DELAY_MS);
            }
        });
        pill.addView(search, new LinearLayout.LayoutParams(0, ui.dp(40), 1));
        row.addView(pill, new LinearLayout.LayoutParams(0, -2, 1));
        cancelSearch = ui.label(getString(R.string.settings_cancel), 17, ui.accent, false);
        cancelSearch.setPadding(ui.dp(12), ui.dp(10), 0, ui.dp(10));
        cancelSearch.setVisibility(View.GONE);
        cancelSearch.setOnClickListener(view -> showSearch());
        row.addView(cancelSearch);
        return row;
    }

    /** Fits the sheet, the buttons and the map's own marks to the window, its bars and the keyboard. */
    private void layoutForWindow() {
        boolean wide = isWide();
        CoordinatorLayout.LayoutParams sheetParams = (CoordinatorLayout.LayoutParams) sheet.getLayoutParams();
        sheetParams.width = wide ? ui.dp(SHEET_WIDTH_DP) : ViewGroup.LayoutParams.MATCH_PARENT;
        sheetParams.gravity = Gravity.LEFT;
        sheetParams.leftMargin = wide ? bars.left + ui.dp(16) : 0;
        sheet.setLayoutParams(sheetParams);
        int top = bars.top + ui.dp(10);
        behavior.setExpandedOffset(top);
        scroll.setPadding(0, 0, 0, top + Math.max(bars.bottom, keyboard) + ui.dp(20));
        applyPeek();

        CoordinatorLayout.LayoutParams controlParams = (CoordinatorLayout.LayoutParams) controls.getLayoutParams();
        controlParams.topMargin = bars.top + ui.dp(12);
        controlParams.rightMargin = bars.right + ui.dp(12);
        controls.setLayoutParams(controlParams);
        if (map == null) return;
        map.getUiSettings().setCompassMargins(0, bars.top + ui.dp(118), bars.right + ui.dp(14), 0);
        map.getUiSettings().setAttributionGravity(Gravity.BOTTOM | (wide ? Gravity.END : Gravity.START));
        int above = wide ? bars.bottom + ui.dp(10) : peek() + ui.dp(6);
        map.getUiSettings().setAttributionMargins(ui.dp(10), 0, bars.right + ui.dp(10), above);
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        layoutForWindow();
    }

    private boolean isWide() {
        return getResources().getConfiguration().screenWidthDp >= WIDE_DP;
    }

    /** The height of the sheet when pushed down: the search field, or a place's title and buttons. */
    private int peek() {
        return ui.dp(place == null ? 72 : 150) + bars.bottom;
    }

    private void applyPeek() {
        behavior.setPeekHeight(peek());
        sheet.post(this::fadeList);
    }

    /** Hides the lists under the search field while the sheet is down, where only a sliver of them would show. */
    private void fadeList() {
        float raised = mapView.getHeight() - sheet.getTop() - peek();
        scroll.setAlpha(place != null ? 1 : Math.max(0, Math.min(1, raised / ui.dp(60))));
    }

    /** Empties the sheet for something new. */
    private int startContent() {
        handler.removeCallbacks(searchNow);
        if (stopLocating != null) stopLocating.run();
        content.removeAllViews();
        scroll.scrollTo(0, 0);
        searchRow.setVisibility(place == null ? View.VISIBLE : View.GONE);
        layoutForWindow();
        return ++generation;
    }

    /** The start: favorites and recent places under an empty search field. */
    private void showSearch() {
        place = null;
        routing = false;
        showPin(null);
        showLine(null);
        hideKeyboard();
        search.setText("");
        cancelSearch.setVisibility(View.GONE);
        showSaved();
        behavior.setState(isWide() ? BottomSheetBehavior.STATE_HALF_EXPANDED : BottomSheetBehavior.STATE_COLLAPSED);
    }

    private void showSaved() {
        startContent();
        addPlaces(R.string.maps_favorites, read(KEY_FAVORITES));
        List<Place> recents = read(KEY_RECENTS);
        LinearLayout group = addPlaces(R.string.maps_recents, recents);
        if (group != null) {
            ui.addRow(group, ui.actionRow(getString(R.string.maps_clear_recents), false, () -> {
                write(KEY_RECENTS, new ArrayList<>());
                showSaved();
            }), SettingsUi.inset(false));
        }
        content.addView(ui.footer(getString(R.string.maps_sources)));
    }

    /** Adds a titled group of tappable places; null if there are none. */
    private LinearLayout addPlaces(int titleRes, List<Place> places) {
        if (places.isEmpty()) return null;
        content.addView(ui.header(getString(titleRes)));
        LinearLayout group = ui.group();
        for (Place each : places) {
            ui.addRow(group, twoLines(badge(each.kind), each.name, each.detail, () -> {
                hideKeyboard();
                showPlace(each, true);
            }), 64);
        }
        content.addView(group, ui.groupParams());
        return group;
    }

    private void runSearch() {
        String query = search.getText().toString().trim();
        if (place != null) return;
        if (query.isEmpty()) {
            showSaved();
            return;
        }
        int request = ++generation;
        LatLng near = map == null ? new LatLng(0, 0) : map.getCameraPosition().target;
        api.search(query, near.getLatitude(), near.getLongitude(), places -> {
            if (request != generation) return;
            startContent();
            if (places == null || places.isEmpty()) {
                addMessage(places == null ? R.string.maps_offline : R.string.maps_nothing_found);
            } else {
                addPlaces(R.string.maps_results, places);
            }
        });
    }

    /** A place's card. {@code remember} keeps it under Recents: things searched for, not everything tapped on the map. */
    private void showPlace(Place shown, boolean remember) {
        place = shown;
        routing = false;
        int request = startContent();
        showLine(null);
        showPin(shown);
        setTracking(false);
        moveTo(shown.lat, shown.lon, 15);
        if (remember) remember(shown);

        TextView detail = addTitle(shown.name, shown.detail);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), 0);
        buttons.addView(button(R.drawable.ic_maps_directions, R.string.maps_directions, true, this::showRoute), weighted(0));
        boolean favorite = indexOf(read(KEY_FAVORITES), shown) >= 0;
        buttons.addView(button(favorite ? R.drawable.ic_maps_star_on : R.drawable.ic_maps_star,
                favorite ? R.string.maps_saved : R.string.maps_save, false, () -> {
                    toggleFavorite(place);
                    showPlace(place, false);
                }), weighted(8));
        buttons.addView(button(R.drawable.ic_maps_share, R.string.maps_share, false, this::share), weighted(8));
        content.addView(buttons);

        content.addView(ui.header(getString(R.string.maps_details)));
        LinearLayout about = ui.group();
        View address = twoLines(null, getString(R.string.maps_address), shown.detail.isEmpty() ? "…" : shown.detail, null);
        ui.addRow(about, address, SettingsUi.inset(false));
        ui.addRow(about, twoLines(null, getString(R.string.maps_coordinates), shown.coordinates(), null), SettingsUi.inset(false));
        content.addView(about, ui.groupParams());
        behavior.setState(BottomSheetBehavior.STATE_HALF_EXPANDED);

        if (remember) return; // it came from the search, with its address
        api.reverse(shown.lat, shown.lon, found -> {
            if (request != generation) return;
            String text = found == null || found.isEmpty() ? "" : found.get(0).name.equals(shown.name) || found.get(0).detail.isEmpty()
                    ? found.get(0).detail : shown.kind == PlaceKind.OTHER && shown.detail.isEmpty()
                    ? getString(R.string.maps_near, found.get(0).name) + ", " + found.get(0).detail : found.get(0).detail;
            TextView line = address.findViewWithTag("detail");
            line.setText(text.isEmpty() ? shown.coordinates() : text);
            if (text.isEmpty()) return;
            place = shown.withDetail(text); // what Save, Share and Directions use
            if (shown.detail.isEmpty()) {
                detail.setText(text);
                detail.setVisibility(View.VISIBLE);
            }
        });
    }

    private void showRoute() {
        withPermission(() -> {
            if (place == null) return;
            routing = true;
            int request = startContent();
            showLine(null);
            addTitle(getString(R.string.maps_directions), getString(R.string.maps_to, place.name));
            LinearLayout modes = new LinearLayout(this);
            modes.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), ui.dp(4));
            int[] icons = { R.drawable.ic_maps_drive, R.drawable.ic_maps_walk, R.drawable.ic_maps_cycle };
            int[] names = { R.string.maps_drive, R.string.maps_walk, R.string.maps_cycle };
            for (MapsApi.Mode each : MapsApi.Mode.values()) {
                int index = each.ordinal();
                modes.addView(button(icons[index], names[index], each == mode, () -> {
                    mode = each;
                    showRoute();
                }), weighted(index == 0 ? 0 : 8));
            }
            content.addView(modes);
            TextView wait = addMessage(R.string.maps_finding_route);
            behavior.setState(BottomSheetBehavior.STATE_HALF_EXPANDED);
            startLocation();
            findLocation(from -> {
                if (request != generation) return;
                if (from == null) {
                    wait.setText(R.string.maps_no_location);
                    return;
                }
                api.route(mode, from.getLatitude(), from.getLongitude(), place, route -> {
                    if (request != generation) return;
                    if (route == null) {
                        wait.setText(R.string.maps_no_route);
                    } else {
                        content.removeView(wait);
                        showRoute(route);
                    }
                });
            });
        });
    }

    private void showRoute(Route route) {
        showLine(route.geometry);
        double[] covered = coveredBySheet();
        int edge = ui.dp(50);
        try {
            map.animateCamera(CameraUpdateFactory.newLatLngBounds(
                    LatLngBounds.from(route.bounds[2], route.bounds[3], route.bounds[0], route.bounds[1]),
                    (int) covered[0] + edge, (int) covered[1] + edge, (int) covered[2] + edge, (int) covered[3] + edge), 900);
        } catch (RuntimeException ignored) { } // already there: no box to fit

        LinearLayout summary = ui.group();
        summary.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        summary.addView(ui.label(MapsApi.duration(route.seconds), 28, ui.text, true));
        String arrival = DateFormat.getTimeFormat(this)
                .format(new Date(System.currentTimeMillis() + Math.round(route.seconds * 1000)));
        TextView about = ui.label(getString(R.string.maps_route_about, MapsApi.distance(route.meters), arrival), 15, ui.secondary, false);
        about.setPadding(0, ui.dp(6), 0, 0);
        summary.addView(about);
        LinearLayout.LayoutParams params = ui.groupParams();
        params.topMargin = ui.dp(12);
        content.addView(summary, params);

        content.addView(ui.header(getString(R.string.maps_steps)));
        LinearLayout steps = ui.group();
        for (int i = 0; i < route.steps.size(); i++) {
            Route.Step step = route.steps.get(i);
            String text = getString(step.textRes);
            boolean last = i == route.steps.size() - 1;
            if (last) text += " · " + place.name;
            else if (!step.road.isEmpty()) text = getString(i == 0 ? R.string.maps_step_on : R.string.maps_step_onto, text, step.road);
            ui.addRow(steps, twoLines(null, text, last ? "" : MapsApi.distance(step.meters), null), SettingsUi.inset(false));
        }
        content.addView(steps, ui.groupParams());
        content.addView(ui.footer(getString(R.string.maps_route_footer)));
    }

    // ---- Sheet parts ----

    /** The large title with a close button; returns the line under it. */
    private TextView addTitle(String title, String detail) {
        LinearLayout row = new LinearLayout(this);
        row.setPadding(ui.dp(16), ui.dp(4), ui.dp(12), 0);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        TextView name = ui.label(title, 24, ui.text, true);
        name.setMaxLines(2);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);
        TextView line = ui.label(detail, 15, ui.secondary, false);
        line.setPadding(0, ui.dp(5), 0, 0);
        line.setMaxLines(2);
        line.setEllipsize(TextUtils.TruncateAt.END);
        line.setVisibility(detail.isEmpty() ? View.GONE : View.VISIBLE);
        texts.addView(line);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView close = icon(R.drawable.ic_maps_close, ui.secondary, 7);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        circle.setColor(dark ? 0xFF2C2C2E : 0xFFE3E3E9);
        close.setBackground(circle);
        close.setContentDescription(getString(R.string.maps_close));
        close.setOnClickListener(view -> handleBack());
        row.addView(close, new LinearLayout.LayoutParams(ui.dp(30), ui.dp(30)));
        content.addView(row);
        return line;
    }

    private TextView addMessage(int textRes) {
        TextView message = ui.label(getString(textRes), 17, ui.secondary, false);
        message.setGravity(Gravity.CENTER);
        message.setPadding(ui.dp(24), ui.dp(36), ui.dp(24), ui.dp(36));
        content.addView(message);
        return message;
    }

    /** A row with a title and a grey line below it, and an optional picture. */
    private View twoLines(View picture, CharSequence title, CharSequence detail, Runnable onClick) {
        LinearLayout row = ui.baseRow(onClick);
        row.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), ui.dp(10));
        if (picture != null) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(ui.dp(34), ui.dp(34));
            params.setMarginEnd(ui.dp(14));
            row.addView(picture, params);
        }
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(ui.label(title, 17, ui.text, false));
        TextView line = ui.label(detail, 14, ui.secondary, false);
        line.setTag("detail");
        line.setPadding(0, ui.dp(4), 0, 0);
        line.setVisibility(TextUtils.isEmpty(detail) ? View.GONE : View.VISIBLE);
        texts.addView(line);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        return row;
    }

    private View badge(PlaceKind kind) {
        ImageView view = new ImageView(this);
        view.setImageBitmap(kind.badge(ui.dp(34)));
        return view;
    }

    /** A rounded button with its icon above its name: blue if it is the main or chosen one. */
    private View button(int iconRes, int textRes, boolean strong, Runnable onClick) {
        LinearLayout button = new LinearLayout(this);
        button.setOrientation(LinearLayout.VERTICAL);
        button.setGravity(Gravity.CENTER);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(strong ? ui.accent : dark ? 0xFF2C2C2E : Color.WHITE);
        shape.setCornerRadius(ui.dp(10));
        button.setBackground(shape);
        int color = strong ? Color.WHITE : ui.accent;
        button.addView(icon(iconRes, color, 0), new LinearLayout.LayoutParams(ui.dp(22), ui.dp(22)));
        TextView label = ui.label(getString(textRes), 13, color, true);
        label.setPadding(0, ui.dp(4), 0, 0);
        label.setMaxLines(1);
        button.addView(label, new LinearLayout.LayoutParams(-2, -2));
        button.setOnClickListener(view -> onClick.run());
        return button;
    }

    private LinearLayout.LayoutParams weighted(float marginDp) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, ui.dp(58), 1);
        params.setMarginStart(ui.dp(marginDp));
        return params;
    }

    private ImageView icon(int iconRes, int color, float paddingDp) {
        ImageView view = new ImageView(this);
        view.setImageResource(iconRes);
        view.setImageTintList(ColorStateList.valueOf(color));
        int padding = ui.dp(paddingDp);
        view.setPadding(padding, padding, padding, padding);
        return view;
    }

    /** The sheet's colour with these corner radii at the top and the bottom. */
    private GradientDrawable rounded(float top, float bottom) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(ui.background);
        shape.setCornerRadii(new float[] { top, top, top, top, bottom, bottom, bottom, bottom });
        return shape;
    }

    // ---- Favorites and recents ----

    private void remember(Place visited) {
        List<Place> recents = read(KEY_RECENTS);
        recents.removeIf(visited::isSame);
        recents.add(0, visited);
        write(KEY_RECENTS, recents.subList(0, Math.min(recents.size(), MAX_RECENTS)));
    }

    private void toggleFavorite(Place which) {
        List<Place> favorites = read(KEY_FAVORITES);
        int index = indexOf(favorites, which);
        if (index >= 0) favorites.remove(index); else favorites.add(0, which);
        write(KEY_FAVORITES, favorites);
    }

    private static int indexOf(List<Place> places, Place wanted) {
        for (int i = 0; i < places.size(); i++) {
            if (places.get(i).isSame(wanted)) return i;
        }
        return -1;
    }

    private List<Place> read(String key) {
        List<Place> places = new ArrayList<>();
        try {
            JSONArray saved = new JSONArray(prefs.getString(key, "[]"));
            for (int i = 0; i < saved.length(); i++) places.add(Place.fromJson(saved.getJSONObject(i)));
        } catch (JSONException ignored) { } // keep what could be read
        return places;
    }

    private void write(String key, List<Place> places) {
        JSONArray saved = new JSONArray();
        try {
            for (Place each : places) saved.put(each.toJson());
        } catch (JSONException e) {
            return;
        }
        prefs.edit().putString(key, saved.toString()).apply();
    }

    private void share() {
        String link = String.format(Locale.ROOT, "https://www.openstreetmap.org/?mlat=%.5f&mlon=%.5f#map=17/%.5f/%.5f",
                place.lat, place.lon, place.lat, place.lon);
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, place.name + "\n" + link), null));
    }

    // ---- Leaving ----

    /** From a route to its place, from there to the search, and out. */
    private void handleBack() {
        if (routing) showPlace(place, false);
        else if (place != null || search.length() > 0 || search.hasFocus()) showSearch();
        else finish();
    }

    @SuppressLint("GestureBackNavigation") // Android 13+ uses the OnBackInvokedCallback
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        handleBack();
    }

    private void hideKeyboard() {
        search.clearFocus();
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    @Override protected void onStart() {
        super.onStart();
        mapView.onStart();
        if (dark != LunaTheme.isDark(this)) recreate(); // changed in Luna Settings meanwhile
    }

    @Override protected void onResume() {
        super.onResume();
        mapView.onResume();
    }

    @Override protected void onPause() {
        mapView.onPause();
        super.onPause();
    }

    @Override protected void onStop() {
        if (stopLocating != null) stopLocating.run();
        if (map != null && map.getCameraPosition().target != null) {
            CameraPosition at = map.getCameraPosition();
            prefs.edit().putString(KEY_CAMERA, String.format(Locale.ROOT, "%.5f,%.5f,%.2f",
                    at.target.getLatitude(), at.target.getLongitude(), at.zoom)).apply();
        }
        mapView.onStop();
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        mapView.onSaveInstanceState(state);
    }

    @Override public void onLowMemory() {
        super.onLowMemory();
        mapView.onLowMemory();
    }

    @Override protected void onDestroy() {
        api.close();
        handler.removeCallbacksAndMessages(null);
        mapView.onDestroy();
        super.onDestroy();
    }
}
