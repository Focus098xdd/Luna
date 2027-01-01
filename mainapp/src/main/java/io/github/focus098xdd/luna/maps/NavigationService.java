package io.github.focus098xdd.luna.maps;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.text.format.DateFormat;
import android.util.Log;

import androidx.car.app.notification.CarAppExtender;
import androidx.core.app.NotificationCompat;

import io.github.focus098xdd.luna.R;

import java.util.Date;

/** Keeps a trip going, with its next turn as a notification, while another app is open. */
public final class NavigationService extends Service implements Navigator.Listener {
    private static final int ID = 7200; // Luna Auto's are 1 to 4, in the same app and at the same time
    private static final String CHANNEL = "navigation";
    private static final String ACTION_END = "io.github.focus098xdd.luna.maps.END";

    private Navigator navigator;
    /** What the notification says now: a new position rarely changes it. */
    private String shown = "";

    @Override public void onCreate() {
        super.onCreate();
        navigator = Navigator.get(this);
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,
                getString(R.string.maps_nav_channel), NotificationManager.IMPORTANCE_LOW)); // the voice is the alert
        navigator.addListener(this);
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_END.equals(intent.getAction())) navigator.stop();
        if (!navigator.isActive()) {
            stopSelf();
            return START_NOT_STICKY;
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(ID, build());
            }
        } catch (IllegalStateException | SecurityException e) { // started from the background
            Log.w("LunaMaps", "Can't stay in the foreground", e);
            getSystemService(NotificationManager.class).notify(ID, build());
        }
        return START_NOT_STICKY;
    }

    @Override public void onNavigation() {
        if (!navigator.isActive()) {
            stopSelf();
            return;
        }
        String before = shown;
        Notification notification = build();
        if (!shown.equals(before)) getSystemService(NotificationManager.class).notify(ID, notification);
    }

    private Notification build() {
        String title = navigator.rerouting ? getString(R.string.maps_rerouting) : navigator.nextText();
        String text = getString(R.string.maps_route_about, MapsApi.distance(navigator.guidance.metersToNext),
                DateFormat.getTimeFormat(this).format(new Date(navigator.arrivalTime())));
        shown = title + text;
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, MapsActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        PendingIntent end = PendingIntent.getService(this, 0, new Intent(this, NavigationService.class).setAction(ACTION_END),
                PendingIntent.FLAG_IMMUTABLE);
        return new NotificationCompat.Builder(this, CHANNEL)
                .setSmallIcon(Turns.icon(navigator.nextStep()))
                .setContentTitle(title)
                .setContentText(text)
                .setContentIntent(open)
                .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .addAction(R.drawable.ic_maps_close, getString(R.string.maps_nav_end), end)
                .extend(new CarAppExtender.Builder().setImportance(NotificationManager.IMPORTANCE_HIGH).build())
                .build();
    }

    @Override public void onDestroy() {
        navigator.removeListener(this);
        getSystemService(NotificationManager.class).cancel(ID);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) {
        return null;
    }
}
