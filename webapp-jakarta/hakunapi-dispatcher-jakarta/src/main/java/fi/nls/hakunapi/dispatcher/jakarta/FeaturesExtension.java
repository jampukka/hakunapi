package fi.nls.hakunapi.dispatcher.jakarta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.swagger.v3.oas.models.parameters.Parameter;

import fi.nls.hakunapi.core.ConformanceClass;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.operation.ApiPath;
import fi.nls.hakunapi.core.operation.FunctionsMetadataOperation;
import fi.nls.hakunapi.core.operation.GetFeatureByIdOperation;
import fi.nls.hakunapi.core.operation.GetFeaturesOperation;
import fi.nls.hakunapi.core.operation.GetQueryablesOperation;
import fi.nls.hakunapi.core.operation.GetSchemaOperation;
import fi.nls.hakunapi.core.operation.OperationImpl;
import fi.nls.hakunapi.core.param.APIParam;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.schemas.FunctionsContent;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.schemas.Queryables;
import fi.nls.hakunapi.core.schemas.SchemaDefinition;
import fi.nls.hakunapi.core.service.FeatureService;
import fi.nls.hakunapi.geojson.FeatureCollectionGeoJSON;
import fi.nls.hakunapi.geojson.FeatureGeoJSON;
import fi.nls.hakunapi.simple.servlet.jakarta.MediaTypes;
import fi.nls.hakunapi.simple.servlet.operation.param.SimplePathParam;

/**
 * The OGC API - Features operations and conformance classes. Left out of a service that publishes no feature
 * collections, which then exposes neither the paths nor the conformance classes.
 */
public class FeaturesExtension implements ApiExtension, RouteProvider {

    private final boolean htmlEnabled;

    public FeaturesExtension(boolean htmlEnabled) {
        this.htmlEnabled = htmlEnabled;
    }

    @Override
    public String getName() {
        return "OGC API - Features";
    }

    @Override
    public List<ConformanceClass> getConformanceClasses() {
        List<ConformanceClass> classes = new ArrayList<>();
        classes.add(ConformanceClass.COMMON_COLLECTIONS);
        classes.add(ConformanceClass.Core);
        classes.add(ConformanceClass.OpenAPI30);
        classes.add(ConformanceClass.GeoJSON);
        if (htmlEnabled) {
            classes.add(ConformanceClass.HTML);
        }
        classes.add(ConformanceClass.CRS);
        classes.add(ConformanceClass.GPKG);

        classes.add(ConformanceClass.QUERYABLES);
        classes.add(ConformanceClass.QUERYABLES_QUERY_PARAMETERS);
        classes.add(ConformanceClass.FILTER);
        classes.add(ConformanceClass.FEATURES_FILTER);

        classes.add(ConformanceClass.CQL2_TEXT);
        // classes.add(ConformanceClass.CQL2_JSON_ENCODING);
        classes.add(ConformanceClass.BASIC_CQL2);
        classes.add(ConformanceClass.ADVANCED_COMPARISON_OPERATORS);
        classes.add(ConformanceClass.CASE_INSENSITIVE_COMPARISON);
        classes.add(ConformanceClass.BASIC_SPATIAL_FUNCTIONS);
        classes.add(ConformanceClass.BAISC_SPATIAL_FUNCTIONS_PLUS);
        classes.add(ConformanceClass.SPATIAL_FUNCTIONS);
        classes.add(ConformanceClass.FUNCTIONS);
        return classes;
    }

    @Override
    public List<Route> getRoutes(Dispatcher dispatcher) {
        List<Route> routes = new ArrayList<>(new ItemRoutes(dispatcher).getRoutes());
        routes.addAll(new CollectionRoutes(dispatcher).getRoutes());
        return routes;
    }

    @Override
    public List<ApiPath> getApiPaths(FeatureServiceConfig service) {
        Map<String, Class<?>> feature = new HashMap<>();
        Map<String, Class<?>> features = new HashMap<>();
        for (OutputFormat format : service.getOutputFormats()) {
            feature.put(format.getMimeType(), FeatureGeoJSON.class);
            features.put(format.getMimeType(), FeatureCollectionGeoJSON.class);
        }
        Map<String, Class<?>> queryables = new HashMap<>();
        queryables.put(MediaTypes.APPLICATION_SCHEMA, Queryables.class);
        queryables.put(Dispatcher.HTML, Queryables.class);

        List<ApiPath> paths = new ArrayList<>();
        for (FeatureType ft : service.getCollections()) {
            List<APIParam> params = new ArrayList<>();
            params.add(new SimplePathParam("featureId"));
            params.addAll(FeatureService.getCollectionItemParameters(service, ft));
            paths.add(new ApiPath("/collections/" + ft.getName() + "/items/{featureId}", new GetFeatureByIdOperation(), feature, params));
        }
        for (FeatureType ft : service.getCollections()) {
            paths.add(new ApiPath("/collections/" + ft.getName() + "/items", new GetFeaturesOperation(), features,
                    FeatureService.getCollectionItemsParameters(service, ft)));
        }
        paths.add(new ApiPath("/collections/{collectionId}/schema", new GetSchemaOperation(),
                Map.of(MediaTypes.APPLICATION_SCHEMA, SchemaDefinition.class),
                List.of(new SimplePathParam("collectionId"), new LangParam())));
        for (FeatureType ft : service.getCollections()) {
            paths.add(new ApiPath("/collections/" + ft.getName() + "/queryables", new GetQueryablesOperation(), queryables, null));
        }
        paths.add(new ApiPath("/functions", new FunctionsMetadataOperation(), Map.of(Dispatcher.JSON, FunctionsContent.class), null));
        paths.add(new ApiPath("/items", new GetFeaturesOperation(), features, asCommon(FeatureService.ITEMS_PARAMS)));
        return paths;
    }

    /** All of them to the components of the document, also those that /items has alone */
    private static List<APIParam> asCommon(List<? extends APIParam> params) {
        List<APIParam> common = new ArrayList<>(params.size());
        for (APIParam param : params) {
            common.add(new APIParam() {

                @Override
                public String getParamName() {
                    return param.getParamName();
                }

                @Override
                public Parameter toParameter(FeatureServiceConfig service) {
                    return param.toParameter(service);
                }

            });
        }
        return common;
    }

    /** No JAX-RS resources */
    @Override
    public List<OperationImpl> getOperations() {
        return List.of();
    }

    @Override
    public Map<Class<?>, Object> getInjectables() {
        return Map.of();
    }

    @Override
    public List<Link> getLandingPageLinks(String baseUrl, Map<String, String> queryParams) {
        return List.of();
    }

    @Override
    public List<Link> getCollectionLinks(FeatureType ft, String baseUrl, Map<String, String> queryParams) {
        return List.of();
    }

    @Override
    public List<CollectionInfo> getCollections(String baseUrl, Map<String, String> queryParams) {
        return List.of();
    }

    @Override
    public List<String> getCollectionIds(String resource) {
        return List.of();
    }

    @Override
    public Map<String, List<String>> getFormatMediaTypes() {
        return Map.of();
    }

    @Override
    public void close() {
        // NOP
    }
}
