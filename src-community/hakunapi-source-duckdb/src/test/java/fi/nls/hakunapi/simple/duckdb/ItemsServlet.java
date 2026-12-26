package fi.nls.hakunapi.simple.duckdb;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherConfig;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherServlet;
import fi.nls.hakunapi.dispatcher.jakarta.ServiceContextListener;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletContextEvent;
import jakarta.servlet.ServletOutputStream;
import jakarta.servlet.WriteListener;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/** The whole service with the collections of a configuration, asked as a client does but without a container */
class ItemsServlet implements AutoCloseable {

    private static final String CONFIG_PATH = "hakunapi.config.path";
    static final String URL = "https://localhost/hakuna";

    record Answer(int status, String body) {
    }

    private final ServiceContextListener listener = new ServiceContextListener();
    private final ServletContextEvent context;
    private final DispatcherServlet servlet;

    ItemsServlet(Properties config) throws Exception {
        Properties all = new Properties();
        all.putAll(Map.of("$config.version", "2", "api.title", "Test", "api.version", "1.0", "api.description", "Test",
                "servers", "dev", "servers.dev.url", URL, "srid", "84,4326", "db.classes", DuckDBSimpleSource.class.getName()));
        all.putAll(config);
        Path file = Files.createTempDirectory("hakunapi").resolve("hakuna.properties");
        try (OutputStream out = Files.newOutputStream(file)) {
            all.store(out, null);
        }
        Map<String, Object> attributes = new HashMap<>();
        context = new ServletContextEvent(proxy(ServletContext.class, (proxy, method, args) -> switch (method.getName()) {
        case "getContextPath" -> "/hakuna";
        case "setAttribute" -> attributes.put((String) args[0], args[1]);
        case "getAttribute" -> attributes.get(args[0]);
        default -> null;
        }));
        System.setProperty(CONFIG_PATH, file.toString());
        try {
            listener.contextInitialized(context);
        } finally {
            System.clearProperty(CONFIG_PATH);
        }
        servlet = new DispatcherServlet(new DispatcherConfig((FeatureServiceConfig) attributes.get("hakunaService")));
    }

    /** @param path after the address of the service, with the query string */
    Answer get(String path) throws Exception {
        String[] parts = path.split("\\?", 2);
        HttpServletRequest request = proxy(HttpServletRequest.class, (proxy, method, args) -> switch (method.getName()) {
        case "getMethod" -> "GET";
        case "getRequestURI" -> "/hakuna" + parts[0];
        case "getContextPath" -> "/hakuna";
        case "getServletPath" -> "";
        case "getPathInfo" -> parts[0];
        case "getQueryString" -> parts.length > 1 ? parts[1] : null;
        case "getHeaders", "getHeaderNames" -> Collections.emptyEnumeration();
        default -> null;
        });
        ByteArrayOutputStream body = new ByteArrayOutputStream();
        int[] status = { 200 };
        HttpServletResponse response = proxy(HttpServletResponse.class, (proxy, method, args) -> switch (method.getName()) {
        case "setStatus" -> status[0] = (Integer) args[0];
        case "getHeaders", "getHeaderNames" -> List.of();
        case "containsHeader", "isCommitted" -> false;
        case "getBufferSize" -> 8192;
        case "getOutputStream" -> new Body(body);
        case "reset" -> {
            body.reset();
            yield null;
        }
        default -> null;
        });
        servlet.service(request, response);
        return new Answer(status[0], body.toString(StandardCharsets.UTF_8));
    }

    @Override
    public void close() {
        listener.contextDestroyed(context);
    }

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, handler));
    }

    private static class Body extends ServletOutputStream {

        private final OutputStream out;

        private Body(OutputStream out) {
            this.out = out;
        }

        @Override
        public boolean isReady() {
            return true;
        }

        @Override
        public void setWriteListener(WriteListener listener) {
            // Never asynchronous here
        }

        @Override
        public void write(int b) throws IOException {
            out.write(b);
        }

        @Override
        public void write(byte[] b, int off, int len) throws IOException {
            out.write(b, off, len);
        }

    }

}
