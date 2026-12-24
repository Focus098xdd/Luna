package io.github.focus098xdd.luna.wallpaper;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.RenderEffect;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Build;
import android.os.ext.SdkExtensions;
import android.provider.MediaStore;
import android.util.DisplayMetrics;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.widget.ImageView;
import android.widget.Toast;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.glass.LiquidGlass;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.ui.IosContextMenu;

/**
 * Shows Luna's wallpaper behind the home screen and, blurred and dimmed, behind the launchpad.
 * Long-pressing empty home space opens a menu to pick a new image or remove the current one.
 */
public final class WallpaperController {
    private static final int REQUEST_PICK_WALLPAPER = 4101;

    /** Lets the home screen add its own items under the wallpaper ones. */
    public interface MenuExtension {
        void addItems(IosContextMenu menu);
    }
    /** Launchpad blur radius in design units (Android 12+ only). */
    private static final float LAUNCHPAD_BLUR = 40f;

    private final Activity activity;
    private final WallpaperStore store;
    private final ImageView homeWallpaper;
    private final View homeScrim;
    private final ImageView launchpadWallpaper;
    private final View launchpadScrim;
    private final View menuAnchor;

    /** Shows the wallpaper behind home and launchpad; scale sizes the launchpad blur. */
    public WallpaperController(Activity activity, View root, DesignScale scale) {
        this.activity = activity;
        store = new WallpaperStore(activity);
        homeWallpaper = root.findViewById(R.id.home_wallpaper);
        homeScrim = root.findViewById(R.id.home_wallpaper_scrim);
        launchpadWallpaper = root.findViewById(R.id.launchpad_wallpaper);
        launchpadScrim = root.findViewById(R.id.launchpad_wallpaper_scrim);
        menuAnchor = root.findViewById(R.id.wallpaper_menu_anchor);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            float radius = scale.px(LAUNCHPAD_BLUR);
            launchpadWallpaper.setRenderEffect(
                    RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP));
        }
    }

    /** Loads the saved wallpaper in the background and shows it. */
    public void loadSaved() {
        store.load(this::show);
    }

    /** Opens the wallpaper menu at a screen position (from a long-press on empty space). */
    public void showMenu(float rawX, float rawY, MenuExtension extension) {
        View parent = (View) menuAnchor.getParent();
        int[] origin = new int[2];
        parent.getLocationOnScreen(origin);
        menuAnchor.setX(rawX - origin[0]);
        menuAnchor.setY(rawY - origin[1]);
        parent.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);

        IosContextMenu menu = new IosContextMenu(activity, menuAnchor)
                .addItem(R.drawable.ic_menu_wallpaper, R.string.wallpaper_change, false, this::pickImage);
        if (store.hasWallpaper()) {
            menu.addItem(R.drawable.ic_menu_uninstall, R.string.wallpaper_remove, true, () -> {
                store.clear();
                show(null);
            });
        }
        if (extension != null) extension.addItems(menu);
        menu.show();
    }

    /** Returns true if the result belonged to the wallpaper picker. */
    public boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PICK_WALLPAPER) return false;
        Uri uri = data == null ? null : data.getData();
        if (resultCode != Activity.RESULT_OK || uri == null) return true;

        DisplayMetrics metrics = activity.getResources().getDisplayMetrics();
        int width = Math.max(metrics.widthPixels, metrics.heightPixels);
        int height = Math.min(metrics.widthPixels, metrics.heightPixels);
        store.importImage(uri, width, height, wallpaper -> {
            if (wallpaper == null) {
                Toast.makeText(activity, R.string.wallpaper_error, Toast.LENGTH_SHORT).show();
            } else {
                show(wallpaper);
            }
        });
        return true;
    }

    /** Opens the photo picker for a new wallpaper. */
    @SuppressWarnings("deprecation") // Plain Activity has no ActivityResult API.
    private void pickImage() {
        Intent intent = createPickerIntent();
        try {
            activity.startActivityForResult(intent, REQUEST_PICK_WALLPAPER);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.wallpaper_error, Toast.LENGTH_SHORT).show();
        }
    }

    /** Shows (or, for null, removes) the wallpaper and updates the Liquid Glass backdrop. */
    private void show(Bitmap wallpaper) {
        if (activity.isDestroyed()) return;
        int visibility = wallpaper == null ? View.GONE : View.VISIBLE;
        homeWallpaper.setImageBitmap(wallpaper);
        launchpadWallpaper.setImageBitmap(wallpaper);
        homeWallpaper.setVisibility(visibility);
        homeScrim.setVisibility(visibility);
        launchpadWallpaper.setVisibility(visibility);
        launchpadScrim.setVisibility(visibility);
        updateGlassBackdrop(wallpaper);
    }

    /** Liquid Glass samples the wallpaper where the home wallpaper view shows it (after layout). */
    private void updateGlassBackdrop(Bitmap wallpaper) {
        if (!LiquidGlass.isSupported()) return;
        View frame = (View) homeWallpaper.getParent();
        frame.post(() -> {
            if (activity.isDestroyed()) return;
            int[] location = new int[2];
            frame.getLocationOnScreen(location);
            LiquidGlass.setWallpaper(wallpaper, activity.getColor(R.color.home_background),
                    location[0], location[1], frame.getWidth(), frame.getHeight());
        });
    }

    /** The system photo picker (Android 11+ with the update), else the document picker. */
    public static Intent createPickerIntent() {
        Intent intent;
        if (isPhotoPickerAvailable()) {
            intent = new Intent(MediaStore.ACTION_PICK_IMAGES);
        } else {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
        }
        intent.setType("image/*");
        return intent;
    }

    /** True if the system photo picker can be used. */
    private static boolean isPhotoPickerAvailable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return true;
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2;
    }
}
