package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletMapping;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.MappingMatch;

import org.junit.Before;
import org.junit.Test;

import fi.nls.hakunapi.core.ConformanceClass;
import fi.nls.hakunapi.dispatcher.jakarta.Dispatcher;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherConfig;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherServlet;
import fi.nls.hakunapi.dispatcher.jakarta.Exchange;
import fi.nls.hakunapi.dispatcher.jakarta.ExchangeFilter;
import fi.nls.hakunapi.dispatcher.jakarta.FeaturesExtension;
import fi.nls.hakunapi.dispatcher.jakarta.Route;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeatureServiceConfig;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;

/** A servlet that is made in code, as an application does that embeds it */
public class DispatcherServletTest {

    private DispatcherServlet servlet;

    @Before
    public void create() {
        SimpleFeatureServiceConfig service = new SimpleFeatureServiceConfig(Map.of(), List.of(), List.of());
        service.setServer(new Server().url("https://example.org/api"));
        service.setInfo(new Info().title("Embedded"));
        service.setConformanceClasses(List.of(ConformanceClass.Core));
        service.setApiExtensions(List.of(new FeaturesExtension(false) {
            @Override
            public List<Route> getRoutes(Dispatcher dispatcher) {
                return List.of(new Route("/fails/{after}", ex -> {
                    OutputStream out = ex.begin(200, "text/plain");
                    out.write(new byte[Integer.parseInt(ex.getPathParam("after"))]);
                    throw new IllegalStateException("Secret");
                }));
            }
        }));
        servlet = new DispatcherServlet(new DispatcherConfig(service).addFilter(new ExchangeFilter() {
            @Override
            public Object response(Exchange ex, Object entity) {
                ex.setHeader("X-Own", entity == null ? "none" : entity.getClass().getSimpleName());
                return entity;
            }
        }));
    }

    @Test
    public void testFilterSeesWhatIsWritten() throws Exception {
        FakeHttpServletResponse root = send("GET", "/");
        assertEquals(200, root.getStatus());
        assertEquals(List.of("Root"), root.getHeaders().get("X-Own"));

        assertEquals(200, send("GET", "/;jsessionid=1").getStatus());

        FakeHttpServletResponse post = send("POST", "/");
        assertEquals(405, post.getStatus());
        assertEquals(List.of("HEAD,GET,OPTIONS"), post.getHeaders().get("Allow"));
        assertEquals(List.of("FeaturesException"), post.getHeaders().get("X-Own"));
    }

    @Test
    public void testPathBelowTheMapping() throws Exception {
        for (String context : List.of("", "/hakuna")) {
            for (String mapping : List.of("/x", "/x/y")) {
                assertEquals("Root", serves(context, mapping, null, mapping + "/*"));
                assertEquals("Root", serves(context, mapping, "/", mapping + "/*"));
                assertEquals("ConformanceClasses", serves(context, mapping, "/conformance", mapping + "/*"));
                assertEquals("404", serves(context, mapping, "/x", mapping + "/*"));
            }
            assertEquals("Root", serves(context, "", "/", "/*"));
            assertEquals("ConformanceClasses", serves(context, "", "/conformance", "/*"));
            // Mapped to / the servlet path is all of the path
            assertEquals("Root", serves(context, "/", null, "/"));
            assertEquals("ConformanceClasses", serves(context, "/conformance", null, "/"));
            assertEquals("404", serves(context, "/x", null, "/"));
            // Mapped to one path only
            assertEquals("ConformanceClasses", serves(context, "/conformance", null, "/conformance"));
            // A filter has changed the path, but the mapping is that of the path before it
            assertEquals("ConformanceClasses", serves(context, "/x", "/conformance", "/"));
            assertEquals("ConformanceClasses", serves(context, "/conformance", null, "/x/*"));
            assertEquals("ConformanceClasses", serves(context, "", "/conformance", "/x/*"));
        }
    }

    /** What is answered, or the status of an error. The paths are as the container, or a filter after it, tells them */
    private String serves(String context, String servletPath, String pathInfo, String pattern) throws Exception {
        HttpServletRequest request = new HttpServletRequestWrapper(FakeHttpServletRequest.create("GET", "", null, Map.of())) {
            @Override
            public String getContextPath() {
                return context;
            }
            @Override
            public String getRequestURI() {
                return context + servletPath + (pathInfo == null ? "" : pathInfo);
            }
            @Override
            public String getServletPath() {
                return servletPath;
            }
            @Override
            public String getPathInfo() {
                return pathInfo;
            }
            @Override
            public HttpServletMapping getHttpServletMapping() {
                return new Mapping(pattern);
            }
        };
        FakeHttpServletResponse response = new FakeHttpServletResponse();
        servlet.service(request, response.proxy());
        response.complete();
        return response.getStatus() == 200 ? response.getHeaders().get("X-Own").get(0) : Integer.toString(response.getStatus());
    }

    @Test
    public void testFailureIsAnErrorUntilSomethingIsSent() throws Exception {
        FakeHttpServletResponse failed = new FakeHttpServletResponse();
        failed.proxy().setHeader("X-Outer", "a filter's");
        servlet.service(FakeHttpServletRequest.create("GET", "/fails/100", null, Map.of()), failed.proxy());
        assertEquals(500, failed.getStatus());
        assertEquals(List.of("a filter's"), failed.getHeaders().get("X-Outer"));
        assertEquals(List.of("application/json"), failed.getHeaders().get("Content-Type"));
        String body = new String(failed.getBody(), StandardCharsets.UTF_8);
        assertTrue(body, body.startsWith("{") && !body.contains("Secret"));

        // To the container, which cuts the connection
        ServletException cut = assertThrows(ServletException.class, () -> send("GET", "/fails/10000"));
        assertNull(cut.getCause());
    }

    private FakeHttpServletResponse send(String method, String path) throws Exception {
        FakeHttpServletResponse response = new FakeHttpServletResponse();
        servlet.service(FakeHttpServletRequest.create(method, path, null, Map.of()), response.proxy());
        response.complete();
        return response;
    }

    private record Mapping(String pattern) implements HttpServletMapping {

        @Override
        public String getPattern() {
            return pattern;
        }

        @Override
        public String getMatchValue() {
            throw new UnsupportedOperationException();
        }

        @Override
        public String getServletName() {
            throw new UnsupportedOperationException();
        }

        @Override
        public MappingMatch getMappingMatch() {
            throw new UnsupportedOperationException();
        }

    }

}
