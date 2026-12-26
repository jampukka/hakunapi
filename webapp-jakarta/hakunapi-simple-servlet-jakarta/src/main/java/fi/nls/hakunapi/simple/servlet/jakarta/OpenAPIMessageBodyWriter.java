package fi.nls.hakunapi.simple.servlet.jakarta;

import java.io.IOException;
import java.io.OutputStream;
import java.lang.annotation.Annotation;
import java.lang.reflect.Type;

import jakarta.ws.rs.Produces;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.MultivaluedMap;
import jakarta.ws.rs.ext.MessageBodyWriter;
import jakarta.ws.rs.ext.Provider;

import fi.nls.hakunapi.core.schemas.SchemaDefinition;
import fi.nls.hakunapi.dispatcher.jakarta.Mappers;
import io.swagger.v3.oas.models.OpenAPI;
import tools.jackson.databind.ObjectMapper;

@Provider
@Produces({ MediaTypes.APPLICATION_OPENAPI_V3, MediaTypes.APPLICATION_SCHEMA })
public class OpenAPIMessageBodyWriter implements MessageBodyWriter<Object> {

    private final ObjectMapper om = Mappers.openapi();

    @Override
    public boolean isWriteable(Class<?> type, Type genericType, Annotation[] annotations, MediaType mediaType) {
        return OpenAPI.class.isAssignableFrom(type) || SchemaDefinition.class.isAssignableFrom(type);
    }

    @Override
    public void writeTo(Object entity, Class<?> type, Type genericType, Annotation[] annotations,
            MediaType mediaType, MultivaluedMap<String, Object> httpHeaders, OutputStream entityStream)
                    throws IOException, WebApplicationException {
        om.writeValue(entityStream, entity);
    }
}
