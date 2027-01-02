package io.github.focus098xdd.luna.maps;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.zip.DataFormatException;
import java.util.zip.Inflater;

/**
 * Finds what lies beside a route in a whole country's OpenStreetMap file (.osm.pbf, as Geofabrik makes them). The
 * file has no index, so all of it is read: first every point, of which those near the route are kept, then the ways
 * that use them. Plain Java.
 * shortcut: relations are not read, so a building with a courtyard or a large lake can be missing.
 */
final class OsmFile {
    /** One block of the file, still packed. */
    private static final class Blob {
        byte[] data;
        /** Whether it is about the map, not about the file. */
        boolean isMap;
    }

    /** What one thread found among the points. */
    private static final class Points {
        long[] ids = new long[64];
        double[] lats = new double[64];
        double[] lons = new double[64];
        int count;
        /** The block has more than points: the ways begin here. */
        boolean last;

        void add(long id, double lat, double lon) {
            if (count == ids.length) {
                ids = Arrays.copyOf(ids, count * 2);
                lats = Arrays.copyOf(lats, count * 2);
                lons = Arrays.copyOf(lons, count * 2);
            }
            ids[count] = id;
            lats[count] = lat;
            lons[count++] = lon;
        }
    }

    private static final int MAX_BLOCK = 32 << 20; // the format's own limit
    private static final int THREADS = Math.max(1, Math.min(4, Runtime.getRuntime().availableProcessors() - 1));
    private static final int FILTER = (1 << 22) - 1;

    private final Scenery scenery;
    /** The points near the route, in the order of their ids; and a quick no for most others. */
    private final Points near = new Points();
    private final BitSet maybe = new BitSet(FILTER + 1);

    private OsmFile(Scenery scenery) {
        this.scenery = scenery;
    }

    /** Takes seconds: not for the main thread. Ends early when its thread is interrupted. */
    static void read(File file, Scenery into) throws IOException {
        ExecutorService threads = Executors.newFixedThreadPool(THREADS);
        try {
            new OsmFile(into).read(file, threads);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Cancelled", e);
        } catch (ExecutionException e) {
            throw new IOException("Broken file", e.getCause());
        } finally {
            threads.shutdownNow();
        }
    }

    private void read(File file, ExecutorService threads) throws IOException, InterruptedException, ExecutionException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file), 1 << 20))) {
            // The blocks handed out and not yet looked at, oldest first; few, so they fit in memory.
            List<Blob> blobs = new ArrayList<>();
            List<Future<Points>> found = new ArrayList<>();
            boolean ways = false;
            while (!ways) {
                Blob blob = next(in);
                if (blob != null) {
                    blobs.add(blob);
                    found.add(threads.submit(() -> points(unpack(blob.data))));
                }
                if (blobs.size() == THREADS * 2 || blob == null) {
                    if (found.isEmpty()) break;
                    Points some = found.remove(0).get();
                    // They come in the order of their ids.
                    for (int i = 0; i < some.count; i++) {
                        near.add(some.ids[i], some.lats[i], some.lons[i]);
                        maybe.set((int) some.ids[i] & FILTER);
                    }
                    ways = some.last;
                    if (!ways) blobs.remove(0);
                }
            }
            if (near.count == 0) return;
            // Those after the first with ways were only searched for points: again, for ways.
            for (Future<Points> rest : found) rest.get();
            List<Future<Boolean>> done = new ArrayList<>();
            for (Blob blob : blobs) done.add(threads.submit(() -> ways(unpack(blob.data))));
            for (Blob blob = next(in); blob != null || !done.isEmpty(); blob = blob == null ? null : next(in)) {
                if (blob != null) {
                    byte[] data = blob.data;
                    done.add(threads.submit(() -> ways(unpack(data))));
                }
                if ((blob == null || done.size() == THREADS * 2) && !done.remove(0).get()) break; // only relations follow
            }
        }
    }

    /** The next block about the map, or null at the end. */
    private static Blob next(DataInputStream in) throws IOException {
        while (true) {
            int length;
            try {
                length = in.readInt();
            } catch (EOFException e) {
                return null;
            }
            Blob blob = new Blob();
            Proto header = new Proto(bytes(in, length), 0, length);
            int size = 0;
            while (header.next()) {
                if (header.field == 1) blob.isMap = header.text().equals("OSMData");
                else if (header.field == 3) size = (int) header.varint();
                else header.skip();
            }
            blob.data = bytes(in, size);
            if (blob.isMap) return blob;
        }
    }

    private static byte[] bytes(DataInputStream in, int size) throws IOException {
        if (size < 0 || size > MAX_BLOCK) throw new IOException("Not an OpenStreetMap file");
        byte[] bytes = new byte[size];
        in.readFully(bytes);
        return bytes;
    }

    private static Proto unpack(byte[] data) throws IOException, DataFormatException {
        Proto blob = new Proto(data, 0, data.length);
        int size = 0;
        Proto packed = null;
        while (blob.next()) {
            if (blob.field == 1) return blob.inside();
            if (blob.field == 2) size = (int) blob.varint();
            else if (blob.field == 3) packed = blob.inside();
            else blob.skip();
        }
        if (packed == null || size < 0 || size > MAX_BLOCK) throw new IOException("Packed in an unknown way");
        byte[] plain = new byte[size];
        Inflater inflater = new Inflater();
        try {
            inflater.setInput(data, packed.at, packed.end - packed.at);
            int done = 0;
            while (done < size && !inflater.finished()) {
                int more = inflater.inflate(plain, done, size - done);
                if (more == 0) break;
                done += more;
            }
            if (done < size) throw new IOException("Cut off");
        } finally {
            inflater.end();
        }
        return new Proto(plain, 0, size);
    }

    /** A block's groups, its words and how its coordinates are written. */
    private static final class Block {
        final List<Proto> groups = new ArrayList<>();
        final List<Proto> words = new ArrayList<>();
        long granularity = 100;
        long latOffset;
        long lonOffset;

        Block(Proto block) throws IOException {
            while (block.next()) {
                switch (block.field) {
                    case 1:
                        Proto table = block.inside();
                        while (table.next()) words.add(table.inside());
                        break;
                    case 2: groups.add(block.inside()); break;
                    case 17: granularity = block.varint(); break;
                    case 19: latOffset = block.varint(); break;
                    case 20: lonOffset = block.varint(); break;
                    default: block.skip();
                }
            }
        }

        String word(long index) throws IOException {
            if (index < 0 || index >= words.size()) throw new IOException("Unknown word");
            Proto word = words.get((int) index);
            return new String(word.data, word.at, word.end - word.at, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    private Points points(Proto data) throws IOException {
        Block block = new Block(data);
        Points found = new Points();
        for (Proto group : block.groups) {
            while (group.next()) {
                if (group.field != 2) {
                    found.last |= group.field == 3 || group.field == 4;
                    group.skip();
                    continue;
                }
                Proto dense = group.inside();
                Proto ids = null;
                Proto lats = null;
                Proto lons = null;
                Proto tags = null;
                while (dense.next()) {
                    switch (dense.field) {
                        case 1: ids = dense.inside(); break;
                        case 8: lats = dense.inside(); break;
                        case 9: lons = dense.inside(); break;
                        case 10: tags = dense.inside(); break;
                        default: dense.skip();
                    }
                }
                if (ids == null || lats == null || lons == null) continue;
                int before = found.count;
                List<Integer> places = new ArrayList<>();
                long id = 0;
                long lat = 0;
                long lon = 0;
                for (int i = 0; ids.hasMore(); i++) {
                    id += ids.signed();
                    lat += lats.signed();
                    lon += lons.signed();
                    double north = (block.latOffset + block.granularity * lat) * 1e-9;
                    double east = (block.lonOffset + block.granularity * lon) * 1e-9;
                    if (!scenery.isAround(north, east)) continue;
                    found.add(id, north, east);
                    places.add(i);
                }
                if (tags != null && !places.isEmpty()) crossings(block, tags, places, found, before);
            }
        }
        return found;
    }

    /** The tags of all points are one list: each one's keys and values, then 0. */
    private void crossings(Block block, Proto tags, List<Integer> places, Points found, int before) throws IOException {
        int at = 0;
        for (int i = 0; i < places.size(); i++) {
            for (; at < places.get(i); at++) while (tags.hasMore() && tags.varint() != 0) tags.varint();
            boolean crossing = false;
            boolean painted = true;
            for (long key; tags.hasMore() && (key = tags.varint()) != 0; ) {
                long value = tags.varint();
                String name = block.word(key);
                if (name.equals("highway")) crossing = block.word(value).equals("crossing");
                else if (name.equals("crossing")) painted &= !block.word(value).equals("unmarked") && !block.word(value).equals("no");
                else if (name.equals("crossing:markings")) painted &= !block.word(value).equals("no");
            }
            at++;
            if (crossing && painted) scenery.addCrossing(found.lats[before + i], found.lons[before + i]);
        }
    }

    /** False once there are none in a block. */
    private boolean ways(Proto data) throws IOException {
        Block block = new Block(data);
        boolean any = false;
        for (Proto group : block.groups) {
            while (group.next()) {
                if (group.field != 3) {
                    group.skip();
                    continue;
                }
                any = true;
                Proto way = group.inside();
                Proto keys = null;
                Proto values = null;
                Proto refs = null;
                while (way.next()) {
                    switch (way.field) {
                        case 2: keys = way.inside(); break;
                        case 3: values = way.inside(); break;
                        case 8: refs = way.inside(); break;
                        default: way.skip();
                    }
                }
                if (keys != null && values != null && refs != null && isNear(refs)) way(block, keys, values, refs);
            }
        }
        return any;
    }

    private boolean isNear(Proto refs) throws IOException {
        int start = refs.at;
        long id = 0;
        boolean near = false;
        while (!near && refs.hasMore()) near = point(id += refs.signed()) >= 0;
        refs.at = start;
        return near;
    }

    private int point(long id) {
        return maybe.get((int) id & FILTER) ? Arrays.binarySearch(near.ids, 0, near.count, id) : -1;
    }

    private void way(Block block, Proto keys, Proto values, Proto refs) throws IOException {
        boolean building = false;
        boolean water = false;
        boolean hidden = false;
        double street = 0;
        double lanes = 0;
        double height = 0;
        double levels = 0;
        while (keys.hasMore() && values.hasMore()) {
            String key = block.word(keys.varint());
            String value = block.word(values.varint());
            switch (key) {
                case "building": building = !value.equals("no"); break;
                case "natural": water |= value.equals("water"); break;
                case "waterway": water |= value.equals("riverbank"); break;
                case "highway": street = Scenery.halfWidth(value); break;
                case "lanes": lanes = number(value); break;
                case "height": height = number(value); break;
                case "building:levels": levels = number(value); break;
                // shortcut: everything lies on the ground, so what goes over or under is left out
                case "bridge":
                case "tunnel": hidden |= !value.equals("no"); break;
                case "location": hidden |= value.equals("underground"); break;
                default:
            }
        }
        if (hidden || !building && !water && street == 0) return;
        int count = 0;
        double[] lat = new double[64];
        double[] lon = new double[64];
        long id = 0;
        long first = 0;
        boolean complete = true;
        while (refs.hasMore()) {
            id += refs.signed();
            if (count == 0) first = id;
            if (count == lat.length) {
                lat = Arrays.copyOf(lat, count * 2);
                lon = Arrays.copyOf(lon, count * 2);
            }
            int point = point(id);
            complete &= point >= 0;
            lat[count] = point < 0 ? Double.NaN : near.lats[point];
            lon[count++] = point < 0 ? Double.NaN : near.lons[point];
        }
        if (street > 0) {
            scenery.addStreet(Arrays.copyOf(lat, count), Arrays.copyOf(lon, count), lanes > 0 && lanes < 12 ? lanes * 1.6 : street);
            return;
        }
        if (count < 4 || id != first) return;
        count--;
        if (water && !complete) { // a lake that goes on far from here: the shore that is near
            int known = 0;
            for (int i = 0; i < count; i++) {
                if (Double.isNaN(lat[i])) continue;
                lat[known] = lat[i];
                lon[known++] = lon[i];
            }
            count = known;
            complete = true;
        }
        if (!complete) return;
        if (building) scenery.addBuilding(Arrays.copyOf(lat, count), Arrays.copyOf(lon, count), height > 0 ? height : levels * 3.2);
        else scenery.addWater(Arrays.copyOf(lat, count), Arrays.copyOf(lon, count));
    }

    /** "12", "12.5 m"; 0 for anything else. */
    static double number(String text) {
        int end = 0;
        while (end < text.length() && (Character.isDigit(text.charAt(end)) || text.charAt(end) == '.')) end++;
        try {
            return end == 0 || text.indexOf('\'') >= 0 ? 0 : Double.parseDouble(text.substring(0, end));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
