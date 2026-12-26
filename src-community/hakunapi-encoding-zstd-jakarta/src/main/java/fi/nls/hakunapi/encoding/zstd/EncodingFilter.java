package fi.nls.hakunapi.encoding.zstd;

import java.io.IOException;
import java.util.List;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;

import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedBytes;
import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedOutput;

/**
 * Chooses the Content-Encoding by the request's Accept-Encoding: zstd, gzip or none. In place of GzipFilter, which does
 * not read the weights (RFC 9110, 12.5.3).
 */
@Priority(Priorities.HEADER_DECORATOR)
public class EncodingFilter implements ContainerResponseFilter {

    static final String ZSTD = AcceptEncoding.ZSTD;

    private final boolean zstd;

    /** @param zstd false offers gzip only */
    public EncodingFilter(boolean zstd) {
        this.zstd = zstd;
    }

    @Override
    public void filter(ContainerRequestContext request, ContainerResponseContext response) throws IOException {
        // As in GzipFilter: no entity (HEAD, 204, 304, a file sent by the container) has no encoding
        if (!response.hasEntity()) {
            return;
        }
        Object entity = response.getEntity();
        if (entity instanceof PreEncodedOutput || entity instanceof PreEncodedBytes) {
            vary(response); // GunzipInterceptor decodes it for a client without gzip
            return;
        }
        // Encoded by the resource, or a Content-Length promises the uncompressed body
        if (response.getHeaders().getFirst(HttpHeaders.CONTENT_ENCODING) != null
                || response.getHeaders().getFirst(HttpHeaders.CONTENT_LENGTH) != null) {
            return;
        }
        // images are compressed already (PNG, JPEG, WebP); SVG is text
        MediaType mediaType = response.getMediaType();
        if (mediaType != null && "image".equalsIgnoreCase(mediaType.getType())
                && !"svg+xml".equalsIgnoreCase(mediaType.getSubtype())) {
            return;
        }
        vary(response);
        String encoding = choose(request.getHeaders().get(HttpHeaders.ACCEPT_ENCODING), zstd);
        if (encoding != null) {
            response.getHeaders().putSingle(HttpHeaders.CONTENT_ENCODING, encoding);
        }
    }

    private static void vary(ContainerResponseContext response) {
        List<Object> values = response.getHeaders().get(HttpHeaders.VARY);
        if (values != null) {
            for (Object value : values) {
                for (String name : String.valueOf(value).split(",")) {
                    if ("*".equals(name.strip()) || HttpHeaders.ACCEPT_ENCODING.equalsIgnoreCase(name.strip())) {
                        return;
                    }
                }
            }
        }
        response.getHeaders().add(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING);
    }

    /** As {@link AcceptEncoding#choose} */
    public static String choose(List<String> acceptEncoding, boolean zstd) {
        return AcceptEncoding.choose(acceptEncoding, zstd);
    }

}
