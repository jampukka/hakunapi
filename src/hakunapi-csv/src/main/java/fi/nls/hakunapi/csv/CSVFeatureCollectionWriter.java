package fi.nls.hakunapi.csv;

import java.util.List;

import fi.nls.hakunapi.core.FeatureCollectionWriter;
import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.property.HakunaProperty;

public class CSVFeatureCollectionWriter extends CSVFeatureWriterBase implements FeatureCollectionWriter {

    @Override
    public void startFeatureCollection(FeatureType ft, String layername) throws Exception {
        startFeatureCollection(ft, layername, ft.getProperties());
    }

    @Override
    public void startFeatureCollection(FeatureType ft, String layername, List<HakunaProperty> properties) throws Exception {
        writeHeader(ft, properties);
    }

    @Override
    public void endFeatureCollection() throws Exception {
        // NOP
    }

    @Override
    public void startFeature(String fid) throws Exception {
        csv.writeString(fid);
    }

    @Override
    public void startFeature(long fid) throws Exception {
        csv.writeNumber(fid);
    }

    @Override
    public void startFeature(int fid) throws Exception {
        csv.writeNumber(fid);
    }

    @Override
    public void endFeature() throws Exception {
        // NOP
    }

}
