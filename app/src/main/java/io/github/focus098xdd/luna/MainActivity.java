package io.github.focus098xdd.luna;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.Menu;
import android.view.MenuItem;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.util.List;

public class MainActivity extends Activity {
    /** Set by AssistiveTouch's "Control Center" item: open the control center on arrival. */
    static final String EXTRA_OPEN_CONTROL_CENTER = "io.github.focus098xdd.luna.OPEN_CONTROL_CENTER";
    private static final int MENU_ASSISTIVE_TOUCH = 100;

    private HomeScreenController homeScreen;
    private LaunchpadController launchpad;
    private ControlCenterController controlCenter;
    private WallpaperController wallpaper;
    private GestureDetector longPressDetector;
    private float touchStartX;
    private float touchStartY;
    /** Control center swipe: a downward drag that starts on the right half of the home screen. */
    private boolean controlSwipeCandidate;
    private boolean controlSwipeOwned;
    private float controlSwipeStartX;
    private float controlSwipeStartY;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        configureWindow();

        LauncherAppRepository appRepository = new LauncherAppRepository(this);
        LauncherIconPreferences iconPreferences = new LauncherIconPreferences(this);
        DesignScale scale = new DesignScale(this);
        AppIconFactory icons = new AppIconFactory(this, appRepository, iconPreferences, scale);
        List<LauncherApp> apps = appRepository.getLaunchableApps();

        homeScreen = new HomeScreenController(this, icons, scale, apps, () -> launchpad.open());
        View root = homeScreen.createView();
        launchpad = new LaunchpadController(this, root.findViewById(R.id.launchpad), icons, scale, apps);
        // The control center needs root to switch Wi-Fi / Bluetooth, so it is root-only.
        if (ControlCenterController.isAvailable()) {
            controlCenter = new ControlCenterController(this, root.findViewById(R.id.control_center),
                    root.findViewById(R.id.home_content), scale);
            root.findViewById(R.id.status_column).setOnClickListener(view -> controlCenter.open());
        } else {
            root.findViewById(R.id.status_column).setClickable(false);
        }
        wallpaper = new WallpaperController(this, root, scale);
        wallpaper.loadSaved();
        setContentView(root);

        // GestureDetector only reports a long press if the finger stays put, so swipes never trigger it.
        longPressDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public void onLongPress(MotionEvent event) {
                if (!isOverlayOpen() && homeScreen.isEmptyAt(event.getRawX(), event.getRawY())) {
                    wallpaper.showMenu(event.getRawX(), event.getRawY(), homeMenuExtension);
                }
            }
        });
        if (getIntent().getBooleanExtra(EXTRA_OPEN_CONTROL_CENTER, false) && controlCenter != null) {
            root.post(controlCenter::open);
        }
    }

    /** Adds an "AssistiveTouch" on/off item to the long-press menu. */
    private final WallpaperController.MenuExtension homeMenuExtension = new WallpaperController.MenuExtension() {
        @Override public void addItems(Menu menu) {
            menu.add(0, MENU_ASSISTIVE_TOUCH, 10, R.string.assistive_touch)
                    .setCheckable(true)
                    .setChecked(AssistiveTouchService.isEnabled(MainActivity.this));
        }

        @Override public boolean onItemClick(MenuItem item) {
            if (item.getItemId() != MENU_ASSISTIVE_TOUCH) return false;
            if (AssistiveTouchService.isEnabled(MainActivity.this)) {
                AssistiveTouchService.disable(MainActivity.this);
            } else {
                AssistiveTouchService.enable(MainActivity.this);
            }
            return true;
        }
    };

    @SuppressWarnings("deprecation") // Plain Activity has no ActivityResult API.
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (wallpaper == null || !wallpaper.onActivityResult(requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (homeScreen != null) homeScreen.refreshBatteryWifi();
        if (controlCenter != null) controlCenter.onResume();
    }

    /** Pressing Home while Luna is in front closes the launchpad and control center. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (launchpad != null) launchpad.close();
        if (controlCenter == null) return;
        if (intent.getBooleanExtra(EXTRA_OPEN_CONTROL_CENTER, false)) {
            controlCenter.open();
        } else {
            controlCenter.close();
        }
    }

    /** API 33+ uses the launchpad's OnBackInvokedCallback instead. */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (controlCenter != null && controlCenter.isOpen()) {
            controlCenter.close();
        } else if (launchpad != null && launchpad.isOpen()) {
            launchpad.close();
        } else {
            super.onBackPressed();
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (homeScreen != null && trackControlCenterSwipe(event)) return true;
        // The launchpad and control center handle their own touches while open.
        if (homeScreen != null && !isOverlayOpen()) {
            handleHomeSwipe(event);
            longPressDetector.onTouchEvent(event);
        }
        return super.dispatchTouchEvent(event);
    }

    private boolean isOverlayOpen() {
        return (launchpad != null && launchpad.isOpen())
                || (controlCenter != null && controlCenter.isOpen());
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
            controlSwipeCandidate = controlCenter != null && !isOverlayOpen()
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

    public void setIconSizeDesignPx(float size) {
        new LauncherIconPreferences(this).setSizeDesignPx(size);
        if (homeScreen != null) homeScreen.refreshIcons();
    }

    public void setIconMaskShape(AppIconView.MaskShape shape) {
        new LauncherIconPreferences(this).setMaskShape(shape);
        if (homeScreen != null) homeScreen.refreshIcons();
    }

    public void setIconCornerRadiusDesignPx(float radius) {
        new LauncherIconPreferences(this).setCornerRadiusDesignPx(radius);
        if (homeScreen != null) homeScreen.refreshIcons();
    }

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
