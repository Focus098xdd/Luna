package io.github.focus098xdd.luna.home;

import android.Manifest;
import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.AttributeSet;
import android.widget.ImageView;

import io.github.focus098xdd.luna.R;

/** Shows the Bluetooth mark beside the clock while at least one Bluetooth profile is connected. */
public final class BluetoothStatusIcon extends ImageView {
    private boolean receiverRegistered;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable delayedRefresh = this::refreshStatus;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                handler.removeCallbacks(delayedRefresh);
                setConnected(true);
            } else if (BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
                int state = intent.getIntExtra(BluetoothAdapter.EXTRA_CONNECTION_STATE,
                        BluetoothAdapter.STATE_DISCONNECTED);
                if (state == BluetoothAdapter.STATE_CONNECTED) {
                    handler.removeCallbacks(delayedRefresh);
                    setConnected(true);
                } else {
                    scheduleRefresh();
                }
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                scheduleRefresh();
            } else if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)
                    && intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    == BluetoothAdapter.STATE_OFF) {
                handler.removeCallbacks(delayedRefresh);
                setConnected(false);
            } else {
                refresh();
            }
        }
    };

    public BluetoothStatusIcon(Context context, AttributeSet attrs) {
        super(context, attrs);
        setImageResource(R.drawable.ic_bluetooth_on);
        setVisibility(GONE);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (!receiverRegistered) {
            IntentFilter filter = new IntentFilter();
            filter.addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_CONNECTED);
            filter.addAction(android.bluetooth.BluetoothDevice.ACTION_ACL_DISCONNECTED);
            filter.addAction(BluetoothAdapter.ACTION_CONNECTION_STATE_CHANGED);
            filter.addAction(BluetoothAdapter.ACTION_STATE_CHANGED);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                getContext().registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                getContext().registerReceiver(receiver, filter);
            }
            receiverRegistered = true;
        }
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        handler.removeCallbacks(delayedRefresh);
        if (receiverRegistered) {
            getContext().unregisterReceiver(receiver);
            receiverRegistered = false;
        }
        super.onDetachedFromWindow();
    }

    /** Rechecks connection state after the activity grants Bluetooth device access. */
    public void refreshStatus() {
        Boolean connected = connectedProfileExists();
        if (connected != null) setConnected(connected);
    }

    private void refresh() {
        refreshStatus();
    }

    /** Give the Bluetooth profile service time to publish its disconnected state. */
    private void scheduleRefresh() {
        handler.removeCallbacks(delayedRefresh);
        handler.postDelayed(delayedRefresh, 700);
    }

    /** Returns null when Android has not granted Bluetooth device access. */
    @SuppressLint("MissingPermission")
    private Boolean connectedProfileExists() {
        BluetoothManager manager = getContext().getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null || !adapter.isEnabled()) return false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && getContext().checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) return null;
        int[] profiles = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                ? new int[] { BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.GATT,
                        BluetoothProfile.HEARING_AID, BluetoothProfile.LE_AUDIO }
                : Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? new int[] { BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.GATT,
                        BluetoothProfile.HEARING_AID }
                : new int[] { BluetoothProfile.A2DP, BluetoothProfile.HEADSET, BluetoothProfile.GATT };
        try {
            for (int profile : profiles) {
                try {
                    if (adapter.getProfileConnectionState(profile) == BluetoothProfile.STATE_CONNECTED) {
                        return true;
                    }
                } catch (IllegalArgumentException ignored) {
                    // This Android build may not expose every profile constant.
                }
            }
            return false;
        } catch (SecurityException ignored) {
            return null;
        }
    }

    private void setConnected(boolean connected) {
        setVisibility(connected ? VISIBLE : GONE);
    }
}
