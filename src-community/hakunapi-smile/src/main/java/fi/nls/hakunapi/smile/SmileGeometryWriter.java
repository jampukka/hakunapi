package fi.nls.hakunapi.smile;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.SerializableString;

import fi.nls.hakunapi.core.GeometryWriter;
import fi.nls.hakunapi.core.geom.HakunaGeometryType;

public class SmileGeometryWriter implements GeometryWriter {

    private final JsonGenerator json;
    private final SerializableString fieldName;
    private final double[] c;

    // GeometryCollections that are open, and whether a geometry with coordinates is
    private int collections;
    private boolean coordinates;

    public SmileGeometryWriter(JsonGenerator json, SerializableString fieldName) {
        this.json = json;
        this.fieldName = fieldName;
        this.c = new double[4];
    }

    @Override
    public void init(HakunaGeometryType type, int srid, int dimension) throws Exception {
        if (collections == 0) {
            json.writeName(fieldName);
        }
        json.writeStartObject();
        json.writeName(GeoJSONStrings.TYPE);
        json.writeString(getGeoJSONType(type));
        if (type == HakunaGeometryType.GEOMETRYCOLLECTION) {
            collections++;
            json.writeName(GeoJSONStrings.GEOMETRIES);
            json.writeStartArray();
        } else {
            coordinates = true;
            json.writeName(GeoJSONStrings.COORDINATES);
        }
    }

    private SerializableString getGeoJSONType(HakunaGeometryType type) {
        switch (type) {
        case POINT:
            return GeoJSONStrings.POINT;
        case LINESTRING:
            return GeoJSONStrings.LINESTRING;
        case POLYGON:
            return GeoJSONStrings.POLYGON;
        case MULTIPOINT:
            return GeoJSONStrings.MULTI_POINT;
        case MULTILINESTRING:
            return GeoJSONStrings.MULTI_LINESTRING;
        case MULTIPOLYGON:
            return GeoJSONStrings.MULTI_POLYGON;
        case GEOMETRYCOLLECTION:
            return GeoJSONStrings.GEOMETRY_COLLECTION;
        default:
            throw new IllegalArgumentException();
        }
    }

    @Override
    public void end() throws Exception {
        if (coordinates) {
            coordinates = false;
        } else {
            json.writeEndArray();
            collections--;
        }
        json.writeEndObject();
    }

    @Override
    public void writeCoordinate(double x, double y) throws Exception {
        c[0] = x;
        c[1] = y;
        json.writeArray(c, 0, 2);
        /*
        json.writeStartArray();
        json.writeNumber(x);
        json.writeNumber(y);
        json.writeEndArray();
        */
    }

    @Override
    public void writeCoordinate(double x, double y, double z) throws Exception {
        c[0] = x;
        c[1] = y;
        c[2] = z;
        json.writeArray(c, 0, 3);
        /*
        json.writeStartArray();
        json.writeNumber(x);
        json.writeNumber(y);
        json.writeNumber(z);
        json.writeEndArray();
        */
    }

    @Override
    public void writeCoordinate(double x, double y, double z, double m) throws Exception {
        c[0] = x;
        c[1] = y;
        c[2] = z;
        c[3] = m;
        json.writeArray(c, 0, 4);
        /*
        json.writeStartArray();
        json.writeNumber(x);
        json.writeNumber(y);
        json.writeNumber(z);
        json.writeNumber(m);
        json.writeEndArray();
        */
    }

    @Override
    public void startRing() throws Exception {
        json.writeStartArray();
    }

    @Override
    public void endRing() throws Exception {
        json.writeEndArray();
    }

}
