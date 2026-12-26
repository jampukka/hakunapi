package fi.nls.hakunapi.source;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

import fi.nls.hakunapi.core.ValueProvider;
import fi.nls.hakunapi.core.geom.HakunaGeometry;
import fi.nls.hakunapi.core.geom.HakunaGeometryJTS;

public class HakunaTestSourceValueProvider implements ValueProvider {

	private List<Object[]> data;
	private int[] iToColumn;
	private int rowid;

	public HakunaTestSourceValueProvider(List<Object[]> data, int[] iToColumn) {
		this.data = data;
		this.iToColumn = iToColumn;
	}

	public void setRow(int rowid) {
		this.rowid = rowid;
	}

	@Override
	public boolean isNull(int i) {
		return _getObject(i) == null;
	}

	@Override
	public Boolean getBoolean(int i) {
		Object v = _getObject(i);
		// Testdata from the config is all text
		return v instanceof String s ? Boolean.valueOf(s) : (Boolean) v;
	}

	@Override
	public Integer getInt(int i) {
		Object v = _getObject(i);
		return v instanceof String s ? Integer.valueOf(s) : (Integer) v;
	}

	@Override
	public Long getLong(int i) {
		Object v = _getObject(i);
		return v instanceof String s ? Long.valueOf(s) : (Long) v;
	}

	@Override
	public Float getFloat(int i) {
		Object v = _getObject(i);
		return v instanceof String s ? Float.valueOf(s) : (Float) v;
	}

	@Override
	public Double getDouble(int i) {
		Object v = _getObject(i);
		return v instanceof String s ? Double.valueOf(s) : (Double) v;
	}

	@Override
	public Object getObject(int i) {
		return _getObject(i);
	}

	@Override
	public String getString(int i) {
		return (String) _getObject(i);
	}

	@Override
	public LocalDateTime getLocalDateTime(int i) {
		Instant instant = getInstant(i);
		if (instant == null) {
			return null;
		}
		return LocalDateTime.ofInstant(instant, ZoneId.systemDefault());
	}

	@Override
	public Instant getInstant(int i) {
		return (Instant) _getObject(i);
	}

	@Override
	public LocalDate getLocalDate(int i) {
		return (LocalDate) _getObject(i);
	}

	@Override
	public HakunaGeometry getHakunaGeometry(int i) {
		HakunaGeometry g = (HakunaGeometry) _getObject(i);
		// Sources must hand out a fresh copy: reprojection mutates the geometry in place.
		if (g instanceof HakunaGeometryJTS) {
			return new HakunaGeometryJTS(((HakunaGeometryJTS) g).toJTSGeometry().copy());
		}
		return g;
	}

	@Override
	public UUID getUUID(int i) {
		return (UUID) _getObject(i);
	}

	@Override
	public int size() {
		return iToColumn.length;
	}

	@Override
	public Object[] getArray(int i) {
		return (Object[]) _getObject(i);
	}

	private Object _getObject(int i) {
		return data.get(rowid)[iToColumn[i]];
	}

}
