package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.BeforeClass;
import org.junit.Test;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.smile.SmileMapper;

/** The properties parameter in every output format: a feature has the values chosen, under their own names, and no others */
public class PropertiesParamFormatsTest {

    private static final Map<String, String> BARN = Map.of("kind", "Barn", "floors", "2", "height", "4.5", "owner", "Aino");
    private static final Map<String, String> TOWER = Map.of("kind", "Tower", "floors", "31", "height", "99.5", "owner", "null");
    private static final String COLLECTION = "/collections/building/items?";

    /** The query, and the properties that it chooses in the order of the response */
    private static final Map<String, List<String>> QUERIES = Map.of(
            "", List.of("kind", "floors", "height", "owner"),
            "properties=floors", List.of("floors"),
            "properties=owner,kind", List.of("owner", "kind"),
            "properties=height,height,secret,none", List.of("height"),
            "properties=none", List.of());

    private static TestDispatcher dispatcher;

    @BeforeClass
    public static void start() {
        dispatcher = new TestDispatcher("hakuna_properties_param", null);
    }

    @Test
    public void testJson() throws Exception {
        for (Map.Entry<String, List<String>> query : QUERIES.entrySet()) {
            for (String format : List.of("json", "jsonfg", "smile")) {
                ObjectMapper mapper = format.equals("smile") ? new SmileMapper() : JsonMapper.shared();
                List<Map<String, String>> features = new ArrayList<>();
                for (JsonNode feature : mapper.readTree(get(COLLECTION + query.getKey(), format)).path("features")) {
                    features.add(values(feature.path("properties")));
                }
                assertEquals(format + " " + query, expected(query.getValue()), features.toString());
            }
        }
    }

    @Test
    public void testESbulk() throws Exception {
        for (Map.Entry<String, List<String>> query : QUERIES.entrySet()) {
            List<Map<String, String>> features = new ArrayList<>();
            String[] lines = text(COLLECTION + query.getKey(), "esbulk").split("\n");
            for (int i = 1; i < lines.length; i += 2) {
                ObjectNode feature = (ObjectNode) JsonMapper.shared().readTree(lines[i]);
                feature.remove(List.of("id", "geometry"));
                features.add(values(feature));
            }
            // A null is left out
            assertEquals(query.toString(), expected(query.getValue()).replaceAll(", owner=null|owner=null, ", ""), features.toString());
        }
    }

    @Test
    public void testCSV() throws Exception {
        for (String path : List.of(COLLECTION, "/items?collections=building&")) {
            for (Map.Entry<String, List<String>> query : QUERIES.entrySet()) {
                String[] lines = text(path + query.getKey(), "csv").replace("\"", "").split("\n");
                String[] header = lines[0].split(",");
                List<Map<String, String>> features = new ArrayList<>();
                for (int i = 1; i < lines.length; i++) {
                    String[] values = lines[i].split(",", -1);
                    assertEquals(lines[i], header.length, values.length);
                    assertTrue(lines[i], values[0].equals(Integer.toString(i)) && values[1].startsWith("POINT"));
                    Map<String, String> feature = new LinkedHashMap<>();
                    for (int c = 2; c < values.length; c++) {
                        feature.put(header[c], values[c].isEmpty() ? "null" : values[c]);
                    }
                    features.add(feature);
                }
                assertEquals(path + query, expected(query.getValue()), features.toString());
            }
        }
    }

    @Test
    public void testGeoPackage() throws Exception {
        for (Map.Entry<String, List<String>> query : QUERIES.entrySet()) {
            Path file = Files.createTempFile("properties", ".gpkg");
            Files.write(file, get(COLLECTION + query.getKey(), "gpkg"));
            List<Map<String, String>> features = new ArrayList<>();
            try (Connection c = DriverManager.getConnection("jdbc:sqlite:" + file);
                    ResultSet rs = c.createStatement().executeQuery("SELECT * FROM building ORDER BY 1")) {
                while (rs.next()) {
                    Map<String, String> feature = new LinkedHashMap<>();
                    // After the id and the geometry
                    for (int i = 3; i <= rs.getMetaData().getColumnCount(); i++) {
                        feature.put(rs.getMetaData().getColumnName(i), String.valueOf(rs.getString(i)));
                    }
                    features.add(feature);
                }
            } finally {
                Files.delete(file);
            }
            assertEquals(query.toString(), expected(query.getValue()), features.toString());
        }
    }

    /** The formats without a reader here: the names and texts chosen are there and the others are not */
    @Test
    public void testOthers() throws Exception {
        for (Map.Entry<String, List<String>> query : QUERIES.entrySet()) {
            for (String format : List.of("html", "fgb", "fgb-stream", "lohko", "gml")) {
                String body = text(COLLECTION + query.getKey(), format);
                for (String name : BARN.keySet()) {
                    boolean chosen = query.getValue().contains(name);
                    // In HTML a name may also be a word of the page
                    String written = switch (format) {
                    case "html" -> "<th>" + name + "</th>";
                    case "gml" -> "<" + name + ">";
                    default -> name;
                    };
                    assertEquals(format + " " + query + " " + name, chosen, body.contains(written));
                    if (name.equals("kind") || name.equals("owner")) {
                        assertEquals(format + " " + query + " " + name, chosen, body.contains(BARN.get(name)));
                    }
                }
                assertEquals(format, false, body.contains("xyzzy"));
            }
        }
    }

    private static String expected(List<String> names) {
        List<Map<String, String>> features = new ArrayList<>();
        for (Map<String, String> all : List.of(BARN, TOWER)) {
            Map<String, String> feature = new LinkedHashMap<>();
            for (String name : names) {
                feature.put(name, all.get(name));
            }
            features.add(feature);
        }
        // As text, a comparison of maps would not see the order
        return features.toString();
    }

    private static Map<String, String> values(JsonNode object) {
        Map<String, String> values = new LinkedHashMap<>();
        for (Map.Entry<String, JsonNode> p : object.properties()) {
            values.put(p.getKey(), p.getValue().isNull() ? "null" : p.getValue().asString());
        }
        return values;
    }

    private static String text(String path, String format) throws Exception {
        return new String(get(path, format), StandardCharsets.UTF_8);
    }

    private static byte[] get(String path, String format) throws Exception {
        FakeHttpServletResponse response = dispatcher.get(path + "&f=" + format, Map.of());
        assertEquals(path + " " + format, 200, response.getStatus());
        return response.getBody();
    }

}
