package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.util.HashMap;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.tiles.AcceleratedTilesets;
import fi.nls.hakunapi.tiles.TilesServiceConfig;

@Path("/tiles")
public class GetDatasetTileImpl implements DynamicResponseOperation {
    @Context
    private HttpServletRequest request;

    @Inject
    private FeatureServiceConfig service;

    @Inject
    private TilesServiceConfig tiles;

    @Inject
    private AcceleratedTilesets accelerated;

    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        Map<String, Class<?>> map = new HashMap<>();
        map.put(TileService.VECTOR_TILE, byte[].class);
        return map;
    }

    @GET
    @Path("/{tileMatrixSetId}/{tileMatrix}/{tileRow}/{tileCol}")
    public Response handle(
            @PathParam("tileMatrixSetId") String tileMatrixSetId,
            @PathParam("tileMatrix") String tileMatrix,
            @PathParam("tileRow") long tileRow,
            @PathParam("tileCol") long tileCol,
            @QueryParam("collections") String collectionsParam,
            @Context UriInfo uriInfo,
            @Context Request conditional) {
        TileAnswer tile = new TileService(service, tiles, accelerated)
                .getDatasetTile(tileMatrixSetId, tileMatrix, tileRow, tileCol, collectionsParam, uriInfo.getQueryParameters()::getFirst);
        Response response = TileResponse.toResponse(tile, conditional);
        // Tomcat would send the file also after the headers of a HEAD
        if (tile.range != null && tile.range.sendfilePath() != null && response.getStatus() == 200
                && !"HEAD".equals(request.getMethod())) {
            tile.setSendfile(request);
        }
        return response;
    }
}
