package fi.nls.hakunapi.core;

import fi.nls.hakunapi.core.geom.HakunaGeometryType;

/**
 * A geometry is written between {@link #init} and {@link #end}. A GEOMETRYCOLLECTION has the same calls
 * for each of its members between its own, and nothing else. An empty point has no coordinate, and is left
 * out of a MULTIPOINT and a GEOMETRYCOLLECTION. A writer that cannot write a type throws
 * from init.
 */
public interface GeometryWriter {

    public void init(HakunaGeometryType type, int srid, int dimension) throws Exception;
    public void end() throws Exception;

    public void writeCoordinate(double x, double y) throws Exception;
    public void writeCoordinate(double x, double y, double z) throws Exception;
    public void writeCoordinate(double x, double y, double z, double m) throws Exception;

    public void startRing() throws Exception;
    public void endRing() throws Exception;

}
