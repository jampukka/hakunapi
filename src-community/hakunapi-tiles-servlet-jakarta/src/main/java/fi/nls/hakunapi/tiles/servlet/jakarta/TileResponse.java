package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.io.IOException;
import java.util.List;

import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.StreamingOutput;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedBytes;
import fi.nls.hakunapi.simple.servlet.jakarta.PreEncodedOutput;
import fi.nls.hakunapi.tiles.Tile;

/** Tiles, and the documents of them, as responses of JAX-RS. {@link TileRoutes} is the same without it. */
public final class TileResponse {
    private static final Logger LOG = LoggerFactory.getLogger(TileResponse.class);

    private TileResponse() {}

    /** The answer to a tile source's failure: its body never carries the exception's message, which may name the upstream */
    public static Response error(Exception e) {
        return toResponse(TileAnswer.failure(e), null);
    }

    /**
     * cacheControl is the configured one or null, the tile's own wins; request may be null, then nothing is a 304.
     * A stored tile gets the default when there is neither. A streamed one is rendered from live data and gets none.
     */
    public static Response ok(Tile tile, String defaultMediaType, String cacheControl, Request request) {
        return toResponse(TileAnswer.of(tile, defaultMediaType, cacheControl), request);
    }

    static Response document(Object document) {
        return document instanceof FeaturesException
                ? Response.status(404).entity(document).type(MediaType.APPLICATION_JSON).build()
                : Response.ok(document).build();
    }

    static Response toResponse(TileAnswer tile, Request request) {
        if (tile.error != null) {
            return Response.status(tile.status)
                    .entity(tile.error)
                    .type(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.CACHE_CONTROL, tile.cacheControl)
                    .header(HttpHeaders.RETRY_AFTER, tile.retryAfter)
                    .build();
        }

        EntityTag tag = tile.etag == null ? null : EntityTag.valueOf(tile.etag);
        Response.ResponseBuilder rb = null;
        if (request != null && tag != null) {
            try {
                rb = request.evaluatePreconditions(tag);
            } catch (RuntimeException e) {
                if (tile.range != null) {
                    throw e;
                }
                // A header that does not parse
                return error(e);
            }
        }
        if (rb != null) {
            return rb.tag(tag).header(HttpHeaders.CACHE_CONTROL, tile.cacheControl).build();
        }

        rb = Response.ok()
                .type(tile.mediaType)
                .tag(tag)
                .header(HttpHeaders.CACHE_CONTROL, tile.cacheControl)
                .header(HttpHeaders.CONTENT_ENCODING, tile.contentEncoding);
        boolean preEncoded = tile.contentEncoding != null;
        if (tile.range != null) {
            if (tile.range.sendfilePath() != null) {
                rb.header(HttpHeaders.CONTENT_LENGTH, tile.length);
            } else {
                rb.header(TileAnswer.X_ACCEL_REDIRECT, tile.getRedirectUri());
            }
        } else if (tile.bytes != null) {
            rb.entity(preEncoded ? new PreEncodedBytes(tile.bytes) : tile.bytes)
                    .header(HttpHeaders.CONTENT_LENGTH, tile.bytes.length)
                    .header("Age", tile.age);
        } else {
            StreamingOutput body = stream(tile.parts);
            rb.entity(preEncoded ? (PreEncodedOutput) body::write : body);
        }
        return rb.build();
    }

    private static StreamingOutput stream(List<Tile> parts) {
        return out -> {
            try {
                for (int i = 0; i < parts.size(); i++) {
                    parts.get(i).writeTo(out);
                }
            } catch (Exception e) {
                LOG.warn("Failed to write tile", e);
                throw new IOException(e);
            }
        };
    }
}
