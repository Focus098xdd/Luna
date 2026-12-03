package io.github.focus098xdd.luna;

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

/**
 * Battery + Wi-Fi status widget. Draws a radial battery ring behind its children (Wi-Fi icon
 * and percentage text, declared in home_screen.xml) and keeps all three current.
 */
public class BatteryWifiView extends FrameLayout {
    // Ring geometry as fractions of the widget size (design: 90 box, radius 30, stroke 4).
    private static final float RING_RADIUS = 30f / 90f;
    private static final float RING_STROKE = 4f / 90f;
    private static final float RING_START_ANGLE = 135f;
    private static final float RING_SWEEP = 270f;

    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ringBounds = new RectF();
    private ImageView wifiIcon;
    private TextView batteryText;
    private int batteryLevel = -1;
    private boolean batteryReceiverRegistered;
    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updateBattery(intent);
        }
    };

    public BatteryWifiView(Context context) {
        super(context);
        init();
    }

    public BatteryWifiView(Context context, AttributeSet attrs) {
        super(context, attrs);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeCap(Paint.Cap.ROUND);
    }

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
            ringPaint.setColor(getContext().getColor(R.color.home_battery_fill));
            canvas.drawArc(ringBounds, RING_START_ANGLE, RING_SWEEP * batteryLevel / 100f, false, ringPaint);
        }
    }

    @Override protected void onFinishInflate() {
        super.onFinishInflate();
        wifiIcon = findViewById(R.id.wifi_icon);
        batteryText = findViewById(R.id.battery_level);
        refresh();
    }

    public void refresh() {
        updateBattery(getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED)));
        if (wifiIcon != null) wifiIcon.setImageResource(currentWifiIcon());
    }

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

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (batteryReceiverRegistered) return;

        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        Intent sticky;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sticky = getContext().registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            sticky = getContext().registerReceiver(batteryReceiver, filter);
        }
        batteryReceiverRegistered = true;
        updateBattery(sticky);
    }

    @Override protected void onDetachedFromWindow() {
        if (batteryReceiverRegistered) {
            getContext().unregisterReceiver(batteryReceiver);
            batteryReceiverRegistered = false;
        }
        super.onDetachedFromWindow();
    }

    private void updateBattery(Intent battery) {
        if (battery == null) return;
        int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        if (level < 0 || scale <= 0) return;

        int updatedLevel = Math.round(level * 100f / scale);
        if (updatedLevel == batteryLevel) return;
        batteryLevel = updatedLevel;
        if (batteryText != null) batteryText.setText(String.valueOf(batteryLevel));
        setContentDescription(getResources().getString(R.string.home_battery_level, batteryLevel));
        invalidate();
    }
}
