package io.github.focus098xdd.luna;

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
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.Toast;

/**
 * Shows Luna's wallpaper behind the home screen and, blurred and dimmed, behind the launchpad.
 * Long-pressing empty home space opens a menu to pick a new image or remove the current one.
 */
final class WallpaperController {
    private static final int REQUEST_PICK_WALLPAPER = 4101;
    private static final int MENU_CHANGE = 1;
    private static final int MENU_REMOVE = 2;

    /** Lets the home screen add its own items under the wallpaper ones. */
    interface MenuExtension {
        void addItems(Menu menu);
        /** Returns true if the item was the extension's. */
        boolean onItemClick(MenuItem item);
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

    WallpaperController(Activity activity, View root, DesignScale scale) {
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

    void loadSaved() {
        store.load(this::show);
    }

    /** Opens the wallpaper menu at a screen position (from a long-press on empty space). */
    void showMenu(float rawX, float rawY, MenuExtension extension) {
        View parent = (View) menuAnchor.getParent();
        int[] origin = new int[2];
        parent.getLocationOnScreen(origin);
        menuAnchor.setX(rawX - origin[0]);
        menuAnchor.setY(rawY - origin[1]);
        parent.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);

        PopupMenu menu = new PopupMenu(activity, menuAnchor);
        menu.getMenu().add(0, MENU_CHANGE, 0, R.string.wallpaper_change);
        if (store.hasWallpaper()) menu.getMenu().add(0, MENU_REMOVE, 1, R.string.wallpaper_remove);
        if (extension != null) extension.addItems(menu.getMenu());
        menu.setOnMenuItemClickListener(item -> {
            if (extension != null && extension.onItemClick(item)) return true;
            if (item.getItemId() == MENU_CHANGE) {
                pickImage();
            } else {
                store.clear();
                show(null);
            }
            return true;
        });
        menu.show();
    }

    /** Returns true if the result belonged to the wallpaper picker. */
    boolean onActivityResult(int requestCode, int resultCode, Intent data) {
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

    @SuppressWarnings("deprecation") // Plain Activity has no ActivityResult API.
    private void pickImage() {
        Intent intent;
        if (isPhotoPickerAvailable()) {
            intent = new Intent(MediaStore.ACTION_PICK_IMAGES);
        } else {
            intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
        }
        intent.setType("image/*");
        try {
            activity.startActivityForResult(intent, REQUEST_PICK_WALLPAPER);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.wallpaper_error, Toast.LENGTH_SHORT).show();
        }
    }

    private void show(Bitmap wallpaper) {
        if (activity.isDestroyed()) return;
        int visibility = wallpaper == null ? View.GONE : View.VISIBLE;
        homeWallpaper.setImageBitmap(wallpaper);
        launchpadWallpaper.setImageBitmap(wallpaper);
        homeWallpaper.setVisibility(visibility);
        homeScrim.setVisibility(visibility);
        launchpadWallpaper.setVisibility(visibility);
        launchpadScrim.setVisibility(visibility);
    }

    private static boolean isPhotoPickerAvailable() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return true;
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                && SdkExtensions.getExtensionVersion(Build.VERSION_CODES.R) >= 2;
    }
}
