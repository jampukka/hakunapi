package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.SchemaDefinition;
import fi.nls.hakunapi.core.service.CollectionService;
import fi.nls.hakunapi.core.service.Localized;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;

/**
 * langParam is declared for OpenAPI30Generator; the service reads lang off the
 * ServiceRequest.
 */
@Path("/collections")
public class GetCollectionSchemaImpl {

    @Inject
    private FeatureServiceConfig service;

    @GET
    @Path("/{collectionId}/schema")
    @Produces(MediaTypes.APPLICATION_SCHEMA)
    @ResponseClass(SchemaDefinition.class)
    public Response handle(
            @PathParam("collectionId") String collectionId,
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers) {
        Localized<SchemaDefinition> schema = new CollectionService(service).getSchema(collectionId,
                OperationUtil.toServiceRequest(uriInfo, headers));
        if (schema == null) {
            return Response.status(Response.Status.NOT_FOUND).build();
        }
        return OperationUtil.ok(schema.content(), schema.lang());
    }

}
