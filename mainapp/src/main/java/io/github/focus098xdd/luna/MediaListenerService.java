package io.github.focus098xdd.luna;

import android.app.ActivityOptions;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import io.github.focus098xdd.luna.system.RootShell;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Luna's notification listener. Its access lets the control center and the Dynamic Island
 * call MediaSessionManager.getActiveSessions() (Android only allows that for apps whose
 * notification listener is enabled); it hands notification changes to the Dynamic Island
 * (brief alerts) and the control center's notification center (the list on its left), and
 * lets the latter dismiss them. Nothing is stored or sent anywhere. Luna enables it through
 * root ({@code cmd notification allow_listener}).
 */
public class MediaListenerService extends NotificationListenerService {
    /** Receives listener events on the main thread while registered. */
    public interface Listener {
        /** The listener (re)connected; notifications and sessions can be read now. */
        default void onListenerConnected() { }

        /** A notification was posted or updated. */
        default void onNotificationPosted(StatusBarNotification notification, RankingMap ranking) { }

        /** A notification was removed. */
        default void onNotificationRemoved(StatusBarNotification notification) { }
    }

    private static final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private static MediaListenerService connected;

    /** This listener's component, as granted in Notification access. */
    public static ComponentName component(Context context) {
        return new ComponentName(context, MediaListenerService.class);
    }

    /** Starts delivering events to listener (and tells it right away if already connected). */
    public static void addListener(Listener listener) {
        if (listeners.contains(listener)) return;
        listeners.add(listener);
        if (connected != null) listener.onListenerConnected();
    }

    /** Stops delivering events to listener. */
    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** True if Luna's notification listener has been granted Notification access. */
    public static boolean hasAccess(Context context) {
        ComponentName self = component(context);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            NotificationManager notifications = context.getSystemService(NotificationManager.class);
            return notifications != null && notifications.isNotificationListenerAccessGranted(self);
        }
        String enabled = Settings.Secure.getString(context.getContentResolver(), "enabled_notification_listeners");
        return enabled != null && enabled.contains(self.flattenToString());
    }

    /** Turns access on through root; without root, opens the system's access screen. */
    public static void requestAccess(Context context, Runnable onGranted) {
        RootShell.run("cmd notification allow_listener " + component(context).flattenToString(),
                (success, output) -> {
                    if (hasAccess(context)) {
                        if (onGranted != null) onGranted.run();
                        return;
                    }
                    Intent intent = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        context.startActivity(intent);
                    } catch (RuntimeException ignored) { }
                });
    }

    /** Root only: nothing happens on screen if it fails (Luna Settings offers the system screen). */
    public static void requestAccessQuietly(Context context) {
        RootShell.run("cmd notification allow_listener " + component(context).flattenToString(), (s, o) -> { });
    }

    /**
     * Android 15+ hides what could be a login code from listeners, and with it who is calling and the buttons to
     * answer. Root or Shizuku can allow Luna to see it; nothing happens without them, or if it is allowed already.
     */
    public static void showCallers(Context context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) return;
        String op = context.getPackageName() + " RECEIVE_SENSITIVE_NOTIFICATIONS";
        RootShell.run("cmd appops get " + op + " | grep -q allow || { cmd appops set " + op + " allow && echo changed; }",
                (success, output) -> {
                    if (connected == null || !output.contains("changed")) return;
                    connected.requestUnbind(); // Android looks at it only when it connects a listener
                    requestRebind(component(context));
                });
    }

    /** The notifications on the device now (empty while the listener isn't connected). */
    public static StatusBarNotification[] active() {
        MediaListenerService service = connected;
        if (service == null) return new StatusBarNotification[0];
        try {
            StatusBarNotification[] notifications = service.getActiveNotifications();
            return notifications != null ? notifications : new StatusBarNotification[0];
        } catch (RuntimeException e) {
            return new StatusBarNotification[0];
        }
    }

    /** Dismisses one notification by its key, like swiping it away. */
    public static void dismiss(String key) {
        MediaListenerService service = connected;
        if (service == null) return;
        try {
            service.cancelNotification(key);
        } catch (RuntimeException ignored) { }
    }

    /** Dismisses everything that can be dismissed (like swiping each one away). */
    public static void dismissAll() {
        MediaListenerService service = connected;
        if (service == null) return;
        try {
            service.cancelAllNotifications();
        } catch (RuntimeException ignored) { }
    }

    /** Sends an app's PendingIntent, letting it start its activity from here (Android 14+ opt-in). */
    @SuppressWarnings("deprecation") // MODE_BACKGROUND_ACTIVITY_START_ALLOWED: the API 34 constant
    public static boolean send(Context context, PendingIntent intent) {
        if (intent == null) return false;
        Bundle options = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            options = ActivityOptions.makeBasic().setPendingIntentBackgroundActivityStartMode(
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED).toBundle();
        }
        try {
            intent.send(context, 0, null, null, null, null, options);
            return true;
        } catch (PendingIntent.CanceledException | RuntimeException e) {
            return false;
        }
    }

    /** Bound by the system: remembers this instance and tells the listeners. */
    @Override public void onListenerConnected() {
        connected = this;
        for (Listener listener : listeners) listener.onListenerConnected();
    }

    /** Unbound by the system: forgets this instance. */
    @Override public void onListenerDisconnected() {
        if (connected == this) connected = null;
    }

    /** Forwards a new or updated notification to the listeners. */
    @Override public void onNotificationPosted(StatusBarNotification notification, RankingMap ranking) {
        for (Listener listener : listeners) listener.onNotificationPosted(notification, ranking);
    }

    /** Forwards a removed notification to the listeners. */
    @Override public void onNotificationRemoved(StatusBarNotification notification, RankingMap ranking) {
        for (Listener listener : listeners) listener.onNotificationRemoved(notification);
    }
}
