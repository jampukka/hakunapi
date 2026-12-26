package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.NotAcceptableException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.ResponseBuilder;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.core.UriInfo;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.core.operation.ParametrizedOperation;
import fi.nls.hakunapi.core.param.GetFeatureParam;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.service.ClientGoneException;
import fi.nls.hakunapi.core.service.FeatureService;
import fi.nls.hakunapi.geojson.FeatureCollectionGeoJSON;
import fi.nls.hakunapi.simple.servlet.jakarta.ResponseUtil;

@Path("/items")
public class GetItemsOperation implements ParametrizedOperation, DynamicResponseOperation {

    protected static final Logger LOG = LoggerFactory.getLogger(GetItemsOperation.class);

    @Inject
    protected FeatureServiceConfig service;

    @Override
    public List<GetFeatureParam> getParameters() {
        return FeatureService.ITEMS_PARAMS;
    }

    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        Map<String, Class<?>> map = new HashMap<>();
        for (OutputFormat f : service.getOutputFormats()) {
            map.put(f.getMimeType(), FeatureCollectionGeoJSON.class);
        }
        return map;
    }

    @GET
    public Response handle(
            @Context UriInfo uriInfo,
            @Context Request wsRequest,
            @Context HttpHeaders headers) {
        FeatureService features = new FeatureService(service);
        OutputFormat format = OperationUtil.determineOutputFormat(wsRequest, service.getOutputFormats());
        GetFeatureRequest request;
        try {
            request = features.parseItems(format, OperationUtil.toServiceRequest(uriInfo, headers));
            OperationUtil.checkUnknownOutputFormat(request);
        } catch (IllegalArgumentException e) {
            return ResponseUtil.exception(Status.BAD_REQUEST, e.getMessage());
        } catch (NotAcceptableException e) {
            return ResponseUtil.exception(Status.NOT_ACCEPTABLE, e.getMessage());
        }

        List<Link> links = features.getItemsLinks(request);

        // Resolved before the body, a format may reject the request (e.g. a single-layer format and many collections)
        Map<String, String> formatHeaders;
        try {
            formatHeaders = request.getFormat().getResponseHeaders(request, new ArrayList<>(links));
        } catch (IllegalArgumentException e) {
            return ResponseUtil.exception(Status.BAD_REQUEST, e.getMessage());
        }

        SRIDCode srid = service.getSridCode(request.getSRID()).orElseThrow();

        StreamingOutput output = new StreamingOutput() {
            @Override
            public void write(OutputStream out) throws IOException, WebApplicationException {
                try {
                    features.writeItems(request, links, srid,
                            () -> OperationUtil.getFeatureCollectionWriter(service, request), out);
                } catch (Exception e) {
                    if (ClientGoneException.isIn(e)) {
                        LOG.debug("The client left before the end of the response", e);
                    } else {
                        LOG.warn(e.getMessage(), e);
                    }
                    throw new WebApplicationException("Unexpected error occured", e);
                }
            }
        };

        ResponseBuilder builder = Response.ok();
        request.getResponseHeaders().forEach((k, v) -> builder.header(k, v));
        formatHeaders.forEach((k, v) -> builder.header(k, v));
        builder.entity(output);
        return builder.build();
    }

}
