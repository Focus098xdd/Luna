package io.github.focus098xdd.luna.light;

import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.util.AtomicFile;
import android.util.Log;

import org.json.JSONException;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * The photos in LunaLight: a folder each with where the photo is, its edit, its masks and a small picture. The photo
 * stays where it is and is never written to. Not backed up: another device couldn't open the photos.
 */
final class PhotoLibrary {
    private static final String TAG = "LunaLight";

    private final Context context;
    private final File root;

    PhotoLibrary(Context context) {
        this.context = context.getApplicationContext();
        root = new File(context.getNoBackupFilesDir(), "light");
    }

    /** The photos' ids, the newest first. */
    List<String> photos() {
        List<String> ids = new ArrayList<>();
        String[] names = root.list((folder, name) -> new File(folder, name + "/photo").isFile());
        if (names != null) ids.addAll(Arrays.asList(names));
        Collections.sort(ids, Collections.reverseOrder());
        return ids;
    }

    private File file(String id, String name) {
        return new File(new File(root, id), name);
    }

    /** Adds a picked photo; returns its id. */
    String add(Uri uri) throws IOException {
        try {
            context.getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException e) {
            throw new IOException(e);
        }
        long time = System.currentTimeMillis();
        while (new File(root, String.valueOf(time)).exists()) time++;
        String id = String.valueOf(time);
        if (!new File(root, id).mkdirs()) throw new IOException("Can't make a folder");
        write(id, "photo", uri.toString().getBytes(StandardCharsets.UTF_8));
        return id;
    }

    Uri uri(String id) throws IOException {
        return Uri.parse(new String(new AtomicFile(file(id, "photo")).readFully(), StandardCharsets.UTF_8));
    }

    Edit edit(String id) {
        try {
            return Edit.fromJson(new String(new AtomicFile(file(id, "edit.json")).readFully(), StandardCharsets.UTF_8));
        } catch (IOException e) {
            return new Edit(); // not edited yet
        } catch (JSONException e) {
            Log.w(TAG, "Edit of " + id, e);
            return new Edit();
        }
    }

    void saveEdit(String id, String json) throws IOException {
        write(id, "edit.json", json.getBytes(StandardCharsets.UTF_8));
    }

    private void write(String id, String name, byte[] data) throws IOException {
        AtomicFile file = new AtomicFile(file(id, name));
        FileOutputStream out = file.startWrite();
        try {
            out.write(data);
            file.finishWrite(out);
        } catch (IOException e) {
            file.failWrite(out);
            throw e;
        }
    }

    /** The small picture for the grid, or null. */
    Bitmap thumbnail(String id) {
        return BitmapFactory.decodeFile(file(id, "thumb.jpg").getPath());
    }

    long thumbnailTime(String id) {
        return file(id, "thumb.jpg").lastModified();
    }

    void saveThumbnail(String id, Bitmap bitmap) throws IOException {
        if (!new File(root, id).isDirectory()) return; // removed meanwhile
        try (FileOutputStream out = new FileOutputStream(file(id, "thumb.jpg"))) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out);
        }
    }

    /** A mask, {@link MaskMath#FINE} squared bytes. */
    byte[] mask(String id, String name) throws IOException {
        Bitmap bitmap = BitmapFactory.decodeFile(file(id, name).getPath());
        if (bitmap == null || bitmap.getWidth() != MaskMath.FINE || bitmap.getHeight() != MaskMath.FINE) {
            throw new IOException("Mask " + name);
        }
        int[] pixels = new int[MaskMath.FINE * MaskMath.FINE];
        bitmap.getPixels(pixels, 0, MaskMath.FINE, 0, 0, MaskMath.FINE, MaskMath.FINE);
        byte[] mask = new byte[pixels.length];
        for (int i = 0; i < mask.length; i++) mask[i] = (byte) pixels[i];
        return mask;
    }

    void saveMask(String id, String name, byte[] mask) throws IOException {
        int[] pixels = new int[mask.length];
        for (int i = 0; i < mask.length; i++) pixels[i] = 0xFF000000 | (mask[i] & 0xFF) * 0x010101;
        Bitmap bitmap = Bitmap.createBitmap(pixels, MaskMath.FINE, MaskMath.FINE, Bitmap.Config.ARGB_8888);
        try (FileOutputStream out = new FileOutputStream(file(id, name))) {
            if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new IOException("Mask " + name);
        }
    }

    /** Deletes the masks that {@code edit} doesn't use: undo can't go back to them any more. */
    void deleteUnusedMasks(String id, Edit edit) {
        Set<String> used = new HashSet<>();
        for (Edit.Mask mask : edit.masks) used.add(mask.file);
        File[] files = new File(root, id).listFiles((folder, name) -> name.startsWith("mask_") && !used.contains(name));
        if (files != null) for (File file : files) file.delete();
    }

    /** Takes a photo out of LunaLight, with its edit. The photo itself stays. */
    void remove(String id) {
        try {
            context.getContentResolver().releasePersistableUriPermission(uri(id), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (IOException | SecurityException e) {
            Log.w(TAG, "Release " + id, e);
        }
        File[] files = new File(root, id).listFiles();
        if (files != null) for (File file : files) file.delete();
        new File(root, id).delete();
    }
}
