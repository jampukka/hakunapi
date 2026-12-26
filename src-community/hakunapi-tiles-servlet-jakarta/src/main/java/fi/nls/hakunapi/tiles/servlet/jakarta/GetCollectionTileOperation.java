package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.operation.DynamicPathOperation;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.core.param.APIParam;
import fi.nls.hakunapi.tiles.AcceleratedTilesets;
import fi.nls.hakunapi.tiles.TilesServiceConfig;

@Path("/collections/{collectionId}/tiles")
public class GetCollectionTileOperation implements DynamicPathOperation, DynamicResponseOperation {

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
                paths.add("/collections/" + id + "/tiles/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}");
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
        map.put(VECTOR_TILE, byte[].class);
        return map;
    }

    @GET
    @Path("/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}")
    public Response handle(
            @PathParam("collectionId") String collectionId,
            @PathParam("tileMatrixSetId") String tileMatrixSetId,
            @PathParam("tileMatrix") String tileMatrix,
            @PathParam("tileRow") long tileRow,
            @PathParam("tileCol") long tileCol,
            @Context UriInfo uriInfo,
            @Context Request request) {
        return TileResponse.toResponse(new TileService(service, tiles, AcceleratedTilesets.NONE)
                .getCollectionTile(collectionId, tileMatrixSetId, tileMatrix, tileRow, tileCol, uriInfo.getQueryParameters()::getFirst), request);
    }
}
