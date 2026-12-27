package fi.nls.hakunapi.core.service;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import fi.nls.hakunapi.core.ConformanceClass;
import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.NextCursor;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.PaginationStrategyOffset;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SingleFeatureWriter;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.param.BboxCrsParam;
import fi.nls.hakunapi.core.param.BboxParam;
import fi.nls.hakunapi.core.param.CollectionsParam;
import fi.nls.hakunapi.core.param.CrsParam;
import fi.nls.hakunapi.core.param.DatetimeParam;
import fi.nls.hakunapi.core.param.FParam;
import fi.nls.hakunapi.core.param.FilterCrsParam;
import fi.nls.hakunapi.core.param.FilterLangParam;
import fi.nls.hakunapi.core.param.FilterParam;
import fi.nls.hakunapi.core.param.GeometryModeParam;
import fi.nls.hakunapi.core.param.GetFeatureParam;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.param.NextParam;
import fi.nls.hakunapi.core.param.OffsetParam;
import fi.nls.hakunapi.core.param.PropertiesParam;
import fi.nls.hakunapi.core.param.SortbyParam;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.request.WriteReport;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.telemetry.RequestTelemetry;
import fi.nls.hakunapi.core.telemetry.TelemetrySpan;
import fi.nls.hakunapi.core.util.GetCollectionItemsUtil;
import fi.nls.hakunapi.core.util.Links;

/**
 * The feature resources: /collections/{collectionId}/items,
 * /collections/{collectionId}/items/{featureId} and the experimental /items.
 *
 * Choosing the output format is left to the caller, which negotiates it; a
 * parsed request whose format is still null after the f parameter has been
 * applied has no acceptable representation.
 */
public class FeatureService extends ServiceBase {

    public static final List<GetFeatureParam> ITEMS_PARAMS = Arrays.asList(
            new FParam(),
            new CollectionsParam(),
            new SortbyParam(), // After the collections it orders, before NextParam and PropertiesParam that use the order
            new LimitParam(),
            new BboxParam(),
            new DatetimeParam(),
            new NextParam(),
            new CrsParam(),
            new BboxCrsParam(),
            new PropertiesParam(),
            new FilterParam(),
            new FilterLangParam(),
            new FilterCrsParam()
    );

    static {
        ITEMS_PARAMS.sort(Comparator.comparingInt(GetFeatureParam::priority));
    }

    public static final List<GetFeatureParam> ITEM_PARAMS = Arrays.asList(
            new FParam(),
            new CrsParam()
    );

    private static final Map<ConformanceClass, List<GetFeatureParam>> COLLECTION_ITEMS_CONFORMANCE_PARAMS = new HashMap<>();
    static {
        COLLECTION_ITEMS_CONFORMANCE_PARAMS.put(ConformanceClass.Core,
                Arrays.asList(new FParam(), new SortbyParam(), new LimitParam(), new NextParam(), new BboxParam(), new DatetimeParam(), new PropertiesParam())); // PropertiesParam and SortbyParam aren't actually part of Core
        COLLECTION_ITEMS_CONFORMANCE_PARAMS.put(ConformanceClass.CRS,
                Arrays.asList(new CrsParam(), new BboxCrsParam()));
        COLLECTION_ITEMS_CONFORMANCE_PARAMS.put(ConformanceClass.FILTER,
                Arrays.asList(new FilterParam(), new FilterLangParam(), new FilterCrsParam()));
    }

    private static final OffsetParam OFFSET_PARAM = new OffsetParam();
    private static final GeometryModeParam GEOMETRY_MODE_PARAM = new GeometryModeParam();

    public FeatureService(FeatureServiceConfig service) {
        super(service);
    }

    public static List<GetFeatureParam> getCollectionItemsParameters(FeatureServiceConfig service, FeatureType ft) {
        List<GetFeatureParam> params = new ArrayList<>();
        List<ConformanceClass> conformanceClasses = service.getConformanceClasses();
        if (conformanceClasses != null) {
            List<GetFeatureParam> conformanceSpecificParams = new ArrayList<>();
            for (ConformanceClass c : conformanceClasses) {
                List<GetFeatureParam> p = COLLECTION_ITEMS_CONFORMANCE_PARAMS.get(c);
                if (p != null) {
                    conformanceSpecificParams.addAll(p);
                }
            }
            if (ft.getPaginationStrategy().isOffsetParamSupported()) {
                conformanceSpecificParams.add(OFFSET_PARAM);
            }
            params.addAll(ft.getConformanceParams(conformanceSpecificParams));
        }
        params.addAll(ft.getParameters());
        if (service.isGeometryModeParamEnabled() && ft.getGeom() != null) {
            params.add(GEOMETRY_MODE_PARAM);
        }
        params.sort(Comparator.comparingInt(GetFeatureParam::priority));
        return params;
    }

    /** Parameters of /collections/{collectionId}/items/{featureId} */
    public static List<GetFeatureParam> getCollectionItemParameters(FeatureServiceConfig service, FeatureType ft) {
        if (!service.isGeometryModeParamEnabled() || ft.getGeom() == null) {
            return ITEM_PARAMS;
        }
        List<GetFeatureParam> params = new ArrayList<>(ITEM_PARAMS);
        params.add(GEOMETRY_MODE_PARAM);
        return params;
    }

    /**
     * @param format negotiated output format, null if none was acceptable
     * @return null if no such collection
     */
    public GetFeatureRequest parseCollectionItems(String collectionId, OutputFormat format, ServiceRequest ctx)
            throws IllegalArgumentException {
        FeatureType ft = service.getCollection(collectionId);
        if (ft == null) {
            return null;
        }

        GetFeatureRequest request = newRequest(collectionId, ft, format, ctx);
        // Resolved once for both: the list is rebuilt on every call
        List<GetFeatureParam> params = getCollectionItemsParameters(service, ft);
        modify(request, params, ctx);
        checkUnknownParameters(params, ctx);
        return request;
    }

    /**
     * @param format negotiated output format, null if none was acceptable
     * @return null if no such collection
     */
    public GetFeatureRequest parseCollectionItem(String collectionId, String featureId, OutputFormat format,
            ServiceRequest ctx) throws IllegalArgumentException {
        FeatureType ft = service.getCollection(collectionId);
        if (ft == null) {
            return null;
        }

        GetFeatureRequest request = newRequest(collectionId, ft, format, ctx);
        request.getCollections().get(0).addFilter(Filter.equalTo(ft.getId(), featureId));
        request.addPathParam("featureId", featureId);
        List<GetFeatureParam> params = getCollectionItemParameters(service, ft);
        modify(request, params, ctx);
        checkUnknownParameters(params, ctx);
        return request;
    }

    /**
     * @param format negotiated output format, null if none was acceptable
     */
    public GetFeatureRequest parseItems(OutputFormat format, ServiceRequest ctx) throws IllegalArgumentException {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setFormat(format);
        modify(request, ITEMS_PARAMS, ctx);
        getPropagatedQueryParams(ctx).forEach(request::addQueryParam);
        addLang(request, ctx);
        for (GetFeatureCollection c : request.getCollections()) {
            modify(request, c.getFt().getParameters(), ctx);
        }
        request.setQueryHeaders(ctx.headers());
        return request;
    }

    public List<Link> getCollectionItemsLinks(GetFeatureRequest request) {
        Map<String, String> queryParams = request.getQueryParams();
        Map<String, String> queryHeaders = request.getQueryHeaders();

        GetFeatureCollection c = request.getCollections().get(0);
        String path = Links.getItemsPath(service.getCurrentServerURL(queryHeaders::get), c.getFt().getName());
        String mimeType = request.getFormat().getMimeType();

        List<Link> links = new ArrayList<>();

        Link self = Links.getSelfLink(path, queryParams, mimeType);
        links.add(self);

        String fParamOriginalValue = queryParams.get(FParam.QUERY_PARAM_NAME);
        for (OutputFormat f : service.getOutputFormats()) {
            if (!f.getId().equals(request.getFormat().getId())) {
                queryParams.remove(FParam.QUERY_PARAM_NAME);
                links.add(Links.getAlternateLink(path, queryParams, f.getMimeType(), f.getId()));
                queryParams.put(FParam.QUERY_PARAM_NAME, f.getId());
                links.add(Links.getAlternateLink(path, queryParams, f.getMimeType(), f.getId()));
            }
        }
        queryParams.put(FParam.QUERY_PARAM_NAME, fParamOriginalValue);

        // Only offset pages can be walked backwards, a cursor knows just where the next page starts
        if (request.getOffset() > 0 && request.getLimit() != LimitParam.UNLIMITED
                && c.getPaginationStrategy() == PaginationStrategyOffset.INSTANCE) {
            Map<String, String> prevParams = new LinkedHashMap<>(queryParams);
            prevParams.put(OffsetParam.PARAM_NAME, Integer.toString(Math.max(0, request.getOffset() - request.getLimit())));
            links.add(Links.getPrevLink(path, prevParams, mimeType));
        }

        return links;
    }

    public List<Link> getCollectionItemLinks(GetFeatureRequest request) {
        Map<String, String> queryParams = request.getQueryParams();
        Map<String, String> queryHeaders = request.getQueryHeaders();

        String collectionId = request.getPathParam("collectionId");
        String featureId = request.getPathParam("featureId");
        String mimeType = request.getFormat().getMimeType();

        String itemsPath = Links.getItemsPath(service.getCurrentServerURL(queryHeaders::get), collectionId);
        String featurePath = itemsPath + "/" + featureId;

        List<Link> links = new ArrayList<>();

        links.add(Links.getSelfLink(featurePath, queryParams, mimeType));

        String fParamOriginalValue = queryParams.get(FParam.QUERY_PARAM_NAME);
        for (OutputFormat f : service.getOutputFormats()) {
            if (!f.getId().equals(request.getFormat().getId())) {
                queryParams.remove(FParam.QUERY_PARAM_NAME);
                links.add(Links.getAlternateLink(featurePath, queryParams, f.getMimeType(), f.getId()));
                links.add(Links.getCollectionLink(itemsPath, queryParams, f.getMimeType()));
                // Add rel: alternate link with ?f={formatId}
                queryParams.put(FParam.QUERY_PARAM_NAME, f.getId());
                links.add(Links.getAlternateLink(featurePath, queryParams, f.getMimeType(), f.getId()));
            }
        }
        queryParams.put(FParam.QUERY_PARAM_NAME, fParamOriginalValue);

        return links;
    }

    public List<Link> getItemsLinks(GetFeatureRequest request) {
        Map<String, String> queryParams = request.getQueryParams();
        Map<String, String> queryHeaders = request.getQueryHeaders();

        String path = service.getCurrentServerURL(queryHeaders::get) + "/items";
        String mimeType = request.getFormat().getMimeType();

        List<Link> links = new ArrayList<>();

        Link self = Links.getSelfLink(path, queryParams, mimeType);
        links.add(self);

        String fParamValue = queryParams.get(FParam.QUERY_PARAM_NAME);
        for (OutputFormat f : service.getOutputFormats()) {
            if (!f.getId().equals(request.getFormat().getId())) {
                queryParams.put(FParam.QUERY_PARAM_NAME, f.getId());
                Link alt = Links.getAlternateLink(path, queryParams, f.getMimeType(), f.getId());
                links.add(alt);
            }
        }
        queryParams.put(FParam.QUERY_PARAM_NAME, fParamValue);

        return links;
    }

    /**
     * The tag of a page of items, for a weak ETag: the same features, but
     * timeStamp differs, and Content-Encoding may.
     *
     * @param rawQuery query of the request as it was sent, null if none
     * @return null if the version of the collection is not known, or the response may come from a cache that is older
     */
    public String getCollectionItemsTag(GetFeatureRequest request, String path, String rawQuery) {
        FeatureType ft = request.getCollections().get(0).getFt();
        String version = ft.getVersion();
        if (version == null || ft.getCacheSettings() != null) {
            return null;
        }
        // Links have the address of the service, and the language and the format may have been negotiated
        String key = String.join("\n",
                version,
                service.getCurrentServerURL(request.getQueryHeaders()::get),
                path,
                String.valueOf(rawQuery),
                request.getFormat().getId(),
                String.valueOf(request.getQueryParam(LangParam.PARAM_NAME)));
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(Arrays.copyOf(hash, 16));
        } catch (NoSuchAlgorithmException e) {
            // Every JVM has SHA-256
            throw new IllegalStateException(e);
        }
    }

    public int getNumberMatched(GetFeatureRequest request) throws Exception {
        GetFeatureCollection c = request.getCollections().get(0);
        return c.getFt().getFeatureProducer().getNumberMatched(request, c);
    }

    /**
     * Streams the requested page into out with a writer that is taken once
     * the query has been made. A next link, if there is a next page, is appended to links. After a failure nothing more
     * is written, so that the result does not look whole.
     */
    public void writeCollectionItems(GetFeatureRequest request, List<Link> links, Supplier<FeatureCollectionWriter> writers,
            OutputStream out, RequestTelemetry ftt) throws Exception {
        GetFeatureCollection c = request.getCollections().get(0);
        FeatureType ft = c.getFt();
        FeatureProducer producer = ft.getFeatureProducer();

        SRIDCode srid = service.getSridCode(request.getSRID()).orElseThrow();

        AbandonableOutputStream body = new AbandonableOutputStream(out);
        try (FeatureStream features = producer.getFeatures(request, c);
                FeatureCollectionWriter writer = writers.get();
                TelemetrySpan span = ftt.span();
                AutoCloseable cut = body::abandonUnlessWritten) {
            // Buffer some features here so there's higher chance of not being committed to 200 OK response if something goes wrong
            features.hasNext();

            writer.init(body, srid);
            writer.startFeatureCollection(ft, c.getName(), c.getWrittenProperties());
            WriteReport report = writeFeatureCollection(writer, c.getProperties(), features, request, c);
            writer.endFeatureCollection();
            if (report.next != null) {
                links.add(GetCollectionItemsUtil.getNextLink(c, report.next, links));
            }
            writer.end(true, links, report.numberReturned);
            body.setWritten();

            span.counts(report);
        }
    }

    /**
     * Writes the requested feature into out and closes the writer. The
     * telemetry covers that, but a failure of it is only logged.
     *
     * @return the links of the feature, or null, with nothing written, if there is no such feature
     */
    public List<Link> writeCollectionItem(GetFeatureRequest request, SingleFeatureWriter writer, OutputStream out)
            throws Exception {
        GetFeatureCollection c = request.getCollections().get(0);
        FeatureProducer producer = c.getFt().getFeatureProducer();

        try (TelemetrySpan span = new HarmlessSpan(() -> service.getTelemetry().forRequest(request).span())) {
            SRIDCode srid = service.getSridCode(request.getSRID()).orElseThrow();

            // The ValueProvider (and a geometry the writer caches until endFeature) may be a view
            // of the stream's cursor, so the feature is written while the stream is still open
            try (FeatureStream features = producer.getFeatures(request, c)) {
                if (!features.hasNext()) {
                    return null;
                }
                ValueProvider feature = features.next();
                writer.init(out, srid);
                writeFeature(writer, c.getProperties(), feature);
                writer.endFeature();
            }

            List<Link> links = getCollectionItemLinks(request);
            writer.end(true, links, 1);
            writer.close();

            span.counts(1);
            return links;
        }
    }

    /**
     * Streams the requested collections one after another into out until the
     * limit is reached. A next link, if there is a next page, is appended to links. After a failure nothing more is written, so
     * that the result does not look whole.
     */
    public void writeItems(GetFeatureRequest request, List<Link> links, SRIDCode srid,
            Supplier<FeatureCollectionWriter> writers, OutputStream out) throws Exception {
        AbandonableOutputStream body = new AbandonableOutputStream(out);
        try (FeatureCollectionWriter writer = writers.get(); AutoCloseable cut = body::abandonUnlessWritten) {
            final int totalLimit = request.getLimit();
            int written = 0;
            WriteReport report = null;

            writer.init(body, srid);

            List<GetFeatureCollection> collections = request.getCollections();
            int i = 0;
            for (; i < collections.size(); i++) {
                GetFeatureCollection c = collections.get(i);
                FeatureType ft = c.getFt();
                FeatureProducer source = ft.getFeatureProducer();
                try (FeatureStream features = source.getFeatures(request, c)) {
                    writer.startFeatureCollection(ft, c.getName(), c.getWrittenProperties());
                    report = writeFeatureCollection(writer, c.getProperties(), features, request, c);
                    written += report.numberReturned;
                    if (totalLimit != LimitParam.UNLIMITED) {
                        request.setLimit(totalLimit - written);
                    }
                    if (written == totalLimit) {
                        if (report.next != null) {
                            break;
                        }
                    }
                    writer.endFeatureCollection();
                }
            }

            if (report.next != null) {
                links.add(GetCollectionItemsUtil.getNextLink(collections.get(i), report.next, links, collections.subList(i, collections.size())));
            }
            writer.end(true, links, written);
            body.setWritten();
        }
    }

    protected GetFeatureRequest newRequest(String collectionId, FeatureType ft, OutputFormat format,
            ServiceRequest ctx) {
        GetFeatureRequest request = new GetFeatureRequest();
        request.setFormat(format);
        request.addPathParam("collectionId", collectionId);
        request.addCollection(new GetFeatureCollection(ft));
        request.setQueryHeaders(ctx.headers());

        getPropagatedQueryParams(ctx).forEach(request::addQueryParam);

        addLang(request, ctx);
        return request;
    }

    /**
     * HTML renders chrome that needs the negotiated language. Resolved here,
     * where both the lang parameter and Accept-Language are in hand, and put
     * on the request so that the links have it and the HTML writer can be
     * given it.
     */
    private void addLang(GetFeatureRequest request, ServiceRequest ctx) {
        String lang = resolveLang(ctx);
        if (lang != null) {
            request.addQueryParam(LangParam.PARAM_NAME, lang);
        }
    }

    protected void modify(GetFeatureRequest request, List<GetFeatureParam> params, ServiceRequest ctx)
            throws IllegalArgumentException {
        for (GetFeatureParam param : params) {
            param.modify(service, request, ctx.getQueryParameter(param.getParamName()));
        }
    }

    // A scan rather than a Set of the names: a dozen parameters, a few query keys, per request
    private static boolean isKnown(List<GetFeatureParam> parameters, String key) {
        for (int i = 0; i < parameters.size(); i++) {
            if (key.equals(parameters.get(i).getParamName())) {
                return true;
            }
        }
        return false;
    }

    protected void checkUnknownParameters(List<GetFeatureParam> parameters, ServiceRequest ctx)
            throws IllegalArgumentException {
        for (String key : ctx.queryParameters().keySet()) {
            if (key.equals(service.getApiKeyQueryParam())) {
                continue;
            }
            // The metadata resources take lang whether or not the service declares
            // languages, so the items do too. Feature data is not localized.
            if (LangParam.PARAM_NAME.equals(key)) {
                continue;
            }
            if (isKnown(parameters, key)) {
                continue;
            }
            String value = ctx.getQueryParameter(key);
            if (value == null || value.isEmpty()) {
                continue;
            }
            throw new IllegalArgumentException(String.format("Unknown parameter '%s'", key));
        }
    }

    protected static WriteReport writeFeatureCollection(FeatureCollectionWriter writer,
            List<HakunaProperty> properties, FeatureStream features, GetFeatureRequest request,
            GetFeatureCollection col) throws Exception {
        int limit = request.getLimit();
        if (limit == LimitParam.UNLIMITED) {
            return writeFeatureCollectionFully(writer, properties, features);
        }

        int numberReturned = 0;
        for (; numberReturned < limit; numberReturned++) {
            if (!features.hasNext()) {
                break;
            }
            writeFeature(writer, properties, features.next());
            writer.endFeature();
        }

        NextCursor next = null;
        if (numberReturned == limit && features.hasNext()) {
            next = col.getPaginationStrategy().getNextCursor(request, col, features.next());
        }

        features.close();

        return new WriteReport(numberReturned, next);
    }

    protected static WriteReport writeFeatureCollectionFully(FeatureCollectionWriter writer,
            List<HakunaProperty> properties, FeatureStream features) throws Exception {
        int numberReturned = 0;
        while (features.hasNext()) {
            ValueProvider feature = features.next();
            writeFeature(writer, properties, feature);
            writer.endFeature();
            numberReturned++;
        }
        return new WriteReport(numberReturned, null);
    }

    protected static void writeFeature(FeatureWriter writer, List<HakunaProperty> properties,
            ValueProvider feature) throws Exception {
        for (int i = 0, n = properties.size(); i < n; i++) {
            properties.get(i).write(feature, i, writer);
        }
    }

}
