package io.github.focus098xdd.luna.keys;

import android.Manifest;
import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.provider.Settings;

import io.github.focus098xdd.luna.system.RootShell;

/**
 * Keeps Android from reacting to a press of the power button while it is LunaCamera's shutter. Android 15 and newer have
 * settings for that. While they are changed the button can't switch the screen off, so they must never stay that way: what
 * was there is saved before, Luna gives itself the right to put it back without root or Shizuku (which may be gone by
 * then), and {@link #release} also runs whenever Luna starts, for after a crash or a restart.
 *
 * <p>Holding the button and Android's emergency call (five presses) stay as they are. Main thread only.
 */
public final class PowerHold {
    /** Table, name, and the value that turns the button's part off. */
    private static final String[][] CHANGES = {
        { "global", "power_button_short_press", "0" },
        { "secure", "camera_double_tap_power_gesture_disabled", "1" }, // two presses would open another camera
        { "secure", "double_tap_power_button_gesture_enabled", "0" }, // the same or a wallet, from Android 16 on
    };
    private static final String KEY_HELD = "held";

    private static boolean isWanted;

    private PowerHold() { }

    public static boolean isAvailable() {
        return Build.VERSION.SDK_INT >= 35;
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences("luna_power", Context.MODE_PRIVATE);
    }

    public static void hold(Context context) {
        isWanted = true;
        StringBuilder command = new StringBuilder("pm grant ").append(context.getPackageName()).append(' ').append(Manifest.permission.WRITE_SECURE_SETTINGS);
        for (String[] each : CHANGES) command.append(" && settings get ").append(each[0]).append(' ').append(each[1]); // apps may not read them
        RootShell.run(command.toString(), (success, output) -> {
            String[] before = output.trim().split("\n");
            if (!isWanted || !success || before.length != CHANGES.length
                    || context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) != PackageManager.PERMISSION_GRANTED) return;
            if (!saved(context).getBoolean(KEY_HELD, false)) {
                SharedPreferences.Editor edit = saved(context).edit().clear().putBoolean(KEY_HELD, true);
                for (int i = 0; i < CHANGES.length; i++) if (!before[i].trim().equals("null")) edit.putString(CHANGES[i][1], before[i].trim());
                if (!edit.commit()) return; // now, before anything is changed
            }
            for (String[] each : CHANGES) put(context, each, each[2]);
        });
    }

    /** Gives the button back to Android. Does nothing if it has it. */
    @SuppressLint("ApplySharedPref") // forgotten only once it is done
    public static void release(Context context) {
        isWanted = false;
        SharedPreferences saved = saved(context);
        if (!saved.getBoolean(KEY_HELD, false)) return;
        for (String[] each : CHANGES) put(context, each, saved.getString(each[1], null));
        saved.edit().clear().commit();
    }

    private static void put(Context context, String[] change, String value) {
        if (change[0].equals("global")) Settings.Global.putString(context.getContentResolver(), change[1], value);
        else Settings.Secure.putString(context.getContentResolver(), change[1], value);
    }
}
