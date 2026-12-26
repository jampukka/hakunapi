package fi.nls.hakunapi.smile;

import static org.junit.Assert.assertEquals;

import java.io.ByteArrayOutputStream;

import org.junit.Test;
import org.locationtech.jts.io.WKTReader;

import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.dataformat.smile.SmileFactory;

public class SmileGeometryWriterTest {

    @Test
    public void testGeometryCollection() throws Exception {
        String collection = "GEOMETRYCOLLECTION (POINT (1 2), GEOMETRYCOLLECTION (LINESTRING (3 4, 5 6)), GEOMETRYCOLLECTION EMPTY)";
        WKTReader wktReader = new WKTReader();
        wktReader.setIsOldJtsCoordinateSyntaxAllowed(false);
        SmileFactory factory = new SmileFactory();
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (JsonGenerator json = factory.createGenerator(baos)) {
            SmileGeometryWriter writer = new SmileGeometryWriter(json, GeoJSONStrings.GEOMETRY);
            json.writeStartArray();
            for (String wkt : new String[] { collection, "POINT (7 8)" }) {
                json.writeStartObject();
                new HakunaGeometryJTS(wktReader.read(wkt)).write(writer);
                json.writeEndObject();
            }
            json.writeEndArray();
        }
        String expected = "[{'geometry':{'type':'GeometryCollection','geometries':["
                + "{'type':'Point','coordinates':[1.0,2.0]},"
                + "{'type':'GeometryCollection','geometries':[{'type':'LineString','coordinates':[[3.0,4.0],[5.0,6.0]]}]},"
                + "{'type':'GeometryCollection','geometries':[]}]}},"
                + "{'geometry':{'type':'Point','coordinates':[7.0,8.0]}}]";
        assertEquals(expected, new ObjectMapper(factory).readTree(baos.toByteArray()).toString().replace('"', '\''));
    }

}
