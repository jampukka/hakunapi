package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.GenericEntity;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.CollectionsContent;
import fi.nls.hakunapi.core.service.CollectionService;
import fi.nls.hakunapi.core.service.Localized;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.html.model.HTMLContext;

/**
 * The lang parameters are declared for OpenAPI30Generator; the service reads
 * lang off the ServiceRequest.
 */
@Path("/collections")
public class CollectionsMetadataImpl {

    @Inject
    private FeatureServiceConfig service;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(CollectionsContent.class)
    public Response handleJSON(
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        ServiceRequest request = OperationUtil.toServiceRequest(uriInfo, headers, security);
        Localized<CollectionsContent> content = new CollectionService(service).getCollections(request, MediaType.APPLICATION_JSON);
        return OperationUtil.collections(service, content.content(), null, content.lang());
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    // Response rather than HTMLContext so that Content-Language can be set;
    // OpenAPI30Generator reads the schema off ResponseClass when it sees Response
    @ResponseClass(CollectionsContent.class)
    public Response handleHTML(
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        ServiceRequest request = OperationUtil.toServiceRequest(uriInfo, headers, security);
        CollectionService collections = new CollectionService(service);
        Localized<CollectionsContent> content = collections.getCollections(request, MediaType.TEXT_HTML);
        HTMLContext<CollectionsContent> html = new HTMLContext<>(service.localized(content.lang()), collections.getServerUrl(request),
                content.content(), content.lang(), content.available());
        // GenericEntity preserves HTMLContext<CollectionsContent> as a ParameterizedType.
        // HTMLMessageBodyWriter picks the template off that type argument, so a bare
        // Response.ok(html) erases it and no writer matches.
        return OperationUtil.collections(service, new GenericEntity<HTMLContext<CollectionsContent>>(html) {
        }, null, content.lang());
    }

}
