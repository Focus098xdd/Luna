package io.github.focus098xdd.luna;

import android.app.Activity;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import java.util.List;

public class MainActivity extends Activity {
    private HomeScreenController homeScreen;
    private float touchStartX;
    private float touchStartY;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        configureWindow();

        LauncherAppRepository appRepository = new LauncherAppRepository(this);
        LauncherIconPreferences iconPreferences = new LauncherIconPreferences(this);
        List<LauncherApp> apps = appRepository.getLaunchableApps();
        homeScreen = new HomeScreenController(this, appRepository, iconPreferences, apps);
        setContentView(homeScreen.createView());
    }

    @Override protected void onResume() {
        super.onResume();
        if (homeScreen != null) homeScreen.refreshBatteryWifi();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (homeScreen != null) handleHomeSwipe(event);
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
