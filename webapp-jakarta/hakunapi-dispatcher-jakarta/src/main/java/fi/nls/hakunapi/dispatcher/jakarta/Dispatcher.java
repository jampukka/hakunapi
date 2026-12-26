package fi.nls.hakunapi.dispatcher.jakarta;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import freemarker.core.Environment;
import freemarker.template.Configuration;
import freemarker.template.Template;
import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.ObjectWriter;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.i18n.LangNegotiation;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.schemas.CollectionsContent;
import fi.nls.hakunapi.core.schemas.ConformanceClasses;
import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.core.schemas.Queryables;
import fi.nls.hakunapi.core.schemas.Root;
import fi.nls.hakunapi.core.service.ClientGoneException;
import fi.nls.hakunapi.core.service.FailureKind;
import fi.nls.hakunapi.html.OutputFormatHTML;
import fi.nls.hakunapi.html.model.HTMLContext;
import io.swagger.v3.oas.models.OpenAPI;

/**
 * Takes requests to their routes, and writes what the routes answer: documents as JSON, pages and errors. The routes
 * are those every service has and those of the API extensions that are a {@link RouteProvider}.
 */
public class Dispatcher {

    private static final Logger LOG = LoggerFactory.getLogger(Dispatcher.class);

    public static final String JSON = "application/json";
    public static final String HTML = "text/html";

    private static final String ERROR_TEMPLATE = "error.ftl";
    private static final int RETRY_AFTER_SECONDS = 5;
    private static final byte[] METHODS = "HEAD, GET, OPTIONS".getBytes(StandardCharsets.US_ASCII);

    private final FeatureServiceConfig service;
    private final ExchangeFilter[] filters;
    private final ResponseEncoder encoder;
    private final int bufferSize;
    private final AcceptRewrite acceptRewrite;
    private final ObjectWriter json;
    private final ObjectWriter openapi;
    private final Configuration html;
    private final Map<Class<?>, String> templates = new HashMap<>();
    private final Router router = new Router();

    public Dispatcher(DispatcherConfig config) {
        this.service = config.getService();
        this.filters = config.getFilters().toArray(new ExchangeFilter[0]);
        this.encoder = config.getEncoder();
        this.bufferSize = config.getBufferSize();
        this.acceptRewrite = new AcceptRewrite(service);
        // The stream is the response's, which is ended when everything has been written
        this.json = Mappers.json().writer().without(StreamWriteFeature.AUTO_CLOSE_TARGET);
        this.openapi = Mappers.openapi().writer().without(StreamWriteFeature.AUTO_CLOSE_TARGET);
        OutputFormat format = service.getOutputFormat(OutputFormatHTML.ID);
        this.html = format == null ? null : ((OutputFormatHTML) format).getConfiguration();
        templates.put(CollectionInfo.class, "collectionInfo.ftl");
        templates.put(CollectionsContent.class, "collections.ftl");
        templates.put(ConformanceClasses.class, "conformance.ftl");
        templates.put(Root.class, "root.ftl");
        templates.put(OpenAPI.class, "api.ftl");
        templates.put(Queryables.class, "queryables.ftl");
        if (hasTemplate(html, ERROR_TEMPLATE)) {
            templates.put(FeaturesException.class, ERROR_TEMPLATE);
        }
        for (Route route : new CoreRoutes(this).getRoutes()) {
            router.add(route);
        }
        for (ApiExtension extension : service.getApiExtensions()) {
            if (extension instanceof RouteProvider provider) {
                for (Route route : provider.getRoutes(this)) {
                    router.add(route);
                }
            }
        }
    }

    /** A template that does not parse fails the startup, on an error page it would hide the error */
    private static boolean hasTemplate(Configuration cfg, String name) {
        try {
            return cfg != null && cfg.getTemplate(name, null, null, null, true, true) != null;
        } catch (IOException e) {
            throw new IllegalArgumentException("Failed to read " + name, e);
        }
    }

    public FeatureServiceConfig getService() {
        return service;
    }

    /** Is there a route for a path of the OpenAPI document? */
    boolean isServed(String path) {
        return router.matches(path);
    }

    boolean isHtmlEnabled() {
        return html != null;
    }

    ExchangeFilter[] getFilters() {
        return filters;
    }

    ResponseEncoder getEncoder() {
        return encoder;
    }

    int getBufferSize() {
        return bufferSize;
    }

    AcceptRewrite getAcceptRewrite() {
        return acceptRewrite;
    }

    void serve(Exchange ex) throws ServletException, IOException {
        try {
            answer(ex);
            ex.finish();
        } catch (ServletException e) {
            // From fail: it is for the container
            throw e;
        } catch (Exception e) {
            if (ClientGoneException.isIn(e)) {
                LOG.debug("The client left before the end of the response", e);
            } else {
                LOG.error("Exception occured", e);
            }
            fail(ex, e);
        }
    }

    private void answer(Exchange ex) throws Exception {
        try {
            ex.applyFormat();
        } catch (IllegalArgumentException e) {
            error(ex, HttpServletResponse.SC_BAD_REQUEST, e.getMessage());
            return;
        }
        ex.route(router);
        Route route = ex.getRoute();
        if (route == null) {
            error(ex, HttpServletResponse.SC_NOT_FOUND, "HTTP 404 Not Found");
            return;
        }
        for (ExchangeFilter filter : filters) {
            filter.request(ex);
        }
        switch (ex.getRequest().getMethod()) {
        case "GET", "HEAD":
            route.getHandler().handle(ex);
            break;
        case "OPTIONS":
            options(ex);
            break;
        default:
            ex.setHeader("Allow", "HEAD,GET,OPTIONS");
            error(ex, HttpServletResponse.SC_METHOD_NOT_ALLOWED, "HTTP 405 Method Not Allowed");
        }
    }

    private static void options(Exchange ex) throws Exception {
        ex.setHeader("Allow", "HEAD,GET,OPTIONS");
        String type = Negotiation.options(ex.getAccept());
        if ("text/plain".equals(type)) {
            ex.begin(HttpServletResponse.SC_OK, type).write(METHODS);
        } else {
            ex.getResponse().setContentType(type);
            ex.setContentLength(0);
            ex.begin(HttpServletResponse.SC_OK);
        }
    }

    /**
     * Answers a failure with an error when nothing has been sent yet. Otherwise throws it to the container, which cuts the
     * connection, so that what was sent does not look whole. A client of HTTP/1.0 cannot tell that from the end of the
     * response: a proxy in front must use HTTP/1.1 (nginx: proxy_http_version 1.1).
     */
    void fail(Exchange ex, Exception failure) throws ServletException, IOException {
        if (ex.isCommitted()) {
            ex.abandon();
            // Without the cause: it has been logged, and the container would log its stack trace once more
            throw new ServletException("Response was not written to its end");
        }
        try {
            ex.reset();
            failure(ex, failure);
            ex.finish();
        } catch (ServletException | IOException | RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new ServletException(e);
        }
    }

    /**
     * 504 when a query ran out of time, 503 when trying again may help, otherwise 500. The reason is for the log, it may
     * have a file's address or a piece of SQL.
     */
    public void failure(Exchange ex, Throwable failure) throws Exception {
        switch (FailureKind.of(failure)) {
        case TIMEOUT:
            error(ex, HttpServletResponse.SC_GATEWAY_TIMEOUT, "The query took too long");
            break;
        case OVERLOADED:
            ex.setHeader("Retry-After", Integer.toString(RETRY_AFTER_SECONDS));
            error(ex, HttpServletResponse.SC_SERVICE_UNAVAILABLE, "The service is overloaded, try again later");
            break;
        case UNEXPECTED:
            error(ex, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "Unexpected error occured");
            break;
        }
    }

    /** An error as JSON, or as a page for a client that prefers one when there is a template for it */
    public void error(Exchange ex, int status, String message) throws Exception {
        error(ex, status, new FeaturesException(status, message));
    }

    public void error(Exchange ex, int status, FeaturesException error) throws Exception {
        HTMLContext<FeaturesException> page = templates.containsKey(FeaturesException.class) ? toPage(ex, status, error) : null;
        if (page != null) {
            html(ex, status, page, FeaturesException.class, page.getLang());
        } else {
            json(ex, status, JSON, error, null);
        }
    }

    private HTMLContext<FeaturesException> toPage(Exchange ex, int status, FeaturesException error) {
        try {
            if (!Negotiation.prefersHtml(ex.getAccept())) {
                return null;
            }
            // An exception may have no message, and ${model.description} of a null fails the page
            FeaturesException model = error.getDescription() != null ? error : new FeaturesException(status, "Error");
            List<String> languages = service.getLanguages();
            String lang = LangNegotiation.resolve(languages, ex.getQueryParam(LangParam.PARAM_NAME),
                    Negotiation.acceptLanguages(ex.getHeader("Accept-Language")));
            return new HTMLContext<>(service.localized(lang), service.getCurrentServerURL(ex::getHeader), model, lang, languages);
        } catch (RuntimeException e) {
            // A header that does not parse may be the very error being reported, the JSON will do
            LOG.debug("No HTML page for an error", e);
            return null;
        }
    }

    public void notAcceptable(Exchange ex) throws Exception {
        error(ex, HttpServletResponse.SC_NOT_ACCEPTABLE, "HTTP 406 Not Acceptable");
    }

    /**
     * @param document anything Jackson can write
     * @param lang language of the document, for Content-Language. null for none
     */
    public void json(Exchange ex, int status, String contentType, Object document, String lang) throws Exception {
        write(ex, status, contentType, document, lang, json);
    }

    /** As {@link #json} for what has models of OpenAPI in it */
    public void openapi(Exchange ex, int status, String contentType, Object document, String lang) throws Exception {
        write(ex, status, contentType, document, lang, openapi);
    }

    private static void write(Exchange ex, int status, String contentType, Object document, String lang, ObjectWriter writer)
            throws Exception {
        if (lang != null) {
            ex.setHeader("Content-Language", lang);
        }
        Object filtered = ex.filter(document);
        writer.writeValue(ex.begin(status, contentType), filtered);
    }

    /** @param model whose template the page is made with */
    public <T> void html(Exchange ex, int status, HTMLContext<T> page, Class<T> model, String lang) throws Exception {
        if (lang != null) {
            ex.setHeader("Content-Language", lang);
        }
        Object filtered = ex.filter(page);
        Template template = html.getTemplate(templates.get(model));
        OutputStream out = ex.begin(status, HTML);
        OutputStreamWriter writer = new OutputStreamWriter(out, StandardCharsets.UTF_8);
        Environment environment = template.createProcessingEnvironment(filtered, writer);
        environment.setOutputEncoding(StandardCharsets.UTF_8.name());
        environment.process();
        writer.flush();
    }

}
