package io.github.focus098xdd.luna.camera;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Photos and films in the gallery, in DCIM/LunaCamera. */
final class Shots {
    private static final String FOLDER = "LunaCamera";

    private final ContentResolver resolver;

    Shots(Context context) {
        resolver = context.getContentResolver();
    }

    /** A name for a photo and its raw file, or a film. */
    static String name() {
        return "LUNA_" + new SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.ROOT).format(new Date());
    }

    /** Makes an entry to write to. The gallery shows it after {@link #finish}. */
    @SuppressLint("InlinedApi") // the pending ones are only used where they exist
    Uri create(String name, String extension, String type) throws IOException {
        boolean video = type.startsWith("video/");
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.DISPLAY_NAME, name + extension);
        values.put(MediaStore.MediaColumns.MIME_TYPE, type);
        values.put(video ? MediaStore.Video.Media.DATE_TAKEN : MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis());
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DCIM + "/" + FOLDER);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
        } else {
            File folder = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM), FOLDER);
            if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("No " + folder);
            values.put(MediaStore.MediaColumns.DATA, new File(folder, name + extension).getPath());
        }
        try {
            Uri uri = resolver.insert(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) throw new IOException("Not inserted");
            return uri;
        } catch (IllegalStateException | IllegalArgumentException | SecurityException e) {
            throw new IOException(e);
        }
    }

    void finish(Uri uri) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;
        ContentValues values = new ContentValues();
        values.put(MediaStore.MediaColumns.IS_PENDING, 0);
        resolver.update(uri, values, null, null);
    }

    void delete(Uri uri) {
        resolver.delete(uri, null, null);
    }
}
