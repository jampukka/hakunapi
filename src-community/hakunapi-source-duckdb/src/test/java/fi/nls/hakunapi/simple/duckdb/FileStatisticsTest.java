package fi.nls.hakunapi.simple.duckdb;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.Test;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;
import org.locationtech.jts.geom.GeometryFactory;

import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyHidden;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyGeometry;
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
            Filter bound = new FileStatistics(8, Map.of(), known, List.of())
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
    public void testRowGroupsOfFilters() {
        HakunaPropertyGeometry geom = new HakunaPropertyGeometry("geom", "t", "geom", true, HakunaGeometryType.POINT, new int[] { 84 }, 84, 2, true);
        FileStatistics statistics = FileStatistics.parse(List.of(
                bbox("xmin", "0 1 10,10 11 10,? ? 5"), bbox("ymin", "0 1 10,0 1 10,? ? 5"),
                bbox("xmax", "8 9 10,18 19 10,? ? 5"), bbox("ymax", "8 9 10,8 9 10,? ? 5")));
        Filter first = Filter.intersects(geom, box(1, 1, 2, 2));
        Filter between = Filter.intersects(geom, box(9.2, 1, 9.8, 2));
        assertEquals(List.of(0L, 20L), firstRows(statistics, first));
        // The one that is not known
        assertEquals(List.of(20L), firstRows(statistics, between));
        assertEquals(List.of(0L, 10L, 20L), firstRows(statistics));
        assertEquals(List.of(0L, 10L, 20L), firstRows(statistics, Filter.or(List.of(first, between))));
        assertEquals(List.of(20L), firstRows(statistics, Filter.and(List.of(first, between))));
        assertEquals(List.of(10L, 20L), firstRows(statistics, Filter.greaterThanOrEqualTo(ID, "10")));
        assertEquals(List.of(0L, 10L, 20L), firstRows(statistics, Filter.greaterThanOrEqualTo(ID, "9")));
        assertNull(FileStatistics.parse(List.<String[]>of(bbox("xmin", "0 1 10"))).getRowGroups(ID, List.of()));
    }

    /** Of eight row groups side by side, each with a value of 100 bytes on a row */
    @Test
    public void testFewRowGroupsAreReadAtOnceUnlessMostlyInVain() {
        HakunaPropertyGeometry geom = new HakunaPropertyGeometry("geom", "t", "geom", true, HakunaGeometryType.POINT, new int[] { 84 }, 84, 2, true);
        List<HakunaProperty> properties = List.of(geom, new HakunaPropertyLong("big", "t", "big", false, false, null));
        Filter all = Filter.intersects(geom, box(0, 0, 8, 1));
        Filter sliver = Filter.intersects(geom, box(0, 0, 8, 0.001));
        FileStatistics small = sideBySide(8, 10_000);
        assertTrue(small.readsFewRowGroups(ID, List.of(all), properties, 1000));
        assertFalse(small.readsFewRowGroups(ID, List.of(), properties, 1000));
        FileStatistics large = sideBySide(8, 120_000);
        assertFalse(large.readsFewRowGroups(ID, List.of(all), properties, 1000));
        assertTrue(large.readsFewRowGroups(ID, List.of(all), List.of(geom), 1000));
        // The page needs all of them
        assertTrue(large.readsFewRowGroups(ID, List.of(sliver), properties, 1000));
        assertTrue(large.readsFewRowGroups(ID, List.of(Filter.intersects(geom, box(3.1, 0, 3.9, 1))), properties, 1000));
        FileStatistics many = sideBySide(9, 10_000);
        assertFalse(many.readsFewRowGroups(ID, List.of(all), properties, 44_999));
        assertTrue(many.readsFewRowGroups(ID, List.of(all), properties, 45_000));
    }

    private static FileStatistics sideBySide(int rowGroups, int rows) {
        List<FileStatistics.Extent> extents = new ArrayList<>();
        for (int i = 0; i < rowGroups; i++) {
            extents.add(new FileStatistics.Extent(i, 0, i + 0.99, 1, (long) i * rows, rows));
        }
        return new FileStatistics(rows, Map.of("big", new FileStatistics.Column(800, 0)), List.of(), extents);
    }

    private static List<Long> firstRows(FileStatistics statistics, Filter... filters) {
        return statistics.getRowGroups(ID, List.of(filters)).stream().map(FileStatistics.Extent::firstRow).toList();
    }

    private static String[] bbox(String field, String rowGroups) {
        return new String[] { "bbox, " + field, "true", "10", "8", "0", null, rowGroups };
    }

    private static Geometry box(double xmin, double ymin, double xmax, double ymax) {
        return new GeometryFactory().toGeometry(new Envelope(xmin, xmax, ymin, ymax));
    }

    @Test
    public void testNoPageBoundWithOtherFiltersOrOrder() {
        FileStatistics statistics = new FileStatistics(10, Map.of(), List.of(new FileStatistics.Ids(1, 10, 10)), List.of());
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
