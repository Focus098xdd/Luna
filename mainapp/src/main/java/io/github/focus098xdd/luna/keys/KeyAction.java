package io.github.focus098xdd.luna.keys;

import android.content.ComponentName;
import android.content.Context;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.os.Build;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.apps.LauncherApp;

/** What LunaKeyService can make a button do; AssistiveTouchService does it. The names are saved: don't change them. */
public enum KeyAction {
    NOTHING(R.string.key_nothing),
    HOME(R.string.at_home),
    BACK(R.string.at_back),
    RECENTS(R.string.at_recents),
    NOTIFICATIONS(R.string.at_notifications),
    CONTROL_CENTER(R.string.at_control_center),
    SCREENSHOT(R.string.at_screenshot),
    LOCK_SCREEN(R.string.at_lock),
    POWER_MENU(R.string.key_power_menu),
    FLASHLIGHT(R.string.key_flashlight),
    PLAY_PAUSE(R.string.key_play_pause),
    NEXT_TRACK(R.string.key_next),
    PREVIOUS_TRACK(R.string.key_previous),
    VOLUME_UP(R.string.at_volume_up),
    VOLUME_DOWN(R.string.at_volume_down),
    MUTE(R.string.key_mute);

    private static final String APP = "app:";

    public final int title;

    KeyAction(int title) {
        this.title = title;
    }

    /** Whether this Android can do it. */
    public boolean isAvailable() {
        return this != SCREENSHOT && this != LOCK_SCREEN || Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
    }

    /** The saved action, or null: an app, or one that this version of Luna doesn't know. */
    public static KeyAction of(String saved) {
        for (KeyAction action : values()) {
            if (action.name().equals(saved)) return action;
        }
        return null;
    }

    /** What is saved for opening an app. */
    public static String open(LauncherApp app) {
        return APP + app.key();
    }

    /** The app a saved action opens; null if it isn't one, or the app is gone. */
    public static LauncherApp app(Context context, String saved) {
        if (!saved.startsWith(APP)) return null;
        ComponentName name = ComponentName.unflattenFromString(saved.substring(APP.length()));
        if (name == null) return null;
        try {
            PackageManager packages = context.getPackageManager();
            ActivityInfo activity = packages.getActivityInfo(name, 0);
            return new LauncherApp(activity.loadLabel(packages).toString(), activity);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
    }

    /** How a saved action is shown; null is what Android does. */
    public static String title(Context context, String saved) {
        if (saved == null) return context.getString(R.string.key_default);
        KeyAction action = of(saved);
        if (action != null) return context.getString(action.title);
        LauncherApp app = app(context, saved);
        return app == null ? context.getString(R.string.key_app_gone) : app.label;
    }
}
