package fi.nls.hakunapi.csv;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.SingleFeatureWriter;

public class CSVSingleFeatureWriter extends CSVFeatureWriterBase implements SingleFeatureWriter {

    @Override
    public void endFeature() throws Exception {
        // NOP
    }

    @Override
    public void startFeature(FeatureType ft, String layername, String fid) throws Exception {
        writeHeader(ft, ft.getProperties());
        csv.writeString(fid);
    }

    @Override
    public void startFeature(FeatureType ft, String layername, long fid) throws Exception {
        writeHeader(ft, ft.getProperties());
        csv.writeNumber(fid);
    }

}
