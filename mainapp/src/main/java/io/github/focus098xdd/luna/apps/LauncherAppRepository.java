package io.github.focus098xdd.luna.apps;

import android.app.ActivityOptions;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Bundle;

import io.github.focus098xdd.luna.MainActivity;
import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.calendar.CalendarActivity;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.ui.LunaTheme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Queries launchable apps, loads their package-owned icons, and opens them. */
public final class LauncherAppRepository {
    private static final String KEY_HIDDEN = "apps";

    private final Context appContext;
    private final PackageManager packageManager;

    /** Reads apps through context's package manager. */
    public LauncherAppRepository(Context context) {
        appContext = context.getApplicationContext();
        packageManager = appContext.getPackageManager();
    }

    /** The apps to show: every installed one that isn't hidden in Luna Settings. */
    public List<LauncherApp> getLaunchableApps() {
        Set<String> hidden = hiddenApps();
        List<LauncherApp> apps = getInstalledApps();
        apps.removeIf(app -> hidden.contains(app.key()));
        return apps;
    }

    /** The {@link LauncherApp#key keys} of the hidden apps. */
    public Set<String> hiddenApps() {
        return new HashSet<>(hiddenPrefs().getStringSet(KEY_HIDDEN, Collections.emptySet()));
    }

    /** Hides an app from the home screen, dock and launchpad, or shows it again. */
    public void setHidden(LauncherApp app, boolean hide) {
        Set<String> hidden = hiddenApps();
        if (hide) hidden.add(app.key()); else hidden.remove(app.key());
        hiddenPrefs().edit().putStringSet(KEY_HIDDEN, hidden).apply();
    }

    private SharedPreferences hiddenPrefs() {
        return appContext.getSharedPreferences("hidden_apps", Context.MODE_PRIVATE);
    }

    /** Every launcher activity on the device except Luna's home screen, sorted by label. */
    public List<LauncherApp> getInstalledApps() {
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> matches = packageManager.queryIntentActivities(query, 0);
        List<LauncherApp> apps = new ArrayList<>(matches.size());
        for (ResolveInfo match : matches) {
            ActivityInfo activity = match.activityInfo;
            if (activity == null) continue;
            // Luna's home screen isn't an app to open from itself (Luna Settings still is).
            if (activity.packageName.equals(appContext.getPackageName())
                    && activity.name.equals(MainActivity.class.getName())) continue;
            CharSequence label = match.loadLabel(packageManager);
            apps.add(new LauncherApp(label == null ? activity.name : label.toString(), activity));
        }
        Collections.sort(apps, (left, right) -> left.label.compareToIgnoreCase(right.label));
        return apps;
    }

    /** Loads the declared app/activity resource directly, bypassing launcher icon providers. */
    public Drawable loadIcon(LauncherApp app) {
        ActivityInfo activity = app.activityInfo;
        boolean own = app.packageName.equals(appContext.getPackageName());
        // Luna's own icons follow Luna's theme, not the system's.
        Context themed = own ? appContext.createConfigurationContext(LunaTheme.override(appContext)) : null;
        if (own && activity.name.equals(CalendarActivity.class.getName())) return new DateIcon(themed);
        int resourceId = activity.icon;
        if (resourceId == 0 && activity.applicationInfo != null) {
            resourceId = activity.applicationInfo.icon;
        }

        if (resourceId != 0) {
            try {
                if (own) return themed.getDrawable(resourceId);
                Resources resources = packageManager.getResourcesForApplication(app.packageName);
                Context packageContext = appContext.createPackageContext(app.packageName, 0);
                return resources.getDrawable(resourceId, packageContext.getTheme());
            } catch (PackageManager.NameNotFoundException | Resources.NotFoundException | SecurityException ignored) {
                // Use Luna's own fallback when the package has no readable icon resource.
            }
        }
        return appContext.getDrawable(R.drawable.ic_app_fallback);
    }

    /** Starts app's exact launcher activity in a new task. */
    public void launch(Context context, LauncherApp app) {
        launch(context, app, null);
    }

    /**
     * Opens {@code app}. With a {@code source} icon, the app window zooms out of the icon's
     * tile (like iOS) instead of using the system's default launch animation.
     */
    public void launch(Context context, LauncherApp app, AppIconView source) {
        try {
            // The exact launcher activity, not "the package's default": apps (and Luna, with
            // Luna Settings) can have more than one icon.
            Intent intent = new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_LAUNCHER)
                    .setComponent(new ComponentName(app.packageName, app.activityInfo.name))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            Bundle options = null;
            Rect tile = new Rect();
            if (DesignScale.isPhoneScreen(context)) {
                options = ActivityOptions.makeCustomAnimation(context,
                        R.anim.app_open_enter, R.anim.app_open_exit).toBundle();
            } else if (source != null && source.isAttachedToWindow() && source.computeTileBounds(tile)) {
                int[] onScreen = new int[2];
                source.getLocationOnScreen(onScreen);
                intent.setSourceBounds(new Rect(tile.left + onScreen[0], tile.top + onScreen[1],
                        tile.right + onScreen[0], tile.bottom + onScreen[1]));
                options = ActivityOptions.makeScaleUpAnimation(source,
                        tile.left, tile.top, tile.width(), tile.height()).toBundle();
            }
            context.startActivity(intent, options);
        } catch (ActivityNotFoundException | SecurityException ignored) { }
    }
}
