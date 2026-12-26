package fi.nls.hakunapi.core.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.extension.RequestContext;
import fi.nls.hakunapi.core.i18n.LangNegotiation;
import fi.nls.hakunapi.core.param.LangParam;

public abstract class ServiceBase {

    protected static final String APPLICATION_JSON = "application/json";
    protected static final String TEXT_HTML = "text/html";

    protected final FeatureServiceConfig service;

    protected ServiceBase(FeatureServiceConfig service) {
        this.service = service;
    }

    public String getServerUrl(ServiceRequest request) {
        return service.getCurrentServerURL(request.header());
    }

    /**
     * Resolves the language against the service's declared languages, also for
     * a resource that does not localize its own content but still has to
     * propagate the language through the links it renders.
     *
     * @return the resolved language, or null if the service is not localized
     */
    public String resolveLang(ServiceRequest request) {
        return LangNegotiation.resolve(service.getLanguages(), request.getQueryParameter(LangParam.PARAM_NAME), request.acceptLanguages().get());
    }

    /** The request as an API extension sees it: the lang parameter is the first of its languages */
    protected RequestContext toExtensionRequest(ServiceRequest request) {
        List<String> languages = new ArrayList<>();
        String lang = request.getQueryParameter(LangParam.PARAM_NAME);
        if (lang != null && !lang.isBlank()) {
            languages.add(lang);
        }
        languages.addAll(request.acceptLanguages().get());
        return new RequestContext(getServerUrl(request), request.path(), languages, request.user(), request.header());
    }

    /** Query parameters for the links of an extension's collections: lang as asked, the extension has its own languages */
    protected Map<String, String> getExtensionQueryParams(ServiceRequest request) {
        Map<String, String> queryParams = getPropagatedQueryParams(request);
        String lang = request.getQueryParameter(LangParam.PARAM_NAME);
        if (lang != null && !lang.isBlank()) {
            queryParams.put(LangParam.PARAM_NAME, lang);
        }
        return queryParams;
    }

    /**
     * Query parameters every link minted for this request carries along: the
     * API key, when the service has one configured and the request has it set.
     */
    protected Map<String, String> getPropagatedQueryParams(ServiceRequest request) {
        Map<String, String> queryParams = new LinkedHashMap<>();
        String apiKey = service.getApiKeyQueryParam();
        if (apiKey != null) {
            String v = request.getQueryParameter(apiKey);
            if (v != null && !v.isEmpty()) {
                queryParams.put(apiKey, v);
            }
        }
        return queryParams;
    }

}
