package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotAcceptableException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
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
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.service.CollectionService;
import fi.nls.hakunapi.core.service.Localized;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.html.model.HTMLContext;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;

/**
 * The lang parameters are declared for OpenAPI30Generator; the service reads
 * lang off the ServiceRequest.
 */
@Path("/collections")
public class CollectionMetadataImpl {

    @Inject
    private FeatureServiceConfig service;

    @GET
    @Path("/{collectionId}")
    @Produces({ MediaType.APPLICATION_JSON, MediaTypes.APPLICATION_OGC_CATALOG })
    @ResponseClass(CollectionInfo.class)
    public Response handle(
            @PathParam("collectionId") String collectionId,
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        ServiceRequest request = OperationUtil.toServiceRequest(uriInfo, headers, security);
        Localized<CollectionInfo> info = new CollectionService(service).getCollection(collectionId, request,
                MediaType.APPLICATION_JSON);
        if (info == null) {
            return OperationUtil.unknownCollection(service);
        }

        MediaType json = getJsonType(info.content(), headers);
        if (json == null) {
            return handleHTML(collectionId, langParam, uriInfo, headers, security);
        }
        return OperationUtil.collections(service, info.content(), json, info.lang());
    }

    @GET
    @Path("/{collectionId}")
    @Produces(MediaType.TEXT_HTML)
    // Response rather than HTMLContext so that Content-Language can be set;
    // OpenAPI30Generator reads the schema off ResponseClass when it sees Response
    @ResponseClass(CollectionInfo.class)
    public Response handleHTML(
            @PathParam("collectionId") String collectionId,
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        ServiceRequest request = OperationUtil.toServiceRequest(uriInfo, headers, security);
        CollectionService collections = new CollectionService(service);
        Localized<CollectionInfo> info = collections.getCollection(collectionId, request, MediaType.TEXT_HTML);
        if (info == null) {
            return OperationUtil.unknownCollection(service);
        }

        // The collection may have a language of its own, the rest of the page is in the service's
        HTMLContext<CollectionInfo> html = new HTMLContext<>(service.localized(collections.resolveLang(request)),
                collections.getServerUrl(request), info.content(), info.lang(), info.available());

        // GenericEntity preserves HTMLContext<CollectionInfo> as a ParameterizedType.
        // HTMLMessageBodyWriter picks the template off that type argument, so a bare
        // Response.ok(html) erases it and no writer matches.
        return OperationUtil.collections(service, new GenericEntity<HTMLContext<CollectionInfo>>(html) {
        }, MediaType.TEXT_HTML_TYPE, info.lang());
    }

    /**
     * OGC API - Records has a media type of its own, only for a collection of records. JAX-RS negotiates before the
     * collection is known, so a request for another collection may get here with it.
     *
     * @return null if the client would rather have HTML
     */
    private static MediaType getJsonType(CollectionInfo info, HttpHeaders headers) throws NotAcceptableException {
        MediaType catalog = MediaType.valueOf(MediaTypes.APPLICATION_OGC_CATALOG);
        for (MediaType acceptable : headers.getAcceptableMediaTypes()) {
            if (acceptable.isCompatible(MediaType.APPLICATION_JSON_TYPE)) {
                return MediaType.APPLICATION_JSON_TYPE;
            }
            if (acceptable.isCompatible(catalog) && "record".equals(info.getItemType())) {
                return catalog;
            }
            if (acceptable.isCompatible(MediaType.TEXT_HTML_TYPE)) {
                return null;
            }
        }
        throw new NotAcceptableException();
    }

}
