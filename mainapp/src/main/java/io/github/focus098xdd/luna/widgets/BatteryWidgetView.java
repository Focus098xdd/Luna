package io.github.focus098xdd.luna.widgets;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothDevice;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.BatteryManager;
import android.os.Build;

import com.example.luna.feature.apple.AirPods;
import com.example.luna.feature.apple.AirPodsStatus;
import com.example.luna.feature.apple.PodBattery;

import io.github.focus098xdd.luna.R;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Batteries widget, drawn as Apple's rings. Small: this tablet's ring and percentage.
 * Medium: four rings in a row (the tablet, then Bluetooth devices; unused rings stay grey).
 * Large: a list with names. Bluetooth devices appear once they report a battery level
 * (the system's battery-level broadcast, which needs the Bluetooth permission Luna's
 * control center already asks for); levels are remembered while Luna runs. AirPods show each
 * pod and the case ({@link AirPods}) instead of the one level the system knows.
 */
final class BatteryWidgetView extends WidgetView {
    private static final int GREEN = 0xFF34C759;
    private static final int RED = 0xFFFF3B30;
    /** Hidden but stable system broadcast with a connected Bluetooth device's battery level. */
    private static final String ACTION_BLUETOOTH_BATTERY = "android.bluetooth.device.action.BATTERY_LEVEL_CHANGED";
    private static final String EXTRA_BLUETOOTH_BATTERY = "android.bluetooth.device.extra.BATTERY_LEVEL";
    /** Bluetooth device address -> {name, level}; shared by every battery widget. */
    private static final Map<String, Object[]> bluetooth = new LinkedHashMap<>();

    /** One ring: a device's name, level (0-100) and whether it is charging. */
    private static final class Device {
        final String name;
        final int level;
        final boolean charging;
        final boolean tablet;

        /** A device to draw. */
        Device(String name, int level, boolean charging, boolean tablet) {
            this.name = name;
            this.level = level;
            this.charging = charging;
            this.tablet = tablet;
        }
    }

    private final int cardColor;
    private final int textColor;
    private final int secondaryColor;
    private final int trackColor;
    private final RectF oval = new RectF();
    private final Path path = new Path();
    private int level = -1;
    private boolean charging;
    private boolean registered;
    private final Runnable airPodsListener = this::invalidate;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            onBroadcast(intent);
        }
    };

    /** A batteries widget of the given size. */
    BatteryWidgetView(Context context, WidgetCatalog.Size size) {
        super(context, size);
        cardColor = context.getColor(R.color.widget_card);
        textColor = context.getColor(R.color.widget_text);
        secondaryColor = context.getColor(R.color.widget_secondary);
        trackColor = context.getColor(R.color.widget_selected);
    }

    /** Listens for the tablet's battery and Bluetooth devices' levels. */
    @Override void onStart() {
        if (registered) return;
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(ACTION_BLUETOOTH_BATTERY);
        filter.addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED);
        Intent sticky;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            sticky = getContext().registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            sticky = getContext().registerReceiver(receiver, filter);
        }
        registered = true;
        AirPods.addListener(airPodsListener);
        if (sticky != null) onBroadcast(sticky);
    }

    /** Stops listening. */
    @Override void onStop() {
        if (!registered) return;
        getContext().unregisterReceiver(receiver);
        AirPods.removeListener(airPodsListener);
        registered = false;
    }

    /** Updates the tablet's level, or a Bluetooth device's, and redraws. */
    @SuppressLint("MissingPermission") // getName is guarded by the SecurityException catch
    private void onBroadcast(Intent intent) {
        String action = intent.getAction();
        if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
            int raw = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            level = raw < 0 || scale <= 0 ? -1 : Math.round(raw * 100f / scale);
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                    || (status == BatteryManager.BATTERY_STATUS_FULL
                    && intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0);
        } else {
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (device == null) return;
            int deviceLevel = intent.getIntExtra(EXTRA_BLUETOOTH_BATTERY, -1);
            if (ACTION_BLUETOOTH_BATTERY.equals(action) && deviceLevel >= 0) {
                String name = null;
                try {
                    name = device.getName();
                } catch (SecurityException ignored) { }
                bluetooth.put(device.getAddress(), new Object[] { name == null ? "Bluetooth" : name, deviceLevel });
            } else {
                bluetooth.remove(device.getAddress());
            }
        }
        invalidate();
    }

    /** The tablet first, then the Bluetooth devices that reported a level. */
    private List<Device> devices() {
        List<Device> devices = new ArrayList<>();
        int shown = level < 0 && preview ? 80 : level;
        devices.add(new Device(getContext().getString(R.string.widget_this_tablet), shown, charging, true));
        AirPodsStatus airPods = AirPods.getStatus();
        if (airPods != null) {
            addPod(devices, airPods.getSingle() ? R.string.airpods : R.string.airpods_left, airPods.getLeft());
            addPod(devices, R.string.airpods_right, airPods.getRight());
            addPod(devices, R.string.airpods_case, airPods.getCase());
        } else if (AirPods.getAddress() != null && !bluetooth.containsKey(AirPods.getAddress())) {
            devices.add(new Device(getContext().getString(R.string.airpods), -1, false, false)); // connected, level unknown
        }
        for (Map.Entry<String, Object[]> entry : bluetooth.entrySet()) {
            if (airPods != null && entry.getKey().equals(AirPods.getAddress())) continue;
            devices.add(new Device((String) entry.getValue()[0], (Integer) entry.getValue()[1], false, false));
        }
        return devices;
    }

    /** Adds one AirPods battery, if its level is known. */
    private void addPod(List<Device> devices, int nameRes, PodBattery battery) {
        if (battery == null) return;
        devices.add(new Device(getContext().getString(nameRes), battery.getLevel(), battery.getCharging(), false));
    }

    /** Draws the ring(s) for this size. */
    @Override protected void onDraw(Canvas canvas) {
        fillCard(canvas, cardColor);
        List<Device> devices = devices();
        float width = getWidth();
        float height = getHeight();
        switch (size) {
            case SMALL: {
                Device tablet = devices.get(0);
                drawRing(canvas, tablet, width / 2f, height * 0.40f, 56 * u, 12 * u);
                font(34, textColor, true, Paint.Align.LEFT);
                drawLine(canvas, percent(tablet), 22 * u, height - 24 * u, width - 44 * u);
                break;
            }
            case MEDIUM: {
                float step = width / 4f;
                for (int index = 0; index < 4; index++) {
                    Device device = index < devices.size() ? devices.get(index) : null;
                    float cx = step * (index + 0.5f);
                    drawRing(canvas, device, cx, height * 0.40f, 46 * u, 10 * u);
                    if (device == null) continue;
                    font(26, textColor, true, Paint.Align.CENTER);
                    drawLine(canvas, percent(device), cx, height - 24 * u, step - 10 * u);
                }
                break;
            }
            case LARGE:
            default: {
                float rowHeight = (height - 24 * u) / 5f;
                for (int index = 0; index < 5; index++) {
                    Device device = index < devices.size() ? devices.get(index) : null;
                    float cy = 12 * u + rowHeight * (index + 0.5f);
                    drawRing(canvas, device, 62 * u, cy, 30 * u, 7 * u);
                    if (index > 0) {
                        fill(trackColor);
                        canvas.drawRect(112 * u, cy - rowHeight / 2f, width - 26 * u,
                                cy - rowHeight / 2f + Math.max(1f, u), paint);
                    }
                    if (device == null) continue;
                    font(22, textColor, true, Paint.Align.LEFT);
                    float lift = (text.descent() + text.ascent()) / 2f;
                    drawLine(canvas, device.name, 112 * u, cy - lift, width - 250 * u);
                    font(30, secondaryColor, false, Paint.Align.RIGHT);
                    drawLine(canvas, percent(device), width - 28 * u, cy - (text.descent() + text.ascent()) / 2f,
                            120 * u);
                }
                break;
            }
        }
    }

    /** "85%", or a dash while the level is unknown. */
    private String percent(Device device) {
        return device.level < 0 ? "—" : getContext().getString(R.string.island_percent, device.level);
    }

    /**
     * A battery ring centred on pixel (cx, cy): grey track, the level as a green (red at 20%
     * or less) arc from the top, the device's glyph inside and a bolt in a gap at the top
     * while charging. A null device draws only the track.
     */
    private void drawRing(Canvas canvas, Device device, float cx, float cy, float radius, float thickness) {
        oval.set(cx - radius, cy - radius, cx + radius, cy + radius);
        paint.setShader(null);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(thickness);
        paint.setColor(trackColor);
        canvas.drawCircle(cx, cy, radius, paint);
        if (device == null) return;

        boolean bolt = device.charging;
        // While charging the ring opens at the top to make room for the bolt.
        float gap = bolt ? 22f : 0f;
        if (bolt) {
            fill(cardColor);
            canvas.drawCircle(cx, cy - radius, thickness * 1.15f, paint);
            fill(GREEN);
            drawBolt(canvas, cx, cy - radius, thickness * 1.5f);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(thickness);
        }
        if (device.level > 0) {
            paint.setColor(device.level <= 20 && !device.charging ? RED : GREEN);
            float sweep = (360f - gap * 2f) * Math.min(100, device.level) / 100f;
            canvas.drawArc(oval, -90f + gap, sweep, false, paint);
        }

        if (device.tablet) {
            // A tablet in landscape: rounded outline with a screen inset.
            float halfWidth = radius * 0.40f;
            float halfHeight = radius * 0.29f;
            stroke(textColor, 0f);
            paint.setStrokeWidth(radius * 0.075f);
            oval.set(cx - halfWidth, cy - halfHeight, cx + halfWidth, cy + halfHeight);
            canvas.drawRoundRect(oval, radius * 0.09f, radius * 0.09f, paint);
        } else {
            drawIcon(canvas, R.drawable.ic_bluetooth_on, cx, cy, radius * 0.9f, textColor);
        }
    }

    /** A lightning bolt of the given height (px) centred on (cx, cy), in the paint's colour. */
    private void drawBolt(Canvas canvas, float cx, float cy, float height) {
        float h = height / 2f;
        path.rewind();
        path.moveTo(cx + h * 0.20f, cy - h);
        path.lineTo(cx - h * 0.55f, cy + h * 0.12f);
        path.lineTo(cx - h * 0.05f, cy + h * 0.12f);
        path.lineTo(cx - h * 0.20f, cy + h);
        path.lineTo(cx + h * 0.55f, cy - h * 0.12f);
        path.lineTo(cx + h * 0.05f, cy - h * 0.12f);
        path.close();
        canvas.drawPath(path, paint);
    }
}
