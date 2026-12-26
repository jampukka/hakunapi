package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import jakarta.servlet.ServletContextEvent;

import org.junit.Test;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.dispatcher.jakarta.Cors;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherConfig;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherServlet;
import fi.nls.hakunapi.dispatcher.jakarta.ServiceContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;

/** The requests of ResponseContractTest without JAX-RS, against the same files */
public class DispatcherContractTest {

    private static final String JSON = "application/json";
    private static final String GEOJSON = "application/geo+json";
    private static final String HTML = "text/html";
    private static final Pattern TIMESTAMP = Pattern.compile("\"timeStamp\":\"[^\"]*\"");
    // The container of JerseyTest tells -1 for what is longer than the buffer, a real one tells nothing
    // Vary has more here, see RequestHeadersTest
    private static final Pattern DIFFERS = Pattern.compile("(?im)^(content-length: -1|vary: .*)\n");

    private DispatcherServlet servlet;

    @Test
    public void testResponses() throws Exception {
        File file = new File(getClass().getClassLoader().getResource("hakuna_i18n/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");
        HakunaTestServletContext sc = new HakunaTestServletContext();
        new ServiceContextListener().contextInitialized(new ServletContextEvent(sc));
        servlet = new DispatcherServlet(new DispatcherConfig((FeatureServiceConfig) sc.getAttribute("hakunaService"))
                .addFilter(new Cors()));

        check("landing.txt", "GET", "/", null, JSON, null);
        check("landing-fi.txt", "GET", "/", "lang=fi", JSON, null);
        check("landing.html.txt", "GET", "/", null, HTML, null);
        check("landing-accept-fi.html.txt", "GET", "/", null, HTML, "fi");
        check("conformance.txt", "GET", "/conformance", null, JSON, null);
        check("conformance-fi.html.txt", "GET", "/conformance", "lang=fi", HTML, null);
        check("functions.txt", "GET", "/functions", null, JSON, null);
        check("collections.txt", "GET", "/collections", null, JSON, null);
        check("collections-fi.txt", "GET", "/collections", "lang=fi", JSON, null);
        check("collections.html.txt", "GET", "/collections", null, HTML, null);
        check("collection.txt", "GET", "/collections/building_part_area", null, JSON, null);
        check("collection-accept-fi.txt", "GET", "/collections/building_part_area", null, JSON, "fi");
        check("collection.html.txt", "GET", "/collections/building_part_area", null, HTML, null);
        check("collection-unknown.txt", "GET", "/collections/nope", null, JSON, null);
        check("queryables.html.txt", "GET", "/collections/building_part_area/queryables", null, HTML, null);
        check("queryables-unknown.txt", "GET", "/collections/nope/queryables", null, JSON, null);
        check("schema-accept-fi.txt", "GET", "/collections/building_part_area/schema", null, "application/schema+json", "fi");
        check("schema-unknown.txt", "GET", "/collections/nope/schema", null, "application/schema+json", null);
        check("items.txt", "GET", "/collections/fence/items", null, GEOJSON, null);
        check("items-limit.txt", "GET", "/collections/fence/items", "limit=1", GEOJSON, null);
        check("items-lang-fi.html.txt", "GET", "/collections/fence/items", "lang=fi", HTML, null);
        check("items-f-html.txt", "GET", "/collections/fence/items", "f=html", GEOJSON, null);
        check("items-unknown-collection.txt", "GET", "/collections/nope/items", null, GEOJSON, null);
        check("items-unknown-param.txt", "GET", "/collections/fence/items", "foo=bar", GEOJSON, null);
        check("items-bad-limit.txt", "GET", "/collections/fence/items", "limit=x", GEOJSON, null);
        check("items-not-acceptable.txt", "GET", "/collections/fence/items", null, "image/png", null);
        check("items-head.txt", "HEAD", "/collections/fence/items", null, GEOJSON, null);
        check("items-int.txt", "GET", "/collections/building_part_area/items", null, GEOJSON, null);
        check("item.txt", "GET", "/collections/fence/items/1", null, GEOJSON, null);
        check("item-fi.html.txt", "GET", "/collections/fence/items/1", "lang=fi", HTML, null);
        check("item-not-found.txt", "GET", "/collections/fence/items/999", null, GEOJSON, null);
        check("item-unknown-collection.txt", "GET", "/collections/nope/items/1", null, GEOJSON, null);
        check("item-unknown-param.txt", "GET", "/collections/fence/items/1", "limit=1", GEOJSON, null);
        check("multi-items.txt", "GET", "/items", "collections=fence&limit=1", GEOJSON, null);
        check("multi-items-not-acceptable.txt", "GET", "/items", "collections=fence", "image/png", null);
    }

    private void check(String name, String method, String path, String query, String accept, String acceptLanguage) throws Exception {
        Map<String, List<String>> headers = new HashMap<>();
        headers.put("Accept", List.of(accept));
        if (acceptLanguage != null) {
            headers.put("Accept-Language", List.of(acceptLanguage));
        }
        FakeHttpServletResponse response = new FakeHttpServletResponse();
        servlet.service(FakeHttpServletRequest.create(method, path, query, headers), response.proxy());
        response.complete();
        assertEquals(name, DIFFERS.matcher(golden(name)).replaceAll(""), DIFFERS.matcher(render(response)).replaceAll(""));
    }

    private static String render(FakeHttpServletResponse response) {
        StringBuilder sb = new StringBuilder();
        sb.append(response.getStatus()).append('\n');
        response.getHeaders().forEach((k, v) -> sb.append(k).append(": ").append(String.join(",", v)).append('\n'));
        sb.append('\n');
        String body = new String(response.getBody(), StandardCharsets.UTF_8);
        return sb.append(TIMESTAMP.matcher(body).replaceAll("\"timeStamp\":\"-\"")).toString();
    }

    private static String golden(String name) throws IOException {
        try (InputStream in = DispatcherContractTest.class.getResourceAsStream("/golden/contract/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

}
