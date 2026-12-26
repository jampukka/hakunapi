package fi.nls.hakunapi.simple.duckdb;

import java.util.List;

import fi.nls.hakunapi.core.NextCursor;
import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.PaginationStrategy;
import fi.nls.hakunapi.core.PaginationStrategyCursor;
import fi.nls.hakunapi.core.PaginationStrategyOffset;
import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.util.StringPair;

/**
 * Pages in the order of the file. The cursor is the row number of the next page's first row, as that of
 * {@link PaginationStrategyCursor} is its id. The two are told apart by the offset, which an id never has negative:
 * a link made with an id goes on in the order of the id to its end.
 */
class PaginationStrategyFile implements PaginationStrategy {

    private static final int ROW_NUMBER_CURSOR = -1;

    private final HakunaProperty rowNumber;
    private final List<OrderBy> fileOrder;
    private final List<OrderBy> idOrder;
    private final boolean offsetSupported;

    PaginationStrategyFile(HakunaProperty rowNumber, List<OrderBy> fileOrder, List<OrderBy> idOrder, boolean offsetSupported) {
        this.rowNumber = rowNumber;
        this.fileOrder = fileOrder;
        this.idOrder = idOrder;
        this.offsetSupported = offsetSupported;
    }

    @Override
    public void apply(GetFeatureRequest request, NextCursor cursor) {
        GetFeatureCollection c = request.getCollections().get(0);
        if (cursor.getOffset() != ROW_NUMBER_CURSOR) {
            c.setOrderBy(idOrder);
            c.selectAllProperties();
            PaginationStrategyCursor.INSTANCE.apply(request, cursor);
            return;
        }
        c.setOrderBy(fileOrder);
        c.addFilter(Filter.greaterThanOrEqualTo(rowNumber, cursor.getNext()));
        request.setFirstPage(false);
        request.setOffset(0);
        PaginationStrategyCursor.continueByCursor(request);
    }

    @Override
    public void apply(GetFeatureRequest request, int offset) {
        PaginationStrategyOffset.INSTANCE.apply(request, offset);
    }

    @Override
    public NextCursor getNextCursor(GetFeatureRequest request, GetFeatureCollection col, ValueProvider next) {
        if (col.getOrderBy() != fileOrder) {
            return PaginationStrategyCursor.INSTANCE.getNextCursor(request, col, next);
        }
        // SimpleDuckDB selects it after the properties of the request
        return new NextCursor(Long.toString(next.getPrimitiveLong(col.getProperties().size())), ROW_NUMBER_CURSOR);
    }

    @Override
    public StringPair getNextQueryParam(NextCursor next) {
        return PaginationStrategyCursor.INSTANCE.getNextQueryParam(next);
    }

    @Override
    public boolean isOffsetParamSupported() {
        return offsetSupported;
    }

}
