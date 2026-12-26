package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;

import fi.nls.hakunapi.dispatcher.jakarta.GzipEncoder;

/** Headers that choose a response, mostly in a service with the languages en and fi */
public class RequestHeadersTest {

    private static final String ITEMS = "/collections/versioned/items";

    private TestDispatcher dispatcher;

    @Before
    public void create() {
        dispatcher = new TestDispatcher("hakuna_etag");
    }

    @Test
    public void testMalformedHeadersAreIgnored() throws Exception {
        for (String path : new String[] { "/", "/collections", ITEMS, ITEMS + "/1" }) {
            FakeHttpServletResponse expected = dispatcher.get(path, Map.of());
            FakeHttpServletResponse response = dispatcher.get(path, Map.of("Accept-Language", List.of("en_US"),
                    "If-None-Match", List.of("abc"), "If-Match", List.of("abc")));
            assertEquals(path, 200, response.getStatus());
            assertEquals(path, body(expected), body(response));
        }
        String etag = dispatcher.get(ITEMS, Map.of()).getHeaders().get("ETag").get(0);
        assertEquals(304, dispatcher.get(ITEMS, Map.of("If-None-Match", List.of(etag))).getStatus());
        // One that does not parse makes the whole header such
        assertEquals(200, dispatcher.get(ITEMS, Map.of("If-None-Match", List.of(etag + ", abc"))).getStatus());
    }

    @Test
    public void testVaryHasEveryHeaderTheItemsDependOn() throws Exception {
        List<String> all = List.of("Accept", "Accept-Language", "Accept-Encoding");
        String etag = dispatcher.get(ITEMS, Map.of()).getHeaders().get("ETag").get(0);
        for (String accept : new String[] { "application/geo+json", "text/html" }) {
            for (String path : new String[] { ITEMS, ITEMS + "/1", "/collections/plain/items", ITEMS + "?limit=x" }) {
                assertEquals(path, all, dispatcher.get(path, Map.of("Accept", List.of(accept))).getHeaders().get("Vary"));
            }
        }
        FakeHttpServletResponse unchanged = dispatcher.get(ITEMS, Map.of("If-None-Match", List.of(etag)));
        assertEquals(304, unchanged.getStatus());
        assertEquals(all, unchanged.getHeaders().get("Vary"));
        assertEquals(406, dispatcher.get(ITEMS, Map.of("Accept", List.of("image/png"))).getStatus());
        assertEquals(all, dispatcher.get(ITEMS, Map.of("Accept", List.of("image/png"))).getHeaders().get("Vary"));
    }

    @Test
    public void testVaryOfDocuments() throws Exception {
        List<String> all = List.of("Accept", "Accept-Language", "Accept-Encoding");
        String collection = "/collections/plain";
        for (String accept : new String[] { "*/*", "application/json", "text/html", "image/png" }) {
            for (String path : new String[] { "/", "/conformance", "/api", "/functions", "/collections", collection,
                    collection + "/queryables", collection + "/schema", "/collections/nope" }) {
                assertEquals(path + " " + accept, all, dispatcher.get(path, Map.of("Accept", List.of(accept))).getHeaders().get("Vary"));
            }
        }
        dispatcher = new TestDispatcher("hakuna_tiles_only");
        assertEquals(List.of("Accept", "Accept-Encoding"), dispatcher.get("/tiles", Map.of()).getHeaders().get("Vary"));
    }

    @Test
    public void testVaryOfUnchangedTile() throws Exception {
        GzipEncoder varying = new GzipEncoder() {
            @Override
            public boolean isStoredVarying() {
                return true;
            }
        };
        assertVaryOfTile(null, new GzipEncoder(), "/tiles/WebMercatorQuad/1/0/0");
        assertVaryOfTile(List.of("Accept-Encoding"), varying, "/tiles/WebMercatorQuad/1/0/0");
        assertVaryOfTile(null, varying, "/tiles/WebMercatorQuad/0/0/0");
    }

    private void assertVaryOfTile(List<String> expected, GzipEncoder encoder, String path) throws Exception {
        dispatcher = new TestDispatcher("hakuna_tiles_only", encoder);
        FakeHttpServletResponse tile = dispatcher.get(path, Map.of("Accept-Encoding", List.of("gzip")));
        assertEquals(200, tile.getStatus());
        assertEquals(expected, tile.getHeaders().get("Vary"));
        FakeHttpServletResponse unchanged = dispatcher.get(path, Map.of("If-None-Match", tile.getHeaders().get("ETag")));
        assertEquals(304, unchanged.getStatus());
        assertEquals(expected, unchanged.getHeaders().get("Vary"));
    }

    private static String body(FakeHttpServletResponse response) {
        return new String(response.getBody(), StandardCharsets.UTF_8).replaceAll("\"timeStamp\":\"[^\"]*\"", "");
    }

}
