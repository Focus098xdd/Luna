package io.github.focus098xdd.luna.maps;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import androidx.car.app.navigation.model.Maneuver;

import io.github.focus098xdd.luna.R;

import org.json.JSONObject;
import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public class MapsTest {
    private static String feature(String properties, double lon, double lat) {
        return "{\"properties\":{" + properties + "},\"geometry\":{\"coordinates\":[" + lon + "," + lat + "]}}";
    }

    @Test public void readsPlacesAndSkipsNamelessAndRepeatedOnes() throws Exception {
        String station = feature("\"name\":\"Hua Lamphong\",\"osm_value\":\"station\",\"city\":\"Bangkok\",\"country\":\"Thailand\"", 100.517, 13.739);
        List<Place> places = MapsApi.parsePlaces("{\"features\":[" + station + "," + station + ","
                + feature("\"country\":\"Thailand\"", 100, 13) + ","
                + feature("\"housenumber\":\"5\",\"street\":\"Main St\",\"city\":\"Main St\"", 1, 2) + "]}");
        assertEquals(2, places.size());
        assertEquals("Bangkok, Thailand", places.get(0).detail);
        assertEquals(13.739, places.get(0).lat, 0);
        assertEquals(PlaceKind.TRANSIT, places.get(0).kind);
        assertEquals("5 Main St", places.get(1).name);
        assertEquals("Main St", places.get(1).detail);
    }

    @Test public void searchesTheCountryAroundTheDevice() throws Exception {
        assertEquals("TH", MapsApi.parseCountry("{\"features\":[" + feature("\"name\":\"Asok\",\"countrycode\":\"TH\"", 100.56, 13.74) + "]}"));
        assertEquals("", MapsApi.parseCountry("{\"features\":[]}")); // the open sea
        String near = MapsApi.searchUrl("Big C", 13.7373, 100.5603, "TH");
        assertTrue(near, near.contains("q=Big+C") && near.contains("&lat=13.73730&lon=100.56030&zoom=16") && near.endsWith("&countrycode=TH"));
        String unknown = MapsApi.searchUrl("Big C", Double.NaN, Double.NaN, "");
        assertFalse(unknown, unknown.contains("lat=") || unknown.contains("countrycode"));
    }

    @Test public void placeSurvivesSaving() throws Exception {
        Place place = new Place("Café", "", 1.5, -2.5, PlaceKind.CAFE);
        Place read = Place.fromJson(new JSONObject(place.toJson().toString()));
        assertEquals(PlaceKind.CAFE, read.kind);
        assertEquals(true, read.isSame(place));
    }

    @Test public void readsRoute() throws Exception {
        String routes = "\"routes\":[{\"distance\":1500,\"duration\":300,"
                + "\"geometry\":{\"type\":\"LineString\",\"coordinates\":[[10,50],[11,49],[10.5,51]]},"
                + "\"legs\":[{\"steps\":["
                + "{\"maneuver\":{\"type\":\"rotary\",\"exit\":2},\"name\":\"\",\"ref\":\"B 1\",\"driving_side\":\"left\",\"distance\":1500,\"duration\":300},"
                + "{\"maneuver\":{\"type\":\"arrive\",\"modifier\":\"left\"},\"name\":\"X; Y\",\"distance\":0}]}]}]}";
        Route route = MapsApi.parseRoute("{\"waypoints\":[{\"distance\":12},{\"distance\":0}]," + routes);
        assertNull(MapsApi.parseRoute("{\"waypoints\":[{\"distance\":8000000},{\"distance\":0}]," + routes));
        assertArrayEquals(new double[] { 49, 10, 51, 11 }, route.bounds, 0);
        assertEquals("B 1", route.steps.get(0).road);
        assertEquals(2, route.steps.get(0).exit);
        assertEquals(300, route.steps.get(0).seconds, 0);
        assertArrayEquals(new double[] { 49, 11 }, route.points[1], 0);
        assertEquals(R.string.maps_step_arrive, route.steps.get(1).textRes);
        assertEquals("X", route.steps.get(1).road);
        assertEquals(true, route.steps.get(0).keepsLeft);
        assertEquals(Maneuver.TYPE_ROUNDABOUT_ENTER_AND_EXIT_CW, Turns.maneuver(route.steps.get(0)));
    }

    @Test public void namesTurns() {
        assertEquals(R.string.maps_step_left, MapsApi.stepText("turn", "left"));
        assertEquals(R.string.maps_step_keep_left, MapsApi.stepText("fork", "left"));
        assertEquals(R.string.maps_step_left, MapsApi.stepText("on ramp", "left"));
        assertEquals(R.string.maps_step_keep_left, MapsApi.stepText("on ramp", "slight left"));
        assertEquals(R.string.maps_step_straight, MapsApi.stepText("new name", "straight"));
        assertEquals(R.string.maps_step_roundabout, MapsApi.stepText("rotary", "right"));
    }

    @Test public void writesDistanceAndTime() {
        assertEquals("850 m", MapsApi.distance(849));
        assertEquals("1.0 km", MapsApi.distance(996)); // not "1000 m"
        assertEquals("3.4 km", MapsApi.distance(3420));
        assertEquals("27 km", MapsApi.distance(27_300));
        assertEquals("1 min", MapsApi.duration(5));
        assertEquals("1 hr", MapsApi.duration(3600));
        assertEquals("2 hr 5 min", MapsApi.duration(7500));
    }

    @Test public void fillsTheWholeStyle() throws Exception {
        String template = new String(Files.readAllBytes(Paths.get("src/main/assets/maps/style.json")), StandardCharsets.UTF_8);
        for (boolean dark : new boolean[] { false, true }) {
            String style = MapStyle.fill(template, dark, "th");
            new JSONObject(style); // still JSON
            assertFalse(style.contains("\"@"));
            assertFalse(style.contains("@lang"));
        }
    }

    @Test public void readsOnlyWhatDisturbsTrafficNow() throws Exception {
        String one = "{\"title\":\"ถนนปิด\",\"title_en\":\"%s\",\"latitude\":\"%s\",\"longitude\":\"100.5\",\"type\":\"%d\",\"start\":\"2027-01-02 15:00:00\",\"stop\":\"2027-01-02 16:00:00\"}";
        String json = "[" + String.format(one, "Accident", "13.1", 3) + "," + String.format(one, "", "13.1", 3) + "," // reported twice
                + String.format(one, "Festival", "13.2", 13) + "," + String.format(one, "", "13.3", 19) + "]";
        long then = java.time.Instant.parse("2027-01-02T08:30:00Z").toEpochMilli(); // 15:30 in Thailand
        List<Place> places = MapsApi.parseIncidents(json, then, false);
        assertEquals(2, places.size());
        assertEquals("Accident", places.get(0).name);
        assertEquals("ถนนปิด", places.get(1).name); // better in Thai than without a name
        assertEquals(PlaceKind.CLOSED, places.get(1).kind);
        assertEquals(0, MapsApi.parseIncidents(json, then + 3_600_000, false).size()); // over
        assertEquals(0, MapsApi.parseIncidents(json, then - 3_600_000, false).size()); // not yet
    }
}
