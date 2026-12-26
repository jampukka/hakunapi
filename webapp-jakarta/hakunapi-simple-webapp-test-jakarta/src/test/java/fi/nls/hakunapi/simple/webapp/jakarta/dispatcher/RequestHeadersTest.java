package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import static org.junit.Assert.assertEquals;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;

/** Headers of items with an ETag, in a service with the languages en and fi */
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

    private static String body(FakeHttpServletResponse response) {
        return new String(response.getBody(), StandardCharsets.UTF_8).replaceAll("\"timeStamp\":\"[^\"]*\"", "");
    }

}
