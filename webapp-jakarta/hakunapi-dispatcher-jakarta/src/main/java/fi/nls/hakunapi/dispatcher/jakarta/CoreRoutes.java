package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.ArrayList;
import java.util.List;

import fi.nls.hakunapi.core.ConformanceClass;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.schemas.CollectionsContent;
import fi.nls.hakunapi.core.schemas.ConformanceClasses;
import fi.nls.hakunapi.core.schemas.Root;
import fi.nls.hakunapi.core.service.CapabilitiesService;
import fi.nls.hakunapi.core.service.CollectionService;
import fi.nls.hakunapi.core.service.Localized;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.html.model.HTMLContext;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;
import io.swagger.v3.oas.models.OpenAPI;

/** What every service has: the landing page, conformance, collections and the OpenAPI document */
class CoreRoutes {

    // The first one is the answer to a client that takes anything
    private static final List<String> HTML_JSON = List.of(Dispatcher.HTML, Dispatcher.JSON);
    private static final List<String> JSON_HTML = List.of(Dispatcher.JSON, Dispatcher.HTML);
    private static final List<String> COLLECTION = List.of(Dispatcher.JSON, MediaTypes.APPLICATION_OGC_CATALOG, Dispatcher.HTML);
    private static final List<String> COLLECTION_NOT_RECORDS = JSON_HTML;
    private static final List<String> OPENAPI = List.of(MediaTypes.APPLICATION_OPENAPI_V3);
    private static final List<String> HTML_OPENAPI = List.of(Dispatcher.HTML, MediaTypes.APPLICATION_OPENAPI_V3);
    private static final List<String> HTML = List.of(Dispatcher.HTML);

    private final Dispatcher dispatcher;
    private final FeatureServiceConfig service;
    private final CapabilitiesService capabilities;
    private final CollectionService collections;

    CoreRoutes(Dispatcher dispatcher) {
        this.dispatcher = dispatcher;
        this.service = dispatcher.getService();
        this.capabilities = new CapabilitiesService(service);
        this.collections = new CollectionService(service);
    }

    List<Route> getRoutes() {
        List<Route> routes = new ArrayList<>();
        routes.add(new Route("/", this::landingPage));
        if (service.getConformanceClasses().contains(ConformanceClass.COMMON_COLLECTIONS)) {
            routes.add(new Route("/collections", this::collections));
            routes.add(new Route("/collections/{collectionId}", this::collection));
        }
        routes.add(new Route("/conformance", this::conformance));
        routes.add(new Route("/api", ex -> api(ex, HTML_OPENAPI)));
        routes.add(new Route("/api.json", ex -> api(ex, OPENAPI)));
        routes.add(new Route("/api.html", ex -> api(ex, HTML)));
        return routes;
    }

    private void landingPage(Exchange ex) throws Exception {
        String type = ex.select(withoutHtmlIfDisabled(dispatcher, HTML_JSON));
        if (type == null) {
            dispatcher.notAcceptable(ex);
            return;
        }
        ServiceRequest request = ex.getServiceRequest();
        Localized<Root> root = capabilities.getLandingPage(request, type);
        if (Dispatcher.HTML.equals(type)) {
            dispatcher.html(ex, 200, new HTMLContext<>(service.localized(root.lang()), capabilities.getServerUrl(request),
                    root.content(), root.lang(), root.available()), Root.class, root.lang());
        } else {
            dispatcher.json(ex, 200, type, root.content(), root.lang());
        }
    }

    private void conformance(Exchange ex) throws Exception {
        String type = ex.select(withoutHtmlIfDisabled(dispatcher, JSON_HTML));
        if (type == null) {
            dispatcher.notAcceptable(ex);
            return;
        }
        ConformanceClasses conformance = capabilities.getConformance();
        if (Dispatcher.HTML.equals(type)) {
            ServiceRequest request = ex.getServiceRequest();
            String lang = capabilities.resolveLang(request);
            // No Content-Language: only the page around the classes is in some language
            dispatcher.html(ex, 200, new HTMLContext<>(service.localized(lang), capabilities.getServerUrl(request),
                    conformance, lang, service.getLanguages()), ConformanceClasses.class, null);
        } else {
            dispatcher.json(ex, 200, type, conformance, null);
        }
    }

    private void collections(Exchange ex) throws Exception {
        String type = ex.select(withoutHtmlIfDisabled(dispatcher, HTML_JSON));
        if (type == null) {
            dispatcher.notAcceptable(ex);
            return;
        }
        ServiceRequest request = ex.getServiceRequest();
        Localized<CollectionsContent> content = collections.getCollections(request, type);
        privateIfPerRequester(service, ex);
        if (Dispatcher.HTML.equals(type)) {
            dispatcher.html(ex, 200, new HTMLContext<>(service.localized(content.lang()), collections.getServerUrl(request),
                    content.content(), content.lang(), content.available()), CollectionsContent.class, content.lang());
        } else {
            dispatcher.json(ex, 200, type, content.content(), content.lang());
        }
    }

    private void collection(Exchange ex) throws Exception {
        String type = ex.select(withoutHtmlIfDisabled(dispatcher, COLLECTION));
        if (type == null) {
            dispatcher.notAcceptable(ex);
            return;
        }
        ServiceRequest request = ex.getServiceRequest();
        String id = ex.getPathParam("collectionId");
        Localized<CollectionInfo> info = null;
        if (!Dispatcher.HTML.equals(type)) {
            info = collections.getCollection(id, request, Dispatcher.JSON);
            if (info != null) {
                // OGC API - Records has a media type of its own, only for a collection of records
                type = ex.select("record".equals(info.content().getItemType()) ? COLLECTION : COLLECTION_NOT_RECORDS);
                if (type == null) {
                    dispatcher.notAcceptable(ex);
                    return;
                }
            }
        }
        if (Dispatcher.HTML.equals(type)) {
            info = collections.getCollection(id, request, type);
        }
        if (info == null) {
            unknownCollection(dispatcher, ex);
            return;
        }
        privateIfPerRequester(service, ex);
        if (Dispatcher.HTML.equals(type)) {
            // The collection may have a language of its own, the rest of the page is in the service's
            dispatcher.html(ex, 200, new HTMLContext<>(service.localized(collections.resolveLang(request)),
                    collections.getServerUrl(request), info.content(), info.lang(), info.available()), CollectionInfo.class, info.lang());
        } else {
            dispatcher.json(ex, 200, type, info.content(), info.lang());
        }
    }

    private void api(Exchange ex, List<String> produces) throws Exception {
        String type = ex.select(withoutHtmlIfDisabled(dispatcher, produces));
        if (type == null) {
            dispatcher.notAcceptable(ex);
        } else if (Dispatcher.HTML.equals(type)) {
            // The page reads the document itself
            dispatcher.html(ex, 200, new HTMLContext<>(service, service.getCurrentServerURL(ex::getHeader), new OpenAPI()),
                    OpenAPI.class, null);
        } else {
            // Made for each request: the collections may be others than a moment ago
            dispatcher.openapi(ex, 200, type, new ApiDocument(service).create(ex::getHeader, dispatcher::isServed), null);
        }
    }

    static List<String> withoutHtmlIfDisabled(Dispatcher dispatcher, List<String> produces) {
        return dispatcher.isHtmlEnabled() ? produces : produces.stream().filter(it -> !Dispatcher.HTML.equals(it)).toList();
    }

    /** The 404 also of a collection that is hidden from the one asking: someone else may get another answer */
    static void unknownCollection(Dispatcher dispatcher, Exchange ex) throws Exception {
        privateIfPerRequester(dispatcher.getService(), ex);
        dispatcher.error(ex, 404, "Unknown collection");
    }

    private static void privateIfPerRequester(FeatureServiceConfig service, Exchange ex) {
        for (ApiExtension extension : service.getApiExtensions()) {
            if (extension.isPerRequester()) {
                ex.setHeader("Cache-Control", "private");
                return;
            }
        }
    }

}
