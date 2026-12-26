package fi.nls.hakunapi.core.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.Before;
import org.junit.Test;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.core.schemas.Queryables;
import io.swagger.v3.oas.models.servers.Server;

public class CollectionServiceTest {

    private SimpleFeatureType myCollection;
    private CollectionService collections;

    @Before
    public void init() {
        myCollection = new SimpleFeatureType() {
            @Override
            public FeatureProducer getFeatureProducer() {
                return null;
            }
        };
        myCollection.setName("myCollection");
        myCollection.setId(new HakunaPropertyString("id", "t", "id", false, true, HakunaPropertyWriters.HIDDEN));
        myCollection.setTitle("My collection");
        myCollection.setProperties(Collections.emptyList());
        myCollection.setStaticFilters(Collections.emptyList());

        FeatureServiceConfig service = new FeatureServiceConfig() {
            @Override
            public Collection<OutputFormat> getOutputFormats() {
                return Collections.emptyList();
            }

            @Override
            public OutputFormat getOutputFormat(String f) {
                return null;
            }

            @Override
            public Collection<FeatureType> getCollections() {
                return Arrays.asList(myCollection);
            }

            @Override
            public FeatureType getCollection(String name) {
                return myCollection.getName().equals(name) ? myCollection : null;
            }
        };
        service.setServer(new Server().url("https://example.org/api"));
        collections = new CollectionService(service);
    }

    @Test
    public void testGetQueryables() throws Exception {
        assertNull(collections.getQueryables("nope", ctx()));

        Localized<Queryables> queryables = collections.getQueryables("myCollection", ctx());
        assertEquals("https://example.org/api/collections/myCollection/queryables", queryables.content().getId());
        assertEquals("My collection", queryables.content().getTitle());
        // the service declares no languages, so nothing is negotiated
        assertNull(queryables.lang());
    }

    @Test
    public void testGetSchema() throws Exception {
        assertNull(collections.getSchema("nope", ctx()));
        assertEquals("Schema for My collection", collections.getSchema("myCollection", ctx()).content().getTitle());
    }

    private static ServiceRequest ctx() {
        return new ServiceRequest("collections", Map.of(), () -> List.of(), null, new TreeMap<>(String.CASE_INSENSITIVE_ORDER), __ -> null);
    }

}
