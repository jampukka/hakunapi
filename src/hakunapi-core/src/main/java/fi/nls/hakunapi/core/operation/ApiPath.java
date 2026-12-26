package fi.nls.hakunapi.core.operation;

import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.param.APIParam;

/**
 * A path of the API as the OpenAPI document tells it.
 *
 * @param path relative to the service's address, {name} for a path parameter
 * @param responses the class of the entity, or String for a page of HTML, by media type
 * @param parameters null when there is nothing to tell of them
 */
public record ApiPath(String path, ApiOperation operation, Map<String, Class<?>> responses,
        List<? extends APIParam> parameters) {

}
