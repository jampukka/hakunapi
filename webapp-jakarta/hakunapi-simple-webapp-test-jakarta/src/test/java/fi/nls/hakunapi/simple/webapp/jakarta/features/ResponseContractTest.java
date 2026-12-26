package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.client.Invocation;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

/**
 * Byte-exact responses (status, headers and body) of every OGC API Features
 * endpoint against the hakuna_i18n config, in JSON and HTML, plus the error
 * and negotiation edges.
 *
 * The goldens were recorded before request handling was moved out of the
 * JAX-RS resources into the core services, so that move is proven not to
 * change anything a client can observe.
 */
public class ResponseContractTest extends JerseyTest {

    private static final String JSON = "application/json";
    private static final String GEOJSON = "application/geo+json";
    private static final String HTML = "text/html";
    private static final Pattern TIMESTAMP = Pattern.compile("\"timeStamp\":\"[^\"]*\"");

    @Override
    protected Application configure() {
        ClassLoader classLoader = getClass().getClassLoader();
        File file = new File(classLoader.getResource("hakuna_i18n/hakuna.properties").getFile());

        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        final HakunaTestServletContext sc = new HakunaTestServletContext();
        final ServletContextEvent sce = new ServletContextEvent(sc);
        new HakunaContextListener().contextInitialized(sce);

        return new SimpleFeaturesApplication(sc);
    }

    @Test
    public void testCapabilities() throws Exception {
        check("landing.txt", get(target("/"), JSON));
        check("landing-fi.txt", get(target("/").queryParam("lang", "fi"), JSON));
        check("landing.html.txt", get(target("/"), HTML));
        check("landing-accept-fi.html.txt", get(target("/"), HTML, "fi"));

        check("conformance.txt", get(target("/conformance"), JSON));
        check("conformance-fi.html.txt", get(target("/conformance").queryParam("lang", "fi"), HTML));

        check("functions.txt", get(target("/functions"), JSON));
    }

    @Test
    public void testCollections() throws Exception {
        check("collections.txt", get(target("/collections"), JSON));
        check("collections-fi.txt", get(target("/collections").queryParam("lang", "fi"), JSON));
        check("collections.html.txt", get(target("/collections"), HTML));

        check("collection.txt", get(target("/collections/building_part_area"), JSON));
        check("collection-accept-fi.txt", get(target("/collections/building_part_area"), JSON, "fi"));
        check("collection.html.txt", get(target("/collections/building_part_area"), HTML));
        check("collection-unknown.txt", get(target("/collections/nope"), JSON));

        check("queryables.html.txt", get(target("/collections/building_part_area/queryables"), HTML));
        check("queryables-unknown.txt", get(target("/collections/nope/queryables"), JSON));

        check("schema-accept-fi.txt", get(target("/collections/building_part_area/schema"), "application/schema+json", "fi"));
        check("schema-unknown.txt", get(target("/collections/nope/schema"), "application/schema+json"));
    }

    @Test
    public void testItems() throws Exception {
        check("items.txt", get(target("/collections/fence/items"), GEOJSON));
        check("items-limit.txt", get(target("/collections/fence/items").queryParam("limit", "1"), GEOJSON));
        check("items-lang-fi.html.txt", get(target("/collections/fence/items").queryParam("lang", "fi"), HTML));
        check("items-f-html.txt", get(target("/collections/fence/items").queryParam("f", "html"), GEOJSON));
        check("items-unknown-collection.txt", get(target("/collections/nope/items"), GEOJSON));
        check("items-unknown-param.txt", get(target("/collections/fence/items").queryParam("foo", "bar"), GEOJSON));
        check("items-bad-limit.txt", get(target("/collections/fence/items").queryParam("limit", "x"), GEOJSON));
        check("items-not-acceptable.txt", get(target("/collections/fence/items"), "image/png"));
        check("items-head.txt", target("/collections/fence/items").request(GEOJSON).head());
        check("items-int.txt", get(target("/collections/building_part_area/items"), GEOJSON));

        check("item.txt", get(target("/collections/fence/items/1"), GEOJSON));
        check("item-fi.html.txt", get(target("/collections/fence/items/1").queryParam("lang", "fi"), HTML));
        check("item-not-found.txt", get(target("/collections/fence/items/999"), GEOJSON));
        check("item-unknown-collection.txt", get(target("/collections/nope/items/1"), GEOJSON));
        check("item-unknown-param.txt", get(target("/collections/fence/items/1").queryParam("limit", "1"), GEOJSON));

        check("multi-items.txt", get(target("/items").queryParam("collections", "fence").queryParam("limit", "1"), GEOJSON));
        check("multi-items-not-acceptable.txt", get(target("/items").queryParam("collections", "fence"), "image/png"));
    }

    private static Response get(WebTarget target, String accept) {
        return get(target, accept, null);
    }

    private static Response get(WebTarget target, String accept, String acceptLanguage) {
        Invocation.Builder b = target.request(accept);
        if (acceptLanguage != null) {
            b = b.acceptLanguage(acceptLanguage);
        }
        return b.get();
    }

    private static void check(String name, Response r) throws IOException {
        assertEquals(golden(name), render(r));
    }

    private static String render(Response r) {
        StringBuilder sb = new StringBuilder();
        sb.append(r.getStatus()).append('\n');
        Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        headers.putAll(r.getStringHeaders());
        headers.remove("Date");
        headers.forEach((k, v) -> sb.append(k).append(": ").append(String.join(",", v)).append('\n'));
        sb.append('\n');
        if (r.hasEntity()) {
            // The feature collection timeStamp is the only part that varies run to run
            sb.append(TIMESTAMP.matcher(r.readEntity(String.class)).replaceAll("\"timeStamp\":\"-\""));
        }
        return sb.toString();
    }

    private static String golden(String name) throws IOException {
        try (InputStream in = ResponseContractTest.class.getResourceAsStream("/golden/contract/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

}
