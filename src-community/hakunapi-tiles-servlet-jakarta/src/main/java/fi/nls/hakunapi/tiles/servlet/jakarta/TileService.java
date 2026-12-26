package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.tiles.AcceleratedTilesets;
import fi.nls.hakunapi.tiles.MapTileLayer;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileLocator;
import fi.nls.hakunapi.tiles.TilesServiceConfig;
import fi.nls.hakunapi.tiles.VectorTileLayer;

/** Finds the tile that is asked for. The query is asked for a parameter by name, and gives null if there is none. */
class TileService {

    static final String VECTOR_TILE = "application/vnd.mapbox-vector-tile";
    static final String PNG = "image/png";

    private static final Logger LOG = LoggerFactory.getLogger(TileService.class);

    private final FeatureServiceConfig service;
    private final TilesServiceConfig tiles;
    private final AcceleratedTilesets accelerated;

    TileService(FeatureServiceConfig service, TilesServiceConfig tiles, AcceleratedTilesets accelerated) {
        this.service = service;
        this.tiles = tiles;
        this.accelerated = accelerated;
    }

    TileAnswer getCollectionTile(String collectionId, String tileMatrixSetId, String tileMatrix, long tileRow, long tileCol,
            UnaryOperator<String> query) {
        VectorTileLayer layer = tiles.getVectorLayer(collectionId).orElse(null);
        if (layer == null || !layer.isCollectionTileset()) {
            return TileAnswer.notFound("Collection has no tiles");
        }
        if (!layer.supportsTileMatrixSet(tileMatrixSetId)) {
            return TileAnswer.notFound("Unsupported tileMatrixSetId");
        }
        String mediaType = getMediaType(layer);
        try {
            List<String> ids = layer.getCollectionIds();
            List<FeatureType> collections = new ArrayList<>(ids.size());
            for (int i = 0; i < ids.size(); i++) {
                FeatureType ft = getCollection(service, tiles, ids.get(i));
                if (ft != null) {
                    collections.add(ft);
                }
            }
            Tile tile = layer.getSource()
                    .getTile(layer, tileMatrixSetId, tileMatrix, tileRow, tileCol, collections, mediaType,
                            getParams(layer.getSource().getPassthroughParams(layer), query))
                    .orElse(null);
            return tile == null
                    ? TileAnswer.notFound("Tile not found")
                    : TileAnswer.of(tile, mediaType, tiles.getCacheControl(collectionId));
        } catch (Exception e) {
            return TileAnswer.failure(e);
        }
    }

    TileAnswer getMapTile(String collectionId, String tileMatrixSetId, String tileMatrix, long tileRow, long tileCol,
            UnaryOperator<String> query) {
        MapTileLayer layer = tiles.getMapLayer(collectionId).orElse(null);
        if (layer == null) {
            return TileAnswer.notFound("Collection has no map tiles");
        }
        if (!layer.supportsTileMatrixSet(tileMatrixSetId)) {
            return TileAnswer.notFound("Unsupported tileMatrixSetId");
        }
        String mediaType = layer.getMediaTypes().isEmpty() ? PNG : layer.getMediaTypes().get(0);
        try {
            Tile tile = layer.getSource()
                    .getTile(layer, tileMatrixSetId, tileMatrix, tileRow, tileCol, mediaType,
                            getParams(layer.getSource().getPassthroughParams(layer), query))
                    .orElse(null);
            return tile == null
                    ? TileAnswer.notFound("Tile not found")
                    : TileAnswer.of(tile, mediaType, tiles.getCacheControl(collectionId));
        } catch (Exception e) {
            return TileAnswer.failure(e);
        }
    }

    /** @param collectionsParam narrows the tile to these collections, null for all */
    TileAnswer getDatasetTile(String tileMatrixSetId, String tileMatrix, long tileRow, long tileCol, String collectionsParam,
            UnaryOperator<String> query) {
        List<VectorTileLayer> layers = participatingLayers(tileMatrixSetId);
        if (layers.isEmpty()) {
            return TileAnswer.notFound("Unsupported tileMatrixSetId");
        }
        if (collectionsParam != null && service.getCollections().isEmpty()) {
            return TileAnswer.error(400, "The collections parameter is not supported");
        }
        Set<String> requested = parseCollections(collectionsParam);

        if (requested != null) {
            VectorTileLayer stored = firstStoredLayer(layers, requested);
            if (stored != null) {
                return TileAnswer.error(400, "Tileset " + stored.getId()
                        + " serves stored tiles and cannot be narrowed by collections");
            }
        } else if (layers.size() == 1) {
            AcceleratedTilesets.Entry entry = accelerated.get(layers.get(0).getId());
            if (entry != null) {
                return range(entry, tileMatrix, tileRow, tileCol,
                        TileAnswer.storedCacheControl(tiles.getCacheControl(layers.get(0).getId())));
            }
        }

        String mediaType = getMediaType(layers.get(0));
        try {
            Set<String> rendered = new LinkedHashSet<>();
            List<Tile> parts = new ArrayList<>(layers.size());
            String cacheControl = tiles.getCacheControl();
            for (int i = 0; i < layers.size(); i++) {
                VectorTileLayer layer = layers.get(i);
                if (requested != null && !contributes(layer, requested)) {
                    continue;
                }
                // a source that does not need collections renders its whole dataset, unless the request narrows it
                // or other layers could render the same collections
                boolean resolve = requested != null || layers.size() > 1 || layer.getSource().needsCollections(layer);
                List<FeatureType> collections = resolve ? resolveCollections(layer, rendered, requested) : List.of();
                if (resolve && collections.isEmpty()) {
                    continue;
                }
                Tile tile = layer.getSource()
                        .getTile(layer, tileMatrixSetId, tileMatrix, tileRow, tileCol, collections, mediaType,
                                getParams(layer.getSource().getPassthroughParams(layer), query))
                        .orElse(null);
                if (tile != null) {
                    // a tile of one layer is cached as that layer's, a composed one as the service's
                    cacheControl = parts.isEmpty() ? tiles.getCacheControl(layer.getId()) : tiles.getCacheControl();
                    parts.add(tile);
                }
            }
            if (parts.isEmpty()) {
                return TileAnswer.notFound("Tile not found");
            }
            String encoding = parts.size() > 1 ? firstEncoding(parts) : null;
            if (encoding != null) {
                return TileAnswer.error(409, "This dataset composes a tile from"
                        + " several tilesets, one of which serves " + encoding + "-encoded tiles"
                        + " that cannot be composed");
            }
            return TileAnswer.compose(parts, mediaType, cacheControl);
        } catch (Exception e) {
            return TileAnswer.failure(e);
        }
    }

    static TileAnswer range(AcceleratedTilesets.Entry entry, String tileMatrix, long tileRow, long tileCol, String cacheControl) {
        long packed;
        try {
            // NumberFormatException is one too
            packed = entry.locator().find(Integer.parseInt(tileMatrix), tileCol, tileRow);
        } catch (IllegalArgumentException e) {
            return TileAnswer.notFound("Tile not found");
        }
        if (packed == TileLocator.NOT_FOUND) {
            return TileAnswer.notFound("Tile not found");
        }
        long offset = TileLocator.offset(packed);
        int length = TileLocator.length(packed);
        if (LOG.isDebugEnabled()) {
            LOG.debug("range {}/{}/{} -> {} +{}", tileMatrix, tileRow, tileCol, offset, length);
        }
        return TileAnswer.range(entry, offset, length, cacheControl);
    }

    private static String getMediaType(VectorTileLayer layer) {
        return layer.getMediaTypes().isEmpty() ? VECTOR_TILE : layer.getMediaTypes().get(0);
    }

    private static Set<String> parseCollections(String value) {
        if (value == null) {
            return null;
        }
        Set<String> ids = new LinkedHashSet<>();
        for (String id : value.split(",")) {
            if (!id.isBlank()) {
                ids.add(id.trim());
            }
        }
        return ids;
    }

    private static VectorTileLayer firstStoredLayer(List<VectorTileLayer> layers, Set<String> requested) {
        for (int i = 0; i < layers.size(); i++) {
            VectorTileLayer layer = layers.get(i);
            if (layer.isStoredTileset() && contributes(layer, requested)) {
                return layer;
            }
        }
        return null;
    }

    private static boolean contributes(VectorTileLayer layer, Set<String> requested) {
        List<String> ids = layer.getCollectionIds();
        for (int i = 0; i < ids.size(); i++) {
            if (requested.contains(ids.get(i))) {
                return true;
            }
        }
        return false;
    }

    private static String firstEncoding(List<Tile> parts) {
        for (int i = 0; i < parts.size(); i++) {
            if (parts.get(i).getContentEncoding() != null) {
                return parts.get(i).getContentEncoding();
            }
        }
        return null;
    }

    private List<VectorTileLayer> participatingLayers(String tileMatrixSetId) {
        List<VectorTileLayer> layers = new ArrayList<>();
        for (VectorTileLayer layer : tiles.getVectorLayers()) {
            if (layer.supportsTileMatrixSet(tileMatrixSetId)) {
                layers.add(layer);
            }
        }
        return layers;
    }

    private List<FeatureType> resolveCollections(VectorTileLayer layer, Set<String> rendered, Set<String> requested) {
        List<String> ids = layer.getCollectionIds();
        List<FeatureType> collections = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            String id = ids.get(i);
            if (requested != null && !requested.contains(id) || !rendered.add(id)) {
                continue;
            }
            FeatureType ft = getCollection(service, tiles, id);
            if (ft != null) {
                collections.add(ft);
            }
        }
        return collections;
    }

    private static Map<String, String> getParams(Set<String> allowed, UnaryOperator<String> query) {
        if (allowed.isEmpty()) {
            return Map.of();
        }
        Map<String, String> params = new LinkedHashMap<>();
        for (String name : allowed) {
            String value = query.apply(name);
            if (value != null) {
                params.put(name, value);
            }
        }
        return params;
    }

    /** The collections are not published with hakuna.features=false but still back the tiles. */
    static FeatureType getCollection(FeatureServiceConfig service, TilesServiceConfig tiles, String id) {
        FeatureType ft = service.getCollection(id);
        return ft != null ? ft : tiles.getDataCollection(id);
    }

}
