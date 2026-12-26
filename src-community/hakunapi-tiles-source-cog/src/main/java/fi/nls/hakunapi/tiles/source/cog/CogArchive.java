package fi.nls.hakunapi.tiles.source.cog;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.ref.SoftReference;
import java.nio.BufferUnderflowException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import fi.nls.hakunapi.tiles.range.RangeReader;

/**
 * A tiled TIFF or BigTIFF read by byte ranges: its header, then one range for each tile, whose bytes are given as they are stored.
 * The file may be anybody's, so every count and size is limited before memory is taken for it, and offsets are checked by use.
 */
public final class CogArchive implements AutoCloseable {

    public static final String WEBP = "image/webp";
    public static final String JPEG = "image/jpeg";
    public static final String GEOTIFF = "image/tiff; application=geotiff";

    private static final int MAX_LEVELS = 32;
    private static final int MAX_TAGS = 256;
    private static final int MAX_TAG_BYTES = 1 << 16;
    private static final int MAX_SAMPLES = 256;
    private static final int MAX_TILE_SIDE = 4096;
    private static final long MAX_TILES = 1 << 20;
    private static final int MAX_TILE_BYTES = 1 << 23;
    /** Of a picture: one of 512 x 512 pixels that is not packed at all is a megabyte. */
    private static final int MAX_PICTURE_BYTES = 1 << 21;

    private static final int SUBFILE = 254, WIDTH = 256, HEIGHT = 257, BITS = 258, COMPRESSION = 259, PHOTOMETRIC = 262,
            SAMPLES = 277, PLANAR = 284, PREDICTOR = 317, COLOR_MAP = 320, TILE_WIDTH = 322, TILE_HEIGHT = 323, TILE_OFFSETS = 324,
            TILE_SIZES = 325, EXTRA_SAMPLES = 338, SAMPLE_FORMAT = 339, JPEG_TABLES = 347, PIXEL_SCALE = 33550,
            TIEPOINT = 33922, TRANSFORMATION = 34264, GEO_KEYS = 34735, GEO_DOUBLES = 34736, GEO_ASCII = 34737,
            NODATA = 42113, LERC_PARAMETERS = 50674;
    private static final Set<Integer> READ = Set.of(SUBFILE, WIDTH, HEIGHT, BITS, COMPRESSION, PHOTOMETRIC, SAMPLES, PLANAR,
            PREDICTOR, COLOR_MAP, TILE_WIDTH, TILE_HEIGHT, TILE_OFFSETS, TILE_SIZES, EXTRA_SAMPLES, SAMPLE_FORMAT, JPEG_TABLES,
            PIXEL_SCALE, TIEPOINT, TRANSFORMATION, GEO_KEYS, GEO_DOUBLES, GEO_ASCII, NODATA, LERC_PARAMETERS);

    /** What tells how the bytes of a tile are to be read, and its value when there is no such tag. */
    private static final Map<Integer, Integer> PACKING = Map.of(COMPRESSION, 1, PREDICTOR, 1, PHOTOMETRIC, 1, PLANAR, 1, SAMPLES, 1);

    private static final int SHORT = 3, LONG = 4, UNDEFINED = 7, DOUBLE = 12;

    /** Bytes of a value, by the type's number. */
    private static final int[] TYPE_BYTES = { 0, 1, 1, 2, 4, 8, 1, 1, 2, 4, 8, 4, 8, 4, 0, 0, 8, 8, 8 };

    /** {@code at}: where the values are in the file. {@code inline}: those few that are in the tag itself, else null. */
    private record Tag(int type, long count, long at, byte[] inline) {
        long bytes() {
            return count * TYPE_BYTES[type];
        }
    }

    /** The file's full size or a smaller copy of it. Tiles are counted from its upper left corner. */
    public static final class Level {
        private final int width;
        private final int height;
        private final int tileWidth;
        private final int tileHeight;
        private final Tag offsets;
        private final Tag sizes;
        private final byte[] jpegTables;
        private Places places;
        private volatile SoftReference<Places> read = new SoftReference<>(null);
        private volatile byte[] header;

        private Level(int width, int height, int tileWidth, int tileHeight, Tag offsets, Tag sizes, byte[] jpegTables) {
            this.width = width;
            this.height = height;
            this.tileWidth = tileWidth;
            this.tileHeight = tileHeight;
            this.offsets = offsets;
            this.sizes = sizes;
            this.jpegTables = jpegTables;
        }

        public int getWidth() {
            return width;
        }

        public int getHeight() {
            return height;
        }

        public int getTileWidth() {
            return tileWidth;
        }

        public int getTileHeight() {
            return tileHeight;
        }

        public int getColumns() {
            return (int) ((width + (long) tileWidth - 1) / tileWidth);
        }

        public int getRows() {
            return (int) ((height + (long) tileHeight - 1) / tileHeight);
        }
    }

    private record Places(long[] at, int[] size) {
    }

    private final RangeReader reader;
    private final ByteOrder order;
    private final List<Level> levels = new ArrayList<>();
    /** Of the full size: those that tell of the pixels and the coordinate system. */
    private final Map<Integer, byte[]> tags = new TreeMap<>();
    private final Map<Integer, Integer> types = new TreeMap<>();
    private final String mediaType;
    private final double originX;
    private final double originY;
    private final double cellX;
    private final double cellY;
    private final int srid;
    /** The beginning of the file, while it is being opened. */
    private byte[] head;

    public static CogArchive open(RangeReader reader) throws Exception {
        return open(reader, new byte[0]);
    }

    /** {@code head}: the beginning of the file, as much of it as the caller has read already. Only what is past it is read. */
    public static CogArchive open(RangeReader reader, byte[] head) throws Exception {
        try {
            return new CogArchive(reader, head);
        } catch (BufferUnderflowException | IndexOutOfBoundsException | ArithmeticException e) {
            throw new IOException("Broken TIFF", e);
        }
    }

    private CogArchive(RangeReader reader, byte[] head) throws Exception {
        this.reader = reader;
        this.head = head;
        byte[] start = read(0, 8);
        this.order = start[0] == 'I' && start[1] == 'I' ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN;
        check(start[0] == start[1] && (start[0] == 'I' || start[0] == 'M'), "not a TIFF");
        int magic = buffer(start).getShort(2);
        check(magic == 42 || magic == 43, "not a TIFF");
        boolean big = magic == 43;
        long next = big ? buffer(read(8, 8)).getLong() : buffer(start).getInt(4) & 0xFFFFFFFFL;
        Set<Long> seen = new HashSet<>();
        while (next != 0) {
            check(next > 0 && seen.add(next) && seen.size() <= MAX_LEVELS, "too many images, or a ring of them");
            long count = big ? buffer(read(next, 8)).getLong() : buffer(read(next, 2)).getShort() & 0xFFFF;
            check(count > 0 && count <= MAX_TAGS, count + " tags");
            int entry = big ? 20 : 12;
            long first = next + (big ? 8 : 2);
            ByteBuffer b = buffer(read(first, (int) count * entry + (big ? 8 : 4)));
            Map<Integer, Tag> ifd = new TreeMap<>();
            for (int i = 0; i < count; i++) {
                int at = i * entry;
                int id = b.getShort(at) & 0xFFFF;
                int type = b.getShort(at + 2) & 0xFFFF;
                if (!READ.contains(id) || type >= TYPE_BYTES.length || TYPE_BYTES[type] == 0) {
                    continue;
                }
                long n = big ? b.getLong(at + 4) : b.getInt(at + 4) & 0xFFFFFFFFL;
                check(n > 0 && n <= MAX_TILES, n + " values in the tag " + id);
                int value = at + (big ? 12 : 8);
                if (n * TYPE_BYTES[type] > (big ? 8 : 4)) {
                    ifd.put(id, new Tag(type, n, big ? b.getLong(value) : b.getInt(value) & 0xFFFFFFFFL, null));
                } else {
                    byte[] inline = Arrays.copyOfRange(b.array(), value, value + (int) n * TYPE_BYTES[type]);
                    ifd.put(id, new Tag(type, n, first + value, inline));
                }
            }
            next = big ? b.getLong((int) count * entry) : b.getInt((int) count * entry) & 0xFFFFFFFFL;
            add(ifd);
        }
        check(!levels.isEmpty(), "no image");

        long photometric = number(PHOTOMETRIC, 1);
        long bits = number(BITS, 1);
        int packing = (int) number(COMPRESSION, 1);
        check(number(PLANAR, 1) == 1 || number(SAMPLES, 1) == 1, "bands in tiles of their own");
        long samples = number(SAMPLES, 1);
        // a JPEG of four bands would be shown as CMYK, whatever they are
        boolean jpeg = packing == 7 && bits == 8 && (samples == 1 || samples == 3)
                && (photometric == 1 || photometric == 2 || photometric == 6);
        this.mediaType = packing == 50001 ? WEBP : jpeg ? JPEG : GEOTIFF;

        double[] t = doubles(TRANSFORMATION), scale = doubles(PIXEL_SCALE), tie = doubles(TIEPOINT);
        long[] keys = numbers(tags.get(GEO_KEYS), SHORT);
        int code = 0;
        int point = 1;
        for (int i = 4; i + 3 < keys.length; i += 4) {
            if (keys[i + 1] == 0) {
                if (keys[i] == 3072 || keys[i] == 2048 && code == 0) {
                    code = (int) keys[i + 3];
                } else if (keys[i] == 1025) {
                    point = (int) keys[i + 3];
                }
            }
        }
        this.srid = code == 32767 ? 0 : code;
        double x, y;
        if (t.length == 16) {
            check(t[1] == 0 && t[4] == 0, "turned");
            cellX = t[0];
            cellY = -t[5];
            x = t[3];
            y = t[7];
        } else {
            check(scale.length >= 2 && tie.length >= 6, "no place on a map");
            cellX = scale[0];
            cellY = scale[1];
            x = tie[3] - tie[0] * cellX;
            y = tie[4] + tie[1] * cellY;
        }
        check(cellX > 0 && cellY > 0 && Double.isFinite(cellX + cellY + x + y), "no place on a map");
        // the place told is of the middle of the first pixel
        this.originX = point == 2 ? x - cellX / 2 : x;
        this.originY = point == 2 ? y + cellY / 2 : y;
        this.head = null;
    }

    private void add(Map<Integer, Tag> ifd) throws Exception {
        long subfile = one(ifd, SUBFILE, 0);
        if (!levels.isEmpty() && (subfile & 5) != 1) {
            return; // a mask, or another picture
        }
        if (!levels.isEmpty() && !packedAsFullSize(ifd)) {
            return; // GDAL's OVERVIEW_COMPRESS: its tiles are not of the media type, or of the header, of the others
        }
        long w = one(ifd, WIDTH, 0), h = one(ifd, HEIGHT, 0), tw = one(ifd, TILE_WIDTH, 0), th = one(ifd, TILE_HEIGHT, 0);
        check(w > 0 && h > 0 && w <= Integer.MAX_VALUE && h <= Integer.MAX_VALUE, w + " x " + h + " pixels");
        check(tw > 0 && th > 0 && tw <= MAX_TILE_SIDE && th <= MAX_TILE_SIDE, "not in tiles, or they are too large");
        Tag offsets = ifd.get(TILE_OFFSETS), sizes = ifd.get(TILE_SIZES);
        long tiles = ((w + tw - 1) / tw) * ((h + th - 1) / th);
        check(offsets != null && sizes != null && offsets.count >= tiles && sizes.count >= tiles && tiles <= MAX_TILES,
                "the places of the tiles");
        if (levels.isEmpty()) {
            check(one(ifd, SAMPLES, 1) <= MAX_SAMPLES, "too many bands");
            for (Map.Entry<Integer, Tag> e : ifd.entrySet()) {
                int id = e.getKey();
                if (id != TILE_OFFSETS && id != TILE_SIZES && id != JPEG_TABLES) {
                    tags.put(id, bytes(e.getValue()));
                    types.put(id, e.getValue().type);
                }
            }
        }
        Tag tables = ifd.get(JPEG_TABLES);
        Level level = new Level((int) w, (int) h, (int) tw, (int) th, offsets, sizes, tables == null ? null : bytes(tables));
        if (held(offsets) && held(sizes)) {
            level.places = places(level);
        }
        levels.add(level);
    }

    private boolean packedAsFullSize(Map<Integer, Tag> ifd) throws Exception {
        for (Map.Entry<Integer, Integer> e : PACKING.entrySet()) {
            if (one(ifd, e.getKey(), e.getValue()) != number(e.getKey(), e.getValue())) {
                return false;
            }
        }
        return true;
    }

    private boolean held(Tag t) {
        return t.inline != null || t.at + t.bytes() <= head.length;
    }

    /** The full size first. */
    public List<Level> getLevels() {
        return List.copyOf(levels);
    }

    /** The upper left corner of the upper left pixel, east or longitude first. */
    public double getOriginX() {
        return originX;
    }

    public double getOriginY() {
        return originY;
    }

    /** The size of a pixel of the level, in the units of the coordinate system. */
    public double getCellX(Level level) {
        return cellX * levels.get(0).width / level.width;
    }

    public double getCellY(Level level) {
        return cellY * levels.get(0).height / level.height;
    }

    /** The EPSG code, 0 when the file does not tell it. */
    public int getSrid() {
        return srid;
    }

    /** {@link #WEBP} or {@link #JPEG} of a file whose tiles are such pictures; else each is given as a {@link #GEOTIFF} of its own. */
    public String getMediaType() {
        return mediaType;
    }

    /** One tile, null when the file has nothing there. */
    public byte[] getTile(Level level, int column, int row) throws Exception {
        if (column < 0 || row < 0 || column >= level.getColumns() || row >= level.getRows()) {
            return null;
        }
        Places p = placesOf(level);
        int i = Math.toIntExact((long) row * level.getColumns() + column);
        if (p.size[i] == 0 || p.at[i] == 0) {
            return null;
        }
        if (p.size[i] < 0 || p.size[i] > (GEOTIFF.equals(mediaType) ? MAX_TILE_BYTES : MAX_PICTURE_BYTES) || p.at[i] < 0) {
            throw new IOException("A tile of " + p.size[i] + " bytes at " + p.at[i]);
        }
        byte[] block = reader.readRange(p.at[i], p.size[i]);
        return switch (mediaType) {
        case WEBP -> block;
        case JPEG -> jpeg(block, level.jpegTables, number(PHOTOMETRIC, 1) == 2);
        default -> geoTiff(level, column, row, block);
        };
    }

    /** What {@link #getTile} would give of a place where there are no values; null when the tiles are pictures. */
    public byte[] getEmptyTile(Level level, int column, int row) {
        return GEOTIFF.equals(mediaType) ? geoTiff(level, column, row, new byte[0]) : null;
    }

    private Places placesOf(Level level) throws Exception {
        if (level.places != null) {
            return level.places;
        }
        Places p = level.read.get();
        if (p == null) {
            synchronized (level) {
                p = level.read.get();
                if (p == null) {
                    p = places(level);
                    level.read = new SoftReference<>(p);
                }
            }
        }
        return p;
    }

    private Places places(Level level) throws Exception {
        int n = level.getColumns() * level.getRows();
        long[] at = numbers(read(level.offsets), level.offsets.type);
        long[] size = numbers(read(level.sizes), level.sizes.type);
        int[] sizes = new int[n];
        for (int i = 0; i < n; i++) {
            sizes[i] = size[i] < 0 || size[i] > MAX_TILE_BYTES ? -1 : (int) size[i];
        }
        return new Places(at.length == n ? at : Arrays.copyOf(at, n), sizes);
    }

    // ---- a tile as a file of its own ----

    /** The tables that all tiles share are put into it, and colours that are not YCbCr are told to be so. */
    static byte[] jpeg(byte[] block, byte[] tables, boolean rgb) throws IOException {
        boolean shared = tables != null && tables.length > 4;
        if (!shared && !rgb) {
            return block;
        }
        if (block.length < 4 || (block[0] & 0xFF) != 0xFF || (block[1] & 0xFF) != 0xD8) {
            throw new IOException("Not a JPEG tile");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(block.length + (shared ? tables.length : 0) + 16);
        out.write(block, 0, 2);
        if (rgb) {
            out.writeBytes(new byte[] { (byte) 0xFF, (byte) 0xEE, 0, 14, 'A', 'd', 'o', 'b', 'e', 0, 100, 0, 0, 0, 0, 0 });
        }
        if (shared) {
            out.write(tables, 2, tables.length - 4); // without its start and end
        }
        out.write(block, 2, block.length - 2);
        return out.toByteArray();
    }

    /** A TIFF of the one tile as it is stored, with its place. */
    private byte[] geoTiff(Level level, int column, int row, byte[] block) {
        byte[] h = level.header;
        if (h == null) {
            level.header = h = tileHeader(level);
        }
        byte[] out = Arrays.copyOf(h, h.length + block.length);
        System.arraycopy(block, 0, out, h.length, block.length);
        ByteBuffer b = buffer(out);
        // the values that differ are right after the 8 bytes of the start: the place, and the size of the tile
        b.putDouble(32, originX + column * (double) level.tileWidth * getCellX(level));
        b.putDouble(40, originY - row * (double) level.tileHeight * getCellY(level));
        b.putInt(sizeAt(b), block.length);
        if (block.length == 0) {
            b.putInt(sizeAt(b) - 12, 0); // no tile
        }
        return out;
    }

    /** Where the value of the tag of the tile's size is. */
    private static int sizeAt(ByteBuffer b) {
        int at = b.getInt(4) + 2;
        while ((b.getShort(at) & 0xFFFF) != TILE_SIZES) {
            at += 12;
        }
        return at + 8;
    }

    private byte[] tileHeader(Level level) {
        Map<Integer, byte[]> own = new TreeMap<>();
        Map<Integer, Integer> kinds = new TreeMap<>(types);
        for (int id : new int[] { BITS, COMPRESSION, PHOTOMETRIC, SAMPLES, PLANAR, PREDICTOR, COLOR_MAP, EXTRA_SAMPLES,
                SAMPLE_FORMAT, GEO_KEYS, GEO_DOUBLES, GEO_ASCII, NODATA, LERC_PARAMETERS }) {
            if (tags.containsKey(id)) {
                own.put(id, tags.get(id));
            }
        }
        for (int[] v : new int[][] { { WIDTH, level.tileWidth }, { HEIGHT, level.tileHeight }, { TILE_WIDTH, level.tileWidth }, { TILE_HEIGHT, level.tileHeight }, { TILE_OFFSETS, 0 }, { TILE_SIZES, 0 } }) {
            own.put(v[0], buffer(new byte[4]).putInt(v[1]).array());
            kinds.put(v[0], LONG);
        }
        if (level.jpegTables != null) {
            own.put(JPEG_TABLES, level.jpegTables);
            kinds.put(JPEG_TABLES, UNDEFINED);
        }
        // the place is told of the corner of the tile's first pixel, also in a file that tells it of its middle
        own.put(PIXEL_SCALE, buffer(new byte[24]).putDouble(getCellX(level)).putDouble(getCellY(level)).array());
        own.put(TIEPOINT, new byte[48]);
        kinds.put(PIXEL_SCALE, DOUBLE);
        kinds.put(TIEPOINT, DOUBLE);
        if (own.containsKey(GEO_KEYS)) {
            byte[] keys = own.get(GEO_KEYS).clone();
            ByteBuffer k = buffer(keys);
            for (int i = 8; i + 7 < keys.length; i += 8) {
                if (k.getShort(i) == 1025) {
                    k.putShort(i + 6, (short) 1);
                }
            }
            own.put(GEO_KEYS, keys);
        }
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        Map<Integer, Integer> places = new TreeMap<>();
        places.put(TIEPOINT, 8);
        data.writeBytes(own.get(TIEPOINT));
        own.forEach((id, v) -> {
            if (v.length > 4 && id != TIEPOINT) {
                places.put(id, 8 + data.size());
                data.writeBytes(v);
                if (v.length % 2 == 1) {
                    data.write(0);
                }
            }
        });
        int ifd = 8 + data.size();
        int size = ifd + 2 + own.size() * 12 + 4;
        ByteBuffer b = buffer(new byte[size]);
        b.put((byte) (order == ByteOrder.LITTLE_ENDIAN ? 'I' : 'M')).put((byte) (order == ByteOrder.LITTLE_ENDIAN ? 'I' : 'M'));
        b.putShort((short) 42).putInt(ifd).put(data.toByteArray()).putShort((short) own.size());
        own.forEach((id, v) -> {
            int type = kinds.get(id);
            b.putShort(id.shortValue()).putShort((short) type).putInt(v.length / TYPE_BYTES[type]);
            if (id == TILE_OFFSETS) {
                b.putInt(size);
            } else if (v.length > 4) {
                b.putInt(places.get(id));
            } else {
                b.put(Arrays.copyOf(v, 4));
            }
        });
        return b.array();
    }

    // ---- reading ----

    private ByteBuffer buffer(byte[] b) {
        return ByteBuffer.wrap(b).order(order);
    }

    private byte[] read(long at, int length) throws Exception {
        check(at >= 0 && at <= Long.MAX_VALUE - length, "an offset of " + at);
        if (head != null && at + length <= head.length) {
            return Arrays.copyOfRange(head, (int) at, (int) at + length);
        }
        return reader.readRange(at, length);
    }

    private byte[] bytes(Tag t) throws Exception {
        check(t.bytes() <= MAX_TAG_BYTES, "a tag of " + t.bytes() + " bytes");
        return read(t);
    }

    /** All the values, whose count is to be checked before. */
    private byte[] read(Tag t) throws Exception {
        return t.inline != null ? t.inline : read(t.at, Math.toIntExact(t.bytes()));
    }

    private long one(Map<Integer, Tag> ifd, int id, long otherwise) throws Exception {
        Tag t = ifd.get(id);
        if (t == null) {
            return otherwise;
        }
        return numbers(t.inline != null ? t.inline : read(t.at, TYPE_BYTES[t.type]), t.type)[0];
    }

    private long number(int id, long otherwise) {
        return tags.containsKey(id) ? numbers(tags.get(id), types.get(id))[0] : otherwise;
    }

    /** Of whole numbers. */
    private long[] numbers(byte[] bytes, int type) {
        if (bytes == null) {
            return new long[0];
        }
        ByteBuffer b = buffer(bytes);
        long[] out = new long[bytes.length / TYPE_BYTES[type]];
        for (int i = 0; i < out.length; i++) {
            out[i] = switch (TYPE_BYTES[type]) {
            case 1 -> b.get() & 0xFF;
            case 2 -> b.getShort() & 0xFFFF;
            case 4 -> b.getInt() & 0xFFFFFFFFL;
            default -> b.getLong();
            };
        }
        return out;
    }

    private double[] doubles(int id) {
        if (!tags.containsKey(id) || types.get(id) != DOUBLE) {
            return new double[0];
        }
        double[] out = new double[tags.get(id).length / 8];
        buffer(tags.get(id)).asDoubleBuffer().get(out);
        return out;
    }

    /** What the file says of itself in the tag of missing values, null = nothing. */
    public String getNoData() {
        return tags.containsKey(NODATA) ? new String(tags.get(NODATA), StandardCharsets.US_ASCII).replaceAll("\0.*", "").strip() : null;
    }

    private static void check(boolean ok, String what) throws IOException {
        if (!ok) {
            throw new IOException("Unsupported TIFF: " + what);
        }
    }

    @Override
    public void close() throws Exception {
        reader.close();
    }
}
