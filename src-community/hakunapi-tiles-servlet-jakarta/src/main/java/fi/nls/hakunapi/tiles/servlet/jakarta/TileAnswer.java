package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.util.List;
import java.util.zip.CRC32C;

import jakarta.servlet.http.HttpServletRequest;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.tiles.AcceleratedTilesets;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileUpstreamException;
import fi.nls.hakunapi.tiles.TilesServiceConfig;

/**
 * A tile, or why there is none, before it is a response of either way of serving. A tile is bytes, something that is
 * written as it is made, or a range of a file that the container or a front end sends.
 */
final class TileAnswer {

    private static final Logger LOG = LoggerFactory.getLogger(TileAnswer.class);

    static final String X_ACCEL_REDIRECT = "X-Accel-Redirect";

    private static final String SENDFILE_FILENAME = "org.apache.tomcat.sendfile.filename";
    private static final String SENDFILE_START = "org.apache.tomcat.sendfile.start";
    private static final String SENDFILE_END = "org.apache.tomcat.sendfile.end";

    /** null for a tile */
    FeaturesException error;
    int status = 200;
    /** Seconds, null if not known */
    Long retryAfter;

    String mediaType;
    String contentEncoding;
    /** null for none */
    String cacheControl;
    /** null for none */
    String etag;
    String age;

    byte[] bytes;
    /** Written one after another, which composes a vector tile */
    List<Tile> parts;
    AcceleratedTilesets.Entry range;
    long offset;
    int length;

    private TileAnswer() {
        // See the static methods
    }

    static TileAnswer error(int status, String message) {
        TileAnswer answer = new TileAnswer();
        answer.status = status;
        answer.error = new FeaturesException(status, message);
        return answer;
    }

    static TileAnswer notFound(String message) {
        return error(404, message);
    }

    /**
     * A tile source's failure: a {@link TileUpstreamException} keeps its status (with Retry-After when given), anything
     * else is 500. The message of the exception is not told, it may name the upstream.
     */
    static TileAnswer failure(Exception e) {
        if (e instanceof TileUpstreamException u) {
            // a source's cause must be safe to log: no URL with credentials in its message
            LOG.warn("Tile upstream failed ({}): {}", u.getStatus(), u.getMessage(), u.getCause());
            TileAnswer answer = error(u.getStatus(), switch (u.getStatus()) {
            case 404 -> "Tile not found";
            case 504 -> "Upstream tile service timed out";
            default -> "Upstream tile service failed";
            });
            answer.cacheControl = "no-store"; // an outage must not stay in caches
            answer.retryAfter = u.getRetryAfterSeconds();
            return answer;
        }
        LOG.warn(e.getMessage(), e);
        return error(500, "Internal server error");
    }

    /**
     * cacheControl is the configured one or null, the tile's own wins. A stored tile gets the default when there is
     * neither. A streamed one is rendered from live data and gets none.
     */
    static TileAnswer of(Tile tile, String defaultMediaType, String cacheControl) {
        TileAnswer answer = new TileAnswer();
        answer.mediaType = tile.getMediaType() != null ? tile.getMediaType() : defaultMediaType;
        answer.contentEncoding = tile.getContentEncoding();
        String own = tile.getCacheControl();
        answer.cacheControl = own != null ? own : cacheControl;
        if (tile.getLength() < 0) {
            answer.parts = List.of(tile);
            return answer;
        }
        try {
            answer.bytes = tile.getBytes();
        } catch (Exception e) {
            LOG.warn("Failed to read tile", e);
            return error(500, "Failed to read tile");
        }
        if (tile.isStored()) {
            answer.cacheControl = storedCacheControl(answer.cacheControl);
        }
        answer.etag = etag(own != null ? tile.getETag() : null, answer.bytes);
        answer.age = tile.getAge();
        return answer;
    }

    /** @param parts none of which is encoded */
    static TileAnswer compose(List<Tile> parts, String mediaType, String cacheControl) {
        if (parts.size() == 1) {
            return of(parts.get(0), mediaType, cacheControl);
        }
        TileAnswer answer = new TileAnswer();
        answer.mediaType = mediaType;
        answer.cacheControl = cacheControl;
        answer.parts = parts;
        return answer;
    }

    static TileAnswer range(AcceleratedTilesets.Entry entry, long offset, int length, String cacheControl) {
        TileAnswer answer = new TileAnswer();
        answer.range = entry;
        answer.offset = offset;
        answer.length = length;
        answer.mediaType = entry.mediaType();
        answer.contentEncoding = entry.contentEncoding();
        answer.cacheControl = cacheControl;
        // the bytes are not read here: the position identifies the content only within one version of the file
        answer.etag = entry.version() == null ? null : "W/\"" + offset + "-" + length + "-" + entry.version() + '"';
        return answer;
    }

    String getRedirectUri() {
        return range.redirectUri(offset, length, contentEncoding);
    }

    void setSendfile(HttpServletRequest request) {
        request.setAttribute(SENDFILE_FILENAME, range.sendfilePath());
        request.setAttribute(SENDFILE_START, offset);
        request.setAttribute(SENDFILE_END, offset + length);
    }

    static String storedCacheControl(String configured) {
        return configured != null ? configured : TilesServiceConfig.DEFAULT_CACHE_CONTROL;
    }

    /** Weak, as what is compressed on the way is another representation of the same tile under this tag */
    private static String etag(String own, byte[] bytes) {
        if (own != null) {
            if (isTag(own)) {
                return own;
            }
            LOG.debug("Ignoring malformed upstream ETag {}", own);
        }
        CRC32C crc = new CRC32C();
        crc.update(bytes);
        return "W/\"" + Long.toHexString(crc.getValue()) + '-' + bytes.length + '"';
    }

    private static boolean isTag(String s) {
        int start = s.startsWith("W/") ? 2 : 0;
        int end = s.length() - 1;
        return end > start && s.charAt(start) == '"' && s.indexOf('"', start + 1) == end;
    }

}
