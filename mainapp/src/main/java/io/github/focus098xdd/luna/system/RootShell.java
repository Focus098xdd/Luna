package io.github.focus098xdd.luna.system;

import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Runs shell commands as root through {@code su} (Magisk etc.) on a background thread and
 * reports back on the main thread. The first call makes the root manager ask the user to
 * grant Luna superuser access. If there is no {@code su} binary at all, later calls fail
 * immediately so callers can fall back to the normal, non-root behaviour.
 */
public final class RootShell {
    public interface Callback {
        /** {@code success} is true when {@code su} ran and the command exited with 0. */
        void onResult(boolean success, String output);
    }

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean suMissing;
    private static Boolean suInstalled;

    /** Static helpers only. */
    private RootShell() { }

    /**
     * True if an {@code su} binary is on the PATH (or in a usual root location). Only looks
     * at the file system, so it never triggers the root manager's permission prompt.
     */
    public static synchronized boolean isSuInstalled() {
        if (suInstalled == null) suInstalled = findSu();
        return suInstalled && !suMissing;
    }

    /** True if an su binary exists on PATH or in a usual root location. */
    private static boolean findSu() {
        String path = System.getenv("PATH");
        if (path != null) {
            for (String dir : path.split(":")) {
                if (!dir.isEmpty() && new File(dir, "su").exists()) return true;
            }
        }
        for (String candidate : new String[] {
                "/system/bin/su", "/system/xbin/su", "/sbin/su", "/debug_ramdisk/su" }) {
            if (new File(candidate).exists()) return true;
        }
        return false;
    }

    /** Runs command with su on a background thread and calls back on the main thread. */
    public static void run(String command, Callback callback) {
        EXECUTOR.execute(() -> {
            boolean success = false;
            StringBuilder output = new StringBuilder();
            if (isSuInstalled()) {
                try {
                    Process process = new ProcessBuilder("su", "-c", command)
                            .redirectErrorStream(true)
                            .start();
                    try (BufferedReader reader = new BufferedReader(
                            new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                        String line;
                        while ((line = reader.readLine()) != null) output.append(line).append('\n');
                    }
                    success = process.waitFor() == 0;
                } catch (IOException e) {
                    suMissing = true; // no su binary: try the Shizuku backend on the next call
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            if (!success && !isSuInstalled() && ShizukuShell.isBinderAvailable()) {
                ShizukuShell.CommandResult result = ShizukuShell.run(command);
                success = result.success;
                output.append(result.output);
            }
            boolean result = success;
            String text = output.toString();
            MAIN.post(() -> callback.onResult(result, text));
        });
    }
}
