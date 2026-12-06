package io.github.focus098xdd.luna.home;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.util.AttributeSet;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import io.github.focus098xdd.luna.R;

/**
 * Battery + Wi-Fi status widget. Draws a radial battery ring behind its children (Wi-Fi icon
 * and percentage text, declared in home_screen.xml) and keeps all three current: battery via
 * ACTION_BATTERY_CHANGED, Wi-Fi via a default-network callback (connect / disconnect) plus
 * RSSI_CHANGED_ACTION (signal bars), all while attached to a window.
 */
public class BatteryWifiView extends FrameLayout {
    // Ring geometry as fractions of the widget size (drawn at 68 design units; ratios from a 90 box, radius 30, stroke 4).
    private static final float RING_RADIUS = 30f / 90f;
    private static final float RING_STROKE = 4f / 90f;
    private static final float RING_START_ANGLE = 135f;
    private static final float RING_SWEEP = 270f;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ringBounds = new RectF();
    private ImageView wifiIcon;
    private TextView batteryText;
    private int batteryLevel = -1;
    private boolean charging;
    private int wifiIconRes;
    private boolean receiverRegistered;
    private ConnectivityManager.NetworkCallback networkCallback;
    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            if (Intent.ACTION_BATTERY_CHANGED.equals(intent.getAction())) {
                updateBattery(intent);
            } else {
                updateWifi();
            }
        }
    };

    /** Code constructor. */
    public BatteryWifiView(Context context) {
        super(context);
        init();
    }

    /** Inflation constructor. */
    public BatteryWifiView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    /** Enables drawing and sets up the rounded ring stroke. */
    private void init() {
        setWillNotDraw(false);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
    }

    /** Draws the 270-degree track and the battery fill (green while charging). */
    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.min(getWidth(), getHeight());
        float radius = size * RING_RADIUS;
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        ringBounds.set(cx - radius, cy - radius, cx + radius, cy + radius);
        ringPaint.setStrokeWidth(size * RING_STROKE);

        ringPaint.setColor(getContext().getColor(R.color.home_battery_track));
        canvas.drawArc(ringBounds, RING_START_ANGLE, RING_SWEEP, false, ringPaint);
        if (batteryLevel > 0) {
            ringPaint.setColor(getContext().getColor(
                    charging ? R.color.home_battery_charging : R.color.home_battery_fill));
            canvas.drawArc(ringBounds, RING_START_ANGLE, RING_SWEEP * batteryLevel / 100f, false, ringPaint);
        }
    }

    /** Finds the Wi-Fi icon and percentage views and shows the current state. */
    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        wifiIcon = findViewById(R.id.wifi_icon);
        batteryText = findViewById(R.id.battery_level);
        refresh();
    }

    /** Re-reads battery and Wi-Fi (on resume). */
    public void refresh() {
        updateBattery(getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
        updateWifi();
    }

    /** Shows the Wi-Fi icon for the current connection and signal. */
    private void updateWifi() {
        int res = currentWifiIcon();
        if (res == wifiIconRes || wifiIcon == null) return;
        wifiIconRes = res;
        wifiIcon.setImageResource(res);
    }

    /** The Wi-Fi drawable for the active network: error when not on Wi-Fi, else 1 to 4 bars. */
    private int currentWifiIcon() {
        ConnectivityManager cm = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        Network active = cm == null ? null : cm.getActiveNetwork();
        NetworkCapabilities caps = active == null ? null : cm.getNetworkCapabilities(active);
        if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) return R.drawable.wifi_error;

        int rssi = -100;
        try {
            WifiManager wifiManager = (WifiManager) getContext().getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wifiManager == null ? null : wifiManager.getConnectionInfo();
            if (info != null) rssi = info.getRssi();
        } catch (SecurityException ignored) { }
        if (rssi >= -55) return R.drawable.wifi_4;
        if (rssi >= -67) return R.drawable.wifi_3;
        if (rssi >= -75) return R.drawable.wifi_2;
        return R.drawable.wifi_1;
    }

    /** Starts listening to battery, Wi-Fi state and signal, and network changes. */
    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (receiverRegistered) return;

        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(WifiManager.RSSI_CHANGED_ACTION);
        filter.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
        Intent sticky;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sticky = getContext().registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            sticky = getContext().registerReceiver(statusReceiver, filter);
        }
        receiverRegistered = true;
        if (sticky != null && Intent.ACTION_BATTERY_CHANGED.equals(sticky.getAction())) {
            updateBattery(sticky);
        }
        registerNetworkCallback();
        updateWifi();
    }

    /** Stops every listener started when attached. */
    @Override protected void onDetachedFromWindow() {
        if (receiverRegistered) {
            getContext().unregisterReceiver(statusReceiver);
            receiverRegistered = false;
        }
        unregisterNetworkCallback();
        super.onDetachedFromWindow();
    }

    /** Connect, disconnect and capability changes arrive on a binder thread; re-read on main. */
    private void registerNetworkCallback() {
        ConnectivityManager cm = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null || networkCallback != null) return;
        networkCallback = new ConnectivityManager.NetworkCallback() {
            @Override public void onAvailable(Network network) {
                post(BatteryWifiView.this::updateWifi);
            }

            @Override public void onLost(Network network) {
                post(BatteryWifiView.this::updateWifi);
            }

            @Override public void onCapabilitiesChanged(Network network, NetworkCapabilities caps) {
                post(BatteryWifiView.this::updateWifi);
            }
        };
        try {
            cm.registerDefaultNetworkCallback(networkCallback);
        } catch (RuntimeException e) {
            networkCallback = null; // e.g. too many callbacks; onResume refresh still works
        }
    }

    /** Stops listening to network changes. */
    private void unregisterNetworkCallback() {
        if (networkCallback == null) return;
        ConnectivityManager cm = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        try {
            if (cm != null) cm.unregisterNetworkCallback(networkCallback);
        } catch (IllegalArgumentException ignored) { }
        networkCallback = null;
    }

    /** Reads level and charging state from a battery broadcast and redraws if they changed. */
    private void updateBattery(Intent battery) {
        if (battery == null) return;
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level < 0 || scale <= 0) return;

        int status = battery.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        boolean updatedCharging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        int updatedLevel = Math.round(level * 100f / scale);
        if (updatedLevel == batteryLevel && updatedCharging == charging) return;
        batteryLevel = updatedLevel;
        charging = updatedCharging;
        if (batteryText != null) batteryText.setText(String.valueOf(batteryLevel));
        setContentDescription(getResources().getString(R.string.home_battery_level, batteryLevel));
        invalidate();
    }
}
