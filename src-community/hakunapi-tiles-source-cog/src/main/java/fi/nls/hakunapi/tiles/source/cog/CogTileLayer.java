package fi.nls.hakunapi.tiles.source.cog;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import fi.nls.hakunapi.tiles.MapTileLayer;
import fi.nls.hakunapi.tiles.MapTileSource;
import fi.nls.hakunapi.tiles.TileMatrix;
import fi.nls.hakunapi.tiles.TileMatrixSet;

/** A file whose tiles are those of a tile matrix set: at each of its sizes, or at some of them. */
public class CogTileLayer extends MapTileLayer {

    /** The size that is a tile matrix; its first tile is {@code column}, {@code row} of the matrix. */
    public record Place(CogArchive.Level level, long column, long row) {
    }

    private final CogArchive archive;
    private final Map<String, Map<String, Place>> places;

    public CogTileLayer(String id, String title, String description, MapTileSource source, List<TileMatrixSet> sets,
            double[] bbox, CogArchive archive) throws IOException {
        super(id, title, description, source, sets.stream().map(TileMatrixSet::getId).toList(), List.of(archive.getMediaType()), bbox);
        this.archive = archive;
        this.places = new LinkedHashMap<>();
        for (TileMatrixSet set : sets) {
            places.put(set.getId(), match(archive, set));
        }
    }

    /** By the id of the matrix, in the order of the set. Fails when no size of the file is on the grid of the set. */
    public static Map<String, Place> match(CogArchive archive, TileMatrixSet set) throws IOException {
        if (archive.getSrid() != 0 && archive.getSrid() != set.getSrid()) {
            throw new IOException("The file is in EPSG:" + archive.getSrid() + ", the tile matrix set " + set.getId() + " in EPSG:" + set.getSrid());
        }
        Map<String, Place> out = new LinkedHashMap<>();
        for (TileMatrix m : set.getTileMatrices()) {
            for (CogArchive.Level l : archive.getLevels()) {
                double cell = m.getCellSize();
                double column = (archive.getOriginX() - m.getPointOfOriginX()) / m.getTileSpanX();
                double row = (m.getPointOfOriginY() - archive.getOriginY()) / m.getTileSpanY();
                // a thousandth of a pixel over the whole file
                double slack = 1e-3 / Math.max(l.getWidth(), l.getHeight());
                if (l.getTileWidth() == m.getTileWidth() && l.getTileHeight() == m.getTileHeight()
                        && Math.abs(archive.getCellX(l) / cell - 1) < slack + 1e-12 && Math.abs(archive.getCellY(l) / cell - 1) < slack + 1e-12
                        && whole(column, m.getTileWidth()) && whole(row, m.getTileHeight())) {
                    out.put(m.getId(), new Place(l, Math.round(column), Math.round(row)));
                    break;
                }
            }
        }
        if (out.isEmpty()) {
            throw new IOException("The tiles of the file are not those of the tile matrix set " + set.getId());
        }
        return out;
    }

    /** Within a hundredth of a pixel. */
    private static boolean whole(double tiles, int pixels) {
        return Math.abs(tiles - Math.rint(tiles)) * pixels < 0.01;
    }

    public CogArchive getArchive() {
        return archive;
    }

    /** By the id of the matrix; empty for a set the layer does not have. */
    public Map<String, Place> getPlaces(String tileMatrixSetId) {
        return places.getOrDefault(tileMatrixSetId, Map.of());
    }
}
