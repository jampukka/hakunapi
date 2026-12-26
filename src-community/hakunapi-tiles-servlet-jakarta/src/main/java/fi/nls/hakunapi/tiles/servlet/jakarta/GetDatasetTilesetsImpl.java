package fi.nls.hakunapi.tiles.servlet.jakarta;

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
import fi.nls.hakunapi.simple.servlet.jakarta.operation.OperationUtil;
import fi.nls.hakunapi.simple.servlet.jakarta.operation.ResponseClass;
import fi.nls.hakunapi.tiles.TilesServiceConfig;
import fi.nls.hakunapi.tiles.schemas.TileJSON;
import fi.nls.hakunapi.tiles.schemas.TileSet;
import fi.nls.hakunapi.tiles.schemas.TileSetsList;

@Path("/tiles")
public class GetDatasetTilesetsImpl {

    @Inject
    private FeatureServiceConfig service;

    @Inject
    private TilesServiceConfig tiles;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(TileSetsList.class)
    public Response list(@Context HttpHeaders headers,
            @Context UriInfo uriInfo) {
        return TileResponse.document(new TilesetService(service, tiles).getDatasetTilesets(OperationUtil.toServiceRequest(uriInfo, headers)));
    }

    @GET
    @Path("/{tileMatrixSetId}")
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(TileSet.class)
    public Response tileset(@PathParam("tileMatrixSetId") String tileMatrixSetId,
            @Context HttpHeaders headers,
            @Context UriInfo uriInfo) {
        return TileResponse.document(new TilesetService(service, tiles).getDatasetTileset(tileMatrixSetId, OperationUtil.toServiceRequest(uriInfo, headers)));
    }

    @GET
    @Path("/{tileMatrixSetId}/tilejson.json")
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(TileJSON.class)
    public Response tilejson(@PathParam("tileMatrixSetId") String tileMatrixSetId,
            @Context HttpHeaders headers,
            @Context UriInfo uriInfo) {
        return TileResponse.document(new TilesetService(service, tiles).getDatasetTileJSON(tileMatrixSetId, OperationUtil.toServiceRequest(uriInfo, headers)));
    }
}
