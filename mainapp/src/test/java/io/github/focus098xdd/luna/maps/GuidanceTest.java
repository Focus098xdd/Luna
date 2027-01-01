package io.github.focus098xdd.luna.maps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import io.github.focus098xdd.luna.R;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public class GuidanceTest {
    /** Metres as degrees, at the equator. */
    private static final double M = 1 / 111_195.0;

    private static Route.Step step(int text, double meters) {
        return new Route.Step(text, "", meters, meters / 10, 0, false);
    }

    /** 1000 m north, left, 60 m west, right, 940 m north; the road's name changes after 500 m. */
    private static Route city() {
        double[][] points = { { 0, 0 }, { 500 * M, 0 }, { 1000 * M, 0 }, { 1000 * M, -60 * M }, { 1940 * M, -60 * M } };
        return new Route(2000, 200, "", points, null, Arrays.asList(step(R.string.maps_step_depart, 500),
                step(R.string.maps_step_straight, 500), step(R.string.maps_step_left, 60),
                step(R.string.maps_step_right, 940), step(R.string.maps_step_arrive, 0)));
    }

    /** Drives the line at a speed; writes down each thing said as "step@metres" with "+then". */
    private static List<String> drive(Guidance guidance, double speed) {
        List<String> said = new ArrayList<>();
        for (double along = 0; along <= guidance.length() + speed && !guidance.arrived; along += speed) {
            Guidance.Spot at = guidance.at(along);
            Guidance.Cue cue = guidance.update(at.lat, at.lon, speed, 5, at.bearing);
            assertFalse(guidance.offRoute);
            if (cue != null) said.add(cue.step + "@" + (int) Turns.round(cue.meters) + (cue.then < 0 ? "" : "+" + cue.then));
        }
        return said;
    }

    @Test public void saysEachTurnInTime() {
        Guidance guidance = new Guidance(city(), MapsApi.Mode.DRIVE);
        // At the start, soon, now with the turn right behind it, that turn, the long stretch, soon, there.
        assertEquals(Arrays.asList("2@1000", "2@250", "2@10+3", "3@10", "-1@950", "4@250", "4@10"), drive(guidance, 10));
        assertTrue(guidance.arrived);
        assertTrue(guidance.metersLeft < 30);
    }

    @Test public void countsDown() {
        Guidance guidance = new Guidance(city(), MapsApi.Mode.DRIVE);
        assertEquals(2, guidance.next); // the new name isn't a turn
        assertEquals(200, guidance.secondsLeft, 0.01);
        guidance.update(250 * M, 8 * M, 10, 5, 0);
        assertEquals(750, guidance.metersToNext, 1);
        assertEquals(1750, guidance.metersLeft, 1);
        assertEquals(175, guidance.secondsLeft, 0.2);
        assertEquals(0, guidance.spot.lon, 1e-9); // drawn on the road
    }

    @Test public void noticesAWrongWay() {
        Guidance missed = new Guidance(city(), MapsApi.Mode.DRIVE);
        for (double y = 900; y <= 1020; y += 10) missed.update(y * M, 0, 10, 5, 0);
        assertFalse(missed.offRoute);
        for (double y = 1030; y <= 1090; y += 10) missed.update(y * M, 0, 10, 5, 0);
        assertTrue(missed.offRoute);

        Guidance backwards = new Guidance(city(), MapsApi.Mode.DRIVE);
        for (double y = 400; y >= 350; y -= 10) backwards.update(y * M, 0, 10, 5, 180);
        assertTrue(backwards.offRoute);
    }

    @Test public void startingBesideTheRoadIsNotLost() {
        Guidance guidance = new Guidance(city(), MapsApi.Mode.WALK);
        for (double x = 100; x > 0; x -= 2) guidance.update(100 * M, x * M, 1.4, 10, 270);
        assertFalse(guidance.offRoute);
        for (double x = 0; x < 80; x += 2) guidance.update(100 * M, x * M, 1.4, 10, 90);
        assertTrue(guidance.offRoute);
    }

    @Test public void keepsItsPlaceWhereTheRouteComesBack() {
        double[][] points = { { 0, 0 }, { 1000 * M, 0 }, { 0, 0 } };
        Guidance guidance = new Guidance(new Route(2000, 200, "", points, null, Arrays.asList(step(R.string.maps_step_depart, 1000),
                step(R.string.maps_step_uturn, 1000), step(R.string.maps_step_arrive, 0))), MapsApi.Mode.DRIVE);
        assertEquals(Arrays.asList("1@1000", "1@250", "1@10", "-1@1000", "2@250", "2@10"), drive(guidance, 10));
    }

    @Test public void arrivesBeforeALastTurnAtTheDoor() {
        double[][] points = { { 0, 0 }, { 500 * M, 0 }, { 500 * M, 10 * M } };
        Guidance guidance = new Guidance(new Route(510, 51, "", points, null, Arrays.asList(step(R.string.maps_step_depart, 500),
                step(R.string.maps_step_right, 10), step(R.string.maps_step_arrive, 0))), MapsApi.Mode.DRIVE);
        assertNotNull(guidance.update(490 * M, 0, 1, 5, 0));
        assertTrue(guidance.arrived);
    }

    @Test public void readsRoadNamesInTheirOwnLanguage() {
        List<Voice.Part> parts = Voice.split("In 300 meters, turn left onto ถนนพระรามที่ 1, then turn right");
        assertEquals(3, parts.size());
        assertEquals("In 300 meters, turn left onto", parts.get(0).text);
        assertEquals("en", parts.get(0).language);
        assertEquals("ถนนพระรามที่ 1,", parts.get(1).text);
        assertEquals("th", parts.get(1).language);
        assertEquals("then turn right", parts.get(2).text);
        assertEquals(1, Voice.split("Turn left onto Champs-Élysées").size());
        assertEquals("ja", Voice.split("国道ひ").get(0).language);
    }

    @Test public void roundsLikePeopleDo() {
        assertEquals(40, Turns.round(37), 0);
        assertEquals(350, Turns.round(338), 0);
        assertEquals(1000, Turns.round(960), 0);
        assertEquals("1.5", Turns.kilometers(Turns.round(1460)));
        assertEquals("2", Turns.kilometers(Turns.round(2010)));
    }

    @Test public void readsGeoLinks() {
        GeoLink spot = GeoLink.parse("geo:13.7455,100.5348?z=15");
        assertEquals(13.7455, spot.lat, 0);
        assertNull(spot.query);
        GeoLink named = GeoLink.parse("geo:0,0?q=-1.5,100.25%28Big+Shop%29");
        assertEquals("Big Shop", named.name);
        assertEquals(-1.5, named.lat, 0);
        assertEquals("Main St 5, Berlin", GeoLink.parse("geo:0,0?q=Main+St+5%2C%20Berlin&mode=d").query);
        assertNotNull(GeoLink.parse("geo:1,2?q="));
        assertNull(GeoLink.parse("geo:"));
        assertNull(GeoLink.parse("geo:95,300"));
        assertNull(GeoLink.parse("https://example.com"));
        assertNull(GeoLink.parse(null));
    }
}
