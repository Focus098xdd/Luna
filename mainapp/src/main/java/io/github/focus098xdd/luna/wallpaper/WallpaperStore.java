package io.github.focus098xdd.luna.wallpaper;

import android.content.ContentResolver;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.Size;
import androidx.annotation.RequiresApi;

import io.github.focus098xdd.luna.ui.DesignScale;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Luna's own wallpaper: imports a picked image, downscales it to cover the screen, and keeps it
 * as a JPEG in the app's files dir (so no URI permission is needed later). Every wallpaper set
 * is also kept in a "recent" list (newest first, at most {@link #MAX_RECENT}) so Luna Settings
 * can switch back to it. All decoding and file IO runs on a background thread; callbacks
 * arrive on the main thread.
 */
public final class WallpaperStore {
    public interface Callback {
        /** {@code wallpaper} is null when there is none, or when an import failed. */
        void onResult(Bitmap wallpaper);
    }

    /** A recently used wallpaper: its saved file, a small thumbnail, and whether it is shown now. */
    public static final class Recent {
        public final File file;
        public final Bitmap thumbnail;
        public final boolean current;

        /** A recent wallpaper: its file, a thumbnail, and whether it is in use. */
        public Recent(File file, Bitmap thumbnail, boolean current) {
            this.file = file;
            this.thumbnail = thumbnail;
            this.current = current;
        }
    }

    public interface RecentsCallback {
        void onResult(List<Recent> recents);
    }

    private static final String TAG = "WallpaperStore";
    private static final String FILE_NAME = "wallpaper.jpg";
    private static final int JPEG_QUALITY = 92;
    private static final String RECENT_DIR = "wallpaper_recent";
    private static final int MAX_RECENT = 8;
    private static final int THUMBNAIL_SAMPLE = 8;
    private static final String PREFS = "wallpaper_store";
    private static final String KEY_CURRENT = "current_recent";

    private final Context appContext;
    private final File file;
    private final File recentDir;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainThread = new Handler(Looper.getMainLooper());

    /** Stores wallpapers in context's app files. */
    public WallpaperStore(Context context) {
        appContext = context.getApplicationContext();
        file = new File(appContext.getFilesDir(), FILE_NAME);
        recentDir = new File(appContext.getFilesDir(), RECENT_DIR);
    }

    /** True if a wallpaper file is saved. */
    public boolean hasWallpaper() {
        return file.exists();
    }

    /** Decodes the saved wallpaper in the background and delivers it on the main thread. */
    public void load(Callback callback) {
        executor.execute(() -> {
            Bitmap wallpaper = null;
            try {
                // Older versions saved it up to twice as large as a phone shows it.
                if (file.exists()) wallpaper = decode(Uri.fromFile(file));
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                Log.w(TAG, "Can't load the saved wallpaper", error);
            }
            deliver(callback, wallpaper);
        });
    }

    /** Decodes {@code uri} scaled to cover the screen, then saves it. */
    public void importImage(Uri uri, Callback callback) {
        executor.execute(() -> {
            Bitmap wallpaper = null;
            try {
                wallpaper = decode(uri);
                save(wallpaper);
                addCurrentToRecent();
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                Log.w(TAG, "Wallpaper import failed for " + uri, error);
                wallpaper = null;
            }
            deliver(callback, wallpaper);
        });
    }

    /** Removes the wallpaper (its copy in the recent list stays). */
    public void clear() {
        //noinspection ResultOfMethodCallIgnored
        file.delete();
        setCurrentRecent(null);
    }

    /** Recent wallpapers with thumbnails, newest first. Seeds the list with the current one. */
    public void loadRecents(RecentsCallback callback) {
        executor.execute(() -> {
            if (file.exists() && listRecentFiles().isEmpty()) {
                try {
                    addCurrentToRecent();
                } catch (IOException e) {
                    Log.w(TAG, "Could not keep the current wallpaper as recent", e);
                }
            }
            String current = file.exists() ? currentRecent() : null;
            List<Recent> recents = new ArrayList<>();
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = THUMBNAIL_SAMPLE;
            for (File recent : listRecentFiles()) {
                Bitmap thumbnail = BitmapFactory.decodeFile(recent.getPath(), options);
                if (thumbnail != null) {
                    recents.add(new Recent(recent, thumbnail, recent.getName().equals(current)));
                }
            }
            mainThread.post(() -> callback.onResult(recents));
        });
    }

    /** Makes a recent wallpaper the current one again (and the newest recent); then runs {@code done}. */
    public void useRecent(File recent, Runnable done) {
        executor.execute(() -> {
            try {
                File temp = new File(file.getParentFile(), FILE_NAME + ".tmp");
                copy(recent, temp);
                if (!temp.renameTo(file)) throw new IOException("Could not save wallpaper");
                File newest = new File(recentDir, System.currentTimeMillis() + ".jpg");
                if (recent.renameTo(newest)) setCurrentRecent(newest.getName());
            } catch (IOException e) {
                Log.w(TAG, "Could not switch to " + recent, e);
            }
            mainThread.post(done);
        });
    }

    /** Takes a wallpaper out of the recent list (the current wallpaper itself stays). */
    public void removeRecent(File recent, Runnable done) {
        executor.execute(() -> {
            //noinspection ResultOfMethodCallIgnored
            recent.delete();
            if (recent.getName().equals(currentRecent())) setCurrentRecent(null);
            mainThread.post(done);
        });
    }

    /** Copies the saved wallpaper into the recent list as its newest entry, then trims it. */
    private void addCurrentToRecent() throws IOException {
        if (!recentDir.exists() && !recentDir.mkdirs()) throw new IOException("No recent folder");
        File recent = new File(recentDir, System.currentTimeMillis() + ".jpg");
        copy(file, recent);
        setCurrentRecent(recent.getName());
        List<File> recents = listRecentFiles();
        for (int index = MAX_RECENT; index < recents.size(); index++) {
            //noinspection ResultOfMethodCallIgnored
            recents.get(index).delete();
        }
    }

    /** Newest first (files are named by the time they were added). */
    private List<File> listRecentFiles() {
        List<File> recents = new ArrayList<>();
        File[] files = recentDir.listFiles((dir, name) -> name.endsWith(".jpg"));
        if (files != null) recents.addAll(Arrays.asList(files));
        Collections.sort(recents, (left, right) -> right.getName().compareTo(left.getName()));
        return recents;
    }

    /** File name of the recent wallpaper in use, or null. */
    private String currentRecent() {
        return appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_CURRENT, null);
    }

    /** Saves which recent wallpaper is in use. */
    private void setCurrentRecent(String name) {
        appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_CURRENT, name).apply();
    }

    /** Copies a file. */
    private static void copy(File from, File to) throws IOException {
        try (InputStream in = new FileInputStream(from); OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = in.read(buffer)) > 0) out.write(buffer, 0, read);
        }
    }

    /** Decodes an image, upright and scaled down to cover the screen the way Luna is held. */
    private Bitmap decode(Uri uri) throws IOException {
        DisplayMetrics metrics = appContext.getResources().getDisplayMetrics();
        int longSide = Math.max(metrics.widthPixels, metrics.heightPixels);
        int shortSide = Math.min(metrics.widthPixels, metrics.heightPixels);
        boolean phone = DesignScale.isPhoneScreen(appContext);
        int width = phone ? shortSide : longSide;
        int height = phone ? longSide : shortSide;
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? decodeNew(uri, width, height) : decodeLegacy(uri, width, height);
    }

    @RequiresApi(Build.VERSION_CODES.P) // decodeLegacy handles older versions
    private Bitmap decodeNew(Uri uri, int width, int height) throws IOException {
        ImageDecoder.Source source = ImageDecoder.createSource(appContext.getContentResolver(), uri);
        return ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
            Size size = info.getSize();
            float scale = coverScale(size.getWidth(), size.getHeight(), width, height);
            decoder.setTargetSize(Math.max(1, Math.round(size.getWidth() * scale)),
                    Math.max(1, Math.round(size.getHeight() * scale)));
            // Software bitmap so it can be compressed to the saved JPEG.
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
        });
    }

    /** Pre-Android 9: BitmapFactory with power-of-two sampling plus manual EXIF rotation. */
    private Bitmap decodeLegacy(Uri uri, int width, int height) throws IOException {
        ContentResolver resolver = appContext.getContentResolver();
        int rotation;
        try (InputStream in = openStream(resolver, uri)) {
            rotation = exifRotation(new ExifInterface(in));
        }

        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream in = openStream(resolver, uri)) {
            BitmapFactory.decodeStream(in, null, bounds);
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw new IOException("Not an image");

        boolean sideways = rotation == 90 || rotation == 270;
        float scale = coverScale(sideways ? bounds.outHeight : bounds.outWidth,
                sideways ? bounds.outWidth : bounds.outHeight, width, height);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (scale * options.inSampleSize * 2 <= 1f) options.inSampleSize *= 2;

        Bitmap sampled;
        try (InputStream in = openStream(resolver, uri)) {
            sampled = BitmapFactory.decodeStream(in, null, options);
        }
        if (sampled == null) throw new IOException("Not an image");

        float remainingScale = scale * options.inSampleSize;
        Matrix matrix = new Matrix();
        matrix.postScale(remainingScale, remainingScale);
        matrix.postRotate(rotation);
        Bitmap result = Bitmap.createBitmap(sampled, 0, 0, sampled.getWidth(), sampled.getHeight(), matrix, true);
        if (result != sampled) sampled.recycle();
        return result;
    }

    /** Writes the wallpaper as files/wallpaper.jpg. */
    private void save(Bitmap wallpaper) throws IOException {
        // Write to a temp file first so a failed import never destroys the current wallpaper.
        File temp = new File(file.getParentFile(), FILE_NAME + ".tmp");
        try (FileOutputStream out = new FileOutputStream(temp)) {
            if (!wallpaper.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) {
                throw new IOException("Could not encode wallpaper");
            }
        }
        if (!temp.renameTo(file)) throw new IOException("Could not save wallpaper");
    }

    /** Calls back with the wallpaper on the main thread. */
    private void deliver(Callback callback, Bitmap wallpaper) {
        mainThread.post(() -> callback.onResult(wallpaper));
    }

    /** Opens a content URI, failing if it can't be read. */
    private static InputStream openStream(ContentResolver resolver, Uri uri) throws IOException {
        InputStream in = resolver.openInputStream(uri);
        if (in == null) throw new IOException("Cannot open " + uri);
        return in;
    }

    /** The clockwise rotation (0, 90, 180 or 270) recorded in a photo's EXIF data. */
    private static int exifRotation(ExifInterface exif) {
        switch (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
            case ExifInterface.ORIENTATION_ROTATE_90: return 90;
            case ExifInterface.ORIENTATION_ROTATE_180: return 180;
            case ExifInterface.ORIENTATION_ROTATE_270: return 270;
            default: return 0;
        }
    }

    /** Scale (never above 1) at which a source image just covers the target, like centerCrop. */
    private static float coverScale(int sourceWidth, int sourceHeight, int targetWidth, int targetHeight) {
        return Math.min(1f, Math.max(targetWidth / (float) sourceWidth, targetHeight / (float) sourceHeight));
    }
}
