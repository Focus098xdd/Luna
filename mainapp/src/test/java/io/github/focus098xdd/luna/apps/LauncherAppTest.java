package io.github.focus098xdd.luna.apps;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.pm.ActivityInfo;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

public class LauncherAppTest {
    private static LauncherApp app(String label, String packageName, String activity) {
        ActivityInfo info = new ActivityInfo();
        info.packageName = packageName;
        info.name = activity;
        return new LauncherApp(label, info);
    }

    @Test public void sameAppsSeesEveryDifference() {
        LauncherApp a = app("A", "p.a", "Main");
        LauncherApp b = app("B", "p.b", "Main");
        assertTrue(LauncherApp.sameApps(Arrays.asList(a, b),
                Arrays.asList(app("A", "p.a", "Main"), app("B", "p.b", "Main"))));
        assertFalse(LauncherApp.sameApps(Collections.emptyList(), Arrays.asList(a, b)));
        assertFalse(LauncherApp.sameApps(Arrays.asList(a, b), Collections.singletonList(a)));
        assertFalse(LauncherApp.sameApps(Collections.singletonList(a), Collections.singletonList(app("A2", "p.a", "Main"))));
        assertFalse(LauncherApp.sameApps(Collections.singletonList(a), Collections.singletonList(app("A", "p.x", "Main"))));
        assertFalse(LauncherApp.sameApps(Collections.singletonList(a), Collections.singletonList(app("A", "p.a", "Other"))));
    }
}
