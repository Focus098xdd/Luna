package io.github.focus098xdd.luna.maps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import io.github.focus098xdd.luna.R;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class RoadTest {
    /** Metres as degrees, at the equator. */
    private static final double M = 1 / 111_195.0;

    /** 2 km north to a turn, then 500 m. */
    private static Route route(int turn, boolean left) {
        return new Route(2500, 250, "", new double[][] { { 0, 0 }, { 2000 * M, 0 }, { 2000 * M, -500 * M } }, null,
                Arrays.asList(new Route.Step(R.string.maps_step_depart, "", 2000, 200, 0, left),
                        new Route.Step(turn, "", 500, 50, 0, left), new Route.Step(R.string.maps_step_arrive, "", 0, 0, 0, left)));
    }

    private static Road road(boolean left, int lanes, boolean oneWay, boolean fast) {
        Road road = new Road(left, "TH");
        road.add(Collections.singletonList(new Road.Part(2500, lanes, oneWay, fast, 60, false)), 0, 2500);
        return road;
    }

    @Test public void takesTheTurnsLaneInTime() {
        Route route = route(R.string.maps_step_keep_left, false);
        Guidance guidance = new Guidance(route, MapsApi.Mode.DRIVE);
        Road road = road(false, 3, true, false);
        assertEquals(1, road.lane(1000, route, guidance)); // neither the fast nor the outermost
        assertEquals(0, road.lane(1800, route, guidance));
        assertEquals(0, road(false, 3, true, true).lane(1200, route, guidance)); // earlier on a motorway
        Route right = route(R.string.maps_step_right, false);
        assertEquals(2, road.lane(1800, right, new Guidance(right, MapsApi.Mode.DRIVE)));
    }

    @Test public void drivesOnItsSideOfTheRoad() {
        Route route = route(R.string.maps_step_straight, false);
        Guidance guidance = new Guidance(route, MapsApi.Mode.DRIVE);
        assertEquals(1.5 * Road.LANE, road(false, 2, false, false).path(1000, route, guidance), 1e-6);
        assertEquals(-1.5 * Road.LANE, road(true, 2, false, false).path(1000, route, guidance), 1e-6);
        assertEquals(0.5 * Road.LANE, road(false, 2, true, false).path(1000, route, guidance), 1e-6); // one way: around the line
    }

    @Test public void changesLanesGradually() {
        Route route = route(R.string.maps_step_left, false);
        Guidance guidance = new Guidance(route, MapsApi.Mode.DRIVE);
        Road road = road(false, 3, true, false);
        double before = road.path(1700, route, guidance);
        for (double at = 1700; at < 1800; at += 1) {
            double now = road.path(at, route, guidance);
            assertTrue(Math.abs(now - before) < 0.6);
            before = now;
        }
        assertEquals(-Road.LANE, before, 1e-6);
    }

    @Test public void readsTheServersAnswer() throws Exception {
        Road road = MapsApi.parseRoad("{\"admins\":[{\"country_code\":\"TH\"}],\"edges\":["
                + "{\"length\":0.1,\"lane_count\":3,\"traversability\":\"forward\",\"road_class\":\"primary\",\"speed_limit\":60,"
                + "\"traffic_signal\":true,\"drive_on_right\":false,\"end_node\":{\"intersecting_edges\":["
                + "{\"begin_heading\":90,\"driveability\":\"both\"},{\"begin_heading\":180}]}},"
                + "{\"length\":0.01,\"lane_count\":1,\"traversability\":\"both\",\"road_class\":\"primary\",\"drive_on_right\":false},"
                + "{\"length\":0.09,\"lane_count\":1,\"traversability\":\"forward\",\"road_class\":\"motorway\",\"speed_limit\":\"unlimited\"}]}", 500, 700);
        assertTrue(road.left);
        assertTrue(road.yellow);
        assertEquals(700, road.end(), 1e-6);
        assertEquals(1, road.at(550).sides.length); // a footpath isn't a street
        assertTrue(road.at(550).signal);
        assertEquals(3, road.lanes(605)); // inside the crossing
        assertEquals(60, road.limit(605));
        assertEquals(2, road.lanes(650)); // no motorway has one lane
        assertEquals(1, road.lanes(100)); // not known yet
        assertFalse(road.isOneWay(100));
        assertEquals(0, road.limit(100));
    }
}
