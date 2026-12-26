package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.operation.DynamicPathOperation;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.core.param.APIParam;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.OperationUtil;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.ResponseClass;
import fi.nls.hakunapi.tiles.TilesServiceConfig;
import fi.nls.hakunapi.tiles.schemas.TileJSON;
import fi.nls.hakunapi.tiles.schemas.TileSetsList;

@Path("/collections/{collectionId}/tiles")
public class GetCollectionTilesetsImpl implements DynamicPathOperation, DynamicResponseOperation {
    static final String VECTOR_TILE = "application/vnd.mapbox-vector-tile";

    @Inject
    private FeatureServiceConfig service;

    @Inject
    private TilesServiceConfig tiles;

    @Override
    public List<String> getValidPaths(FeatureServiceConfig service) {
        List<String> paths = new ArrayList<>();
        for (ApiExtension extension : service.getApiExtensions()) {
            for (String id : extension.getCollectionIds(TilesApiExtension.VECTOR_TILES)) {
                paths.add("/collections/" + id + "/tiles");
            }
        }
        return paths;
    }

    @Override
    public List<? extends APIParam> getParameters(String path, FeatureServiceConfig service) {
        return List.of();
    }

    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        Map<String, Class<?>> map = new HashMap<>();
        map.put(MediaType.APPLICATION_JSON, TileSetsList.class);
        return map;
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response list(@PathParam("collectionId") String collectionId, @Context HttpHeaders headers,
            @Context UriInfo uriInfo) {
        return TileResponse.document(new TilesetService(service, tiles).getCollectionTilesets(collectionId, OperationUtil.toServiceRequest(uriInfo, headers)));
    }

    @GET
    @Path("/{tileMatrixSetId}")
    @Produces(MediaType.APPLICATION_JSON)
    public Response tileset(@PathParam("collectionId") String collectionId,
            @PathParam("tileMatrixSetId") String tileMatrixSetId, @Context HttpHeaders headers,
            @Context UriInfo uriInfo) {
        return TileResponse.document(new TilesetService(service, tiles).getCollectionTileset(collectionId, tileMatrixSetId, OperationUtil.toServiceRequest(uriInfo, headers)));
    }

    @GET
    @Path("/{tileMatrixSetId}/tilejson.json")
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(TileJSON.class)
    public Response tilejson(@PathParam("collectionId") String collectionId,
            @PathParam("tileMatrixSetId") String tileMatrixSetId, @Context HttpHeaders headers,
            @Context UriInfo uriInfo) {
        return TileResponse.document(new TilesetService(service, tiles).getCollectionTileJSON(collectionId, tileMatrixSetId, OperationUtil.toServiceRequest(uriInfo, headers)));
    }
}
