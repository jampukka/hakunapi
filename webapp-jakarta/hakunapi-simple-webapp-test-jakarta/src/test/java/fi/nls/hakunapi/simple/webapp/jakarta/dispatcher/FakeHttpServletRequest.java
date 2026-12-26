package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import jakarta.servlet.http.HttpServletRequest;

/**
 * A request to the context /hakuna, with only the methods the dispatcher reads.
 */
public class FakeHttpServletRequest implements InvocationHandler {

    private static final String CONTEXT_PATH = "/hakuna";

    private final String method;
    private final String path;
    private final String query;
    private final Map<String, List<String>> headers = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);

    private FakeHttpServletRequest(String method, String path, String query, Map<String, List<String>> headers) {
        this.method = method;
        this.path = path;
        this.query = query;
        this.headers.putAll(headers);
    }

    /**
     * @param path  relative to the context path, e.g. /collections/fence/items
     * @param query raw query string, already URL-encoded, or null
     */
    public static HttpServletRequest create(String method, String path, String query, Map<String, List<String>> headers) {
        return (HttpServletRequest) Proxy.newProxyInstance(HttpServletRequest.class.getClassLoader(),
                new Class<?>[] { HttpServletRequest.class },
                new FakeHttpServletRequest(method, path, query, headers));
    }

    @Override
    public Object invoke(Object proxy, Method m, Object[] args) {
        switch (m.getName()) {
        case "getMethod": return method;
        case "getRequestURI": return CONTEXT_PATH + path;
        case "getContextPath": return CONTEXT_PATH;
        case "getQueryString": return query;
        case "getServletPath": return "";
        case "getPathInfo": return path;
        case "getHeader": {
            List<String> values = headers.get((String) args[0]);
            return values == null ? null : values.get(0);
        }
        case "getHeaders": {
            List<String> values = headers.get((String) args[0]);
            return values == null ? Collections.emptyEnumeration() : Collections.enumeration(values);
        }
        case "getUserPrincipal": return null;
        case "getHeaderNames": return Collections.enumeration(headers.keySet());
        default: throw new UnsupportedOperationException(m.getName());
        }
    }

}
