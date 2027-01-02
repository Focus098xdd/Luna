package io.github.focus098xdd.luna.maps;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.maplibre.android.camera.CameraUpdate;
import org.maplibre.android.camera.CameraUpdateFactory;
import org.maplibre.android.geometry.LatLngBounds;
import org.maplibre.android.location.LocationComponent;
import org.maplibre.android.location.LocationComponentActivationOptions;
import org.maplibre.android.location.OnLocationCameraTransitionListener;
import org.maplibre.android.location.engine.LocationEngineDefault;
import org.maplibre.android.location.modes.CameraMode;
import org.maplibre.android.location.modes.RenderMode;
import org.maplibre.android.maps.MapLibreMap;
import org.maplibre.android.maps.Style;
import org.maplibre.android.style.layers.PropertyFactory;
import org.maplibre.android.style.layers.SymbolLayer;
import org.maplibre.android.style.expressions.Expression;
import org.maplibre.android.style.sources.GeoJsonSource;
import org.maplibre.geojson.Feature;
import org.maplibre.geojson.FeatureCollection;
import org.maplibre.geojson.Point;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What the phone's map and the car's have in common. */
final class MapTools {
    private static final String NO_FEATURES = "{\"type\":\"FeatureCollection\",\"features\":[]}";

    static final String INCIDENTS = "incidents";

    private MapTools() { }

    private static int dp(Context context, float dp) {
        return Math.round(dp * context.getResources().getDisplayMetrics().density);
    }

    /** LunaMaps' look with its place symbols, for the density of {@code context}'s display. */
    static Style.Builder style(Context context, boolean dark) {
        Style.Builder builder = new Style.Builder()
                .fromJson(MapStyle.fill(readStyle(context), dark, Locale.getDefault().getLanguage()));
        for (PlaceKind kind : PlaceKind.values()) builder.withImage(MapStyle.image(kind), kind.badge(dp(context, 20)));
        return builder.withImage("shield", shield(context));
    }

    /** Only the streets and the water, without names, on black: for {@link MiniMap}. */
    static String streets(Context context) {
        try {
            JSONObject style = new JSONObject(MapStyle.fill(readStyle(context), true, "en"));
            JSONArray layers = style.getJSONArray("layers");
            for (int i = layers.length() - 1; i >= 0; i--) {
                JSONObject layer = layers.getJSONObject(i);
                String source = layer.optString("source-layer");
                if ("background".equals(layer.getString("type"))) layer.getJSONObject("paint").put("background-color", "#000000");
                else if (!"transportation".equals(source) && !"water".equals(source) && !"waterway".equals(source)
                        || "symbol".equals(layer.getString("type"))) layers.remove(i);
            }
            return style.toString();
        } catch (JSONException e) {
            throw new IllegalStateException("LunaMaps' style can't be read", e);
        }
    }

    private static String readStyle(Context context) {
        try (InputStream in = context.getAssets().open("maps/style.json")) {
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
    private static Bitmap shield(Context context) {
        int size = dp(context, 12);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(0xFF4B6A9B);
        new Canvas(bitmap).drawRoundRect(0, 0, size, size, dp(context, 4), dp(context, 4), paint);
        return bitmap;
    }

    /** Marks a place; null takes the mark away. */
    static void showPin(Context context, Style style, Place at) {
        GeoJsonSource source = style == null ? null : style.getSourceAs("pin");
        if (source == null) return;
        if (at == null) {
            source.setGeoJson(NO_FEATURES);
            return;
        }
        style.addImage("pin", at.kind.pin(dp(context, 44)));
        source.setGeoJson(FeatureCollection.fromFeature(Feature.fromGeometry(Point.fromLngLat(at.lon, at.lat))));
    }

    /** Marks where traffic is disturbed; {@link #INCIDENTS} is their layer, and "index" their place in the list. */
    static void showIncidents(Style style, List<Place> incidents) {
        if (style == null) return;
        List<Feature> marks = new ArrayList<>();
        for (Place place : incidents) {
            Feature mark = Feature.fromGeometry(Point.fromLngLat(place.lon, place.lat));
            mark.addNumberProperty("index", marks.size());
            mark.addStringProperty("icon", MapStyle.image(place.kind));
            marks.add(mark);
        }
        GeoJsonSource source = style.getSourceAs(INCIDENTS);
        if (source == null) {
            source = new GeoJsonSource(INCIDENTS);
            style.addSource(source);
            style.addLayerBelow(new SymbolLayer(INCIDENTS, INCIDENTS).withProperties(PropertyFactory.iconImage(Expression.get("icon")),
                    PropertyFactory.iconSize(1.3f), PropertyFactory.iconAllowOverlap(true), PropertyFactory.iconIgnorePlacement(true)), "pin");
        }
        source.setGeoJson(FeatureCollection.fromFeatures(marks));
    }

    /** Draws a route; null takes it away. */
    static void showRoute(Context context, Style style, Route route, boolean dark) {
        GeoJsonSource source = style == null ? null : style.getSourceAs("route");
        if (source == null) return;
        int color = SavedPlaces.routeColor(context);
        style.getLayer("route-line").setProperties(PropertyFactory.lineColor(color));
        style.getLayer("route-edge").setProperties(PropertyFactory.lineColor(MapStyle.shade(color, dark)));
        source.setGeoJson(route == null ? NO_FEATURES
                : "{\"type\":\"Feature\",\"properties\":{},\"geometry\":" + route.geometry + "}");
    }

    /** Fits a route between these edges, in pixels. Throws if the map is already exactly there. */
    static CameraUpdate fit(Route route, int left, int top, int right, int bottom) {
        return CameraUpdateFactory.newLatLngBounds(LatLngBounds.from(route.bounds[2], route.bounds[3], route.bounds[0],
                route.bounds[1]), left, top, right, bottom);
    }

    /** Shows the blue dot, which looks for the position by itself. */
    @SuppressLint("MissingPermission") // callers check Locator.isAllowed
    static void showDot(Context context, MapLibreMap map, Style style) {
        LocationComponent dot = map.getLocationComponent();
        if (!dot.isLocationComponentActivated()) {
            dot.activateLocationComponent(LocationComponentActivationOptions.builder(context, style).build());
        }
        dot.setLocationComponentEnabled(true);
        dot.setRenderMode(RenderMode.COMPASS);
    }

    /** Hands the dot over to the navigator (an arrow on the route), or back. */
    @SuppressLint("MissingPermission")
    static void setNavigating(Context context, MapLibreMap map, boolean on) {
        LocationComponent dot = map.getLocationComponent();
        dot.setLocationEngine(on ? null : LocationEngineDefault.INSTANCE.getDefaultLocationEngine(context));
        dot.setRenderMode(on ? RenderMode.GPS : RenderMode.COMPASS);
    }

    /** Looks ahead along the road from behind the arrow; {@code covered} is what lies over the map: left, top, right, bottom. */
    static void follow(MapLibreMap map, double[] covered) {
        track(map, CameraMode.TRACKING_GPS, 16.8, null, 50.0, covered);
    }

    /** Keeps the dot in the middle of what isn't {@code covered}, seen from above with north up. */
    static void center(MapLibreMap map, double[] covered) {
        track(map, CameraMode.TRACKING, 15.0, 0.0, 0.0, covered);
    }

    @SuppressLint("MissingPermission")
    private static void track(MapLibreMap map, int cameraMode, double zoom, Double bearing, Double tilt, double[] covered) {
        LocationComponent dot = map.getLocationComponent();
        if (dot.getCameraMode() != cameraMode) dot.setCameraMode(CameraMode.NONE); // from tracking to tracking it would skip zoom and tilt
        dot.setCameraMode(cameraMode, 700, zoom, bearing, tilt, new OnLocationCameraTransitionListener() {
            @Override public void onLocationCameraTransitionFinished(int mode) {
                dot.paddingWhileTracking(covered); // ignored during the transition
            }

            @Override public void onLocationCameraTransitionCanceled(int mode) { }
        });
    }
}
