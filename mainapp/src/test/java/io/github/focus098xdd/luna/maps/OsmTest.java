package io.github.focus098xdd.luna.maps;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.zip.DeflaterOutputStream;

/** A street from south to north with a house, a footbridge, a side street and a crossing, as a file and as a tile. */
public class OsmTest {
    private static final double LAT = 13.7466;
    private static final double LON = 100.5347;

    /** Writes Protocol Buffers. */
    private static final class Message {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Message raw(long value) {
            for (; (value & ~0x7FL) != 0; value >>>= 7) out.write((int) value | 0x80);
            out.write((int) value);
            return this;
        }

        Message signed(long... values) {
            for (long value : values) raw(value << 1 ^ value >> 63);
            return this;
        }

        Message raws(long... values) {
            for (long value : values) raw(value);
            return this;
        }

        Message number(int field, long value) {
            return raw(field << 3).raw(value);
        }

        Message bytes(int field, byte[] value) {
            raw(field << 3 | 2).raw(value.length);
            out.write(value, 0, value.length);
            return this;
        }

        Message text(int field, String value) {
            return bytes(field, value.getBytes());
        }

        Message message(int field, Message value) {
            return bytes(field, value.out.toByteArray());
        }
    }

    private static Scenery scenery() {
        return new Scenery(new double[][] { { LAT, LON }, { LAT + 0.004, LON } }, 445);
    }

    // ---- The file ----

    private static Message way(long id, long[] keys, long[] values, long... refs) {
        long before = 0;
        Message deltas = new Message();
        for (long ref : refs) {
            deltas.signed(ref - before);
            before = ref;
        }
        return new Message().number(1, id).message(2, new Message().raws(keys)).message(3, new Message().raws(values)).message(8, deltas);
    }

    private static Message words(String... words) {
        Message table = new Message();
        for (String word : words) table.text(1, word);
        return table;
    }

    private static void blob(DataOutputStream to, String type, Message block) throws IOException {
        ByteArrayOutputStream packed = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflater = new DeflaterOutputStream(packed)) {
            deflater.write(block.out.toByteArray());
        }
        Message blob = new Message().number(2, block.out.size()).bytes(3, packed.toByteArray());
        Message header = new Message().text(1, type).number(3, blob.out.size());
        to.writeInt(header.out.size());
        to.write(header.out.toByteArray());
        to.write(blob.out.toByteArray());
    }

    private static File file() throws IOException {
        // Metres north and east of the start: a house (1-4), a side street (5, 6), a crossing (7), far away (8), a footbridge (9-12).
        double[][] places = { { 100, 20 }, { 100, 30 }, { 110, 30 }, { 110, 20 }, { 200, 0 }, { 200, 60 }, { 50, 0 }, { 90_000, 0 },
                { 150, -10 }, { 150, 10 }, { 152, 10 }, { 152, -10 } };
        Message ids = new Message();
        Message lats = new Message();
        Message lons = new Message();
        Message tags = new Message();
        long lat = 0;
        long lon = 0;
        for (int i = 0; i < places.length; i++) {
            long north = Math.round((LAT + places[i][0] / 111_195) * 1e7);
            long east = Math.round((LON + places[i][1] / 108_000) * 1e7);
            ids.signed(1);
            lats.signed(north - lat);
            lons.signed(east - lon);
            lat = north;
            lon = east;
            if (i == 6) tags.raws(1, 2); // highway=crossing
            tags.raw(0);
        }
        Message dense = new Message().message(1, ids).message(8, lats).message(9, lons).message(10, tags);
        Message ways = new Message()
                .message(3, way(1, new long[] { 1, 2 }, new long[] { 3, 4 }, 1, 2, 3, 4, 1))
                .message(3, way(2, new long[] { 5 }, new long[] { 6 }, 5, 6, 8))
                .message(3, way(3, new long[] { 1 }, new long[] { 3 }, 9, 10, 11, 12, 9));
        File file = File.createTempFile("map", ".osm.pbf");
        file.deleteOnExit();
        try (DataOutputStream out = new DataOutputStream(Files.newOutputStream(file.toPath()))) {
            blob(out, "OSMHeader", new Message().text(4, "DenseNodes"));
            blob(out, "OSMData", new Message().message(1, words("", "highway", "crossing")).message(2, new Message().message(2, dense)));
            blob(out, "OSMData", new Message().message(1, words("", "building", "building:levels", "yes", "5", "highway", "residential")).message(2, ways));
        }
        return file;
    }

    @Test public void theFileGivesWhatIsBesideTheRoute() throws IOException {
        Scenery scenery = scenery();
        OsmFile.read(file(), scenery);
        assertEquals(1, scenery.buildings.size()); // not the footbridge over the road
        assertEquals(16, scenery.buildings.get(0).size, 0.01);
        assertEquals(LAT + 105 / 111_195.0, scenery.buildings.get(0).middleLat, 1e-6);
        assertEquals(1, scenery.streets.size());
        assertEquals(2, scenery.streets.get(0).lat.length); // without the point far away, which isn't known
        assertEquals(1, scenery.crossings.size());
    }

    @Test public void aBrokenFileIsAnError() throws IOException {
        byte[] whole = Files.readAllBytes(file().toPath());
        File cut = File.createTempFile("cut", ".osm.pbf");
        cut.deleteOnExit();
        Files.write(cut.toPath(), java.util.Arrays.copyOf(whole, whole.length - 20));
        assertThrows(IOException.class, () -> OsmFile.read(cut, scenery()));
        Files.write(cut.toPath(), "<html>Not found</html>".getBytes());
        assertThrows(IOException.class, () -> OsmFile.read(cut, scenery()));
    }

    @Test public void heightsAreMetres() {
        assertEquals(12.5, OsmFile.number("12.5 m"), 0);
        assertEquals(0, OsmFile.number("40'"), 0);
        assertEquals(0, OsmFile.number("high"), 0);
        assertEquals(0, OsmFile.number("1.2.3"), 0);
    }

    // ---- The tile ----

    /** A spot in the tile's own units. */
    private static int[] inTile(double north, double east) {
        double n = (1 << OsmTile.ZOOM);
        double lat = Math.toRadians(LAT + north / 111_195);
        double x = (LON + east / 108_000 + 180) / 360 * n - OsmTile.x(LON);
        double y = (1 - Math.log(Math.tan(lat) + 1 / Math.cos(lat)) / Math.PI) / 2 * n - OsmTile.y(LAT);
        return new int[] { (int) Math.round(x * 4096), (int) Math.round(y * 4096) };
    }

    private static Message geometry(boolean closed, double[]... places) {
        Message out = new Message();
        int[] before = { 0, 0 };
        for (int i = 0; i < places.length; i++) {
            int[] at = inTile(places[i][0], places[i][1]);
            if (i == 0) out.raw(1 << 3 | 1);
            if (i == 1) out.raw((long) (places.length - 1) << 3 | 2);
            out.signed(at[0] - before[0], at[1] - before[1]);
            before = at;
        }
        return closed ? out.raw(1 << 3 | 7) : out;
    }

    @Test public void theTileGivesTheSame() throws IOException {
        Message buildings = new Message().text(1, "buildings").message(2, new Message()
                .message(4, geometry(true, new double[][] { { 100, 20 }, { 100, 30 }, { 110, 30 }, { 110, 20 } }))).number(5, 4096);
        Message side = geometry(false, new double[] { 200, 0 }, new double[] { 200, 60 });
        Message streets = new Message().text(1, "streets").text(3, "kind").text(3, "bridge")
                .message(4, new Message().text(1, "residential")).message(4, new Message().number(7, 1)).message(4, new Message().text(1, "footway"))
                .message(2, new Message().message(2, new Message().raws(0, 0)).message(4, side))
                .message(2, new Message().message(2, new Message().raws(0, 0, 1, 1)).message(4, side))
                .message(2, new Message().message(2, new Message().raws(0, 2)).message(4, side));
        byte[] tile = new Message().message(3, buildings).message(3, streets).out.toByteArray();
        Scenery scenery = scenery();
        OsmTile.read(tile, OsmTile.x(LON), OsmTile.y(LAT), scenery);
        assertEquals(1, scenery.buildings.size());
        assertEquals(LAT + 105 / 111_195.0, scenery.buildings.get(0).middleLat, 1e-5);
        assertEquals(1, scenery.streets.size()); // neither the bridge nor the footway
        assertThrows(IOException.class, () -> OsmTile.read(java.util.Arrays.copyOf(tile, tile.length - 3), 0, 0, scenery()));
    }

    // ---- The region ----

    @Test public void theSmallestRegionAroundASpotIsTaken() throws Exception {
        String box = "{\"geometry\":{\"type\":\"MultiPolygon\",\"coordinates\":[[[[%1$d,%1$d],[%2$d,%1$d],[%2$d,%2$d],[%1$d,%2$d],[%1$d,%1$d]]]]},"
                + "\"properties\":{\"id\":\"%3$s\",\"name\":\"%3$s\",\"urls\":{\"pbf\":\"https://%4$s/%3$s-latest.osm.pbf\"}}}";
        String home = "download.geofabrik.de";
        String index = "{\"features\":[" + String.format(box, 0, 50, "asia", home) + "," + String.format(box, 10, 20, "us/thailand", home)
                + "," + String.format(box, 12, 16, "elsewhere", "example.com") + "]}";
        assertEquals("us-thailand", OsmData.region(index, 14, 15).id);
        assertEquals("asia", OsmData.region(index, 40, 15).id);
        assertNull(OsmData.region(index, 60, 15));
    }
}
