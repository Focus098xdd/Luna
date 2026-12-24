package io.github.focus098xdd.luna.apps;

import android.content.pm.ActivityInfo;

import java.util.List;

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

    /** True if both lists hold the same activities under the same labels, in the same order. */
    public static boolean sameApps(List<LauncherApp> left, List<LauncherApp> right) {
        if (left.size() != right.size()) return false;
        for (int i = 0; i < left.size(); i++) {
            LauncherApp a = left.get(i);
            LauncherApp b = right.get(i);
            if (!a.label.equals(b.label) || !a.packageName.equals(b.packageName)
                    || !a.activityInfo.name.equals(b.activityInfo.name)) return false;
        }
        return true;
    }
}
