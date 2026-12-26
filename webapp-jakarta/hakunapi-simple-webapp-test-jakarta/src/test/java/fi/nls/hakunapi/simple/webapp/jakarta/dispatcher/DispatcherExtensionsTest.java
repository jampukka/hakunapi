package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import com.jayway.jsonpath.JsonPath;

/** What TilesOnlyServiceTest and RecordsOnlyTest ask, without JAX-RS */
public class DispatcherExtensionsTest {

    private static final String TILE = "/tiles/WebMercatorQuad/0/0/0";

    private TestDispatcher dispatcher;

    @Test
    public void testTiles() throws Exception {
        dispatcher = new TestDispatcher("hakuna_tiles_only");
        FakeHttpServletResponse tile = dispatcher.get(TILE, Map.of("Accept-Encoding", List.of("gzip")));
        assertEquals(200, tile.getStatus());
        assertArrayEquals(new byte[] { 1, 2, 3 }, tile.getBody());
        assertEquals(List.of("application/vnd.mapbox-vector-tile"), tile.getHeaders().get("Content-Type"));
        assertNull(tile.getHeaders().get("Content-Encoding"));

        FakeHttpServletResponse unchanged = dispatcher.get(TILE, Map.of("If-None-Match", tile.getHeaders().get("ETag")));
        assertEquals(304, unchanged.getStatus());
        assertEquals(0, unchanged.getBody().length);

        assertEquals(404, dispatcher.get("/collections/roads/items", Map.of()).getStatus());
        Map<String, Object> paths = JsonPath.read(json("/api"), "$.paths");
        assertTrue(paths.keySet().toString(), paths.containsKey("/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}"));
    }

    @Test
    public void testRecords() throws Exception {
        dispatcher = new TestDispatcher("hakuna_records_only");
        assertEquals(List.of("data"), JsonPath.read(json("/collections"), "$.collections[*].id"));
        assertEquals(10, (int) JsonPath.read(json("/collections/data/items"), "$.numberReturned"));
        assertEquals("r3", JsonPath.read(json("/collections/data/items/r3"), "$.id"));
        assertEquals(404, dispatcher.get("/collections/internal/items", Map.of()).getStatus());
        JsonPath.read(json("/api"), "$.paths['/collections/{catalogId}/items'].get");
    }

    private String json(String path) throws Exception {
        FakeHttpServletResponse response = dispatcher.get(path, Map.of());
        String json = new String(response.getBody(), StandardCharsets.UTF_8);
        assertEquals(json, 200, response.getStatus());
        return json;
    }

}
