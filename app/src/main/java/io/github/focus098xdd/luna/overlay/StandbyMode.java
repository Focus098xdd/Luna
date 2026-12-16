package io.github.focus098xdd.luna.overlay;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.accessibilityservice.AccessibilityService;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;

import io.github.focus098xdd.luna.R;

/** A customizable charging screen shown on the lock screen in landscape orientation. */
public final class StandbyMode {
    public static final String PREFS = "standby_mode";
    public static final String KEY_ENABLED = "enabled";
    public static final String KEY_SHOW_DATE = "show_date";
    public static final String KEY_SHOW_BATTERY = "show_battery";
    public static final String KEY_LARGE_CLOCK = "large_clock";
    public static final String KEY_CLOCK_COLOR = "clock_color";
    public static final int[] CLOCK_COLORS = {
            0xFFF5C16C, 0xFF64D2FF, 0xFFFF6961, 0xFFBF9AF7, 0xFFFFFFFF
    };

    private final AccessibilityService service;
    private final WindowManager windowManager;
    private final SharedPreferences prefs;
    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            refreshState();
        }
    };
    private FrameLayout overlay;
    private TextClock clock;
    private TextView date;
    private TextView battery;
    private boolean registered;

    /** Standby mode preference store. */
    public static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Whether automatic Standby mode is enabled. */
    public static boolean isEnabled(Context context) {
        return prefs(context).getBoolean(KEY_ENABLED, false);
    }

    /** Saves whether automatic Standby mode is enabled. */
    public static void setEnabled(Context context, boolean enabled) {
        prefs(context).edit().putBoolean(KEY_ENABLED, enabled).apply();
    }

    /** Creates the standby screen manager. */
    public StandbyMode(AccessibilityService service, WindowManager windowManager) {
        this.service = service;
        this.windowManager = windowManager;
        prefs = prefs(service);
    }

    /** Starts watching charging, screen and keyguard state. */
    public void start() {
        if (!registered) {
            IntentFilter filter = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
            filter.addAction(Intent.ACTION_POWER_DISCONNECTED);
            filter.addAction(Intent.ACTION_SCREEN_ON);
            filter.addAction(Intent.ACTION_SCREEN_OFF);
            filter.addAction(Intent.ACTION_USER_PRESENT);
            filter.addAction(Intent.ACTION_BATTERY_CHANGED);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                service.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                service.registerReceiver(receiver, filter);
            }
            registered = true;
        }
        refreshState();
    }

    /** Stops listening and removes the overlay. */
    public void stop() {
        if (registered) {
            service.unregisterReceiver(receiver);
            registered = false;
        }
        removeOverlay();
    }

    /** Re-checks Standby after an app or lock-screen transition. */
    public void onWindowChanged() {
        refreshState();
    }

    /** Re-evaluates the trigger after a display rotation or a settings change. */
    public void refreshState() {
        boolean show = isEnabled(service) && isCharging() && isLandscape() && isKeyguardLocked();
        if (show) showOverlay(); else removeOverlay();
        if (show) updateContent();
    }

    /** Whether the device is currently plugged in and charging or full. */
    private boolean isCharging() {
        Intent batteryState = service.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (batteryState == null) return false;
        int plugged = batteryState.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0);
        int status = batteryState.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        return plugged != 0 && (status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL);
    }

    /** Whether the display is in landscape orientation. */
    private boolean isLandscape() {
        return service.getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
    }

    /** Whether Android is showing the lock screen. */
    private boolean isKeyguardLocked() {
        android.app.KeyguardManager keyguard = service.getSystemService(android.app.KeyguardManager.class);
        return keyguard != null && keyguard.isKeyguardLocked();
    }

    /** Adds the non-touchable full-screen clock overlay. */
    private void showOverlay() {
        if (overlay != null) return;
        overlay = new FrameLayout(service);
        overlay.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[] { 0xFF111216, 0xFF050506 }));
        LinearLayout content = new LinearLayout(service);
        content.setGravity(Gravity.CENTER);
        content.setOrientation(LinearLayout.VERTICAL);

        clock = new TextClock(service);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("HH:mm");
        clock.setTextColor(clockColor());
        clock.setGravity(Gravity.CENTER);
        clock.setIncludeFontPadding(false);
        content.addView(clock, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        date = new TextView(service);
        date.setTextColor(0xCCFFFFFF);
        date.setTextSize(24);
        date.setGravity(Gravity.CENTER);
        date.setPadding(0, dp(18), 0, 0);
        content.addView(date);

        battery = new TextView(service);
        battery.setTextColor(0x99FFFFFF);
        battery.setTextSize(16);
        battery.setGravity(Gravity.CENTER);
        battery.setPadding(0, dp(18), 0, 0);
        content.addView(battery);

        FrameLayout.LayoutParams contentParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        overlay.addView(content, contentParams);

        int flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED;
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        try {
            windowManager.addView(overlay, params);
        } catch (WindowManager.BadTokenException | IllegalStateException ignored) {
            overlay = null;
            clock = null;
            date = null;
            battery = null;
        }
    }

    /** Updates the clock appearance and optional date and battery lines. */
    private void updateContent() {
        if (overlay == null || clock == null) return;
        clock.setTextSize(prefs.getBoolean(KEY_LARGE_CLOCK, true) ? 112 : 84);
        clock.setTextColor(clockColor());
        date.setVisibility(prefs.getBoolean(KEY_SHOW_DATE, true) ? View.VISIBLE : View.GONE);
        date.setTextColor(clockColor());
        date.setText(android.text.format.DateFormat.format("EEEE, MMMM d", System.currentTimeMillis()));
        battery.setVisibility(prefs.getBoolean(KEY_SHOW_BATTERY, true) ? View.VISIBLE : View.GONE);
        battery.setTextColor(clockColor());
        Intent state = service.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        int level = state == null ? -1 : state.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = state == null ? 100 : state.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
        int percent = level < 0 || scale <= 0 ? -1 : Math.round(level * 100f / scale);
        battery.setText(percent < 0 ? "" : service.getString(R.string.standby_battery, percent));
    }

    /** Removes the standby window if it is showing. */
    private void removeOverlay() {
        if (overlay != null && overlay.isAttachedToWindow()) {
            windowManager.removeViewImmediate(overlay);
        }
        overlay = null;
        clock = null;
        date = null;
        battery = null;
    }

    /** The currently selected clock colour. */
    private int clockColor() {
        int selected = prefs.getInt(KEY_CLOCK_COLOR, 0);
        return CLOCK_COLORS[Math.max(0, Math.min(CLOCK_COLORS.length - 1, selected))];
    }

    /** Converts dp to pixels. */
    private int dp(float value) {
        return Math.round(value * service.getResources().getDisplayMetrics().density);
    }
}
