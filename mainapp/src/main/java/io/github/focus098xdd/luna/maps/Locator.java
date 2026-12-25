package io.github.focus098xdd.luna.maps;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/** Where the device is, from Android itself. */
@SuppressLint("MissingPermission") // every request checks isAllowed first
final class Locator {
    private static final long TIMEOUT_MS = 20_000;

    private final Context context;
    private final LocationManager manager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    /** Ends the running request, or null. */
    private Runnable stop;

    Locator(Context context) {
        this.context = context;
        manager = context.getSystemService(LocationManager.class);
    }

    static boolean isAllowed(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Turn-by-turn directions need the exact position. */
    static boolean isExactAllowed(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** The newest position any app asked for, or null. */
    Location last() {
        if (!isAllowed(context)) return null;
        Location best = null;
        for (String provider : manager.getProviders(true)) {
            try {
                Location at = manager.getLastKnownLocation(provider);
                if (at != null && (best == null || at.getTime() > best.getTime())) best = at;
            } catch (SecurityException ignored) { } // GPS with only approximate location allowed
        }
        return best;
    }

    /** Answers with where the device is: a position of the last minute, else the next one; null if there is none in time. */
    void find(MapsApi.Callback<Location> callback) {
        stop();
        Location last = last();
        if (last != null && System.currentTimeMillis() - last.getTime() < 60_000) {
            callback.onResult(last);
            return;
        }
        Runnable timeout = () -> {
            stop();
            callback.onResult(last);
        };
        boolean asked = request(at -> {
            stop();
            callback.onResult(at);
        }, false);
        Runnable updates = stop;
        stop = () -> {
            updates.run();
            handler.removeCallbacks(timeout);
        };
        handler.postDelayed(timeout, asked ? TIMEOUT_MS : 0);
    }

    /** Keeps answering, about once a second, until {@link #stop}: with GPS alone where there is one. */
    void follow(MapsApi.Callback<Location> callback) {
        stop();
        request(callback, manager.getProviders(true).contains(LocationManager.GPS_PROVIDER));
    }

    void stop() {
        Runnable running = stop;
        stop = null;
        if (running != null) running.run();
    }

    private boolean request(MapsApi.Callback<Location> callback, boolean onlyGps) {
        LocationListener listener = new LocationListener() {
            @Override public void onLocationChanged(Location at) {
                if (stop != null) callback.onResult(at);
            }

            // Android 10 and older call these, and crash if they are missing.
            @Override public void onStatusChanged(String provider, int status, Bundle extras) { }

            @Override public void onProviderEnabled(String provider) { }

            @Override public void onProviderDisabled(String provider) { }
        };
        stop = () -> manager.removeUpdates(listener);
        boolean asked = false;
        if (!isAllowed(context)) return false;
        for (String provider : manager.getProviders(true)) {
            if (provider.equals(LocationManager.PASSIVE_PROVIDER)) continue;
            if (onlyGps && !provider.equals(LocationManager.GPS_PROVIDER)) continue;
            try {
                manager.requestLocationUpdates(provider, onlyGps ? 1000 : 0, 0, listener, Looper.getMainLooper());
                asked = true;
            } catch (SecurityException ignored) { } // GPS with only approximate location allowed
        }
        return asked;
    }
}
