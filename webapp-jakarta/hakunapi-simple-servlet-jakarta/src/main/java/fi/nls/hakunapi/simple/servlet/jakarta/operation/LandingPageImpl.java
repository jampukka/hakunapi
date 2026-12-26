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
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.Root;
import fi.nls.hakunapi.core.service.CapabilitiesService;
import fi.nls.hakunapi.core.service.Localized;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.html.model.HTMLContext;

/**
 * The lang parameters are declared for OpenAPI30Generator; the service reads
 * lang off the ServiceRequest.
 */
@Path("/")
public class LandingPageImpl {

    @Inject
    private FeatureServiceConfig service;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(Root.class)
    public Response handleJSON(
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers) {
        ServiceRequest request = OperationUtil.toServiceRequest(uriInfo, headers);
        Localized<Root> root = new CapabilitiesService(service).getLandingPage(request, MediaType.APPLICATION_JSON);
        return OperationUtil.ok(root.content(), root.lang());
    }

    @GET
    @Produces(MediaType.TEXT_HTML)
    // Response rather than HTMLContext so that Content-Language can be set;
    // OpenAPI30Generator reads the schema off ResponseClass when it sees Response
    @ResponseClass(Root.class)
    public Response handleHTML(
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers) {
        ServiceRequest request = OperationUtil.toServiceRequest(uriInfo, headers);
        CapabilitiesService capabilities = new CapabilitiesService(service);
        Localized<Root> root = capabilities.getLandingPage(request, MediaType.TEXT_HTML);
        HTMLContext<Root> html = new HTMLContext<>(service.localized(root.lang()), capabilities.getServerUrl(request),
                root.content(), root.lang(), root.available());
        // GenericEntity preserves HTMLContext<Root> as a ParameterizedType.
        // HTMLMessageBodyWriter picks the template off that type argument, so a bare
        // Response.ok(html) erases it and no writer matches.
        return OperationUtil.ok(new GenericEntity<HTMLContext<Root>>(html) {
        }, root.lang());
    }

}
