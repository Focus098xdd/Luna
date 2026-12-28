package io.github.focus098xdd.luna.system;

import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import java.io.BufferedReader;
import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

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

    /**
     * Runs a command that goes on, as root or through Shizuku like {@link #run}.
     *
     * @param line gets every line it writes, on a thread of its own
     * @param ended called on the main thread when it is over, which is soon without root and Shizuku
     * @return close it to end the command
     */
    public static Closeable stream(String command, Consumer<String> line, Runnable ended) {
        Stream stream = new Stream();
        new Thread(() -> {
            try (InputStream output = stream.open(command);
                    BufferedReader reader = new BufferedReader(new InputStreamReader(output, StandardCharsets.UTF_8))) {
                String text;
                while ((text = reader.readLine()) != null) line.accept(text);
            } catch (IOException ignored) { // closed, or there is no way to run it
            } finally {
                stream.close();
                MAIN.post(ended);
            }
        }, "shell-stream").start();
        return stream;
    }

    /** The command behind {@link #stream}. */
    private static final class Stream implements Closeable {
        private Process process;
        private ParcelFileDescriptor pipe;
        private boolean isClosed;

        InputStream open(String command) throws IOException {
            if (isSuInstalled()) {
                try {
                    return keep(new ProcessBuilder("su", "-c", command).redirectErrorStream(true).start(), null);
                } catch (IOException e) {
                    suMissing = true; // as in run()
                }
            }
            ParcelFileDescriptor output = ShizukuShell.stream(command);
            if (output == null) throw new IOException("Neither root nor Shizuku");
            return keep(null, output);
        }

        private synchronized InputStream keep(Process newProcess, ParcelFileDescriptor newPipe) throws IOException {
            process = newProcess;
            pipe = newPipe;
            if (isClosed) { // while it was starting
                close();
                throw new IOException("Closed");
            }
            return newProcess != null ? newProcess.getInputStream() : new FileInputStream(newPipe.getFileDescriptor());
        }

        @Override public synchronized void close() {
            isClosed = true;
            if (process != null) process.destroy();
            try {
                if (pipe != null) pipe.close();
            } catch (IOException ignored) { }
        }
    }
}
