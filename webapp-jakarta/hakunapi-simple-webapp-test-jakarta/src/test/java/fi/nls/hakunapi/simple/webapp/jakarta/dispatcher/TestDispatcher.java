package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import java.io.File;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletContextEvent;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherConfig;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherServlet;
import fi.nls.hakunapi.dispatcher.jakarta.GzipEncoder;
import fi.nls.hakunapi.dispatcher.jakarta.ResponseEncoder;
import fi.nls.hakunapi.dispatcher.jakarta.ServiceContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;

/** The servlet of one of the test configurations */
class TestDispatcher {

    private final DispatcherServlet servlet;

    /** @param config directory of the hakuna.properties, in the test resources */
    TestDispatcher(String config) {
        this(config, new GzipEncoder());
    }

    TestDispatcher(String config, ResponseEncoder encoder) {
        File file = new File(getClass().getClassLoader().getResource(config + "/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");
        HakunaTestServletContext sc = new HakunaTestServletContext();
        new ServiceContextListener().contextInitialized(new ServletContextEvent(sc));
        servlet = new DispatcherServlet(new DispatcherConfig((FeatureServiceConfig) sc.getAttribute("hakunaService"))
                .setEncoder(encoder));
    }

    /** @param path with the query string, if there is one */
    FakeHttpServletResponse get(String path, Map<String, List<String>> headers) throws Exception {
        FakeHttpServletResponse response = new FakeHttpServletResponse();
        String[] parts = path.split("\\?", 2);
        servlet.service(FakeHttpServletRequest.create("GET", parts[0], parts.length == 1 ? null : parts[1], headers), response.proxy());
        response.complete();
        return response;
    }

}
