package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.service.ServiceRequest;
import fi.nls.hakunapi.tiles.MapTileLayer;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.TilesLinkRel;
import fi.nls.hakunapi.tiles.TilesServiceConfig;
import fi.nls.hakunapi.tiles.VectorTileLayer;
import fi.nls.hakunapi.tiles.schemas.GeospatialData;
import fi.nls.hakunapi.tiles.schemas.TileJSON;
import fi.nls.hakunapi.tiles.schemas.TileMatrixSetItem;
import fi.nls.hakunapi.tiles.schemas.TileMatrixSetJSON;
import fi.nls.hakunapi.tiles.schemas.TileMatrixSets;
import fi.nls.hakunapi.tiles.schemas.TileSet;
import fi.nls.hakunapi.tiles.schemas.TileSetItem;
import fi.nls.hakunapi.tiles.schemas.TileSetsList;

/**
 * The documents that describe tiles. A method that gives an Object gives a {@link FeaturesException} when there is no
 * such tileset, which is a 404.
 */
class TilesetService {

    private static final String JSON = "application/json";
    private static final String TMS_URI_PREFIX = "http://www.opengis.net/def/tilematrixset/OGC/1.0/";

    private final FeatureServiceConfig service;
    private final TilesServiceConfig tiles;

    TilesetService(FeatureServiceConfig service, TilesServiceConfig tiles) {
        this.service = service;
        this.tiles = tiles;
    }

    TileMatrixSets getTileMatrixSets(ServiceRequest request) {
        String base = service.getCurrentServerURL(request.header());
        List<TileMatrixSetItem> items = new ArrayList<>();
        for (TileMatrixSet tms : tiles.getTileMatrixSets().list()) {
            String self = base + "/tileMatrixSets/" + tms.getId();
            List<Link> links = new ArrayList<>();
            links.add(new Link(self, "self", JSON, tms.getTitle()));
            items.add(new TileMatrixSetItem(tms.getId(), tms.getTitle(),
                    "http://www.opengis.net/def/tilematrixset/OGC/1.0/" + tms.getId(), links));
        }
        return new TileMatrixSets(items);
    }

    Object getTileMatrixSet(String tileMatrixSetId) {
        TileMatrixSet tms = tiles.getTileMatrixSets().get(tileMatrixSetId).orElse(null);
        return tms == null ? notFound("Unknown tileMatrixSetId") : new TileMatrixSetJSON(tms);
    }

    TileSetsList getDatasetTilesets(ServiceRequest request) {
        String base = service.getCurrentServerURL(request.header());
        String tilesPath = base + "/tiles";

        List<Link> links = new ArrayList<>();
        links.add(new Link(tilesPath, TilesLinkRel.SELF, JSON, "This document"));

        String attribution = TilesLocalization.localized(service, request).getAttribution();
        List<TileSetItem> tilesets = new ArrayList<>();
        for (String tmsId : datasetTileMatrixSetIds()) {
            TileMatrixSet tms = tiles.getTileMatrixSets().get(tmsId).orElse(null);
            if (tms == null) {
                continue;
            }
            String tilesetPath = tilesPath + "/" + tmsId;
            List<Link> tsLinks = new ArrayList<>();
            tsLinks.add(new Link(tilesetPath, TilesLinkRel.SELF, JSON,
                    "Tileset " + tmsId));
            tsLinks.add(new Link(base + "/tileMatrixSets/" + tmsId, TilesLinkRel.TILING_SCHEME,
                    JSON, "Definition of " + tmsId));
            tilesets.add(new TileSetItem(service.getTitle(), "vector", tms.getCrs(), tmsId,
                    TMS_URI_PREFIX + tmsId, tsLinks, attribution));
        }
        return new TileSetsList(links, tilesets, attribution);
    }

    Object getDatasetTileset(String tileMatrixSetId, ServiceRequest request) {
        TileMatrixSet tms = datasetTileMatrixSetIds().contains(tileMatrixSetId)
                ? tiles.getTileMatrixSets().get(tileMatrixSetId).orElse(null) : null;
        if (tms == null) {
            return notFound("No such tileset");
        }
        String base = service.getCurrentServerURL(request.header());
        String tilesetPath = base + "/tiles/" + tileMatrixSetId;

        List<Link> links = new ArrayList<>();
        links.add(new Link(tilesetPath, TilesLinkRel.SELF, JSON, "This document"));
        links.add(new Link(base + "/tileMatrixSets/" + tileMatrixSetId, TilesLinkRel.TILING_SCHEME,
                JSON, "Definition of " + tileMatrixSetId));
        String tileTemplate = tilesetPath + "/{tileMatrix}/{tileRow}/{tileCol}";
        links.add(new Link(tileTemplate, TilesLinkRel.ITEM,
                TileService.VECTOR_TILE, "Tiles"));
        links.add(new Link(tilesetPath + "/tilejson.json", TilesLinkRel.ALTERNATE,
                JSON, "TileJSON description of this tileset"));

        TileSet tileSet = new TileSet(service.getTitle(), "vector", tms.getCrs(),
                TMS_URI_PREFIX + tileMatrixSetId, links, layers(tms),
                TilesLocalization.localized(service, request).getAttribution());
        return tileSet;
    }

    Object getDatasetTileJSON(String tileMatrixSetId, ServiceRequest request) {
        TileMatrixSet tms = datasetTileMatrixSetIds().contains(tileMatrixSetId)
                ? tiles.getTileMatrixSets().get(tileMatrixSetId).orElse(null) : null;
        if (tms == null) {
            return notFound("No such tileset");
        }
        String base = service.getCurrentServerURL(request.header());
        String tilesetPath = base + "/tiles/" + tileMatrixSetId;
        return TileJSONBuilder.build(service.getTitle(), service.getDescription(),
                tilesetPath, tms, publicLayers(tms),
                datasetCollections(tileMatrixSetId),
                TilesLocalization.localized(service, request).getAttribution());
    }

    Object getCollectionTilesets(String collectionId, ServiceRequest request) {
        VectorTileLayer layer = tiles.getVectorLayer(collectionId).orElse(null);
        if (layer == null || !layer.isCollectionTileset()) {
            return notFound("Collection has no tiles");
        }
        String base = service.getCurrentServerURL(request.header());
        String tilesPath = base + "/collections/" + collectionId + "/tiles";

        List<Link> links = new ArrayList<>();
        links.add(new Link(tilesPath, TilesLinkRel.SELF, JSON, "This document"));

        String attribution = TilesLocalization.attribution(
                TilesLocalization.localized(service, request), tiles, collectionId);
        List<TileSetItem> tilesets = new ArrayList<>();
        for (String tmsId : layer.getTileMatrixSetIds()) {
            TileMatrixSet tms = tiles.getTileMatrixSets().get(tmsId).orElse(null);
            if (tms == null) {
                continue;
            }
            String tilesetPath = tilesPath + "/" + tmsId;
            List<Link> tsLinks = new ArrayList<>();
            tsLinks.add(new Link(tilesetPath, TilesLinkRel.SELF, JSON,
                    "Tileset " + tmsId));
            tsLinks.add(new Link(base + "/tileMatrixSets/" + tmsId, TilesLinkRel.TILING_SCHEME,
                    JSON, "Definition of " + tmsId));
            tilesets.add(new TileSetItem(layer.getTitle(), "vector", tms.getCrs(), tmsId,
                    TMS_URI_PREFIX + tmsId, tsLinks, attribution));
        }
        return new TileSetsList(links, tilesets, attribution);
    }

    Object getCollectionTileset(String collectionId, String tileMatrixSetId, ServiceRequest request) {
        VectorTileLayer layer = tiles.getVectorLayer(collectionId).orElse(null);
        if (layer == null || !layer.isCollectionTileset()
                || !layer.supportsTileMatrixSet(tileMatrixSetId)) {
            return notFound("No such tileset");
        }
        TileMatrixSet tms = tiles.getTileMatrixSets().get(tileMatrixSetId).orElse(null);
        if (tms == null) {
            return notFound("Unknown tileMatrixSetId");
        }
        String base = service.getCurrentServerURL(request.header());
        String tilesetPath = base + "/collections/" + collectionId + "/tiles/" + tileMatrixSetId;

        List<Link> links = new ArrayList<>();
        links.add(new Link(tilesetPath, TilesLinkRel.SELF, JSON, "This document"));
        links.add(new Link(base + "/tileMatrixSets/" + tileMatrixSetId, TilesLinkRel.TILING_SCHEME,
                JSON, "Definition of " + tileMatrixSetId));

        String tileTemplate = tilesetPath + "/{tileMatrix}/{tileRow}/{tileCol}";
        links.add(new Link(tileTemplate, TilesLinkRel.ITEM, TileService.VECTOR_TILE, "Tiles"));
        links.add(new Link(tilesetPath + "/tilejson.json", TilesLinkRel.ALTERNATE,
                JSON, "TileJSON description of this tileset"));

        TileSet tileSet = new TileSet(layer.getTitle(), "vector", tms.getCrs(),
                TMS_URI_PREFIX + tileMatrixSetId, links, null,
                TilesLocalization.attribution(TilesLocalization.localized(service, request), tiles, collectionId));
        return tileSet;
    }

    Object getCollectionTileJSON(String collectionId, String tileMatrixSetId, ServiceRequest request) {
        VectorTileLayer layer = tiles.getVectorLayer(collectionId).orElse(null);
        if (layer == null || !layer.isCollectionTileset()
                || !layer.supportsTileMatrixSet(tileMatrixSetId)) {
            return notFound("No such tileset");
        }
        TileMatrixSet tms = tiles.getTileMatrixSets().get(tileMatrixSetId).orElse(null);
        FeatureType ft = getCollection(collectionId);
        if (tms == null || ft == null) {
            return notFound("No such tileset");
        }
        String base = service.getCurrentServerURL(request.header());
        String tilesetPath = base + "/collections/" + collectionId + "/tiles/" + tileMatrixSetId;
        // a collection tileset has one public layer, but it need not be named after the collection
        String name = layer.getPublicLayers(tms.getId()).keySet().iterator().next();
        PublicLayer publicLayer = new PublicLayer(name, ft, layer.getTileMatrixIds(tms, name));
        return TileJSONBuilder.build(layer.getTitle(), layer.getDescription(),
                tilesetPath, tms, List.of(publicLayer), List.of(ft),
                TilesLocalization.attribution(TilesLocalization.localized(service, request), tiles, collectionId));
    }

    Object getMapTilesets(String collectionId, ServiceRequest request) {
        MapTileLayer layer = tiles.getMapLayer(collectionId).orElse(null);
        if (layer == null) {
            return notFound("Collection has no map tiles");
        }
        String base = service.getCurrentServerURL(request.header());
        String tilesPath = base + "/collections/" + collectionId + "/map/tiles";

        List<Link> links = new ArrayList<>();
        links.add(new Link(tilesPath, TilesLinkRel.SELF, JSON, "This document"));

        String attribution = attribution(layer, request);
        List<TileSetItem> tilesets = new ArrayList<>();
        for (String tmsId : layer.getTileMatrixSetIds()) {
            TileMatrixSet tms = tiles.getTileMatrixSets().get(tmsId).orElse(null);
            if (tms == null) {
                continue;
            }
            String tilesetPath = tilesPath + "/" + tmsId;
            List<Link> tsLinks = new ArrayList<>();
            tsLinks.add(new Link(tilesetPath, TilesLinkRel.SELF, JSON,
                    "Tileset " + tmsId));
            tsLinks.add(new Link(base + "/tileMatrixSets/" + tmsId, TilesLinkRel.TILING_SCHEME,
                    JSON, "Definition of " + tmsId));
            tilesets.add(new TileSetItem(layer.getTitle(), "map", tms.getCrs(), tmsId,
                    TMS_URI_PREFIX + tmsId, tsLinks, attribution));
        }
        return new TileSetsList(links, tilesets, attribution);
    }

    Object getMapTileset(String collectionId, String tileMatrixSetId, ServiceRequest request) {
        MapTileLayer layer = tiles.getMapLayer(collectionId).orElse(null);
        if (layer == null || !layer.supportsTileMatrixSet(tileMatrixSetId)) {
            return notFound("No such tileset");
        }
        TileMatrixSet tms = tiles.getTileMatrixSets().get(tileMatrixSetId).orElse(null);
        if (tms == null) {
            return notFound("Unknown tileMatrixSetId");
        }
        String base = service.getCurrentServerURL(request.header());
        String tilesetPath = base + "/collections/" + collectionId + "/map/tiles/" + tileMatrixSetId;
        String mediaType = layer.getMediaTypes().isEmpty() ? TileService.PNG : layer.getMediaTypes().get(0);

        List<Link> links = new ArrayList<>();
        links.add(new Link(tilesetPath, TilesLinkRel.SELF, JSON, "This document"));
        links.add(new Link(base + "/tileMatrixSets/" + tileMatrixSetId, TilesLinkRel.TILING_SCHEME,
                JSON, "Definition of " + tileMatrixSetId));
        String tileTemplate = tilesetPath + "/{tileMatrix}/{tileRow}/{tileCol}";
        links.add(new Link(tileTemplate, TilesLinkRel.ITEM, mediaType, "Tiles"));

        TileSet tileSet = new TileSet(layer.getTitle(), "map", tms.getCrs(),
                TMS_URI_PREFIX + tileMatrixSetId, links, null, attribution(layer, request));
        return tileSet;
    }

    private Set<String> datasetTileMatrixSetIds() {
        Set<String> ids = new LinkedHashSet<>();
        for (VectorTileLayer layer : tiles.getVectorLayers()) {
            ids.addAll(layer.getTileMatrixSetIds());
        }
        return ids;
    }

    private List<String> datasetCollectionIds(String tileMatrixSetId) {
        Set<String> ids = new LinkedHashSet<>();
        for (VectorTileLayer layer : tiles.getVectorLayers()) {
            if (!layer.supportsTileMatrixSet(tileMatrixSetId)) {
                continue;
            }
            ids.addAll(layer.getCollectionIds());
        }
        return new ArrayList<>(ids);
    }

    private List<FeatureType> datasetCollections(String tileMatrixSetId) {
        List<String> ids = datasetCollectionIds(tileMatrixSetId);
        List<FeatureType> collections = new ArrayList<>(ids.size());
        for (int i = 0; i < ids.size(); i++) {
            FeatureType ft = getCollection(ids.get(i));
            if (ft != null) {
                collections.add(ft);
            }
        }
        return collections;
    }

    private List<GeospatialData> layers(TileMatrixSet tms) {
        List<PublicLayer> layers = publicLayers(tms);
        List<GeospatialData> data = new ArrayList<>(layers.size());
        for (PublicLayer layer : layers) {
            FeatureType ft = layer.featureType();
            data.add(new GeospatialData(layer.name(), ft == null ? null : ft.getTitle(), "vector"));
        }
        return data;
    }

    /** The first collection of a name represents it; its tile matrices are those of every tile layer carrying the name. */
    private List<PublicLayer> publicLayers(TileMatrixSet tms) {
        Map<String, List<String>> collectionIds = new LinkedHashMap<>();
        Map<String, Set<String>> tileMatrixIds = new HashMap<>();
        for (VectorTileLayer layer : tiles.getVectorLayers()) {
            if (!layer.supportsTileMatrixSet(tms.getId())) {
                continue;
            }
            for (Map.Entry<String, List<String>> e : layer.getPublicLayers(tms.getId()).entrySet()) {
                collectionIds.putIfAbsent(e.getKey(), e.getValue());
                tileMatrixIds.computeIfAbsent(e.getKey(), __ -> new HashSet<>())
                        .addAll(layer.getTileMatrixIds(tms, e.getKey()));
            }
        }
        List<PublicLayer> layers = new ArrayList<>(collectionIds.size());
        for (Map.Entry<String, List<String>> e : collectionIds.entrySet()) {
            List<String> ids = e.getValue();
            FeatureType ft = ids.isEmpty() ? null : getCollection(ids.get(0));
            layers.add(new PublicLayer(e.getKey(), ft, tileMatrixIds.get(e.getKey())));
        }
        return layers;
    }

    /** The layer's own attribution, else that of the collection or the service. */
    private String attribution(MapTileLayer layer, ServiceRequest request) {
        return layer.getAttribution() != null ? layer.getAttribution()
                : TilesLocalization.attribution(TilesLocalization.localized(service, request), tiles,
                        layer.getId());
    }

    private FeatureType getCollection(String id) {
        return TileService.getCollection(service, tiles, id);
    }

    private static FeaturesException notFound(String message) {
        return new FeaturesException(404, message);
    }

}
