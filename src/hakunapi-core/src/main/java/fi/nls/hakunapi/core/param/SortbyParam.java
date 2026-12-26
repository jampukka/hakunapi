package fi.nls.hakunapi.core.param;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.request.GetFeatureCollection;
import fi.nls.hakunapi.core.request.GetFeatureRequest;
import io.swagger.v3.oas.models.parameters.Parameter;

public class SortbyParam implements GetFeatureParam {

    public static final String PARAM_NAME = "sortby";

    @Override
    public String getParamName() {
        return PARAM_NAME;
    }

    @Override
    public Parameter toParameter(FeatureServiceConfig service) {
        // Currently hidden parameter -- waiting for Sorting extension
        return null;
    }

    @Override
    public void modify(FeatureServiceConfig service, GetFeatureRequest request, String value)
            throws IllegalArgumentException {
        for (GetFeatureCollection c : request.getCollections()) {
            FeatureType ft = c.getFt();
            c.setOrderBy(ft.getOrderBy(value));
            c.selectAllProperties();
            if (c.getOrderBy() != ft.getDefaultOrderBy()) {
                // The response differs from that without the parameter: for the links and the key of a cached one
                request.addQueryParam(getParamName(), value);
            }
        }
    }

}
