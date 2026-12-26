package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotAcceptableException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.ResponseBuilder;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.UriInfo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.SingleFeatureWriter;
import fi.nls.hakunapi.core.operation.DynamicPathOperation;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.core.param.APIParam;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.service.FeatureService;
import fi.nls.hakunapi.core.telemetry.RequestTelemetry;
import fi.nls.hakunapi.geojson.FeatureGeoJSON;
import fi.nls.hakunapi.simple.servlet.jakarta.ResponseUtil;
import fi.nls.hakunapi.simple.servlet.operation.param.SimplePathParam;

@Path("/collections")
public class GetCollectionItemByIdOperation implements DynamicPathOperation, DynamicResponseOperation {

    protected static final Logger LOG = LoggerFactory.getLogger(GetCollectionItemByIdOperation.class);

    @Inject
    protected FeatureServiceConfig service;

    @Override
    public List<String> getValidPaths(FeatureServiceConfig service) {
        Collection<FeatureType> collections = service.getCollections();
        List<String> paths = new ArrayList<>(collections.size());
        for (FeatureType collection : collections) {
            paths.add("/collections/" + collection.getName() + "/items/{featureId}");
        }
        return paths;
    }

    @Override
    public List<APIParam> getParameters(String path, FeatureServiceConfig service) {
        List<APIParam> parameters = new ArrayList<>();
        parameters.add(new SimplePathParam("featureId"));
        parameters.addAll(FeatureService.getCollectionItemParameters(service, service.getCollection(path.split("/")[2])));
        return parameters;
    }

    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        Map<String, Class<?>> map = new HashMap<>();
        for (OutputFormat f : service.getOutputFormats()) {
            map.put(f.getMimeType(), FeatureGeoJSON.class);
        }
        return map;
    }

    @GET
    @Path("/{collectionId}/items/{featureId}")
    public Response handle(
            @PathParam("collectionId") String collectionId,
            @PathParam("featureId") String featureId,
            @Context UriInfo uriInfo,
            @Context Request wsRequest,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        FeatureService features = new FeatureService(service);
        GetFeatureRequest request = null;
        try {
            // Before the format is negotiated, which adds Vary to the response
            if (service.getCollection(collectionId) != null) {
                OutputFormat format = OperationUtil.determineOutputFormat(wsRequest, service.getOutputFormats());
                request = features.parseCollectionItem(collectionId, featureId, format,
                        OperationUtil.toServiceRequest(uriInfo, headers));
            }
            if (request == null) {
                return CollectionItemsProvider.find(service, collectionId, featureId, uriInfo, wsRequest, headers, security);
            }
            OperationUtil.checkUnknownOutputFormat(request);
        } catch (IllegalArgumentException e) {
            return ResponseUtil.exception(Status.BAD_REQUEST, e.getMessage());
        } catch (NotAcceptableException e) {
            return ResponseUtil.exception(Status.NOT_ACCEPTABLE, e.getMessage());
        }

        final RequestTelemetry ftt = service.getTelemetry().forRequest(request);

        try (SingleFeatureWriter writer = request.getFormat().getSingleFeatureWriter()) {
            OperationUtil.setPageContext(writer, service, request);

            // Feature response rarely needs 8kb of memory
            // Let's allocate a little less
            ByteArrayOutputStream baos = new ByteArrayOutputStream(2048);
            List<Link> links = features.writeCollectionItem(request, writer, baos, ftt);
            if (links == null) {
                return ResponseUtil.exception(Status.NOT_FOUND, "Feature not found");
            }

            ResponseBuilder builder = Response.ok();
            request.getResponseHeaders().forEach((k, v) -> builder.header(k, v));
            request.getFormat().getResponseHeaders(request, links).forEach((k, v) -> builder.header(k, v));
            builder.entity(baos.toByteArray());
            return builder.build();
        } catch (Exception e) {
            LOG.warn(e.getMessage(), e);
            return ResponseUtil.failure(e);
        }
    }

}
