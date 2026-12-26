package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import java.io.File;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletContextEvent;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherConfig;
import fi.nls.hakunapi.dispatcher.jakarta.DispatcherServlet;
import fi.nls.hakunapi.dispatcher.jakarta.ServiceContextListener;
import fi.nls.hakunapi.simple.webapp.jakarta.HakunaTestServletContext;

/** The servlet of one of the test configurations */
class TestDispatcher {

    private final DispatcherServlet servlet;

    /** @param config directory of the hakuna.properties, in the test resources */
    TestDispatcher(String config) {
        File file = new File(getClass().getClassLoader().getResource(config + "/hakuna.properties").getFile());
        System.setProperty("hakuna.config.path", file.getParentFile().getAbsolutePath() + "/");
        HakunaTestServletContext sc = new HakunaTestServletContext();
        new ServiceContextListener().contextInitialized(new ServletContextEvent(sc));
        servlet = new DispatcherServlet(new DispatcherConfig((FeatureServiceConfig) sc.getAttribute("hakunaService")));
    }

    FakeHttpServletResponse get(String path, Map<String, List<String>> headers) throws Exception {
        FakeHttpServletResponse response = new FakeHttpServletResponse();
        servlet.service(FakeHttpServletRequest.create("GET", path, null, headers), response.proxy());
        response.complete();
        return response;
    }

}
