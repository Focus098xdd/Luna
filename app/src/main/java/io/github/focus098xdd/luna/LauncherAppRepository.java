package io.github.focus098xdd.luna;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.graphics.drawable.Drawable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Queries launchable apps, loads their package-owned icons, and opens them. */
public final class LauncherAppRepository {
    private final Context appContext;
    private final PackageManager packageManager;

    public LauncherAppRepository(Context context) {
        appContext = context.getApplicationContext();
        packageManager = appContext.getPackageManager();
    }

    public List<LauncherApp> getLaunchableApps() {
        Intent query = new Intent(Intent.ACTION_MAIN);
        query.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> matches = packageManager.queryIntentActivities(query, 0);
        List<LauncherApp> apps = new ArrayList<>(matches.size());
        for (ResolveInfo match : matches) {
            ActivityInfo activity = match.activityInfo;
            if (activity == null) continue;
            CharSequence label = match.loadLabel(packageManager);
            apps.add(new LauncherApp(label == null ? activity.name : label.toString(), activity));
        }
        Collections.sort(apps, (left, right) -> left.label.compareToIgnoreCase(right.label));
        return apps;
    }

    /** Loads the declared app/activity resource directly, bypassing launcher icon providers. */
    public Drawable loadIcon(LauncherApp app) {
        ActivityInfo activity = app.activityInfo;
        int resourceId = activity.icon;
        if (resourceId == 0 && activity.applicationInfo != null) {
            resourceId = activity.applicationInfo.icon;
        }

        if (resourceId != 0) {
            try {
                Resources resources = packageManager.getResourcesForApplication(app.packageName);
                Context packageContext = appContext.createPackageContext(app.packageName, 0);
                return resources.getDrawable(resourceId, packageContext.getTheme());
            } catch (PackageManager.NameNotFoundException | Resources.NotFoundException | SecurityException ignored) {
                // Use Luna's own fallback when the package has no readable icon resource.
            }
        }
        return appContext.getDrawable(R.drawable.ic_app_fallback);
    }

    public void launch(Context context, LauncherApp app) {
        try {
            Intent intent = packageManager.getLaunchIntentForPackage(app.packageName);
            if (intent != null) context.startActivity(intent);
        } catch (ActivityNotFoundException ignored) { }
    }
}
