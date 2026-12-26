package fi.nls.hakunapi.core.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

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
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyString;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import io.swagger.v3.oas.models.servers.Server;

public class FeatureServiceTest {

    private SimpleFeatureType myCollection;
    private FeatureServiceConfig service;
    private FeatureService features;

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
        myCollection.setProperties(Collections.emptyList());
        myCollection.setStaticFilters(Collections.emptyList());
        myCollection.setGeom(new HakunaPropertyGeometry("geometry", "table", null, false, null, new int[] { 84 }, 84, 2, (__, ___, ____) -> {}));

        service = new FeatureServiceConfig() {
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

            @Override
            public String getApiKeyQueryParam() {
                return "api-key";
            }
        };
        service.setServer(new Server().url("https://example.org/api"));
        service.setKnownSrids(Arrays.asList(SRIDCode.CRS84));
        features = new FeatureService(service);
    }

    @Test
    public void testParseCollectionItem() throws Exception {
        assertNull(features.parseCollectionItem("nope", "1", null, ctx(Map.of())));

        GetFeatureRequest request = features.parseCollectionItem("myCollection", "1", null,
                ctx(Map.of("api-key", List.of("secret"))));
        assertEquals("1", request.getPathParam("featureId"));
        assertEquals("myCollection", request.getPathParam("collectionId"));
        // propagated into every link minted for this request
        assertEquals("secret", request.getQueryParam("api-key"));
        // format is left for the caller to reject
        assertNull(request.getFormat());
    }

    @Test
    public void testParseCollectionItemRejectsUnknownParameter() throws Exception {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                () -> features.parseCollectionItem("myCollection", "1", null, ctx(Map.of("limit", List.of("10")))));
        assertEquals("Unknown parameter 'limit'", e.getMessage());

        // an empty value is not worth rejecting
        features.parseCollectionItem("myCollection", "1", null, ctx(Map.of("limit", List.of(""))));
    }

    private static ServiceRequest ctx(Map<String, List<String>> queryParameters) {
        return new ServiceRequest("collections", queryParameters, () -> List.of(), null, new TreeMap<>(String.CASE_INSENSITIVE_ORDER), __ -> null);
    }

}
