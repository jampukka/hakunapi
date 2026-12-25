package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.ProcessingException;
import jakarta.ws.rs.client.WebTarget;
import jakarta.ws.rs.core.Application;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.ext.WriterInterceptor;
import jakarta.ws.rs.ext.WriterInterceptorContext;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.glassfish.jersey.server.ResourceConfig;
import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetCollectionItemsOperation;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.GetItemsOperation;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class FailedQueryTest extends JerseyTest {

    private static volatile boolean clientGone;

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_failing/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        return ResourceConfig.forApplication(new SimpleFeaturesApplication(sc)).register(new LeavingClient());
    }

    /** One feature is read before the failure, and little enough is written that nothing has been sent */
    @Test
    public void testFailureIsNotACompleteResult() {
        for (String f : new String[] { "json", "html", "csv" }) {
            assertFailure(500, target("/collections/broken/items").queryParam("f", f).request().get());
            assertFailure(504, target("/collections/timeout/items").queryParam("f", f).request().get());
            Response overload = target("/collections/overload/items").queryParam("f", f).request().get();
            assertEquals("5", overload.getHeaderString("Retry-After"));
            assertFailure(503, overload);
        }
        // Queries already for the response headers
        assertFailure(500, target("/collections/broken/items").queryParam("f", "gpkg").request().get());
        assertFailure(500, target("/items").queryParam("collections", "broken").request().get());
        // PostgreSQL's statement_timeout, and a collection whose responses are cached
        assertFailure(504, target("/collections/cached/items").request().get());
        assertFailure(504, target("/collections/timeout/items/2").request().get());
        // It has a version, but there is nothing to keep
        assertNull(target("/collections/broken/items").request().get().getHeaderString("ETag"));

        assertEquals(500, target("/collections/broken/items").request().head().getStatus());
        assertEquals(504, target("/collections/timeout/items").request().head().getStatus());
    }

    @Test
    public void testBlankFilterIsNoFilter() {
        // Would be 400 or 500 if it was parsed, the failure is the one of the query
        assertFailure(504, target("/collections/timeout/items").queryParam("filter", "%0A%0D").request().get());
        assertFailure(504, target("/collections/timeout/items").queryParam("filter", "%20").request().get());
    }

    @Test
    public void testOnlyALeavingClientIsNotAWarning() {
        // The query fails after the first feature
        assertEquals(List.of(Level.WARN), logged(GetCollectionItemsOperation.class, target("/collections/broken/items"), false));
        assertEquals(List.of(Level.WARN), logged(GetItemsOperation.class, target("/items").queryParam("collections", "broken"), false));
        // And here the client is gone too, but it is the query that failed first
        assertEquals(List.of(Level.WARN), logged(GetCollectionItemsOperation.class, target("/collections/broken/items"), true));

        assertEquals(List.of(Level.DEBUG), logged(GetCollectionItemsOperation.class, target("/collections/working/items"), true));
        assertEquals(List.of(Level.DEBUG), logged(GetItemsOperation.class, target("/items").queryParam("collections", "working"), true));
    }

    /** The levels at which the operation logs an exception */
    private List<Level> logged(Class<?> operation, WebTarget target, boolean gone) {
        List<Level> levels = Collections.synchronizedList(new ArrayList<>());
        AbstractAppender appender = new AbstractAppender("levels", null, null, true, Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                if (event.getThrown() != null) {
                    levels.add(event.getLevel());
                }
            }
        };
        appender.start();
        Logger logger = (Logger) LogManager.getLogger(operation);
        Level level = logger.getLevel();
        logger.addAppender(appender);
        logger.setLevel(Level.DEBUG);
        clientGone = gone;
        try {
            target.request().get().close();
        } catch (ProcessingException e) {
            // The response was cut
        } finally {
            clientGone = false;
            logger.setLevel(level);
            logger.removeAppender(appender);
        }
        return levels;
    }

    /** The connection the response is written to */
    private static class LeavingClient implements WriterInterceptor {

        @Override
        public void aroundWriteTo(WriterInterceptorContext context) throws IOException {
            if (clientGone) {
                context.setOutputStream(new OutputStream() {
                    @Override
                    public void write(int b) throws IOException {
                        throw new IOException("Connection reset by peer");
                    }
                });
            }
            context.proceed();
        }
    }

    private static void assertFailure(int status, Response r) {
        assertEquals(status, r.getStatus());
        String body = r.readEntity(String.class);
        assertFalse(body, body.contains("secret"));
        assertFalse(body, body.contains("my_prop"));
    }

}
