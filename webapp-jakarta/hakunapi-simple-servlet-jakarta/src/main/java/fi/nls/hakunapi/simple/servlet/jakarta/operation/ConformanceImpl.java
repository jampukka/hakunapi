package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.ConformanceClasses;
import fi.nls.hakunapi.core.service.CapabilitiesService;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.html.model.HTMLContext;

@Path("/conformance")
public class ConformanceImpl {

    @Inject
    private FeatureServiceConfig service;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public ConformanceClasses handle() {
        return new CapabilitiesService(service).getConformance();
    }

    /**
     * This resource has no localized content of its own beyond the service
     * title in the page title, but it carries the language so that its breadcrumbs and its language picker keep it: without
     * that, navigating here from a localized page and back would silently drop
     * the language. langParam is declared for OpenAPI30Generator; the service
     * reads lang off the ServiceRequest.
     */
    @GET
    @Produces(MediaType.TEXT_HTML)
    public HTMLContext<ConformanceClasses> handleHTML(
            @QueryParam("lang") @ParamClass(LangParam.class) String langParam,
            @Context UriInfo uriInfo,
            @Context HttpHeaders headers) {
        ServiceRequest request = OperationUtil.toServiceRequest(uriInfo, headers);
        CapabilitiesService capabilities = new CapabilitiesService(service);
        String lang = capabilities.resolveLang(request);
        return new HTMLContext<>(service.localized(lang), capabilities.getServerUrl(request),
                capabilities.getConformance(), lang, service.getLanguages());
    }

}
