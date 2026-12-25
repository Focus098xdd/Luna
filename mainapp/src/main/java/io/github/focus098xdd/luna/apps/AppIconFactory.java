package io.github.focus098xdd.luna.apps;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import io.github.focus098xdd.luna.ui.DesignScale;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Creates masked {@link AppIconView}s for apps and buttons. Icons are cached by component as
 * pictures of the size they are shown at, shared by the home grid, dock and launchpad: an app's
 * own icon has two layers of up to a megabyte each.
 */
public final class AppIconFactory {
    private final Activity activity;
    private final LauncherAppRepository appRepository;
    private final LauncherIconPreferences iconPreferences;
    private final DesignScale scale;
    private final Map<String, Bitmap> iconCache = new HashMap<>();

    /** Icon sizes and shapes come from iconPreferences, converted with scale. */
    public AppIconFactory(Activity activity, LauncherAppRepository appRepository,
                   LauncherIconPreferences iconPreferences, DesignScale scale) {
        this.activity = activity;
        this.appRepository = appRepository;
        this.iconPreferences = iconPreferences;
        this.scale = scale;
    }

    /** Icon size from the user's preference, in screen pixels. */
    public int iconSizePx() {
        return scale.px(iconPreferences.getSizeDesignPx());
    }

    /** An icon that launches {@code app}, then runs {@code afterLaunch} (may be null). */
    public AppIconView createAppIcon(LauncherApp app, Runnable afterLaunch) {
        AppIconView icon = createIcon(loadIcon(app), app.label);
        icon.setOnClickListener(view -> {
            appRepository.launch(activity, app, icon);
            if (afterLaunch != null) afterLaunch.run();
        });
        return icon;
    }

    /** An icon that shows the folder's first apps and opens it. */
    public AppIconView createFolderIcon(String name, List<LauncherApp> apps, Runnable onClick) {
        AppIconView icon = createIcon(folderPicture(apps), name);
        icon.setOnClickListener(view -> onClick.run());
        return icon;
    }

    /** What a folder with these apps looks like. */
    public Drawable folderPicture(List<LauncherApp> apps) {
        List<AppIconView> small = new ArrayList<>();
        for (LauncherApp app : apps.subList(0, Math.min(9, apps.size()))) {
            AppIconView icon = createIcon(loadIcon(app), null);
            icon.setMaskShape(iconPreferences.getMaskShape(), scale.px(iconPreferences.getCornerRadiusDesignPx()) * 0.24f);
            small.add(icon);
        }
        return new FolderDrawable(small);
    }

    /** An icon-shaped button using one of Luna's own drawables. */
    public AppIconView createButton(int drawableRes, CharSequence description, Runnable onClick) {
        AppIconView icon = createIcon(activity.getDrawable(drawableRes), description);
        icon.setOnClickListener(view -> onClick.run());
        return icon;
    }

    /** Forget cached icons (an app was installed, updated or removed). */
    public void clearIconCache() {
        iconCache.clear();
    }

    /** Launches app without an icon to zoom from. */
    public void launch(LauncherApp app) {
        appRepository.launch(activity, app);
    }

    /** A masked icon view with the user's size, shape and corner radius. */
    private AppIconView createIcon(Drawable drawable, CharSequence description) {
        AppIconView icon = new AppIconView(activity);
        icon.setIconDrawable(drawable);
        icon.setRenderedIconSizePx(iconSizePx());
        icon.setMaskShape(iconPreferences.getMaskShape(),
                scale.px(iconPreferences.getCornerRadiusDesignPx()));
        icon.setContentDescription(description);
        return icon;
    }

    /** The app's icon, loaded and drawn (unmasked) once per component and size. */
    private Drawable loadIcon(LauncherApp app) {
        int size = Math.max(1, iconSizePx());
        String key = app.packageName + "/" + app.activityInfo.name + "@" + size;
        Bitmap picture = iconCache.get(key);
        if (picture == null) {
            AppIconView flat = new AppIconView(activity);
            flat.setMaskShape(AppIconView.MaskShape.SQUARE, 0);
            flat.setIconDrawable(appRepository.loadIcon(app));
            flat.layout(0, 0, size, size);
            picture = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
            flat.draw(new Canvas(picture));
            iconCache.put(key, picture);
        }
        return new BitmapDrawable(activity.getResources(), picture);
    }
}
