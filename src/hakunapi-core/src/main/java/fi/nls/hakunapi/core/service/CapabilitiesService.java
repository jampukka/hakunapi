package fi.nls.hakunapi.core.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.ConformanceClass;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.MetadataFormat;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.ConformanceClasses;
import fi.nls.hakunapi.core.schemas.FunctionsContent;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.schemas.Root;
import fi.nls.hakunapi.core.util.Links;
import fi.nls.hakunapi.core.util.U;

/**
 * The landing page, conformance and functions resources.
 */
public class CapabilitiesService extends ServiceBase {

    private static final String OPENAPI_30 = "application/vnd.oai.openapi+json;version=3.0";

    public CapabilitiesService(FeatureServiceConfig service) {
        super(service);
    }

    /**
     * The landing page advertises the service's declared languages only. A
     * collection's schema-file languages are independent of locale=, so a
     * service may localize a collection without localizing its landing page,
     * and each resource advertises what it can actually serve.
     *
     * @param contentType media type of the representation, JSON or HTML
     */
    public Localized<Root> getLandingPage(ServiceRequest request, String contentType) {
        List<String> available = service.getLanguages();
        String lang = resolveLang(request);

        FeatureServiceConfig localizedService = service.localized(lang);

        String title = localizedService.getTitle();
        String description = localizedService.getDescription();
        String url = getServerUrl(request);

        // lang is added here rather than to getPropagatedQueryParams, which is
        // shared with feature-item operations where lang means nothing.
        // Root.Builder appends query to every link it builds, so this
        // propagates lang throughout.
        Map<String, String> queryParams = getPropagatedQueryParams(request);
        if (lang != null) {
            queryParams.put(LangParam.PARAM_NAME, lang);
        }
        String query = U.toQuery(queryParams);

        List<Link> additionalLinks = new ArrayList<>(localizedService.getAdditionalLinks());
        for (ApiExtension extension : service.getApiExtensions()) {
            additionalLinks.addAll(extension.getLandingPageLinks(url, queryParams));
        }

        boolean html = service.getMetadataFormats().contains(MetadataFormat.HTML);
        Root.Builder builder = new Root.Builder(title, description, url, query, contentType, lang);
        builder.attribution(localizedService.getAttribution());
        builder.keywords(localizedService.getKeywords());
        if (html) {
            builder.alternate(TEXT_HTML.equals(contentType) ? APPLICATION_JSON : TEXT_HTML);
        }
        boolean collections = service.getConformanceClasses().contains(ConformanceClass.COMMON_COLLECTIONS);
        builder.api(OPENAPI_30);
        if (collections) {
            builder.collections(APPLICATION_JSON);
        }
        builder.conformance(APPLICATION_JSON);
        if (html) {
            if (collections) {
                builder.collections(TEXT_HTML);
            }
            builder.conformance(TEXT_HTML);
        }
        Root root = builder
                .additionalLinks(additionalLinks)
                .additionalLinks(Links.getAlternateLangLinks(url + "/", queryParams, contentType, available, lang))
                .build();

        return new Localized<>(root, lang, available);
    }

    public ConformanceClasses getConformance() {
        return new ConformanceClasses(service.getConformanceClasses());
    }

    public FunctionsContent getFunctions() {
        return service.getFunctions();
    }

}
