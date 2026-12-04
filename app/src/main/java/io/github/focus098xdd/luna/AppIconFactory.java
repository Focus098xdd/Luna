package io.github.focus098xdd.luna;

import android.app.Activity;
import android.graphics.drawable.Drawable;

import java.util.HashMap;
import java.util.Map;

/**
 * Creates masked {@link AppIconView}s for apps and buttons. Icon drawables are cached by
 * component, so the home grid, dock and launchpad share one load per app.
 */
final class AppIconFactory {
    private final Activity activity;
    private final LauncherAppRepository appRepository;
    private final LauncherIconPreferences iconPreferences;
    private final DesignScale scale;
    private final Map<String, Drawable.ConstantState> iconCache = new HashMap<>();

    AppIconFactory(Activity activity, LauncherAppRepository appRepository,
                   LauncherIconPreferences iconPreferences, DesignScale scale) {
        this.activity = activity;
        this.appRepository = appRepository;
        this.iconPreferences = iconPreferences;
        this.scale = scale;
    }

    /** Icon size from the user's preference, in screen pixels. */
    int iconSizePx() {
        return scale.px(iconPreferences.getSizeDesignPx());
    }

    /** An icon that launches {@code app}, then runs {@code afterLaunch} (may be null). */
    AppIconView createAppIcon(LauncherApp app, Runnable afterLaunch) {
        AppIconView icon = createIcon(loadIcon(app), app.label);
        icon.setOnClickListener(view -> {
            appRepository.launch(activity, app, icon);
            if (afterLaunch != null) afterLaunch.run();
        });
        return icon;
    }

    /** An icon-shaped button using one of Luna's own drawables. */
    AppIconView createButton(int drawableRes, CharSequence description, Runnable onClick) {
        AppIconView icon = createIcon(activity.getDrawable(drawableRes), description);
        icon.setOnClickListener(view -> onClick.run());
        return icon;
    }

    /** Forget cached icons (an app was installed, updated or removed). */
    void clearIconCache() {
        iconCache.clear();
    }

    void launch(LauncherApp app) {
        appRepository.launch(activity, app);
    }

    private AppIconView createIcon(Drawable drawable, CharSequence description) {
        AppIconView icon = new AppIconView(activity);
        icon.setIconDrawable(drawable);
        icon.setRenderedIconSizePx(iconSizePx());
        icon.setMaskShape(iconPreferences.getMaskShape(),
                scale.px(iconPreferences.getCornerRadiusDesignPx()));
        icon.setContentDescription(description);
        return icon;
    }

    private Drawable loadIcon(LauncherApp app) {
        String key = app.packageName + "/" + app.activityInfo.name;
        Drawable.ConstantState cached = iconCache.get(key);
        if (cached != null) return cached.newDrawable(activity.getResources());

        Drawable drawable = appRepository.loadIcon(app);
        Drawable.ConstantState state = drawable.getConstantState();
        if (state != null) iconCache.put(key, state);
        return drawable;
    }
}
