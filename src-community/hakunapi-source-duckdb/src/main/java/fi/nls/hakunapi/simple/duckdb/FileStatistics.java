package fi.nls.hakunapi.simple.duckdb;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.locationtech.jts.geom.Envelope;
import org.locationtech.jts.geom.Geometry;

import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;

/**
 * What the footers of a collection's files tell about its columns, read once at startup, to choose how a query
 * reads a remote file. {@link #matchesPerRowGroup} is a guess that only the speed depends on.
 * {@link #getPageBound} depends on the files being the same as at startup.
 */
class FileStatistics {

    /** Of the rows, when nothing is known of the values */
    private static final double RANGE_FRACTION = 1.0 / 3;
    private static final double LIKE_FRACTION = 0.005;

    /**
     * What one query may read in vain, measured with row groups of 2 to 16 MB: of up to 8 it fetches as much as by finding the
     * rows first or less, in one round of requests instead of three. With more to read in vain finding the rows is worth it.
     */
    private static final int FEW_ROW_GROUPS = 8;
    private static final long FEW_BYTES = 16_000_000;

    /** @param bits compressed size of a value, @param nulls fraction of nulls */
    record Column(double bits, double nulls) {
    }

    /** The ids of a row group, no nulls among them */
    record Ids(long min, long max, long rows) {
    }

    /** What the covering bbox tells of the geometries of a row group, infinite where it does not, and its rows in the file */
    record Extent(double xmin, double ymin, double xmax, double ymax, long firstRow, long rows) {

        private boolean intersects(Envelope e) {
            return xmin <= e.getMaxX() && xmax >= e.getMinX() && ymin <= e.getMaxY() && ymax >= e.getMinY();
        }

        /** The part of the extent that is in the envelope, as if the geometries were evenly in it */
        private double overlap(Envelope e) {
            return overlap(xmin, xmax, e.getMinX(), e.getMaxX()) * overlap(ymin, ymax, e.getMinY(), e.getMaxY());
        }

        private static double overlap(double min, double max, double from, double to) {
            double length = max - min;
            return length > 0 && length < Double.POSITIVE_INFINITY ? (Math.min(max, to) - Math.max(min, from)) / length : 1;
        }
    }

    private final double rowsPerRowGroup;
    // DuckDB identifiers are case-insensitive
    private final Map<String, Column> columns = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
    private final Ids[] ids;
    private final List<Extent> extents;

    /**
     * @param ids of the row groups where they are known, empty when a page needs not be bounded
     * @param extents of every row group in the order of the file, empty when they are not known
     */
    FileStatistics(double rowsPerRowGroup, Map<String, Column> columns, List<Ids> ids, List<Extent> extents) {
        this.rowsPerRowGroup = rowsPerRowGroup;
        this.columns.putAll(columns);
        this.ids = ids.toArray(new Ids[0]);
        this.extents = extents;
    }

    /**
     * @param rows path, (not null), rows in a row group, bits of a value, fraction of nulls and
     *        "min max rows,…" of the row groups of the id, else null, and "min max rows,…" of every row group of a
     *        field of the covering bbox, min and max "?" where not known, else null
     */
    static FileStatistics parse(List<String[]> rows) {
        Map<String, Column> columns = new HashMap<>();
        List<Ids> ids = new ArrayList<>();
        Map<String, String> bbox = new HashMap<>();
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
            if (row[6] != null) {
                bbox.put(row[0].substring(row[0].lastIndexOf(' ') + 1).toLowerCase(Locale.ROOT), row[6]);
            }
        }
        return new FileStatistics(rowsPerRowGroup, columns, ids, parseExtents(bbox));
    }

    private static List<Extent> parseExtents(Map<String, String> bbox) {
        if (!bbox.keySet().containsAll(Set.of("xmin", "ymin", "xmax", "ymax"))) {
            return List.of();
        }
        String[] xmin = bbox.get("xmin").split(",");
        String[] ymin = bbox.get("ymin").split(",");
        String[] xmax = bbox.get("xmax").split(",");
        String[] ymax = bbox.get("ymax").split(",");
        List<Extent> extents = new ArrayList<>();
        long firstRow = 0;
        for (int i = 0; i < xmin.length; i++) {
            long rows = Long.parseLong(xmin[i].split(" ")[2]);
            extents.add(new Extent(parse(xmin[i], 0, Double.NEGATIVE_INFINITY), parse(ymin[i], 0, Double.NEGATIVE_INFINITY),
                    parse(xmax[i], 1, Double.POSITIVE_INFINITY), parse(ymax[i], 1, Double.POSITIVE_INFINITY), firstRow, rows));
            firstRow += rows;
        }
        return extents;
    }

    private static double parse(String rowGroup, int i, double unknown) {
        String value = rowGroup.split(" ")[i];
        return "?".equals(value) ? unknown : Double.parseDouble(value);
    }

    /**
     * The row groups that DuckDB reads of a file for the filters: it leaves out those the covering bbox tells to be elsewhere
     * and, in the order of the file, those before the page.
     *
     * @return null when not known
     */
    List<Extent> getRowGroups(HakunaProperty rowNumber, List<Filter> filters) {
        if (extents.isEmpty()) {
            return null;
        }
        List<Extent> read = new ArrayList<>();
        for (Extent it : extents) {
            if (mayHaveRows(it, rowNumber, filters)) {
                read.add(it);
            }
        }
        return read;
    }

    private static boolean mayHaveRows(Extent extent, HakunaProperty rowNumber, List<?> filters) {
        for (Object o : filters) {
            Filter filter = (Filter) o;
            if (filter.getOp() == FilterOp.AND) {
                if (!mayHaveRows(extent, rowNumber, (List<?>) filter.getValue())) {
                    return false;
                }
            } else if (filter.getValue() instanceof Geometry geometry) {
                if (filter.getOp() != FilterOp.DISJOINT && !geometry.isEmpty() && !extent.intersects(geometry.getEnvelopeInternal())) {
                    return false;
                }
            } else if (filter.getProp() == rowNumber && filter.getOp() == FilterOp.GREATER_THAN_OR_EQUAL_TO
                    && extent.firstRow() + extent.rows() <= (Long) filter.getValue()) {
                return false;
            }
        }
        return true;
    }

    /**
     * Whether one query reads about as little as finding the rows of a page first would, in the order of the file:
     * the spatial filters hit few row groups, and the page is likely to need most of what is read of them.
     *
     * @param rows of the page and those skipped before it
     */
    boolean readsFewRowGroups(HakunaProperty rowNumber, List<Filter> filters, List<HakunaProperty> properties, long rows) {
        List<Envelope> envelopes = new ArrayList<>();
        addEnvelopes(filters, envelopes);
        List<Extent> read = getRowGroups(rowNumber, filters);
        if (read == null || envelopes.isEmpty()) {
            return false;
        }
        double fraction = fractionOfAll(filters.stream().filter(it -> it.getProp() != rowNumber).toList());
        double matches = 0;
        long rowsRead = 0;
        long rowsInVain = 0;
        for (Extent it : read) {
            rowsRead += it.rows();
            if (matches > rows) {
                rowsInVain += it.rows();
            }
            double part = fraction;
            for (Envelope e : envelopes) {
                part *= it.overlap(e);
            }
            matches += part * it.rows();
        }
        return rowsRead <= 2 * rows
                || read.size() <= FEW_ROW_GROUPS && rowsInVain * bytesOfOthers(properties) <= FEW_BYTES;
    }

    private static void addEnvelopes(List<?> filters, List<Envelope> envelopes) {
        for (Object o : filters) {
            Filter filter = (Filter) o;
            if (filter.getOp() == FilterOp.AND) {
                addEnvelopes((List<?>) filter.getValue(), envelopes);
            } else if (filter.getValue() instanceof Geometry geometry && filter.getOp() != FilterOp.DISJOINT && !geometry.isEmpty()) {
                envelopes.add(geometry.getEnvelopeInternal());
            }
        }
    }

    /** Of a row, without the geometry: that is read of every row group for the filter */
    private double bytesOfOthers(List<HakunaProperty> properties) {
        double bits = 0;
        for (HakunaProperty property : properties) {
            Column column = property.getType() == HakunaPropertyType.GEOMETRY || property.getColumn() == null
                    ? null : columns.get(property.getColumn());
            bits += column == null ? 0 : column.bits();
        }
        return bits / 8;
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
