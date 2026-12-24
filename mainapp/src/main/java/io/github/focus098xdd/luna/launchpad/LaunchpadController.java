package io.github.focus098xdd.luna.launchpad;

import android.app.Activity;
import android.os.Build;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ViewFlipper;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.apps.AppGridPager;
import io.github.focus098xdd.luna.apps.AppIconFactory;
import io.github.focus098xdd.luna.apps.AppIconView;
import io.github.focus098xdd.luna.apps.LauncherApp;
import io.github.focus098xdd.luna.home.HomeEditController;
import io.github.focus098xdd.luna.home.HomeScreenController;
import io.github.focus098xdd.luna.ui.DesignScale;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Full-screen app launcher overlay (launchpad.xml): every app in 6 x 4 pages with live search.
 * Opens from the dock button; closes on a tap on blank space, back, home, or after launching an app.
 */
public final class LaunchpadController implements LaunchpadLayout.Listener {
    /** Open and close share a duration so closing is the opening played backwards. */
    private static final long ANIMATION_DURATION_MS = 220;
    /** Launchpad zooms from/to this scale, like content settling into place. */
    private static final float ZOOM_SCALE = 1.06f;

    private final Activity activity;
    private final LaunchpadLayout root;
    private final EditText search;
    private final View emptyMessage;
    private final AppGridPager pager;
    private final List<LauncherApp> apps;
    private List<LauncherApp> shownApps = new ArrayList<>();
    private Object backCallback;
    private boolean open;

    /** The launchpad in root, showing apps; editor handles dragging icons out to home. */
    public LaunchpadController(Activity activity, LaunchpadLayout root, AppIconFactory icons,
                        DesignScale scale, List<LauncherApp> apps, HomeEditController editor) {
        this.activity = activity;
        this.root = root;
        this.apps = new ArrayList<>(apps);
        search = root.findViewById(R.id.launchpad_search);
        emptyMessage = root.findViewById(R.id.launchpad_empty);
        ViewFlipper pages = root.findViewById(R.id.launchpad_pages);
        LinearLayout pageDots = root.findViewById(R.id.launchpad_page_dots);
        // Each icon has its name underneath, like the home grid (same sizes).
        float labelSize = HomeScreenController.labelSizePx(scale);
        float labelGap = HomeScreenController.labelGapPx(scale);
        pager = new AppGridPager(activity, pages, pageDots, scale, icons, app -> {
            AppIconView icon = icons.createAppIcon(app, this::hideImmediately);
            icon.setLabel(app.label, labelSize, labelGap);
            editor.attachLaunchpadIcon(icon, app);
            return icon;
        });
        if (scale.isPhone()) {
            pager.setRowHeightPx(scale.dimen(R.dimen.launchpad_grid_row_height_phone));
        }
        pager.setCellHeight(icons.iconSizePx() + AppIconView.labelHeight(labelSize, labelGap));

        root.setListener(this);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) {
                showApps(text.toString());
            }
        });
        search.setOnEditorActionListener((view, actionId, event) -> {
            boolean enter = event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER
                    && event.getAction() == KeyEvent.ACTION_DOWN;
            if (actionId != EditorInfo.IME_ACTION_SEARCH && !enter) return false;
            if (!shownApps.isEmpty()) {
                icons.launch(shownApps.get(0));
                hideImmediately();
            }
            return true;
        });
    }

    /** True while the launchpad is shown. */
    public boolean isOpen() {
        return open;
    }

    /** Shows the launchpad (building pages on first open) with a fade and zoom. */
    public void open() {
        if (open) return;
        open = true;
        // Built lazily on first open, then only rebuilt when the search changes.
        if (pager.isEmpty()) showApps("");
        pager.showFirstPage();
        registerBack();

        root.animate().cancel();
        root.setVisibility(View.VISIBLE);
        root.setAlpha(0f);
        root.setScaleX(ZOOM_SCALE);
        root.setScaleY(ZOOM_SCALE);
        root.requestFocus();
        root.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(ANIMATION_DURATION_MS)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /**
     * Animated close: the opening played backwards (fade out while zooming back to
     * {@link #ZOOM_SCALE}). Accelerate is the time-reverse of the opening's decelerate.
     */
    public void close() {
        if (!open) return;
        markClosed();
        root.animate().cancel();
        root.animate()
                .alpha(0f)
                .scaleX(ZOOM_SCALE)
                .scaleY(ZOOM_SCALE)
                .setDuration(ANIMATION_DURATION_MS)
                .setInterpolator(new AccelerateInterpolator())
                .withEndAction(this::resetHidden)
                .start();
    }

    /** Used after launching an app, so the launchpad is already gone when the user returns. */
    private void hideImmediately() {
        if (!open) return;
        markClosed();
        root.animate().cancel();
        resetHidden();
    }

    /** Moves the pages with the finger. */
    @Override public void onPageDrag(float dx) {
        pager.dragPage(dx);
    }

    /** Turns the page or springs back when the finger lifts. */
    @Override public void onPageRelease(float dx, float velocityX) {
        pager.releasePage(dx, velocityX);
    }

    /** A tap on blank space closes the launchpad. */
    @Override public void onBlankTap() {
        close();
    }

    /** New app list after an install / uninstall / update. */
    public void setApps(List<LauncherApp> updated) {
        apps.clear();
        apps.addAll(updated);
        if (!pager.isEmpty()) showApps(search.getText().toString());
    }

    /** Shows the apps whose label contains query (all when empty), or a no-results message. */
    private void showApps(String query) {
        String needle = query.trim().toLowerCase(Locale.getDefault());
        List<LauncherApp> matches = new ArrayList<>();
        for (LauncherApp app : apps) {
            if (needle.isEmpty() || app.label.toLowerCase(Locale.getDefault()).contains(needle)) {
                matches.add(app);
            }
        }
        shownApps = matches;
        pager.setApps(matches);
        emptyMessage.setVisibility(matches.isEmpty() ? View.VISIBLE : View.GONE);
    }

    /** Records the closed state and stops handling Back. */
    private void markClosed() {
        open = false;
        hideKeyboard();
        unregisterBack();
    }

    /** Hides the launchpad and resets the search and first page for next time. */
    private void resetHidden() {
        root.setVisibility(View.GONE);
        root.setAlpha(1f);
        root.setScaleX(1f);
        root.setScaleY(1f);
        if (search.length() > 0) search.setText(null); // Also restores the full app list.
    }

    /** Hides the on-screen keyboard. */
    private void hideKeyboard() {
        search.clearFocus();
        InputMethodManager input = activity.getSystemService(InputMethodManager.class);
        if (input != null) input.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    /** Lets Back close the launchpad (Android 13+). */
    private void registerBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback != null) return;
        OnBackInvokedCallback callback = this::close;
        activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        backCallback = callback;
    }

    /** Stops handling Back. */
    private void unregisterBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback == null) return;
        activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                (OnBackInvokedCallback) backCallback);
        backCallback = null;
    }
}
