package fi.nls.hakunapi.dispatcher.jakarta;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.CacheSettings;
import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SingleFeatureWriter;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.extension.ItemsProvider;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.service.ClientGoneException;
import fi.nls.hakunapi.core.service.FeatureService;
import fi.nls.hakunapi.core.telemetry.RequestTelemetry;
import fi.nls.hakunapi.core.telemetry.TelemetrySpan;
import fi.nls.hakunapi.html.HTMLFeatureWriterBase;
import fi.nls.hakunapi.simple.servlet.jakarta.CacheManager;

/** Features, and the items of the extensions that are an {@link ItemsProvider} */
public class ItemRoutes {

    private static final Logger LOG = LoggerFactory.getLogger(ItemRoutes.class);

    private final Dispatcher dispatcher;
    private final FeatureServiceConfig service;
    private final FeatureService features;
    private final CacheManager caches = new CacheManager();

    ItemRoutes(Dispatcher dispatcher) {
        this.dispatcher = dispatcher;
        this.service = dispatcher.getService();
        this.features = new FeatureService(service);
    }

    List<Route> getRoutes() {
        return List.of(
                new Route("/collections/{collectionId}/items", this::items),
                new Route("/collections/{collectionId}/items/{featureId}", this::item),
                // Experimental
                new Route("/items", this::itemsOfCollections));
    }

    private void items(Exchange ex) throws Exception {
        String collectionId = ex.getPathParam("collectionId");
        GetFeatureRequest request = null;
        try {
            // Before the format is negotiated, which adds Vary to the response
            if (service.getCollection(collectionId) != null) {
                request = features.parseCollectionItems(collectionId, negotiateFormat(ex), ex.getServiceRequest());
            }
        } catch (IllegalArgumentException e) {
            dispatcher.error(ex, 400, e.getMessage());
            return;
        }
        if (request == null) {
            itemsOfExtension(dispatcher, ex, collectionId, null);
        } else if (request.getFormat() == null) {
            formatNotAcceptable(ex);
        } else if (ex.isHead()) {
            count(ex, request);
        } else {
            write(ex, request);
        }
    }

    private void write(Exchange ex, GetFeatureRequest request) throws Exception {
        FeatureType ft = request.getCollections().get(0).getFt();

        String tag = features.getCollectionItemsTag(request, ex.getPath(), ex.getRequest().getQueryString());
        if (tag != null) {
            String etag = "W/\"" + tag + '"';
            int status = Preconditions.evaluate(ex.getRequest(), etag);
            if (status != 0) {
                setHeaders(ex, request.getResponseHeaders());
                ex.setHeader("ETag", etag);
                ex.varyByEncoding();
                ex.begin(status);
                return;
            }
        }

        List<Link> links = features.getCollectionItemsLinks(request);
        RequestTelemetry telemetry = service.getTelemetry().forRequest(request);

        byte[] cached = null;
        if (ft.getCacheSettings() != null) {
            LoadingCache<CacheKey, byte[]> cache = caches.getCache(ft.getName(), () -> createCache(ft, links, telemetry));
            try {
                cached = cache.get(new CacheKey(request));
            } catch (RuntimeException e) {
                // The checked ones are wrapped into a CompletionException
                LOG.warn(e.getMessage(), e);
                dispatcher.failure(ex, e);
                return;
            }
        }

        String contentType = setFormatHeaders(ex, request, request.getFormat().getResponseHeaders(request, new ArrayList<>(links)));
        if (tag != null) {
            ex.setHeader("ETag", "W/\"" + tag + '"');
        }
        OutputStream out = ex.begin(200, contentType);
        if (cached != null) {
            out.write(cached);
            return;
        }
        stream(ex, () -> writeItems(request, links, out, telemetry));
    }

    private void count(Exchange ex, GetFeatureRequest request) throws Exception {
        int numberMatched;
        try {
            numberMatched = features.getNumberMatched(request);
        } catch (IllegalArgumentException e) {
            dispatcher.error(ex, 400, e.getMessage());
            return;
        } catch (Exception e) {
            LOG.warn(e.getMessage(), e);
            dispatcher.failure(ex, e);
            return;
        }
        setHeaders(ex, request.getResponseHeaders());
        ex.setHeader("OGC-NumberMatched", Integer.toString(numberMatched));
        ex.getResponse().setContentType(Negotiation.withoutEntity(ex.getAccept()));
        ex.begin(200);
    }

    private void item(Exchange ex) throws Exception {
        String collectionId = ex.getPathParam("collectionId");
        String featureId = ex.getPathParam("featureId");
        GetFeatureRequest request = null;
        try {
            if (service.getCollection(collectionId) != null) {
                request = features.parseCollectionItem(collectionId, featureId, negotiateFormat(ex), ex.getServiceRequest());
            }
        } catch (IllegalArgumentException e) {
            dispatcher.error(ex, 400, e.getMessage());
            return;
        }
        if (request == null) {
            itemsOfExtension(dispatcher, ex, collectionId, featureId);
            return;
        }
        if (request.getFormat() == null) {
            formatNotAcceptable(ex);
            return;
        }

        // Written to memory first: whether there is such a feature, and what headers it has, is known after that
        ByteArrayOutputStream baos = new ByteArrayOutputStream(2048);
        List<Link> links;
        String contentType = null;
        try (SingleFeatureWriter writer = request.getFormat().getSingleFeatureWriter()) {
            setPageContext(writer, request);
            links = features.writeCollectionItem(request, writer, baos);
            if (links != null) {
                contentType = setFormatHeaders(ex, request, request.getFormat().getResponseHeaders(request, links));
            }
            // A page is written once more when its writer is closed
            baos = links == null ? baos : copy(baos);
        } catch (Exception e) {
            LOG.warn(e.getMessage(), e);
            // The headers may be those of the feature already
            ex.reset();
            dispatcher.failure(ex, e);
            return;
        }
        if (links == null) {
            dispatcher.error(ex, 404, "Feature not found");
        } else {
            baos.writeTo(ex.begin(200, contentType));
        }
    }

    private static ByteArrayOutputStream copy(ByteArrayOutputStream from) throws Exception {
        ByteArrayOutputStream to = new ByteArrayOutputStream(from.size());
        from.writeTo(to);
        return to;
    }

    private void itemsOfCollections(Exchange ex) throws Exception {
        OutputFormat format = negotiateFormat(ex);
        GetFeatureRequest request;
        try {
            request = features.parseItems(format, ex.getServiceRequest());
        } catch (IllegalArgumentException e) {
            dispatcher.error(ex, 400, e.getMessage());
            return;
        }
        if (request.getFormat() == null) {
            formatNotAcceptable(ex);
            return;
        }

        List<Link> links = features.getItemsLinks(request);
        Map<String, String> formatHeaders;
        try {
            // A format may refuse the request, such as one of a single layer many collections
            formatHeaders = request.getFormat().getResponseHeaders(request, new ArrayList<>(links));
        } catch (IllegalArgumentException e) {
            dispatcher.error(ex, 400, e.getMessage());
            return;
        }
        SRIDCode srid = service.getSridCode(request.getSRID()).orElseThrow();
        OutputStream out = ex.begin(200, setFormatHeaders(ex, request, formatHeaders));
        stream(ex, () -> features.writeItems(request, links, srid, () -> createWriter(request), out));
    }

    /** For an extension that brings these paths itself, in a service without the Features API */
    public static void itemsOfExtension(Dispatcher dispatcher, Exchange ex, String collectionId, String itemId) throws Exception {
        FeatureServiceConfig service = dispatcher.getService();
        for (ApiExtension extension : service.getApiExtensions()) {
            if (extension instanceof ItemsProvider provider) {
                ItemsProvider.Answer answer;
                try {
                    answer = provider.getItems(service, collectionId, itemId, ex.getServiceRequest(), ex::selectVariant);
                } catch (IllegalArgumentException e) {
                    dispatcher.error(ex, 400, e.getMessage());
                    return;
                }
                if (answer != null) {
                    write(dispatcher, ex, answer);
                    return;
                }
            }
        }
        CoreRoutes.unknownCollection(dispatcher, ex);
    }

    private static void write(Dispatcher dispatcher, Exchange ex, ItemsProvider.Answer answer) throws Exception {
        answer.headers().forEach((name, value) -> {
            if (name.equalsIgnoreCase("Vary")) {
                ex.addHeader(name, value);
            } else {
                ex.setHeader(name, value);
            }
        });
        if (answer.entity() instanceof FeaturesException error) {
            dispatcher.error(ex, answer.status(), error);
            return;
        }
        byte[] bytes = answer.entity() instanceof String s ? s.getBytes(java.nio.charset.StandardCharsets.UTF_8) : (byte[]) answer.entity();
        ex.begin(answer.status(), answer.contentType()).write(bytes);
    }

    private interface Body {

        void write() throws Exception;

    }

    /** A failure is logged here for what it is, {@link Dispatcher#fail} answers it */
    private void stream(Exchange ex, Body body) throws Exception {
        try {
            body.write();
            ex.finish();
        } catch (Exception e) {
            if (ClientGoneException.isIn(e)) {
                LOG.debug("The client left before the end of the response", e);
            } else {
                LOG.warn(e.getMessage(), e);
            }
            dispatcher.fail(ex, e);
        }
    }

    private void writeItems(GetFeatureRequest request, List<Link> links, OutputStream out, RequestTelemetry telemetry) throws Exception {
        features.writeCollectionItems(request, links, () -> createWriter(request), out, telemetry);
    }

    private FeatureCollectionWriter createWriter(GetFeatureRequest request) {
        FeatureCollectionWriter writer = request.getFormat().getFeatureCollectionWriter();
        setPageContext(writer, request);
        return writer;
    }

    /** What a page has around the features, and other formats have no use for */
    private void setPageContext(FeatureWriter writer, GetFeatureRequest request) {
        if (writer instanceof HTMLFeatureWriterBase html) {
            String lang = request.getQueryParam(LangParam.PARAM_NAME);
            FeatureServiceConfig localized = service.localized(lang);
            html.setLanguage(lang, service.getLanguages(), t -> localized.getCollection(t.getName()));
            html.setService(localized, service.getCurrentServerURL(request.getQueryHeaders()::get));
        }
    }

    /** null if the client accepts none of the service's */
    private OutputFormat negotiateFormat(Exchange ex) {
        Collection<OutputFormat> formats = service.getOutputFormats();
        List<String> types = new ArrayList<>(formats.size());
        for (OutputFormat format : formats) {
            types.add(format.getMimeType());
        }
        String type = ex.selectVariant(types);
        if (!service.getLanguages().isEmpty()) {
            // Texts of a page, and links that carry the language along
            ex.varyBy("Accept-Language");
        }
        for (OutputFormat format : formats) {
            if (format.getMimeType().equals(type)) {
                return format;
            }
        }
        return null;
    }

    private void formatNotAcceptable(Exchange ex) throws Exception {
        dispatcher.notAcceptable(ex);
    }

    private static void setHeaders(Exchange ex, Map<String, String> headers) {
        headers.forEach(ex::setHeader);
    }

    /** @return the content type, which is among the headers of the format */
    private static String setFormatHeaders(Exchange ex, GetFeatureRequest request, Map<String, String> formatHeaders) {
        setHeaders(ex, request.getResponseHeaders());
        String contentType = request.getFormat().getMimeType();
        for (Map.Entry<String, String> header : formatHeaders.entrySet()) {
            if ("Content-Type".equalsIgnoreCase(header.getKey())) {
                contentType = header.getValue();
            } else {
                ex.setHeader(header.getKey(), header.getValue());
            }
        }
        return contentType;
    }

    /** As in the JAX-RS resource: the links are those of the request that made the cache */
    private LoadingCache<CacheKey, byte[]> createCache(FeatureType ft, List<Link> links, RequestTelemetry telemetry) {
        CacheSettings settings = ft.getCacheSettings();
        return Caffeine.newBuilder()
                .maximumSize(settings.getMaximumSize())
                .refreshAfterWrite(settings.getRefreshAfterMs(), TimeUnit.MILLISECONDS)
                .expireAfterWrite(settings.getExpireAfterMs(), TimeUnit.MILLISECONDS)
                .build(key -> {
                    try (TelemetrySpan span = telemetry.span()) {
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        writeItems(key.request(), links, baos, telemetry);
                        return baos.toByteArray();
                    }
                });
    }

    private record CacheKey(OutputFormat format, Map<String, String> queryParams, GetFeatureRequest request) {

        CacheKey(GetFeatureRequest request) {
            this(request.getFormat(), new HashMap<>(request.getQueryParams()), request);
        }

        @Override
        public int hashCode() {
            return 31 * format.hashCode() + queryParams.hashCode();
        }

        @Override
        public boolean equals(Object obj) {
            return obj instanceof CacheKey other && format.equals(other.format) && queryParams.equals(other.queryParams);
        }

    }

}
