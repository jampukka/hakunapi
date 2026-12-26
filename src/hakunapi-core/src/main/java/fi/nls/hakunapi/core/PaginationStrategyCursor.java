package fi.nls.hakunapi.core;

import java.util.ArrayList;
import java.util.List;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import fi.nls.hakunapi.core.filter.Filter;
import fi.nls.hakunapi.core.param.NextParam;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import fi.nls.hakunapi.core.util.StringPair;

public class PaginationStrategyCursor implements PaginationStrategy {

    private static final ObjectMapper om = JsonMapper.builder().build();

    public static final PaginationStrategyCursor INSTANCE = new PaginationStrategyCursor();
    public static final String NAME = "cursor";

    private PaginationStrategyCursor() {
        // Use INSTANCE
    }

    @Override
    public void apply(GetFeatureRequest request, NextCursor cursor) {
        if (cursor.getOffset() < 0) {
            // A cursor of these has no offset. One of another strategy may tell itself apart by this
            throw new IllegalArgumentException("Invalid next cursor");
        }
        GetFeatureCollection c = request.getCollections().get(0);
        List<OrderBy> orderBy = c.getOrderBy();
        int n = orderBy.size();
        if (n == 1) {
            HakunaProperty prop = orderBy.get(0).getProperty();
            boolean ascending = orderBy.get(0).isAscending();
            String next = cursor.getNext();
            Filter f = ascending ? Filter.greaterThanOrEqualTo(prop, next) : Filter.lessThanThanOrEqualTo(prop, next);
            c.addFilter(f);
        } else {
            String json = cursor.getNext();
            List<String> values = fromJsonArray(json);
            List<Filter> subFilters = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                HakunaProperty prop = orderBy.get(i).getProperty();
                boolean ascending = orderBy.get(i).isAscending();
                String next = values.get(i);
                subFilters.add(ascending
                        ? Filter.greaterThanOrEqualTo(prop, next)
                        : Filter.lessThanThanOrEqualTo(prop, next));
            }
            c.addFilter(Filter.and(subFilters));
        }

        request.setFirstPage(false);
        request.setOffset(cursor.getOffset());
        c.setPaginationStrategy(this);
        continueByCursor(request);
    }

    /** The next link of a page that was asked by a cursor is a cursor, also for a collection paged by the offset */
    public static void continueByCursor(GetFeatureRequest request) {
        for (GetFeatureCollection c : request.getCollections()) {
            if (c.getPaginationStrategy() == PaginationStrategyOffset.INSTANCE) {
                c.setPaginationStrategy(INSTANCE);
            }
        }
    }

    @Override
    public NextCursor getNextCursor(GetFeatureRequest request, GetFeatureCollection c, ValueProvider next) {
        List<OrderBy> orderBy = c.getOrderBy();
        int n = orderBy.size();
        if (n == 1) {
            return new NextCursor(next.getObject(0).toString(), 0);
        } else {
            List<String> values = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                values.add(next.getObject(i).toString());
            }
            String json = toJsonArray(values);
            return new NextCursor(json, 0);
        }
    }

    private static String toJsonArray(List<String> list) {
        try {
            return om.writeValueAsString(list);
        } catch (JacksonException e) {
            throw new RuntimeException(e);
        }
    }

    private static List<String> fromJsonArray(String json) {
        return om.readValue(json, om.getTypeFactory().constructCollectionType(List.class, String.class));
    }

    @Override
    public boolean isOffsetParamSupported() {
        return false;
    }

    @Override
    public StringPair getNextQueryParam(NextCursor next) {
        return new StringPair(NextParam.PARAM_NAME, next.toWireFormat());
    }

}
