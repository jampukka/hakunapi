package fi.nls.hakunapi.core;

import java.util.List;

import fi.nls.hakunapi.core.property.HakunaProperty;

public interface FeatureCollectionWriter extends FeatureWriter {

    public void startFeatureCollection(FeatureType ft, String layername) throws Exception;
    /**
     * @param properties what is written of each feature after its id and geometry, in this order: a request may have chosen
     *                   only some of the properties of the feature type
     */
    public default void startFeatureCollection(FeatureType ft, String layername, List<HakunaProperty> properties) throws Exception {
        startFeatureCollection(ft, layername);
    }
    public void endFeatureCollection() throws Exception;

    public void startFeature(String fid) throws Exception;
    public void startFeature(long fid) throws Exception;
    public default void startFeature(int fid) throws Exception { startFeature((long) fid); }
    public void endFeature() throws Exception;

}
