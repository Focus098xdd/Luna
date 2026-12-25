package io.github.focus098xdd.luna.home;

import android.content.Context;
import android.content.SharedPreferences;

import io.github.focus098xdd.luna.apps.AppGridPager;
import io.github.focus098xdd.luna.apps.LauncherApp;
import io.github.focus098xdd.luna.widgets.PlacedWidget;
import io.github.focus098xdd.luna.widgets.WidgetPlacement;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The home screen layout, like a stock launcher's: only apps the user placed are on the grid,
 * each in its own slot (page * 24 + row * 6 + column), so slots can stay empty and apps can
 * live on any page. Every app is always in the launchpad; new installs are not added to the
 * grid, and removing an app from the grid leaves its slot empty. The grid starts from a
 * small default set ({@link #hasGrid()} is false until then). The dock keeps its own list
 * (the home screen's automatic picks until edited). An app is in the dock or on the grid,
 * never both. Apps are keyed by component. Widgets ({@link PlacedWidget}) are saved beside
 * the apps, each covering a rectangle of slots that apps stay out of. A {@link HomeFolder} has a
 * slot like an app, and its name and apps in a list of their own.
 */
public final class HomeLayoutStore {
    static final int PAGE_SIZE = AppGridPager.PAGE_SIZE;

    private static final String PREFS = "home_layout";
    private static final String KEY_SLOTS = "slots";
    private static final String KEY_DOCK = "dock";
    private static final String KEY_WIDGETS = "widgets";
    private static final String KEY_FOLDERS = "folders";
    private static final String SEPARATOR = "\n";
    private static final String SLOT_SEPARATOR = "\t";

    private final SharedPreferences prefs;

    /** Reads and writes the "home_layout" preferences. */
    public HomeLayoutStore(Context context) {
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** The stored identity of an app: package/activity. */
    static String key(LauncherApp app) {
        return app.key();
    }

    /** False until the grid has been saved once (then the default set is used to start it). */
    boolean hasGrid() {
        return prefs.contains(KEY_SLOTS);
    }

    /**
     * The home grid as a list of slots, {@code null} where a slot is empty, padded to whole
     * pages (at least one, and enough for {@code widgets}). Uninstalled apps leave their slot
     * empty; dock apps and apps in a slot a widget covers are left out.
     */
    List<LauncherApp> arrange(List<LauncherApp> all, List<LauncherApp> dock, List<PlacedWidget> widgets) {
        Map<String, LauncherApp> byKey = new HashMap<>();
        for (LauncherApp app : all) byKey.put(key(app), app);
        Set<String> excluded = new HashSet<>();
        for (LauncherApp app : dock) excluded.add(key(app));
        byKey.keySet().removeAll(excluded);
        for (String line : read(KEY_FOLDERS)) {
            HomeFolder folder = HomeFolder.decode(line, byKey);
            if (folder != null) byKey.put(folder.key(), folder);
        }

        Map<Integer, LauncherApp> slots = new HashMap<>();
        Set<String> placed = new HashSet<>();
        Set<Integer> covered = new HashSet<>();
        int used = 0;
        for (PlacedWidget widget : widgets) {
            for (int slot : widget.slots()) {
                covered.add(slot);
                used = Math.max(used, slot + 1);
            }
        }
        for (String line : read(KEY_SLOTS)) {
            int split = line.lastIndexOf(SLOT_SEPARATOR);
            if (split <= 0) continue;
            String key = line.substring(0, split);
            int slot;
            try {
                slot = Integer.parseInt(line.substring(split + 1));
            } catch (NumberFormatException e) {
                continue;
            }
            LauncherApp app = byKey.get(key);
            if (app == null || slot < 0 || slots.containsKey(slot)) continue;
            if (covered.contains(slot)) continue;
            if (!placed.add(key)) continue;
            slots.put(slot, app);
            used = Math.max(used, slot + 1);
        }

        int size = Math.max(1, (used + PAGE_SIZE - 1) / PAGE_SIZE) * PAGE_SIZE;
        List<LauncherApp> grid = new ArrayList<>(Collections.nCopies(size, (LauncherApp) null));
        for (Map.Entry<Integer, LauncherApp> entry : slots.entrySet()) grid.set(entry.getKey(), entry.getValue());
        return grid;
    }

    /** Saves every app's slot from a grid like {@link #arrange} returns (nulls = empty). */
    void saveGrid(List<LauncherApp> grid) {
        List<String> lines = new ArrayList<>();
        List<String> folders = new ArrayList<>();
        for (int slot = 0; slot < grid.size(); slot++) {
            LauncherApp app = grid.get(slot);
            if (app != null) lines.add(key(app) + SLOT_SEPARATOR + slot);
            if (app instanceof HomeFolder) folders.add(((HomeFolder) app).encode());
        }
        write(KEY_SLOTS, lines);
        write(KEY_FOLDERS, folders);
    }

    /** True if app has a slot on the home grid, or is in a folder there. */
    boolean isOnGrid(LauncherApp app) {
        String prefix = key(app) + SLOT_SEPARATOR;
        for (String line : read(KEY_SLOTS)) {
            if (line.startsWith(prefix)) return true;
        }
        for (String line : read(KEY_FOLDERS)) {
            if ((line + SLOT_SEPARATOR).contains(SLOT_SEPARATOR + prefix)) return true;
        }
        return false;
    }

    /** Takes an app or a folder off the grid; its slot stays empty. */
    void removeFromGrid(LauncherApp app) {
        String prefix = key(app) + SLOT_SEPARATOR;
        List<String> lines = read(KEY_SLOTS);
        if (lines.removeIf(line -> line.startsWith(prefix))) write(KEY_SLOTS, lines);
        List<String> folders = read(KEY_FOLDERS);
        if (folders.removeIf(line -> line.startsWith(prefix))) write(KEY_FOLDERS, folders);
    }

    /** The saved widgets, leaving out any that would leave its page or overlap an earlier one. */
    List<PlacedWidget> widgets() {
        List<PlacedWidget> widgets = new ArrayList<>();
        boolean[] occupied = new boolean[0];
        for (String line : read(KEY_WIDGETS)) {
            PlacedWidget widget = PlacedWidget.decode(line);
            if (widget == null || !WidgetPlacement.fits(occupied, widget.slot, widget.size.columns, widget.size.rows)) {
                continue;
            }
            int[] slots = widget.slots();
            int last = slots[slots.length - 1];
            if (last >= occupied.length) occupied = Arrays.copyOf(occupied, last + 1);
            for (int slot : slots) occupied[slot] = true;
            widgets.add(widget);
        }
        return widgets;
    }

    /** Saves the widgets on the grid. */
    void saveWidgets(List<PlacedWidget> widgets) {
        List<String> lines = new ArrayList<>();
        for (PlacedWidget widget : widgets) lines.add(widget.encode());
        write(KEY_WIDGETS, lines);
    }

    /** The saved dock (installed apps only), or {@code defaults} if it was never edited. */
    List<LauncherApp> dock(List<LauncherApp> all, List<LauncherApp> defaults) {
        if (!prefs.contains(KEY_DOCK)) return new ArrayList<>(defaults);
        Map<String, LauncherApp> byKey = new HashMap<>();
        for (LauncherApp app : all) byKey.put(key(app), app);
        List<LauncherApp> dock = new ArrayList<>();
        for (String key : read(KEY_DOCK)) {
            LauncherApp app = byKey.get(key);
            if (app != null && !dock.contains(app)) dock.add(app);
        }
        return dock;
    }

    /** Saves the dock apps in order. */
    void saveDock(List<LauncherApp> dock) {
        List<String> keys = new ArrayList<>();
        for (LauncherApp app : dock) keys.add(key(app));
        write(KEY_DOCK, keys);
    }

    /** Forgets the grid, dock and widgets, so the first-run layout comes back. */
    public void reset() {
        prefs.edit().clear().apply();
    }

    /** A saved list of app keys (empty if none). */
    private List<String> read(String prefKey) {
        String value = prefs.getString(prefKey, "");
        List<String> list = new ArrayList<>();
        if (value.isEmpty()) return list;
        list.addAll(Arrays.asList(value.split(SEPARATOR)));
        return list;
    }

    /** Saves a list of app keys. */
    private void write(String prefKey, List<String> values) {
        prefs.edit().putString(prefKey, String.join(SEPARATOR, values)).apply();
    }
}
