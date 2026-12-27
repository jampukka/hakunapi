package fi.nls.hakunapi.simple.webapp.jakarta.dispatcher;

import java.util.Map;

import fi.nls.hakunapi.core.OutputFormat;
import fi.nls.hakunapi.core.OutputFormatFactorySpi;
import fi.nls.hakunapi.gml.OutputFormatGML;

/** GML has no factory of its own, an application adds it itself */
public class GMLOutputFormatFactory implements OutputFormatFactorySpi {

    @Override
    public boolean canCreate(Map<String, String> params) {
        return "gml".equals(params.get("type"));
    }

    @Override
    public OutputFormat create(Map<String, String> params) {
        return OutputFormatGML.INSTANCE;
    }

}
