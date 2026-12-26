package fi.nls.hakunapi.simple.servlet.jakarta;

import jakarta.ws.rs.ext.ContextResolver;
import jakarta.ws.rs.ext.Provider;

import fi.nls.hakunapi.dispatcher.jakarta.Mappers;
import tools.jackson.databind.json.JsonMapper;

@Provider
public class ObjectMapperProvider implements ContextResolver<JsonMapper> {

    final JsonMapper om = Mappers.json();

    @Override
    public JsonMapper getContext(Class<?> type) {
        return om;
    }

}
