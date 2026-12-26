package fi.nls.hakunapi.simple.duckdb;

import java.util.List;

import fi.nls.hakunapi.core.CaseInsensitiveStrategy;
import fi.nls.hakunapi.core.FeatureProducer;
import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.PaginationStrategyCursor;
import fi.nls.hakunapi.core.PaginationStrategyHybrid;
import fi.nls.hakunapi.core.SimpleFeatureType;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyHidden;
import fi.nls.hakunapi.core.property.simple.HakunaPropertyLong;
import fi.nls.hakunapi.simple.duckdb.capi.DuckDBDatabase;

public class SQLFeatureType extends SimpleFeatureType {

    /**
     * Relation the queries run against. For DuckDB GeoParquet this is the table
     * alias the source assigns to {@code read_parquet(...)}.
     */
    private String primaryTable;

    /** Paths or globs of the backing GeoParquet file(s). */
    private String[] parquetPaths;

    /**
     * Name of the GeoParquet 1.1 covering bbox struct column, if present.
     * When set the BBOX filter emits a struct predicate for row-group pruning.
     */
    private String bboxColumn;

    /** Whether the rows can be told apart by {@code file_row_number}: one file, without a column of that name */
    private boolean rowNumbered;

    /** Set when the pages are in the order of the file */
    private HakunaProperty rowNumber;
    private List<OrderBy> idOrder;

    /** Null for a local file, which is read as it comes */
    private FileStatistics statistics;

    /** Whether the geometry column is read as the WKB it is stored as, not as DuckDB's GEOMETRY */
    private boolean geometryWkb;

    private DuckDBDatabase db;
    private QueryTimeout queryTimeout;
    private CaseInsensitiveStrategy caseInsensitiveStrategy;
    private boolean sourceWillProject;

    public String getPrimaryTable() {
        return primaryTable;
    }

    public void setPrimaryTable(String primaryTable) {
        this.primaryTable = primaryTable;
    }

    public String[] getParquetPaths() {
        return parquetPaths;
    }

    public void setParquetPaths(String[] parquetPaths) {
        this.parquetPaths = parquetPaths;
    }

    public String getBboxColumn() {
        return bboxColumn;
    }

    public void setBboxColumn(String bboxColumn) {
        this.bboxColumn = bboxColumn;
    }

    public boolean isRowNumbered() {
        return rowNumbered;
    }

    public void setRowNumbered(boolean rowNumbered) {
        this.rowNumbered = rowNumbered;
    }

    /** Pages in the order of the file, except for a request with a sortby */
    void setPagedByFile(String strategy) {
        rowNumber = new HakunaPropertyHidden(
                new HakunaPropertyLong(DuckDBUtil.ROW_NUMBER, primaryTable, DuckDBUtil.ROW_NUMBER, false, true));
        idOrder = List.of(new OrderBy(new HakunaPropertyHidden(getId()), true));
        List<OrderBy> fileOrder = List.of(new OrderBy(rowNumber, true));
        setDefaultOrderBy(fileOrder);
        boolean hybrid = PaginationStrategyHybrid.NAME.equalsIgnoreCase(strategy);
        if (hybrid || PaginationStrategyCursor.NAME.equalsIgnoreCase(strategy)) {
            setPaginationStrategy(new PaginationStrategyFile(rowNumber, fileOrder, idOrder, hybrid));
        }
        // Otherwise the config parser sets it: an offset is the same in any order
    }

    /** null when the pages are in the order of the id */
    HakunaProperty getRowNumber() {
        return rowNumber;
    }

    @Override
    public List<OrderBy> getOrderBy(String sortby) {
        return rowNumber == null || sortby == null || sortby.isEmpty() ? getDefaultOrderBy() : idOrder;
    }

    FileStatistics getStatistics() {
        return statistics;
    }

    void setStatistics(FileStatistics statistics) {
        this.statistics = statistics;
    }

    public boolean isGeometryWkb() {
        return geometryWkb;
    }

    public void setGeometryWkb(boolean geometryWkb) {
        this.geometryWkb = geometryWkb;
    }

    public DuckDBDatabase getDatabase() {
        return db;
    }

    public void setDatabase(DuckDBDatabase db) {
        this.db = db;
    }

    public void setQueryTimeout(QueryTimeout queryTimeout) {
        this.queryTimeout = queryTimeout;
    }

    @Override
    public FeatureProducer getFeatureProducer() {
        return new SimpleDuckDB(db, queryTimeout);
    }

    public CaseInsensitiveStrategy getCaseInsensitiveStrategy() {
        return caseInsensitiveStrategy;
    }

    public void setCaseInsensitiveStrategy(CaseInsensitiveStrategy caseInsensitiveStrategy) {
        this.caseInsensitiveStrategy = caseInsensitiveStrategy;
    }

    @Override
    public boolean isSourceWillProject() {
        return sourceWillProject;
    }

    public void setSourceShouldProject(boolean sourceWillProject) {
        this.sourceWillProject = sourceWillProject;
    }

}
