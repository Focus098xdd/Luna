package io.github.focus098xdd.luna;

import android.app.Activity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ViewFlipper;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Builds the paged home grid, dock (with the launchpad button), and status widget. */
public final class HomeScreenController {
    private static final int DOCK_APP_COUNT = 7;

    private final Activity activity;
    private final AppIconFactory icons;
    private final DesignScale scale;
    private final List<LauncherApp> apps;
    private final Runnable openLaunchpad;

    private View root;
    private AppGridPager pager;
    private BatteryWifiView batteryWifi;

    public HomeScreenController(Activity activity, AppIconFactory icons, DesignScale scale,
                                List<LauncherApp> apps, Runnable openLaunchpad) {
        this.activity = activity;
        this.icons = icons;
        this.scale = scale;
        this.apps = new ArrayList<>(apps);
        this.openLaunchpad = openLaunchpad;
    }

    /** Inflates home_screen.xml (which includes the launchpad overlay) scaled to this screen. */
    public View createView() {
        root = activity.getLayoutInflater().inflate(R.layout.home_screen, null, false);
        scale.scaleInflatedTree(root);
        batteryWifi = root.findViewById(R.id.battery_wifi);
        ViewFlipper pages = root.findViewById(R.id.home_pages);
        LinearLayout pageDots = root.findViewById(R.id.page_dots);
        pager = new AppGridPager(activity, pages, pageDots, scale, icons,
                app -> icons.createAppIcon(app, null));
        refreshIcons();
        return root;
    }

    public void refreshBatteryWifi() {
        if (batteryWifi != null) batteryWifi.refresh();
    }

    public void refreshIcons() {
        if (root == null) return;
        pager.setApps(apps);
        populateDock(root.findViewById(R.id.app_dock));
    }

    public void changePage(boolean forward) {
        if (pager != null) pager.changePage(forward);
    }

    /** True if a screen point is on bare home background (not an icon, the dock or the status column). */
    public boolean isEmptyAt(float rawX, float rawY) {
        return root != null && !hitsContent(root, rawX, rawY);
    }

    private static boolean hitsContent(View view, float rawX, float rawY) {
        if (view.getVisibility() != View.VISIBLE) return false;
        int[] location = new int[2];
        view.getLocationOnScreen(location);
        if (rawX < location[0] || rawY < location[1]
                || rawX >= location[0] + view.getWidth() || rawY >= location[1] + view.getHeight()) {
            return false;
        }
        int id = view.getId();
        if (id == R.id.app_dock || id == R.id.status_column) return true;
        if (view.isClickable() || view.isLongClickable()) return true;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int index = 0; index < group.getChildCount(); index++) {
                if (hitsContent(group.getChildAt(index), rawX, rawY)) return true;
            }
        }
        return false;
    }

    /** Up to 7 apps, a divider, then the launchpad button in the right-most slot. */
    private void populateDock(LinearLayout dock) {
        dock.removeAllViews();
        int iconSize = icons.iconSizePx();
        int gap = scale.dimen(R.dimen.home_dock_icon_gap);
        List<LauncherApp> choices = getDockApps();
        for (int index = 0; index < choices.size(); index++) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(iconSize, iconSize);
            params.leftMargin = gap / 2;
            // The divider fills the whole gap before the launchpad button, as in the design.
            params.rightMargin = index == choices.size() - 1 ? 0 : gap - gap / 2;
            dock.addView(icons.createAppIcon(choices.get(index), null), params);
        }

        if (!choices.isEmpty()) addDockDivider(dock, gap);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(iconSize, iconSize);
        params.leftMargin = choices.isEmpty() ? gap / 2 : 0;
        params.rightMargin = gap - gap / 2;
        dock.addView(icons.createButton(R.drawable.ic_launchpad,
                activity.getString(R.string.launchpad), openLaunchpad), params);
    }

    private List<LauncherApp> getDockApps() {
        List<LauncherApp> choices = new ArrayList<>();
        addPreferred(choices, "phone", "dialer");
        addPreferred(choices, "message", "sms");
        addPreferred(choices, "chrome", "browser", "internet");
        addPreferred(choices, "camera");
        for (LauncherApp app : apps) {
            if (choices.size() >= DOCK_APP_COUNT) break;
            if (!choices.contains(app) && !app.packageName.equals(activity.getPackageName())) {
                choices.add(app);
            }
        }
        return choices.size() > DOCK_APP_COUNT ? choices.subList(0, DOCK_APP_COUNT) : choices;
    }

    private void addPreferred(List<LauncherApp> choices, String... terms) {
        for (String term : terms) {
            for (LauncherApp app : apps) {
                if (choices.contains(app) || app.packageName.equals(activity.getPackageName())) continue;
                String searchable = (app.label + " " + app.packageName).toLowerCase(Locale.ROOT);
                if (searchable.contains(term)) {
                    choices.add(app);
                    break;
                }
            }
        }
    }

    private void addDockDivider(LinearLayout dock, int gap) {
        View divider = new View(activity);
        divider.setBackgroundColor(activity.getColor(R.color.home_dock_divider));
        int width = Math.max(1, scale.dimen(R.dimen.home_dock_divider_width));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                width, scale.dimen(R.dimen.home_dock_divider_height));
        int leftMargin = (gap - width) / 2;
        params.setMargins(leftMargin, 0, gap - width - leftMargin, 0);
        dock.addView(divider, params);
    }
}
