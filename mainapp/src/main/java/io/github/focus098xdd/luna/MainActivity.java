package io.github.focus098xdd.luna;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.LauncherApps;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.UserHandle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.VelocityTracker;
import android.view.View;
import android.view.ViewConfiguration;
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
import io.github.focus098xdd.luna.keys.PowerHold;
import io.github.focus098xdd.luna.launchpad.LaunchpadController;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.ui.LunaTheme;
import io.github.focus098xdd.luna.system.RootShell;
import io.github.focus098xdd.luna.system.ShizukuShell;
import io.github.focus098xdd.luna.system.Updater;
import io.github.focus098xdd.luna.wallpaper.WallpaperController;
import io.github.focus098xdd.luna.widgets.PhotoStore;
import io.github.focus098xdd.luna.widgets.WeatherStore;
import io.github.focus098xdd.luna.widgets.WidgetGalleryController;

import java.time.LocalDate;
import java.util.List;

public class MainActivity extends Activity {
    private static final int REQUEST_BLUETOOTH_STATUS_PERMISSION = 3301;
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
    private final Runnable reloadApps = () -> showApps(appRepository.getLaunchableApps());
    private final Runnable checkApps = this::checkApps;
    private final Runnable checkUpdate = () -> Updater.onHome(this);
    /** The apps home and launchpad were last built with. */
    private List<LauncherApp> apps;
    /** The day LunaCalendar's icon shows. */
    private LocalDate iconDay = LocalDate.now();
    private final BroadcastReceiver dayReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            checkApps();
        }
    };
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
    private float homeSwipeStartX;
    private float homeSwipeStartY;
    private float homeSwipeDragStartX;
    private float homeSwipeLastDx;
    private int homeSwipeSlop;
    private boolean homeSwipeCandidate;
    private boolean homeSwipeOwned;
    private VelocityTracker homeSwipeVelocity;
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
        homeSwipeSlop = ViewConfiguration.get(this).getScaledTouchSlop();
        settingsStamp = SettingsActivity.changeStamp(this);
        PowerHold.release(this); // Luna is in front, so LunaCamera isn't
        LunaModules.start(this);
        // Luna is portrait on a phone and landscape on a tablet.
        setRequestedOrientation(DesignScale.isPhoneScreen(this)
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                : ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        configureWindow();

        appRepository = new LauncherAppRepository(this);
        LauncherIconPreferences iconPreferences = new LauncherIconPreferences(this);
        DesignScale scale = new DesignScale(this);
        icons = new AppIconFactory(this, appRepository, iconPreferences, scale);
        apps = appRepository.getLaunchableApps();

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
                openPrivilegedControlCenter();
            });
        } else {
            root.findViewById(R.id.status_column).setClickable(false);
        }
        applyLiquidGlass(root, scale);
        wallpaper = new WallpaperController(this, root, scale);
        wallpaper.loadSaved();
        setContentView(root);
        requestBluetoothStatusPermission();
        widgetGallery = new WidgetGalleryController(this, (ViewGroup) root, root.findViewById(R.id.home_content),
                scale, (kind, size, provider) -> {
                    homeEdit.exitEditMode();
                    homeScreen.addWidget(kind, size, provider);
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
        IntentFilter newDay = new IntentFilter(Intent.ACTION_DATE_CHANGED);
        newDay.addAction(Intent.ACTION_TIME_CHANGED);
        newDay.addAction(Intent.ACTION_TIMEZONE_CHANGED);
        registerReceiver(dayReceiver, newDay);
    }

    /** Bluetooth connection state requires runtime access on Android 12+. */
    private void requestBluetoothStatusPermission() {
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
                && checkSelfPermission(android.Manifest.permission.BLUETOOTH_CONNECT)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { android.Manifest.permission.BLUETOOTH_CONNECT,
                            android.Manifest.permission.BLUETOOTH_SCAN },
                    REQUEST_BLUETOOTH_STATUS_PERMISSION);
        }
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions,
                                                      int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_BLUETOOTH_STATUS_PERMISSION) {
            io.github.focus098xdd.luna.home.BluetoothStatusIcon icon = findViewById(R.id.bluetooth_status);
            if (icon != null) icon.refreshStatus();
            com.example.luna.feature.apple.AirPods.sync(this);
        }
    }

    /** Opens the control center after Shizuku grants its shell permission, when su is absent. */
    private void openPrivilegedControlCenter() {
        if (controlCenter == null) return;
        if (RootShell.isSuInstalled()) {
            controlCenter.open();
            return;
        }
        ShizukuShell.requestPermission(granted -> {
            if (granted && controlCenter != null) {
                controlCenter.open();
            } else {
                android.widget.Toast.makeText(this, R.string.shizuku_permission_denied,
                        android.widget.Toast.LENGTH_SHORT).show();
            }
        });
    }

    /** Stops listening for app installs and drops pending callbacks. */
    @Override protected void onDestroy() {
        LauncherApps launcherApps = getSystemService(LauncherApps.class);
        if (launcherApps != null) launcherApps.unregisterCallback(packageCallback);
        unregisterReceiver(dayReceiver);
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    /** Package events come in bursts (e.g. an update removes then adds); reload once. */
    private void scheduleReload() {
        handler.removeCallbacks(reloadApps);
        handler.postDelayed(reloadApps, 300);
    }

    /** Rebuilds home and launchpad only if the installed apps or the day differ from what they show. */
    private void checkApps() {
        List<LauncherApp> installed = appRepository.getLaunchableApps();
        if (!LauncherApp.sameApps(apps, installed) || !iconDay.equals(LocalDate.now())) showApps(installed);
    }

    /** Rebuilds home and launchpad with these apps and fresh icons. */
    private void showApps(List<LauncherApp> installed) {
        apps = installed;
        iconDay = LocalDate.now();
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
        // PackageManager can briefly return an empty launcher list during boot/package scans.
        // Re-query on resume so a transient startup result never leaves the launcher empty, but
        // rebuild only on a difference: rebuilding all pages on every return home stutters.
        if (appRepository != null) {
            handler.removeCallbacks(checkApps);
            handler.postDelayed(checkApps, 300);
        }
        if (homeScreen != null) homeScreen.refreshBatteryWifi();
        io.github.focus098xdd.luna.home.BluetoothStatusIcon bluetoothStatus =
                findViewById(R.id.bluetooth_status);
        if (bluetoothStatus != null) bluetoothStatus.refreshStatus();
        WeatherStore.refreshTrackedLocation(this);
        if (controlCenter != null) controlCenter.onResume();
        handler.removeCallbacks(checkUpdate);
        handler.postDelayed(checkUpdate, 1000); // after the way back home has been drawn
    }

    /** Pressing Home while Luna is in front closes the launchpad and control center. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (homeEdit != null) homeEdit.exitEditMode();
        if (homeScreen != null) homeScreen.closeFolder();
        if (launchpad != null) launchpad.close();
        if (widgetGallery != null) widgetGallery.close();
        if (controlCenter != null) controlCenter.close();
    }

    /** API 33+ uses the launchpad's OnBackInvokedCallback instead. */
    @SuppressWarnings("deprecation")
    @SuppressLint("GestureBackNavigation") // only reached below Android 13; 13+ uses OnBackInvokedCallback
    @Override public void onBackPressed() {
        if (homeScreen != null && homeScreen.isFolderOpen()) {
            homeScreen.closeFolder();
        } else if (homeEdit != null && homeEdit.isEditing()) {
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
        if (homeEdit != null && (homeEdit.isTracking() || !isOverlayOpen() || launchpad.isOpen()
                || homeScreen.isFolderOpen())
                && homeEdit.dispatchTouch(event)) {
            return true;
        }
        if (homeScreen != null && trackControlCenterSwipe(event)) return true;
        // The launchpad and control center handle their own touches while open.
        if (homeScreen != null && !isOverlayOpen()) {
            if (handleHomeSwipe(event)) return true;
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

    /** True while the launchpad, a folder, the control center or the widget gallery covers the home screen. */
    private boolean isOverlayOpen() {
        return (launchpad != null && launchpad.isOpen())
                || (homeScreen != null && homeScreen.isFolderOpen())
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

    /** Tracks phone and tablet page swipes so the grid follows the finger and settles on release. */
    private boolean handleHomeSwipe(MotionEvent event) {
        int action = event.getActionMasked();
        if (homeSwipeOwned) {
            if (action == MotionEvent.ACTION_MOVE) {
                if (homeSwipeVelocity != null) homeSwipeVelocity.addMovement(event);
                homeSwipeLastDx = event.getRawX() - homeSwipeDragStartX;
                homeScreen.dragPage(homeSwipeLastDx);
            } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
                float velocity = 0f;
                if (homeSwipeVelocity != null && action == MotionEvent.ACTION_UP) {
                    homeSwipeVelocity.addMovement(event);
                    homeSwipeVelocity.computeCurrentVelocity(1000);
                    velocity = homeSwipeVelocity.getXVelocity();
                    homeSwipeLastDx = event.getRawX() - homeSwipeDragStartX;
                    homeScreen.dragPage(homeSwipeLastDx);
                }
                homeScreen.releasePage(action == MotionEvent.ACTION_UP ? homeSwipeLastDx : 0f, velocity);
                finishHomeSwipe();
            }
            return true;
        }

        if (action == MotionEvent.ACTION_DOWN) {
            homeSwipeCandidate = !homeEdit.isEditing();
            homeSwipeStartX = event.getRawX();
            homeSwipeStartY = event.getRawY();
            homeSwipeLastDx = 0f;
            if (homeSwipeVelocity == null) homeSwipeVelocity = VelocityTracker.obtain();
            else homeSwipeVelocity.clear();
            homeSwipeVelocity.addMovement(event);
        } else if (action == MotionEvent.ACTION_MOVE && homeSwipeCandidate) {
            if (homeSwipeVelocity != null) homeSwipeVelocity.addMovement(event);
            float dx = event.getRawX() - homeSwipeStartX;
            float dy = event.getRawY() - homeSwipeStartY;
            if (Math.abs(dx) <= homeSwipeSlop || Math.abs(dx) <= Math.abs(dy) * 1.2f) return false;
            homeSwipeOwned = true;
            homeSwipeCandidate = false;
            homeSwipeDragStartX = homeSwipeStartX + Math.signum(dx) * homeSwipeSlop;
            MotionEvent cancel = MotionEvent.obtain(event);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);
            longPressDetector.onTouchEvent(cancel);
            cancel.recycle();
            homeSwipeLastDx = event.getRawX() - homeSwipeDragStartX;
            homeScreen.dragPage(homeSwipeLastDx);
            return true;
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            homeSwipeCandidate = false;
            if (homeSwipeVelocity != null) homeSwipeVelocity.clear();
        }
        return false;
    }

    /** Releases gesture velocity state after the page pager takes over. */
    private void finishHomeSwipe() {
        homeSwipeOwned = false;
        homeSwipeCandidate = false;
        homeSwipeLastDx = 0f;
        if (homeSwipeVelocity != null) homeSwipeVelocity.clear();
    }
}
