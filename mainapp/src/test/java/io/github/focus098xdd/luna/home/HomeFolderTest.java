package io.github.focus098xdd.luna.home;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.pm.ActivityInfo;

import io.github.focus098xdd.luna.apps.LauncherApp;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class HomeFolderTest {
    private final LauncherApp mail = app("Mail");
    private final LauncherApp maps = app("Maps");
    private final LauncherApp music = app("Music");

    private static LauncherApp app(String name) {
        ActivityInfo info = new ActivityInfo();
        info.packageName = "com." + name;
        info.name = name;
        return new LauncherApp(name, info);
    }

    private static List<LauncherApp> grid(LauncherApp... apps) {
        return new ArrayList<>(Arrays.asList(apps));
    }

    @Test public void twoAppsMakeAFolderAndMoreJoinIt() {
        List<LauncherApp> grid = grid(null, mail, null);
        HomeFolder.combine(grid, 1, maps, "Work");
        HomeFolder.combine(grid, 1, music, "ignored");
        HomeFolder folder = (HomeFolder) grid.get(1);
        assertEquals("Work", folder.label);
        assertEquals(Arrays.asList(mail, maps, music), folder.apps);
    }

    @Test public void everyFolderGetsItsOwnId() {
        List<LauncherApp> grid = grid(new HomeFolder(4, "A", Arrays.asList(mail, maps)), music);
        HomeFolder.combine(grid, 1, app("Notes"), "B");
        assertEquals(5, ((HomeFolder) grid.get(1)).id);
    }

    @Test public void takingOutLeavesNoFolderOfOne() {
        List<LauncherApp> grid = grid(new HomeFolder(1, "A", Arrays.asList(mail, maps, music)), null);
        assertTrue(HomeFolder.takeOut(grid, maps));
        assertEquals(Arrays.asList(mail, music), ((HomeFolder) grid.get(0)).apps);
        assertTrue(HomeFolder.takeOut(grid, mail));
        assertSame(music, grid.get(0));
        assertTrue(HomeFolder.takeOut(grid, music));
        assertNull(grid.get(0));
        assertFalse(HomeFolder.takeOut(grid, music));
    }

    @Test public void survivesSaving() {
        Map<String, LauncherApp> installed = new HashMap<>();
        for (LauncherApp app : new LauncherApp[] { mail, music }) installed.put(app.key(), app); // Maps was uninstalled
        String line = new HomeFolder(7, "My\tapps", Arrays.asList(mail, maps, music)).encode();
        HomeFolder read = HomeFolder.decode(line, installed);
        assertEquals("folder:7", read.key());
        assertEquals("My apps", read.label);
        assertEquals(Arrays.asList(mail, music), read.apps);
        assertNull(HomeFolder.decode(line, new HashMap<>()));
        assertNull(HomeFolder.decode("folder:x\tname\tapp", installed));
    }
}
