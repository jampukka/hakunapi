package fi.nls.hakunapi.simple.duckdb;

import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.util.ArrayList;
import java.util.List;

import org.locationtech.jts.geom.Geometry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.FeatureStream;
import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.QueryContext;
import fi.nls.hakunapi.core.ValueMapper;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.filter.FilterOp;
import fi.nls.hakunapi.core.param.LimitParam;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.util.EmptyFeatureStream;
import fi.nls.hakunapi.core.util.U;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBConnection;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBPreparedStatement;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBResult;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBVectors;

/**
 * Streaming DuckDB GeoParquet feature producer. Rows are read one at a time, see
 * {@link DuckDBFeatureStream}.
 */
public class SimpleDuckDB implements FeatureProducer {

    private static final Logger LOG = LoggerFactory.getLogger(SimpleDuckDB.class);

    /**
     * The offset from which a page is searched for before it is read, see DuckDBUtil.fromPage. DuckDB
     * finds an earlier page with a heap of the best rows, which is as fast.
     */
    static final int DEEP_OFFSET = 5000;

    /** With this many matches in an average row group, only one in ten has none */
    static final double DENSE_MATCHES = 2;

    private final DuckDBDatabase db;

    private final QueryTimeout timeout;

    public SimpleDuckDB(DuckDBDatabase db, QueryTimeout timeout) {
        this.db = db;
        this.timeout = timeout;
    }

    @Override
    public FeatureStream getFeatures(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        SQLFeatureType ft = (SQLFeatureType) col.getFt();
        List<Filter> filters = col.getFilters();
        int limit = request.getLimit();
        int offset = request.getOffset();

        if (filters.stream().anyMatch(it -> it == Filter.DENY)) {
            return new EmptyFeatureStream();
        }

        boolean inFileOrder = isInFileOrder(ft, col);
        boolean contiguous = inFileOrder && limit != LimitParam.UNLIMITED
                && filters.stream().allMatch(it -> it.getProp() == ft.getRowNumber());
        if (contiguous) {
            // Nothing is left out between the rows of the page, so their numbers are known. DuckDB would not know
            // from the limit where the page ends, and fetches several row groups after it
            filters = getRowsOfPage(ft.getRowNumber(), filters, offset, limit);
            offset = 0;
        } else if (ft.getStatistics() != null && limit != LimitParam.UNLIMITED) {
            Filter bound = ft.getStatistics().getPageBound(ft.getId(), filters, col.getOrderBy(),
                    (long) offset + limit + 1);
            if (bound != null) {
                filters = new ArrayList<>(filters);
                filters.add(bound);
            }
        }

        QueryContext ctx = new QueryContext();
        ctx.setSRID(request.getSRID());
        ctx.setSourceShouldProjectToSrid(ft.isSourceWillProject());

        StringBuilder q = new StringBuilder();
        List<HakunaProperty> properties = col.getProperties();
        if (inFileOrder) {
            // For the cursor, see PaginationStrategyFile
            properties = new ArrayList<>(properties);
            properties.add(ft.getRowNumber());
        }
        List<ValueMapper> mappers = DuckDBUtil.select(q, properties, ctx);
        // Limit by n + 1 so that we know if there's next
        if (ft.isRowNumbered() && !contiguous && findsRowsFirst(ft, col, limit, offset)) {
            DuckDBUtil.fromPage(q, ft.getParquetPaths(), ft.getPrimaryTable(), filters, col.getOrderBy(),
                    limit == LimitParam.UNLIMITED ? limit : limit + 1, offset);
        } else {
            if (inFileOrder) {
                DuckDBUtil.fromNumbered(q, ft.getParquetPaths(), ft.getPrimaryTable());
            } else {
                DuckDBUtil.from(q, ft.getParquetPaths(), ft.getPrimaryTable());
            }
            DuckDBUtil.where(q, filters);
            if (limit != LimitParam.UNLIMITED) {
                DuckDBUtil.orderBy(q, col.getOrderBy());
                DuckDBUtil.limit(q, limit + 1);
                DuckDBUtil.offset(q, offset);
            }
        }
        String query = q.toString();

        DuckDBConnection c = null;
        DuckDBPreparedStatement ps = null;
        DuckDBResult rs = null;
        QueryTimeout.Deadline deadline = null;
        try {
            c = db.connect();
            deadline = timeout.start(c);
            ps = c.prepare(query);
            DuckDBUtil.bind(ps, filters);
            LOG.debug("{}", ps);
            rs = ps.executeStreaming();
            return new DuckDBFeatureStream(c, ps, rs, mappers, deadline);
        } catch (Exception e) {
            U.closeSilent(deadline);
            U.closeSilent(rs);
            U.closeSilent(ps);
            U.closeSilent(c);
            if (deadline != null && deadline.isExpired()) {
                throw deadline.exceeded(e);
            }
            throw QueryErrors.typed(e);
        }
    }

    private static boolean isInFileOrder(SQLFeatureType ft, GetFeatureCollection col) {
        List<OrderBy> orderBy = col.getOrderBy();
        return ft.getRowNumber() != null && orderBy != null && orderBy.size() == 1
                && orderBy.get(0).getProperty() == ft.getRowNumber();
    }

    /** The page and the row after it, which tells that there is a next one */
    private static List<Filter> getRowsOfPage(HakunaProperty rowNumber, List<Filter> cursor, int offset, int limit) {
        long first = 0;
        for (Filter filter : cursor) {
            first = Math.max(first, (Long) filter.getValue());
        }
        first += offset;
        return List.of(new Filter(FilterOp.GREATER_THAN_OR_EQUAL_TO, rowNumber, first),
                new Filter(FilterOp.LESS_THAN_OR_EQUAL_TO, rowNumber, first + limit));
    }

    /**
     * Whether to find the rows by the columns of the filters and the order alone, and read the others for
     * the row groups that have them, see DuckDBUtil.fromPage. DuckDB does so by itself only after it has seen
     * that few rows pass, and fetches the row groups before that whole. Worth it for a remote file, where a
     * column not fetched is what counts, unless every row group is likely to have a row of the answer: then
     * nothing is left out and the columns are only waited for in two turns.
     */
    private static boolean findsRowsFirst(SQLFeatureType ft, GetFeatureCollection col, int limit, int offset) {
        List<OrderBy> orderBy = col.getOrderBy();
        FileStatistics statistics = ft.getStatistics();
        if (statistics != null && col.getFilters().stream()
                .anyMatch(it -> it.getOp() == FilterOp.EQUAL_TO && FileStatistics.isSameColumn(it.getProp(), ft.getId()))) {
            // One that is looked up. It has no order, and no limit of its own either
            return true;
        }
        if (limit == LimitParam.UNLIMITED || orderBy == null || orderBy.isEmpty()) {
            // The rows come in the order of the file
            return false;
        }
        if (statistics != null && isInFileOrder(ft, col)) {
            // The page is in few row groups, but of many DuckDB does not know in which before it has found the rows
            return offset >= DEEP_OFFSET || !statistics.readsFewRowGroups(ft.getRowNumber(), col.getFilters(),
                    col.getProperties(), (long) offset + limit);
        }
        return offset >= DEEP_OFFSET
                || statistics != null && col.getFilters().stream().anyMatch(it -> comparesValues(it, orderBy))
                        && statistics.matchesPerRowGroup(col.getFilters()) < DENSE_MATCHES;
    }

    /** The covering bbox tells a spatial filter its row groups, and a comparison of the order is that of a next page */
    private static boolean comparesValues(Filter filter, List<OrderBy> orderBy) {
        switch (filter.getOp()) {
        case AND:
        case OR:
        case NOT:
            return filter.getValue() instanceof List<?> parts
                    ? parts.stream().anyMatch(it -> comparesValues((Filter) it, orderBy))
                    : comparesValues((Filter) filter.getValue(), orderBy);
        case LESS_THAN:
        case LESS_THAN_OR_EQUAL_TO:
        case GREATER_THAN:
        case GREATER_THAN_OR_EQUAL_TO:
            return orderBy.stream().noneMatch(it -> FileStatistics.isSameColumn(it.getProperty(), filter.getProp()));
        default:
            return !(filter.getValue() instanceof Geometry);
        }
    }

    @Override
    public int getNumberMatched(GetFeatureRequest request, GetFeatureCollection col) throws Exception {
        SQLFeatureType ft = (SQLFeatureType) col.getFt();
        List<Filter> filters = col.getFilters();

        StringBuilder q = new StringBuilder("SELECT COUNT(*)");
        if (isInFileOrder(ft, col)) {
            // The filter of a next page is one of the row number
            DuckDBUtil.fromNumbered(q, ft.getParquetPaths(), ft.getPrimaryTable());
        } else {
            DuckDBUtil.from(q, ft.getParquetPaths(), ft.getPrimaryTable());
        }
        DuckDBUtil.where(q, filters);
        String query = q.toString();

        try (DuckDBConnection c = db.connect();
                QueryTimeout.Deadline deadline = timeout.start(c)) {
            try (DuckDBPreparedStatement ps = c.prepare(query)) {
                DuckDBUtil.bind(ps, filters);
                LOG.debug("{}", ps);
                try (DuckDBResult rs = ps.execute()) {
                    MemorySegment chunk = rs.fetchChunk();
                    if (chunk == null) {
                        return -1;
                    }
                    // COUNT(*) is a BIGINT
                    return (int) DuckDBVectors.ALL.get(ValueLayout.JAVA_LONG, rs.getData(chunk, 0));
                }
            } catch (Exception e) {
                if (deadline.isExpired()) {
                    throw deadline.exceeded(e);
                }
                throw QueryErrors.typed(e);
            }
        }
    }

}
