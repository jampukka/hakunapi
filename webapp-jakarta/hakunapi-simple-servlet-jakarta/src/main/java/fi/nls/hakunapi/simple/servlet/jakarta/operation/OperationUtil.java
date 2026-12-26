package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

import jakarta.ws.rs.NotAcceptableException;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.ResponseBuilder;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.core.Variant;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.extension.RequestContext;
import fi.nls.hakunapi.core.i18n.LangNegotiation;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.html.HTMLFeatureWriterBase;
import fi.nls.hakunapi.simple.servlet.jakarta.ResponseUtil;

public class OperationUtil {

    public static ServiceRequest toServiceRequest(UriInfo uriInfo, HttpHeaders headers) {
        return toServiceRequest(uriInfo, headers, null);
    }

    /** @param security null when the service has no use for who is asking */
    public static ServiceRequest toServiceRequest(UriInfo uriInfo, HttpHeaders headers, SecurityContext security) {
        return new ServiceRequest(uriInfo.getPath(), uriInfo.getQueryParameters(), () -> getAcceptableLanguages(headers),
                security == null ? null : security.getUserPrincipal(), toSimpleMap(headers.getRequestHeaders()),
                headers::getHeaderString);
    }

    /**
     * 200 with entity, and Content-Language when the resource was localized.
     */
    public static Response ok(Object entity, String lang) {
        return ok(entity, null, lang).build();
    }

    /**
     * As {@link #ok}, for collections, which may depend on who is asking.
     *
     * @param type null for the one that was negotiated
     */
    public static Response collections(FeatureServiceConfig service, Object entity, MediaType type, String lang) {
        ResponseBuilder rb = ok(entity, type, lang);
        if (isPerRequester(service)) {
            rb.header("Cache-Control", "private");
        }
        return rb.build();
    }

    private static ResponseBuilder ok(Object entity, MediaType type, String lang) {
        ResponseBuilder rb = Response.ok(entity);
        if (type != null) {
            rb.type(type);
        }
        if (lang != null) {
            rb.header("Content-Language", lang);
        }
        return rb;
    }

    /**
     * Accept-Language tags in order of preference, as plain strings for
     * LangNegotiation. The JAX-RS wildcard maps to Locale.ROOT, whose tag is
     * "und"; LangNegotiation treats that as no preference.
     */
    public static List<String> getAcceptableLanguages(HttpHeaders headers) {
        return headers.getAcceptableLanguages().stream()
                .map(Locale::toLanguageTag)
                .collect(Collectors.toList());
    }

    public static RequestContext getRequestContext(FeatureServiceConfig service, UriInfo uriInfo, HttpHeaders headers,
            SecurityContext security) {
        List<String> languages = new ArrayList<>();
        String lang = uriInfo.getQueryParameters().getFirst(LangParam.PARAM_NAME);
        if (lang != null && !lang.isBlank()) {
            languages.add(lang);
        }
        languages.addAll(getAcceptableLanguages(headers));
        return new RequestContext(service.getCurrentServerURL(headers::getHeaderString), uriInfo.getPath(), languages,
                security.getUserPrincipal(), headers::getHeaderString);
    }

    /** The 404 also of a collection that is hidden from the one asking: someone else may get another answer */
    public static Response unknownCollection(FeatureServiceConfig service) {
        Response notFound = ResponseUtil.exception(Status.NOT_FOUND, "Unknown collection");
        return isPerRequester(service)
                ? Response.fromResponse(notFound).header("Cache-Control", "private").build()
                : notFound;
    }

    public static boolean isPerRequester(FeatureServiceConfig service) {
        return service.getApiExtensions().stream().anyMatch(ApiExtension::isPerRequester);
    }

    public static OutputFormat determineOutputFormat(Request request, Collection<OutputFormat> outputFormats) {
        List<Variant> variants = outputFormats.stream()
                .map(f -> new MediaType(f.getMediaMainType(), f.getMediaSubType(), f.getMimeParameters()))
                .map(mediaType -> new Variant(mediaType, (String) null, (String) null))
                .collect(Collectors.toList());
        Variant bestVariant = request.selectVariant(variants);
        if (bestVariant != null) {
            MediaType reqMediaType = bestVariant.getMediaType();
            for (OutputFormat f : outputFormats) {
                MediaType fMediaType = new MediaType(f.getMediaMainType(), f.getMediaSubType(), f.getMimeParameters());
                if (reqMediaType.isCompatible(fMediaType)) {
                    return f;
                }
            }
        }
        return null;
    }

    public static Map<String, String> toSimpleMap(MultivaluedMap<String, String> requestHeaders) {
        // Create case insensitive map
        Map<String, String> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        requestHeaders.forEach((k, v) -> headers.put(k, v.get(0)));
        return headers;
    }

    /**
     * The format is null when neither Accept nor f named one we can produce.
     */
    public static void checkUnknownOutputFormat(GetFeatureRequest request) throws NotAcceptableException {
        if (request.getFormat() == null) {
            throw new NotAcceptableException();
        }
    }

    /**
     * HTML renders chrome (html lang, the language picker, lang on outgoing
     * links, the service) that the other formats have no use for. The page
     * heads itself with the collection title and description, so the writer
     * gets a localized type to display; the data path keeps the original.
     */
    public static void setPageContext(FeatureWriter writer, FeatureServiceConfig service, GetFeatureRequest request) {
        if (writer instanceof HTMLFeatureWriterBase html) {
            String lang = request.getQueryParam(LangParam.PARAM_NAME);
            FeatureServiceConfig localized = service.localized(lang);
            html.setLanguage(lang, service.getLanguages(), t -> localized.getCollection(t.getName()));
            html.setService(localized, service.getCurrentServerURL(request.getQueryHeaders()::get));
        }
    }

    public static FeatureCollectionWriter getFeatureCollectionWriter(FeatureServiceConfig service, GetFeatureRequest request) {
        FeatureCollectionWriter writer = request.getFormat().getFeatureCollectionWriter();
        setPageContext(writer, service, request);
        return writer;
    }

}
