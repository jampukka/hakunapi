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
import fi.nls.hakunapi.tiles.schemas.TileMatrixSetJSON;
import fi.nls.hakunapi.tiles.schemas.TileMatrixSets;

@Path("/tileMatrixSets")
public class TileMatrixSetsImpl {
    @Inject
    private FeatureServiceConfig service;

    @Inject
    private TilesServiceConfig tiles;

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public TileMatrixSets list(@Context HttpHeaders headers, @Context UriInfo uriInfo) {
        return new TilesetService(service, tiles).getTileMatrixSets(OperationUtil.toServiceRequest(uriInfo, headers));
    }

    @GET
    @Path("/{tileMatrixSetId}")
    @Produces(MediaType.APPLICATION_JSON)
    @ResponseClass(TileMatrixSetJSON.class)
    public Response byId(@PathParam("tileMatrixSetId") String tileMatrixSetId) {
        return TileResponse.document(new TilesetService(service, tiles).getTileMatrixSet(tileMatrixSetId));
    }
}
