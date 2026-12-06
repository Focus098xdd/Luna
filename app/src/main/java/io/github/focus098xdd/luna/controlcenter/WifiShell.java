package io.github.focus098xdd.luna.controlcenter;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Wi-Fi selector's root shell side, as plain Java (unit-tested): the {@code cmd wifi}
 * commands it runs and the parsing of their output into networks. {@link ConnectivityPanel}
 * runs the commands through {@code RootShell} and shows the result.
 */
final class WifiShell {
    /** Separates the outputs of the commands chained by {@link #readCommand}. */
    static final String SPLIT = "@@LUNA@@";

    private static final Pattern CONNECTED_SSID = Pattern.compile("Wifi is connected to \"(.*)\"");
    /** One {@code list-scan-results} row: BSSID, frequency, RSSI, age, SSID (may be empty), flags. */
    private static final Pattern SCAN_LINE = Pattern.compile(
            "^\\s*([0-9a-fA-F:]{17})\\s+(\\d+)\\s+(-?\\d+)\\S*\\s+([\\d.]+)\\s+(.*?)\\s*((?:\\[[^\\]]*\\])*)\\s*$");
    /** One {@code list-networks} row: network id, SSID, security type. */
    private static final Pattern SAVED_LINE = Pattern.compile("^\\s*(\\d+)\\s+(.+?)\\s+(\\S+)\\s*$");

    /** A network from the saved list and / or the latest scan. */
    static final class Network {
        final String ssid;
        /** Strongest signal seen in the scan (dBm); {@link Integer#MIN_VALUE} if not scanned. */
        int rssi = Integer.MIN_VALUE;
        /** {@code open}, {@code owe}, {@code wpa2}, {@code wpa3} or {@code eap}. */
        String security = "open";
        boolean saved;
        boolean inRange;

        /** A network named ssid, not yet seen in a scan. */
        Network(String ssid) {
            this.ssid = ssid;
        }
    }

    /** What {@link #parse} found: the connected SSID (or null) and every network by SSID. */
    static final class Result {
        final String currentSsid;
        final Map<String, Network> networks;

        /** The parse result: connected SSID (or null) and networks by SSID. */
        Result(String currentSsid, Map<String, Network> networks) {
            this.currentSsid = currentSsid;
            this.networks = networks;
        }
    }

    /** Static helpers only. */
    private WifiShell() { }

    /** Status, saved networks and scan results in one call; with {@code scan}, a fresh scan first. */
    static String readCommand(boolean scan) {
        return (scan ? "cmd wifi start-scan >/dev/null 2>&1; sleep 3; " : "")
                + "cmd wifi status; echo " + SPLIT + "; cmd wifi list-networks; echo " + SPLIT
                + "; cmd wifi list-scan-results";
    }

    /** Parses {@link #readCommand}'s output. Hidden (empty-SSID) networks are skipped. */
    static Result parse(String output) {
        String[] parts = output.split(SPLIT);
        Matcher connected = CONNECTED_SSID.matcher(parts[0]);
        String current = connected.find() ? connected.group(1) : null;
        Map<String, Network> networks = new LinkedHashMap<>();
        if (parts.length > 1) {
            for (String line : parts[1].split("\n")) {
                Matcher match = SAVED_LINE.matcher(line);
                if (!match.matches() || line.trim().startsWith("Network Id")) continue;
                Network network = networks.computeIfAbsent(match.group(2), Network::new);
                network.saved = true;
                network.security = savedSecurity(match.group(3));
            }
        }
        if (parts.length > 2) {
            for (String line : parts[2].split("\n")) {
                Matcher match = SCAN_LINE.matcher(line);
                if (!match.matches()) continue;
                String ssid = match.group(5).trim();
                if (ssid.isEmpty()) continue;
                int rssi = Integer.parseInt(match.group(3));
                Network network = networks.computeIfAbsent(ssid, Network::new);
                network.inRange = true;
                if (rssi > network.rssi) network.rssi = rssi;
                if (!network.saved) network.security = scanSecurity(match.group(6));
            }
        }
        return new Result(current, networks);
    }

    /** Security from scan flags such as {@code [WPA2-PSK-CCMP][ESS]}; WPA2/3 mixed counts as wpa2. */
    static String scanSecurity(String flags) {
        if (flags.contains("EAP")) return "eap";
        if (flags.contains("PSK")) return "wpa2";
        if (flags.contains("SAE")) return "wpa3";
        if (flags.contains("OWE")) return "owe";
        return "open";
    }

    /** Security from a {@code list-networks} type such as {@code wpa2-psk} or {@code wpa3-sae}. */
    static String savedSecurity(String type) {
        String lower = type.toLowerCase(Locale.ROOT);
        // Enterprise first: "wpa2-enterprise" / "wpa3-eap" contain "wpa" too but need a sign-in.
        if (lower.contains("eap") || lower.contains("enterprise") || lower.contains("802.1x")
                || lower.contains("suite")) {
            return "eap";
        }
        if (lower.contains("sae")) return "wpa3";
        if (lower.contains("psk") || lower.contains("wpa")) return "wpa2";
        if (lower.contains("owe")) return "owe";
        if (lower.contains("open") || lower.contains("none")) return "open";
        return "eap";
    }

    /** True when joining needs a password (wpa2 / wpa3). */
    static boolean needsPassword(String security) {
        return "wpa2".equals(security) || "wpa3".equals(security);
    }

    /** Signal bars 1-4 for an RSSI in dBm (same thresholds as the status widget). */
    static int signalLevel(int rssi) {
        if (rssi >= -55) return 4;
        if (rssi >= -67) return 3;
        if (rssi >= -75) return 2;
        return 1;
    }

    /** {@code connect-network} with the SSID as hex (-x), so no SSID can break the shell line. */
    static String connectCommand(String ssid, String security, String password) {
        return "cmd wifi connect-network " + hex(ssid) + " " + security
                + (password != null ? " " + shellQuote(password) : "") + " -x";
    }

    /** UTF-8 bytes of {@code ssid} as lowercase hex. */
    static String hex(String ssid) {
        StringBuilder out = new StringBuilder();
        for (byte b : ssid.getBytes(StandardCharsets.UTF_8)) out.append(String.format("%02x", b & 0xFF));
        return out.toString();
    }

    /** Single-quotes {@code value} for {@code sh}, so any character is passed through literally. */
    static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }
}
