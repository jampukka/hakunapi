package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.List;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.schemas.Queryables;
import fi.nls.hakunapi.core.schemas.SchemaDefinition;
import fi.nls.hakunapi.core.service.CollectionService;
import fi.nls.hakunapi.core.service.Localized;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.html.model.HTMLContext;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;

/** Queryables and schema of a collection of features, and the functions of filters */
class CollectionRoutes {

    private static final List<String> SCHEMA_HTML = List.of(MediaTypes.APPLICATION_SCHEMA, Dispatcher.HTML);
    private static final List<String> SCHEMA = List.of(MediaTypes.APPLICATION_SCHEMA);
    private static final List<String> JSON = List.of(Dispatcher.JSON);

    private final Dispatcher dispatcher;
    private final FeatureServiceConfig service;
    private final CollectionService collections;

    CollectionRoutes(Dispatcher dispatcher) {
        this.dispatcher = dispatcher;
        this.service = dispatcher.getService();
        this.collections = new CollectionService(service);
    }

    List<Route> getRoutes() {
        return List.of(
                new Route("/collections/{collectionId}/schema", this::schema),
                new Route("/collections/{collectionId}/queryables", this::queryables),
                new Route("/functions", this::functions));
    }

    private void queryables(Exchange ex) throws Exception {
        String type = ex.select(CoreRoutes.withoutHtmlIfDisabled(dispatcher, SCHEMA_HTML));
        if (type == null) {
            dispatcher.notAcceptable(ex);
            return;
        }
        ServiceRequest request = ex.getServiceRequest();
        Localized<Queryables> queryables = collections.getQueryables(ex.getPathParam("collectionId"), request);
        if (queryables == null) {
            dispatcher.error(ex, 404, "Unknown collection");
        } else if (Dispatcher.HTML.equals(type)) {
            dispatcher.html(ex, 200, new HTMLContext<>(service.localized(queryables.lang()), collections.getServerUrl(request),
                    queryables.content(), queryables.lang(), queryables.available()), Queryables.class, queryables.lang());
        } else {
            dispatcher.json(ex, 200, type, queryables.content(), queryables.lang());
        }
    }

    private void schema(Exchange ex) throws Exception {
        String type = ex.select(SCHEMA);
        if (type == null) {
            dispatcher.notAcceptable(ex);
            return;
        }
        Localized<SchemaDefinition> schema = collections.getSchema(ex.getPathParam("collectionId"), ex.getServiceRequest());
        if (schema == null) {
            // Without an entity, so the container's own error page
            ex.filter(null);
            ex.getResponse().sendError(404, "Not Found");
        } else {
            dispatcher.openapi(ex, 200, type, schema.content(), schema.lang());
        }
    }

    private void functions(Exchange ex) throws Exception {
        String type = ex.select(JSON);
        if (type == null) {
            dispatcher.notAcceptable(ex);
        } else {
            dispatcher.json(ex, 200, type, service.getFunctions(), null);
        }
    }

}
