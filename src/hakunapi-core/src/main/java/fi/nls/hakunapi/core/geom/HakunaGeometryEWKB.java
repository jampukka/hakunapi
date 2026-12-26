package fi.nls.hakunapi.core.geom;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKBReader;

import fi.nls.hakunapi.core.GeometryWriter;

public class HakunaGeometryEWKB implements WKBBacked {

    public static final int EWKB_HAS_Z    = 0x80000000;
    public static final int EWKB_HAS_M    = 0x40000000;
    public static final int EWKB_HAS_SRID = 0x20000000;

    public static final int OGC_HAS_Z = 1000;
    public static final int OGC_HAS_M = 2000;

    public static final byte BIG_ENDIAN = 0;
    public static final byte LITTLE_ENDIAN = 1;

    public final ByteBuffer bb;
    public final int dataStart;
    public final int type;
    public final int dimension;
    public final boolean hasZ;
    public final boolean hasM;
    public final boolean hasSrid;
    public int srid;

    public HakunaGeometryEWKB(byte[] b) {
        this(ByteBuffer.wrap(b));
    }

    public HakunaGeometryEWKB(ByteBuffer bb) {
        this.bb = bb;
        if (bb.get() != 0) {
            bb.order(ByteOrder.LITTLE_ENDIAN);
        }
        int extType = bb.getInt();
        hasZ = hasZ(extType);
        hasM = hasM(extType);
        dimension = 2 + (hasZ ? 1 : 0) + (hasM ? 1 : 0);
        hasSrid = (extType & EWKB_HAS_SRID) != 0;
        srid = hasSrid ? bb.getInt() : 0;
        type = getBasicType(extType);
        dataStart = bb.position();
    }

    @Override
    public byte[] toEWKB() {
        return bb.array();
    }

    @Override
    public void write(GeometryWriter writer) throws Exception {
        final ByteOrder order = bb.order();
        bb.position(dataStart);
        write(writer, type);
        // The members have orders of their own
        bb.order(order);
    }

    /** The geometry whose body is at the position */
    private void write(GeometryWriter writer, int type) throws Exception {
        final int n;
        switch (type) {
        case 1:
            writer.init(HakunaGeometryType.POINT, srid, dimension);
            if (!skipEmptyPoint()) {
                writePoint(writer);
            }
            writer.end();
            return;
        case 2:
            writer.init(HakunaGeometryType.LINESTRING, srid, dimension);
            writeRing(writer);
            writer.end();
            return;
        case 3:
            writer.init(HakunaGeometryType.POLYGON, srid, dimension);
            writeRings(writer);
            writer.end();
            return;
        case 4:
            writer.init(HakunaGeometryType.MULTIPOINT, srid, dimension);
            writer.startRing();
            n = bb.getInt();
            for (int i = 0; i < n; i++) {
                bb.order(bb.get() != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                bb.getInt();
                if (!skipEmptyPoint()) {
                    writePoint(writer);
                }
            }
            writer.endRing();
            writer.end();
            return;
        case 5:
            writer.init(HakunaGeometryType.MULTILINESTRING, srid, dimension);
            writer.startRing();
            n = bb.getInt();
            for (int i = 0; i < n; i++) {
                bb.order(bb.get() != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                bb.getInt();
                writeRing(writer);
            }
            writer.endRing();
            writer.end();
            return;
        case 6:
            writer.init(HakunaGeometryType.MULTIPOLYGON, srid, dimension);
            writer.startRing();
            n = bb.getInt();
            for (int i = 0; i < n; i++) {
                bb.order(bb.get() != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                bb.getInt();
                writeRings(writer);
            }
            writer.endRing();
            writer.end();
            return;
        case 7:
            writer.init(HakunaGeometryType.GEOMETRYCOLLECTION, srid, dimension);
            n = bb.getInt();
            for (int i = 0; i < n; i++) {
                bb.order(bb.get() != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                int memberType = getBasicType(bb.getInt());
                if (memberType != 1 || !skipEmptyPoint()) {
                    write(writer, memberType);
                }
            }
            writer.end();
            return;
        default:
            throw new IllegalArgumentException();
        }
    }

    private boolean skipEmptyPoint() {
        final int pos = bb.position();
        if (isEmptyPoint(pos)) {
            bb.position(pos + dimension * Double.BYTES);
            return true;
        }
        return false;
    }

    private boolean isEmptyPoint(int pos) {
        return Double.isNaN(bb.getDouble(pos)) || Double.isNaN(bb.getDouble(pos + Double.BYTES));
    }

    @Override
    public boolean isEmptyPoint() {
        return type == 1 && isEmptyPoint(dataStart);
    }

    public void writePoint(GeometryWriter writer) throws Exception {
        switch (dimension) {
        case 2:
            writer.writeCoordinate(bb.getDouble(), bb.getDouble());
            break;
        case 3:
            writer.writeCoordinate(bb.getDouble(), bb.getDouble(), bb.getDouble());
            break;
        case 4:
            writer.writeCoordinate(bb.getDouble(), bb.getDouble(), bb.getDouble(), bb.getDouble());
            break;
        }
    }

    public void writeRing(GeometryWriter writer) throws Exception {
        writer.startRing();
        final int n = bb.getInt();
        for (int i = 0; i < n; i++) {
            switch (dimension) {
            case 2:
                writer.writeCoordinate(bb.getDouble(), bb.getDouble());
                break;
            case 3:
                writer.writeCoordinate(bb.getDouble(), bb.getDouble(), bb.getDouble());
                break;
            case 4:
                writer.writeCoordinate(bb.getDouble(), bb.getDouble(), bb.getDouble(), bb.getDouble());
                break;
            }
        }
        writer.endRing();
    }

    public void writeRings(GeometryWriter writer) throws Exception {
        writer.startRing();
        final int n = bb.getInt();
        for (int i = 0; i < n; i++) {
            writeRing(writer);
        }
        writer.endRing();
    }

    @Override
    public Geometry toJTSGeometry() {
        try {
            return new WKBReader(HakunaGeometryFactory.GF).read(bb.array());
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Override
    public Envelope boundedBy() {
        Envelope e = new Envelope();
        final ByteOrder order = bb.order();
        bb.position(dataStart);
        int n;
        switch (type) {
        case 1:
            expandToIncludeCurrentPoint(e);
            break;
        case 2:
            expandToIncludeCurrentRing(e);
            break;
        case 3:
            expandToIncludeCurrentPolygon(e);
            break;
        case 4:
            n = bb.getInt();
            for (int i = 0; i < n; i++) {
                bb.order(bb.get() != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                bb.getInt(); // Skip type
                expandToIncludeCurrentPoint(e);
            }
            break;
        case 5:
            n = bb.getInt();
            for (int i = 0; i < n; i++) {
                bb.order(bb.get() != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                bb.getInt(); // Skip type
                expandToIncludeCurrentRing(e);
            }
            break;
        case 6:
            n = bb.getInt();
            for (int i = 0; i < n; i++) {
                bb.order(bb.get() != 0 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
                bb.getInt(); // Skip type
                expandToIncludeCurrentPolygon(e);
            }
            break;
        case 7:
            return toJTSGeometry().getEnvelopeInternal();
        default:
            throw new IllegalArgumentException();
        }

        bb.order(order);
        return e;
    }

    private void expandToIncludeCurrentPoint(Envelope e) {
        if (skipEmptyPoint()) {
            return;
        }
        int extraDimensionSkipPerPoint = (dimension - 2) * 8;
        e.expandToInclude(bb.getDouble(), bb.getDouble());
        bb.position(bb.position() + extraDimensionSkipPerPoint);
    }

    private void expandToIncludeCurrentRing(Envelope e) {
        int extraDimensionSkipPerPoint = (dimension - 2) * 8;
        int numPoints = bb.getInt();
        for (int i = 0; i < numPoints; i++) {
            e.expandToInclude(bb.getDouble(), bb.getDouble());
            bb.position(bb.position() + extraDimensionSkipPerPoint);
        }
    }

    private void expandToIncludeCurrentPolygon(Envelope e) {
        int numRings = bb.getInt();
        if (numRings == 0) {
            return;
        }

        // Only expand by exterior ring
        expandToIncludeCurrentRing(e);
        // Ignore interior rings
        for (int i = 1; i < numRings; i++) {
            skipCurrentRing();
        }
    }

    private void skipCurrentRing() {
        int numPoints = bb.getInt();
        int skipPerPoint = dimension * 8;
        int skip = skipPerPoint * numPoints;
        bb.position(bb.position() + skip);
    }

    @Override
    public int getSrid() {
        return srid;
    }

    @Override
    public void setSrid(int srid) {
        this.srid = srid;
        if (hasSrid) {
            bb.duplicate().order(bb.get(0) == 0 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN).putInt(5, srid);
        }
    }

    public static int getType(byte[] wkb) {
        ByteBuffer bb = ByteBuffer.wrap(wkb, 1, 4);
        if (wkb[0] != 0) {
            bb.order(ByteOrder.LITTLE_ENDIAN);
        }
        return bb.getInt(0);
    }

    /** Without the flags of EWKB and the thousands of ISO WKB. Not only 1-7: a PolyhedralSurface is 15 */
    public static int getBasicType(int type) {
        return (type & 0xFFFF) % 1000;
    }

    public static boolean hasZ(int type) {
        return 0 != (type & EWKB_HAS_Z);
    }

    public static boolean hasM(int type) {
        return 0 != (type & EWKB_HAS_M);
    }

    @Override
    public int getWKBType() {
        return type;
    }

    @Override
    public ByteBuffer getBuffer() {
        return bb;
    }

    @Override
    public int getDataStart() {
        return dataStart;
    }

    @Override
    public int getGeometryType() {
        return type;
    }

    @Override
    public int getDimension() {
        return 2 + (hasZ ? 1 : 0) + (hasM ? 1 : 0);
    }

    @Override
    public int getWKBLength() {
        return bb.array().length - (hasSrid ? 4 : 0);
    }

    @Override
    public void toWKB(byte[] wkb, int off) {
        byte[] ewkb = bb.array();
        ByteOrder bo = ewkb[0] == 0 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;

        if (dimension == 2) {
            if (!hasSrid) {
                System.arraycopy(ewkb, 0, wkb, off, ewkb.length);
                return;
            }
            wkb[off] = ewkb[0];
            putInt(wkb, off + 1, bo, type);
            System.arraycopy(ewkb, 9, wkb, off + 5, ewkb.length - 9);
            return;
        }

        wkb[off] = ewkb[0];
        putInt(wkb, off + 1, bo, type + (hasZ ? OGC_HAS_Z : 0) + (hasM ? OGC_HAS_M : 0));
        System.arraycopy(ewkb, dataStart, wkb, off + 5, ewkb.length - dataStart);

        putMemberTypes(wkb, off + 5, bo, type);
    }

    /**
     * Changes the types of the members, all the way down, from EWKB's to OGC's
     * @return where the geometry whose body is at pos ends
     */
    private int putMemberTypes(byte[] wkb, int pos, ByteOrder bo, int type) {
        final int bytesPerPoint = dimension * Double.BYTES;
        final int n;
        switch (type) {
        case 1:
            return pos + bytesPerPoint;
        case 2:
            return pos + 4 + getInt(wkb, pos, bo) * bytesPerPoint;
        case 3:
            n = getInt(wkb, pos, bo);
            pos += 4;
            for (int i = 0; i < n; i++) {
                pos += 4 + getInt(wkb, pos, bo) * bytesPerPoint;
            }
            return pos;
        case 4:
        case 5:
        case 6:
        case 7:
            n = getInt(wkb, pos, bo);
            pos += 4;
            for (int i = 0; i < n; i++) {
                ByteOrder memberOrder = wkb[pos++] == 0 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
                int memberType = getBasicType(getInt(wkb, pos, memberOrder));
                putInt(wkb, pos, memberOrder, memberType + (hasZ ? OGC_HAS_Z : 0) + (hasM ? OGC_HAS_M : 0));
                pos = putMemberTypes(wkb, pos + 4, memberOrder, memberType);
            }
            return pos;
        default:
            // TODO handle others
            throw new IllegalArgumentException();
        }
    }

    private static final void putInt(final byte[] buf, final int off, final ByteOrder bo, final int v) {
        ByteBuffer.wrap(buf, off, 4).order(bo).putInt(v);
    }

    public static final int getInt(final byte[] b, final int off, final ByteOrder bo) {
        return bo == ByteOrder.BIG_ENDIAN ? readIntBE(b, off) : readIntLE(b, off);
    }

    private static final int readIntBE(final byte[] b, int off) {
        return  ((b[off++] & 0xff) << 24) |
                ((b[off++] & 0xff) << 16) |
                ((b[off++] & 0xff) <<  8) |
                ((b[off++] & 0xff) <<  0);
    }

    private static final int readIntLE(final byte[] b, int off) {
        return  ((b[off++] & 0xff) <<  0) |
                ((b[off++] & 0xff) <<  8) |
                ((b[off++] & 0xff) << 16) |
                ((b[off++] & 0xff) << 24);
    }

}
