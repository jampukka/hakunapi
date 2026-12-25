# hakunapi-tiles-source-cog

Community module serving the tiles of a
[Cloud Optimized GeoTIFF](https://cogeo.org/) as OGC API - Tiles map tiles,
under `/collections/{collectionId}/map/tiles`.

The blocks of the file have to be the tiles of a tile matrix set: the same
coordinate system, origin, tile size and pixel sizes. GDAL makes such files with
the `TILING_SCHEME` option of its COG driver (`ALIGNED_LEVELS` tells how many of
the smaller sizes are on the grid too). A size of the file that is not on the
grid is left out, and a file none of whose sizes is on it is rejected at
startup. The file is read in place, from disk or from a remote HTTPS URL with
range requests: its header at startup, then one range for each tile. No pixels
are touched.

## Configuration

```
tiles.layers=ortho
tiles.layers.ortho.type=cog
tiles.layers.ortho.title=Orthophoto
tiles.layers.ortho.tileMatrixSets=WebMercatorQuad

tiles.layers.ortho.cog.path=/data/ortho.tif
```

| key | meaning |
| --- | --- |
| `cog.path` | local file |
| `cog.url` | remote file over HTTPS, read with range requests |

## What a tile is

| tiles in the file | answer |
| --- | --- |
| WebP | `image/webp`, the block as it is |
| JPEG, 8 bits | `image/jpeg`, the block with the tables all the tiles share |
| anything else (DEFLATE, LZW, ZSTD, LERC …) | `image/tiff; application=geotiff`, a GeoTIFF of the one tile: a header and the block as it is |

A mask in an image of its own is not in the tiles; an alpha band is. Where the
file has no block there is no tile (404). Files whose bands are in blocks of
their own, that are in strips or that are turned are rejected.

A file may come from somewhere that is not trusted: its counts and sizes are
limited before memory is taken for them (32 images, 1 million tiles in a size, tiles of
4096 pixels and 8 MiB, 2 MiB when it is a picture).

## Usage

```xml
<dependency>
    <groupId>fi.nls.hakunapi</groupId>
    <artifactId>hakunapi-tiles-source-cog</artifactId>
</dependency>
```

The source is discovered at runtime via `ServiceLoader`, so it is enough for the
module to be on the classpath. Serving the tiles over HTTP additionally needs
`hakunapi-tiles-servlet-jakarta`.

## Status and support

This is a community module under `src-community/`. It is built and
(automatically) tested together with the Hakunapi core modules, but it is not
covered by the support the National Land Survey of Finland provides for core
modules.

See [SUBMITTERS](SUBMITTERS) for authors and
[CONTRIBUTING.md](../../CONTRIBUTING.md) for how to contribute.
