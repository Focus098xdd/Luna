package io.github.focus098xdd.luna;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.util.List;

public class MainActivity extends Activity {
    private HomeScreenController homeScreen;
    private LaunchpadController launchpad;
    private WallpaperController wallpaper;
    private GestureDetector longPressDetector;
    private float touchStartX;
    private float touchStartY;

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
        wallpaper = new WallpaperController(this, root, scale);
        wallpaper.loadSaved();
        setContentView(root);

        // GestureDetector only reports a long press if the finger stays put, so swipes never trigger it.
        longPressDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public void onLongPress(MotionEvent event) {
                if (!launchpad.isOpen() && homeScreen.isEmptyAt(event.getRawX(), event.getRawY())) {
                    wallpaper.showMenu(event.getRawX(), event.getRawY());
                }
            }
        });
    }

    @SuppressWarnings("deprecation") // Plain Activity has no ActivityResult API.
    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (wallpaper == null || !wallpaper.onActivityResult(requestCode, resultCode, data)) {
            super.onActivityResult(requestCode, resultCode, data);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (homeScreen != null) homeScreen.refreshBatteryWifi();
    }

    /** Pressing Home while Luna is in front closes the launchpad. */
    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (launchpad != null) launchpad.close();
    }

    /** API 33+ uses the launchpad's OnBackInvokedCallback instead. */
    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (launchpad != null && launchpad.isOpen()) {
            launchpad.close();
        } else {
            super.onBackPressed();
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        // The launchpad handles its own swipes while it is open.
        if (homeScreen != null && (launchpad == null || !launchpad.isOpen())) {
            handleHomeSwipe(event);
            longPressDetector.onTouchEvent(event);
        }
        return super.dispatchTouchEvent(event);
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
