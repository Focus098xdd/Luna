package io.github.focus098xdd.luna.system;

import android.content.ComponentName;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.IBinder;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/** Shizuku permission and command bridge used when the device has no {@code su} binary. */
public final class ShizukuShell {
    private static final int REQUEST_CODE = 8217;
    private static final long BIND_TIMEOUT_SECONDS = 15;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final Shizuku.UserServiceArgs SERVICE_ARGS = new Shizuku.UserServiceArgs(
            new ComponentName("io.github.focus098xdd.luna", ShizukuCommandService.class.getName()))
            .tag("luna-command-runner")
            .processNameSuffix("shell") // Shizuku refuses to start it without one
            .daemon(false)
            .debuggable(false)
            .version(2); // raise it when ShizukuCommandService changes, or Shizuku keeps running the old one

    public interface PermissionCallback {
        void onResult(boolean granted);
    }

    public static final class CommandResult {
        public final boolean success;
        public final String output;

        CommandResult(boolean success, String output) {
            this.success = success;
            this.output = output;
        }
    }

    private static ICommandRunner service;
    private static CountDownLatch binding;
    private static PermissionCallback pendingPermissionCallback;

    private static final Shizuku.OnRequestPermissionResultListener PERMISSION_LISTENER =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override public void onRequestPermissionResult(int requestCode, int grantResult) {
                    if (requestCode != REQUEST_CODE) return;
                    PermissionCallback callback;
                    synchronized (LOCK) {
                        callback = pendingPermissionCallback;
                        pendingPermissionCallback = null;
                    }
                    Shizuku.removeRequestPermissionResultListener(this);
                    if (callback != null) MAIN.post(() -> callback.onResult(
                            grantResult == android.content.pm.PackageManager.PERMISSION_GRANTED));
                }
            };

    private static final ServiceConnection SERVICE_CONNECTION = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) {
            synchronized (LOCK) {
                service = ICommandRunner.Stub.asInterface(binder);
                CountDownLatch waiting = binding;
                binding = null;
                if (waiting != null) waiting.countDown();
            }
        }

        @Override public void onServiceDisconnected(ComponentName name) {
            synchronized (LOCK) {
                service = null;
                CountDownLatch waiting = binding;
                binding = null;
                if (waiting != null) waiting.countDown();
            }
        }
    };

    private ShizukuShell() { }

    /** True when a supported Shizuku/Sui binder is running. */
    public static boolean isBinderAvailable() {
        try {
            return Shizuku.pingBinder() && !Shizuku.isPreV11();
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /** Whether Shizuku has granted Luna its shell user-service permission. */
    public static boolean hasPermission() {
        if (!isBinderAvailable()) return false;
        try {
            return Shizuku.checkSelfPermission() == android.content.pm.PackageManager.PERMISSION_GRANTED;
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    /** Requests Shizuku access in response to the user's request to open the privileged panel. */
    public static void requestPermission(PermissionCallback callback) {
        if (hasPermission()) {
            MAIN.post(() -> callback.onResult(true));
            return;
        }
        if (!isBinderAvailable()) {
            MAIN.post(() -> callback.onResult(false));
            return;
        }
        synchronized (LOCK) {
            pendingPermissionCallback = callback;
        }
        try {
            Shizuku.addRequestPermissionResultListener(PERMISSION_LISTENER);
            Shizuku.requestPermission(REQUEST_CODE);
        } catch (RuntimeException e) {
            Shizuku.removeRequestPermissionResultListener(PERMISSION_LISTENER);
            synchronized (LOCK) {
                pendingPermissionCallback = null;
            }
            MAIN.post(() -> callback.onResult(false));
        }
    }

    /** Executes one shell command on Shizuku's user-service thread. */
    public static CommandResult run(String command) {
        if (!hasPermission()) return new CommandResult(false, "Shizuku permission is not granted");
        try {
            ICommandRunner runner = connectedService();
            if (runner == null) return new CommandResult(false, "Shizuku user service did not connect");
            Bundle result = runner.execute(command);
            return new CommandResult(result != null && result.getBoolean("success"),
                    result == null ? "" : result.getString("output", ""));
        } catch (Exception e) {
            return new CommandResult(false, e.getMessage() == null ? "" : e.getMessage());
        }
    }

    /** Starts a command that goes on; its output ends when it does, and closing that ends it. Null without Shizuku. */
    static ParcelFileDescriptor stream(String command) {
        if (!hasPermission()) return null;
        try {
            ICommandRunner runner = connectedService();
            return runner == null ? null : runner.stream(command);
        } catch (Exception e) {
            return null;
        }
    }

    private static ICommandRunner connectedService() throws Exception {
        CountDownLatch waitForConnection;
        synchronized (LOCK) {
            if (service != null && service.asBinder().isBinderAlive()) return service;
            if (binding == null) {
                binding = new CountDownLatch(1);
                Shizuku.bindUserService(SERVICE_ARGS, SERVICE_CONNECTION);
            }
            waitForConnection = binding;
        }
        if (!waitForConnection.await(BIND_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
            synchronized (LOCK) {
                if (binding == waitForConnection) binding = null;
            }
            return null;
        }
        synchronized (LOCK) {
            return service != null && service.asBinder().isBinderAlive() ? service : null;
        }
    }
}
