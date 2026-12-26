package fi.nls.hakunapi.dispatcher.jakarta;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

public class RouterTest {

    private static Router router(String... paths) {
        Router router = new Router();
        for (String path : paths) {
            router.add(new Route(path, ex -> { }));
        }
        return router;
    }

    private static String match(Router router, String path) {
        List<String> segments = Router.split(path);
        int[] bounds = new int[2 * segments.size()];
        for (int i = 0, from = 1; i < segments.size(); i++) {
            bounds[2 * i] = from;
            from += segments.get(i).length();
            bounds[2 * i + 1] = from++;
        }
        Route route = router.match(path, bounds, segments.size());
        return route == null ? null : route.getPath();
    }

    @Test
    public void whatIsWrittenOutWinsInAnyOrder() {
        Router router = router("/tiles/{set}/{matrix}", "/tiles/{set}/tilejson.json", "/collections/{id}/items/{item}", "/collections/a/items");
        assertEquals("/tiles/{set}/tilejson.json", match(router, "/tiles/x/tilejson.json"));
        assertEquals("/tiles/{set}/{matrix}", match(router, "/tiles/x/tilejson"));
        // Begins as the one written out does, and only the other goes on
        assertEquals("/collections/{id}/items/{item}", match(router, "/collections/a/items/1"));
        assertNull(match(router, "/collections/b/items"));
        assertNull(match(router, "/tiles//0"));
    }

    @Test
    public void aTemplateOfTheDocumentHasARoute() {
        Router router = router("/", "/collections/{collectionId}/items/{featureId}");
        assertTrue(router.matches("/"));
        assertTrue(router.matches("/collections/roads/items/{featureId}"));
        assertFalse(router.matches("/collections/roads/items"));
    }

}
