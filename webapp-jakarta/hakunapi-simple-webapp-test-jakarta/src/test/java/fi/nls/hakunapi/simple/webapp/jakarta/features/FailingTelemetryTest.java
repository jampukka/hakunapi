package fi.nls.hakunapi.simple.webapp.jakarta.features;

import static org.junit.Assert.assertEquals;

import java.io.File;
import java.lang.reflect.Proxy;

import jakarta.servlet.ServletContextEvent;
import jakarta.ws.rs.core.Application;

import org.glassfish.jersey.test.JerseyTest;
import org.junit.Test;

import fi.nls.hakunapi.core.telemetry.RequestTelemetry;
import fi.nls.hakunapi.core.telemetry.ServiceTelemetry;
import fi.nls.hakunapi.core.telemetry.TelemetrySpan;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeatureServiceConfig;
import fi.nls.hakunapi.simple.webapp.jakarta.SimpleFeaturesApplication;

public class FailingTelemetryTest extends JerseyTest {

    private SimpleFeatureServiceConfig service;

    @Override
    protected Application configure() {
        File file = new File(getClass().getClassLoader().getResource("hakuna_etag/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");

        HakunaTestServletContext sc = new HakunaTestServletContext();
        new HakunaContextListener().contextInitialized(new ServletContextEvent(sc));
        service = (SimpleFeatureServiceConfig) sc.getAttribute("hakunaService");
        return new SimpleFeaturesApplication(sc);
    }

    /** A failure when the span is opened, and one of everything that is done to an open span */
    @Test
    public void testSingleFeatureDoesNotDependOnTelemetry() {
        String expected = target("/collections/plain/items/1").request().get(String.class);
        for (RequestTelemetry failing : new RequestTelemetry[] { null, () -> failing(TelemetrySpan.class) }) {
            service.setTelemetry((ServiceTelemetry) Proxy.newProxyInstance(getClass().getClassLoader(),
                    new Class<?>[] { ServiceTelemetry.class }, (proxy, method, args) -> {
                        if (method.getName().equals("forRequest") && failing != null) {
                            return failing;
                        }
                        throw new IllegalStateException("Telemetry is down");
                    }));
            assertEquals(withoutTime(expected), withoutTime(target("/collections/plain/items/1").request().get(String.class)));
        }
    }

    private static String withoutTime(String json) {
        return json.replaceAll("\"timeStamp\":\"[^\"]*\"", "");
    }

    private static <T> T failing(Class<T> type) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] { type }, (proxy, method, args) -> {
            throw new IllegalStateException("Telemetry is down");
        }));
    }

}
