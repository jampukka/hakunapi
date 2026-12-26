package fi.nls.hakunapi.tiles.source.cog;

import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import fi.nls.hakunapi.core.config.HakunaConfigParser;
import fi.nls.hakunapi.tiles.BytesTile;
import fi.nls.hakunapi.tiles.MapTileLayer;
import fi.nls.hakunapi.tiles.MapTileSource;
import fi.nls.hakunapi.tiles.Tile;
import fi.nls.hakunapi.tiles.TileMatrixSet;
import fi.nls.hakunapi.tiles.TileMatrixSetRegistry;
import fi.nls.hakunapi.tiles.config.TilesConfigParser;
import fi.nls.hakunapi.tiles.range.FileRangeReader;
import fi.nls.hakunapi.tiles.range.HttpRangeReader;
import fi.nls.hakunapi.tiles.range.RangeReader;

/** The tiles of a Cloud Optimized GeoTIFF that is on the grid of a tile matrix set, as they are in the file. */
public class CogTileSource implements MapTileSource {
    private static final Logger LOG = LoggerFactory.getLogger(CogTileSource.class);

    public static final String TYPE = "cog";

    private final List<CogArchive> archives = new ArrayList<>();

    @Override
    public String getType() {
        return TYPE;
    }

    @Override
    public MapTileLayer parse(HakunaConfigParser cfg, Path path, TileMatrixSetRegistry tms, String layerId) throws Exception {
        String p = "tiles.layers." + layerId + ".";
        String title = cfg.get(p + "title", layerId);
        String description = cfg.get(p + "description", title);
        String filePath = cfg.get(p + "cog.path");
        String url = cfg.get(p + "cog.url");
        if ((filePath == null) == (url == null)) {
            throw new IllegalArgumentException("tile layer " + layerId + ": exactly one of cog.path or cog.url is required");
        }
        List<TileMatrixSet> sets = new ArrayList<>();
        for (String id : new TilesConfigParser(cfg).readTileMatrixSetIds(layerId)) {
            sets.add(tms.get(id).orElseThrow(() -> new IllegalArgumentException("tile layer " + layerId + ": unknown tile matrix set " + id)));
        }
        RangeReader reader;
        String location;
        if (filePath != null) {
            Path file = path != null ? path.resolveSibling(filePath) : Path.of(filePath);
            reader = new FileRangeReader(file);
            location = file.toString();
        } else {
            reader = new HttpRangeReader(URI.create(url));
            location = url;
        }
        try {
            CogArchive archive = CogArchive.open(reader);
            CogTileLayer layer = new CogTileLayer(layerId, title, description, this, sets, null, archive);
            archives.add(archive);
            LOG.info("cog tile layer {} -> {} type={}", layerId, location, archive.getMediaType());
            return layer;
        } catch (Exception e) {
            reader.close();
            throw e;
        }
    }

    @Override
    public Optional<Tile> getTile(MapTileLayer layer, String tileMatrixSetId, String tileMatrix, long tileRow, long tileCol,
            String mediaType, Map<String, String> requestParams) throws Exception {
        CogTileLayer cog = (CogTileLayer) layer;
        CogTileLayer.Place at = cog.getPlaces(tileMatrixSetId).get(tileMatrix);
        if (at == null) {
            return Optional.empty();
        }
        long column = tileCol - at.column();
        long row = tileRow - at.row();
        if (column < 0 || row < 0 || column >= at.level().getColumns() || row >= at.level().getRows()) {
            return Optional.empty();
        }
        byte[] tile = cog.getArchive().getTile(at.level(), (int) column, (int) row);
        return tile == null ? Optional.empty()
                : Optional.of(new BytesTile(tileMatrixSetId, tileMatrix, tileRow, tileCol, cog.getArchive().getMediaType(), tile));
    }

    @Override
    public void close() throws Exception {
        Exception first = null;
        for (CogArchive a : archives) {
            try {
                a.close();
            } catch (Exception e) {
                if (first == null) {
                    first = e;
                }
            }
        }
        archives.clear();
        if (first != null) {
            throw first;
        }
    }
}
