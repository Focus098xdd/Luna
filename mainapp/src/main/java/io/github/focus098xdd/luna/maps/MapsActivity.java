package io.github.focus098xdd.luna.maps;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.PointF;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.Drawable;
import android.location.Location;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.text.format.Formatter;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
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
import io.github.focus098xdd.luna.ui.IosDialog;
import io.github.focus098xdd.luna.ui.LunaTheme;

import org.maplibre.android.MapLibre;
import org.maplibre.android.camera.CameraPosition;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLng;
import org.maplibre.android.location.modes.CameraMode;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.MapView;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.Property;
import org.maplibre.android.style.layers.PropertyFactory;
import org.maplibre.geojson.Feature;
import org.maplibre.geojson.Point;

import java.io.File;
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
public final class MapsActivity extends Activity implements Navigator.Listener {
    private static final int REQUEST_LOCATION = 1;
    private static final int REQUEST_EXACT_LOCATION = 2;
    private static final int REQUEST_NOTIFICATIONS = 3;
    private static final long SEARCH_DELAY_MS = 350;
    private static final float WIDE_DP = 600f;
    private static final float SHEET_WIDTH_DP = 380f;
    private static final String KEY_CAMERA = "camera";
    private static final String KEY_DRIVE_VIEW = "drive_view";

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final MapsApi api = new MapsApi();
    private SettingsUi ui;
    private SharedPreferences prefs;
    private SavedPlaces saved;
    private Locator locator;
    private Navigator navigator;
    private boolean dark;

    private MapView mapView;
    /** Null until the map is ready. */
    private MapLibreMap map;
    /** Null until its style is loaded. */
    private Style style;
    private boolean is3d;

    private LinearLayout controls;
    /** The switch between the flat map and 3D: on a trip by car that is Drive View, else the tilted map. */
    private TextView flatButton;
    private TextView deepButton;
    private ImageView locateButton;
    /** The road in 3D over the map, or null while the map shows. */
    private DriveView driveView;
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
    /** Whether the screen shows the trip under way. */
    private boolean guiding;
    /** The route drawn for it: a new one replaces it on the way. */
    private Route guidedRoute;
    /** The next turn, over the map. */
    private LinearLayout banner;
    private ImageView bannerIcon;
    private TextView bannerDistance;
    private TextView bannerText;
    private TextView[] tripValues;
    /** Counts what is shown, so a late answer never replaces something newer. */
    private int generation;
    /** What waits for the location permission. */
    private Runnable afterPermission;
    private final Runnable searchNow = this::runSearch;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(LunaTheme.override(base));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ui = new SettingsUi(this);
        prefs = SavedPlaces.prefs(this);
        saved = new SavedPlaces(this);
        locator = new Locator(this);
        navigator = Navigator.get(this);
        dark = LunaTheme.isDark(this);
        MapLibre.getInstance(this);

        CoordinatorLayout root = new CoordinatorLayout(this);
        root.setBackgroundColor(dark ? 0xFF26282C : 0xFFF7F4EC);
        mapView = new MapView(this);
        mapView.onCreate(state);
        root.addView(mapView, new CoordinatorLayout.LayoutParams(-1, -1));
        root.addView(buildControls());
        root.addView(buildBanner());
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
        if (state == null) open(getIntent());
        mapView.getMapAsync(this::onMapReady);
    }

    // ---- Map ----

    private void onMapReady(MapLibreMap ready) {
        map = ready;
        map.getUiSettings().setLogoEnabled(false);
        map.getUiSettings().setAttributionTintColor(ui.secondary);
        restoreCamera();
        layoutForWindow();
        if (place != null) moveTo(place.lat, place.lon, 15); // opened with a link
        map.addOnMapClickListener(this::onMapTapped);
        map.addOnMapLongClickListener(point -> {
            if (!guiding) showPlace(new Place(getString(R.string.maps_dropped_pin), "", point.getLatitude(), point.getLongitude(),
                    PlaceKind.OTHER), false);
            return true;
        });
        map.addOnCameraMoveStartedListener(reason -> {
            if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) setTracking(false);
        });

        map.addOnCameraIdleListener(() -> {
            LatLng middle = map.getCameraPosition().target;
            if (middle != null && map.getCameraPosition().zoom > 5) navigator.needIncidents(middle.getLatitude(), middle.getLongitude());
        });

        map.setStyle(MapTools.style(this, dark), loaded -> {
            style = loaded;
            onIncidents();
            if (place != null) showPin(place);
            if (Locator.isAllowed(this)) startLocation();
            if (guiding) showTripOnMap();
        });
    }

    /** Where the map was left, else where the device last was, else the whole world. */
    private void restoreCamera() {
        String[] parts = prefs.getString(KEY_CAMERA, "").split(",");
        try {
            map.setCameraPosition(new CameraPosition.Builder()
                    .target(new LatLng(Double.parseDouble(parts[0]), Double.parseDouble(parts[1])))
                    .zoom(Double.parseDouble(parts[2])).tilt(0).build());
            return;
        } catch (IndexOutOfBoundsException | IllegalArgumentException ignored) { } // never saved
        Location last = locator.last();
        map.setCameraPosition(new CameraPosition.Builder()
                .target(last == null ? new LatLng(20, 0) : new LatLng(last.getLatitude(), last.getLongitude()))
                .zoom(last == null ? 1 : 14).build());
    }

    /** Opens the place under the finger, or closes the open one. */
    private boolean onMapTapped(LatLng point) {
        if (guiding) return true;
        hideKeyboard();
        PointF at = map.getProjection().toScreenLocation(point);
        float reach = ui.dp(14);
        for (Feature hit : map.queryRenderedFeatures(new RectF(at.x - reach, at.y - reach, at.x + reach, at.y + reach), MapTools.INCIDENTS)) {
            int index = hit.getNumberProperty("index").intValue();
            if (index >= navigator.incidents.size()) continue;
            showPlace(navigator.incidents.get(index), false);
            return true;
        }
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
        MapTools.showPin(this, style, at);
    }

    private void showLine(Route route) {
        MapTools.showRoute(this, style, route, dark);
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

        flatButton = dimension("2D", false);
        deepButton = dimension("3D", true);
        controls.addView(flatButton, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
        controls.addView(deepButton, new LinearLayout.LayoutParams(ui.dp(46), ui.dp(46)));
        showDimension();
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

    private TextView dimension(String text, boolean deep) {
        TextView button = ui.label(text, 16, ui.accent, true);
        button.setGravity(Gravity.CENTER);
        button.setOnClickListener(view -> {
            if (isCarTrip()) {
                prefs.edit().putBoolean(KEY_DRIVE_VIEW, deep).apply();
                updateDriveView();
            } else {
                set3d(deep);
            }
        });
        return button;
    }

    /** Marks the side of the switch that is on. */
    private void showDimension() {
        boolean deep = isCarTrip() ? driveView != null : is3d;
        for (TextView button : new TextView[] { flatButton, deepButton }) {
            boolean on = (button == deepButton) == deep;
            button.setBackgroundColor(on ? ui.accent : Color.TRANSPARENT);
            button.setTextColor(on ? Color.WHITE : ui.accent);
            button.setSelected(on);
            button.setContentDescription(getString(button == flatButton ? R.string.maps_2d
                    : isCarTrip() ? R.string.maps_drive_view : R.string.maps_3d));
        }
    }

    private boolean isCarTrip() {
        return guiding && navigator.isActive() && mode == MapsApi.Mode.DRIVE;
    }

    /** Tilts the map and raises the buildings, or lays both flat. */
    private void set3d(boolean on) {
        if (map == null || style == null) return;
        is3d = on;
        showDimension();
        if (style.getLayer("building-3d") != null) {
            style.getLayer("building-3d").setProperties(
                    PropertyFactory.visibility(on ? Property.VISIBLE : Property.NONE));
        }
        CameraPosition now = map.getCameraPosition();
        map.animateCamera(CameraUpdateFactory.newCameraPosition(new CameraPosition.Builder(now)
                .tilt(on ? 60 : 0).zoom(on && !routing ? Math.max(now.zoom, 15.8) : now.zoom).build()), 700);
    }

    // ---- Location ----

    private void withPermission(Runnable action) {
        if (Locator.isAllowed(this)) {
            action.run();
            return;
        }
        afterPermission = action;
        requestPermissions(new String[] { Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION }, REQUEST_LOCATION);
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode == REQUEST_NOTIFICATIONS) return;
        Runnable action = afterPermission;
        afterPermission = null;
        if (action == null) return;
        boolean exact = requestCode == REQUEST_EXACT_LOCATION;
        if (exact ? !Locator.isExactAllowed(this) : !Locator.isAllowed(this)) {
            Toast.makeText(this, exact ? R.string.maps_nav_exact : R.string.maps_location_denied, Toast.LENGTH_LONG).show();
            return;
        }
        startLocation();
        action.run();
    }

    /** Shows the blue dot. */
    private void startLocation() {
        if (style != null) MapTools.showDot(this, map, style);
    }

    /** Moves to where the device is and follows it. */
    private void locate() {
        if (guiding) {
            setTracking(true);
            return;
        }
        startLocation();
        locator.find(at -> {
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
        if (on && guiding) MapTools.follow(map, coveredOnTrip());
        else map.getLocationComponent().setCameraMode(on ? CameraMode.TRACKING : CameraMode.NONE);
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
        controlParams.topMargin = bars.top + ui.dp(12) + (guiding && !wide ? banner.getHeight() + ui.dp(12) : 0);
        controlParams.rightMargin = bars.right + ui.dp(12);
        controls.setLayoutParams(controlParams);

        CoordinatorLayout.LayoutParams bannerParams = new CoordinatorLayout.LayoutParams(
                wide ? ui.dp(SHEET_WIDTH_DP) : ViewGroup.LayoutParams.MATCH_PARENT, -2);
        bannerParams.gravity = Gravity.TOP | Gravity.LEFT;
        bannerParams.topMargin = top;
        bannerParams.leftMargin = bars.left + ui.dp(wide ? 16 : 10);
        bannerParams.rightMargin = wide ? 0 : bars.right + ui.dp(10);
        banner.setLayoutParams(bannerParams);
        if (driveView != null) {
            driveView.setCovered(wide ? ui.dp(SHEET_WIDTH_DP + 16) + bars.left : bars.left,
                    wide ? top : top + banner.getHeight() + ui.dp(10), bars.right, wide ? bars.bottom : peek(), ui.dp(62));
        }
        if (map == null) return;
        map.getUiSettings().setCompassMargins(0, bars.top + ui.dp(164) + (guiding && !wide ? banner.getHeight() + ui.dp(12) : 0), bars.right + ui.dp(14), 0);
        map.getUiSettings().setAttributionGravity(Gravity.BOTTOM | (wide ? Gravity.END : Gravity.START));
        int above = wide ? bars.bottom + ui.dp(10) : peek() + ui.dp(6);
        map.getUiSettings().setAttributionMargins(ui.dp(10), 0, bars.right + ui.dp(10), above);
    }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        layoutForWindow();
        if (guiding) mapView.postDelayed(() -> setTracking(guiding), 300); // once the map has its new size
    }

    private boolean isWide() {
        return getResources().getConfiguration().screenWidthDp >= WIDE_DP;
    }

    /** The height of the sheet when pushed down: the search field, or a place's title and buttons. */
    private int peek() {
        return ui.dp(place == null ? 72 : guiding ? 134 : 150) + bars.bottom;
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
        locator.stop();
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
        addPlaces(R.string.maps_favorites, saved.read(SavedPlaces.FAVORITES));
        List<Place> recents = saved.read(SavedPlaces.RECENTS);
        LinearLayout group = addPlaces(R.string.maps_recents, recents);
        if (group != null) {
            ui.addRow(group, ui.actionRow(getString(R.string.maps_clear_recents), false, () -> {
                saved.write(SavedPlaces.RECENTS, new ArrayList<>());
                showSaved();
            }), SettingsUi.inset(false));
        }
        content.addView(ui.header(getString(R.string.maps_route_line)));
        LinearLayout colors = ui.group();
        addRouteColors(colors);
        content.addView(colors, ui.groupParams());
        content.addView(ui.header(getString(R.string.maps_region_file)));
        LinearLayout offline = ui.group();
        addOffline(offline);
        content.addView(offline, ui.groupParams());
        content.addView(ui.footer(getString(R.string.maps_region_footer)));
        content.addView(ui.footer(getString(R.string.maps_sources)));
    }

    /** The region's file for the 3D road: to download, on its way, or there. */
    private void addOffline(LinearLayout group) {
        OsmData osm = navigator.osm;
        int percent = osm.progress();
        File file = osm.file();
        group.removeAllViews();
        if (percent >= 0) {
            ui.addRow(group, ui.row(0, 0, osm.name(), getString(R.string.maps_region_loading, percent), () -> new IosDialog(this)
                    .title(osm.name())
                    .button(R.string.maps_region_stop, IosDialog.Style.DESTRUCTIVE, () -> {
                        osm.delete();
                        addOffline(group);
                    }).cancel().show()), SettingsUi.inset(false));
            group.postDelayed(() -> {
                if (group.isAttachedToWindow()) addOffline(group);
            }, 1000);
        } else if (file != null) {
            ui.addRow(group, ui.row(0, 0, osm.name(), Formatter.formatFileSize(this, file.length()), () -> new IosDialog(this)
                    .title(osm.name())
                    .message(getString(R.string.maps_region_from, DateFormat.getDateFormat(this).format(new Date(file.lastModified()))))
                    .button(R.string.maps_region_again, IosDialog.Style.PLAIN, () -> findRegion(group))
                    .button(R.string.maps_region_delete, IosDialog.Style.DESTRUCTIVE, () -> {
                        osm.delete();
                        addOffline(group);
                    }).cancel().show()), SettingsUi.inset(false));
        } else {
            ui.addRow(group, ui.actionRow(getString(R.string.maps_region_download), false, () -> findRegion(group)), SettingsUi.inset(false));
        }
    }

    /** Asks before downloading: these files are large. */
    private void findRegion(LinearLayout group) {
        Location here = locator.last();
        if (here == null) {
            new IosDialog(this).message(R.string.maps_region_nowhere).button(android.R.string.ok, IosDialog.Style.PLAIN, null).show();
            return;
        }
        group.removeAllViews();
        ui.addRow(group, ui.row(0, 0, getString(R.string.maps_region_looking), null, null), SettingsUi.inset(false));
        navigator.osm.findRegion(here.getLatitude(), here.getLongitude(), region -> {
            if (isDestroyed()) return;
            addOffline(group);
            if (region == null) {
                new IosDialog(this).message(R.string.maps_region_failed).button(android.R.string.ok, IosDialog.Style.PLAIN, null).show();
                return;
            }
            new IosDialog(this).title(region.name)
                    .message(getString(R.string.maps_region_ask, Formatter.formatFileSize(this, region.bytes)))
                    .button(R.string.maps_region_start, IosDialog.Style.STRONG, () -> {
                        navigator.osm.download(region);
                        addOffline(group);
                    }).cancel().show();
        });
    }

    /** The colours to choose the route's line from, the chosen one with a ring. */
    private void addRouteColors(LinearLayout group) {
        group.removeAllViews();
        LinearLayout row = new LinearLayout(this);
        row.setPadding(ui.dp(8), ui.dp(6), ui.dp(8), ui.dp(6));
        String[] names = getResources().getStringArray(R.array.maps_route_colors);
        int chosen = SavedPlaces.routeColor(this);
        for (int i = 0; i < names.length; i++) {
            int color = MapStyle.ROUTE_COLORS[i];
            GradientDrawable dot = new GradientDrawable();
            dot.setShape(GradientDrawable.OVAL);
            dot.setColor(color);
            dot.setSize(ui.dp(26), ui.dp(26));
            dot.setStroke(ui.dp(1), 0x40808080);
            GradientDrawable ring = new GradientDrawable();
            ring.setShape(GradientDrawable.OVAL);
            ring.setSize(ui.dp(36), ui.dp(36));
            if (color == chosen) ring.setStroke(ui.dp(2.5f), ui.accent);
            LayerDrawable picture = new LayerDrawable(new Drawable[] { ring, dot });
            picture.setLayerInset(1, ui.dp(5), ui.dp(5), ui.dp(5), ui.dp(5));
            ImageView button = new ImageView(this);
            button.setScaleType(ImageView.ScaleType.CENTER);
            button.setImageDrawable(picture);
            button.setContentDescription(names[i]);
            button.setSelected(color == chosen);
            button.setOnClickListener(v -> {
                prefs.edit().putInt(SavedPlaces.ROUTE_COLOR, color).apply();
                addRouteColors(group);
            });
            row.addView(button, new LinearLayout.LayoutParams(0, ui.dp(48), 1));
        }
        group.addView(row);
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
        // Around the device, not the map's centre: that stays wherever a place was last looked at.
        Location here = locator.last();
        LatLng centre = here == null && map != null ? map.getCameraPosition().target : null;
        double lat = here != null ? here.getLatitude() : centre != null ? centre.getLatitude() : Double.NaN;
        double lon = here != null ? here.getLongitude() : centre != null ? centre.getLongitude() : Double.NaN;
        api.search(query, lat, lon, places -> {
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
        if (remember) saved.remember(shown);

        TextView detail = addTitle(shown.name, shown.detail);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(ui.dp(16), ui.dp(12), ui.dp(16), 0);
        buttons.addView(button(R.drawable.ic_maps_directions, R.string.maps_directions, true, this::showRoute), weighted(0));
        boolean favorite = saved.isFavorite(shown);
        buttons.addView(button(favorite ? R.drawable.ic_maps_star_on : R.drawable.ic_maps_star,
                favorite ? R.string.maps_saved : R.string.maps_save, false, () -> {
                    saved.toggleFavorite(place);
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
        if (shown.kind == PlaceKind.INCIDENT || shown.kind == PlaceKind.CLOSED) {
            content.addView(ui.footer(getString(R.string.maps_incident_credit)));
        }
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
            locator.find(from -> {
                if (request != generation) return;
                if (from == null) {
                    wait.setText(R.string.maps_no_location);
                    return;
                }
                api.route(mode, from.getLatitude(), from.getLongitude(), Navigator.heading(from), place, route -> {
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
        showLine(route);
        double[] covered = coveredBySheet();
        int edge = ui.dp(50);
        try {
            map.animateCamera(MapTools.fit(route, (int) covered[0] + edge, (int) covered[1] + edge,
                    (int) covered[2] + edge, (int) covered[3] + edge), 900);
        } catch (RuntimeException ignored) { } // already there: no box to fit

        LinearLayout card = ui.group();
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(ui.dp(16), ui.dp(14), ui.dp(12), ui.dp(14));
        LinearLayout summary = new LinearLayout(this);
        summary.setOrientation(LinearLayout.VERTICAL);
        card.addView(summary, new LinearLayout.LayoutParams(0, -2, 1));
        TextView go = ui.label(getString(R.string.maps_go), 20, Color.WHITE, true);
        go.setGravity(Gravity.CENTER);
        GradientDrawable green = new GradientDrawable();
        green.setColor(0xFF34C759);
        green.setCornerRadius(ui.dp(12));
        go.setBackground(green);
        go.setOnClickListener(view -> startTrip(route));
        card.addView(go, new LinearLayout.LayoutParams(ui.dp(76), ui.dp(56)));
        summary.addView(ui.label(MapsApi.duration(route.seconds), 28, ui.text, true));
        String arrival = DateFormat.getTimeFormat(this)
                .format(new Date(System.currentTimeMillis() + Math.round(route.seconds * 1000)));
        TextView about = ui.label(getString(R.string.maps_route_about, MapsApi.distance(route.meters), arrival), 15, ui.secondary, false);
        about.setPadding(0, ui.dp(6), 0, 0);
        summary.addView(about);
        LinearLayout.LayoutParams params = ui.groupParams();
        params.topMargin = ui.dp(12);
        content.addView(card, params);
        addSteps(route);
    }

    private void addSteps(Route route) {
        content.addView(ui.header(getString(R.string.maps_steps)));
        LinearLayout steps = ui.group();
        for (int i = 0; i < route.steps.size(); i++) {
            Route.Step step = route.steps.get(i);
            boolean last = i == route.steps.size() - 1;
            ui.addRow(steps, twoLines(icon(Turns.icon(step), ui.accent, 3), Turns.text(this, step, place.name),
                    last ? "" : MapsApi.distance(step.meters), null), 64);
        }
        content.addView(steps, ui.groupParams());
        content.addView(ui.footer(getString(R.string.maps_route_footer)));
    }

    // ---- Trip ----

    private View buildBanner() {
        banner = new LinearLayout(this);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setPadding(ui.dp(16), ui.dp(14), ui.dp(16), ui.dp(14));
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(0xFF1C1C1E); // the same by day and night, like a road sign
        shape.setCornerRadius(ui.dp(16));
        banner.setBackground(shape);
        banner.setElevation(ui.dp(6));
        banner.setClickable(true); // touches don't reach the map below
        bannerIcon = icon(R.drawable.ic_nav_straight, Color.WHITE, 0);
        LinearLayout.LayoutParams iconParams = new LinearLayout.LayoutParams(ui.dp(48), ui.dp(48));
        iconParams.setMarginEnd(ui.dp(14));
        banner.addView(bannerIcon, iconParams);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        bannerDistance = ui.label("", 28, Color.WHITE, true);
        texts.addView(bannerDistance);
        bannerText = ui.label("", 18, 0xFFE5E5EA, false);
        bannerText.setPadding(0, ui.dp(4), 0, 0);
        bannerText.setMaxLines(2);
        bannerText.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(bannerText);
        banner.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        banner.setVisibility(View.GONE);
        banner.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            if (b - t != oldB - oldT) view.post(this::layoutForWindow); // the buttons sit below it
        });
        return banner;
    }

    private void startTrip(Route route) {
        if (!Locator.isExactAllowed(this)) {
            afterPermission = () -> startTrip(route);
            requestPermissions(new String[] { Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION }, REQUEST_EXACT_LOCATION);
            return;
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { // the trip works without it too
            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, REQUEST_NOTIFICATIONS);
        }
        navigator.start(place, mode, route);
    }

    @Override public void onNavigation() {
        if (!navigator.isActive()) {
            if (guiding) endTrip();
            return;
        }
        if (!guiding) showTrip();
        else if (guidedRoute != navigator.route) showTripOnMap();
        Route.Step step = navigator.nextStep();
        bannerIcon.setImageResource(Turns.icon(step));
        bannerDistance.setText(MapsApi.distance(navigator.guidance.metersToNext));
        bannerText.setText(navigator.rerouting ? getString(R.string.maps_rerouting) : navigator.nextText());
        tripValues[0].setText(DateFormat.getTimeFormat(this).format(new Date(navigator.arrivalTime())));
        tripValues[1].setText(MapsApi.duration(navigator.guidance.secondsLeft));
        tripValues[2].setText(MapsApi.distance(navigator.guidance.metersLeft));
        if (driveView != null) driveView.onNavigation();
        else moveArrow();
    }

    /** Not under Drive View: the map would draw every step of it, unseen. */
    private void moveArrow() {
        if (map != null && map.getLocationComponent().isLocationComponentActivated()) {
            map.getLocationComponent().forceLocationUpdate(navigator.location);
        }
    }

    @Override public void onIncidents() {
        MapTools.showIncidents(style, navigator.incidents);
        if (driveView != null) driveView.onIncidents();
    }

    /** Turns the screen into the one for driving. */
    private void showTrip() {
        guiding = routing = true;
        place = navigator.place;
        mode = navigator.mode;
        hideKeyboard();
        startContent();
        banner.setVisibility(View.VISIBLE);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        LinearLayout values = new LinearLayout(this);
        values.setPadding(ui.dp(16), 0, ui.dp(16), ui.dp(4));
        int[] names = { R.string.maps_nav_arrival, R.string.maps_nav_time, R.string.maps_nav_distance };
        tripValues = new TextView[names.length];
        for (int i = 0; i < names.length; i++) {
            LinearLayout column = new LinearLayout(this);
            column.setOrientation(LinearLayout.VERTICAL);
            column.setGravity(Gravity.CENTER_HORIZONTAL);
            tripValues[i] = ui.label("", 20, ui.text, true);
            tripValues[i].setMaxLines(1);
            column.addView(tripValues[i]);
            TextView name = ui.label(getString(names[i]), 13, ui.secondary, false);
            name.setPadding(0, ui.dp(3), 0, 0);
            column.addView(name);
            values.addView(column, new LinearLayout.LayoutParams(0, -2, 1));
        }
        content.addView(values);
        LinearLayout buttons = new LinearLayout(this);
        buttons.setPadding(ui.dp(16), ui.dp(10), ui.dp(16), 0);
        content.addView(buttons);
        addTripButtons(buttons);
        behavior.setState(BottomSheetBehavior.STATE_COLLAPSED);
        updateDriveView();
        layoutForWindow();
        showTripOnMap();
    }

    private void addTripButtons(LinearLayout buttons) {
        buttons.removeAllViews();
        boolean muted = navigator.muted;
        buttons.addView(button(muted ? R.drawable.ic_nav_muted : R.drawable.ic_nav_sound,
                muted ? R.string.maps_nav_unmute : R.string.maps_nav_mute, false, () -> {
                    navigator.setMuted(!muted);
                    addTripButtons(buttons);
                }), weighted(0));
        View end = button(R.drawable.ic_maps_close, R.string.maps_nav_end, true, navigator::stop);
        ((GradientDrawable) end.getBackground()).setColor(0xFFFF3B30);
        buttons.addView(end, weighted(8));
    }

    /** Shows the road in 3D instead of the map, or the map again; the map stays loaded below. */
    private void updateDriveView() {
        boolean wanted = isCarTrip() && prefs.getBoolean(KEY_DRIVE_VIEW, false);
        if (wanted != (driveView != null)) {
            CoordinatorLayout root = (CoordinatorLayout) mapView.getParent();
            if (wanted) {
                driveView = new DriveView(this);
                driveView.addOnLayoutChangeListener((view, l, t, r, b, oldL, oldT, oldR, oldB) -> {
                    if (r - l != oldR - oldL || b - t != oldB - oldT) view.post(this::layoutForWindow);
                });
                root.addView(driveView, 1, new CoordinatorLayout.LayoutParams(-1, -1));
            } else {
                root.removeView(driveView);
                driveView = null;
                if (navigator.isActive()) moveArrow();
            }
            // Not GONE: it must keep its size.
            mapView.setVisibility(wanted ? View.INVISIBLE : View.VISIBLE);
            locateButton.setVisibility(wanted ? View.GONE : View.VISIBLE); // it always follows the car
            WindowCompat.getInsetsController(getWindow(), root).setAppearanceLightStatusBars(!dark && !wanted);
        }
        showDimension();
    }

    /** Draws the trip's route and place, with the steps under the buttons, and follows the arrow. */
    private void showTripOnMap() {
        guidedRoute = navigator.route;
        while (content.getChildCount() > 2) content.removeViewAt(2); // the steps of the route before
        addSteps(guidedRoute);
        if (style == null) return;
        showPin(place);
        showLine(guidedRoute);
        startLocation();
        MapTools.setNavigating(this, map, true);
        map.getLocationComponent().forceLocationUpdate(navigator.location);
        setTracking(true);
    }

    private void endTrip() {
        guiding = false;
        guidedRoute = null;
        updateDriveView();
        banner.setVisibility(View.GONE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (style != null) {
            setTracking(false);
            MapTools.setNavigating(this, map, false);
            map.setCameraPosition(new CameraPosition.Builder(map.getCameraPosition()).tilt(is3d ? 60 : 0).bearing(0).build());
        }
        if (navigator.arrived) {
            Toast.makeText(this, getString(R.string.maps_arrived, place.name), Toast.LENGTH_LONG).show();
        }
        showPlace(place, false);
    }

    /** What lies over the map on a trip: the arrow stays low, so more of the road ahead shows. */
    private double[] coveredOnTrip() {
        int height = mapView.getHeight();
        if (isWide()) return new double[] { ui.dp(SHEET_WIDTH_DP + 16), height * 0.4, 0, 0 };
        return new double[] { 0, height * 0.35, 0, peek() };
    }

    /** A place another app asks for. */
    private void open(Intent intent) {
        GeoLink link = Intent.ACTION_VIEW.equals(intent.getAction()) ? GeoLink.parse(intent.getDataString()) : null;
        if (link == null || navigator.isActive()) return;
        if (link.query == null) {
            showPlace(new Place(link.name == null ? getString(R.string.maps_dropped_pin) : link.name, "", link.lat, link.lon,
                    PlaceKind.OTHER), false);
        } else {
            showSearch();
            search.setText(link.query);
            cancelSearch.setVisibility(View.VISIBLE);
            behavior.setState(BottomSheetBehavior.STATE_HALF_EXPANDED);
        }
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        open(intent);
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

    private void share() {
        String link = String.format(Locale.ROOT, "https://www.openstreetmap.org/?mlat=%.5f&mlon=%.5f#map=17/%.5f/%.5f",
                place.lat, place.lon, place.lat, place.lon);
        startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, place.name + "\n" + link), null));
    }

    // ---- Leaving ----

    /** From a route to its place, from there to the search, and out. */
    private void handleBack() {
        if (guiding) moveTaskToBack(true); // the trip goes on
        else if (routing) showPlace(place, false);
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
        navigator.addListener(this);
        onNavigation();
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
        navigator.removeListener(this);
        locator.stop();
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
