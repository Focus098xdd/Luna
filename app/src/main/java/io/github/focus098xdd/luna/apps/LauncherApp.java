package io.github.focus098xdd.luna.apps;

import android.content.pm.ActivityInfo;

/** Immutable launcher entry describing one launchable activity. */
public final class LauncherApp {
    public final String label;
    public final String packageName;
    public final ActivityInfo activityInfo;

    /** An app as the launcher shows it: label and the activity it launches. */
    public LauncherApp(String label, ActivityInfo activityInfo) {
        this.label = label;
        this.activityInfo = activityInfo;
        this.packageName = activityInfo.packageName;
    }
}
