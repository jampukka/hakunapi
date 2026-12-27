package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import fi.nls.hakunapi.simple.duckdb.ItemsServlet.Answer;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBLibrary;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBTestLibrary;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** paging=file by the requests of a client: the same file by its rows, by its ids and from a remote server */
public class PagingByFileTest {

    private static final int GROUPS = 3;
    private static final int GROUP_ROWS = 2048;
    private static final int ROWS = GROUPS * GROUP_ROWS;
    private static final String BBOX = "bbox=10,5,30,70";
    private static final String FILTER = "filter=" + encode("kind='n1'");

    /** Row groups of the file of a map, side by side from west to east, each a degree wide */
    private static final int MAP_GROUPS = 12;

    private static DuckDBLibrary lib;
    private static long largeSize;
    private static long mapSize;
    private static RangeServer server;
    private static ItemsServlet servlet;

    @BeforeClass
    public static void setup() throws Exception {
        lib = DuckDBTestLibrary.loadOrSkip();
        Path dir = Files.createTempDirectory("duckdb-paging");
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of()); DuckDBConnection c = db.connect()) {
            c.execute("LOAD spatial");
            c.execute("COPY (SELECT " + id("i") + " AS id, 'n' || i % 4 AS kind, i AS place,"
                    + " CASE WHEN i % 10 = 3 THEN NULL WHEN i % 10 = 4 THEN ST_GeomFromText('POINT EMPTY')"
                    + " ELSE ST_Point(i % 80, i // 80) END AS geom"
                    + " FROM range(" + ROWS + ") t(i) ORDER BY i) TO '" + dir.resolve("a.parquet")
                    + "' (FORMAT parquet, ROW_GROUP_SIZE " + GROUP_ROWS + ")");
            c.execute("COPY (SELECT i AS id, ST_Point(1, 2) AS geom,"
                    + " (SELECT string_agg(md5((i * 80 + j)::VARCHAR), '') FROM range(80) s(j)) AS big"
                    + " FROM range(" + ROWS + ") t(i) ORDER BY i) TO '" + dir.resolve("large.parquet")
                    + "' (FORMAT parquet, ROW_GROUP_SIZE " + GROUP_ROWS + ")");
            c.execute("COPY (SELECT i AS id, 'n' || i % 4 AS kind, i AS place, ST_Point(x, 60) AS geom,"
                    + " {'xmin': x, 'ymin': 60.0, 'xmax': x, 'ymax': 60.0} AS bbox,"
                    + " (SELECT string_agg(md5((i * 20 + j)::VARCHAR), '') FROM range(20) s(j)) AS big"
                    + " FROM (SELECT i, 20 + i / " + GROUP_ROWS + ".0 AS x FROM range(" + MAP_GROUPS * GROUP_ROWS + ") t(i))"
                    + " ORDER BY i) TO '" + dir.resolve("map.parquet")
                    + "' (FORMAT parquet, ROW_GROUP_SIZE " + GROUP_ROWS + ")");
        }
        largeSize = Files.size(dir.resolve("large.parquet"));
        mapSize = Files.size(dir.resolve("map.parquet"));
        server = new RangeServer(dir);
        Properties config = new Properties();
        config.put("collections", "byfile,byid,remote,byplace,bycursor");
        config.put("duckdb.enable_http_metadata_cache", "true");
        config.put("duckdb.threads", "2");
        collection(config, "byfile", dir.resolve("a.parquet").toString());
        collection(config, "byid", dir.resolve("a.parquet").toString());
        collection(config, "remote", server.getUrl("a.parquet"));
        collection(config, "byplace", dir.resolve("a.parquet").toString());
        config.put("collections.byplace.pagination", "place");
        collection(config, "bycursor", dir.resolve("a.parquet").toString());
        config.remove("collections.bycursor.pagination.strategy");
        config.put("collections.bycursor.paging", "file");
        config.put("collections.byfile.paging", "file");
        config.put("collections.remote.paging", "file");
        servlet = new ItemsServlet(config);
    }

    @AfterClass
    public static void teardown() {
        if (servlet != null) {
            servlet.close();
            server.close();
        }
    }

    private static void collection(Properties config, String name, String table) {
        String p = "collections." + name + ".";
        config.put(p + "table", table);
        config.put(p + "srid", "84,4326");
        config.put(p + "srid.storage", "84");
        config.put(p + "id.mapping", "id");
        config.put(p + "geometry.mapping", "geom");
        config.put(p + "geometry.type", "POINT");
        config.put(p + "properties", "kind,place");
        config.put(p + "parameters", "kind");
        config.put(p + "pagination.strategy", "hybrid");
    }

    /** The id of the row i: in an order of their own, and a number */
    private static String id(String i) {
        return "(" + i + " * 5 + 3) % " + ROWS;
    }

    private static int id(int i) {
        return (i * 5 + 3) % ROWS;
    }

    @Test
    public void testEveryRowOnceInTheOrderOfTheFile() throws Exception {
        List<String> all = IntStream.range(0, ROWS).mapToObj(it -> Integer.toString(id(it))).toList();
        // The border of a row group in the middle, at the end of a page, and the last page full or not
        for (int limit : new int[] { 97, 1000, GROUP_ROWS, ROWS / 2, ROWS - 1, ROWS, 10_000 }) {
            assertEquals("limit " + limit, all, walk("byfile", "limit=" + limit));
        }
        assertEquals(all, walk("remote", "limit=1000"));
        // It is not the order of the id
        assertNotEquals(all, walk("byid", "limit=1000"));
        assertEquals(new HashSet<>(all), new HashSet<>(walk("byid", "limit=1000")));
        // The same order by a property, whose cursor is not the id
        assertEquals(all, walk("byplace", "limit=1000"));
    }

    @Test
    public void testEveryRowOnceWithFilters() throws Exception {
        for (String query : List.of(BBOX, FILTER, "kind=n2", BBOX + "&" + FILTER, FILTER + "&properties=kind", BBOX + "&properties=")) {
            List<String> expected = walk("byid", query + "&limit=10000");
            assertTrue(query + " " + expected.size(), expected.size() > 100);
            for (String name : List.of("byfile", "remote")) {
                List<String> rows = walk(name, query + "&limit=10000");
                assertEquals(query, expected, rows.stream().sorted(Comparator.comparingInt(Integer::parseInt)).toList());
                for (int limit : new int[] { 7 * 13, expected.size() / 2, expected.size() }) {
                    assertEquals(name + " " + query + " " + limit, rows, walk(name, query + "&limit=" + limit));
                }
            }
        }
        String narrow = "bbox=10,24,20,27";
        assertEquals(walk("byfile", narrow + "&limit=10000"), walk("byfile", narrow + "&limit=1"));
    }

    @Test
    public void testOffset() throws Exception {
        for (String name : List.of("byfile", "remote")) {
            assertEquals(400, servlet.get("/collections/" + name + "/items?offset=4294967295").status());
            for (int offset : new int[] { 0, 2047, 5500, ROWS }) {
                List<String> expected = IntStream.range(offset, Math.min(ROWS, offset + 50)).mapToObj(it -> Integer.toString(id(it))).toList();
                assertEquals(expected, ids(items(name, "limit=50&offset=" + offset)));
                assertEquals(walk(name, FILTER + "&limit=10000").stream().skip(offset).limit(50).toList(),
                        ids(items(name, FILTER + "&limit=50&offset=" + offset)));
            }
        }
    }

    /** pagination.strategy=hybrid: from the beginning the pages go on by the row number, from an offset by the offset */
    @Test
    public void testHybrid() throws Exception {
        for (String name : List.of("byfile", "remote")) {
            for (String query : List.of("", BBOX + "&", FILTER + "&", BBOX + "&" + FILTER + "&properties=place&")) {
                List<String> all = walk(name, query + "limit=10000");
                int limit = all.size() / 5;
                String first = next(items(name, query + "limit=" + limit));
                assertEquals(all.get(limit), Integer.toString(id((int) rowOf(first))));
                assertEquals(all.subList(limit, all.size()), walk(first));
                // In the first row group, over a border of two, in the middle and on the last page
                for (int offset : new int[] { 1, all.size() / 3, all.size() / 2 + 1, all.size() - 5 }) {
                    String page = query + "limit=" + limit + "&offset=" + offset;
                    assertEquals(name + " " + page, all.subList(offset, all.size()), walk(name, page));
                    String next = next(items(name, page));
                    assertEquals(page, offset + limit < all.size(), next != null && next.contains("offset=" + (offset + limit)));
                }
                // A row number is not moved by an offset
                assertEquals(walk(first), walk(first + "&offset=" + limit));
            }
        }
        // Without hybrid there is no offset, and the links are the same
        assertEquals(400, servlet.get("/collections/bycursor/items?offset=5").status());
        assertEquals(walk("byfile", FILTER + "&limit=500"), walk("bycursor", FILTER + "&limit=500"));
        assertEquals(rowOf(next(items("byfile", "limit=500"))), rowOf(next(items("bycursor", "limit=500"))));
    }

    /** The row number in a next link */
    private static long rowOf(String next) {
        String cursor = URLDecoder.decode(next.replaceAll(".*[?&]next=([^&]*).*", "$1"), StandardCharsets.UTF_8);
        String[] parts = new String(Base64.getDecoder().decode(cursor), StandardCharsets.UTF_8).split(":");
        assertEquals("-1", parts[0]);
        return Long.parseLong(parts[1]);
    }

    @Test
    public void testSortbyAndLinksOfTheIdOrder() throws Exception {
        List<String> byId = walk("byid", "limit=1000");
        assertEquals(byId, walk("byfile", "limit=1000&sortby=id"));
        assertTrue(next(items("byfile", "limit=1000&sortby=id")).contains("sortby=id"));
        // A link from before the setting goes on by the id, with or without properties
        for (String query : List.of("limit=1000", "limit=1000&properties=kind")) {
            String old = next(items("byid", query)).replace("/byid/", "/byfile/");
            assertEquals(byId.subList(1000, ROWS), walk(old));
        }
        // One of the rows is not taken for an id after the setting is gone
        String row = next(items("byfile", "limit=1000"));
        assertEquals(400, servlet.get(row.replace("/byfile/", "/byid/")).status());
        for (String cursor : List.of("-1:x", "-1:", "-2:5", "0:x", "5")) {
            String next = encode(Base64.getEncoder().encodeToString(cursor.getBytes(StandardCharsets.UTF_8)));
            assertEquals(cursor, 400, servlet.get("/collections/byfile/items?next=" + next).status());
        }
    }

    @Test
    public void testManyCollectionsAndSingleItem() throws Exception {
        for (String collections : List.of("byid,byfile", "byfile,byid", "byplace,byfile")) {
            List<String> expected = new ArrayList<>();
            for (String name : collections.split(",")) {
                expected.addAll(walk(name, "limit=10000"));
            }
            assertEquals(expected, walk("/items?limit=1000&collections=" + collections));
        }
        for (String name : List.of("byfile", "remote")) {
            assertTrue(servlet.get("/collections/" + name + "/items/" + id(4000)).body().contains("\"place\":4000"));
        }
    }

    @Test
    public void testOnlyTheRowGroupOfThePageIsFetched() throws Exception {
        // The first page does not fetch what is after it, nor the last one what is before it
        for (int offset : new int[] { 5, ROWS - 200 }) {
            Properties config = new Properties();
            config.put("collections", "remote");
            config.put("duckdb.enable_http_metadata_cache", "true");
            collection(config, "remote", server.getUrl("large.parquet"));
            config.put("collections.remote.properties", "big");
            config.remove("collections.remote.parameters");
            config.put("collections.remote.paging", "file");
            try (ItemsServlet cold = new ItemsServlet(config)) {
                server.ranges.clear();
                Answer answer = cold.get("/collections/remote/items?limit=100&offset=" + offset);
                assertEquals(100, ids(JsonMapper.shared().readTree(answer.body())).size());
                long bytes = server.ranges.stream().mapToLong(it -> it[1] - it[0]).sum();
                assertTrue(offset + ": " + bytes + " of " + largeSize, bytes > largeSize / 10 && bytes < largeSize / 2);
            }
        }
    }

    /** What a map asks most: one query when the bbox hits few row groups, the rows first when it hits many */
    @Test
    public void testFewRowGroupsOfABboxAreReadAtOnce() throws Exception {
        // The last is between two points
        for (String query : List.of("bbox=22.1,59,22.4,61&limit=100", "bbox=22.1,59,22.4,61&limit=10000",
                "bbox=22.1,59,23.4,61&limit=10000", "bbox=22.1,59,22.4,61&limit=10000&kind=n1",
                "bbox=22.10001,59,22.10002,61&limit=100")) {
            long[] byId = fetched("id", query);
            long[] byFile = fetched("file", query);
            assertEquals(query, byId[0], byFile[0]);
            assertTrue(query + ": requests " + byFile[1] + " and " + byId[1], byFile[1] <= byId[1]);
            assertTrue(query + ": bytes " + byFile[2] + " and " + byId[2], byFile[2] <= byId[2] * 1.05);
        }
        long[] all = fetched("file", "bbox=19,59,40,61&limit=100");
        assertEquals(100, all[0]);
        // How many row groups the search has begun to fetch before it has its rows is a matter of timing
        assertTrue("bytes " + all[2] + " of " + mapSize, all[2] < mapSize / 3);
    }

    /** Items, requests and bytes of a query to a service that has read nothing before it */
    private static long[] fetched(String paging, String query) throws Exception {
        Properties config = new Properties();
        config.put("collections", "map");
        config.put("duckdb.enable_http_metadata_cache", "true");
        config.put("duckdb.threads", "2");
        collection(config, "map", server.getUrl("map.parquet"));
        config.put("collections.map.geometry.bbox", "bbox");
        config.put("collections.map.properties", "kind,place,big");
        config.put("collections.map.paging", paging);
        try (ItemsServlet map = new ItemsServlet(config)) {
            server.ranges.clear();
            int items = JsonMapper.shared().readTree(map.get("/collections/map/items?" + query).body()).get("features").size();
            return new long[] { items, server.ranges.size(), server.ranges.stream().mapToLong(it -> it[1] - it[0]).sum() };
        }
    }

    @Test
    public void testConfigurationsThatCannotBePagedByFile() throws Exception {
        for (String[] setting : new String[][] { { "paging", "rows" }, { "pagination", "kind" }, { "table", "*.parquet" } }) {
            Properties config = new Properties();
            config.put("collections", "a");
            String file = Files.createTempDirectory("duckdb-paging").resolve("a.parquet").toString();
            try (DuckDBDatabase db = new DuckDBDatabase(DuckDBTestLibrary.loadOrSkip(), Map.of()); DuckDBConnection c = db.connect()) {
                c.execute("COPY (SELECT 1 AS id, 'a' AS kind, 2 AS place, ST_Point(1, 2) AS geom) TO '" + file + "' (FORMAT parquet)");
            }
            collection(config, "a", file);
            config.put("collections.a.paging", "file");
            config.put("collections.a." + setting[0], setting[0].equals("table") ? file.replace("a.parquet", setting[1]) : setting[1]);
            String message = assertThrows(IllegalArgumentException.class, () -> new ItemsServlet(config)).getMessage();
            assertTrue(message, message.contains("collections.a.paging"));
        }
    }

    private static String encode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static JsonNode items(String collection, String query) throws Exception {
        return json("/collections/" + collection + "/items?" + query);
    }

    private static JsonNode json(String path) throws Exception {
        Answer answer = servlet.get(path);
        assertEquals(path + " " + answer.body(), 200, answer.status());
        return JsonMapper.shared().readTree(answer.body());
    }

    private static List<String> walk(String collection, String query) throws Exception {
        return walk("/collections/" + collection + "/items?" + query);
    }

    /** The ids of a page and of those after it */
    private static List<String> walk(String path) throws Exception {
        List<String> ids = new ArrayList<>();
        while (path != null) {
            JsonNode items = json(path);
            List<String> page = ids(items);
            assertTrue("An empty page after others", ids.isEmpty() || !page.isEmpty());
            ids.addAll(page);
            path = next(items);
        }
        return ids;
    }

    private static List<String> ids(JsonNode items) {
        // With many collections an id has that of its collection in it
        return items.path("features").valueStream()
                .map(it -> it.path("id").asString())
                .collect(Collectors.toList());
    }

    private static String next(JsonNode items) {
        return items.path("links").valueStream()
                .filter(it -> "next".equals(it.path("rel").asString()))
                .map(it -> it.path("href").asString().substring(ItemsServlet.URL.length()))
                .findFirst()
                .orElse(null);
    }

}
