package io.github.focus098xdd.luna.widgets;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageDecoder;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Size;
import android.widget.Toast;

import io.github.focus098xdd.luna.R;
import io.github.focus098xdd.luna.wallpaper.WallpaperController;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * The Photos widgets' pictures: the user picks them with the system photo picker (no storage
 * permission), and Luna keeps scaled-down copies in {@code files/widget_photos}. Picking
 * again replaces the set. Decoding and saving run off the main thread.
 */
public final class PhotoStore {
    /** Request code of the photo picker; {@link #onActivityResult} handles its result. */
    private static final int REQUEST_PICK_PHOTOS = 4102;
    private static final int MAX_PHOTOS = 12;
    /** Longest side of a saved copy, in pixels. */
    private static final int MAX_SIDE = 1280;
    private static final String DIRECTORY = "widget_photos";

    /** Receives a decoded photo on the main thread (null if it could not be read). */
    interface BitmapCallback {
        /** The photo, or null. */
        void onResult(Bitmap bitmap);
    }

    private static final Executor executor = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** Static helpers only. */
    private PhotoStore() { }

    /** {@code listener} runs on the main thread when the set of photos changes. */
    static void addListener(Runnable listener) {
        if (!listeners.contains(listener)) listeners.add(listener);
    }

    /** Stops calling {@code listener}. */
    static void removeListener(Runnable listener) {
        listeners.remove(listener);
    }

    /** The saved photos, in the order they were picked. */
    static List<File> photos(Context context) {
        File[] files = directory(context).listFiles((dir, name) -> name.endsWith(".jpg"));
        List<File> photos = new ArrayList<>();
        if (files != null) photos.addAll(Arrays.asList(files));
        Collections.sort(photos, (left, right) -> left.getName().compareTo(right.getName()));
        return photos;
    }

    /** Opens the system photo picker for several pictures. */
    @SuppressLint("InlinedApi") // the extra is only read by the photo picker, which exists when its action is used
    static void pick(Context context) {
        if (!(context instanceof Activity)) return;
        Intent intent = WallpaperController.createPickerIntent();
        if (MediaStore.ACTION_PICK_IMAGES.equals(intent.getAction())) {
            intent.putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MAX_PHOTOS);
        } else {
            intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        try {
            ((Activity) context).startActivityForResult(intent, REQUEST_PICK_PHOTOS);
        } catch (ActivityNotFoundException e) {
            Toast.makeText(context, R.string.wallpaper_error, Toast.LENGTH_SHORT).show();
        }
    }

    /** Takes the photo picker's result: true if the request was this store's. */
    public static boolean onActivityResult(Context context, int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PICK_PHOTOS) return false;
        if (resultCode != Activity.RESULT_OK || data == null) return true;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) {
            for (int index = 0; index < clip.getItemCount() && uris.size() < MAX_PHOTOS; index++) {
                uris.add(clip.getItemAt(index).getUri());
            }
        } else if (data.getData() != null) {
            uris.add(data.getData());
        }
        if (uris.isEmpty()) return true;
        Context app = context.getApplicationContext();
        executor.execute(() -> {
            boolean saved = replaceWith(app, uris);
            main.post(() -> {
                if (!saved) Toast.makeText(app, R.string.wallpaper_error, Toast.LENGTH_SHORT).show();
                for (Runnable listener : listeners) listener.run();
            });
        });
        return true;
    }

    /** Decodes a saved photo for a width x height view, off the main thread. */
    static void load(File photo, int width, int height, BitmapCallback callback) {
        executor.execute(() -> {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(photo.getPath(), options);
            options.inSampleSize = 1;
            while (options.outWidth / (options.inSampleSize * 2) >= width
                    && options.outHeight / (options.inSampleSize * 2) >= height) {
                options.inSampleSize *= 2;
            }
            options.inJustDecodeBounds = false;
            Bitmap bitmap = BitmapFactory.decodeFile(photo.getPath(), options);
            main.post(() -> callback.onResult(bitmap));
        });
    }

    /** Saves copies of the picked images and then removes the old ones; false if none could be read. */
    private static boolean replaceWith(Context context, List<Uri> uris) {
        File directory = directory(context);
        if (!directory.exists() && !directory.mkdirs()) return false;
        List<File> old = photos(context);
        long stamp = System.currentTimeMillis();
        int saved = 0;
        for (Uri uri : uris) {
            try {
                Bitmap bitmap = decode(context, uri);
                File target = new File(directory, (stamp + saved) + ".jpg");
                try (FileOutputStream out = new FileOutputStream(target)) {
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out);
                }
                bitmap.recycle();
                saved++;
            } catch (IOException | RuntimeException ignored) { }
        }
        if (saved == 0) return false;
        for (File file : old) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
        return true;
    }

    /** Decodes a picked image upright, scaled so its longest side is at most {@link #MAX_SIDE}. */
    private static Bitmap decode(Context context, Uri uri) throws IOException {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.Source source = ImageDecoder.createSource(context.getContentResolver(), uri);
            return ImageDecoder.decodeBitmap(source, (decoder, info, ignored) -> {
                Size size = info.getSize();
                float scale = Math.min(1f, MAX_SIDE / (float) Math.max(size.getWidth(), size.getHeight()));
                decoder.setTargetSize(Math.max(1, Math.round(size.getWidth() * scale)),
                        Math.max(1, Math.round(size.getHeight() * scale)));
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE); // so it can be compressed
            });
        }
        int rotation = 0;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            if (in != null) {
                int orientation = new ExifInterface(in).getAttributeInt(ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
                rotation = orientation == ExifInterface.ORIENTATION_ROTATE_90 ? 90
                        : orientation == ExifInterface.ORIENTATION_ROTATE_180 ? 180
                        : orientation == ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            }
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            BitmapFactory.decodeStream(in, null, options);
        }
        options.inSampleSize = 1;
        while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > MAX_SIDE) {
            options.inSampleSize *= 2;
        }
        options.inJustDecodeBounds = false;
        Bitmap sampled;
        try (InputStream in = context.getContentResolver().openInputStream(uri)) {
            sampled = BitmapFactory.decodeStream(in, null, options);
        }
        if (sampled == null) throw new IOException("Not an image");
        if (rotation == 0) return sampled;
        Matrix matrix = new Matrix();
        matrix.postRotate(rotation);
        Bitmap upright = Bitmap.createBitmap(sampled, 0, 0, sampled.getWidth(), sampled.getHeight(), matrix, true);
        if (upright != sampled) sampled.recycle();
        return upright;
    }

    /** The folder the copies live in. */
    private static File directory(Context context) {
        return new File(context.getFilesDir(), DIRECTORY);
    }
}
