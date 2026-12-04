package io.github.focus098xdd.luna;

import android.accessibilityservice.AccessibilityService;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * iOS-style AssistiveTouch over every app, as an accessibility service.
 *
 * <p>A floating button (accessibility overlay, so no "draw over apps" permission) can be
 * dragged anywhere, snaps to the nearest side edge, remembers its position and fades when
 * idle. Tapping it grows a dark panel out of the button with Home, Back, Recents,
 * Notifications, Control Center, Lock Screen, Screenshot and volume; tapping outside shrinks
 * it back into the button. System actions use {@link #performGlobalAction}, so no root is
 * needed once the service is on. Luna turns the service on through root when it can
 * ({@link #enable}); otherwise the user turns it on in Accessibility settings.
 */
public class AssistiveTouchService extends AccessibilityService {
    private static final float BUTTON_DP = 60f;
    private static final float EDGE_DP = 6f;
    private static final float PANEL_DP = 300f;
    private static final float ICON_DP = 32f;
    private static final float IDLE_ALPHA = 0.45f;
    private static final long IDLE_DELAY_MS = 3000;
    private static final float MENU_START_SCALE = 0.2f;
    private static final String PREFS = "assistive_touch";
    private static final String PREF_RIGHT = "right";
    private static final String PREF_Y = "y";

    private static AssistiveTouchService instance;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable fadeToIdle = this::fadeButton;
    private WindowManager windowManager;
    private SharedPreferences prefs;
    private AssistiveTouchButton button;
    private WindowManager.LayoutParams buttonParams;
    private ValueAnimator snapAnimator;
    private FrameLayout menuRoot;
    private View panel;

    // ---- Turning the service on and off (called from Luna's home screen) ----

    static ComponentName component(Context context) {
        return new ComponentName(context, AssistiveTouchService.class);
    }

    static boolean isEnabled(Context context) {
        String enabled = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName self = component(context);
        for (String entry : enabled.split(":")) {
            if (self.equals(ComponentName.unflattenFromString(entry))) return true;
        }
        return false;
    }

    /** Adds the service to the enabled list through root, or opens Accessibility settings. */
    static void enable(Context context) {
        String current = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        String self = component(context).flattenToString();
        String updated = current == null || current.isEmpty() ? self : current + ":" + self;
        RootShell.run("settings put secure enabled_accessibility_services '" + updated + "'"
                + " && settings put secure accessibility_enabled 1", (success, output) -> {
            if (success) return;
            Toast.makeText(context, R.string.assistive_touch_enable_manually, Toast.LENGTH_LONG).show();
            Intent intent = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            try {
                context.startActivity(intent);
            } catch (RuntimeException ignored) { }
        });
    }

    static void disable(Context context) {
        if (instance != null) {
            instance.disableSelf();
            return;
        }
        String current = Settings.Secure.getString(context.getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (current == null) return;
        ComponentName self = component(context);
        StringBuilder kept = new StringBuilder();
        for (String entry : current.split(":")) {
            if (entry.isEmpty() || self.equals(ComponentName.unflattenFromString(entry))) continue;
            if (kept.length() > 0) kept.append(':');
            kept.append(entry);
        }
        RootShell.run("settings put secure enabled_accessibility_services '" + kept + "'", (s, o) -> { });
    }

    // ---- Service lifecycle ----

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        windowManager = getSystemService(WindowManager.class);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        showButton();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) { }

    @Override public void onInterrupt() { }

    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Rotation: drop the menu and put the button back on its saved edge.
        closeMenu(false, null);
        if (button != null) {
            restorePosition();
            windowManager.updateViewLayout(button, buttonParams);
        }
    }

    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        closeMenu(false, null);
        if (button != null) {
            windowManager.removeViewImmediate(button);
            button = null;
        }
        if (instance == this) instance = null;
        super.onDestroy();
    }

    // ---- Floating button ----

    private void showButton() {
        button = new AssistiveTouchButton(this);
        int size = dp(BUTTON_DP);
        buttonParams = overlayParams(size, size);
        restorePosition();
        button.setOnTouchListener(new DragListener());
        windowManager.addView(button, buttonParams);
        scheduleIdle();
    }

    private WindowManager.LayoutParams overlayParams(int width, int height) {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(width, height,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        return params;
    }

    private void restorePosition() {
        Point screen = screenSize();
        int size = buttonParams.width;
        int edge = dp(EDGE_DP);
        boolean right = prefs.getBoolean(PREF_RIGHT, true);
        float y = prefs.getFloat(PREF_Y, 0.4f);
        buttonParams.x = right ? screen.x - size - edge : edge;
        buttonParams.y = Math.round(edge + y * Math.max(0, screen.y - size - 2 * edge));
    }

    /** Slides to the nearer side edge, keeps the button on screen, and saves where it is. */
    private void snapToEdge() {
        Point screen = screenSize();
        int size = buttonParams.width;
        int edge = dp(EDGE_DP);
        boolean right = buttonParams.x + size / 2 > screen.x / 2;
        int targetX = right ? screen.x - size - edge : edge;
        int maxY = screen.y - size - edge;
        buttonParams.y = Math.max(edge, Math.min(maxY, buttonParams.y));

        if (snapAnimator != null) snapAnimator.cancel();
        snapAnimator = ValueAnimator.ofInt(buttonParams.x, targetX);
        snapAnimator.setDuration(280);
        snapAnimator.setInterpolator(new OvershootInterpolator(0.8f));
        snapAnimator.addUpdateListener(animation -> {
            if (button == null) return;
            buttonParams.x = (int) animation.getAnimatedValue();
            windowManager.updateViewLayout(button, buttonParams);
        });
        snapAnimator.start();

        float range = Math.max(1, maxY - edge);
        prefs.edit()
                .putBoolean(PREF_RIGHT, right)
                .putFloat(PREF_Y, (buttonParams.y - edge) / range)
                .apply();
    }

    private void fadeButton() {
        if (button != null) button.animate().alpha(IDLE_ALPHA).setDuration(400).start();
    }

    private void wake() {
        handler.removeCallbacks(fadeToIdle);
        if (button != null) button.animate().alpha(1f).setDuration(120).start();
    }

    private void scheduleIdle() {
        handler.removeCallbacks(fadeToIdle);
        handler.postDelayed(fadeToIdle, IDLE_DELAY_MS);
    }

    private final class DragListener implements View.OnTouchListener {
        private final int touchSlop = ViewConfiguration.get(AssistiveTouchService.this).getScaledTouchSlop();
        private float downX;
        private float downY;
        private int startX;
        private int startY;
        private boolean dragging;

        @SuppressLint("ClickableViewAccessibility")
        @Override public boolean onTouch(View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    if (snapAnimator != null) snapAnimator.cancel();
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = buttonParams.x;
                    startY = buttonParams.y;
                    dragging = false;
                    wake();
                    view.animate().scaleX(0.9f).scaleY(0.9f).setDuration(90).start();
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downX;
                    float dy = event.getRawY() - downY;
                    if (!dragging && Math.hypot(dx, dy) > touchSlop) {
                        dragging = true;
                        view.animate().scaleX(1f).scaleY(1f).setDuration(120).start();
                    }
                    if (dragging) {
                        buttonParams.x = Math.round(startX + dx);
                        buttonParams.y = Math.round(startY + dy);
                        windowManager.updateViewLayout(button, buttonParams);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                    if (dragging) {
                        snapToEdge();
                        scheduleIdle();
                    } else {
                        openMenu();
                    }
                    return true;
                case MotionEvent.ACTION_CANCEL:
                    view.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                    snapToEdge();
                    scheduleIdle();
                    return true;
                default:
                    return false;
            }
        }
    }

    // ---- Menu ----

    private void openMenu() {
        if (menuRoot != null || button == null) return;
        handler.removeCallbacks(fadeToIdle);

        // Transparent and full screen: catches taps outside the panel without dimming
        // or otherwise changing what is behind the menu.
        FrameLayout root = new FrameLayout(this);
        root.setOnClickListener(view -> closeMenu(true, null)); // tap outside the panel
        View menuPanel = buildPanel();
        menuPanel.setAlpha(0f);
        int size = dp(PANEL_DP);
        root.addView(menuPanel, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        windowManager.addView(root, overlayParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT));
        menuRoot = root;
        panel = menuPanel;

        button.animate().alpha(0f).setDuration(120).start();
        // Grow out of the button once the panel has a position to measure from.
        menuPanel.post(() -> {
            pivotOnButton(menuPanel);
            menuPanel.setScaleX(MENU_START_SCALE);
            menuPanel.setScaleY(MENU_START_SCALE);
            menuPanel.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(320)
                    .setInterpolator(new OvershootInterpolator(0.9f))
                    .start();
        });
    }

    /** Shrinks the panel back into the button, then runs {@code after} (may be null). */
    private void closeMenu(boolean animated, Runnable after) {
        FrameLayout root = menuRoot;
        View menuPanel = panel;
        menuRoot = null;
        panel = null;
        if (root == null) {
            if (after != null) after.run();
            return;
        }
        Runnable finish = () -> {
            if (root.isAttachedToWindow()) windowManager.removeViewImmediate(root);
            if (button != null) {
                button.animate().alpha(1f).setDuration(150).start();
                scheduleIdle();
            }
            if (after != null) after.run();
        };
        if (!animated) {
            finish.run();
            return;
        }
        pivotOnButton(menuPanel);
        menuPanel.animate().cancel();
        menuPanel.animate().alpha(0f).scaleX(MENU_START_SCALE).scaleY(MENU_START_SCALE)
                .setDuration(200)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(finish)
                .start();
    }

    private void pivotOnButton(View menuPanel) {
        int[] location = new int[2];
        menuPanel.getLocationOnScreen(location);
        float buttonCenterX = buttonParams.x + buttonParams.width / 2f;
        float buttonCenterY = buttonParams.y + buttonParams.height / 2f;
        menuPanel.setPivotX(buttonCenterX - location[0]);
        menuPanel.setPivotY(buttonCenterY - location[1]);
    }

    /** 3 x 3 grid: Notifications / Control Center / Screenshot, Back / Home / Recents,
     *  Volume Down / Lock Screen / Volume Up. */
    private View buildPanel() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setClickable(true); // taps on the panel's padding don't close the menu
        int padding = dp(12);
        grid.setPadding(padding, padding, padding, padding);
        GradientDrawable background = new GradientDrawable();
        background.setColor(0xE61C1C1E); // iOS-style dark panel
        background.setCornerRadius(dp(36));
        grid.setBackground(background);

        boolean controlCenter = ControlCenterController.isAvailable();
        boolean modernActions = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
        addRow(grid,
                item(R.drawable.ic_at_notifications, R.string.at_notifications,
                        () -> closeThen(() -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS))),
                controlCenter
                        ? item(R.drawable.ic_at_control_center, R.string.at_control_center,
                                () -> closeThen(this::openControlCenter))
                        : item(R.drawable.ic_at_control_center, R.string.at_quick_settings,
                                () -> closeThen(() -> performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS))),
                modernActions
                        ? item(R.drawable.ic_at_screenshot, R.string.at_screenshot,
                                () -> closeThen(this::takeScreenshot))
                        : null);
        addRow(grid,
                item(R.drawable.ic_at_back, R.string.at_back,
                        () -> closeThen(() -> performGlobalAction(GLOBAL_ACTION_BACK))),
                item(R.drawable.ic_at_home, R.string.at_home,
                        () -> closeThen(() -> performGlobalAction(GLOBAL_ACTION_HOME))),
                item(R.drawable.ic_at_recents, R.string.at_recents,
                        () -> closeThen(() -> performGlobalAction(GLOBAL_ACTION_RECENTS))));
        addRow(grid,
                item(R.drawable.ic_at_volume_down, R.string.at_volume_down,
                        () -> adjustVolume(AudioManager.ADJUST_LOWER)),
                modernActions
                        ? item(R.drawable.ic_at_lock, R.string.at_lock, () -> closeThen(this::lockScreen))
                        : null,
                item(R.drawable.ic_at_volume_up, R.string.at_volume_up,
                        () -> adjustVolume(AudioManager.ADJUST_RAISE)));
        return grid;
    }

    private void addRow(LinearLayout grid, View... items) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (View item : items) {
            View cell = item != null ? item : new View(this); // keeps the 3-column grid
            row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        }
        grid.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
    }

    @SuppressLint("ClickableViewAccessibility")
    private View item(int iconRes, int labelRes, Runnable action) {
        LinearLayout item = new LinearLayout(this);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setClickable(true);
        item.setContentDescription(getString(labelRes));

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        item.addView(icon, new LinearLayout.LayoutParams(dp(ICON_DP), dp(ICON_DP)));

        TextView label = new TextView(this);
        label.setText(labelRes);
        label.setTextColor(0xFFFFFFFF);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) label.setTypeface(getResources().getFont(R.font.inter));
        label.setGravity(Gravity.CENTER);
        label.setMaxLines(1);
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelParams.topMargin = dp(6);
        item.addView(label, labelParams);

        item.setOnTouchListener((view, event) -> {
            int action2 = event.getActionMasked();
            if (action2 == MotionEvent.ACTION_DOWN) {
                view.animate().scaleX(0.88f).scaleY(0.88f).alpha(0.6f).setDuration(80).start();
            } else if (action2 == MotionEvent.ACTION_UP || action2 == MotionEvent.ACTION_CANCEL) {
                view.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(180)
                        .setInterpolator(new DecelerateInterpolator()).start();
            }
            return false;
        });
        item.setOnClickListener(view -> action.run());
        return item;
    }

    // ---- Actions ----

    private void closeThen(Runnable action) {
        closeMenu(true, action);
    }

    private void adjustVolume(int direction) {
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio != null) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
        }
    }

    private void openControlCenter() {
        // A HOME intent brings back the existing home-screen instance (onNewIntent); a plain
        // intent would start a second MainActivity in a new task.
        Intent intent = new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .setClass(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(MainActivity.EXTRA_OPEN_CONTROL_CENTER, true);
        try {
            startActivity(intent);
        } catch (RuntimeException ignored) { }
    }

    private void lockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    /** Hides the button so it isn't in the screenshot, like iOS. */
    private void takeScreenshot() {
        if (button == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        button.setVisibility(View.INVISIBLE);
        handler.postDelayed(() -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
        }, 150);
        handler.postDelayed(() -> {
            if (button != null) button.setVisibility(View.VISIBLE);
        }, 1500);
    }

    // ---- Helpers ----

    @SuppressWarnings("deprecation") // getRealSize is the pre-API 30 way.
    private Point screenSize() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Rect bounds = windowManager.getCurrentWindowMetrics().getBounds();
            return new Point(bounds.width(), bounds.height());
        }
        Point size = new Point();
        windowManager.getDefaultDisplay().getRealSize(size);
        return size;
    }

    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
