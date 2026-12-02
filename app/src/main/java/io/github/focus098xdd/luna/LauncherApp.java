package io.github.focus098xdd.luna;

import android.content.pm.ActivityInfo;

/** Immutable launcher entry describing one launchable activity. */
public final class LauncherApp {
    public final String label;
    public final String packageName;
    public final ActivityInfo activityInfo;

    public LauncherApp(String label, ActivityInfo activityInfo) {
        this.label = label;
        this.activityInfo = activityInfo;
        this.packageName = activityInfo.packageName;
    }
}
