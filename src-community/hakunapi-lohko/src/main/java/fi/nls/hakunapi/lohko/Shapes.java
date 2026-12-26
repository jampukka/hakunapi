package fi.nls.hakunapi.lohko;

import java.util.Arrays;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;

/**
 * The geometries of a block: what they are, and their coordinates as whole steps of the last decimal, each ordinate as the
 * differences from the point before.
 */
final class Shapes implements GeometryWriter {

    private static final long[] POWERS = new long[16];
    static {
        POWERS[0] = 1;
        for (int i = 1; i < POWERS.length; i++) {
            POWERS[i] = POWERS[i - 1] * 10;
        }
    }

    final Bytes shapes = new Bytes(1024);
    /** x, y and, when the CRS has them, z and m. */
    final Bytes[] ordinates;
    int points;

    private final long scale;
    private final long[] before; // the point before, of the block
    private final long[] first; // of the ring
    private final long[] now;

    // The type of the geometry being written and the members of each of its levels, in the order the levels are opened.
    // A GeometryCollection is a level whose members are geometries, each with a type and levels of its own
    private int[] numbers = new int[64];
    private int opened;
    private int[] open = new int[8];
    private int depth;

    private HakunaGeometryType type; // a GeometryCollection when none of its members is being written
    private int typeAt;
    private int base; // the depth of the geometry, which is the number of collections it is in
    private int ringDepth; // of a ring that is closed, 0 = the geometry has none
    private boolean written;
    private boolean pointWritten;

    Shapes(int dimension, int decimals) {
        ordinates = new Bytes[dimension];
        for (int i = 0; i < dimension; i++) {
            ordinates[i] = new Bytes(4096);
        }
        before = new long[dimension];
        first = new long[dimension];
        now = new long[dimension];
        scale = POWERS[decimals];
    }

    /** Ends a feature: one that was not given a geometry has none. */
    void endFeature() {
        if (!written) {
            shapes.write(0);
        }
        written = false;
    }

    int coordinateBytes() {
        int n = 0;
        for (Bytes o : ordinates) {
            n += o.n;
        }
        return n;
    }

    void clear() {
        shapes.n = 0;
        for (Bytes o : ordinates) {
            o.n = 0;
        }
        Arrays.fill(before, 0);
        points = 0;
    }

    @Override
    public void init(HakunaGeometryType type, int srid, int dimension) {
        if (type == HakunaGeometryType.GEOMETRY) {
            throw new IllegalArgumentException("Geometry type " + type + " is not supported");
        }
        if (depth > 0) {
            numbers[open[depth - 1]]++;
        } else if (written) {
            throw new IllegalStateException("A second geometry for a feature");
        } else {
            opened = 0;
        }
        written = true;
        this.type = type;
        base = depth;
        typeAt = opened;
        addNumber(type.wkbType);
        ringDepth = type == HakunaGeometryType.POLYGON ? base + 2 : type == HakunaGeometryType.MULTIPOLYGON ? base + 3 : 0;
        if (type == HakunaGeometryType.GEOMETRYCOLLECTION) {
            openLevel();
        }
    }

    @Override
    public void startRing() {
        if (depth > base) {
            numbers[open[depth - 1]]++;
        }
        openLevel();
    }

    private void openLevel() {
        if (depth == open.length) {
            open = Arrays.copyOf(open, depth * 2);
        }
        open[depth++] = opened;
        addNumber(0);
    }

    private void addNumber(int number) {
        if (opened == numbers.length) {
            numbers = Arrays.copyOf(numbers, opened * 2);
        }
        numbers[opened++] = number;
    }

    @Override
    public void endRing() {
        depth--;
        int n = numbers[open[depth]];
        if (depth + 1 == ringDepth && n > 1 && now[0] == first[0] && now[1] == first[1]) {
            // The last point is held until it is known not to be the closing one, which the reader puts back
            numbers[open[depth]]--;
        } else if (depth + 1 == ringDepth && n > 1) {
            add();
        }
    }

    @Override
    public void end() {
        if (type == HakunaGeometryType.GEOMETRYCOLLECTION) {
            depth--;
        } else if (type == HakunaGeometryType.POINT && !pointWritten) {
            numbers[typeAt] = 0; // POINT EMPTY, the writers of geometries leave it out of a collection
        }
        pointWritten = false;
        if (depth > 0) {
            type = HakunaGeometryType.GEOMETRYCOLLECTION;
            return;
        }
        for (int i = 0; i < opened; i++) {
            shapes.varint(numbers[i]);
        }
    }

    @Override
    public void writeCoordinate(double x, double y) {
        point(x, y, 0, 0);
    }

    @Override
    public void writeCoordinate(double x, double y, double z) {
        point(x, y, z, 0);
    }

    @Override
    public void writeCoordinate(double x, double y, double z, double m) {
        point(x, y, z, m);
    }

    private void point(double x, double y, double z, double m) {
        if (depth - base <= 1 && (type == HakunaGeometryType.POINT || type == HakunaGeometryType.MULTIPOINT)
                && Double.isNaN(x) && Double.isNaN(y)) {
            return; // How WKB tells POINT EMPTY
        }
        boolean ring = depth > base && depth == ringDepth;
        int n = depth > base ? numbers[open[depth - 1]]++ : 0;
        if (ring && n > 1) {
            add(); // the one before this was not the last
        }
        now[0] = steps(x);
        now[1] = steps(y);
        if (now.length > 2) {
            now[2] = steps(z);
        }
        if (now.length > 3) {
            now[3] = steps(m);
        }
        if (ring && n == 0) {
            System.arraycopy(now, 0, first, 0, now.length);
        }
        if (!ring || n == 0) {
            add();
        }
        pointWritten = depth == base;
    }

    private void add() {
        for (int i = 0; i < now.length; i++) {
            ordinates[i].difference(now[i] - before[i]);
            before[i] = now[i];
        }
        points++;
    }

    /** Rounded as DToA rounds, so that the coordinate is the same as in GeoJSON. */
    private long steps(double v) {
        double a = Math.abs(v);
        if (!(a < 1e15 / scale * 1e3)) { // 2^63 is 9.2e18
            throw new IllegalArgumentException("Coordinate " + v + " cannot be written");
        }
        long whole = (long) a;
        long steps = whole * scale + (long) ((a - whole) * scale + 0.5);
        return v < 0 ? -steps : steps;
    }

}
