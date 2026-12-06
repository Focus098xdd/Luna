package io.github.focus098xdd.luna.controlcenter;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Parsing and command building of the Wi-Fi selector's root shell calls. */
public class WifiShellTest {
    /** Output shaped like {@code cmd wifi} on Android 13 (status, list-networks, list-scan-results). */
    private static final String OUTPUT = ""
            + "Wifi is enabled\n"
            + "Wifi is connected to \"Home 5G\"\n"
            + "WifiInfo: SSID: \"Home 5G\", BSSID: 02:00:00:00:00:00\n"
            + WifiShell.SPLIT + "\n"
            + "Network Id      SSID                         Security type\n"
            + "0            Home 5G                         wpa2-psk\n"
            + "1            Cafe Free                       open\n"
            + "2            Office                          wpa3-sae\n"
            + WifiShell.SPLIT + "\n"
            + "    BSSID              Frequency      RSSI           Age(sec)     SSID                                 Flags\n"
            + "  aa:bb:cc:dd:ee:01       5180        -42             0.574    Home 5G                           [WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]\n"
            + "  aa:bb:cc:dd:ee:02       5180        -60             0.574    Home 5G                           [WPA2-PSK-CCMP][RSN-PSK-CCMP][ESS]\n"
            + "  aa:bb:cc:dd:ee:03       2462        -70(0:-71/1:-72) 1.2     Neighbour's Wi-Fi                 [WPA2-PSK-CCMP][ESS][WPS]\n"
            + "  aa:bb:cc:dd:ee:04       2412        -80             3.0                                       [WPA2-PSK-CCMP][ESS]\n"
            + "  aa:bb:cc:dd:ee:05       5745        -50             0.1      Corp                              [RSN-EAP/SHA1-CCMP][ESS]\n"
            + "  aa:bb:cc:dd:ee:06       2437        -66             0.1      Airport                           [ESS]\n";

    @Test public void parsesConnectedNetwork() {
        assertEquals("Home 5G", WifiShell.parse(OUTPUT).currentSsid);
    }

    @Test public void noConnectedNetwork() {
        assertNull(WifiShell.parse("Wifi is disabled\n" + WifiShell.SPLIT + WifiShell.SPLIT).currentSsid);
    }

    @Test public void mergesSavedAndScannedKeepingStrongestSignal() {
        WifiShell.Network home = WifiShell.parse(OUTPUT).networks.get("Home 5G");
        assertTrue(home.saved);
        assertTrue(home.inRange);
        assertEquals(-42, home.rssi);
        assertEquals("wpa2", home.security);
    }

    @Test public void savedButNotInRange() {
        WifiShell.Network cafe = WifiShell.parse(OUTPUT).networks.get("Cafe Free");
        assertTrue(cafe.saved);
        assertFalse(cafe.inRange);
        assertEquals("open", cafe.security);
        assertEquals("wpa3", WifiShell.parse(OUTPUT).networks.get("Office").security);
    }

    @Test public void scanOnlyNetworksWithSpacesAndPerChainRssi() {
        WifiShell.Network neighbour = WifiShell.parse(OUTPUT).networks.get("Neighbour's Wi-Fi");
        assertFalse(neighbour.saved);
        assertEquals(-70, neighbour.rssi);
        assertEquals("wpa2", neighbour.security);
        assertEquals("eap", WifiShell.parse(OUTPUT).networks.get("Corp").security);
        assertEquals("open", WifiShell.parse(OUTPUT).networks.get("Airport").security);
    }

    @Test public void skipsHiddenNetworks() {
        for (String ssid : WifiShell.parse(OUTPUT).networks.keySet()) {
            assertFalse(ssid.isEmpty());
        }
        assertEquals(6, WifiShell.parse(OUTPUT).networks.size());
    }

    @Test public void securityMapping() {
        assertEquals("wpa2", WifiShell.scanSecurity("[WPA2-PSK-CCMP][SAE-CCMP][ESS]")); // transition mode
        assertEquals("wpa3", WifiShell.scanSecurity("[RSN-SAE-CCMP][ESS]"));
        assertEquals("owe", WifiShell.scanSecurity("[RSN-OWE-CCMP][ESS]"));
        assertEquals("wpa2", WifiShell.savedSecurity("wpa2-psk"));
        assertEquals("eap", WifiShell.savedSecurity("wpa2-enterprise"));
        assertTrue(WifiShell.needsPassword("wpa3"));
        assertFalse(WifiShell.needsPassword("owe"));
    }

    @Test public void signalLevels() {
        assertEquals(4, WifiShell.signalLevel(-40));
        assertEquals(3, WifiShell.signalLevel(-60));
        assertEquals(2, WifiShell.signalLevel(-70));
        assertEquals(1, WifiShell.signalLevel(-90));
    }

    @Test public void connectCommandUsesHexSsidAndQuotesPassword() {
        assertEquals("cmd wifi connect-network 486f6d65 wpa2 'it'\\''s secret' -x",
                WifiShell.connectCommand("Home", "wpa2", "it's secret"));
        assertEquals("cmd wifi connect-network 4120e282ac open -x",
                WifiShell.connectCommand("A €", "open", null));
    }

    @Test public void readCommandScansOnlyWhenAsked() {
        assertTrue(WifiShell.readCommand(true).startsWith("cmd wifi start-scan"));
        assertFalse(WifiShell.readCommand(false).contains("start-scan"));
    }
}
