package io.github.focus098xdd.luna;

import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.util.AttributeSet;
import android.view.View;

public class BatteryWifiView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF ring = new RectF();
    private int batteryLevel = 100;
    private Drawable wifiIcon;
    private float designScale = 1f;

    public BatteryWifiView(Context context) {
        super(context);
        refresh();
    }

    public BatteryWifiView(Context context, AttributeSet attrs) {
        super(context, attrs);
        refresh();
    }

    public void refresh() {
        Intent battery = getContext().registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        if (battery != null) {
            int level = battery.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = battery.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            if (level >= 0 && scale > 0) batteryLevel = Math.round(level * 100f / scale);
        }

        ConnectivityManager cm = (ConnectivityManager) getContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        Network active = cm == null ? null : cm.getActiveNetwork();
        NetworkCapabilities caps = active == null || cm == null ? null : cm.getNetworkCapabilities(active);
        boolean wifiConnected = caps != null && caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI);

        int wifiIconId = R.drawable.wifi_error;
        if (wifiConnected) {
            int rssi = -100;
            try {
                WifiManager wifiManager = (WifiManager) getContext().getApplicationContext().getSystemService(Context.WIFI_SERVICE);
                WifiInfo info = wifiManager == null ? null : wifiManager.getConnectionInfo();
                if (info != null) rssi = info.getRssi();
            } catch (SecurityException ignored) { }
            if (rssi >= -55) wifiIconId = R.drawable.wifi_4;
            else if (rssi >= -67) wifiIconId = R.drawable.wifi_3;
            else if (rssi >= -75) wifiIconId = R.drawable.wifi_2;
            else wifiIconId = R.drawable.wifi_1;
        }
        wifiIcon = getContext().getDrawable(wifiIconId);
        invalidate();
    }

    public void setDesignScale(float scale) {
        designScale = scale;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = dp(29) * designScale;
        float radius = Math.min(getWidth() * .45f, dp(21) * designScale);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(3) * designScale);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setColor(0x66FFFFFF);
        ring.set(cx - radius, cy - radius, cx + radius, cy + radius);
        canvas.drawArc(ring, 135, 270, false, paint);
        paint.setColor(0xFFF4F4F4);
        canvas.drawArc(ring, 135, 270 * batteryLevel / 100f, false, paint);

        if (wifiIcon != null) {
            int iconSize = Math.round(dp(16) * designScale);
            wifiIcon.setBounds(Math.round(cx - iconSize / 2f), Math.round(cy - iconSize / 2f),
                    Math.round(cx + iconSize / 2f), Math.round(cy + iconSize / 2f));
            wifiIcon.draw(canvas);
        }

        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xFFF4F4F4);
        paint.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
        paint.setTextSize(dp(8) * designScale);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText(String.valueOf(batteryLevel), cx, dp(47) * designScale, paint);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}
