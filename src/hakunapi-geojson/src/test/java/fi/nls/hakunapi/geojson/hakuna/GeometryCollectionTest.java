package fi.nls.hakunapi.geojson.hakuna;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

import org.junit.Test;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;

public class GeometryCollectionTest {

    @Test
    public void testGeometryCollection() throws Exception {
        String expected = "{'type':'FeatureCollection','features':["
                + "{'type':'Feature','id':1,'bbox':[1,2,9,8],'geometry':{'type':'GeometryCollection','geometries':["
                + "{'type':'Point','coordinates':[1,2]},"
                + "{'type':'GeometryCollection','geometries':[{'type':'LineString','coordinates':[[3,4],[9,8]]}]},"
                + "{'type':'GeometryCollection','geometries':[]}]},"
                + "'properties':{'other':{'type':'GeometryCollection','geometries':[{'type':'Point','coordinates':[5,6]}]}}},"
                + "{'type':'Feature','id':2,'bbox':[7,7,7,7],'geometry':{'type':'Point','coordinates':[7,7]},'properties':{}}],"
                + "'numberReturned':2}";
        assertEquals(expected, write("GEOMETRYCOLLECTION (POINT (1 2), GEOMETRYCOLLECTION (LINESTRING (3 4, 9 8)), GEOMETRYCOLLECTION EMPTY)"));
    }

    @Test
    public void testCollectionsInsideEachOther() throws Exception {
        String wkt = "MULTIPOLYGON (((0 0, 1 0, 1 1, 0 0)))";
        for (int i = 0; i < 8; i++) {
            wkt = "GEOMETRYCOLLECTION (" + wkt + ")";
        }
        String json = write(wkt);
        assertEquals("]]]}" + "]}".repeat(8), json.substring(json.indexOf("[0,0]]]]") + 5, json.indexOf(",'properties'")));
        String tooDeep = "GEOMETRYCOLLECTION (" + wkt + ")";
        assertThrows(IllegalArgumentException.class, () -> write(tooDeep));
    }

    private static String write(String wkt) throws Exception {
        WKTReader wktReader = new WKTReader();
        Geometry g = wktReader.read(wkt);
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        FeatureCollectionWriter writer = OutputFormatGeoJSON.INSTANCE.getFeatureCollectionWriter();
        writer.init(baos, SRIDCode.CRS84);
        writer.startFeatureCollection(null, null);
        writer.startFeature(1);
        writer.writeGeometryBbox("geom", new HakunaGeometryJTS(g));
        writer.writeGeometry("geom", new HakunaGeometryJTS(g));
        writer.writeProperty("other", new HakunaGeometryJTS(wktReader.read("GEOMETRYCOLLECTION (POINT (5 6))")));
        writer.endFeature();
        writer.startFeature(2);
        writer.writeGeometryBbox("geom", new HakunaGeometryJTS(wktReader.read("POINT (7 7)")));
        writer.writeGeometry("geom", new HakunaGeometryJTS(wktReader.read("POINT (7 7)")));
        writer.endFeature();
        writer.endFeatureCollection();
        writer.end(false, null, 2);
        writer.close();
        return baos.toString(StandardCharsets.UTF_8).replace('"', '\'');
    }

}
