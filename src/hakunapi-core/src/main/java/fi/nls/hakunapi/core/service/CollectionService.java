package fi.nls.hakunapi.core.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.MetadataFormat;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.extension.ApiExtension;
import fi.nls.hakunapi.core.extension.RequestContext;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.i18n.LangNegotiation;
import fi.nls.hakunapi.core.param.LangParam;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.schema.JsonSchemaUtil;
import fi.nls.hakunapi.core.schemas.CollectionInfo;
import fi.nls.hakunapi.core.schemas.CollectionsContent;
import fi.nls.hakunapi.core.schemas.Crs;
import fi.nls.hakunapi.core.schemas.Extent;
import fi.nls.hakunapi.core.schemas.GeoJSONGeometrySchema;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.schemas.OAS30toJsonSchema;
import fi.nls.hakunapi.core.schemas.Queryables;
import fi.nls.hakunapi.core.schemas.SchemaDefinition;
import fi.nls.hakunapi.core.schemas.SpatialExtent;
import fi.nls.hakunapi.core.schemas.TemporalExtent;
import fi.nls.hakunapi.core.schemas.Trs;
import fi.nls.hakunapi.core.util.CrsUtil;
import fi.nls.hakunapi.core.util.Links;
import fi.nls.hakunapi.core.util.StableOrder;
import fi.nls.hakunapi.core.util.U;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;

/**
 * The collection metadata resources: /collections, /collections/{collectionId},
 * and its queryables and schema.
 */
public class CollectionService extends ServiceBase {

    private static final String ITEMS_REL = "items";
    private static final String APPLICATION_SCHEMA = "application/schema+json";

    public CollectionService(FeatureServiceConfig service) {
        super(service);
    }

    /**
     * @param contentType media type of the representation, JSON or HTML
     */
    public Localized<CollectionsContent> getCollections(ServiceRequest request, String contentType) {
        List<String> available = service.getLanguages();
        String lang = resolveLang(request);

        FeatureServiceConfig localizedService = service.localized(lang);
        Map<String, String> queryParams = getPropagatedQueryParams(request);
        if (lang != null) {
            queryParams.put(LangParam.PARAM_NAME, lang);
        }

        String baseUrl = getServerUrl(request);
        String path = baseUrl + "/collections";
        List<Link> links = new ArrayList<>();
        links.add(Links.getSelfLink(path, queryParams, contentType, lang));
        for (MetadataFormat format : service.getMetadataFormats()) {
            if (!format.contentTypes.contains(contentType)) {
                String mimeType = format == MetadataFormat.JSON ? APPLICATION_JSON : TEXT_HTML;
                links.add(Links.getAlternateLink(path, queryParams, mimeType, format.id));
            }
        }
        links.addAll(Links.getAlternateLangLinks(path, queryParams, contentType, available, lang));
        links.addAll(service.getCollectionsAdditionalLinks());

        List<CollectionInfo> collections = new ArrayList<>();
        RequestContext extensionRequest = toExtensionRequest(request);
        for (FeatureType ft : localizedService.getCollections()) {
            CollectionInfo info = toCollectionInfo(baseUrl, localizedService, ft, queryParams, lang, Collections.emptyList());
            addExtensionProperties(info, ft, extensionRequest);
            collections.add(info);
        }
        Map<String, String> extensionParams = getExtensionQueryParams(request);
        for (ApiExtension extension : service.getApiExtensions()) {
            collections.addAll(extension.getCollections(extensionRequest, extensionParams));
        }

        return new Localized<>(new CollectionsContent(links, collections), lang, available);
    }

    /**
     * @param contentType media type of the representation, JSON or HTML
     * @return null if no such collection, neither a feature collection nor one
     *         published by an API extension. The language is the collection's
     *         own when an extension has told it.
     */
    public Localized<CollectionInfo> getCollection(String collectionId, ServiceRequest request, String contentType) {
        List<String> available = service.getLanguages();
        String lang = resolveLang(request);

        FeatureServiceConfig localizedService = service.localized(lang);
        FeatureType localizedFt = localizedService.getCollection(collectionId);

        Map<String, String> queryParams = getPropagatedQueryParams(request);
        String baseUrl = getServerUrl(request);

        RequestContext extensionRequest = toExtensionRequest(request);

        CollectionInfo info;
        if (localizedFt != null) {
            String path = baseUrl + "/collections/" + collectionId;
            List<Link> alternates = Links.getAlternateLangLinks(path, queryParams, contentType, available, lang);
            info = toCollectionInfo(baseUrl, localizedService, localizedFt, queryParams, lang, alternates);
            addExtensionProperties(info, localizedFt, extensionRequest);
        } else {
            info = findExtensionCollection(extensionRequest, collectionId, getExtensionQueryParams(request));
            if (info == null) {
                return null;
            }
        }

        return new Localized<>(info, info.getLang() == null ? lang : info.getLang(), available);
    }

    /**
     * The queryable property names are identifiers rather than linguistic text,
     * but the collection title and description this document carries are the
     * same descriptive elements /collections/{collectionId} localizes, so they
     * are read through the localized service.
     *
     * @return null if no such feature collection
     */
    public Localized<Queryables> getQueryables(String collectionId, ServiceRequest request) {
        String lang = resolveLang(request);
        FeatureType ft = service.localized(lang).getCollection(collectionId);
        if (ft == null) {
            return null;
        }
        String id = getServerUrl(request) + "/collections/" + collectionId + "/queryables";
        Queryables queryables = new Queryables(ft.getName(), id, ft.getTitle(), ft.getDescription());
        for (HakunaProperty queryable : ft.getQueryableProperties()) {
            queryables.addProperty(queryable.getName(), queryable.getSchema());
        }
        return new Localized<>(queryables, lang, service.getLanguages());
    }

    /**
     * The schema is localized by the collection's own schema files, not by the
     * service's declared languages.
     *
     * @return null if no such feature collection
     */
    public Localized<SchemaDefinition> getSchema(String collectionId, ServiceRequest request) {
        FeatureType ft = service.getCollection(collectionId);
        if (ft == null) {
            return null;
        }

        String id = getServerUrl(request) + "/collections/" + collectionId + "/schema";

        Map<String, Schema<?>> schemas = ft.getLangToSchema();

        List<String> available = new ArrayList<>(schemas.keySet());
        String resolvedLang = null;
        Schema<?> collectionSchema = null;
        if (!schemas.isEmpty()) {
            resolvedLang = LangNegotiation.resolve(available, request.getQueryParameter(LangParam.PARAM_NAME),
                    request.acceptLanguages().get());
            collectionSchema = schemas.get(resolvedLang);
        }

        String title = collectionSchema != null && collectionSchema.getTitle() != null
                ? collectionSchema.getTitle()
                : "Schema for " + (ft.getTitle() != null ? ft.getTitle() : ft.getId());
        String description = collectionSchema != null && collectionSchema.getDescription() != null
                ? collectionSchema.getDescription()
                : "JSON Schema describing the properties for each feature";

        SchemaDefinition definition = new SchemaDefinition(id, title, description);

        definition.addProperty("type", new StringSchema()._enum(Collections.singletonList("Feature")));
        definition.addProperty("id", ft.getId().getSchema());
        if (ft.getGeom() != null) {
            definition.addProperty("geometry", GeoJSONGeometrySchema.getSchema(ft.getGeom().getGeometryType()));
        } else {
            ObjectSchema nullSchema = new ObjectSchema();
            nullSchema.addEnumItemObject(null);
            definition.addProperty("geometry", nullSchema);
        }

        ObjectSchema properties = new ObjectSchema();
        List<String> required = new ArrayList<>();
        for (HakunaProperty p : ft.getSchemaProperties()) {
            if (p.getType() == HakunaPropertyType.GEOMETRY) {
                HakunaGeometryType type = ((HakunaPropertyGeometry) p).getGeometryType();
                properties.addProperty(p.getName(), GeoJSONGeometrySchema.getSchema(type));
            } else {
                Schema<?> schema = p.getSchema();
                if (schema != null) {
                    schema = OAS30toJsonSchema.toJsonSchema(schema);
                    if (collectionSchema != null) {
                        Schema<?> propLangSchema = JsonSchemaUtil.getPropertySchema(collectionSchema, p.getName());
                        if (propLangSchema != null) {
                            if (propLangSchema.getTitle() != null) schema.setTitle(propLangSchema.getTitle());
                            if (propLangSchema.getDescription() != null) schema.setDescription(propLangSchema.getDescription());
                        }
                    }
                    properties.addProperty(p.getName(), schema);
                }
            }
            if (!p.nullable()) {
                required.add(p.getName());
            }
        }
        if (!required.isEmpty()) {
            properties.setRequired(required);
        }
        definition.addProperty("properties", properties);

        return new Localized<>(definition, resolvedLang, available);
    }

    /**
     * @param lang resolved language, or null when this resource is not localized.
     *        It is put into queryParams, which already feeds every link builder
     *        below, so items, describedby and queryables hrefs propagate it with
     *        no per-link change. Links whose content depends on the language also
     *        carry it as hreflang.
     * @param extraLinks links to append, for instance rel=alternate hreflang
     *        links naming the other languages this resource can be served in
     */
    protected CollectionInfo toCollectionInfo(String baseUrl, FeatureServiceConfig localizedService, FeatureType ft,
            Map<String, String> queryParams, String lang, List<Link> extraLinks) {
        // Copy rather than mutate: callers reuse one map across collections, and
        // the f= handling below already relies on this map being ours to poke at
        if (lang != null) {
            queryParams = new LinkedHashMap<>(queryParams);
            queryParams.put(LangParam.PARAM_NAME, lang);
        }
        String id = ft.getName();
        String title = ft.getTitle();
        String description = ft.getDescription();

        String collectionPath = baseUrl + "/collections/" + ft.getName();

        List<Link> links = new ArrayList<>();
        // /collections/{collectionId}/items
        for (OutputFormat f : localizedService.getOutputFormats()) {
            links.add(new Link(collectionPath + "/items" + U.toQuery(queryParams), ITEMS_REL, f.getMimeType()));
        }

        // /collections/{collectionId}/items?f={format}
        for (OutputFormat f : localizedService.getOutputFormats()) {
            queryParams.put("f", f.getId());
            links.add(new Link(collectionPath + "/items" + U.toQuery(queryParams), ITEMS_REL, f.getMimeType()));
            queryParams.remove("f");
        }

        String query = U.toQuery(queryParams);
        // The schema this points at is itself localized, so the link declares
        // the language it will be served in
        links.add(new Link(collectionPath + "/schema" + query, "describedby", APPLICATION_SCHEMA, null, lang));
        links.add(new Link(collectionPath + "/queryables" + query,
                "http://www.opengis.net/def/rel/ogc/1.0/queryables", APPLICATION_SCHEMA));

        for (ApiExtension extension : localizedService.getApiExtensions()) {
            links.addAll(extension.getCollectionLinks(ft, baseUrl, queryParams));
        }

        // Add configured additional links
        links.addAll(ft.getAdditionalLinks());
        links.addAll(extraLinks);

        String[] crs = null;
        String storageCrs = null;
        if (ft.getGeom() != null) {
            int[] srids = ft.getGeom().getSrid();
            crs = new String[srids.length];
            for (int i = 0; i < srids.length; i++) {
                crs[i] = CrsUtil.toUri(srids[i]);
            }
            storageCrs = CrsUtil.toUri(ft.getGeom().getStorageSRID());
        }

        double[] bbox = ft.getSpatialExtent();
        Instant[] temporal = ft.getTemporalExtent();
        SpatialExtent spatialExtent = bbox == null ? null : new SpatialExtent(bbox, Crs.CRS84);
        TemporalExtent temporalExtent = temporal == null ? null : new TemporalExtent(temporal, Trs.Gregorian);
        Extent extent = new Extent(spatialExtent, temporalExtent);

        CollectionInfo ci = new CollectionInfo(id, title, description, links, extent, crs, storageCrs);
        ci.setExtensions(ft.getMetadata());
        ci.setAttribution(ft.getAttribution());
        ci.setKeywords(ft.getKeywords());
        return ci;
    }

    private void addExtensionProperties(CollectionInfo info, FeatureType ft, RequestContext request) {
        for (ApiExtension extension : service.getApiExtensions()) {
            StableOrder.ofMap(extension.getCollectionProperties(ft, request)).forEach(info::setProperty);
        }
    }

    private CollectionInfo findExtensionCollection(RequestContext request, String collectionId,
            Map<String, String> queryParams) {
        for (ApiExtension extension : service.getApiExtensions()) {
            for (CollectionInfo info : extension.getCollections(request, queryParams)) {
                if (collectionId.equals(info.getId())) {
                    return info;
                }
            }
        }
        return null;
    }

}
