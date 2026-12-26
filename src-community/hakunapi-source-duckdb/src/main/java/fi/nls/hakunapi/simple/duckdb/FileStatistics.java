package fi.nls.hakunapi.simple.duckdb;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.property.HakunaProperty;

/**
 * What the footers of a collection's files tell about its columns, read once at startup, to choose how a query
 * reads a remote file. {@link #matchesPerRowGroup} is a guess that only the speed depends on.
 * {@link #getPageBound} depends on the files being the same as at startup.
 */
class FileStatistics {

    /** Of the rows, when nothing is known of the values */
    private static final double RANGE_FRACTION = 1.0 / 3;
    private static final double LIKE_FRACTION = 0.005;

    /** @param bits compressed size of a value, @param nulls fraction of nulls */
    record Column(double bits, double nulls) {
    }

    /** The ids of a row group, no nulls among them */
    record Ids(long min, long max, long rows) {
    }

    private final double rowsPerRowGroup;
    // DuckDB identifiers are case-insensitive
    private final Map<String, Column> columns = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Ids[] ids;

    /** @param ids of the row groups where they are known, empty when a page needs not be bounded */
    FileStatistics(double rowsPerRowGroup, Map<String, Column> columns, List<Ids> ids) {
        this.rowsPerRowGroup = rowsPerRowGroup;
        this.columns.putAll(columns);
        this.ids = ids.toArray(new Ids[0]);
    }

    /**
     * @param rows path, (not null), rows in a row group, bits of a value, fraction of nulls and
     *        "min max rows,…" of the row groups of the id, else null
     */
    static FileStatistics parse(List<String[]> rows) {
        Map<String, Column> columns = new HashMap<>();
        List<Ids> ids = new ArrayList<>();
        double rowsPerRowGroup = 0;
        for (String[] row : rows) {
            rowsPerRowGroup = Double.parseDouble(row[2]);
            columns.put(row[0], new Column(Double.parseDouble(row[3]), Double.parseDouble(row[4])));
            if (row[5] != null) {
                for (String rowGroup : row[5].split(",")) {
                    String[] parts = rowGroup.split(" ");
                    ids.add(new Ids(Long.parseLong(parts[0]), Long.parseLong(parts[1]), Long.parseLong(parts[2])));
                }
            }
        }
        return new FileStatistics(rowsPerRowGroup, columns, ids);
    }

    /** How many rows of an average row group are likely to pass the filters */
    double matchesPerRowGroup(List<Filter> filters) {
        return rowsPerRowGroup * fractionOfAll(filters);
    }

    private double fractionOfAll(List<?> filters) {
        double fraction = 1;
        for (Object filter : filters) {
            fraction *= fraction((Filter) filter);
        }
        return fraction;
    }

    private double fraction(Filter filter) {
        if (filter.getValue() instanceof Geometry) {
            // Of the row groups that are read at all, the covering bbox leaves out the others
            return 1;
        }
        Column column = filter.getProp() == null ? null : columns.get(filter.getProp().getColumn());
        switch (filter.getOp()) {
        case EQUAL_TO:
            // A value that takes n bits even when packed is one of about 2^n
            return column == null ? 1 : Math.pow(2, -column.bits());
        case GREATER_THAN:
        case GREATER_THAN_OR_EQUAL_TO:
        case LESS_THAN:
        case LESS_THAN_OR_EQUAL_TO:
            return RANGE_FRACTION;
        case LIKE:
            return LIKE_FRACTION;
        case NULL:
            return column == null ? 1 : column.nulls();
        case AND:
            return fractionOfAll((List<?>) filter.getValue());
        case OR:
            return Math.min(1, ((List<?>) filter.getValue()).stream().mapToDouble(it -> fraction((Filter) it)).sum());
        default:
            return 1;
        }
    }

    /** The order of a collection has its id in a wrapper, so not the same object. A composite or static one has no column. */
    static boolean isSameColumn(HakunaProperty a, HakunaProperty b) {
        return a == b || a != null && b != null && a.getColumn() != null && a.getColumn().equalsIgnoreCase(b.getColumn());
    }

    /**
     * An additional filter for a page of the features in the order of their id, which every row of the page passes:
     * the row groups that lie wholly before it have enough rows for the page. DuckDB learns such a bound only
     * by reading, and fetches several row groups before. Where the ids are in no order in the file, nothing is left out.
     *
     * @param rows of the page and those skipped before it
     * @return null when the filters are of something else than the id, or there are not that many rows
     */
    Filter getPageBound(HakunaProperty id, List<Filter> filters, List<OrderBy> orderBy, long rows) {
        if (ids.length == 0 || orderBy == null || orderBy.size() != 1 || !isSameColumn(orderBy.get(0).getProperty(), id)) {
            return null;
        }
        long from = Long.MIN_VALUE;
        long to = Long.MAX_VALUE;
        for (Filter filter : filters) {
            if (!isSameColumn(filter.getProp(), id) || !(filter.getValue() instanceof Integer || filter.getValue() instanceof Long)) {
                return null;
            }
            long value = ((Number) filter.getValue()).longValue();
            switch (filter.getOp()) {
            case GREATER_THAN_OR_EQUAL_TO:
                from = Math.max(from, value);
                break;
            case LESS_THAN_OR_EQUAL_TO:
                to = Math.min(to, value);
                break;
            default:
                return null;
            }
        }
        boolean ascending = orderBy.get(0).isAscending();
        long min = from;
        long max = to;
        Ids[] whole = Arrays.stream(ids)
                .filter(it -> it.min() >= min && it.max() <= max)
                .sorted(ascending ? Comparator.comparingLong(Ids::max) : Comparator.comparingLong(Ids::min).reversed())
                .toArray(Ids[]::new);
        for (Ids it : whole) {
            rows -= it.rows();
            if (rows <= 0) {
                return ascending
                        ? Filter.lessThanThanOrEqualTo(id, Long.toString(it.max()))
                        : Filter.greaterThanOrEqualTo(id, Long.toString(it.min()));
            }
        }
        return null;
    }

}
