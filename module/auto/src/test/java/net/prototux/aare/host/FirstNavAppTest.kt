package net.prototux.aare.host

import net.prototux.aare.ui.car.CarAppEntry
import net.prototux.aare.ui.car.CarAppKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FirstNavAppTest {
    private val lunaMaps = CarAppEntry(CarRuntime.LUNA_MAPS_ID, "luna", "LunaMaps", null, CarAppKind.NAVIGATION)
    private val offline = CarAppEntry(CarRuntime.OFFLINE_MAP_ID, "luna", "Offline map", null, CarAppKind.OFFLINE_MAP, navigation = true)
    private val waze = CarAppEntry("car:waze", "waze", "Waze", null, CarAppKind.NAVIGATION)

    /** Luna's own apps go by their id, others by their package, as in CarRuntime.orderKey. */
    private fun first(last: String?, vararg apps: CarAppEntry) =
        firstNavApp(apps.toList(), last) { if (it.packageName == "luna") it.id else it.packageName }

    @Test fun theOneUsedLastElseLunaMaps() {
        assertEquals(waze, first("waze", lunaMaps, offline, waze))
        assertEquals(offline, first(CarRuntime.OFFLINE_MAP_ID, lunaMaps, offline, waze))
        assertEquals(lunaMaps, first(null, offline, waze, lunaMaps))
        assertEquals(lunaMaps, first(CarRuntime.OFFLINE_MAP_ID, waze, lunaMaps)) // the old map, no longer there
    }

    @Test fun withoutLunaMapsOnlyAnObviousChoice() {
        assertEquals(waze, first(null, waze))
        assertNull(first(null, waze, offline))
    }
}
