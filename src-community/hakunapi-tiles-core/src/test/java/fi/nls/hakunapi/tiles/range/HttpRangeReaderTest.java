package fi.nls.hakunapi.tiles.range;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.Test;

import com.sun.net.httpserver.HttpServer;

public class HttpRangeReaderTest {

    private static final long WHOLE_FILE = 1L << 28;

    @Test
    public void anAnswerLargerThanTheRangeIsNotReadIntoMemory() throws Exception {
        AtomicLong sent = new AtomicLong();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/range", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(206, 4);
                exchange.getResponseBody().write(new byte[] { 1, 2, 3, 4 });
            }
        });
        server.createContext("/missing", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(404, -1);
            }
        });
        for (int status : new int[] { 200, 206 }) {
            server.createContext("/whole" + status, exchange -> {
                try (exchange) {
                    exchange.sendResponseHeaders(status, WHOLE_FILE);
                    OutputStream out = exchange.getResponseBody();
                    byte[] block = new byte[1 << 16];
                    for (long n = 0; n < WHOLE_FILE; n += block.length) {
                        out.write(block);
                        sent.addAndGet(block.length);
                    }
                }
            });
        }
        server.start();
        String base = "http://localhost:" + server.getAddress().getPort();
        try {
            try (HttpRangeReader reader = new HttpRangeReader(URI.create(base + "/range"))) {
                assertArrayEquals(new byte[] { 1, 2, 3, 4 }, reader.readRange(0, 4));
                assertThrows(IOException.class, () -> reader.readRange(0, 5));
            }
            try (HttpRangeReader reader = new HttpRangeReader(URI.create(base + "/missing"))) {
                IOException e = assertThrows(IOException.class, () -> reader.readRange(0, 4));
                assertTrue(e.getMessage().contains("HTTP 404"));
            }
            for (int status : new int[] { 200, 206 }) {
                sent.set(0);
                try (HttpRangeReader reader = new HttpRangeReader(URI.create(base + "/whole" + status))) {
                    assertThrows(IOException.class, () -> reader.readRange(0, 4));
                }
                assertTrue(sent.get() < WHOLE_FILE / 2);
            }
        } finally {
            server.stop(0);
        }
    }

    @Test(timeout = 20_000)
    public void aServerThatStopsInTheMiddleOfTheBodyIsNotWaitedFor() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(206, 10);
                exchange.getResponseBody().write(new byte[] { 1, 2, 3 });
                exchange.getResponseBody().flush();
                done.await(15, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                // Ignore
            }
        });
        server.start();
        try (HttpRangeReader reader = new HttpRangeReader(URI.create("http://localhost:" + server.getAddress().getPort()),
                Duration.ofMillis(500))) {
            assertThrows(HttpTimeoutException.class, () -> reader.readRange(0, 10));
        } finally {
            done.countDown();
            server.stop(0);
        }
    }

}
