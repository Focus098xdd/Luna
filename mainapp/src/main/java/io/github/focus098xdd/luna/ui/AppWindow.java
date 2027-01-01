package io.github.focus098xdd.luna.ui;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.view.View;
import android.window.OnBackInvokedDispatcher;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/** The window of Luna's small apps (LunaCalendar, LunaConnect): the page runs under clear system bars. */
public final class AppWindow {
    private AppWindow() { }

    /** Shows {@code root}, padded clear of the bars, the camera and the keyboard. */
    public static void show(Activity activity, View root) {
        activity.setContentView(root);
        // After a change of theme Android may keep the bars out of the page: they show the window behind it.
        if (root.getBackground() instanceof ColorDrawable) {
            activity.getWindow().setBackgroundDrawable(new ColorDrawable(((ColorDrawable) root.getBackground()).getColor()));
        }
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        activity.getWindow().setStatusBarColor(Color.TRANSPARENT);
        activity.getWindow().setNavigationBarColor(Color.TRANSPARENT);
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(activity.getWindow(), root);
        bars.setAppearanceLightStatusBars(!LunaTheme.isDark(activity));
        bars.setAppearanceLightNavigationBars(!LunaTheme.isDark(activity));
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets edge = insets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout() | WindowInsetsCompat.Type.ime());
            view.setPadding(edge.left, edge.top, edge.right, edge.bottom);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    /** Android 13+: calls {@code back} for the Back gesture; older versions call onBackPressed. */
    public static void onBack(Activity activity, Runnable back) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    OnBackInvokedDispatcher.PRIORITY_DEFAULT, back::run);
        }
    }
}
