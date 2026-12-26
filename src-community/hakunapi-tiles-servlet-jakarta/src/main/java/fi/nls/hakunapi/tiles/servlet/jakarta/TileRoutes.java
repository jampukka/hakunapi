package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.io.IOException;
import java.io.OutputStream;
import java.util.List;

import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.core.service.ClientGoneException;
import fi.nls.hakunapi.dispatcher.jakarta.Dispatcher;
import fi.nls.hakunapi.dispatcher.jakarta.Exchange;
import fi.nls.hakunapi.dispatcher.jakarta.Preconditions;
import fi.nls.hakunapi.dispatcher.jakarta.Route;
import fi.nls.hakunapi.dispatcher.jakarta.RouteHandler;

/** The paths of OGC API - Tiles without JAX-RS */
class TileRoutes {

    private static final Logger LOG = LoggerFactory.getLogger(TileRoutes.class);

    private static final String COLLECTION_TILES = "/collections/{collectionId}/tiles";
    private static final String MAP_TILES = "/collections/{collectionId}/map/tiles";
    private static final String DATASET_TILES = "/tiles";
    private static final String TILESET = "/{tileMatrixSetId}";
    private static final String TILE = "/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}";
    private static final String TILEJSON = "/{tileMatrixSetId}/tilejson.json";

    private static final List<String> JSON = List.of(Dispatcher.JSON);

    private final Dispatcher dispatcher;
    private final TileService tiles;
    private final TilesetService tilesets;

    TileRoutes(Dispatcher dispatcher, TileService tiles, TilesetService tilesets) {
        this.dispatcher = dispatcher;
        this.tiles = tiles;
        this.tilesets = tilesets;
    }

    List<Route> getTileMatrixSetRoutes() {
        return List.of(
                document("/tileMatrixSets", ex -> tilesets.getTileMatrixSets(ex.getServiceRequest())),
                document("/tileMatrixSets/{tileMatrixSetId}", ex -> tilesets.getTileMatrixSet(getTileMatrixSetId(ex))));
    }

    List<Route> getDatasetRoutes() {
        return List.of(
                document(DATASET_TILES, ex -> tilesets.getDatasetTilesets(ex.getServiceRequest())),
                document(DATASET_TILES + TILESET, ex -> tilesets.getDatasetTileset(getTileMatrixSetId(ex), ex.getServiceRequest())),
                document(DATASET_TILES + TILEJSON, ex -> tilesets.getDatasetTileJSON(getTileMatrixSetId(ex), ex.getServiceRequest())),
                tile(DATASET_TILES + TILE, ex -> tiles.getDatasetTile(getTileMatrixSetId(ex), ex.getPathParam("tileMatrix"),
                        ex.getPathLong("tileRow"), ex.getPathLong("tileCol"), ex.getQueryParam("collections"), ex::getQueryParam)));
    }

    List<Route> getCollectionRoutes() {
        return List.of(
                document(COLLECTION_TILES, ex -> tilesets.getCollectionTilesets(getCollectionId(ex), ex.getServiceRequest())),
                document(COLLECTION_TILES + TILESET,
                        ex -> tilesets.getCollectionTileset(getCollectionId(ex), getTileMatrixSetId(ex), ex.getServiceRequest())),
                document(COLLECTION_TILES + TILEJSON,
                        ex -> tilesets.getCollectionTileJSON(getCollectionId(ex), getTileMatrixSetId(ex), ex.getServiceRequest())),
                tile(COLLECTION_TILES + TILE, ex -> tiles.getCollectionTile(getCollectionId(ex), getTileMatrixSetId(ex),
                        ex.getPathParam("tileMatrix"), ex.getPathLong("tileRow"), ex.getPathLong("tileCol"), ex::getQueryParam)));
    }

    List<Route> getMapRoutes() {
        return List.of(
                document(MAP_TILES, ex -> tilesets.getMapTilesets(getCollectionId(ex), ex.getServiceRequest())),
                document(MAP_TILES + TILESET,
                        ex -> tilesets.getMapTileset(getCollectionId(ex), getTileMatrixSetId(ex), ex.getServiceRequest())),
                tile(MAP_TILES + TILE, ex -> tiles.getMapTile(getCollectionId(ex), getTileMatrixSetId(ex),
                        ex.getPathParam("tileMatrix"), ex.getPathLong("tileRow"), ex.getPathLong("tileCol"), ex::getQueryParam)));
    }

    private static String getCollectionId(Exchange ex) {
        return ex.getPathParam("collectionId");
    }

    private static String getTileMatrixSetId(Exchange ex) {
        return ex.getPathParam("tileMatrixSetId");
    }

    private interface Answerer<T> {

        T answer(Exchange ex) throws Exception;

    }

    private Route document(String path, Answerer<Object> answerer) {
        RouteHandler handler = ex -> {
            String type = ex.select(JSON);
            if (type == null) {
                dispatcher.notAcceptable(ex);
                return;
            }
            Object document = answerer.answer(ex);
            if (document instanceof FeaturesException error) {
                dispatcher.error(ex, HttpServletResponse.SC_NOT_FOUND, error);
            } else {
                dispatcher.json(ex, HttpServletResponse.SC_OK, type, document, null);
            }
        };
        return new Route(path, handler);
    }

    private Route tile(String path, Answerer<TileAnswer> answerer) {
        return new Route(path, ex -> {
            TileAnswer tile;
            try {
                tile = answerer.answer(ex);
            } catch (NumberFormatException e) {
                // A row or a column that is not a number: this is what the JAX-RS resources answer
                tile = TileAnswer.error(500, "HTTP 404 Not Found");
            }
            write(ex, tile);
        });
    }

    private void write(Exchange ex, TileAnswer tile) throws Exception {
        if (tile.cacheControl != null) {
            ex.setHeader("Cache-Control", tile.cacheControl);
        }
        if (tile.error != null) {
            if (tile.retryAfter != null) {
                ex.setHeader("Retry-After", tile.retryAfter.toString());
            }
            dispatcher.error(ex, tile.status, tile.error);
            return;
        }

        if (tile.etag != null) {
            ex.setHeader("ETag", tile.etag);
            int status = Preconditions.evaluate(ex.getRequest(), tile.etag);
            if (status != 0) {
                if (tile.range == null && tile.contentEncoding != null) {
                    ex.varyByStoredEncoding();
                }
                ex.begin(status);
                return;
            }
        }

        if (tile.range != null) {
            writeRange(ex, tile);
        } else if (tile.bytes != null) {
            if (tile.age != null) {
                ex.setHeader("Age", tile.age);
            }
            if (tile.contentEncoding != null) {
                ex.writeEncoded(HttpServletResponse.SC_OK, tile.mediaType, tile.bytes, tile.contentEncoding);
            } else {
                ex.write(HttpServletResponse.SC_OK, tile.mediaType, tile.bytes);
            }
        } else {
            writeParts(tile, tile.contentEncoding != null
                    ? ex.beginEncoded(HttpServletResponse.SC_OK, tile.mediaType, tile.contentEncoding)
                    : ex.begin(HttpServletResponse.SC_OK, tile.mediaType));
        }
    }

    /** Nothing is written here: the container or the front end sends the file */
    private static void writeRange(Exchange ex, TileAnswer tile) throws Exception {
        if (tile.contentEncoding != null) {
            ex.setHeader("Content-Encoding", tile.contentEncoding);
        }
        boolean sendfile = tile.range.sendfilePath() != null;
        if (sendfile) {
            ex.setContentLength(tile.length);
        } else {
            ex.setHeader(TileAnswer.X_ACCEL_REDIRECT, tile.getRedirectUri());
        }
        ex.getResponse().setContentType(tile.mediaType);
        ex.begin(HttpServletResponse.SC_OK);
        // Tomcat would send the file also after the headers of a HEAD
        if (sendfile && !ex.isHead()) {
            tile.setSendfile(ex.getRequest());
        }
    }

    private static void writeParts(TileAnswer tile, OutputStream out) throws IOException {
        try {
            for (int i = 0; i < tile.parts.size(); i++) {
                tile.parts.get(i).writeTo(out);
            }
        } catch (Exception e) {
            if (!ClientGoneException.isIn(e)) {
                LOG.warn("Failed to write tile", e);
            }
            throw new IOException(e);
        }
    }

}
