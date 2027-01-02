package io.github.focus098xdd.luna;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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
import android.os.SystemClock;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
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

import androidx.core.content.ContextCompat;

import com.example.luna.feature.key.KeyHost;
import com.example.luna.feature.key.LunaKeyService;
import com.example.luna.feature.link.LunaConnect;

import io.github.focus098xdd.luna.apps.LauncherApp;
import io.github.focus098xdd.luna.apps.LauncherAppRepository;
import io.github.focus098xdd.luna.camera.CameraActivity;
import io.github.focus098xdd.luna.controlcenter.ControlCenterController;
import io.github.focus098xdd.luna.controlcenter.ControlCenterLayout;
import io.github.focus098xdd.luna.keys.KeyAction;
import io.github.focus098xdd.luna.keys.PowerHold;
import io.github.focus098xdd.luna.link.RemoteTouch;
import io.github.focus098xdd.luna.overlay.AssistiveTouchButton;
import io.github.focus098xdd.luna.overlay.DynamicIsland;
import io.github.focus098xdd.luna.overlay.StandbyMode;
import io.github.focus098xdd.luna.system.Flashlight;
import io.github.focus098xdd.luna.system.RootShell;
import io.github.focus098xdd.luna.system.ShizukuShell;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.ui.LunaTheme;

import java.io.Closeable;
import java.util.function.Consumer;

import rikka.shizuku.Shizuku;

/**
 * iOS-style AssistiveTouch over every app, as an accessibility service.
 *
 * <p>A floating button (accessibility overlay, so no "draw over apps" permission) can be
 * dragged anywhere, snaps to the nearest side edge, remembers its position and fades when
 * idle. Tapping it grows a dark panel out of the button with Home, Back, Recents,
 * Notifications, Control Center, Lock Screen, Screenshot and volume; tapping outside shrinks
 * it back into the button. System actions use {@link #performGlobalAction}, so no root is
 * needed once the service is on. Control Center opens Luna's control center right over the
 * current app, in its own overlay window (blurring the app behind it where the device allows
 * cross-window blur); it closes like on the home screen, or when another app comes to front.
 *
 * <p>The same service also shows the {@link DynamicIsland}. The button and the island are
 * switched separately in Luna Settings ({@link #setButtonOn}, {@link DynamicIsland#setEnabled});
 * the service runs while either is on ({@link #sync}) and follows those preferences live. Luna turns the service on through root when it can
 * ({@link #enable}); otherwise the user turns it on in Accessibility settings.
 *
 * <p>{@link LunaKeyService} lives here too: it gets the device's buttons and says what to do for them ({@link KeyAction}).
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
    private static final String PREF_BUTTON = "button";
    /** Window changes this soon after the control center opens are its own, not an app switch. */
    private static final long CONTROL_CENTER_SETTLE_MS = 600;
    private static final String SYSTEM_UI = "com.android.systemui";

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
    private DynamicIsland island;
    private SharedPreferences islandPrefs;
    private StandbyMode standby;
    private SharedPreferences standbyPrefs;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener = (changed, key) -> {
        if (changed == prefs && PREF_BUTTON.equals(key)) {
            if (isButtonPref(this)) showButton(); else hideButton();
        } else if (changed == islandPrefs && island != null) {
            if (DynamicIsland.isPlacement(key)) island.layout(); else island.applyPrefs();
        } else if (changed == standbyPrefs && standby != null) {
            standby.refreshState();
        }
    };
    private ControlCenterLayout controlCenterRoot;
    private ControlCenterController controlCenter;
    private long controlCenterOpenedAt;
    /** Shizuku started after Luna: the power button can be read from now on, and who is calling be shown. */
    private final Shizuku.OnBinderReceivedListener shizukuListener = () -> {
        LunaKeyService.refresh();
        if (island != null) island.applyPrefs();
    };
    private final BroadcastReceiver cameraReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            LunaKeyService.setCamera(intent.getBooleanExtra(CameraActivity.EXTRA_FRONT, false));
        }
    };

    // ---- Turning the service on and off (called from Luna's home screen) ----

    /** This service's component, as stored in the enabled accessibility services setting. */
    static ComponentName component(Context context) {
        return new ComponentName(context, AssistiveTouchService.class);
    }

    /** True if Android lists this service as an enabled accessibility service. */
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

    /** Adds the service to the enabled list as root or through Shizuku (it asks first), or opens Accessibility settings. */
    static void enable(Context context) {
        if (RootShell.isSuInstalled()) addToEnabled(context);
        else ShizukuShell.requestPermission(granted -> addToEnabled(context));
    }

    private static void addToEnabled(Context context) {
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

    /** The floating button's own switch (the service may still run for the Dynamic Island). */
    private static boolean isButtonPref(Context context) {
        return context.getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean(PREF_BUTTON, false);
    }

    /** True if the floating button is shown (service enabled and its switch on). */
    static boolean isButtonOn(Context context) {
        return isEnabled(context) && isButtonPref(context);
    }

    /** Saves the button's switch from Luna Settings and starts or stops the service to match. */
    static void setButtonOn(Context context, boolean on) {
        context.getSharedPreferences(PREFS, MODE_PRIVATE).edit().putBoolean(PREF_BUTTON, on).apply();
        sync(context);
    }

    /** Runs the service while AssistiveTouch, Dynamic Island, Standby mode, LunaKeyService or LunaConnect's remote control is on. */
    public static void sync(Context context) {
        boolean wanted = isButtonPref(context) || DynamicIsland.isEnabled(context)
                || StandbyMode.isEnabled(context) || LunaKeyService.isOn(context)
                || LunaConnect.isOn(context) && LunaConnect.sharesScreen(context);
        boolean enabled = isEnabled(context);
        if (wanted && !enabled) {
            enable(context);
        } else if (!wanted && enabled) {
            disable(context);
        }
    }

    /** Turns the service off: disableSelf() when running, else removes it from the setting via root. */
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

    /** Service started: shows the button and Dynamic Island as their switches say, and follows changes. */
    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        LunaConnect.input = new RemoteTouch(this);
        windowManager = getSystemService(WindowManager.class);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);
        islandPrefs = DynamicIsland.prefs(this);
        standbyPrefs = StandbyMode.prefs(this);
        prefs.registerOnSharedPreferenceChangeListener(prefsListener);
        islandPrefs.registerOnSharedPreferenceChangeListener(prefsListener);
        standbyPrefs.registerOnSharedPreferenceChangeListener(prefsListener);
        if (isButtonPref(this)) showButton();
        island = new DynamicIsland(this, windowManager);
        island.applyPrefs();
        standby = new StandbyMode(this, windowManager);
        standby.start();
        PowerHold.release(this);
        LunaKeyService.start(this, keyHost);
        Shizuku.addBinderReceivedListener(shizukuListener);
        ContextCompat.registerReceiver(this, cameraReceiver, new IntentFilter(CameraActivity.ACTION_FRONT), ContextCompat.RECEIVER_NOT_EXPORTED);
    }

    /** Another app or the home screen came to front: close the control center. */
    @Override public void onAccessibilityEvent(AccessibilityEvent event) {
        if (standby != null) standby.onWindowChanged();
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        CharSequence pkg = event.getPackageName();
        CharSequence cls = event.getClassName();
        if (pkg == null || SYSTEM_UI.contentEquals(pkg)) return; // volume panel, shade, ...
        // Luna's own overlays and toasts aren't app switches; its activities are.
        if (getPackageName().contentEquals(pkg) && (cls == null || !cls.toString().endsWith("Activity"))) return;
        // LunaCamera tells of itself (cameraReceiver), but can't any more once it has crashed.
        LunaKeyService.setCamera(cls != null && CameraActivity.class.getName().contentEquals(cls));
        if (controlCenter != null
                && SystemClock.uptimeMillis() - controlCenterOpenedAt >= CONTROL_CENTER_SETTLE_MS) controlCenter.close();
    }

    /** A button of the device, before anyone else gets it; only while LunaKeyService asks for them. */
    @Override protected boolean onKeyEvent(KeyEvent event) {
        return LunaKeyService.onKey(event);
    }

    /** Required by AccessibilityService; there is no feedback to interrupt. */
    @Override public void onInterrupt() { }

    /** Rotation: closes the menu and control center and puts the button back on its saved edge. */
    @Override public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        // Rotation: drop the menu and control center, put the button back on its saved edge.
        closeMenu(false, null);
        removeControlCenter();
        if (button != null) {
            restorePosition();
            windowManager.updateViewLayout(button, buttonParams);
        }
        if (island != null) island.layout();
        if (standby != null) standby.refreshState();
    }

    /** Service stopping: removes every overlay window and stops listening to preferences. */
    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        closeMenu(false, null);
        removeControlCenter();
        hideButton();
        if (island != null) island.stop();
        if (standby != null) standby.stop();
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
        if (islandPrefs != null) islandPrefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
        if (standbyPrefs != null) standbyPrefs.unregisterOnSharedPreferenceChangeListener(prefsListener);
        if (instance == this) {
            instance = null;
            LunaConnect.input = null;
            LunaKeyService.stop();
        }
        if (prefs != null) unregisterReceiver(cameraReceiver);
        Shizuku.removeBinderReceivedListener(shizukuListener);
        super.onDestroy();
    }

    // ---- Floating button ----

    /** Adds the floating button window at its saved position and starts the idle fade timer. */
    private void showButton() {
        if (button != null) return;
        button = new AssistiveTouchButton(this);
        int size = dp(BUTTON_DP);
        buttonParams = overlayParams(size, size);
        restorePosition();
        button.setOnTouchListener(new DragListener());
        windowManager.addView(button, buttonParams);
        scheduleIdle();
    }

    /** Removes the floating button window (and an open menu). */
    private void hideButton() {
        closeMenu(false, null);
        handler.removeCallbacks(fadeToIdle);
        if (snapAnimator != null) snapAnimator.cancel();
        if (button == null) return;
        if (button.isAttachedToWindow()) windowManager.removeViewImmediate(button);
        button = null;
    }

    /** Window parameters for a non-focusable accessibility overlay of the given size. */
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

    /** Places the button on its saved side edge and height. */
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

    /** Fades the idle button to its translucent resting look. */
    private void fadeButton() {
        if (button != null) button.animate().alpha(IDLE_ALPHA).setDuration(400).start();
    }

    /** Makes the button fully opaque again and cancels the idle fade. */
    private void wake() {
        handler.removeCallbacks(fadeToIdle);
        if (button != null) button.animate().alpha(1f).setDuration(120).start();
    }

    /** Restarts the countdown to the idle fade. */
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

        /** Drags the button with the finger, or opens the menu on a tap. */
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

    /** Shows the 3 x 3 menu, growing out of the button, in a full-screen window that closes on outside taps. */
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

    /** Sets the panel's scale pivot to the button's centre so it grows from / shrinks into it. */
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
        // Dark glass: a faint top-lit gradient and a luminous hairline border. (No blur: the
        // app behind isn't Luna's to sample, and cross-window blur is often unavailable.)
        GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] { 0xE0343438, 0xEB1C1C1E });
        background.setCornerRadius(dp(36));
        background.setStroke(Math.max(1, dp(1)), 0x38FFFFFF);
        grid.setBackground(background);

        boolean controlCenter = ControlCenterController.isAvailable();
        boolean modernActions = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P;
        addRow(grid,
                item(R.drawable.ic_at_notifications, R.string.at_notifications,
                        () -> closeThen(() -> openControlCenter(true))),
                controlCenter
                        ? item(R.drawable.ic_at_control_center, R.string.at_control_center,
                                () -> closeThen(() -> openControlCenter(false)))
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

    /** Adds one row of menu items (null keeps an empty cell) to the grid. */
    private void addRow(LinearLayout grid, View... items) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (View item : items) {
            View cell = item != null ? item : new View(this); // keeps the 3-column grid
            row.addView(cell, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1));
        }
        grid.addView(row, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
    }

    /** One menu item: icon over label, with a press animation, running action on tap. */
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

    /** Closes the menu with its animation, then runs action. */
    private void closeThen(Runnable action) {
        closeMenu(true, action);
    }

    /** Raises or lowers the media volume and shows the system volume panel. */
    private void adjustVolume(int direction) {
        AudioManager audio = getSystemService(AudioManager.class);
        if (audio != null) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
        }
    }

    /**
     * Shows the control center over whatever app is open, in a full-screen accessibility
     * overlay. Focusable (unlike the button), so it gets Back. Styled with Luna's own theme,
     * sized on the same 1200-wide design canvas as the home screen.
     */
    /**
     * {@code notificationsOnly}: just Luna's Notification Center (the control center's
     * notification column, centred), for the Notifications item.
     */
    private void openControlCenter(boolean notificationsOnly) {
        if (controlCenter != null) return;
        if (!notificationsOnly && !RootShell.isSuInstalled() && !ShizukuShell.hasPermission()) {
            ShizukuShell.requestPermission(granted -> {
                if (granted) openControlCenter(false);
            });
            return;
        }
        Context themed = new ContextThemeWrapper(
                createConfigurationContext(LunaTheme.override(this)), R.style.Theme_Luna);
        int layout = DesignScale.isPhoneScreen(themed)
                ? R.layout.control_center_phone : R.layout.control_center;
        ControlCenterLayout root = (ControlCenterLayout) LayoutInflater.from(themed)
                .inflate(layout, null, false);
        DesignScale scale = new DesignScale(themed);
        scale.scaleInflatedTree(root);
        if (notificationsOnly) showNotificationsOnly(root, scale);

        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) params.setFitInsetsTypes(0);
        ControlCenterController.BackdropBlur blur = null;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && windowManager.isCrossWindowBlurEnabled()) {
            // Blurs the app behind the window; animated with the dim by the controller.
            params.flags |= WindowManager.LayoutParams.FLAG_BLUR_BEHIND;
            params.setBlurBehindRadius(0);
            blur = radius -> {
                if (!root.isAttachedToWindow()) return;
                params.setBlurBehindRadius(Math.round(radius));
                windowManager.updateViewLayout(root, params);
            };
        }

        ControlCenterController controller = new ControlCenterController(themed, root, blur, scale);
        controller.setOnHidden(() -> {
            if (controlCenter == controller) removeControlCenter();
        });
        windowManager.addView(root, params);
        controlCenterRoot = root;
        controlCenter = controller;
        controlCenterOpenedAt = SystemClock.uptimeMillis();
        controller.open();
        if (button != null) button.setVisibility(View.INVISIBLE); // hidden like on iOS
    }

    /** Hides the control center's modules and centres its notification column (the Notifications item). */
    private static void showNotificationsOnly(ControlCenterLayout root, DesignScale scale) {
        int[] modules = { R.id.control_wifi, R.id.control_bluetooth, R.id.control_media,
                R.id.control_brightness_module, R.id.control_volume_module };
        for (int id : modules) root.findViewById(id).setVisibility(View.GONE);
        View column = root.findViewById(R.id.control_notifications);
        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) column.getLayoutParams();
        int screenWidth = root.getResources().getDisplayMetrics().widthPixels;
        params.setMarginStart(Math.max(0, (screenWidth - params.width) / 2));
        params.leftMargin = params.getMarginStart();
        column.setLayoutParams(params);
    }

    /** Takes the control center window down at once (no animation). */
    private void removeControlCenter() {
        ControlCenterController controller = controlCenter;
        ControlCenterLayout root = controlCenterRoot;
        controlCenter = null;
        controlCenterRoot = null;
        if (controller == null) return;
        controller.close(); // stops its live updates; the animation dies with the window
        if (root.isAttachedToWindow()) windowManager.removeViewImmediate(root);
        if (button != null) button.setVisibility(View.VISIBLE);
    }

    /** Locks the device (Android 9+). */
    private void lockScreen() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN);
    }

    /** Hides the button so it isn't in the screenshot, like iOS. */
    private void takeScreenshot() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return;
        if (button != null) button.setVisibility(View.INVISIBLE);
        if (island != null) island.setHidden(true);
        handler.postDelayed(() -> {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT);
        }, 150);
        handler.postDelayed(() -> {
            if (button != null) button.setVisibility(View.VISIBLE);
            if (island != null) island.setHidden(false);
        }, 1500);
    }

    // ---- LunaKeyService ----

    private final KeyHost keyHost = new KeyHost() {
        @Override public void filterKeys(boolean on) {
            AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) return;
            if (on) info.flags |= AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            else info.flags &= ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
            setServiceInfo(info);
        }

        @Override public boolean getCanHoldPower() {
            return PowerHold.isAvailable();
        }

        @Override public void holdPower(boolean on) {
            if (on) PowerHold.hold(AssistiveTouchService.this);
            else PowerHold.release(AssistiveTouchService.this);
        }

        @Override public Closeable stream(String command, Consumer<String> line, Runnable ended) {
            return RootShell.stream(command, line, ended);
        }

        @Override public void perform(String saved) {
            if (LunaKeyService.SHUTTER.equals(saved)) {
                sendBroadcast(new Intent(CameraActivity.ACTION_SHUTTER).setPackage(getPackageName()).addFlags(Intent.FLAG_RECEIVER_FOREGROUND));
                return;
            }
            KeyAction action = KeyAction.of(saved);
            if (action != null) {
                AssistiveTouchService.this.perform(action);
                return;
            }
            LauncherApp app = KeyAction.app(AssistiveTouchService.this, saved);
            if (app != null) new LauncherAppRepository(AssistiveTouchService.this).launch(AssistiveTouchService.this, app);
        }
    };

    /** Does what a button is bound to. */
    private void perform(KeyAction action) {
        switch (action) {
            case HOME: performGlobalAction(GLOBAL_ACTION_HOME); break;
            case BACK: performGlobalAction(GLOBAL_ACTION_BACK); break;
            case RECENTS: performGlobalAction(GLOBAL_ACTION_RECENTS); break;
            case NOTIFICATIONS: togglePanel(true); break;
            case CONTROL_CENTER: togglePanel(false); break;
            case SCREENSHOT: takeScreenshot(); break;
            case LOCK_SCREEN: lockScreen(); break;
            case POWER_MENU: performGlobalAction(GLOBAL_ACTION_POWER_DIALOG); break;
            case FLASHLIGHT: Flashlight.toggle(this); break;
            case PLAY_PAUSE: sendMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE); break;
            case NEXT_TRACK: sendMediaKey(KeyEvent.KEYCODE_MEDIA_NEXT); break;
            case PREVIOUS_TRACK: sendMediaKey(KeyEvent.KEYCODE_MEDIA_PREVIOUS); break;
            case VOLUME_UP: adjustVolume(AudioManager.ADJUST_RAISE); break;
            case VOLUME_DOWN: adjustVolume(AudioManager.ADJUST_LOWER); break;
            case MUTE: adjustVolume(AudioManager.ADJUST_TOGGLE_MUTE); break;
            case NOTHING: break;
        }
    }

    /** Opens or closes Luna's panel; on a locked device Android's own, which knows what may be seen there. */
    private void togglePanel(boolean notifications) {
        if (controlCenter != null) {
            controlCenter.close();
        } else if (getSystemService(KeyguardManager.class).isDeviceLocked()
                || !notifications && !ControlCenterController.isAvailable()) {
            performGlobalAction(notifications ? GLOBAL_ACTION_NOTIFICATIONS : GLOBAL_ACTION_QUICK_SETTINGS);
        } else {
            openControlCenter(notifications);
        }
    }

    /** Presses a media key for whatever plays. */
    private void sendMediaKey(int code) {
        AudioManager audio = getSystemService(AudioManager.class);
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_DOWN, code));
        audio.dispatchMediaKeyEvent(new KeyEvent(KeyEvent.ACTION_UP, code));
    }

    // ---- Helpers ----

    /** The full screen size in pixels, including the system bars. */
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

    /** Converts dp to pixels. */
    private int dp(float value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
