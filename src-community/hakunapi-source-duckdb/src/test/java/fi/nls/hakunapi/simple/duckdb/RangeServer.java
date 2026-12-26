package fi.nls.hakunapi.simple.duckdb;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Path;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

/** The files of a directory over HTTP, which remembers what was asked of them */
class RangeServer implements AutoCloseable {

    /** First byte and the one after the last of every GET */
    final Queue<long[]> ranges = new ConcurrentLinkedQueue<>();

    private final Path dir;
    private final HttpServer server;
    private final ExecutorService threads = Executors.newCachedThreadPool();

    RangeServer(Path dir) throws IOException {
        this.dir = dir;
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(threads);
        server.createContext("/", this::serve);
        server.start();
    }

    String getUrl(String file) {
        return "http://localhost:" + server.getAddress().getPort() + "/" + file;
    }

    @Override
    public void close() {
        server.stop(0);
        threads.shutdownNow();
    }

    private void serve(HttpExchange x) throws IOException {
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
            ranges.add(new long[] { from, to });
            byte[] bytes = new byte[(int) (to - from)];
            file.seek(from);
            file.readFully(bytes);
            x.sendResponseHeaders(range != null ? 206 : 200, bytes.length);
            x.getResponseBody().write(bytes);
        }
    }

}
