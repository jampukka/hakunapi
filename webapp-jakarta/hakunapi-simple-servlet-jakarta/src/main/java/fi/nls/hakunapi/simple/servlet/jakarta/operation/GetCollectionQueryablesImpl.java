package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.GenericEntity;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.operation.DynamicPathOperation;
import fi.nls.hakunapi.core.param.APIParam;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.Queryables;
import fi.nls.hakunapi.core.service.CollectionService;
import fi.nls.hakunapi.core.service.Localized;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.html.model.HTMLContext;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;

/**
 * The lang parameters are declared for OpenAPI30Generator; the service reads
 * lang off the ServiceRequest.
 */
@Path("/collections/{collectionId}/queryables")
public class GetCollectionQueryablesImpl implements DynamicPathOperation {

    @Inject
    private FeatureServiceConfig service;

    @Override
    public List<String> getValidPaths(FeatureServiceConfig service) {
        Collection<FeatureType> collections = service.getCollections();
        List<String> paths = new ArrayList<>(collections.size());
        for (FeatureType collection : collections) {
            paths.add("/collections/" + collection.getName() + "/queryables");
        }
        return paths;
    }

    @Override
    public List<? extends APIParam> getParameters(String path, FeatureServiceConfig service) {
        return List.of();
    }

    @GET
    @Produces(MediaTypes.APPLICATION_SCHEMA)
    @ResponseClass(Queryables.class)
    public Response handle(
            @PathParam("collectionId") String collectionId,
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers) {
        Localized<Queryables> queryables = get(collectionId, OperationUtil.toServiceRequest(uriInfo, headers));
        return OperationUtil.ok(queryables.content(), queryables.lang());
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    // Response rather than HTMLContext so that Content-Language can be set;
    // OpenAPI30Generator reads the schema off ResponseClass when it sees Response
    @ResponseClass(Queryables.class)
    public Response handleHTML(
            @PathParam("collectionId") String collectionId,
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers) {
        ServiceRequest request = OperationUtil.toServiceRequest(uriInfo, headers);
        Localized<Queryables> queryables = get(collectionId, request);
        HTMLContext<Queryables> html = new HTMLContext<>(service.localized(queryables.lang()),
                new CollectionService(service).getServerUrl(request),
                queryables.content(), queryables.lang(), queryables.available());
        // GenericEntity preserves HTMLContext<Queryables> as a ParameterizedType.
        // HTMLMessageBodyWriter picks the template off that type argument, so a
        // bare Response.ok(html) erases it and no writer matches.
        return OperationUtil.ok(new GenericEntity<HTMLContext<Queryables>>(html) {
        }, queryables.lang());
    }

    private Localized<Queryables> get(String collectionId, ServiceRequest request) {
        Localized<Queryables> queryables = new CollectionService(service).getQueryables(collectionId, request);
        if (queryables == null) {
            throw new NotFoundException("Unknown collection");
        }
        return queryables;
    }

}
