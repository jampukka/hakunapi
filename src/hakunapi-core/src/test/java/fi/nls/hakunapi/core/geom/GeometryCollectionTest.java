package fi.nls.hakunapi.core.geom;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import org.junit.Test;
import org.locationtech.jts.geom.Coordinate;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.ParseException;
import org.locationtech.jts.io.WKBReader;
import org.locationtech.jts.io.WKBWriter;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.GeometryWriter;

public class GeometryCollectionTest {

    private static final String NESTED = "GEOMETRYCOLLECTION (POINT (1 2), POINT EMPTY,"
            + " GEOMETRYCOLLECTION (LINESTRING (3 4, 5 6)), MULTIPOINT ((7 8)), GEOMETRYCOLLECTION EMPTY)";

    @Test
    public void testMembersAreWrittenInsideTheCollection() throws Exception {
        String expected = "GEOMETRYCOLLECTION{POINT{1.0 2.0;}GEOMETRYCOLLECTION{LINESTRING{(3.0 4.0;5.0 6.0;)}}"
                + "MULTIPOINT{(7.0 8.0;)}GEOMETRYCOLLECTION{}}";
        Geometry g = read(NESTED);
        assertEquals(expected, log(new HakunaGeometryJTS(g)));
        HakunaGeometryEWKB ewkb = ewkb(g, 2);
        assertEquals(expected, log(ewkb));
        assertEquals(new Envelope(1, 7, 2, 8), ewkb.boundedBy());
        assertEquals(5, ewkb.toNavigable().getNumGeometries());

        // A PolyhedralSurface is not one
        byte[] polyhedral = ByteBuffer.allocate(9).putInt(1, 15).array();
        assertEquals(15, new HakunaGeometryEWKB(polyhedral).getWKBType());
    }

    /** As the GeoPackage output asks for it, with a buffer of exactly the told length */
    @Test
    public void testToWKB() throws Exception {
        for (String wkt : new String[] {
                "GEOMETRYCOLLECTION Z (POINT Z EMPTY, POINT Z (1 2 3), GEOMETRYCOLLECTION Z (LINESTRING Z (4 5 6, 7 8 9, 1 1 1)))",
                "MULTILINESTRING Z ((1 2 3, 4 5 6), (1 1 1, 2 2 2, 3 3 3))",
                "MULTIPOLYGON Z (((0 0 1, 9 0 1, 9 9 1, 0 0 1), (1 1 1, 2 1 1, 2 2 1, 1 1 1)), ((5 5 1, 6 5 1, 6 6 1, 5 5 1)))" }) {
            Geometry g = read(wkt);
            assertWKB(g, new HakunaGeometryJTS(g));
            assertWKB(g, ewkb(g, 3));
            g.setSRID(3067);
            assertWKB(g, ewkb(g, 3));
        }

        // PostGIS writes an empty polygon without rings, JTS with one
        ByteBuffer bb = ByteBuffer.allocate(18).order(ByteOrder.LITTLE_ENDIAN);
        bb.put((byte) 1).putInt(HakunaGeometryEWKB.EWKB_HAS_Z | 7).putInt(1);
        bb.put((byte) 1).putInt(HakunaGeometryEWKB.EWKB_HAS_Z | 3).putInt(0);
        ByteBuffer wkb = ByteBuffer.wrap(new HakunaGeometryEWKB(bb.array()).toWKB()).order(ByteOrder.LITTLE_ENDIAN);
        assertTrue(new HakunaGeometryEWKB(bb.array()).boundedBy().isNull());
        assertEquals(1007, wkb.getInt(1));
        assertEquals(1003, wkb.getInt(10));
        assertEquals(0, wkb.getInt(14));
    }

    private static void assertWKB(Geometry expected, HakunaGeometry g) throws Exception {
        byte[] wkb = g.toWKB();
        Geometry actual = new WKBReader().read(wkb);
        assertTrue(expected.toString(), expected.equalsExact(actual));
        Coordinate[] coordinates = expected.getCoordinates();
        for (int i = 0; i < coordinates.length; i++) {
            assertEquals(coordinates[i].getZ(), actual.getCoordinates()[i].getZ(), 0);
        }
        ByteOrder order = wkb[0] == 0 ? ByteOrder.BIG_ENDIAN : ByteOrder.LITTLE_ENDIAN;
        assertEquals(1000, ByteBuffer.wrap(wkb).order(order).getInt(1) / 1000 * 1000);
    }

    private static Geometry read(String wkt) throws ParseException {
        WKTReader r = new WKTReader();
        r.setIsOldJtsCoordinateSyntaxAllowed(false);
        return r.read(wkt);
    }

    private static HakunaGeometryEWKB ewkb(Geometry g, int dimension) {
        return new HakunaGeometryEWKB(new WKBWriter(dimension, true).write(g));
    }

    private static String log(HakunaGeometry g) throws Exception {
        StringBuilder sb = new StringBuilder();
        g.write(new GeometryWriter() {
            @Override
            public void init(HakunaGeometryType type, int srid, int dimension) {
                sb.append(type).append('{');
            }

            @Override
            public void end() {
                sb.append('}');
            }

            @Override
            public void writeCoordinate(double x, double y) {
                sb.append(x).append(' ').append(y).append(';');
            }

            @Override
            public void writeCoordinate(double x, double y, double z) {
                throw new IllegalStateException("The geometry is 2D");
            }

            @Override
            public void writeCoordinate(double x, double y, double z, double m) {
                throw new IllegalStateException("The geometry is 2D");
            }

            @Override
            public void startRing() {
                sb.append('(');
            }

            @Override
            public void endRing() {
                sb.append(')');
            }
        });
        return sb.toString();
    }

}
