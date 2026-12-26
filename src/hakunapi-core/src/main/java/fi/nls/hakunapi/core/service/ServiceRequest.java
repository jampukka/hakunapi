package fi.nls.hakunapi.core.service;

import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * What a service reads from an incoming request, already decoded by the HTTP
 * layer.
 *
 * @param path of the resource, relative to the service's address
 * @param queryParameters decoded query parameters, multi-valued
 * @param acceptLanguages Accept-Language tags in order of preference, read when needed: a header that cannot be
 *        parsed fails only the resources that have languages
 * @param user who the container or a filter has authenticated, null if nobody
 * @param headers request headers, first value per name, looked up case-insensitively
 * @param header request header by name with all its values, comma separated, null if missing
 */
public record ServiceRequest(String path, Map<String, List<String>> queryParameters,
        Supplier<List<String>> acceptLanguages, Principal user, Map<String, String> headers, UnaryOperator<String> header) {

    public String getQueryParameter(String name) {
        List<String> values = queryParameters.get(name);
        return values == null || values.isEmpty() ? null : values.get(0);
    }

}
