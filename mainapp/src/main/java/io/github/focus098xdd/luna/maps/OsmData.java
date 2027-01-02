package io.github.focus098xdd.luna.maps;

import android.app.DownloadManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Where {@link Scenery} comes from: the region's OpenStreetMap file from Geofabrik if the user downloaded one, else
 * OpenStreetMap's own vector tiles, which are kept for a week as its tile policy asks. That policy forbids loading
 * tiles ahead for offline use, so only those of the next kilometres are asked for.
 */
final class OsmData {
    /** A part of the world Geofabrik has a file for. */
    static final class Region {
        final String id;
        final String name;
        final String url;
        long bytes;

        Region(String id, String name, String url) {
            this.id = id;
            this.name = name;
            this.url = url;
        }
    }

    private static final String INDEX = "https://download.geofabrik.de/index-v1.json";
    private static final String TILES = "https://vector.openstreetmap.org/shortbread_v1/";
    private static final long TILE_AGE_MS = 7 * 24 * 3_600_000L;
    private static final int TILES_KEPT = 100;
    /** How much of the route is read at once. */
    private static final double FILE_METERS = 30_000;
    private static final double TILE_METERS = 3_000;
    private static final String FOLDER = "osm"; // left out of backups: see backup_rules.xml
    private static final String ENDING = ".osm.pbf";
    private static final String KEY_DOWNLOAD = "osm_download";
    private static final String KEY_NAME = "osm_name";

    private final Context context;
    private final SharedPreferences prefs;
    private final DownloadManager downloads;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    OsmData(Context context) {
        this.context = context.getApplicationContext();
        prefs = SavedPlaces.prefs(context);
        downloads = context.getSystemService(DownloadManager.class);
    }

    // ---- What is beside the route ----

    /** From this far along the route on; null if nothing could be read. */
    void load(Guidance guidance, double along, MapsApi.Callback<Scenery> callback) {
        executor.execute(() -> {
            Scenery found = null;
            progress(); // one that finished since then
            File file = file();
            if (file != null) {
                try {
                    long began = SystemClock.elapsedRealtime();
                    found = begin(guidance, along, FILE_METERS);
                    OsmFile.read(file, found);
                    Log.i("LunaMaps", "Read " + file.getName() + " in " + (SystemClock.elapsedRealtime() - began) + " ms");
                    if (found.streets.isEmpty()) found = null; // the trip is somewhere else
                } catch (IOException e) {
                    found = null;
                    Log.w("LunaMaps", "Can't read " + file, e);
                }
            }
            if (found == null) {
                try {
                    found = begin(guidance, along, TILE_METERS);
                    readTiles(guidance, along, found);
                } catch (IOException e) {
                    found = null;
                    Log.w("LunaMaps", "No scenery", e);
                }
            }
            Scenery result = found;
            main.post(() -> callback.onResult(result));
        });
    }

    private static Scenery begin(Guidance guidance, double along, double meters) {
        double to = Math.min(guidance.length(), along + meters);
        return new Scenery(guidance.line(Math.max(0, along - 100), to).toArray(new double[0][]), to);
    }

    private void readTiles(Guidance guidance, double along, Scenery into) throws IOException {
        java.util.Set<Long> wanted = new java.util.LinkedHashSet<>();
        for (double there = Math.max(0, along - 100); there < into.to + 50; there += 50) {
            Guidance.Spot spot = guidance.at(Math.min(into.to, there));
            for (int i = 0; i < 4; i++) { // also the next tile's buildings, when the road runs along its edge
                double lat = spot.lat + (i < 2 ? -0.0008 : 0.0008);
                double lon = spot.lon + (i % 2 == 0 ? -0.0008 : 0.0008);
                wanted.add((long) OsmTile.x(lon) << 32 | OsmTile.y(lat));
            }
        }
        for (long tile : wanted) {
            int x = (int) (tile >> 32);
            int y = (int) tile;
            OsmTile.read(tile(x, y), x, y, into);
        }
    }

    private byte[] tile(int x, int y) throws IOException {
        File folder = new File(context.getCacheDir(), "osm-tiles");
        File file = new File(folder, x + "-" + y + ".mvt");
        if (file.isFile() && System.currentTimeMillis() - file.lastModified() < TILE_AGE_MS) return Files.readAllBytes(file.toPath());
        byte[] tile;
        try {
            tile = MapsApi.downloadBytes(TILES + OsmTile.ZOOM + "/" + x + "/" + y + ".mvt", null);
        } catch (IOException e) {
            if (file.isFile()) return Files.readAllBytes(file.toPath()); // old is better than nothing
            throw e;
        }
        Files.createDirectories(folder.toPath());
        File[] kept = folder.listFiles();
        if (kept != null && kept.length >= TILES_KEPT) {
            Arrays.sort(kept, Comparator.comparingLong(File::lastModified));
            for (int i = 0; i <= kept.length - TILES_KEPT; i++) kept[i].delete();
        }
        File part = new File(folder, file.getName() + ".part");
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(tile);
        }
        part.renameTo(file);
        return tile;
    }

    // ---- Geofabrik's file ----

    private File folder() {
        return new File(context.getExternalFilesDir(null), FOLDER);
    }

    /** The downloaded region, or null. */
    File file() {
        File[] files = folder().listFiles((folder, name) -> name.endsWith(ENDING));
        return files == null || files.length == 0 ? null : files[0];
    }

    /** What the region downloaded, or being downloaded, is called. */
    String name() {
        return prefs.getString(KEY_NAME, "");
    }

    /** The smallest region around a spot; null if there is none or Geofabrik can't be reached. */
    void findRegion(double lat, double lon, MapsApi.Callback<Region> callback) {
        executor.execute(() -> {
            Region found = null;
            try {
                found = region(new String(MapsApi.downloadBytes(INDEX, null), StandardCharsets.UTF_8), lat, lon);
                if (found != null) found.bytes = size(found.url);
            } catch (IOException | JSONException e) {
                found = null;
                Log.w("LunaMaps", "No region", e);
            }
            Region result = found;
            main.post(() -> callback.onResult(result));
        });
    }

    private static long size(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestMethod("HEAD");
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(20_000);
        connection.setRequestProperty("User-Agent", "LunaMaps");
        try {
            long size = connection.getContentLengthLong();
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK || size <= 0) throw new IOException("HTTP " + connection.getResponseCode());
            return size;
        } finally {
            connection.disconnect();
        }
    }

    /** {@code index} is GeoJSON: each region with its outline and its files. */
    static Region region(String index, double lat, double lon) throws JSONException {
        JSONArray regions = new JSONObject(index).getJSONArray("features");
        Region best = null;
        double least = Double.MAX_VALUE;
        for (int i = 0; i < regions.length(); i++) {
            JSONObject geometry = regions.getJSONObject(i).optJSONObject("geometry");
            JSONObject about = regions.getJSONObject(i).getJSONObject("properties");
            String url = about.getJSONObject("urls").optString("pbf");
            if (geometry == null || !url.startsWith("https://download.geofabrik.de/") || !about.getString("id").matches("[a-z0-9/_-]+")) continue;
            JSONArray shapes = geometry.getJSONArray("coordinates");
            if (geometry.getString("type").equals("Polygon")) shapes = new JSONArray().put(shapes);
            double size = 0;
            boolean inside = false;
            for (int j = 0; j < shapes.length(); j++) {
                JSONArray ring = shapes.getJSONArray(j).getJSONArray(0);
                double area = 0;
                for (int k = 0, before = ring.length() - 1; k < ring.length(); before = k++) {
                    double x = ring.getJSONArray(k).getDouble(0);
                    double y = ring.getJSONArray(k).getDouble(1);
                    double oldX = ring.getJSONArray(before).getDouble(0);
                    double oldY = ring.getJSONArray(before).getDouble(1);
                    area += oldX * y - x * oldY;
                    if (y > lat != oldY > lat && lon < (oldX - x) * (lat - y) / (oldY - y) + x) inside = !inside;
                }
                size += Math.abs(area);
            }
            if (!inside || size >= least) continue;
            least = size;
            best = new Region(about.getString("id").replace('/', '-'), about.getString("name"), url);
        }
        return best;
    }

    /** Android's own download service does it, also when LunaMaps is closed, and shows a notification. */
    void download(Region region) {
        delete();
        DownloadManager.Request request = new DownloadManager.Request(Uri.parse(region.url))
                .setTitle("LunaMaps: " + region.name)
                .addRequestHeader("User-Agent", "LunaMaps")
                .setDestinationInExternalFilesDir(context, null, FOLDER + "/" + region.id + ENDING + ".part");
        prefs.edit().putLong(KEY_DOWNLOAD, downloads.enqueue(request)).putString(KEY_NAME, region.name).apply();
    }

    /** In percent; -1 if none is under way. Puts a finished one in its place. */
    int progress() {
        long id = prefs.getLong(KEY_DOWNLOAD, -1);
        if (id < 0) return -1;
        try (Cursor cursor = downloads.query(new DownloadManager.Query().setFilterById(id))) {
            int status = !cursor.moveToFirst() ? DownloadManager.STATUS_FAILED
                    : cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            if (status != DownloadManager.STATUS_SUCCESSFUL && status != DownloadManager.STATUS_FAILED) {
                long done = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                long all = cursor.getLong(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                return all <= 0 ? 0 : (int) (done * 100 / all);
            }
            File[] parts = folder().listFiles((folder, name) -> name.endsWith(".part"));
            if (status == DownloadManager.STATUS_SUCCESSFUL && parts != null) {
                for (File part : parts) part.renameTo(new File(part.getPath().substring(0, part.getPath().length() - 5)));
            }
            prefs.edit().remove(KEY_DOWNLOAD).apply();
            return -1;
        }
    }

    /** Also ends a download. */
    void delete() {
        long id = prefs.getLong(KEY_DOWNLOAD, -1);
        if (id >= 0) downloads.remove(id);
        File[] files = folder().listFiles();
        if (files != null) for (File file : files) file.delete();
        prefs.edit().remove(KEY_DOWNLOAD).remove(KEY_NAME).apply();
    }
}
