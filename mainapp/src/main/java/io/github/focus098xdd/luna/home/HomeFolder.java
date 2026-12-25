package io.github.focus098xdd.luna.home;

import io.github.focus098xdd.luna.apps.LauncherApp;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A folder on the home grid. It takes one slot like an app does (and is a {@link LauncherApp} for that
 * reason, without an activity), so moving and saving work the same. The apps in it have no slot of their own.
 */
final class HomeFolder extends LauncherApp {
    static final String PREFIX = "folder:";

    final int id;
    final List<LauncherApp> apps;

    HomeFolder(int id, String name, List<LauncherApp> apps) {
        super(name);
        this.id = id;
        this.apps = Collections.unmodifiableList(new ArrayList<>(apps));
    }

    @Override public String key() {
        return PREFIX + id;
    }

    // ---- Changes to a grid (a list of slots, null = empty) ----

    /** Takes an app off the grid, out of its slot or its folder. A folder left with one app becomes that app. */
    static boolean takeOut(List<LauncherApp> grid, LauncherApp app) {
        for (int slot = 0; slot < grid.size(); slot++) {
            LauncherApp there = grid.get(slot);
            if (there == app) {
                grid.set(slot, null);
                return true;
            }
            if (!(there instanceof HomeFolder) || !((HomeFolder) there).apps.contains(app)) continue;
            HomeFolder folder = (HomeFolder) there;
            List<LauncherApp> left = new ArrayList<>(folder.apps);
            left.remove(app);
            grid.set(slot, left.isEmpty() ? null : left.size() == 1 ? left.get(0) : new HomeFolder(folder.id, folder.label, left));
            return true;
        }
        return false;
    }

    /** Puts an app with what is in a slot: into the folder there, or into a new one with the app there. */
    static void combine(List<LauncherApp> grid, int slot, LauncherApp app, String newName) {
        LauncherApp there = grid.get(slot);
        List<LauncherApp> apps = new ArrayList<>();
        int id = 1;
        String name = newName;
        if (there instanceof HomeFolder) {
            id = ((HomeFolder) there).id;
            name = there.label;
            apps.addAll(((HomeFolder) there).apps);
        } else {
            for (LauncherApp other : grid) {
                if (other instanceof HomeFolder) id = Math.max(id, ((HomeFolder) other).id + 1);
            }
            apps.add(there);
        }
        apps.add(app);
        grid.set(slot, new HomeFolder(id, name, apps));
    }

    // ---- Saving ----

    /** "folder:1 [tab] name [tab] app [tab] app": one line of {@link HomeLayoutStore}. */
    String encode() {
        StringBuilder line = new StringBuilder(key()).append('\t').append(label.replaceAll("[\\t\\n\\r]", " "));
        for (LauncherApp app : apps) line.append('\t').append(app.key());
        return line.toString();
    }

    /** Reads such a line, with those of {@code available} that are in it; null if it is damaged or none are left. */
    static HomeFolder decode(String line, java.util.Map<String, LauncherApp> available) {
        String[] parts = line.split("\t");
        if (parts.length < 3 || !parts[0].startsWith(PREFIX)) return null;
        int id;
        try {
            id = Integer.parseInt(parts[0].substring(PREFIX.length()));
        } catch (NumberFormatException e) {
            return null;
        }
        List<LauncherApp> apps = new ArrayList<>();
        for (int i = 2; i < parts.length; i++) {
            LauncherApp app = available.get(parts[i]);
            if (app != null && !apps.contains(app)) apps.add(app);
        }
        return apps.isEmpty() ? null : new HomeFolder(id, parts[1], apps);
    }
}
