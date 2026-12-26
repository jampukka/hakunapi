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
 * The records of a catalog in the OpenAPI document only: it has no method, the Features operations pass the requests on. See
 * {@link RecordsResource}.
 */
@Path(RecordsPath.PATH)
public class RecordsPath implements DynamicPathOperation, DynamicResponseOperation {

    static final String PATH = "/collections/{catalogId}/items";

    @Override
    public List<String> getValidPaths(FeatureServiceConfig service) {
        return List.of(PATH);
    }

    @Override
    public List<APIParam> getParameters(String path, FeatureServiceConfig service) {
        return RecordsParams.withPath(RecordsParams.ITEMS, "catalogId");
    }

    @Override
    public Map<String, Class<?>> getResponsesByContentType(FeatureServiceConfig service) {
        Map<String, Class<?>> responses = new LinkedHashMap<>();
        responses.put(RecordsResponder.GEOJSON, RecordCollectionSchema.class);
        responses.put("text/html", String.class);
        return responses;
    }

}
