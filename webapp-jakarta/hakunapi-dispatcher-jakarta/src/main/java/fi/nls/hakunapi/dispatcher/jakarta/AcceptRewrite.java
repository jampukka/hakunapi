package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;
import fi.nls.hakunapi.core.MetadataFormat;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.extension.ApiExtension;

/**
 * The f query parameter is applied by rewriting the Accept header before the
 * request is matched, so that ordinary content negotiation picks the format.
 * Shared by the JAX-RS filter and the servlet dispatcher, which must agree.
 */
public class AcceptRewrite {

    public static final String F_QUERY_PARAM = "f";

    private static final String APPLICATION_JSON = "application/json";
    private static final String TEXT_HTML = "text/html";
    private static final String WILDCARD = "*/*";

    public static final List<String> DEFAULT_ACCEPT_VALUES =
            List.of(APPLICATION_JSON, MediaTypes.APPLICATION_GEOJSON,
                    MediaTypes.APPLICATION_SCHEMA, MediaTypes.APPLICATION_OPENAPI_V3,
                    WILDCARD);

    private final FeatureServiceConfig service;

    public AcceptRewrite(FeatureServiceConfig service) {
        this.service = service;
    }

    /**
     * @param f value of the f query parameter, may be null
     * @param accept the Accept header, may be null
     * @return the Accept header values to match with, null to leave the header as is
     * @throws IllegalArgumentException if f names no format, message is the 400 description
     */
    public List<String> rewrite(String f, String accept) throws IllegalArgumentException {
        String original = accept;
        if (!service.getMetadataFormats().contains(MetadataFormat.HTML)) {
            // no HTML writer is registered, so text/html must never win content negotiation
            accept = withoutHtml(accept);
        }
        if ((f == null || f.isBlank()) && (accept == null || accept.isBlank())) {
            // if f not present and accept header not present
            // => force json
            return DEFAULT_ACCEPT_VALUES;
        } else if (f == null || f.isBlank()) {
            return accept.equals(original) ? null : List.of(accept);
        }

        List<String> mediaTypeToPrefer = Arrays.stream(MetadataFormat.values())
                .filter(it -> it.id.equals(f))
                .filter(it -> service.getMetadataFormats().contains(it))
                .map(it -> it.contentTypes)
                .findAny()
                .orElseGet(() -> service.getOutputFormat(f) != null ? List.of(service.getOutputFormat(f).getMimeType()) : null);

        if (mediaTypeToPrefer == null) {
            mediaTypeToPrefer = extensionMediaTypes(f);
        }

        if (mediaTypeToPrefer == null) {
            throw new IllegalArgumentException("Invalid value for param '" + F_QUERY_PARAM + "', expected one of " + expectedValues());
        }
        return List.of(modifyAcceptHeader(accept, mediaTypeToPrefer));
    }

    private List<String> extensionMediaTypes(String f) {
        for (ApiExtension extension : service.getApiExtensions()) {
            List<String> mediaTypes = extension.getFormatMediaTypes().get(f);
            if (mediaTypes != null && !mediaTypes.isEmpty()) {
                return mediaTypes;
            }
        }
        return null;
    }

    private String expectedValues() {
        List<String> ids = new ArrayList<>();
        for (MetadataFormat format : service.getMetadataFormats()) {
            ids.add(format.id);
        }
        for (OutputFormat format : service.getOutputFormats()) {
            if (!ids.contains(format.getId())) {
                ids.add(format.getId());
            }
        }
        for (ApiExtension extension : service.getApiExtensions()) {
            for (String id : extension.getFormatMediaTypes().keySet()) {
                if (!ids.contains(id)) {
                    ids.add(id);
                }
            }
        }
        return ids.stream().collect(Collectors.joining(",", "[", "]"));
    }

    private static String withoutHtml(String accept) {
        if (accept == null || accept.isBlank()) {
            return accept;
        }
        List<String> kept = new ArrayList<>();
        for (String part : accept.split(",")) {
            String type = part.split(";")[0].trim().toLowerCase();
            if (type.equals(TEXT_HTML)) {
                continue;
            }
            kept.add(part.trim());
            if (type.equals(WILDCARD)) {
                // a bare wildcard would otherwise let text/html win; prefer json, keep wildcard as fallback
                kept.add(kept.size() - 1, APPLICATION_JSON + part.trim().substring(type.length()));
            }
        }
        return kept.isEmpty() ? null : String.join(", ", kept);
    }

    private static String modifyAcceptHeader(String accept, List<String> mediaTypeToPrefer) {
        String a = mediaTypeToPrefer.stream().collect(Collectors.joining(", "));
        return accept == null || accept.isBlank() ? a : a + ", " + accept;
    }

}
