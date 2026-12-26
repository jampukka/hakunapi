package fi.nls.hakunapi.records;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.ConformanceClass;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.extension.ItemsProvider;
import fi.nls.hakunapi.core.extension.RequestContext;
import fi.nls.hakunapi.core.operation.ApiPath;
import fi.nls.hakunapi.core.operation.OperationImpl;
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.schemas.Crs;
import fi.nls.hakunapi.core.schemas.Extent;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.schemas.SpatialExtent;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.core.util.Links;
import fi.nls.hakunapi.dispatcher.jakarta.Dispatcher;
import fi.nls.hakunapi.dispatcher.jakarta.ItemRoutes;
import fi.nls.hakunapi.dispatcher.jakarta.Route;
import fi.nls.hakunapi.dispatcher.jakarta.RouteProvider;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;

/** OGC API - Records, Searchable Catalog: the catalogs of a {@link RecordSource} as collections of the service */
public class RecordsApiExtension implements ApiExtension, ItemsProvider, RouteProvider {

    private static final Logger LOG = LoggerFactory.getLogger(RecordsApiExtension.class);

    private static final String JSON = "application/json";
    private static final String HTML = "text/html";

    private final RecordSource source;
    private final boolean htmlEnabled;
    private final boolean featuresPublished;
    private final RecordsResponder responder;

    /**
     * @param htmlEnabled whether the service has the html output format
     * @param featuresPublished whether the service has the Features API, whose resources then pass on the requests
     *        for records. Otherwise this brings the resources itself.
     */
    public RecordsApiExtension(RecordSource source, boolean htmlEnabled, boolean featuresPublished) {
        this.source = source;
        this.htmlEnabled = htmlEnabled;
        this.featuresPublished = featuresPublished;
        this.responder = new RecordsResponder(source);
    }

    @Override
    public String getName() {
        return "OGC API - Records";
    }

    @Override
    public List<ConformanceClass> getConformanceClasses() {
        List<ConformanceClass> classes = new ArrayList<>();
        if (!featuresPublished) {
            // Required by the searchable catalog. Features lists them itself
            classes.add(ConformanceClass.COMMON_COLLECTIONS);
            classes.add(ConformanceClass.Core);
        }
        classes.add(ConformanceClass.RECORDS_RECORD_CORE);
        classes.add(ConformanceClass.RECORDS_RECORD_COLLECTION);
        classes.add(ConformanceClass.RECORDS_QUERY_PARAMETERS);
        classes.add(ConformanceClass.RECORDS_API);
        classes.add(ConformanceClass.RECORDS_API_ALTERNATIVE);
        classes.add(ConformanceClass.RECORDS_SEARCHABLE_CATALOG);
        classes.add(ConformanceClass.RECORDS_JSON);
        if (htmlEnabled) {
            classes.add(ConformanceClass.RECORDS_HTML);
        }
        classes.add(ConformanceClass.RECORDS_OAS30);
        return classes;
    }

    @Override
    public List<OperationImpl> getOperations() {
        return List.of(
                new OperationImpl(new GetRecordOperation(), featuresPublished ? RecordPath.class : RecordResource.class),
                new OperationImpl(new GetRecordsOperation(), featuresPublished ? RecordsPath.class : RecordsResource.class));
    }

    /** None when there are features, whose paths are the same: they pass on the requests for records */
    @Override
    public List<Route> getRoutes(Dispatcher dispatcher) {
        if (featuresPublished) {
            return List.of();
        }
        return List.of(
                new Route(RecordsPath.PATH, ex -> ItemRoutes.itemsOfExtension(dispatcher, ex, ex.getPathParam("catalogId"), null)),
                new Route(RecordPath.PATH,
                        ex -> ItemRoutes.itemsOfExtension(dispatcher, ex, ex.getPathParam("catalogId"), ex.getPathParam("recordId"))));
    }

    @Override
    public List<ApiPath> getApiPaths(FeatureServiceConfig service) {
        RecordPath record = new RecordPath();
        RecordsPath records = new RecordsPath();
        return List.of(
                new ApiPath(RecordPath.PATH, new GetRecordOperation(), record.getResponsesByContentType(service),
                        record.getParameters(RecordPath.PATH, service)),
                new ApiPath(RecordsPath.PATH, new GetRecordsOperation(), records.getResponsesByContentType(service),
                        records.getParameters(RecordsPath.PATH, service)));
    }

    @Override
    public Map<Class<?>, Object> getInjectables() {
        return Map.of(RecordsApiExtension.class, this);
    }

    @Override
    public List<Link> getLandingPageLinks(String baseUrl, Map<String, String> queryParams) {
        return List.of();
    }

    @Override
    public List<Link> getCollectionLinks(FeatureType ft, String baseUrl, Map<String, String> queryParams) {
        return List.of();
    }

    @Override
    public List<CollectionInfo> getCollections(String baseUrl, Map<String, String> queryParams) {
        // Who is asking is not known, so nobody
        return getCollections(new RequestContext(baseUrl, "", List.of(), null, name -> null), queryParams);
    }

    @Override
    public List<CollectionInfo> getCollections(RequestContext request, Map<String, String> queryParams) {
        List<Catalog> catalogs;
        try {
            catalogs = source.getCatalogs(request);
        } catch (Exception e) {
            // The other collections of the service do not depend on this
            LOG.warn("Failed to list the catalogs", e);
            return List.of();
        }
        List<CollectionInfo> collections = new ArrayList<>(catalogs.size());
        for (Catalog catalog : catalogs) {
            collections.add(toCollectionInfo(catalog, request.baseUrl(), queryParams));
        }
        return collections;
    }

    private CollectionInfo toCollectionInfo(Catalog catalog, String baseUrl, Map<String, String> queryParams) {
        String path = baseUrl + "/collections/" + catalog.id();
        String itemsPath = Links.getItemsPath(baseUrl, catalog.id());
        List<Link> links = new ArrayList<>();
        links.add(Links.getSelfLink(path, queryParams, JSON));
        links.add(Links.getAlternateLink(path, queryParams, MediaTypes.APPLICATION_OGC_CATALOG, "ogc-catalog"));
        if (htmlEnabled) {
            links.add(Links.getAlternateLink(path, queryParams, HTML, "html"));
        }
        links.add(getItemsLink(itemsPath, queryParams, RecordsResponder.GEOJSON));
        if (htmlEnabled) {
            links.add(getItemsLink(itemsPath, queryParams, HTML));
        }

        SpatialExtent spatial = catalog.bbox() == null ? null : new SpatialExtent(catalog.bbox(), Crs.CRS84);
        CollectionInfo info = new CollectionInfo(catalog.id(), catalog.title(), catalog.description(), links,
                new Extent(spatial, null), null, null);
        info.setItemType("record");
        info.setLang(catalog.language());
        info.setKeywords(catalog.keywords());
        info.setProperty("type", "Collection");
        catalog.properties().forEach(info::setProperty);
        return info;
    }

    private static Link getItemsLink(String path, Map<String, String> queryParams, String mediaType) {
        Link self = Links.getSelfLink(path, queryParams, mediaType);
        return new Link(self.getHref(), "items", mediaType, "The records of the catalog");
    }

    @Override
    public Answer getItems(FeatureServiceConfig service, String collectionId, String itemId, ServiceRequest request,
            Function<List<String>, String> negotiation) {
        return responder.answer(service, collectionId, itemId, request, negotiation);
    }

    @Override
    public boolean isPerRequester() {
        return !source.isPublic();
    }

    @Override
    public List<String> getCollectionIds(String resource) {
        // The OpenAPI document has a path template: the catalogs depend on who is asking
        return List.of();
    }

    @Override
    public Map<String, List<String>> getFormatMediaTypes() {
        return Map.of();
    }

    @Override
    public void close() throws IOException {
        source.close();
    }

}
