package com.dan.raster;

import java.io.File;
import java.io.IOException;

/** Liest lokale GeoTIFF-Dateien über {@link RasterLoader}. */
public class FileRasterTerrainDAO implements RasterTerrainDAO {

    @Override
    public RasterDTO loadFromFile(File file, int band) throws RasterTerrainException {
        try {
            return RasterLoader.load(file.toPath(), band);
        } catch (IOException e) {
            throw new RasterTerrainException(e.getMessage(), e);
        }
    }

    @Override
    public RasterDTO loadFromOracle(String rasterName) throws RasterTerrainException {
        throw new UnsupportedOperationException("Für Oracle GeoRaster ist OracleRasterTerrainDAO zuständig");
    }
}
