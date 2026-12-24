package io.github.focus098xdd.luna.controlcenter;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.util.Xml;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.example.luna.feature.apple.AirPods;
import com.example.luna.feature.apple.NoiseMode;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.controlcenter.WifiShell.Network;
import io.github.focus098xdd.luna.system.RootShell;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.ui.IosSwitch;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.xmlpull.v1.XmlPullParser;

/**
 * The control center's dedicated Wi-Fi and Bluetooth selectors, iOS style: tapping the Wi-Fi
 * or Bluetooth module (not its toggle circle) grows this panel out of it in place of the
 * modules (the notification column stays).
 *
 * <p><b>Wi-Fi</b> (root, like the rest of the control center): the current network, saved
 * networks in range ("My Networks") and the rest ("Other Networks") from
 * {@code cmd wifi start-scan / list-scan-results / list-networks / status}. Joining uses
 * {@code cmd wifi connect-network} (SSID as hex). A saved network is joined with its saved
 * password, read from Android's WifiConfigStore.xml and kept only in memory for that call;
 * a new secured network asks for its password inline. Enterprise (EAP) networks open the
 * system Wi-Fi screen.
 *
 * <p><b>Bluetooth</b>: paired devices with their connection state (profile proxies + ACL
 * broadcasts) and nearby unpaired devices from discovery; tapping a new device pairs it.
 * Android lets only system apps connect or disconnect an already-paired device, so tapping
 * one opens the system Bluetooth settings. Needs BLUETOOTH_CONNECT / BLUETOOTH_SCAN on
 * Android 12+, which Luna grants itself through root ({@code pm grant}).
 */
final class ConnectivityPanel {
    static final int WIFI = 0;
    static final int BLUETOOTH = 1;

    /** What the panel needs from the control center. */
    interface Host {
        boolean isWifiOn();

        boolean isWifiSignInRequired();

        boolean isBluetoothOn();

        void setWifiOn(boolean on);

        void setBluetoothOn(boolean on);

        void openWifiSettings();

        void openBluetoothSettings();

        /** Closes the whole control center (e.g. so a system pairing dialog is visible). */
        void closeControlCenter();
    }

    // Design units: the panel covers the module area (see DesignScale.controlPanel*).
    private static final float RADIUS = 34f;
    private static final float ROW_HEIGHT = 50f;
    private static final int MAX_OTHER = 25;
    private static final long CONNECT_SETTLE_MS = 4000;
    private static final int ACCENT = 0xFF0A84FF;
    private static final int SECONDARY = 0x99FFFFFF;

    private final Context context;
    private final ViewGroup root;
    private final DesignScale scale;
    private final Host host;
    private final boolean overApps;
    private final boolean opaque;
    private final View[] modules;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private ControlCenterController.CardDecorator decorator;

    private FrameLayout panel;
    private TextView title;
    private IosSwitch toggle;
    private LinearLayout list;
    private TextView footer;
    private int kind = -1;
    private boolean open;
    private boolean lastRadioOn;

    // Wi-Fi state (parsed by WifiShell)
    private final Map<String, Network> networks = new LinkedHashMap<>();
    private String currentSsid;
    private boolean searching;
    private final Set<String> joining = new HashSet<>();
    /** SSID waiting for a password (inline prompt), or null. */
    private String passwordFor;
    private String passwordSecurity;

    // Bluetooth state
    private final BluetoothAdapter bluetooth;
    private final Set<String> connectedAddresses = new HashSet<>();
    private final Map<String, BluetoothDevice> found = new LinkedHashMap<>();
    private final Map<Integer, BluetoothProfile> proxies = new HashMap<>();
    private boolean discovering;
    private boolean receiverRegistered;
    private final Runnable airPodsListener = this::renderBluetooth;
    private final BroadcastReceiver bluetoothReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context receiverContext, Intent intent) {
            String action = intent.getAction();
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (BluetoothDevice.ACTION_FOUND.equals(action) && device != null) {
                if (deviceName(device) != null) found.put(device.getAddress(), device);
            } else if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)) {
                discovering = false;
            } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action) && device != null) {
                connectedAddresses.add(device.getAddress());
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action) && device != null) {
                connectedAddresses.remove(device.getAddress());
            }
            if (open && kind == BLUETOOTH) renderBluetooth();
        }
    };

    /** modules are the views the panel replaces while open; opaque = no blur behind (over other apps). */
    ConnectivityPanel(Context context, ViewGroup root, DesignScale scale, Host host, boolean overApps,
                      boolean opaque, View[] modules) {
        this.context = context;
        this.root = root;
        this.scale = scale;
        this.host = host;
        this.overApps = overApps;
        this.opaque = opaque;
        this.modules = modules;
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        bluetooth = manager == null ? null : manager.getAdapter();
    }

    /** Restyles the panel background when it is built (Liquid Glass on the home screen). */
    void setDecorator(ControlCenterController.CardDecorator decorator) {
        this.decorator = decorator;
    }

    /** True while a selector is shown. */
    boolean isOpen() {
        return open;
    }

    // ---- Open / close ----

    /** Grows the {@code kind} selector out of {@code from} (the tapped module). */
    void open(int kind, View from) {
        if (panel == null) build();
        this.kind = kind;
        open = true;
        passwordFor = null;
        title.setText(kind == WIFI ? R.string.control_wifi : R.string.control_bluetooth);
        footer.setText(kind == WIFI ? R.string.selector_wifi_settings : R.string.selector_bt_settings);
        lastRadioOn = radioOn();
        toggle.setOn(lastRadioOn, false);
        if (kind == WIFI) {
            networks.clear();
            currentSsid = null;
            renderWifi();
            if (lastRadioOn) loadWifi();
        } else {
            found.clear();
            connectedAddresses.clear();
            renderBluetooth();
            if (lastRadioOn) loadBluetooth();
        }

        for (View module : modules) {
            module.animate().cancel();
            module.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).setStartDelay(0).setDuration(160)
                    .withEndAction(() -> {
                        if (open) module.setVisibility(View.INVISIBLE);
                    }).start();
        }
        panel.setVisibility(View.VISIBLE);
        // Grow from the tapped module (the panel's own position is fixed, even before layout).
        panel.setPivotX(from.getX() + from.getWidth() / 2f - leftPx());
        panel.setPivotY(from.getY() + from.getHeight() / 2f - scale.controlPanelTop());
        panel.setAlpha(0f);
        panel.setScaleX(0.5f);
        panel.setScaleY(0.5f);
        panel.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(0).setDuration(360)
                .setInterpolator(new OvershootInterpolator(1.0f)).start();
    }

    /** Back to the modules ({@code animated}), or gone at once when the control center closes. */
    void close(boolean animated) {
        if (!open) return;
        open = false;
        stopBluetooth();
        handler.removeCallbacksAndMessages(null);
        hideKeyboard();
        for (View module : modules) {
            module.animate().cancel();
            module.setVisibility(View.VISIBLE);
            if (animated) {
                module.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(80).setDuration(240)
                        .setInterpolator(new OvershootInterpolator(1.0f)).start();
            } else {
                module.setAlpha(1f);
                module.setScaleX(1f);
                module.setScaleY(1f);
            }
        }
        panel.animate().cancel();
        if (!animated) {
            panel.setVisibility(View.GONE);
            return;
        }
        panel.animate().alpha(0f).scaleX(0.6f).scaleY(0.6f).setDuration(200)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(() -> {
                    if (!open) panel.setVisibility(View.GONE);
                }).start();
    }

    /** The control center saw Wi-Fi / Bluetooth change: follow it. */
    void onRadiosChanged() {
        if (!open) return;
        boolean on = radioOn();
        toggle.setOn(on, false);
        if (on == lastRadioOn) return;
        lastRadioOn = on;
        if (kind == WIFI) {
            networks.clear();
            currentSsid = null;
            renderWifi();
            if (on) loadWifi();
        } else {
            stopBluetooth();
            found.clear();
            renderBluetooth();
            if (on) loadBluetooth();
        }
    }

    /** The current network changed (connect / disconnect): re-read it. */
    void onWifiNetworkChanged() {
        if (open && kind == WIFI && radioOn()) readWifi(false);
    }

    /** Whether the radio of the open selector (Wi-Fi or Bluetooth) is on. */
    private boolean radioOn() {
        return kind == WIFI ? host.isWifiOn() : host.isBluetoothOn();
    }

    // ---- Wi-Fi ----

    /** Shows what Android already knows at once, then scans and shows the fresh results. */
    private void loadWifi() {
        searching = true;
        readWifi(false);
        readWifi(true);
    }

    /** Runs WifiShell's read command (optionally scanning first) and shows what it found. */
    private void readWifi(boolean scan) {
        RootShell.run(WifiShell.readCommand(scan), (success, output) -> {
            if (!open || kind != WIFI) return;
            if (scan) searching = false;
            if (!success && output.isEmpty()) {
                renderWifi();
                return;
            }
            WifiShell.Result result = WifiShell.parse(output);
            currentSsid = result.currentSsid;
            networks.clear();
            networks.putAll(result.networks);
            renderWifi();
        });
    }

    /** Rebuilds the Wi-Fi list: current network, My Networks, Other Networks (or a message). */
    private void renderWifi() {
        if (passwordFor != null) return; // the password prompt stays until Join / Cancel
        list.removeAllViews();
        if (!host.isWifiOn()) {
            addMessage(context.getString(R.string.selector_wifi_off), null);
            return;
        }
        Network current = currentSsid == null ? null : networks.get(currentSsid);
        if (currentSsid != null) {
            if (current == null) current = new Network(currentSsid);
            addWifiRow(current, true);
            if (host.isWifiSignInRequired()) {
                addMessage(context.getString(R.string.selector_wifi_sign_in_required),
                        () -> host.openWifiSettings());
            }
        }
        List<Network> mine = new ArrayList<>();
        List<Network> others = new ArrayList<>();
        for (Network network : networks.values()) {
            if (network.ssid.equals(currentSsid) || !network.inRange) continue;
            (network.saved ? mine : others).add(network);
        }
        mine.sort((a, b) -> Integer.compare(b.rssi, a.rssi));
        others.sort((a, b) -> Integer.compare(b.rssi, a.rssi));
        if (!mine.isEmpty()) {
            addHeader(context.getString(R.string.selector_my_networks), false);
            for (Network network : mine) addWifiRow(network, false);
        }
        addHeader(context.getString(R.string.selector_other_networks), searching);
        if (others.isEmpty() && !searching) {
            addMessage(context.getString(R.string.selector_no_networks), null);
        }
        for (int index = 0; index < others.size() && index < MAX_OTHER; index++) {
            addWifiRow(others.get(index), false);
        }
    }

    /** One network row: checkmark if current, name, lock and signal icons (or "Connecting..."). */
    private void addWifiRow(Network network, boolean current) {
        LinearLayout row = baseRow();
        ImageView check = new ImageView(context);
        if (current) {
            check.setImageResource(R.drawable.ic_menu_check);
            check.setImageTintList(ColorStateList.valueOf(ACCENT));
        }
        row.addView(check, new LinearLayout.LayoutParams(scale.px(18), scale.px(18)));
        boolean busy = joining.contains(network.ssid);
        TextView name = text(network.ssid, 16, Color.WHITE, current);
        name.setPadding(scale.px(10), 0, scale.px(8), 0);
        row.addView(name, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (busy) {
            row.addView(text(context.getString(R.string.selector_connecting), 13, SECONDARY, false));
        } else {
            if (WifiShell.needsPassword(network.security) || "eap".equals(network.security)) {
                row.addView(icon(R.drawable.ic_at_lock, 14), iconParams(14));
            }
            if (network.rssi != Integer.MIN_VALUE) {
                row.addView(icon(signalIcon(network.rssi), 18), iconParams(18));
            }
        }
        if (!current) row.setOnClickListener(view -> join(network));
        list.addView(row, rowParams());
    }

    /** The Wi-Fi bars drawable for an RSSI (WifiShell decides how many bars). */
    private static int signalIcon(int rssi) {
        switch (WifiShell.signalLevel(rssi)) {
            case 4: return R.drawable.wifi_4;
            case 3: return R.drawable.wifi_3;
            case 2: return R.drawable.wifi_2;
            default: return R.drawable.wifi_1;
        }
    }

    /** Joins a tapped network: directly, with its saved password, after asking, or via system settings. */
    private void join(Network network) {
        if (joining.contains(network.ssid)) return;
        switch (network.security) {
            case "eap":
                host.openWifiSettings(); // enterprise sign-in needs the system screen
                return;
            case "open":
            case "owe":
                connect(network.ssid, network.security, null);
                return;
            default:
                if (network.saved) {
                    readSavedPassword(network.ssid, password -> {
                        if (password != null) {
                            connect(network.ssid, network.security, password);
                        } else {
                            askPassword(network.ssid, network.security);
                        }
                    });
                } else {
                    askPassword(network.ssid, network.security);
                }
        }
    }

    /** Runs connect-network through root, shows "Connecting..." and re-reads after a few seconds. */
    private void connect(String ssid, String security, String password) {
        joining.add(ssid);
        renderWifi();
        String command = WifiShell.connectCommand(ssid, security, password);
        RootShell.run(command, (success, output) -> {
            if (!success) {
                joining.remove(ssid);
                Toast.makeText(context, context.getString(R.string.selector_join_failed, ssid),
                        Toast.LENGTH_SHORT).show();
                renderWifi();
                return;
            }
            handler.postDelayed(() -> {
                joining.remove(ssid);
                if (open && kind == WIFI) readWifi(false);
            }, CONNECT_SETTLE_MS);
        });
    }

    private interface PasswordCallback {
        void onPassword(String password);
    }

    /**
     * The saved password for {@code ssid} from Android's Wi-Fi store (root), or null (none,
     * raw-key or unreadable). Only the matching entry is kept, and only for the connect call.
     */
    private void readSavedPassword(String ssid, PasswordCallback callback) {
        RootShell.run("cat /data/misc/apexdata/com.android.wifi/WifiConfigStore.xml 2>/dev/null"
                + " || cat /data/misc/wifi/WifiConfigStore.xml", (success, output) -> {
            callback.onPassword(success ? findPassword(output, ssid) : null);
        });
    }

    /** The quoted passphrase saved for ssid in a WifiConfigStore.xml text, or null. */
    private static String findPassword(String xml, String ssid) {
        try {
            XmlPullParser parser = Xml.newPullParser();
            parser.setInput(new StringReader(xml));
            String networkSsid = null;
            String networkKey = null;
            for (int event = parser.getEventType(); event != XmlPullParser.END_DOCUMENT; event = parser.next()) {
                if (event == XmlPullParser.START_TAG) {
                    if ("Network".equals(parser.getName())) {
                        networkSsid = null;
                        networkKey = null;
                    } else if ("string".equals(parser.getName())) {
                        String name = parser.getAttributeValue(null, "name");
                        if ("SSID".equals(name)) {
                            networkSsid = parser.nextText();
                        } else if ("PreSharedKey".equals(name)) {
                            networkKey = parser.nextText();
                        }
                    }
                } else if (event == XmlPullParser.END_TAG && "Network".equals(parser.getName())) {
                    if (quoted(networkSsid) && ssid.equals(unquote(networkSsid)) && quoted(networkKey)) {
                        return unquote(networkKey);
                    }
                }
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** True if value is wrapped in double quotes. */
    private static boolean quoted(String value) {
        return value != null && value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"");
    }

    /** value without its surrounding double quotes. */
    private static String unquote(String value) {
        return value.substring(1, value.length() - 1);
    }

    /** Inline password prompt in place of the list: field, Cancel, Join. */
    private void askPassword(String ssid, String security) {
        passwordFor = ssid;
        passwordSecurity = security;
        list.removeAllViews();
        TextView prompt = text(context.getString(R.string.selector_password_title, ssid), 15, Color.WHITE, true);
        prompt.setSingleLine(false);
        prompt.setMaxLines(2);
        prompt.setPadding(scale.px(4), scale.px(6), scale.px(4), scale.px(12));
        list.addView(prompt);

        EditText field = new EditText(context);
        field.setHint(R.string.selector_password_hint);
        field.setHintTextColor(SECONDARY);
        field.setTextColor(Color.WHITE);
        field.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale.px(16));
        field.setSingleLine(true);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setImeOptions(EditorInfo.IME_ACTION_GO);
        field.setPadding(scale.px(14), 0, scale.px(14), 0);
        field.setBackground(rounded(0x26FFFFFF, 12));
        list.addView(field, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scale.px(46)));

        LinearLayout buttons = new LinearLayout(context);
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        buttons.setPadding(0, scale.px(14), 0, 0);
        TextView cancel = text(context.getString(R.string.selector_cancel), 16, Color.WHITE, false);
        cancel.setPadding(scale.px(14), scale.px(8), scale.px(14), scale.px(8));
        TextView join = text(context.getString(R.string.selector_join), 16, ACCENT, true);
        join.setPadding(scale.px(14), scale.px(8), scale.px(4), scale.px(8));
        buttons.addView(cancel);
        buttons.addView(join);
        list.addView(buttons);

        Runnable submit = () -> {
            String password = field.getText().toString();
            if (password.length() < 8) {
                field.setError(context.getString(R.string.selector_password_short));
                return;
            }
            hideKeyboard();
            passwordFor = null;
            connect(ssid, passwordSecurity, password);
        };
        join.setOnClickListener(view -> submit.run());
        field.setOnEditorActionListener((view, actionId, event) -> {
            submit.run();
            return true;
        });
        cancel.setOnClickListener(view -> {
            hideKeyboard();
            passwordFor = null;
            renderWifi();
        });
        field.requestFocus();
        field.post(() -> {
            InputMethodManager input = context.getSystemService(InputMethodManager.class);
            if (input != null) input.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT);
        });
    }

    // ---- Bluetooth ----

    /** True if Luna may see and pair Bluetooth devices (always below Android 12). */
    private boolean hasBluetoothPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true;
        return context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
                && context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
    }

    /** Grants permissions via root if needed, then reads connected devices and starts discovery. */
    private void loadBluetooth() {
        if (bluetooth == null) return;
        if (!hasBluetoothPermission()) {
            String pkg = context.getPackageName();
            RootShell.run("pm grant " + pkg + " android.permission.BLUETOOTH_CONNECT; pm grant " + pkg
                    + " android.permission.BLUETOOTH_SCAN", (success, output) -> {
                if (!open || kind != BLUETOOTH) return;
                if (hasBluetoothPermission()) loadBluetooth(); else renderBluetooth();
            });
            return;
        }
        registerBluetooth();
        for (int profile : profiles()) {
            try {
                bluetooth.getProfileProxy(context, new BluetoothProfile.ServiceListener() {
                    @Override public void onServiceConnected(int which, BluetoothProfile proxy) {
                        if (!open) {
                            bluetooth.closeProfileProxy(which, proxy);
                            return;
                        }
                        proxies.put(which, proxy);
                        try {
                            for (BluetoothDevice device : proxy.getConnectedDevices()) {
                                connectedAddresses.add(device.getAddress());
                            }
                        } catch (SecurityException ignored) { }
                        renderBluetooth();
                    }

                    @Override public void onServiceDisconnected(int which) {
                        proxies.remove(which);
                    }
                }, profile);
            } catch (RuntimeException ignored) { }
        }
        try {
            discovering = bluetooth.startDiscovery();
        } catch (SecurityException e) {
            discovering = false;
        }
        renderBluetooth();
    }

    /** Bluetooth audio profiles whose connected devices count as "Connected". */
    private static int[] profiles() {
        List<Integer> list = new ArrayList<>();
        list.add(BluetoothProfile.A2DP);
        list.add(BluetoothProfile.HEADSET);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) list.add(BluetoothProfile.HEARING_AID);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) list.add(BluetoothProfile.LE_AUDIO);
        int[] out = new int[list.size()];
        for (int index = 0; index < out.length; index++) out[index] = list.get(index);
        return out;
    }

    /** Starts listening for found devices, pairing and connection changes. */
    private void registerBluetooth() {
        if (receiverRegistered) return;
        AirPods.addListener(airPodsListener);
        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_FOUND);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_ACL_CONNECTED);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.registerReceiver(bluetoothReceiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(bluetoothReceiver, filter);
        }
        receiverRegistered = true;
    }

    /** Stops discovery, broadcasts and profile proxies. */
    @SuppressLint("MissingPermission") // checked in hasBluetoothPermission
    private void stopBluetooth() {
        AirPods.removeListener(airPodsListener);
        if (receiverRegistered) {
            context.unregisterReceiver(bluetoothReceiver);
            receiverRegistered = false;
        }
        if (bluetooth != null) {
            if (discovering && hasBluetoothPermission()) {
                try {
                    bluetooth.cancelDiscovery();
                } catch (SecurityException ignored) { }
            }
            for (Map.Entry<Integer, BluetoothProfile> entry : proxies.entrySet()) {
                bluetooth.closeProfileProxy(entry.getKey(), entry.getValue());
            }
        }
        proxies.clear();
        discovering = false;
    }

    /** Rebuilds the Bluetooth list: My Devices with their state, then Other Devices (or a message). */
    @SuppressLint("MissingPermission") // checked in hasBluetoothPermission
    private void renderBluetooth() {
        list.removeAllViews();
        if (!host.isBluetoothOn()) {
            addMessage(context.getString(R.string.selector_bt_off), null);
            return;
        }
        if (bluetooth == null) return;
        if (!hasBluetoothPermission()) {
            addMessage(context.getString(R.string.selector_bt_permission), this::requestBluetoothPermission);
            return;
        }
        List<BluetoothDevice> paired = new ArrayList<>();
        try {
            paired.addAll(bluetooth.getBondedDevices());
        } catch (SecurityException ignored) { }
        paired.sort((a, b) -> String.valueOf(deviceName(a)).compareToIgnoreCase(String.valueOf(deviceName(b))));
        addHeader(context.getString(R.string.selector_my_devices), false);
        if (paired.isEmpty()) addMessage(context.getString(R.string.selector_no_devices), null);
        Set<String> pairedAddresses = new HashSet<>();
        for (BluetoothDevice device : paired) {
            pairedAddresses.add(device.getAddress());
            boolean connected = connectedAddresses.contains(device.getAddress());
            addDeviceRow(device, context.getString(connected ? R.string.selector_connected
                    : R.string.selector_not_connected), connected, view -> host.openBluetoothSettings());
            if (device.getAddress().equals(AirPods.getAddress())) addNoiseModes();
        }
        addHeader(context.getString(R.string.selector_other_devices), discovering);
        int others = 0;
        for (BluetoothDevice device : found.values()) {
            if (pairedAddresses.contains(device.getAddress())) continue;
            others++;
            boolean bonding = bondState(device) == BluetoothDevice.BOND_BONDING;
            addDeviceRow(device, bonding ? context.getString(R.string.selector_pairing) : null, false,
                    view -> pair(device));
        }
        if (others == 0 && !discovering) addMessage(context.getString(R.string.selector_no_devices), null);
    }

    /** The AirPods' noise control, the current mode checked; nothing if it can't be reached. */
    private void addNoiseModes() {
        NoiseMode current = AirPods.getNoiseMode();
        if (current == null) return;
        for (NoiseMode mode : NoiseMode.values()) {
            LinearLayout row = baseRow();
            TextView label = text(context.getString(noiseModeName(mode)), 15, Color.WHITE, mode == current);
            label.setPadding(scale.px(28), 0, scale.px(8), 0);
            row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (mode == current) {
                ImageView check = icon(R.drawable.ic_menu_check, 16);
                check.setImageTintList(ColorStateList.valueOf(ACCENT));
                row.addView(check, new LinearLayout.LayoutParams(scale.px(16), scale.px(16)));
            }
            row.setSelected(mode == current);
            row.setOnClickListener(view -> AirPods.setNoiseMode(mode)); // the AirPods confirm it, then the check moves
            list.addView(row, rowParams());
        }
    }

    /** The name of a noise control mode. */
    private static int noiseModeName(NoiseMode mode) {
        switch (mode) {
            case NOISE_CANCELLATION: return R.string.airpods_noise_cancellation;
            case TRANSPARENCY: return R.string.airpods_transparency;
            case ADAPTIVE: return R.string.airpods_adaptive;
            default: return R.string.control_off;
        }
    }

    /** One device row: Bluetooth glyph (blue when connected), name and status. */
    private void addDeviceRow(BluetoothDevice device, String status, boolean connected,
                              View.OnClickListener onClick) {
        LinearLayout row = baseRow();
        ImageView glyph = icon(R.drawable.ic_bluetooth_on, 18);
        if (connected) glyph.setImageTintList(ColorStateList.valueOf(ACCENT));
        row.addView(glyph, new LinearLayout.LayoutParams(scale.px(18), scale.px(18)));
        String name = deviceName(device);
        TextView label = text(name != null ? name : device.getAddress(), 16, Color.WHITE, connected);
        label.setPadding(scale.px(10), 0, scale.px(8), 0);
        row.addView(label, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (status != null) row.addView(text(status, 13, SECONDARY, false));
        row.setOnClickListener(onClick);
        list.addView(row, rowParams());
    }

    /** Starts pairing; over other apps the panel gets out of the way of the system's pairing dialog. */
    @SuppressLint("MissingPermission") // checked in hasBluetoothPermission
    private void pair(BluetoothDevice device) {
        if (!hasBluetoothPermission()) return;
        try {
            if (discovering) bluetooth.cancelDiscovery();
            device.createBond();
        } catch (SecurityException ignored) { }
        if (overApps) {
            host.closeControlCenter();
        } else {
            renderBluetooth();
        }
    }

    /** The device's name, or null when unknown or not permitted. */
    @SuppressLint("MissingPermission")
    private String deviceName(BluetoothDevice device) {
        try {
            String name = device.getName();
            return TextUtils.isEmpty(name) ? null : name;
        } catch (SecurityException e) {
            return null;
        }
    }

    /** The device's pairing state (BOND_NONE when not permitted). */
    @SuppressLint("MissingPermission")
    private int bondState(BluetoothDevice device) {
        try {
            return device.getBondState();
        } catch (SecurityException e) {
            return BluetoothDevice.BOND_NONE;
        }
    }

    /** Without root: the system permission prompt (home screen) or Luna's app settings. */
    private void requestBluetoothPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return;
        if (context instanceof Activity) {
            ((Activity) context).requestPermissions(new String[] {
                    Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN }, 0);
            return;
        }
        Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + context.getPackageName())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            context.startActivity(intent);
        } catch (RuntimeException ignored) { }
        host.closeControlCenter();
    }

    // ---- Views ----

    /** Creates the panel: header with switch, scrolling list and settings footer. */
    private void build() {
        panel = new FrameLayout(context);
        float radius = scale.px(RADIUS);
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, opaque
                ? new int[] { 0xF2343438, 0xF5242426 }
                : new int[] { context.getColor(R.color.control_glass_top), context.getColor(R.color.control_glass_bottom) });
        background.setCornerRadius(radius);
        background.setStroke(Math.max(1, scale.dp(1)), 0x2EFFFFFF);
        panel.setBackground(background);
        panel.setClickable(true); // taps inside never reach the control center's blank-space close
        if (decorator != null) decorator.decorate(panel, radius);

        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        int pad = scale.px(20);
        column.setPadding(pad, pad, pad, scale.px(12));
        panel.addView(column, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout header = new LinearLayout(context);
        header.setGravity(Gravity.CENTER_VERTICAL);
        title = text("", 22, Color.WHITE, true);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        toggle = new IosSwitch(context);
        toggle.setListener(on -> {
            if (kind == WIFI) host.setWifiOn(on); else host.setBluetoothOn(on);
        });
        header.addView(toggle);
        column.addView(header, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scale.px(44)));

        ScrollView scroll = new ScrollView(context);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(list);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        scrollParams.topMargin = scale.px(8);
        column.addView(scroll, scrollParams);

        footer = text("", 15, SECONDARY, false);
        footer.setGravity(Gravity.CENTER_VERTICAL);
        footer.setPadding(scale.px(4), 0, 0, 0);
        footer.setOnClickListener(view -> {
            if (kind == WIFI) host.openWifiSettings(); else host.openBluetoothSettings();
        });
        column.addView(footer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scale.px(40)));

        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                scale.controlPanelWidth(), scale.controlPanelHeight());
        params.setMarginStart(leftPx());
        params.leftMargin = leftPx();
        params.topMargin = scale.controlPanelTop();
        panel.setVisibility(View.GONE);
        root.addView(panel, params);
    }

    /** The panel's left edge: the module column's left, plus a phone's spare width beside the canvas. */
    private int leftPx() {
        return scale.controlPanelLeft() + scale.extraWidthPx();
    }

    /** An empty tappable list row with a rounded pressed highlight. */
    private LinearLayout baseRow() {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(scale.px(6), 0, scale.px(6), 0);
        row.setClickable(true);
        row.setBackground(pressedBackground());
        return row;
    }

    /** A transparent background that shows a light rounded highlight while pressed. */
    private android.graphics.drawable.StateListDrawable pressedBackground() {
        android.graphics.drawable.StateListDrawable states = new android.graphics.drawable.StateListDrawable();
        states.addState(new int[] { android.R.attr.state_pressed }, rounded(0x26FFFFFF, 12));
        states.addState(new int[0], new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        return states;
    }

    /** Full-width, fixed-height layout params for a list row. */
    private LinearLayout.LayoutParams rowParams() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, scale.px(ROW_HEIGHT));
    }

    /** A small caps section header, with "Searching..." on the right while busy. */
    private void addHeader(String label, boolean busy) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.BOTTOM);
        row.setPadding(scale.px(6), scale.px(14), scale.px(6), scale.px(6));
        TextView header = text(label.toUpperCase(Locale.getDefault()), 12, SECONDARY, true);
        row.addView(header, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        if (busy) row.addView(text(context.getString(R.string.selector_searching), 12, SECONDARY, false));
        list.addView(row);
    }

    /** A grey message line; blue and tappable when onClick is given. */
    private void addMessage(String message, Runnable onClick) {
        TextView view = text(message, 14, SECONDARY, false);
        view.setSingleLine(false);
        view.setMaxLines(3);
        view.setPadding(scale.px(6), scale.px(12), scale.px(6), scale.px(12));
        if (onClick != null) {
            view.setTextColor(ACCENT);
            view.setOnClickListener(v -> onClick.run());
        }
        list.addView(view);
    }

    /** A white-tinted icon view. */
    private ImageView icon(int res, float sizeDesign) {
        ImageView view = new ImageView(context);
        view.setImageResource(res);
        view.setImageTintList(ColorStateList.valueOf(Color.WHITE));
        return view;
    }

    /** Square layout params with a small leading gap, for trailing row icons. */
    private LinearLayout.LayoutParams iconParams(float sizeDesign) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(scale.px(sizeDesign), scale.px(sizeDesign));
        params.setMarginStart(scale.px(8));
        return params;
    }

    /** A single-line Inter text view in design units. */
    private TextView text(CharSequence value, float sizeDesign, int color, boolean bold) {
        TextView view = new TextView(context);
        view.setText(value);
        view.setTextColor(color);
        view.setTextSize(TypedValue.COMPLEX_UNIT_PX, scale.px(sizeDesign));
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setTypeface(context.getResources().getFont(R.font.inter), bold ? Typeface.BOLD : Typeface.NORMAL);
        }
        return view;
    }

    /** A rounded rectangle of one colour, radius in design units. */
    private GradientDrawable rounded(int color, float radiusDesign) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(scale.px(radiusDesign));
        return shape;
    }

    /** Hides the on-screen keyboard (after the password prompt). */
    private void hideKeyboard() {
        InputMethodManager input = context.getSystemService(InputMethodManager.class);
        if (input != null && panel != null) input.hideSoftInputFromWindow(panel.getWindowToken(), 0);
    }
}
