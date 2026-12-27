package fi.nls.hakunapi.core.request;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.OrderBy;
import fi.nls.hakunapi.core.PaginationStrategy;
import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;

public class GetFeatureCollection {

    private FeatureType ft;
    private List<HakunaProperty> properties;
    private List<Filter> filters;
    private String layername;
    private List<OrderBy> orderBy;
    private PaginationStrategy paginationStrategy;

    public GetFeatureCollection(FeatureType ft) {
        this.ft = ft;
        selectAllProperties();
        this.filters = new ArrayList<>(ft.getStaticFilters());
    }

    public String getName() {
        if (layername != null && !layername.isEmpty()) {
            return layername;
        }
        return ft.getName();
    }

    public void setLayername(String layername) {
        this.layername = layername;
    }

    public FeatureType getFt() {
        return ft;
    }

    public List<HakunaProperty> getProperties() {
        return properties;
    }

    /** Those that the response has of a feature besides its id and geometry */
    public List<HakunaProperty> getWrittenProperties() {
        List<HakunaProperty> written = new ArrayList<>(properties.size());
        for (HakunaProperty p : properties) {
            if (p != ft.getId() && p != ft.getGeom() && p.getPropertyWriter() != HakunaPropertyWriters.HIDDEN) {
                written.add(p);
            }
        }
        return written;
    }

    public void setProperties(List<HakunaProperty> properties) {
        this.properties = properties;
    }

    public List<Filter> getFilters() {
        return filters;
    }

    public void addFilter(Filter f) {
        if (f != null) {
            filters.add(f);    
        }
    }

    public List<OrderBy> getOrderBy() {
        return orderBy;
    }

    public void setOrderBy(List<OrderBy> orderBy) {
        this.orderBy = orderBy;
    }

    public PaginationStrategy getPaginationStrategy() {
        return paginationStrategy != null ? paginationStrategy : ft.getPaginationStrategy();
    }

    public void setPaginationStrategy(PaginationStrategy paginationStrategy) {
        this.paginationStrategy = paginationStrategy;
    }

    /** Those of the order come first, so set it before */
    public void selectAllProperties() {
        properties = getPropertiesBase(ft);
        if (isOrderedById()) {
            // The id is there twice, and the cursor can be read from either
            properties.remove(0);
        }
        properties.addAll(ft.getProperties());
    }

    private boolean isOrderedById() {
        return orderBy != null && orderBy.size() == 1
                && orderBy.get(0).getProperty().getName().equals(ft.getId().getName());
    }

    /** The properties of the order first, a cursor is read from them */
    public List<HakunaProperty> getPropertiesBase(FeatureType ft) {
        List<HakunaProperty> properties = new ArrayList<>();
        if (orderBy != null) {
            properties.addAll(orderBy.stream().map(o -> o.getProperty()).collect(Collectors.toList()));
        }
        properties.add(ft.getId());
        if (ft.getGeom() != null) {
            properties.add(ft.getGeom());
        }
        return properties;
    }

}
