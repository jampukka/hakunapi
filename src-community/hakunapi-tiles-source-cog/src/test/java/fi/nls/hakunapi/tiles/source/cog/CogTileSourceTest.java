package fi.nls.hakunapi.tiles.source.cog;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Random;
import java.util.TreeMap;

import org.junit.Test;

import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.DefaultTileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.MapTileLayer;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.range.RangeReader;

public class CogTileSourceTest {

    private static final TileMatrixSet WEB = DefaultTileMatrixSetRegistry.webMercatorQuad();
    private static final double ORIGIN = 20037508.342789244;
    private static final double CELL = 156543.03392804097;

    /** A file in memory that counts its reads. */
    private static final class Memory implements RangeReader {
        final byte[] file;
        int reads;

        Memory(byte[] file) {
            this.file = file;
        }

        @Override
        public byte[] readRange(long offset, int length) throws IOException {
            reads++;
            if (offset < 0 || offset + length > file.length) {
                throw new IOException("past the end");
            }
            return Arrays.copyOfRange(file, (int) offset, (int) offset + length);
        }
    }

    /** Writes a TIFF of the given images; a value is a short, a long (int[] of one or more), doubles or bytes. */
    private static byte[] tiff(boolean big, ByteOrder order, List<Map<Integer, Object>> images, byte[]... blocks) {
        ByteBuffer b = ByteBuffer.allocate(20000).order(order);
        b.put(order == ByteOrder.LITTLE_ENDIAN ? new byte[] { 'I', 'I' } : new byte[] { 'M', 'M' });
        b.putShort((short) (big ? 43 : 42));
        if (big) {
            b.putShort((short) 8).putShort((short) 0);
        }
        int link = b.position();
        b.position(16);
        // the blocks are at 16, 116, 216 ...
        for (int i = 0; i < blocks.length; i++) {
            b.position(16 + 100 * i).put(blocks[i]);
        }
        b.position(2000);
        for (Map<Integer, Object> image : images) {
            Map<Integer, Integer> at = new TreeMap<>();
            image.forEach((id, v) -> {
                at.put(id, b.position());
                write(b, v);
            });
            int start = b.position();
            if (big) {
                b.putLong(link, start).putLong(image.size());
            } else {
                b.putInt(link, start).putShort((short) image.size());
            }
            image.forEach((id, v) -> {
                int type = v instanceof short[] ? 3 : v instanceof int[] ? 4 : v instanceof double[] ? 12 : 7;
                int count = java.lang.reflect.Array.getLength(v);
                int bytes = count * (type == 3 ? 2 : type == 4 ? 4 : type == 12 ? 8 : 1);
                b.putShort((short) (int) id).putShort((short) type);
                if (big) {
                    b.putLong(count);
                } else {
                    b.putInt(count);
                }
                int end = b.position() + (big ? 8 : 4);
                if (bytes <= end - b.position()) {
                    write(b, v);
                } else if (big) {
                    b.putLong(at.get(id));
                } else {
                    b.putInt(at.get(id));
                }
                b.position(end);
            });
            link = b.position();
            b.position(link + 8);
        }
        return Arrays.copyOf(b.array(), b.position());
    }

    private static void write(ByteBuffer b, Object v) {
        switch (v) {
        case short[] s -> {
            for (short x : s) {
                b.putShort(x);
            }
        }
        case int[] s -> {
            for (int x : s) {
                b.putInt(x);
            }
        }
        case double[] s -> {
            for (double x : s) {
                b.putDouble(x);
            }
        }
        default -> b.put((byte[]) v);
        }
    }

    /** An image of 2 x 1 tiles whose corner is that of the tile 5/9/12 (matrix, row, column) of WebMercatorQuad. */
    private static Map<Integer, Object> image(int compression, int[] at, int[] size) {
        double cell = CELL / 32;
        Map<Integer, Object> m = new TreeMap<>();
        m.put(256, new int[] { 512 });
        m.put(257, new int[] { 256 });
        m.put(258, new short[] { 8 });
        m.put(259, new short[] { (short) compression });
        m.put(262, new short[] { 1 });
        m.put(322, new int[] { 256 });
        m.put(323, new int[] { 256 });
        m.put(324, at);
        m.put(325, size);
        m.put(33550, new double[] { cell, cell, 0 });
        m.put(33922, new double[] { 0, 0, 0, -ORIGIN + 12 * 256 * cell, ORIGIN - 9 * 256 * cell, 0 });
        m.put(34735, new short[] { 1, 1, 0, 2, 1025, 0, 1, 1, 3072, 0, 1, 3857 });
        return m;
    }

    private static final byte[] A = { 1, 2, 3, 4, 5, 6 };

    private static CogTileLayer layer(byte[] file) throws Exception {
        return new CogTileLayer("a", "A", "", new CogTileSource(), List.of(WEB), null, CogArchive.open(new Memory(file)));
    }

    private static Tile tile(CogTileLayer l, String z, long row, long col) throws Exception {
        return l.getSource().getTile(l, WEB.getId(), z, row, col, null, Map.of()).orElse(null);
    }

    @Test
    public void aTileIsTheBlockOfTheFile() throws Exception {
        for (boolean big : new boolean[] { false, true }) {
            for (ByteOrder order : new ByteOrder[] { ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN }) {
                CogTileLayer l = layer(tiff(big, order, List.of(image(50001, new int[] { 116, 0 }, new int[] { 6, 0 })), new byte[0], A));
                assertEquals(List.of("5"), List.copyOf(l.getPlaces(WEB.getId()).keySet()));
                assertEquals("image/webp", tile(l, "5", 9, 12).getMediaType());
                assertArrayEquals(A, tile(l, "5", 9, 12).getBytes());
                assertNull(tile(l, "5", 9, 13)); // the file has nothing there
                assertNull(tile(l, "5", 9, 14));
                assertNull(tile(l, "5", 8, 12));
                assertNull(tile(l, "4", 9, 12));
                assertNull(l.getSource().getTile(l, "Other", "5", 9, 12, null, Map.of()).orElse(null));
            }
        }
    }

    @Test
    public void aTileIsOneRead() throws Exception {
        byte[] file = tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(image(50001, new int[] { 16, 116 }, new int[] { 6, 6 })), A, A);
        Memory memory = new Memory(file);
        CogArchive archive = CogArchive.open(memory, file);
        assertEquals(0, memory.reads); // all of it was in what had been read
        archive.getTile(archive.getLevels().get(0), 1, 0);
        assertEquals(1, memory.reads);
        // and the places are read once when they were not
        archive = CogArchive.open(memory);
        archive.getTile(archive.getLevels().get(0), 0, 0);
        memory.reads = 0;
        archive.getTile(archive.getLevels().get(0), 1, 0);
        assertEquals(1, memory.reads);
    }

    @Test
    public void smallerSizesAreTheOtherMatrices() throws Exception {
        Map<Integer, Object> small = image(50001, new int[] { 116 }, new int[] { 6 });
        small.put(254, new int[] { 1 });
        small.put(256, new int[] { 256 });
        small.put(257, new int[] { 128 });
        CogTileLayer l = layer(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(image(50001, new int[] { 16, 0 }, new int[] { 6, 0 }), small), A, A));
        // row 9 of level 5 is in the middle of a tile of level 4: that size is not on the grid
        assertEquals(List.of("5"), List.copyOf(l.getPlaces(WEB.getId()).keySet()));

        Map<Integer, Object> large = image(50001, new int[] { 16, 0 }, new int[] { 6, 0 });
        double cell = CELL / 32;
        for (Map<Integer, Object> m : List.of(large, small)) {
            m.put(33922, new double[] { 0, 0, 0, -ORIGIN + 12 * 256 * cell, ORIGIN - 8 * 256 * cell, 0 });
        }
        l = layer(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(large, small), A, A));
        assertEquals(List.of("4", "5"), List.copyOf(l.getPlaces(WEB.getId()).keySet()));
        assertArrayEquals(A, tile(l, "4", 4, 6).getBytes());
    }

    @Test
    public void aSizePackedInAnotherWayIsLeftOut() throws Exception {
        for (int tag : new int[] { 259, 262, 317 }) { // compression, photometric, predictor
            Map<Integer, Object> small = image(8, new int[] { 116 }, new int[] { 6 });
            small.put(254, new int[] { 1 });
            small.put(256, new int[] { 256 });
            small.put(257, new int[] { 128 });
            Map<Integer, Object> large = image(8, new int[] { 16, 0 }, new int[] { 6, 0 });
            assertEquals(2, CogArchive.open(new Memory(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(large, small), A, A))).getLevels().size());
            small.put(tag, new short[] { 7 });
            assertEquals(1, CogArchive.open(new Memory(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(large, small), A, A))).getLevels().size());
        }
    }

    @Test
    public void aFileOffTheGridIsRefused() throws Exception {
        Map<Integer, Object> off = image(50001, new int[] { 16, 0 }, new int[] { 6, 0 });
        ((double[]) off.get(33922))[3] += CELL / 32;
        assertThrows(IOException.class, () -> layer(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(off), A)));
        Map<Integer, Object> elsewhere = image(50001, new int[] { 16, 0 }, new int[] { 6, 0 });
        ((short[]) elsewhere.get(34735))[11] = 3067;
        assertThrows(IOException.class, () -> layer(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(elsewhere), A)));
        // the place told of the middle of the first pixel
        Map<Integer, Object> middle = image(50001, new int[] { 16, 0 }, new int[] { 6, 0 });
        ((short[]) middle.get(34735))[7] = 2;
        ((double[]) middle.get(33922))[3] += CELL / 64;
        ((double[]) middle.get(33922))[4] -= CELL / 64;
        assertArrayEquals(A, tile(layer(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(middle), A)), "5", 9, 12).getBytes());
    }

    @Test
    public void aJpegTileHasTheSharedTables() throws Exception {
        byte[] tables = { (byte) 0xFF, (byte) 0xD8, 7, 7, (byte) 0xFF, (byte) 0xD9 };
        byte[] block = { (byte) 0xFF, (byte) 0xD8, 1, 2, 3, (byte) 0xFF, (byte) 0xD9 };
        Map<Integer, Object> m = image(7, new int[] { 16, 0 }, new int[] { 7, 0 });
        m.put(262, new short[] { 6 });
        m.put(347, tables);
        Tile t = tile(layer(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(m), block)), "5", 9, 12);
        assertEquals("image/jpeg", t.getMediaType());
        assertArrayEquals(new byte[] { (byte) 0xFF, (byte) 0xD8, 7, 7, 1, 2, 3, (byte) 0xFF, (byte) 0xD9 }, t.getBytes());
        // colours that are not YCbCr are told to be so
        byte[] rgb = CogArchive.jpeg(block, tables, true);
        assertEquals("Adobe", new String(rgb, 6, 5));
        assertEquals(0, rgb[17]);
        assertArrayEquals(block, CogArchive.jpeg(block, null, false));
        assertThrows(IOException.class, () -> CogArchive.jpeg(A, tables, false));
    }

    @Test
    public void aTileOfValuesIsAFileOfItsOwn() throws Exception {
        for (ByteOrder order : new ByteOrder[] { ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN }) {
            Map<Integer, Object> m = image(8, new int[] { 0, 16 }, new int[] { 0, 6 });
            m.put(258, new short[] { 32, 32, 32 });
            m.put(277, new short[] { 3 });
            m.put(42113, "-9999\0".getBytes());
            CogTileLayer l = layer(tiff(true, order, List.of(m), A));
            Tile t = tile(l, "5", 9, 13);
            assertEquals("image/tiff; application=geotiff", t.getMediaType());
            CogArchive one = CogArchive.open(new Memory(t.getBytes()));
            assertEquals(1, one.getLevels().size());
            assertEquals(256, one.getLevels().get(0).getWidth());
            assertEquals(-ORIGIN + 13 * 256 * CELL / 32, one.getOriginX(), 1e-6);
            assertEquals(ORIGIN - 9 * 256 * CELL / 32, one.getOriginY(), 1e-6);
            assertEquals(3857, one.getSrid());
            assertEquals("-9999", one.getNoData());
            // its block is the one of the file
            assertArrayEquals(A, Arrays.copyOfRange(t.getBytes(), t.getBytes().length - 6, t.getBytes().length));
            assertNull(tile(l, "5", 9, 12));
            CogArchive.Level level = l.getArchive().getLevels().get(0);
            CogArchive empty = CogArchive.open(new Memory(l.getArchive().getEmptyTile(level, 0, 0)));
            assertNull(empty.getTile(empty.getLevels().get(0), 0, 0));
        }
    }

    @Test
    public void aTileHasWhatIsNeededToReadIt() throws Exception {
        Map<Integer, Object> m = image(7, new int[] { 16, 0 }, new int[] { 6, 0 });
        m.put(262, new short[] { 2 });
        m.put(277, new short[] { 4 });
        m.put(320, new short[] { 10, 11, 12 }); // colours of a palette
        m.put(347, new byte[] { 20, 21, 22, 23, 24 }); // tables of JPEG
        m.put(50674, new int[] { 4, 2 }); // what LERC is packed with
        CogTileLayer l = layer(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(m), A));
        Tile t = tile(l, "5", 9, 12);
        assertEquals("image/tiff; application=geotiff", t.getMediaType()); // four bands are no picture
        ByteBuffer b = ByteBuffer.wrap(t.getBytes()).order(ByteOrder.LITTLE_ENDIAN);
        Map<Integer, Integer> at = new TreeMap<>();
        int ifd = b.getInt(4);
        for (int i = 0; i < b.getShort(ifd); i++) {
            at.put(b.getShort(ifd + 2 + 12 * i) & 0xFFFF, b.getInt(ifd + 10 + 12 * i));
        }
        assertEquals(11, b.getShort(at.get(320) + 2));
        assertEquals(24, b.get(at.get(347) + 4));
        assertEquals(2, b.getInt(at.get(50674) + 4));
    }

    /** Made with GDAL 3.12 (COG, LERC_DEFLATE). GDAL read from the expected tiles the same pixels as from the file. */
    @Test
    public void aLercTileIsAsGdalHasReadIt() throws Exception {
        CogTileLayer l = layer(resource("lerc.tif"));
        assertEquals(List.of("13", "14"), List.copyOf(l.getPlaces(WEB.getId()).keySet()));
        assertArrayEquals(resource("lerc_14_4724_9297.tif"), tile(l, "14", 4724, 9297).getBytes());
        assertArrayEquals(resource("lerc_13_2362_4648.tif"), tile(l, "13", 2362, 4648).getBytes());
    }

    private static byte[] resource(String name) throws IOException {
        try (InputStream in = CogTileSourceTest.class.getClassLoader().getResourceAsStream(name)) {
            return in.readAllBytes();
        }
    }

    @Test
    public void aHostileFileIsRefusedBeforeMemoryIsTaken() throws Exception {
        List<Map<Integer, Object>> bad = new ArrayList<>();
        for (Object[] v : new Object[][] {
                { 256, new int[] { -1 } }, { 257, new int[] { 0 } }, // sizes that are no sizes
                { 256, new int[] { 1 << 30 } }, // more tiles than there are places
                { 322, new int[] { 1 << 20 } }, { 322, new int[] { 0 } }, // the tiles' own
                { 33550, new double[] { Double.NaN, 1, 0 } }, { 33550, new double[] { -1, 1, 0 } }, { 33550, new int[] { 1 } },
                { 33922, new double[] { 0 } }, { 34264, new double[] { 1, 1, 0, 0, 1, -1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1 } } }) {
            Map<Integer, Object> m = image(50001, new int[] { 16, 0 }, new int[] { 6, 0 });
            m.put((Integer) v[0], v[1]);
            bad.add(m);
        }
        Map<Integer, Object> strips = image(50001, new int[] { 16, 0 }, new int[] { 6, 0 });
        strips.remove(324);
        bad.add(strips);
        for (Map<Integer, Object> m : bad) {
            assertThrows(IOException.class, () -> CogArchive.open(new Memory(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(m), A))));
        }
        byte[] ok = tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(image(50001, new int[] { 16, 0 }, new int[] { 6, 0 })), A);
        ByteBuffer b = ByteBuffer.wrap(ok.clone()).order(ByteOrder.LITTLE_ENDIAN);
        int ifd = b.getInt(4);
        // the images are a ring
        b.putInt(ok.length - 8, ifd);
        assertThrows(IOException.class, () -> CogArchive.open(new Memory(b.array())));
        // four billion values in the first tag
        ByteBuffer c = ByteBuffer.wrap(ok.clone()).order(ByteOrder.LITTLE_ENDIAN);
        c.putInt(ifd + 2 + 4, -1);
        assertThrows(IOException.class, () -> CogArchive.open(new Memory(c.array())));
        for (int n = 0; n < ok.length; n += 7) {
            byte[] cut = Arrays.copyOf(ok, n);
            assertThrows(IOException.class, () -> CogArchive.open(new Memory(cut)));
        }
        assertThrows(IOException.class, () -> CogArchive.open(new Memory("not a picture at all".getBytes())));
    }

    @Test
    public void aTileThatIsTooLargeOrPastTheEndIsNotRead() throws Exception {
        CogTileLayer l = layer(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(image(50001, new int[] { 16, 1 << 30 }, new int[] { -1, 6 })), A));
        assertThrows(IOException.class, () -> tile(l, "5", 9, 12));
        assertThrows(IOException.class, () -> tile(l, "5", 9, 13));
    }

    @Test
    public void aLayerIsReadFromTheConfiguration() throws Exception {
        Path file = Files.createTempFile("cog", ".tif");
        try (CogTileSource source = new CogTileSource()) {
            Files.write(file, tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(image(50001, new int[] { 16, 0 }, new int[] { 6, 0 })), A));
            Properties p = new Properties();
            p.setProperty("tiles.layers", "a");
            p.setProperty("tiles.layers.a.tileMatrixSets", "WebMercatorQuad");
            assertThrows(IllegalArgumentException.class, () -> source.parse(new HakunaConfigParser(p), null, new DefaultTileMatrixSetRegistry(), "a"));
            p.setProperty("tiles.layers.a.cog.path", file.toString());
            MapTileLayer l = source.parse(new HakunaConfigParser(p), null, new DefaultTileMatrixSetRegistry(), "a");
            assertEquals(List.of("image/webp"), l.getMediaTypes());
            assertArrayEquals(A, source.getTile(l, "WebMercatorQuad", "5", 9, 12, null, Map.of()).get().getBytes());
        } finally {
            Files.delete(file);
        }
    }

    @Test
    public void aMaskIsNoSmallerSize() throws Exception {
        Map<Integer, Object> mask = image(8, new int[] { 116, 0 }, new int[] { 6, 0 });
        mask.put(254, new int[] { 5 });
        CogArchive a = CogArchive.open(new Memory(tiff(false, ByteOrder.LITTLE_ENDIAN, List.of(image(50001, new int[] { 16, 0 }, new int[] { 6, 0 }), mask), A, A)));
        assertEquals(1, a.getLevels().size());
        assertFalse(a.getTile(a.getLevels().get(0), 0, 0) == null);
        assertTrue(a.getEmptyTile(a.getLevels().get(0), 0, 0) == null);
    }

    @Test
    public void anyChangedByteGivesATileOrAnIOException() throws Exception {
        Random random = new Random(1);
        for (boolean big : new boolean[] { false, true }) {
            Map<Integer, Object> m = image(8, new int[] { 16, 116 }, new int[] { 6, 6 });
            m.put(258, new short[] { 32, 32, 32 });
            m.put(277, new short[] { 3 });
            byte[] ok = tiff(big, ByteOrder.LITTLE_ENDIAN, List.of(m), A, A);
            for (int i = 0; i < 20000; i++) {
                byte[] file = ok.clone();
                for (int k = 0; k <= i % 3; k++) {
                    file[random.nextInt(8) == 0 ? random.nextInt(16) : 2000 + random.nextInt(file.length - 2000)] = (byte) random.nextInt(256);
                }
                try {
                    CogArchive a = CogArchive.open(new Memory(file));
                    for (CogArchive.Level l : a.getLevels()) {
                        a.getTile(l, 0, 0);
                    }
                } catch (IOException e) {
                    // refused
                }
            }
        }
    }
}
