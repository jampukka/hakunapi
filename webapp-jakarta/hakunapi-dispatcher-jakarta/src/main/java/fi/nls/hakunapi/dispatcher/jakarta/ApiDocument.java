package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.Paths;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.MetadataFormat;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.extension.OpenAPISchemaContributors;
import fi.nls.hakunapi.core.operation.ApiOperation;
import fi.nls.hakunapi.core.operation.ApiPath;
import fi.nls.hakunapi.core.operation.ApiTag;
import fi.nls.hakunapi.core.operation.CollectionMetadataOperation;
import fi.nls.hakunapi.core.operation.CollectionsMetadataOperation;
import fi.nls.hakunapi.core.operation.ConformanceOperation;
import fi.nls.hakunapi.core.operation.LandingPageOperation;
import fi.nls.hakunapi.core.param.APIParam;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.schemas.CollectionsContent;
import fi.nls.hakunapi.core.schemas.Component;
import fi.nls.hakunapi.core.schemas.ConformanceClasses;
import fi.nls.hakunapi.core.schemas.FeaturesException;
import fi.nls.hakunapi.core.schemas.Root;
import fi.nls.hakunapi.simple.servlet.operation.param.SimplePathParam;

/** Makes the OpenAPI document of what every service has and of what its extensions tell of themselves */
class ApiDocument {

    private final FeatureServiceConfig service;
    private final Map<String, Parameter> parameters = new HashMap<>();
    private final Map<String, Schema> schemas = new HashMap<>();

    ApiDocument(FeatureServiceConfig service) {
        this.service = service;
    }

    /**
     * @param headers of the request, for the address of the service
     * @param isServed whether there is a route for a path. One that has none is left out.
     */
    OpenAPI create(UnaryOperator<String> headers, Predicate<String> isServed) {
        List<ApiPath> served = new ArrayList<>();
        for (ApiPath path : getApiPaths()) {
            if (isServed.test(path.path())) {
                served.add(path);
            }
        }
        OpenAPI openApi = new OpenAPI();
        openApi.info(service.getInfo());
        openApi.servers(List.of(getServer(headers)));
        openApi.tags(getTags(served));
        Paths paths = new Paths();
        for (ApiPath path : served) {
            paths.addPathItem(path.path(), getPathItem(path));
        }
        openApi.paths(paths);
        addCollectionProperties();
        openApi.components(new Components()
                .parameters(parameters)
                .schemas(schemas)
                .securitySchemes(service.getSecuritySchemes()));
        openApi.setSecurity(service.getSecurityRequirements());
        return openApi;
    }

    private Server getServer(UnaryOperator<String> headers) {
        Server server = service.getServer();
        String url = service.getCurrentServerURL(headers);
        if (url.equals(server.getUrl())) {
            return server;
        }
        Server current = new Server();
        current.setUrl(url);
        current.setDescription(server.getDescription());
        current.setExtensions(server.getExtensions());
        current.setVariables(server.getVariables());
        return current;
    }

    private List<ApiPath> getApiPaths() {
        List<LangParam> lang = List.of(new LangParam());
        List<ApiPath> paths = new ArrayList<>();
        paths.add(new ApiPath("/", new LandingPageOperation(), jsonAndHtml(Root.class), lang));
        paths.add(new ApiPath("/collections", new CollectionsMetadataOperation(), jsonAndHtml(CollectionsContent.class), lang));
        paths.add(new ApiPath("/collections/{collectionId}", new CollectionMetadataOperation(), jsonAndHtml(CollectionInfo.class),
                List.of(new SimplePathParam("collectionId"), new LangParam())));
        Map<String, Class<?>> conformance = new HashMap<>();
        conformance.put(Dispatcher.JSON, ConformanceClasses.class);
        conformance.put(Dispatcher.HTML, String.class);
        paths.add(new ApiPath("/conformance", new ConformanceOperation(), conformance, null));
        for (ApiExtension extension : service.getApiExtensions()) {
            paths.addAll(extension.getApiPaths(service));
        }
        return paths;
    }

    private static Map<String, Class<?>> jsonAndHtml(Class<?> content) {
        Map<String, Class<?>> responses = new HashMap<>();
        responses.put(Dispatcher.JSON, content);
        responses.put(Dispatcher.HTML, content);
        return responses;
    }

    private static List<Tag> getTags(List<ApiPath> paths) {
        List<Tag> tags = new ArrayList<>();
        List<ApiTag> added = new ArrayList<>();
        for (ApiPath path : paths) {
            ApiTag tag = path.operation().getTag();
            if (!added.contains(tag)) {
                added.add(tag);
                tags.add(new Tag().name(tag.name()).description(tag.description));
            }
        }
        return tags;
    }

    private PathItem getPathItem(ApiPath path) {
        ApiOperation op = path.operation();
        Content content = new Content();
        path.responses().forEach((contentType, entity) -> {
            if (!isUnregisteredMetadataType(contentType)) {
                content.addMediaType(contentType, new MediaType().schema(getSchema(entity)));
            }
        });
        ApiResponses responses = new ApiResponses();
        responses.addApiResponse("200", new ApiResponse().description(op.get200Description()).content(content));
        responses._default(new ApiResponse()
                .description("An error occured")
                .content(new Content().addMediaType(Dispatcher.JSON, new MediaType().schema(getSchema(FeaturesException.class)))));
        return new PathItem().get(new Operation()
                .summary(op.getSummary())
                .description(op.getDescription())
                .tags(List.of(op.getTag().name()))
                .responses(responses)
                .parameters(getParameters(path.parameters())));
    }

    /** Routes know every metadata media type, only registered ones are served */
    private boolean isUnregisteredMetadataType(String contentType) {
        for (MetadataFormat format : MetadataFormat.values()) {
            if (format.contentTypes.contains(contentType) && !service.getMetadataFormats().contains(format)) {
                return true;
            }
        }
        return false;
    }

    private List<Parameter> getParameters(List<? extends APIParam> params) {
        if (params == null) {
            return null;
        }
        List<Parameter> list = new ArrayList<>(params.size());
        for (APIParam param : params) {
            Parameter parameter = param.toParameter(service);
            if (parameter == null) {
                // Doesn't want to be visible
                continue;
            }
            if (param.isCommon()) {
                String name = parameter.getName();
                parameters.put(name, parameter);
                Parameter ref = new Parameter();
                // A name with a '.' would be taken for the address of a document
                ref.set$ref(name.indexOf('.') < 0 ? name : "#/components/parameters/" + name);
                list.add(ref);
            } else {
                list.add(parameter);
            }
        }
        return list;
    }

    private Schema<?> getSchema(Class<?> entity) {
        if (String.class.equals(entity)) {
            return new StringSchema();
        }
        if (byte[].class.equals(entity)) {
            return new StringSchema().format("binary");
        }
        if (Component.class.isAssignableFrom(entity)) {
            try {
                return ((Component) entity.getDeclaredConstructor().newInstance()).toSchema(schemas);
            } catch (ReflectiveOperationException e) {
                throw new IllegalArgumentException("No schema for " + entity, e);
            }
        }
        Schema<?> contributed = OpenAPISchemaContributors.getSchema(entity);
        if (contributed == null) {
            throw new IllegalArgumentException("No schema for " + entity);
        }
        return contributed;
    }

    /** The schema of a collection is in the components once some path has referred to it */
    private void addCollectionProperties() {
        Schema<?> collection = schemas.get(new CollectionInfo().getComponentName());
        if (collection != null) {
            for (ApiExtension extension : service.getApiExtensions()) {
                extension.getCollectionPropertySchemas().forEach(collection::addProperty);
            }
        }
    }

}
