package io.github.focus098xdd.luna;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.LauncherApps;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.annotation.SuppressLint;

import io.github.focus098xdd.luna.apps.AppIconFactory;
import io.github.focus098xdd.luna.apps.AppIconView;
import io.github.focus098xdd.luna.apps.LauncherApp;
import io.github.focus098xdd.luna.apps.LauncherAppRepository;
import io.github.focus098xdd.luna.apps.LauncherIconPreferences;
import io.github.focus098xdd.luna.controlcenter.ControlCenterController;
import io.github.focus098xdd.luna.glass.LiquidGlass;
import io.github.focus098xdd.luna.home.HomeEditController;
import io.github.focus098xdd.luna.home.HomeScreenController;
import io.github.focus098xdd.luna.launchpad.LaunchpadController;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.ui.LunaTheme;
import io.github.focus098xdd.luna.wallpaper.WallpaperController;
import io.github.focus098xdd.luna.widgets.PhotoStore;
import io.github.focus098xdd.luna.widgets.WidgetGalleryController;

import java.util.List;

public class MainActivity extends Activity {
    private HomeScreenController homeScreen;
    private LaunchpadController launchpad;
    private ControlCenterController controlCenter;
    private WallpaperController wallpaper;
    private WidgetGalleryController widgetGallery;
    private HomeEditController homeEdit;
    /** Luna Settings' change stamp when this screen was built; a newer one means rebuild. */
    private long settingsStamp;
    private LauncherAppRepository appRepository;
    private AppIconFactory icons;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable reloadApps = this::reloadApps;
    /** Installs, uninstalls and updates: refresh the grid, dock and launchpad. */
    private final LauncherApps.Callback packageCallback = new LauncherApps.Callback() {
        @Override public void onPackageRemoved(String packageName, UserHandle user) {
            scheduleReload();
        }

        @Override public void onPackageAdded(String packageName, UserHandle user) {
            scheduleReload();
        }

        @Override public void onPackageChanged(String packageName, UserHandle user) {
            scheduleReload();
        }

        @Override public void onPackagesAvailable(String[] packageNames, UserHandle user, boolean replacing) {
            scheduleReload();
        }

        @Override public void onPackagesUnavailable(String[] packageNames, UserHandle user, boolean replacing) {
            scheduleReload();
        }
    };
    private GestureDetector longPressDetector;
    private float touchStartX;
    private float touchStartY;
    /** Control center swipe: a downward drag that starts on the right half of the home screen. */
    private boolean controlSwipeCandidate;
    private boolean controlSwipeOwned;
    private float controlSwipeStartX;
    private float controlSwipeStartY;

    /** Applies Luna's light / dark theme before any resources are read. */
    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        applyOverrideConfiguration(LunaTheme.override(base));
    }

    /** Builds the home screen, dock, launchpad, control center, wallpaper and widget gallery and wires them together. */
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        settingsStamp = SettingsActivity.changeStamp(this);
        configureWindow();

        appRepository = new LauncherAppRepository(this);
        LauncherIconPreferences iconPreferences = new LauncherIconPreferences(this);
        DesignScale scale = new DesignScale(this);
        icons = new AppIconFactory(this, appRepository, iconPreferences, scale);
        List<LauncherApp> apps = appRepository.getLaunchableApps();

        homeScreen = new HomeScreenController(this, icons, scale, apps, () -> {
            homeEdit.exitEditMode();
            launchpad.open();
        });
        homeEdit = new HomeEditController(this, homeScreen);
        homeScreen.setEditor(homeEdit);
        View root = homeScreen.createView();
        launchpad = new LaunchpadController(this, root.findViewById(R.id.launchpad), icons, scale, apps, homeEdit);
        homeEdit.setCloseLaunchpad(() -> launchpad.close()); // a launchpad icon is being dragged out
        // The control center needs root to switch Wi-Fi / Bluetooth, so it is root-only.
        if (ControlCenterController.isAvailable()) {
            controlCenter = new ControlCenterController(this, root.findViewById(R.id.control_center),
                    ControlCenterController.blurView(root.findViewById(R.id.home_content)), scale);
            root.findViewById(R.id.status_column).setOnClickListener(view -> {
                homeEdit.exitEditMode();
                controlCenter.open();
            });
        } else {
            root.findViewById(R.id.status_column).setClickable(false);
        }
        applyLiquidGlass(root, scale);
        wallpaper = new WallpaperController(this, root, scale);
        wallpaper.loadSaved();
        setContentView(root);
        widgetGallery = new WidgetGalleryController(this, (ViewGroup) root, root.findViewById(R.id.home_content),
                scale, (kind, size) -> {
                    homeEdit.exitEditMode();
                    homeScreen.addWidget(kind, size);
                });

        // GestureDetector only reports a long press if the finger stays put, so swipes never trigger it.
        longPressDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public void onLongPress(MotionEvent event) {
                if (!isOverlayOpen() && homeScreen.isEmptyAt(event.getRawX(), event.getRawY())) {
                    wallpaper.showMenu(event.getRawX(), event.getRawY(), homeMenuExtension);
                }
            }
        });
        LauncherApps launcherApps = getSystemService(LauncherApps.class);
        if (launcherApps != null) launcherApps.registerCallback(packageCallback, handler);
    }

    /** Stops listening for app installs and drops pending callbacks. */
    @Override protected void onDestroy() {
        LauncherApps launcherApps = getSystemService(LauncherApps.class);
        if (launcherApps != null) launcherApps.unregisterCallback(packageCallback);
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** Package events come in bursts (e.g. an update removes then adds); reload once. */
    private void scheduleReload() {
        handler.removeCallbacks(reloadApps);
        handler.postDelayed(reloadApps, 300);
    }

    /** Re-reads the installed apps (after an install / uninstall) and rebuilds home and launchpad. */
    private void reloadApps() {
        List<LauncherApp> apps = appRepository.getLaunchableApps();
        icons.clearIconCache();
        homeEdit.exitEditMode();
        homeScreen.setApps(apps);
        launchpad.setApps(apps);
    }

    /** Leaving Luna (an app opened, the uninstall dialog, ...) ends home editing. */
    @Override protected void onPause() {
        super.onPause();
        if (homeEdit != null) homeEdit.exitEditMode();
    }

    /** Adds "Luna Settings" to the long-press menu (theme, AssistiveTouch etc. live there). */
    private final WallpaperController.MenuExtension homeMenuExtension = menu -> menu
            .addItem(R.drawable.ic_settings_grid, R.string.widget_add, false, () -> {
                homeEdit.exitEditMode();
                widgetGallery.open();
            })
            .addItem(R.drawable.ic_menu_settings, R.string.settings_app, false, () -> {
                try {
                    startActivity(new Intent(this, SettingsActivity.class)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); // its own task (taskAffinity)
                } catch (ActivityNotFoundException ignored) { }
            });

    /** Hands the photo picker's result to the Photos widget's store or the wallpaper controller. */
    @SuppressWarnings("deprecation") // Plain Activity has no ActivityResult API.
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (PhotoStore.onActivityResult(this, requestCode, resultCode, data)) return;
        if (wallpaper == null || !wallpaper.onActivityResult(requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    /** Recreates if Luna Settings changed something, and refreshes the status widget and control center. */
    @Override protected void onResume() {
        super.onResume();
        if (SettingsActivity.changeStamp(this) != settingsStamp) {
            // Luna Settings changed the theme, icons, layout or wallpaper: rebuild everything.
            recreate();
            return;
        }
        if (homeScreen != null) homeScreen.refreshBatteryWifi();
        if (controlCenter != null) controlCenter.onResume();
    }

    /** Pressing Home while Luna is in front closes the launchpad and control center. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (homeEdit != null) homeEdit.exitEditMode();
        if (launchpad != null) launchpad.close();
        if (widgetGallery != null) widgetGallery.close();
        if (controlCenter != null) controlCenter.close();
    }

    /** API 33+ uses the launchpad's OnBackInvokedCallback instead. */
    @SuppressWarnings("deprecation")
    @SuppressLint("GestureBackNavigation") // only reached below Android 13; 13+ uses OnBackInvokedCallback
    @Override public void onBackPressed() {
        if (homeEdit != null && homeEdit.isEditing()) {
            homeEdit.exitEditMode();
        } else if (controlCenter != null && controlCenter.isOpen()) {
            controlCenter.close();
        } else if (widgetGallery != null && widgetGallery.isOpen()) {
            widgetGallery.close();
        } else if (launchpad != null && launchpad.isOpen()) {
            launchpad.close();
        } else {
            super.onBackPressed();
        }
    }

    /** Routes touches: icon dragging first, then the control center swipe, page swipes and long presses. */
    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        // Icon drags (and edit-mode icon touches) take the gesture before anything else, even
        // over the launchpad, whose icons can be dragged out onto the home screen.
        if (homeEdit != null && (homeEdit.isTracking() || !isOverlayOpen() || launchpad.isOpen())
                && homeEdit.dispatchTouch(event)) {
            return true;
        }
        if (homeScreen != null && trackControlCenterSwipe(event)) return true;
        // The launchpad and control center handle their own touches while open.
        if (homeScreen != null && !isOverlayOpen()) {
            handleHomeSwipe(event);
            longPressDetector.onTouchEvent(event);
        }
        return super.dispatchTouchEvent(event);
    }

    /**
     * Liquid Glass (if switched on) on the dock (clear, over the sharp wallpaper), the
     * launchpad search (over the blurred, dimmed wallpaper) and the control center modules,
     * which sample a snapshot of the home screen taken as it opens.
     */
    private void applyLiquidGlass(View root, DesignScale scale) {
        float density = getResources().getDisplayMetrics().density;
        float pill = 1000f * density; // clamped to half the height: a capsule
        LiquidGlass.apply(root.findViewById(R.id.app_dock), 20f * density, R.color.liquid_glass_tint);
        LiquidGlass.apply(root.findViewById(R.id.launchpad_search), pill, R.color.liquid_glass_tint,
                LiquidGlass.WALLPAPER_BLURRED, getColor(R.color.launchpad_wallpaper_scrim));
        if (controlCenter == null) return;
        int[] modules = { R.id.control_wifi, R.id.control_bluetooth, R.id.control_media,
                R.id.control_brightness_module, R.id.control_volume_module };
        for (int id : modules) {
            View module = root.findViewById(id);
            float radius = id == R.id.control_media ? 40f * density : pill;
            LiquidGlass.apply(module, radius, R.color.liquid_glass_tint, LiquidGlass.HOME_SNAPSHOT, 0);
        }
        // Notification Center: the Clear All pill and every card are glass too.
        LiquidGlass.apply(root.findViewById(R.id.control_notification_clear), pill, R.color.liquid_glass_tint,
                LiquidGlass.HOME_SNAPSHOT, 0);
        if (LiquidGlass.isSupported() && LiquidGlass.isEnabled(this)) {
            controlCenter.setCardDecorator((card, radius) -> LiquidGlass.apply(card, radius,
                    R.color.liquid_glass_tint, LiquidGlass.HOME_SNAPSHOT, 0));
        }
        View homeContent = root.findViewById(R.id.home_content);
        int base = getColor(R.color.home_background);
        int dim = getColor(R.color.control_backdrop);
        controlCenter.setOnOpen(() -> LiquidGlass.snapshot(homeContent, LiquidGlass.HOME_SNAPSHOT, base, dim));
    }

    /** True while the launchpad, control center or widget gallery covers the home screen. */
    private boolean isOverlayOpen() {
        return (launchpad != null && launchpad.isOpen())
                || (controlCenter != null && controlCenter.isOpen())
                || (widgetGallery != null && widgetGallery.isOpen());
    }

    /**
     * Opens the control center on a downward drag that starts on the right half of the home
     * screen, like iPadOS. Once the drag is recognised the touch is cancelled for the views
     * underneath (so an icon under the finger doesn't launch) and the rest of the gesture is
     * consumed here. Returns true while this gesture owns the touch stream.
     */
    private boolean trackControlCenterSwipe(MotionEvent event) {
        int action = event.getActionMasked();
        if (controlSwipeOwned) {
            if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                controlSwipeOwned = false;
            }
            return true;
        }
        if (action == MotionEvent.ACTION_DOWN) {
            controlSwipeStartX = event.getRawX();
            controlSwipeStartY = event.getRawY();
            controlSwipeCandidate = controlCenter != null && !isOverlayOpen() && !homeEdit.isEditing()
                    && controlSwipeStartX > getResources().getDisplayMetrics().widthPixels / 2f;
            return false;
        }
        if (action != MotionEvent.ACTION_MOVE || !controlSwipeCandidate) return false;

        float deltaX = event.getRawX() - controlSwipeStartX;
        float deltaY = event.getRawY() - controlSwipeStartY;
        float threshold = 32f * getResources().getDisplayMetrics().density;
        if (deltaY < threshold || deltaY < Math.abs(deltaX) * 1.25f) return false;

        controlSwipeCandidate = false;
        controlSwipeOwned = true;
        MotionEvent cancel = MotionEvent.obtain(event);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        super.dispatchTouchEvent(cancel);
        longPressDetector.onTouchEvent(cancel);
        cancel.recycle();
        controlCenter.open();
        return true;
    }

    /** Saves a new icon size (design units) and rebuilds the icons. */
    public void setIconSizeDesignPx(float size) {
        new LauncherIconPreferences(this).setSizeDesignPx(size);
        if (homeScreen != null) homeScreen.refreshIcons();
    }

    /** Saves a new icon mask shape and rebuilds the icons. */
    public void setIconMaskShape(AppIconView.MaskShape shape) {
        new LauncherIconPreferences(this).setMaskShape(shape);
        if (homeScreen != null) homeScreen.refreshIcons();
    }

    /** Saves a new icon corner radius (design units) and rebuilds the icons. */
    public void setIconCornerRadiusDesignPx(float radius) {
        new LauncherIconPreferences(this).setCornerRadiusDesignPx(radius);
        if (homeScreen != null) homeScreen.refreshIcons();
    }

    /** Makes the window full screen and immersive (system bars hidden until swiped in). */
    private void configureWindow() {
        Window window = getWindow();
        window.setStatusBarColor(0xff4e4e4e);
        window.setNavigationBarColor(0xff4e4e4e);
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        window.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    /** Turns the home page on a horizontal swipe across the home screen. */
    private void handleHomeSwipe(MotionEvent event) {
        if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            touchStartX = event.getX();
            touchStartY = event.getY();
        } else if (event.getActionMasked() == MotionEvent.ACTION_UP) {
            float deltaX = event.getX() - touchStartX;
            float deltaY = event.getY() - touchStartY;
            float minSwipe = 48f * getResources().getDisplayMetrics().density;
            if (Math.abs(deltaX) > minSwipe && Math.abs(deltaX) > Math.abs(deltaY) * 1.25f) {
                homeScreen.changePage(deltaX < 0);
            }
        }
    }
}
