package io.github.focus098xdd.luna.home;

import android.app.Activity;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ViewFlipper;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.apps.AppGridPager;
import io.github.focus098xdd.luna.apps.AppIconFactory;
import io.github.focus098xdd.luna.apps.AppIconView;
import io.github.focus098xdd.luna.apps.LauncherApp;
import io.github.focus098xdd.luna.ui.DesignScale;
import io.github.focus098xdd.luna.widgets.PlacedWidget;
import io.github.focus098xdd.luna.widgets.WidgetCatalog;
import io.github.focus098xdd.luna.widgets.WidgetPlacement;
import io.github.focus098xdd.luna.widgets.WidgetView;
import io.github.focus098xdd.luna.widgets.WidgetViews;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Builds the paged home grid, dock (with the launchpad button), and status widget. The grid
 * shows {@link #homeApps()}: the apps the user placed, by slot ({@link HomeLayoutStore}); it
 * starts with a few common apps in the bottom row ({@link #defaultGrid}) and every app is
 * always in the launchpad. The dock shows {@link #dockApps()} (saved, or automatic picks
 * until edited). Widgets ({@link PlacedWidget}) lie over the grid, each covering a rectangle
 * of slots that icons stay out of. Icon and widget long-press actions and dragging come from
 * {@link HomeEditController}.
 */
public final class HomeScreenController {
    private static final int DOCK_APP_COUNT = 7;
    /** A phone's dock has 3 app slots plus the launchpad button. */
    private static final int PHONE_DOCK_APP_COUNT = 3;
    /** App name under home-grid icons: text size and gap below the icon, in design units. */
    public static final float HOME_LABEL_TEXT = 13f;
    public static final float HOME_LABEL_GAP = 7f;

    /** Text size of the name under a grid or launchpad icon, in pixels. */
    public static float labelSizePx(DesignScale scale) {
        return scale.px(HOME_LABEL_TEXT);
    }

    /** Gap between an icon and its name, in pixels. */
    public static float labelGapPx(DesignScale scale) {
        return scale.px(HOME_LABEL_GAP);
    }

    private final Activity activity;
    private final AppIconFactory icons;
    private final DesignScale scale;
    /** Every launchable app, alphabetical (the dock picks from these). */
    private final List<LauncherApp> apps;
    private final Runnable openLaunchpad;
    private final HomeLayoutStore layout;
    private List<LauncherApp> homeApps = new ArrayList<>();
    private List<LauncherApp> dockApps = new ArrayList<>();
    /** The widgets on the grid and, in the same order, their views. */
    private List<PlacedWidget> widgets = new ArrayList<>();
    private final List<WidgetView> widgetViews = new ArrayList<>();
    /** Every slot a widget covers. */
    private final Set<Integer> widgetSlots = new HashSet<>();
    /** The dock's app icons, in dock order (not the divider or launchpad button). */
    private final List<View> dockIcons = new ArrayList<>();
    private final int[] location = new int[2];
    private HomeEditController editor;

    private View root;
    private AppGridPager pager;
    private BatteryWifiView batteryWifi;

    /** onLaunchpad runs when the dock's launchpad button is tapped. */
    public HomeScreenController(Activity activity, AppIconFactory icons, DesignScale scale,
                                List<LauncherApp> apps, Runnable openLaunchpad) {
        this.activity = activity;
        this.icons = icons;
        this.scale = scale;
        this.apps = new ArrayList<>(apps);
        this.openLaunchpad = openLaunchpad;
        layout = new HomeLayoutStore(activity);
    }

    /** Must be set before {@link #createView} so icons get their long-press menus. */
    public void setEditor(HomeEditController editor) {
        this.editor = editor;
    }

    /** The saved grid and dock layout. */
    HomeLayoutStore layoutStore() {
        return layout;
    }

    /** The home screen's root (home_page), which floats dragged icons above everything. */
    FrameLayout dragLayer() {
        return (FrameLayout) root;
    }

    /** The home grid's pager. */
    AppGridPager pager() {
        return pager;
    }

    /** The home grid by slot ({@code null} = empty slot), whole pages long. */
    List<LauncherApp> homeApps() {
        return homeApps;
    }

    /** Adds an empty page at the end of the grid, for dropping an icon onto a new page. */
    void addEmptyPage() {
        for (int index = 0; index < AppGridPager.PAGE_SIZE; index++) homeApps.add(null);
        pager.addEmptyPage();
    }

    /** True if the page holds no apps and no widgets. */
    boolean isPageEmpty(int page) {
        int first = page * AppGridPager.PAGE_SIZE;
        int end = Math.min(first + AppGridPager.PAGE_SIZE, homeApps.size());
        for (int slot = first; slot < end; slot++) {
            if (homeApps.get(slot) != null || widgetSlots.contains(slot)) return false;
        }
        return true;
    }

    // ---- Folders ----

    /** The folder opened last, or null. */
    private FolderView openFolder;

    /** Opens a folder of the grid over the home screen. */
    void openFolder(HomeFolder folder) {
        View icon = pager.cellAt(homeApps.indexOf(folder));
        if (icon == null || isFolderOpen()) return;
        openFolder = new FolderView(activity, root.findViewById(R.id.home_content), folder, icons, scale, editor);
        openFolder.open(dragLayer(), icon);
    }

    /** True while a folder covers the home screen. */
    public boolean isFolderOpen() {
        return openFolder != null && openFolder.isOpen();
    }

    public void closeFolder() {
        if (openFolder != null) openFolder.close();
    }

    /** What the icon in a slot would look like as a folder that {@code app} was added to. */
    Drawable folderPreview(int slot, LauncherApp app) {
        LauncherApp there = homeApps.get(slot);
        List<LauncherApp> together = new ArrayList<>();
        if (there instanceof HomeFolder) together.addAll(((HomeFolder) there).apps);
        else together.add(there);
        together.add(app);
        return icons.folderPicture(together);
    }

    // ---- Widgets ----

    /** The widgets on the grid. */
    List<PlacedWidget> widgets() {
        return widgets;
    }

    /** The widgets' views, in the order of {@link #widgets()}. */
    List<WidgetView> widgetViews() {
        return widgetViews;
    }

    /** True if a widget covers the slot (so no icon can go there). */
    boolean isWidgetSlot(int slot) {
        return widgetSlots.contains(slot);
    }

    /** Index in {@link #widgets()} of the widget shown under a screen point, or -1. */
    int widgetIndexAt(float rawX, float rawY) {
        for (int index = 0; index < widgetViews.size(); index++) {
            View view = widgetViews.get(index);
            if (!view.isShown()) continue; // on another page
            view.getLocationOnScreen(location);
            if (rawX >= location[0] && rawX < location[0] + view.getWidth()
                    && rawY >= location[1] && rawY < location[1] + view.getHeight()) {
                return index;
            }
        }
        return -1;
    }

    /** Which slots are taken by an app or a widget, leaving out the widget {@code except} (or null). */
    private boolean[] occupied(PlacedWidget except) {
        boolean[] occupied = new boolean[homeApps.size()];
        for (int slot = 0; slot < occupied.length; slot++) occupied[slot] = homeApps.get(slot) != null;
        for (PlacedWidget widget : widgets) {
            if (widget == except) continue;
            for (int slot : widget.slots()) {
                if (slot < occupied.length) occupied[slot] = true;
            }
        }
        return occupied;
    }

    /** Puts a new widget in the first free space big enough (a new page if need be) and shows it. */
    public void addWidget(WidgetCatalog.Kind kind, WidgetCatalog.Size size, String provider) {
        int slot = WidgetPlacement.findSlot(occupied(null), size.columns, size.rows);
        List<PlacedWidget> updated = new ArrayList<>(widgets);
        updated.add(new PlacedWidget(kind, size, slot, provider));
        layout.saveWidgets(updated);
        reloadHome(slot / AppGridPager.PAGE_SIZE);
    }

    /** Takes a widget off the grid. */
    void removeWidget(PlacedWidget widget) {
        List<PlacedWidget> updated = new ArrayList<>(widgets);
        if (!updated.remove(widget)) return;
        layout.saveWidgets(updated);
        reloadHome(pager.currentPage());
    }

    /**
     * Moves a widget so its top-left cell is {@code slot} (pulled back inside the page if it
     * would stick out). Returns false, changing nothing, if apps or widgets are in the way.
     */
    boolean moveWidget(PlacedWidget widget, int slot) {
        int target = WidgetPlacement.clampToPage(slot, widget.size.columns, widget.size.rows);
        int index = widgets.indexOf(widget);
        if (index < 0 || target == widget.slot
                || !WidgetPlacement.fits(occupied(widget), target, widget.size.columns, widget.size.rows)) {
            return false;
        }
        List<PlacedWidget> updated = new ArrayList<>(widgets);
        updated.set(index, widget.movedTo(target));
        layout.saveWidgets(updated);
        return true;
    }

    /** Lays the saved widgets' views over the grid pages just built. */
    private void placeWidgets() {
        widgetViews.clear();
        widgetSlots.clear();
        for (PlacedWidget widget : widgets) {
            for (int slot : widget.slots()) widgetSlots.add(slot);
            WidgetView view = WidgetViews.create(activity, widget.kind, widget.size, widget.provider, widget.id);
            if (editor != null) editor.attachWidget(view, widget);
            int[] size = widgetSpanPx(widget);
            pager.addSpanView(view, widget.slot, widget.size.columns, widget.size.rows,
                    size[0], size[1]);
            widgetViews.add(view);
        }
    }

    /**
     * A widget's width and height in pixels: its design size on a tablet, and on a phone the
     * same shape fitted into the smaller 4-column cells it covers.
     */
    private int[] widgetSpanPx(PlacedWidget widget) {
        if (!scale.isPhone()) {
            return new int[] { scale.px(widget.size.gridWidth), scale.px(widget.size.gridHeight) };
        }
        float aspect = widget.size.gridWidth / widget.size.gridHeight;
        float fitWidth = widget.size.columns * pager.columnWidthPx() * 0.92f;
        float fitHeight = widget.size.rows * scale.dimen(R.dimen.home_grid_row_height_phone) * 0.92f;
        float width = Math.min(fitWidth, fitHeight * aspect);
        return new int[] { Math.round(width), Math.round(width / aspect) };
    }

    /** The apps in the dock, in order. */
    List<LauncherApp> dockApps() {
        return dockApps;
    }

    /** The dock's app icon views, in order. */
    List<View> dockIcons() {
        return dockIcons;
    }

    /** How many apps the dock holds (the launchpad button not counted). */
    int maxDockApps() {
        return scale.isPhone() ? PHONE_DOCK_APP_COUNT : DOCK_APP_COUNT;
    }

    /** True if a screen point is over the dock. */
    boolean isOverDock(float rawX, float rawY) {
        View dock = root == null ? null : root.findViewById(R.id.app_dock);
        if (dock == null) return false;
        dock.getLocationOnScreen(location);
        return rawX >= location[0] && rawX < location[0] + dock.getWidth()
                && rawY >= location[1] && rawY < location[1] + dock.getHeight();
    }

    /** Index of the dock app icon under a screen point, or -1. */
    int dockIndexAt(float rawX, float rawY) {
        for (int index = 0; index < dockIcons.size(); index++) {
            View icon = dockIcons.get(index);
            icon.getLocationOnScreen(location);
            if (rawX >= location[0] && rawX < location[0] + icon.getWidth()
                    && rawY >= location[1] && rawY < location[1] + icon.getHeight()) {
                return index;
            }
        }
        return -1;
    }

    /** Where an icon dropped at {@code rawX} goes in the dock: after every icon left of it. */
    int dockInsertIndex(float rawX) {
        int index = 0;
        for (View icon : dockIcons) {
            icon.getLocationOnScreen(location);
            if (location[0] + icon.getWidth() / 2f < rawX) index++;
        }
        return index;
    }

    /** New app list after an install / uninstall / update; keeps the current page. */
    public void setApps(List<LauncherApp> updated) {
        apps.clear();
        apps.addAll(updated);
        int page = pager == null ? 0 : pager.currentPage();
        refreshIcons();
        if (pager != null) pager.showPage(page);
    }

    /** Rebuilds the grid and dock from the saved layout (after a move / remove) on {@code page}. */
    void reloadHome(int page) {
        if (pager == null) return;
        refreshIcons();
        pager.showPage(page);
    }

    /** Inflates the home layout for this screen (with the launchpad overlay), scaled to fit. */
    public View createView() {
        int layout = scale.isPhone() ? R.layout.home_screen_phone : R.layout.home_screen;
        root = activity.getLayoutInflater().inflate(layout, null, false);
        scale.scaleInflatedTree(root);
        batteryWifi = root.findViewById(R.id.battery_wifi);
        ViewFlipper pages = root.findViewById(R.id.home_pages);
        LinearLayout pageDots = root.findViewById(R.id.page_dots);
        // Grid icons get their name underneath (the dock's don't), sizes in design units.
        float labelSize = labelSizePx(scale);
        float labelGap = labelGapPx(scale);
        pager = new AppGridPager(activity, pages, pageDots, scale, icons, app -> {
            AppIconView icon = app instanceof HomeFolder
                    ? icons.createFolderIcon(app.label, ((HomeFolder) app).apps, () -> openFolder((HomeFolder) app))
                    : icons.createAppIcon(app, null);
            icon.setLabel(app.label, labelSize, labelGap);
            if (editor != null) editor.attachHomeIcon(icon, app);
            return icon;
        });
        pager.setCellHeight(icons.iconSizePx() + AppIconView.labelHeight(labelSize, labelGap));
        refreshIcons();
        return root;
    }

    /** Re-reads the status widget's battery and Wi-Fi. */
    public void refreshBatteryWifi() {
        if (batteryWifi != null) batteryWifi.refresh();
    }

    /** Rebuilds the grid and dock from the saved layout. */
    public void refreshIcons() {
        if (root == null) return;
        if (openFolder != null) openFolder.remove(); // it shows icons of the old grid
        dockApps = layout.dock(apps, getDockApps());
        if (!layout.hasGrid()) layout.saveGrid(defaultGrid(dockApps));
        widgets = layout.widgets();
        homeApps = layout.arrange(apps, dockApps, widgets);
        pager.setApps(homeApps);
        placeWidgets();
        populateDock(root.findViewById(R.id.app_dock));
    }

    /** Turns the home page forward or back with the slide animation. */
    public void changePage(boolean forward) {
        if (pager != null) pager.changePage(forward);
    }

    /** Moves the visible grid page with a home screen swipe. */
    public void dragPage(float dx) {
        if (pager != null) pager.dragPage(dx);
    }

    /** Settles the visible grid page after a swipe. */
    public void releasePage(float dx, float velocityX) {
        if (pager != null) pager.releasePage(dx, velocityX);
    }

    /** True if a screen point is on bare home background (not an icon, the dock or the status column). */
    public boolean isEmptyAt(float rawX, float rawY) {
        return root != null && !hitsContent(root, rawX, rawY);
    }

    /** True if a screen point hits a clickable view, the dock or the status column. */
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

    /** Up to 7 apps (3 on a phone), then the launchpad button in the last slot. */
    private void populateDock(LinearLayout dock) {
        dock.removeAllViews();
        dockIcons.clear();
        int iconSize = icons.iconSizePx();
        int gap = scale.isPhone()
                ? Math.max(0, pager.columnWidthPx() - icons.iconSizePx())
                : scale.dimen(R.dimen.home_dock_icon_gap);
        List<LauncherApp> choices = dockApps.subList(0, Math.min(dockApps.size(), maxDockApps()));
        for (int index = 0; index < choices.size(); index++) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(iconSize, iconSize);
            params.leftMargin = gap / 2;
            params.rightMargin = scale.isPhone() || index != choices.size() - 1
                    ? gap - gap / 2 : 0;
            AppIconView icon = icons.createAppIcon(choices.get(index), null);
            if (editor != null) editor.attachDockIcon(icon, choices.get(index));
            dock.addView(icon, params);
            dockIcons.add(icon);
        }

        if (!scale.isPhone() && !choices.isEmpty()) addDockDivider(dock, gap);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(iconSize, iconSize);
        params.leftMargin = choices.isEmpty() || scale.isPhone() ? gap / 2 : 0;
        params.rightMargin = gap - gap / 2;
        dock.addView(icons.createButton(R.drawable.ic_launchpad,
                activity.getString(R.string.launchpad), openLaunchpad), params);
    }

    /**
     * The first-run grid, like a stock launcher: a few everyday apps in the bottom row (just
     * above the dock) and the rest of the page empty. Apps already in the dock are skipped.
     */
    private List<LauncherApp> defaultGrid(List<LauncherApp> dock) {
        List<LauncherApp> picks = new ArrayList<>(dock); // so addPreferred skips dock apps
        addFirstMatch(picks, "play store", "vending", "galaxy store", "store");
        addFirstMatch(picks, "settings");
        addFirstMatch(picks, "gallery", "photos");
        addFirstMatch(picks, "my files", "files", "documentsui");
        addFirstMatch(picks, "clock", "deskclock");
        addFirstMatch(picks, "calendar");
        picks.removeAll(dock);
        List<LauncherApp> grid = new ArrayList<>();
        for (int slot = 0; slot < AppGridPager.PAGE_SIZE; slot++) grid.add(null);
        int firstSlot = AppGridPager.PAGE_SIZE - scale.gridColumns(); // bottom row
        for (int index = 0; index < picks.size() && index < scale.gridColumns(); index++) {
            grid.set(firstSlot + index, picks.get(index));
        }
        return grid;
    }

    /** The automatic dock (until the user edits it): phone, messages, browser, camera, ... */
    private List<LauncherApp> getDockApps() {
        List<LauncherApp> choices = new ArrayList<>();
        addPreferred(choices, "phone", "dialer");
        addPreferred(choices, "message", "sms");
        addPreferred(choices, "chrome", "browser", "internet");
        addPreferred(choices, "camera");
        for (LauncherApp app : apps) {
            if (choices.size() >= maxDockApps()) break;
            if (!choices.contains(app) && !app.packageName.equals(activity.getPackageName())) {
                choices.add(app);
            }
        }
        return choices.size() > maxDockApps() ? choices.subList(0, maxDockApps()) : choices;
    }

    /** Adds the first app matching any of terms (label or package) to choices. */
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

    /** Adds the first app matching any of {@code terms} (in order), at most one. */
    private void addFirstMatch(List<LauncherApp> choices, String... terms) {
        for (String term : terms) {
            for (LauncherApp app : apps) {
                if (choices.contains(app) || app.packageName.equals(activity.getPackageName())) continue;
                String searchable = (app.label + " " + app.packageName).toLowerCase(Locale.ROOT);
                if (searchable.contains(term)) {
                    choices.add(app);
                    return;
                }
            }
        }
    }

    /** Adds the thin divider before the launchpad button. */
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
