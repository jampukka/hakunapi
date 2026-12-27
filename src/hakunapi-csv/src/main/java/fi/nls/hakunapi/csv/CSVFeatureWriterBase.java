package fi.nls.hakunapi.csv;

import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import fi.nls.hakunapi.core.FeatureType;
import fi.nls.hakunapi.core.FeatureWriter;
import fi.nls.hakunapi.core.FloatingPointFormatter;
import fi.nls.hakunapi.core.SRIDCode;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.property.HakunaProperty;
import fi.nls.hakunapi.core.property.HakunaPropertyType;
import fi.nls.hakunapi.core.property.HakunaPropertyWriters;
import fi.nls.hakunapi.core.schemas.Link;
import fi.nls.hakunapi.core.util.DefaultFloatingPointFormatter;
import fi.nls.hakunapi.core.util.PackedLocalDate;
import fi.nls.hakunapi.core.util.PackedLocalTime;

public abstract class CSVFeatureWriterBase implements FeatureWriter {

    protected static final EnumSet<HakunaPropertyType> ALLOWED_TYPES = EnumSet.of(
            HakunaPropertyType.BOOLEAN,
            HakunaPropertyType.DATE,
            HakunaPropertyType.DOUBLE,
            HakunaPropertyType.FLOAT,
            HakunaPropertyType.INT,
            HakunaPropertyType.LONG,
            HakunaPropertyType.STRING,
            HakunaPropertyType.TIMESTAMP,
            HakunaPropertyType.TIMESTAMPTZ,
            HakunaPropertyType.GEOMETRY,
            HakunaPropertyType.UUID
    );

    protected FloatingPointFormatter formatter; 

    protected CSVWriter csv;
    protected int srid;
    protected int array;
    protected int object;
    /** Properties of the types that are not written: they have no column, but a null of one is told as any other null */
    private final Set<String> withoutColumn = new HashSet<>();
    
    public void setFormatter(FloatingPointFormatter formatter) {
        this.formatter = formatter;
    }

    @Override
    public void init(OutputStream out, SRIDCode srid) throws Exception {
        // OutputFormatCSV sets no formatter, so pick by CRS like HTML does
        FloatingPointFormatter f = formatter != null ? formatter
                : srid.isDegrees() ? DefaultFloatingPointFormatter.DEFAULT_DEGREES
                : DefaultFloatingPointFormatter.DEFAULT_METERS;
        this.csv = new CSVWriter(out, f);
        this.srid = srid.getSrid();
    }

    protected void writeHeader(FeatureType ft, List<HakunaProperty> properties) throws IOException {
        List<String> columns = new ArrayList<>(properties.size() + 2);
        columns.add(ft.getId().getName());
        if (ft.getGeom() != null) {
            columns.add(ft.getGeom().getName());
        }
        withoutColumn.clear();
        for (HakunaProperty p : properties) {
            if (p.getPropertyWriter() == HakunaPropertyWriters.HIDDEN) {
                continue;
            }
            if (ALLOWED_TYPES.contains(p.getType())) {
                columns.add(p.getName());
            } else {
                withoutColumn.add(p.getName());
            }
        }
        csv.init(columns.toArray(new String[0]));
    }

    @Override
    public void close() throws Exception {
        this.csv.close();
    }

    @Override
    public void end(boolean timeStamp, List<Link> links, int numberReturned) throws Exception {
        // NOP
    }

    @Override
    public void writeTimeStamp() throws Exception {
        // NOP
    }

    @Override
    public void writeLinks(List<Link> link) throws Exception {
        // NOP
    }

    @Override
    public void writeNumberReturned(int numberReturned) throws Exception {
        // NOP
    }

    @Override
    public void writeProperty(String name, HakunaGeometry geometry) throws Exception {
        writeGeometry(name, geometry);
    }

    @Override
    public void writeGeometry(String name, HakunaGeometry geometry) throws Exception {
        if (object == 0 && array == 0) {
            if (geometry == null) {
                writeNullProperty(name);
            } else {
                csv.writeGeometry(geometry);
            }
        }
    }

    @Override
    public void writeProperty(String name, LocalDate value) throws Exception {
        if (value == null) {
            writeNullProperty(name);
        } else {
            writeProperty(name, value.toString());
        }
    }

    @Override
    public void writeTimestampProperty(String name, int date, long time) throws Exception {
        int y = PackedLocalDate.getYear(date);
        int m = PackedLocalDate.getMonth(date);
        int d = PackedLocalDate.getDay(date);
        int hh = PackedLocalTime.getHour(time);
        int mm = PackedLocalTime.getMins(time);
        int ss = PackedLocalTime.getSecs(time);
        int nano = PackedLocalTime.getNano(time);
        csv.writeLocalDateTime(y, m, d, hh, mm, ss, nano);
    }

    @Override
    public void writeProperty(String name, Instant value) throws Exception {
        if (value == null) {
            writeNullProperty(name);
        } else {
            writeProperty(name, value.toString());
        }
    }

    @Override
    public void writeAttribute(String name, String value) throws Exception {
        writeProperty(name, value);
    }

    @Override
    public void writeProperty(String name, String value) throws Exception {
        if (object == 0 && array == 0) {
            if (value == null) {
                csv.writeNull();
            } else {
                csv.writeString(value);
            }
        }
    }

    @Override
    public void writeProperty(String name, boolean value) throws Exception {
        if (object == 0 && array == 0) {
            csv.writeBoolean(value);
        }
    }

    @Override
    public void writeProperty(String name, int value) throws Exception {
        if (object == 0 && array == 0) {
            csv.writeNumber(value);
        }
    }

    @Override
    public void writeProperty(String name, long value) throws Exception {
        if (object == 0 && array == 0) {
            csv.writeNumber(value);
        }
    }

    @Override
    public void writeProperty(String name, float value) throws Exception {
        if (object == 0 && array == 0) {
            csv.writeNumber(value);
        }
    }

    @Override
    public void writeProperty(String name, double value) throws Exception {
        if (object == 0 && array == 0) {
            csv.writeNumber(value);
        }
    }

    @Override
    public void writeNullProperty(String name) throws Exception {
        if (object == 0 && array == 0 && (withoutColumn.isEmpty() || !withoutColumn.contains(name))) {
            csv.writeNull();
        }
    }

    @Override
    public void writeStartObject(String name) throws Exception {
        object++;
    }

    @Override
    public void writeCloseObject() throws Exception {
        object--;
    }

    @Override
    public void writeStartArray(String name) throws Exception {
        array++;
    }

    @Override
    public void writeCloseArray() throws Exception {
        array--;
    }

}
