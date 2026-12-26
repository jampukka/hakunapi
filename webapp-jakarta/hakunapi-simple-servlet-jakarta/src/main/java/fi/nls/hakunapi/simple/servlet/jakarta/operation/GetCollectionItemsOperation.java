package fi.nls.hakunapi.simple.servlet.jakarta.operation;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import jakarta.inject.Inject;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HEAD;
import jakarta.ws.rs.NotAcceptableException;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.EntityTag;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.Request;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.Response.ResponseBuilder;
import jakarta.ws.rs.core.Response.Status;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.core.StreamingOutput;
import jakarta.ws.rs.core.UriInfo;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.LoadingCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.CacheSettings;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.operation.DynamicPathOperation;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.core.param.GetFeatureParam;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.service.FeatureService;
import fi.nls.hakunapi.core.telemetry.RequestTelemetry;
import fi.nls.hakunapi.core.telemetry.ServiceTelemetry;
import fi.nls.hakunapi.core.telemetry.TelemetrySpan;
import fi.nls.hakunapi.geojson.FeatureCollectionGeoJSON;
import fi.nls.hakunapi.simple.servlet.jakarta.CacheManager;
import fi.nls.hakunapi.core.service.ClientGoneException;
import fi.nls.hakunapi.simple.servlet.jakarta.ResponseUtil;

@Path("/collections/{collectionId}/items")
public class GetCollectionItemsOperation implements DynamicPathOperation, DynamicResponseOperation {

    protected static final Logger LOG = LoggerFactory.getLogger(GetCollectionItemsOperation.class);


    @Inject
    protected FeatureServiceConfig service;

    @Inject
    protected CacheManager cacheManager;

    @Override
    public List<String> getValidPaths(FeatureServiceConfig service) {
        Collection<FeatureType> collections = service.getCollections();
        List<String> paths = new ArrayList<>(collections.size());
        for (FeatureType collection : collections) {
            paths.add("/collections/" + collection.getName() + "/items");
        }
        return paths;
    }

    @Override
    public List<GetFeatureParam> getParameters(String path, FeatureServiceConfig service) {
        String id = path.split("/")[2];
        FeatureType collection = service.getCollection(id);
        return FeatureService.getCollectionItemsParameters(service, collection);
    }

    
    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        Map<String, Class<?>> map = new HashMap<>();
        for (OutputFormat f : service.getOutputFormats()) {
            map.put(f.getMimeType(), FeatureCollectionGeoJSON.class);
        }
        return map;
    }

    @HEAD
    public Response handleHEAD(@PathParam("collectionId") String collectionId,
            @Context UriInfo uriInfo,
            @Context Request wsRequest,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        try {
            GetFeatureRequest request = parseRequest(collectionId, uriInfo, wsRequest, headers);
            if (request == null) {
                return CollectionItemsProvider.find(service, collectionId, null, uriInfo, wsRequest, headers, security);
            }
            int numberMatched = new FeatureService(service).getNumberMatched(request);
            ResponseBuilder builder = Response.ok();
            request.getResponseHeaders().forEach((k, v) -> builder.header(k, v));
            builder.header("OGC-NumberMatched", numberMatched);
            return builder.build();
        } catch (IllegalArgumentException e) {
            return ResponseUtil.exception(Status.BAD_REQUEST, e.getMessage());
        } catch (Exception e) {
            LOG.warn(e.getMessage(), e);
            return ResponseUtil.failure(e);
        }
    }

    @GET
    public Response handleGET(@PathParam("collectionId") String collectionId,
            @Context UriInfo uriInfo,
            @Context Request wsRequest,
            @Context HttpHeaders headers,
            @Context SecurityContext security) {
        GetFeatureRequest request;
        try {
            request = parseRequest(collectionId, uriInfo, wsRequest, headers);
            if (request == null) {
                return CollectionItemsProvider.find(service, collectionId, null, uriInfo, wsRequest, headers, security);
            }
        } catch (IllegalArgumentException e) {
            return ResponseUtil.exception(Status.BAD_REQUEST, e.getMessage());
        } catch (NotAcceptableException e) {
            return ResponseUtil.exception(Status.NOT_ACCEPTABLE, e.getMessage());
        }

        FeatureService features = new FeatureService(service);
        FeatureType ft = request.getCollections().get(0).getFt();

        String tag = features.getCollectionItemsTag(request, uriInfo.getPath(), uriInfo.getRequestUri().getRawQuery());
        EntityTag etag = tag == null ? null : new EntityTag(tag, true);
        ResponseBuilder notModified = etag == null ? null : wsRequest.evaluatePreconditions(etag);
        if (notModified != null) {
            request.getResponseHeaders().forEach((k, v) -> notModified.header(k, v));
            return notModified.build();
        }

        List<Link> links = features.getCollectionItemsLinks(request);

        final ServiceTelemetry fst = service.getTelemetry();
        final RequestTelemetry ftt = fst.forRequest(request);

        Object output;
        if (ft.getCacheSettings() != null) {
            LoadingCache<CacheKey, byte[]> cache = cacheManager.getCache(ft.getName(), () -> getFeatureCache(ft, links, ftt));
            CacheKey key = new CacheKey(request);
            try {
                output = cache.get(key);
            } catch (RuntimeException e) {
                // The checked ones are wrapped into a CompletionException
                LOG.warn(e.getMessage(), e);
                return ResponseUtil.failure(e);
            }
        } else {
            output = new StreamingOutput() {
                @Override
                public void write(OutputStream out) throws WebApplicationException {
                    try {
                        writeResponseBody(request, links, out, ftt);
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
        }

        ResponseBuilder builder = Response.ok();
        request.getResponseHeaders().forEach((k, v) -> builder.header(k, v));
        request.getFormat().getResponseHeaders(request, new ArrayList<>(links)).forEach((k, v) -> builder.header(k, v));
        builder.tag(etag);
        if (etag != null && !service.getLanguages().isEmpty()) {
            builder.header(HttpHeaders.VARY, HttpHeaders.ACCEPT_LANGUAGE);
        }
        builder.entity(output);
        return builder.build();
    }

    protected LoadingCache<CacheKey, byte[]> getFeatureCache(FeatureType ft, List<Link> links, RequestTelemetry ftt) {
        CacheSettings settings = ft.getCacheSettings();
        return Caffeine.newBuilder()
                .maximumSize(settings.getMaximumSize())
                .refreshAfterWrite(settings.getRefreshAfterMs(), TimeUnit.MILLISECONDS)
                .expireAfterWrite(settings.getExpireAfterMs(), TimeUnit.MILLISECONDS)
                .build(cacheKey -> {
                    try( TelemetrySpan span = ftt.span()) {
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        writeResponseBody(cacheKey.request, links, baos, ftt);
                        return baos.toByteArray();
                    }
                });
    }
    
    /** @return null if the collection is not one of features */
    protected GetFeatureRequest parseRequest(String collectionId, UriInfo uriInfo, Request wsRequest, HttpHeaders headers) {
        // Before the format is negotiated, which adds Vary to the response
        if (service.getCollection(collectionId) == null) {
            return null;
        }
        OutputFormat format = OperationUtil.determineOutputFormat(wsRequest, service.getOutputFormats());
        GetFeatureRequest request = new FeatureService(service).parseCollectionItems(collectionId, format,
                OperationUtil.toServiceRequest(uriInfo, headers));
        if (request != null) {
            OperationUtil.checkUnknownOutputFormat(request);
        }
        return request;
    }

    protected void writeResponseBody(GetFeatureRequest request, List<Link> links, OutputStream out, RequestTelemetry ftt)
            throws Exception {
        new FeatureService(service).writeCollectionItems(request, links,
                () -> OperationUtil.getFeatureCollectionWriter(service, request), out, ftt);
    }

    protected class CacheKey {
        
        private GetFeatureRequest request;
        private OutputFormat format;
        private Map<String, String> queryParams;
        
        public CacheKey(GetFeatureRequest request) {
            this.request = request;
            this.format = request.getFormat();
            this.queryParams = new HashMap<>(request.getQueryParams());
        }

        @Override
        public int hashCode() {
            final int prime = 31;
            int result = 1;
            result = prime * result + format.hashCode();
            result = prime * result + queryParams.hashCode();
            return result;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (obj == null) {
                return false;
            }
            if (getClass() != obj.getClass()) {
                return false;
            }
            CacheKey other = (CacheKey) obj;
            if (!format.equals(other.format)) {
                return false;
            }
            if (!queryParams.equals(other.queryParams)) {
                return false;
            }
            return true;
        }

    }

}
