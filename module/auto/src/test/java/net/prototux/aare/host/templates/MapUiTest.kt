package net.prototux.aare.host.templates

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapUiTest {
    @Test fun aLowWideScreenKeepsItsPanelBesideTheMap() {
        assertFalse(isNarrow(509.dp, 364.dp)) // the map's part of an 800x480 car screen
        assertFalse(isNarrow(829.dp, 582.dp)) // of 1280x720
        assertTrue(isNarrow(600.dp, 900.dp))
        assertTrue(isNarrow(400.dp, 380.dp))
    }
}
