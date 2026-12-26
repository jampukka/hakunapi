package fi.nls.hakunapi.tiles.servlet.jakarta;

import java.util.List;

import fi.nls.hakunapi.core.FeatureServiceConfig;
import fi.nls.hakunapi.core.param.APIParam;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.parameters.Parameter.StyleEnum;
import io.swagger.v3.oas.models.parameters.PathParameter;
import io.swagger.v3.oas.models.parameters.QueryParameter;

/** Parameters of a dataset tile in the OpenAPI document */
enum DatasetTileParam implements APIParam {

    tileMatrixSetId,
    tileMatrix,
    tileRow,
    tileCol,
    collections;

    static final List<DatasetTileParam> ALL = List.of(values());

    @Override
    public String getParamName() {
        return name();
    }

    @Override
    public Parameter toParameter(FeatureServiceConfig service) {
        return switch (this) {
        case tileRow, tileCol -> new PathParameter().name(name()).schema(new IntegerSchema().format("int64"));
        case collections -> new QueryParameter().name(name()).schema(new StringSchema()).style(StyleEnum.FORM).explode(false);
        default -> new PathParameter().name(name()).schema(new StringSchema());
        };
    }

    @Override
    public boolean isCommon() {
        return false;
    }

}
