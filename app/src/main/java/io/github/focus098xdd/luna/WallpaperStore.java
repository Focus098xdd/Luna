package io.github.focus098xdd.luna;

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
import android.util.Log;
import android.util.Size;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Luna's own wallpaper: imports a picked image, downscales it to cover the screen, and keeps it
 * as a JPEG in the app's files dir (so no URI permission is needed later). All decoding and
 * file IO runs on a background thread; callbacks arrive on the main thread.
 */
final class WallpaperStore {
    interface Callback {
        /** {@code wallpaper} is null when there is none, or when an import failed. */
        void onResult(Bitmap wallpaper);
    }

    private static final String TAG = "WallpaperStore";
    private static final String FILE_NAME = "wallpaper.jpg";
    private static final int JPEG_QUALITY = 92;

    private final Context appContext;
    private final File file;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainThread = new Handler(Looper.getMainLooper());

    WallpaperStore(Context context) {
        appContext = context.getApplicationContext();
        file = new File(appContext.getFilesDir(), FILE_NAME);
    }

    boolean hasWallpaper() {
        return file.exists();
    }

    void load(Callback callback) {
        executor.execute(() -> {
            Bitmap wallpaper = null;
            try {
                if (file.exists()) wallpaper = BitmapFactory.decodeFile(file.getPath());
            } catch (OutOfMemoryError error) {
                Log.w(TAG, "Saved wallpaper too large to load", error);
            }
            deliver(callback, wallpaper);
        });
    }

    /** Decodes {@code uri} scaled to cover a {@code width} x {@code height} screen, then saves it. */
    void importImage(Uri uri, int width, int height, Callback callback) {
        executor.execute(() -> {
            Bitmap wallpaper = null;
            try {
                wallpaper = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                        ? decode(uri, width, height)
                        : decodeLegacy(uri, width, height);
                save(wallpaper);
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                Log.w(TAG, "Wallpaper import failed for " + uri, error);
                wallpaper = null;
            }
            deliver(callback, wallpaper);
        });
    }

    void clear() {
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private Bitmap decode(Uri uri, int width, int height) throws IOException {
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

    private void deliver(Callback callback, Bitmap wallpaper) {
        mainThread.post(() -> callback.onResult(wallpaper));
    }

    private static InputStream openStream(ContentResolver resolver, Uri uri) throws IOException {
        InputStream in = resolver.openInputStream(uri);
        if (in == null) throw new IOException("Cannot open " + uri);
        return in;
    }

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
