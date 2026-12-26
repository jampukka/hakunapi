package fi.nls.hakunapi.core.util;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SequencedMap;
import java.util.TreeMap;

/**
 * The order of the members of a JSON object that is given as a map. {@code Map.of} iterates in an order of its own in
 * each JVM, so two servers would answer the same request with different bytes.
 */
public class StableOrder {

    private StableOrder() {
        // Static methods only
    }

    /**
     * @return value, where a map without an order of its own is in the order of its keys, also inside other maps and
     *         lists. A LinkedHashMap and a TreeMap keep theirs; in Collections.unmodifiableMap they cannot be told from others.
     */
    public static Object of(Object value) {
        if (value instanceof Map<?, ?> map) {
            return ofMap(map);
        }
        if (value instanceof List<?> list) {
            List<Object> ordered = new ArrayList<>(list.size());
            for (Object o : list) {
                ordered.add(of(o));
            }
            return ordered;
        }
        return value;
    }

    /** As {@link #of} for a map */
    public static <K, V> Map<K, V> ofMap(Map<K, V> map) {
        Map<K, V> source = map instanceof SequencedMap || !hasStringKeys(map) ? map : new TreeMap<>(map);
        Map<K, V> ordered = new LinkedHashMap<>();
        for (Map.Entry<K, V> e : source.entrySet()) {
            @SuppressWarnings("unchecked")
            V value = (V) of(e.getValue());
            ordered.put(e.getKey(), value);
        }
        return ordered;
    }

    private static boolean hasStringKeys(Map<?, ?> map) {
        for (Object key : map.keySet()) {
            if (!(key instanceof String)) {
                return false;
            }
        }
        return true;
    }

}
