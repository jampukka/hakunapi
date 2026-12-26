package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.Test;

import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyHidden;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyLong;

public class FileStatisticsTest {

    private static final HakunaProperty ID = new HakunaPropertyLong("id", "t", "id", false, true, null);

    /** Row groups of any ids: overlapping, with duplicates, and some whose ids are not known */
    @Test
    public void testPageBoundLeavesOutNoRowOfThePage() {
        Random random = new Random(1);
        int bounded = 0;
        for (int i = 0; i < 20_000; i++) {
            List<Long> all = new ArrayList<>();
            List<FileStatistics.Ids> known = new ArrayList<>();
            for (int group = random.nextInt(6); group >= 0; group--) {
                int start = random.nextInt(60) - 30;
                int spread = 1 + random.nextInt(20);
                List<Long> ids = random.longs(1 + random.nextInt(8), start, start + spread).boxed().toList();
                all.addAll(ids);
                if (random.nextInt(5) > 0) {
                    known.add(new FileStatistics.Ids(Collections.min(ids), Collections.max(ids), ids.size()));
                }
            }
            boolean ascending = random.nextBoolean();
            List<Filter> filters = new ArrayList<>();
            if (random.nextBoolean()) {
                filters.add(Filter.greaterThanOrEqualTo(ID, Integer.toString(random.nextInt(60) - 30)));
            }
            if (random.nextInt(3) == 0) {
                filters.add(Filter.lessThanThanOrEqualTo(ID, Integer.toString(random.nextInt(60) - 30)));
            }
            int rows = 1 + random.nextInt(20);
            Filter bound = new FileStatistics(8, Map.of(), known)
                    .getPageBound(ID, filters, List.of(new OrderBy(ID, ascending)), rows);
            List<Long> expected = page(all, filters, ascending, rows);
            if (bound != null) {
                bounded++;
                filters.add(bound);
            }
            assertEquals(expected, page(all, filters, ascending, rows));
        }
        assertTrue("bounded " + bounded, bounded > 1000);
    }

    @Test
    public void testNoPageBoundWithOtherFiltersOrOrder() {
        FileStatistics statistics = new FileStatistics(10, Map.of(), List.of(new FileStatistics.Ids(1, 10, 10)));
        HakunaProperty other = new HakunaPropertyLong("other", "t", "other", false, false, null);
        List<OrderBy> byId = List.of(new OrderBy(ID, true));
        assertEquals(Filter.lessThanThanOrEqualTo(ID, "10"), statistics.getPageBound(ID, List.of(), byId, 10));
        assertNull(statistics.getPageBound(ID, List.of(), byId, 11));
        // As in the order of a collection and the filter of its next page
        HakunaProperty hidden = new HakunaPropertyHidden(ID);
        assertEquals(Filter.lessThanThanOrEqualTo(ID, "10"), statistics.getPageBound(ID,
                List.of(Filter.greaterThanOrEqualTo(hidden, "1")), List.of(new OrderBy(hidden, true)), 10));
        // The same name, another column
        HakunaProperty named = new HakunaPropertyLong("id", "t", "other", false, false, null);
        assertNull(statistics.getPageBound(ID, List.of(), List.of(new OrderBy(named, true)), 1));
        assertNull(statistics.getPageBound(ID, List.of(Filter.equalTo(other, "1")), byId, 1));
        assertNull(statistics.getPageBound(ID, List.of(Filter.equalTo(ID, "1")), byId, 1));
        assertNull(statistics.getPageBound(ID, List.of(), List.of(new OrderBy(other, true)), 1));
        assertNull(statistics.getPageBound(ID, List.of(), Arrays.asList(new OrderBy(ID, true), new OrderBy(other, true)), 1));
        assertNull(statistics.getPageBound(ID, List.of(), null, 1));
    }

    private static List<Long> page(List<Long> ids, List<Filter> filters, boolean ascending, int rows) {
        return ids.stream()
                .filter(id -> filters.stream().allMatch(it -> it.getOp() == FilterOp.GREATER_THAN_OR_EQUAL_TO
                        ? id >= (Long) it.getValue()
                        : id <= (Long) it.getValue()))
                .sorted(ascending ? Collections.reverseOrder().reversed() : Collections.reverseOrder())
                .limit(rows)
                .toList();
    }

}
