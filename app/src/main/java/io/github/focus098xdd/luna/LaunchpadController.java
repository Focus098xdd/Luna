package io.github.focus098xdd.luna;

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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Full-screen app launcher overlay (launchpad.xml): every app in 6 x 4 pages with live search.
 * Opens from the dock button; closes on a downward swipe, back, home, or after launching an app.
 */
final class LaunchpadController implements LaunchpadLayout.Listener {
    private static final long OPEN_DURATION_MS = 220;
    private static final long CLOSE_DURATION_MS = 180;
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

    LaunchpadController(Activity activity, LaunchpadLayout root, AppIconFactory icons,
                        DesignScale scale, List<LauncherApp> apps) {
        this.activity = activity;
        this.root = root;
        this.apps = new ArrayList<>(apps);
        search = root.findViewById(R.id.launchpad_search);
        emptyMessage = root.findViewById(R.id.launchpad_empty);
        ViewFlipper pages = root.findViewById(R.id.launchpad_pages);
        LinearLayout pageDots = root.findViewById(R.id.launchpad_page_dots);
        pager = new AppGridPager(activity, pages, pageDots, scale, icons,
                app -> icons.createAppIcon(app, this::hideImmediately));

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

    boolean isOpen() {
        return open;
    }

    void open() {
        if (open) return;
        open = true;
        // Built lazily on first open, then only rebuilt when the search changes.
        if (pager.isEmpty()) showApps("");
        pager.showFirstPage();
        registerBack();

        root.animate().cancel();
        root.setVisibility(View.VISIBLE);
        root.setAlpha(0f);
        root.setTranslationY(0f);
        root.setScaleX(ZOOM_SCALE);
        root.setScaleY(ZOOM_SCALE);
        root.requestFocus();
        root.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(OPEN_DURATION_MS)
                .setInterpolator(new DecelerateInterpolator())
                .start();
    }

    /** Animated close. If the user dragged it down, it continues sliding off the bottom. */
    void close() {
        if (!open) return;
        markClosed();
        boolean dragged = root.getTranslationY() > 0f;
        root.animate().cancel();
        root.animate()
                .alpha(0f)
                .translationY(dragged ? root.getHeight() : 0f)
                .scaleX(dragged ? 1f : ZOOM_SCALE)
                .scaleY(dragged ? 1f : ZOOM_SCALE)
                .setDuration(CLOSE_DURATION_MS)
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

    @Override public void onPageSwipe(boolean forward) {
        pager.changePage(forward);
    }

    @Override public void onDismissDrag(float distance) {
        if (!open) return;
        root.animate().cancel();
        if (search.hasFocus()) hideKeyboard();
        float progress = Math.min(1f, distance / Math.max(1, root.getHeight()));
        root.setTranslationY(distance);
        root.setAlpha(1f - progress * 0.7f);
    }

    @Override public void onDismissRelease(boolean dismiss) {
        if (!open) return;
        if (dismiss) {
            close();
        } else {
            root.animate().translationY(0f).alpha(1f)
                    .setDuration(OPEN_DURATION_MS)
                    .setInterpolator(new DecelerateInterpolator())
                    .start();
        }
    }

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

    private void markClosed() {
        open = false;
        hideKeyboard();
        unregisterBack();
    }

    private void resetHidden() {
        root.setVisibility(View.GONE);
        root.setAlpha(1f);
        root.setTranslationY(0f);
        root.setScaleX(1f);
        root.setScaleY(1f);
        if (search.length() > 0) search.setText(null); // Also restores the full app list.
    }

    private void hideKeyboard() {
        search.clearFocus();
        InputMethodManager input = activity.getSystemService(InputMethodManager.class);
        if (input != null) input.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    private void registerBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback != null) return;
        OnBackInvokedCallback callback = this::close;
        activity.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
        backCallback = callback;
    }

    private void unregisterBack() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || backCallback == null) return;
        activity.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                (OnBackInvokedCallback) backCallback);
        backCallback = null;
    }
}
