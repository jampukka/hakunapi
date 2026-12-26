package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assume.assumeFalse;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;
import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.GeometryFactory;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBLibrary;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBTestLibrary;

/**
 * What is fetched of a remote file: the bytes asked from a local HTTP server, by the columns they belong to. Each
 * query is the first one of a source of its own, so nothing of the file is in DuckDB's cache but the footer.
 */
public class DuckDBRemoteReadTest {

    private static final int GROUPS = 12;
    private static final int GROUP_ROWS = 2048;
    private static final int ROWS = GROUPS * GROUP_ROWS;

    /** The bytes of a column in a row group */
    private record Chunk(int group, String column, long from, long to) {
    }

    private static DuckDBLibrary lib;
    private static Path dir;
    private static HttpServer server;
    private static ExecutorService threads;
    private static final ConcurrentLinkedQueue<long[]> RANGES = new ConcurrentLinkedQueue<>();

    @BeforeClass
    public static void setup() throws Exception {
        lib = DuckDBTestLibrary.loadOrSkip();
        dir = Files.createTempDirectory("duckdb-remote");
        // "big" is not asked for in any test. It is wider than the gap over which two columns are fetched as one
        String columns = " AS id, 'n' || i % 4 AS kind, md5(i::VARCHAR) AS code, ST_Point(i % 100, i // 100) AS geom,"
                + " repeat(md5((i * 3)::VARCHAR) || md5((i * 5)::VARCHAR), 4) || md5((i * 7)::VARCHAR) AS big,"
                + " (SELECT string_agg(md5((i * 31 + j)::VARCHAR), '') FROM range(8) s(j)) AS big2"
                + " FROM range(" + ROWS + ") t(i) ORDER BY i";
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of()); DuckDBConnection c = db.connect()) {
            String to = "' (FORMAT parquet, ROW_GROUP_SIZE " + GROUP_ROWS + ")";
            c.execute("COPY (SELECT i" + columns + ") TO '" + dir.resolve("ordered.parquet") + to);
            // The ids of every row group are all over
            c.execute("COPY (SELECT (i * 7919) % " + ROWS + columns + ") TO '" + dir.resolve("mixed.parquet") + to);
        }
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        threads = Executors.newCachedThreadPool();
        server.setExecutor(threads);
        server.createContext("/", DuckDBRemoteReadTest::serve);
        server.start();
    }

    @AfterClass
    public static void teardown() {
        if (server != null) {
            server.stop(0);
            threads.shutdownNow();
        }
    }

    private static void serve(HttpExchange x) throws IOException {
        try (x; RandomAccessFile file = new RandomAccessFile(
                dir.resolve(x.getRequestURI().getPath().substring(1)).toFile(), "r")) {
            long size = file.length();
            x.getResponseHeaders().set("Accept-Ranges", "bytes");
            x.getResponseHeaders().set("ETag", "\"" + size + "\"");
            if ("HEAD".equals(x.getRequestMethod())) {
                x.getResponseHeaders().set("Content-Length", Long.toString(size));
                x.sendResponseHeaders(200, -1);
                return;
            }
            String range = x.getRequestHeaders().getFirst("Range");
            long from = 0;
            long to = size;
            if (range != null) {
                String[] ends = range.substring("bytes=".length()).split("-", -1);
                from = ends[0].isEmpty() ? size - Long.parseLong(ends[1]) : Long.parseLong(ends[0]);
                to = ends[0].isEmpty() || ends[1].isEmpty() ? size : Math.min(size, Long.parseLong(ends[1]) + 1);
                x.getResponseHeaders().set("Content-Range", "bytes " + from + "-" + (to - 1) + "/" + size);
            }
            RANGES.add(new long[] { from, to });
            byte[] bytes = new byte[(int) (to - from)];
            file.seek(from);
            file.readFully(bytes);
            x.sendResponseHeaders(range != null ? 206 : 200, bytes.length);
            x.getResponseBody().write(bytes);
        }
    }

    @Test
    public void testColumnsNotAskedForAreNotFetched() throws Exception {
        // The geometry too is read without its neighbours
        Fetched all = fetch("mixed", List.of(), 0, ROWS);
        assertEquals(ROWS, all.rows.size());
        assertEquals(1, all.part("geom"), 0);
        assertTrue("big " + all.part("big"), all.part("big") < 0.2);
        assertTrue("big2 " + all.part("big2"), all.part("big2") < 0.2);
    }

    @Test
    public void testFeatureById() throws Exception {
        // A request for one feature sets no limit
        Fetched one = fetch("mixed", List.of("id=1234"), 0, new GetFeatureRequest().getLimit());
        assertEquals(1, one.rows.size());
        assertEquals(1, one.part("id"), 0);
        assertEquals(1, one.rowGroups("code"));
        assertEquals(1, one.rowGroups("geom"));
    }

    @Test
    public void testFewMatches() throws Exception {
        Fetched one = fetch("mixed", List.of("code=" + "c4ca4238a0b923820dcc509a6f75849b"), 0, 10);
        assertEquals(1, one.rows.size());
        assertEquals(1, one.part("code"), 0);
        assertEquals(1, one.rowGroups("geom"));
    }

    @Test
    public void testManyMatches() throws Exception {
        assumeColumnGap();
        // Each row group has a match, so no reason to go through them twice
        Fetched many = fetch("mixed", List.of("kind=n1"), 0, 1000);
        assertEquals(1001, many.rows.size());
        assertTrue("requests " + many.requests, many.requests <= 2 * GROUPS);
    }

    @Test
    public void testPageOfOrderedFile() throws Exception {
        Fetched first = fetch("ordered", List.of(), 0, 100);
        assertEquals(101, first.rows.size());
        assertEquals("code", 1.0 / GROUPS, first.part("code"), 0.05);
        // From the middle of a row group, which has the page but is not known to
        Fetched next = fetch("ordered", List.of("id>=5000"), 0, 100);
        assertTrue(next.rows.get(0), next.rows.get(0).startsWith("5000 "));
        assertEquals("code", 2.0 / GROUPS, next.part("code"), 0.05);
        Fetched skipped = fetch("ordered", List.of(), 3000, 100);
        assertTrue(skipped.rows.get(0), skipped.rows.get(0).startsWith("3000 "));
        assertEquals("code", 2.0 / GROUPS, skipped.part("code"), 0.05);
    }

    /** "code" is between the two columns that are read: it is fetched along, or left out with a request more */
    @Test
    public void testColumnGap() throws Exception {
        assumeColumnGap();
        int joined = requestsOfIdAndGeometry(null);
        int apart = requestsOfIdAndGeometry("0");
        assertTrue(joined + " and " + apart, joined <= GROUPS + 1 && apart >= 2 * GROUPS);
    }

    /** DuckDB 1.x fetches each column with a request of its own */
    private static void assumeColumnGap() throws Exception {
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of()); DuckDBConnection c = db.connect()) {
            assumeFalse(c.queryStrings("SELECT name FROM duckdb_settings() WHERE name = 'parquet_prefetch_column_gap'").isEmpty());
        }
    }

    private static int requestsOfIdAndGeometry(String gap) throws Exception {
        Properties props = properties("mixed", true);
        if (gap != null) {
            props.put("duckdb.parquet_prefetch_column_gap", gap);
        }
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            FeatureType ft = DuckDBQueryTest.readCollection(source, new HakunaConfigParser(props), "c");
            RANGES.clear();
            GetFeatureCollection col = new GetFeatureCollection(ft);
            col.setProperties(List.of(ft.getId(), ft.getGeom()));
            GetFeatureRequest request = new GetFeatureRequest();
            request.setSRID(4326);
            request.setLimit(LimitParam.UNLIMITED);
            int rows = 0;
            try (FeatureStream fs = ft.getFeatureProducer().getFeatures(request, col)) {
                while (fs.hasNext()) {
                    fs.next();
                    rows++;
                }
            }
            assertEquals(ROWS, rows);
            return RANGES.size();
        }
    }

    @Test
    public void testSameRowsAsLocally() throws Exception {
        for (String file : List.of("mixed", "ordered")) {
            try (DuckDBSimpleSource remote = new DuckDBSimpleSource(); DuckDBSimpleSource local = new DuckDBSimpleSource()) {
                FeatureType a = open(remote, file, true);
                FeatureType b = open(local, file, false);
                for (List<String> filters : List.of(List.<String>of(), List.of("id>=" + (ROWS - 50)), List.of("id>=" + ROWS),
                        List.of("kind=n1"), List.of("kind=n1", "id>=700"), List.of("kind=none"), List.of("bbox"),
                        List.of("bbox", "kind=n2"), List.of("code=c4ca4238a0b923820dcc509a6f75849b"),
                        List.of("code=c4ca4238a0b923820dcc509a6f75849b", "bbox"))) {
                    for (boolean ascending : new boolean[] { true, false }) {
                        for (int offset : new int[] { 0, 100, 2047, 6000, ROWS - 3, ROWS }) {
                            for (int limit : new int[] { 1, 100, 3000 }) {
                                String query = file + " " + filters + " " + ascending + " " + offset + " " + limit;
                                assertEquals(query, rows(b, filters, ascending, offset, limit),
                                        rows(a, filters, ascending, offset, limit));
                            }
                        }
                    }
                }
                assertEquals(rows(b, List.of("id=77"), true, 0, LimitParam.UNLIMITED),
                        rows(a, List.of("id=77"), true, 0, LimitParam.UNLIMITED));
                assertTrue(rows(a, List.of("id=" + ROWS), true, 0, LimitParam.UNLIMITED).isEmpty());
            }
        }
    }

    @Test
    public void testPageIsNotBoundedWhenFilesMayChange() throws Exception {
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            Properties props = properties("ordered", true);
            props.remove("duckdb.enable_http_metadata_cache");
            SQLFeatureType ft = (SQLFeatureType) new HakunaConfigParser(props)
                    .readCollection(null, Map.of(source.getType(), source), "c");
            assertEquals(null, ft.getStatistics().getPageBound(ft.getId(), List.of(),
                    List.of(new OrderBy(ft.getId(), true)), 10));
        }
    }

    /** The rows of a query and what was fetched for it */
    private record Fetched(List<String> rows, int requests, List<Chunk> chunks, List<long[]> ranges) {

        /**
         * In how many row groups a column was fetched. DuckDB rounds a read to full blocks, so an edge of a
         * column comes with its neighbour: less than half of it is not a read of it.
         */
        long rowGroups(String column) {
            return chunks.stream()
                    .filter(it -> it.column().equals(column))
                    .filter(it -> overlap(it, ranges) * 2 > it.to() - it.from())
                    .count();
        }

        /** How large a part of a column was fetched */
        double part(String column) {
            long all = 0;
            long fetched = 0;
            for (Chunk chunk : chunks) {
                if (chunk.column().equals(column)) {
                    all += chunk.to() - chunk.from();
                    fetched += overlap(chunk, ranges);
                }
            }
            assertFalse(column, all == 0);
            return (double) fetched / all;
        }
    }

    private static long overlap(Chunk chunk, List<long[]> ranges) {
        return ranges.stream()
                .mapToLong(it -> Math.max(0, Math.min(chunk.to(), it[1]) - Math.max(chunk.from(), it[0])))
                .sum();
    }

    private static Fetched fetch(String file, List<String> filters, int offset, int limit) throws Exception {
        try (DuckDBSimpleSource source = new DuckDBSimpleSource()) {
            FeatureType ft = open(source, file, true);
            RANGES.clear();
            List<String> rows = rows(ft, filters, true, offset, limit);
            List<long[]> ranges = new ArrayList<>(RANGES);
            return new Fetched(rows, ranges.size(), chunks(file), ranges);
        }
    }

    private static List<Chunk> chunks(String file) throws Exception {
        List<Chunk> chunks = new ArrayList<>();
        try (DuckDBDatabase db = new DuckDBDatabase(lib, Map.of()); DuckDBConnection c = db.connect()) {
            for (String[] row : c.queryStrings("SELECT row_group_id::VARCHAR, path_in_schema,"
                    + " least(data_page_offset, coalesce(dictionary_page_offset, data_page_offset))::VARCHAR,"
                    + " total_compressed_size::VARCHAR FROM parquet_metadata('" + dir.resolve(file + ".parquet") + "')")) {
                long from = Long.parseLong(row[2]);
                chunks.add(new Chunk(Integer.parseInt(row[0]), row[1], from, from + Long.parseLong(row[3])));
            }
        }
        return chunks;
    }

    private static Properties properties(String file, boolean remote) {
        Properties props = new Properties();
        props.put("duckdb.enable_http_metadata_cache", "true");
        props.put("duckdb.threads", "2");
        props.put("collections.c.srid", "4326");
        props.put("collections.c.table", remote
                ? "http://localhost:" + server.getAddress().getPort() + "/" + file + ".parquet"
                : dir.resolve(file + ".parquet").toString());
        props.put("collections.c.id.mapping", "id");
        props.put("collections.c.geometry.mapping", "geom");
        props.put("collections.c.geometry.type", "POINT");
        props.put("collections.c.srid.storage", "4326");
        props.put("collections.c.properties", "kind,code");
        return props;
    }

    private static FeatureType open(DuckDBSimpleSource source, String file, boolean remote) throws Exception {
        return DuckDBQueryTest.readCollection(source, new HakunaConfigParser(properties(file, remote)), "c");
    }

    private static List<String> rows(FeatureType ft, List<String> filters, boolean ascending, int offset, int limit)
            throws Exception {
        GetFeatureCollection col = new GetFeatureCollection(ft);
        List<HakunaProperty> properties = new ArrayList<>(List.of(ft.getId(), ft.getGeom()));
        properties.addAll(ft.getProperties());
        col.setProperties(properties);
        // The order of a page is that of the collection, in which the id is not the same object
        HakunaProperty order = ft.getDefaultOrderBy().get(0).getProperty();
        col.setOrderBy(List.of(new OrderBy(order, ascending)));
        for (String filter : filters) {
            if (filter.equals("bbox")) {
                col.addFilter(Filter.intersects(ft.getGeom(), new GeometryFactory().toGeometry(new Envelope(0, 70, 0, 50))));
            } else if (filter.startsWith("id>=")) {
                col.addFilter(Filter.greaterThanOrEqualTo(order, filter.substring(4)));
            } else {
                String[] parts = filter.split("=");
                col.addFilter(Filter.equalTo(properties.stream()
                        .filter(it -> it.getName().equals(parts[0])).findFirst().get(), parts[1]));
            }
        }
        GetFeatureRequest request = new GetFeatureRequest();
        request.setSRID(4326);
        request.setLimit(limit);
        request.setOffset(offset);
        List<String> rows = new ArrayList<>();
        try (FeatureStream fs = ft.getFeatureProducer().getFeatures(request, col)) {
            while (fs.hasNext()) {
                ValueProvider v = fs.next();
                rows.add(v.getObject(0) + " " + v.getHakunaGeometry(1).toJTSGeometry() + " " + v.getString(2) + " "
                        + v.getString(3));
            }
        }
        return rows;
    }

}
