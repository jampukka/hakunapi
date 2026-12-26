package fi.nls.hakunapi.geojson.hakuna;

import java.io.IOException;

import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;

public class HakunaGeoJSONGeometryWriter implements GeometryWriter {

    // Of collections inside each other: the JSON writer keeps track of 32 levels
    private static final int MAX_COLLECTIONS = 8;

    protected final HakunaJsonWriter json;
    protected final byte[] fieldName;
    protected final boolean lonLat;
    protected FloatingPointFormatter formatter;

    // GeometryCollections that are open, and whether a geometry with coordinates is
    private int collections;
    private boolean coordinates;

    public HakunaGeoJSONGeometryWriter(HakunaJsonWriter json, FloatingPointFormatter f, byte[] fieldName, boolean lonLat) {
        this.json = json;
        this.fieldName = fieldName;
        this.lonLat = lonLat;
        this.formatter = f;
    }

    @Override
    public void init(HakunaGeometryType type, int srid, int dimension) throws IOException {
        if (fieldName != null && collections == 0) {
            json.writeFieldName(fieldName);
        }
        json.writeStartObject();
        json.writeFieldName(HakunaGeoJSON.TYPE);
        json.writeStringUnsafe(getTypeUTF8(type));
        if (type == HakunaGeometryType.GEOMETRYCOLLECTION) {
            if (++collections > MAX_COLLECTIONS) {
                throw new IllegalArgumentException("Too many GeometryCollections inside each other!");
            }
            json.writeFieldName(HakunaGeoJSON.GEOMETRIES);
            json.writeStartArray();
        } else {
            coordinates = true;
            json.writeFieldName(HakunaGeoJSON.COORDINATES);
        }
    }

    public void end() throws IOException {
        if (coordinates) {
            coordinates = false;
        } else {
            json.writeEndArray();
            collections--;
        }
        json.writeEndObject();
    }

    private byte[] getTypeUTF8(HakunaGeometryType type) {
        switch (type) {
        case POINT: return HakunaGeoJSON.POINT;
        case LINESTRING: return HakunaGeoJSON.LINESTRING;
        case POLYGON: return HakunaGeoJSON.POLYGON;
        case MULTIPOINT: return HakunaGeoJSON.MULTI_POINT;
        case MULTILINESTRING: return HakunaGeoJSON.MULTI_LINESTRING;
        case MULTIPOLYGON: return HakunaGeoJSON.MULTI_POLYGON;
        case GEOMETRYCOLLECTION: return HakunaGeoJSON.GEOMETRY_COLLECTION;
        default: throw new IllegalArgumentException();
        }
    }

    public void writeCoordinate(double x, double y) throws IOException {
        if (lonLat) {
            json.writeCoordinate(x, y, formatter);
        } else {
            json.writeCoordinate(y, x, formatter);
        }
    }

    public void writeCoordinate(double x, double y, double z) throws IOException {
        if (lonLat) {
            json.writeCoordinate(x, y, z, formatter);
        } else {
            json.writeCoordinate(y, x, z, formatter);
        }
    }

    public void writeCoordinate(double x, double y, double z, double m) throws IOException {
        if (lonLat) {
            json.writeCoordinate(x, y, z, m, formatter);
        } else {
            json.writeCoordinate(y, x, z, m, formatter);
        }
    }

    public void startRing() throws IOException {
        json.writeStartArray();
    }

    public void endRing() throws IOException {
        json.writeEndArray();
    }

}
