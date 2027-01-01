package io.github.focus098xdd.luna.system;

import android.app.Activity;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.format.DateUtils;
import android.util.Log;
import android.widget.Toast;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.ui.IosDialog;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * Updates Luna from its releases on GitHub. By itself it looks every few hours when the home screen comes up, downloads
 * on Wi-Fi only, and then asks: installing closes Luna, which may be driving the car's screen or filming. What is
 * downloaded must have GitHub's checksum, and Android refuses it unless it is signed with Luna's key. Main thread only,
 * except where it says so.
 */
public final class Updater {
    /** A newer version there is. */
    static final class Release {
        final String version;
        final String url;
        final String sha256;
        final long size;

        Release(String version, String url, String sha256, long size) {
            this.version = version;
            this.url = url;
            this.sha256 = sha256;
            this.size = size;
        }
    }

    private static final String TAG = "LunaUpdate";
    private static final String REPOSITORY = "Focus098xdd/Luna";
    /** Not releases/latest: Luna's are pre-releases, which that leaves out. */
    private static final String RELEASES = "https://api.github.com/repos/" + REPOSITORY + "/releases?per_page=10";
    private static final String DOWNLOADS = "https://github.com/" + REPOSITORY + "/releases/download/";
    private static final long CHECK_EVERY = 6 * DateUtils.HOUR_IN_MILLIS;
    private static final long ASK_AGAIN = DateUtils.DAY_IN_MILLIS;
    private static final String KEY_AUTO = "auto";
    private static final String KEY_CHECKED = "checked";
    private static final String KEY_LATER = "later";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Told whenever {@link #status} changes. */
    public static Runnable listener;
    private static String status = "";
    private static boolean isBusy;
    private static IosDialog question;

    private Updater() { }

    /** What it is doing or found out, for Luna Settings. */
    public static String status() {
        return status;
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("luna_update", Context.MODE_PRIVATE);
    }

    public static boolean isAutomatic(Context context) {
        return prefs(context).getBoolean(KEY_AUTO, true);
    }

    public static void setAutomatic(Context context, boolean on) {
        prefs(context).edit().putBoolean(KEY_AUTO, on).apply();
    }

    /** The home screen came up: asks about an update that is ready, or looks for one if it is time. */
    public static void onHome(Activity home) {
        if (isBusy || !isAutomatic(home)) return;
        long now = System.currentTimeMillis();
        SharedPreferences prefs = prefs(home);
        File ready = ready(home);
        if (ready != null && Math.abs(now - prefs.getLong(KEY_LATER, 0)) > ASK_AGAIN) {
            ask(home, ready);
        } else if (Math.abs(now - prefs.getLong(KEY_CHECKED, 0)) > CHECK_EVERY
                && !home.getSystemService(ConnectivityManager.class).isActiveNetworkMetered()) {
            check(home, false);
        }
    }

    /** The user wants to know now. */
    public static void checkNow(Activity activity) {
        if (!isBusy) check(activity, true);
    }

    private static void check(Activity activity, boolean isAsked) {
        Context context = activity.getApplicationContext();
        isBusy = true;
        show(context.getString(R.string.update_checking));
        new Thread(() -> {
            Release found = null;
            boolean isReached = false;
            try {
                found = newest(new JSONArray(read(RELEASES)), installed(context));
                isReached = true;
            } catch (IOException | JSONException e) {
                Log.w(TAG, "Can't look for updates", e);
            }
            Release release = found;
            boolean reached = isReached;
            MAIN.post(() -> {
                isBusy = false;
                if (reached) prefs(context).edit().putLong(KEY_CHECKED, System.currentTimeMillis()).apply();
                if (release == null) {
                    if (reached) clean(context);
                    show(context.getString(reached ? R.string.update_none : R.string.update_unreachable));
                    return;
                }
                show(release.version);
                if (file(context, release.version).isFile()) {
                    if (isAsked) ask(activity, file(context, release.version));
                } else if (!isAsked) {
                    download(activity, release);
                } else if (isUsable(activity)) {
                    new IosDialog(activity).title(context.getString(R.string.update_found, release.version))
                            .message(context.getString(R.string.update_found_message, release.size / 1_000_000))
                            .cancel()
                            .button(R.string.update_download, IosDialog.Style.STRONG, () -> download(activity, release))
                            .show();
                }
            });
        }, "update-check").start();
    }

    private static void download(Activity activity, Release release) {
        if (isBusy) return;
        Context context = activity.getApplicationContext();
        isBusy = true;
        show(context.getString(R.string.update_downloading, 0));
        new Thread(() -> {
            boolean isDone = false;
            try {
                clean(context);
                fetch(context, release);
                isDone = true;
            } catch (IOException e) {
                Log.w(TAG, "Can't download " + release.version, e);
            }
            boolean done = isDone;
            MAIN.post(() -> {
                isBusy = false;
                show(done ? release.version : context.getString(R.string.update_failed));
                if (done) ask(activity, file(context, release.version));
            });
        }, "update-download").start();
    }

    /** Asks to install it, if {@code activity} is still in front. Otherwise the home screen asks the next time. */
    private static void ask(Activity activity, File update) {
        if (!isUsable(activity) || question != null) return;
        question = new IosDialog(activity).title(activity.getString(R.string.update_ready, version(update)))
                .message(R.string.update_ready_message)
                .button(R.string.update_later, IosDialog.Style.PLAIN,
                        () -> prefs(activity).edit().putLong(KEY_LATER, System.currentTimeMillis()).apply())
                .button(R.string.update_install, IosDialog.Style.STRONG, () -> install(activity, update))
                .onDismiss(() -> question = null)
                .show();
    }

    private static boolean isUsable(Activity activity) {
        return !activity.isFinishing() && !activity.isDestroyed() && activity.hasWindowFocus();
    }

    private static void install(Activity activity, File update) {
        if (isBusy) return;
        Context context = activity.getApplicationContext();
        if (!context.getPackageManager().canRequestPackageInstalls()) {
            new IosDialog(activity).title(context.getString(R.string.update_allow))
                    .message(R.string.update_allow_message)
                    .cancel()
                    .button(R.string.update_open_settings, IosDialog.Style.STRONG, () -> activity.startActivity(new Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.getPackageName()))))
                    .show();
            return;
        }
        isBusy = true;
        show(context.getString(R.string.update_installing));
        new Thread(() -> {
            try {
                PackageInstaller installer = context.getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams params =
                        new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                params.setAppPackageName(context.getPackageName());
                params.setSize(update.length());
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) { // the user has just said yes in Luna
                    params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
                }
                int id = installer.createSession(params);
                try (PackageInstaller.Session session = installer.openSession(id)) {
                    try (InputStream in = new FileInputStream(update);
                            OutputStream out = session.openWrite("luna", 0, update.length())) {
                        byte[] buffer = new byte[1 << 16];
                        for (int count; (count = in.read(buffer)) > 0; ) out.write(buffer, 0, count);
                        session.fsync(out);
                    }
                    int mutable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ? PendingIntent.FLAG_MUTABLE : 0;
                    session.commit(PendingIntent.getBroadcast(context, id, new Intent(context, Result.class),
                            PendingIntent.FLAG_UPDATE_CURRENT | mutable).getIntentSender());
                }
            } catch (IOException | RuntimeException e) {
                Log.w(TAG, "Can't install", e);
                MAIN.post(() -> failed(context));
            }
        }, "update-install").start();
    }

    private static void failed(Context context) {
        isBusy = false;
        show(context.getString(R.string.update_failed));
        Toast.makeText(context, R.string.update_failed, Toast.LENGTH_LONG).show();
    }

    /** What Android says about the installation. After a success Luna is already closed. */
    public static final class Result extends BroadcastReceiver {
        @SuppressWarnings("deprecation") // the typed getParcelableExtra needs Android 13
        @Override public void onReceive(Context context, Intent intent) {
            int result = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
            if (result == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                isBusy = false; // Android asks; nothing comes back if its question is just left
                show("");
                Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } else if (result == PackageInstaller.STATUS_FAILURE_ABORTED) {
                isBusy = false;
                show("");
            } else if (result != PackageInstaller.STATUS_SUCCESS) {
                Log.w(TAG, "Android refused it: " + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                failed(context);
            }
        }
    }

    private static void show(String text) {
        status = text;
        if (listener != null) listener.run();
    }

    // ---- Files ----

    private static File folder(Context context) {
        return new File(context.getCacheDir(), "update");
    }

    private static File file(Context context, String version) {
        return new File(folder(context), version + ".apk");
    }

    private static String version(File update) {
        return update.getName().replace(".apk", "");
    }

    /** The downloaded update, or null. Deletes one that is installed by now. */
    private static File ready(Context context) {
        String[] names = folder(context).list();
        if (names == null) return null;
        for (String name : names) {
            File file = new File(folder(context), name);
            if (!name.endsWith(".apk")) continue;
            if (isNewer(version(file), installed(context))) return file;
            file.delete();
        }
        return null;
    }

    private static void clean(Context context) {
        File[] files = folder(context).listFiles();
        if (files != null) for (File file : files) file.delete();
    }

    private static String installed(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (PackageManager.NameNotFoundException e) {
            throw new IllegalStateException(e); // it is this app
        }
    }

    // ---- GitHub. Any thread. ----

    /** Versions are the build's date and time (mainapp/build.gradle), so their order is that of the text. */
    static boolean isNewer(String version, String than) {
        return version.compareTo(than) > 0;
    }

    /** The newest release that is newer than {@code installed} and has an APK that can be checked, or null. */
    static Release newest(JSONArray releases, String installed) throws JSONException {
        Release newest = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            String version = release.getString("tag_name").replaceFirst("^\\D*", "");
            if (!version.matches("\\d{4}\\.\\d{2}\\.\\d{2}\\.\\d{4}") || release.optBoolean("draft")) continue;
            if (!isNewer(version, newest == null ? installed : newest.version)) continue;
            JSONArray assets = release.getJSONArray("assets");
            for (int j = 0; j < assets.length(); j++) {
                JSONObject asset = assets.getJSONObject(j);
                String url = asset.getString("browser_download_url");
                String digest = asset.optString("digest");
                if (asset.getString("name").equals("Luna-" + version + ".apk") && url.startsWith(DOWNLOADS)
                        && digest.matches("sha256:[0-9a-f]{64}")) {
                    newest = new Release(version, url, digest.substring(7), asset.getLong("size"));
                }
            }
        }
        return newest;
    }

    private static HttpURLConnection open(String address) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setConnectTimeout(15_000);
        connection.setReadTimeout(30_000);
        connection.setRequestProperty("User-Agent", "Luna"); // GitHub refuses requests without one
        if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
            int code = connection.getResponseCode();
            connection.disconnect();
            throw new IOException("HTTP " + code);
        }
        return connection;
    }

    private static String read(String address) throws IOException {
        HttpURLConnection connection = open(address);
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[1 << 14];
            for (int count; (count = in.read(buffer)) > 0; ) out.write(buffer, 0, count);
            return out.toString("UTF-8");
        } finally {
            connection.disconnect();
        }
    }

    /** shortcut: starts over after a lost connection; go on with a Range request (as SamModel does) if that happens often. */
    private static void fetch(Context context, Release release) throws IOException {
        File folder = folder(context);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Can't make " + folder);
        // Installing needs room for a copy and for what Android unpacks.
        if (folder.getUsableSpace() < release.size * 3) throw new IOException("Not enough storage");
        File partial = new File(folder, release.version + ".part");
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e); // every Android has it
        }
        HttpURLConnection connection = open(release.url);
        try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(partial)) {
            byte[] buffer = new byte[1 << 16];
            long done = 0;
            int shown = 0;
            for (int count; (count = in.read(buffer)) > 0; ) {
                done += count;
                if (done > release.size) throw new IOException("Too long");
                out.write(buffer, 0, count);
                digest.update(buffer, 0, count);
                int percent = (int) (done * 100 / release.size);
                if (percent != shown) {
                    shown = percent;
                    MAIN.post(() -> {
                        if (isBusy) show(context.getString(R.string.update_downloading, percent));
                    });
                }
            }
        } finally {
            connection.disconnect();
        }
        StringBuilder hex = new StringBuilder();
        for (byte b : digest.digest()) hex.append(String.format(Locale.ROOT, "%02x", b));
        if (!release.sha256.contentEquals(hex)) {
            partial.delete();
            throw new IOException("Damaged download");
        }
        if (!partial.renameTo(file(context, release.version))) throw new IOException("Can't write the update");
    }
}
