package fi.nls.hakunapi.core.util;

import static org.junit.Assert.assertEquals;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

public class StableOrderTest {

    @Test
    public void testOnlyMapsWithoutAnOrderAreSorted() {
        Map<String, Object> own = new LinkedHashMap<>();
        own.put("z", 1);
        own.put("y", Map.of("d", 1, "c", List.of(Map.of("b", 1, "a", 2)), "e", 3));
        own.put("x", null);
        assertEquals("{z=1, y={c=[{a=2, b=1}], d=1, e=3}, x=null}", StableOrder.of(own).toString());
        assertEquals("text", StableOrder.of("text"));
    }

}
