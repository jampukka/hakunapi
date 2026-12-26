package fi.nls.hakunapi.dispatcher.jakarta;

import java.io.IOException;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.config.HakunaConfigParser;

/**
 * Serves the API without JAX-RS. An application makes one of its own service:
 *
 * <pre>
 * new DispatcherServlet(new DispatcherConfig(service).addFilter(new Cors()))
 * </pre>
 *
 * In a webapp the container makes it, and the service is the one {@link ServiceContextListener} has made of the
 * configuration file.
 */
public class DispatcherServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;

    private transient Dispatcher dispatcher;

    public DispatcherServlet() {
        // See init
    }

    public DispatcherServlet(DispatcherConfig config) {
        this.dispatcher = new Dispatcher(config);
    }

    @Override
    public void init() throws ServletException {
        if (dispatcher != null) {
            return;
        }
        FeatureServiceConfig service = (FeatureServiceConfig) getServletContext().getAttribute("hakunaService");
        HakunaConfigParser parser = (HakunaConfigParser) getServletContext().getAttribute("hakunaConfig");
        if (service == null || parser == null) {
            throw new ServletException("The service was not made, see the log for why");
        }
        dispatcher = new Dispatcher(createConfig(service, parser));
    }

    /** The settings of the reference webapp: hakuna.cors, hakuna.gzip, hakuna.gzip.level and hakuna.content-length-buffer */
    protected DispatcherConfig createConfig(FeatureServiceConfig service, HakunaConfigParser parser) {
        DispatcherConfig config = new DispatcherConfig(service);
        if (Boolean.parseBoolean(parser.get("hakuna.cors", "true"))) {
            config.addFilter(new Cors());
        }
        config.setEncoder(Boolean.parseBoolean(parser.get("hakuna.gzip", "true"))
                ? new GzipEncoder(Integer.parseInt(parser.get("hakuna.gzip.level", Integer.toString(GzipEncoder.DEFAULT_LEVEL))))
                : null);
        config.setBufferSize(Integer.parseInt(
                parser.get("hakuna.content-length-buffer", Integer.toString(DispatcherConfig.DEFAULT_BUFFER_SIZE))));
        return config;
    }

    @Override
    protected void service(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        if (response.getBufferSize() != dispatcher.getBufferSize()) {
            response.setBufferSize(dispatcher.getBufferSize());
        }
        dispatcher.serve(new Exchange(dispatcher, request, response));
    }

}
