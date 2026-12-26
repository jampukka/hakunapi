package fi.nls.hakunapi.records;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.ws.rs.Path;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.operation.DynamicPathOperation;
import fi.nls.hakunapi.core.operation.DynamicResponseOperation;
import fi.nls.hakunapi.core.param.APIParam;

/**
 * A record in the OpenAPI document only: it has no method, the Features operations pass the requests on. See
 * {@link RecordResource}.
 */
@Path(RecordPath.PATH)
public class RecordPath implements DynamicPathOperation, DynamicResponseOperation {

    static final String PATH = "/collections/{catalogId}/items/{recordId}";

    @Override
    public List<String> getValidPaths(FeatureServiceConfig service) {
        return List.of(PATH);
    }

    @Override
    public List<APIParam> getParameters(String path, FeatureServiceConfig service) {
        return RecordsParams.withPath(RecordsParams.ITEM, "catalogId", "recordId");
    }

    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        Map<String, Class<?>> responses = new LinkedHashMap<>();
        responses.put(RecordsResponder.GEOJSON, RecordSchema.class);
        responses.put("text/html", String.class);
        return responses;
    }

}
