package com.dan.raster;

import java.io.File;

/** Liefert Raster zur Anzeige, gleich aus welcher Quelle. */
public interface RasterTerrainDAO {

    /** Lädt das erste Band einer Datei. */
    default RasterDTO loadFromFile(File file) throws RasterTerrainException {
        return loadFromFile(file, 0);
    }

    /**
     * Lädt ein Band einer GeoTIFF-Datei.
     *
     * @param band ab 0 gezählt
     * @throws RasterTerrainException mit dem Grund, wenn sich die Datei nicht lesen lässt
     */
    RasterDTO loadFromFile(File file, int band) throws RasterTerrainException;

    /**
     * Lädt ein Raster aus Oracle GeoRaster.
     *
     * @param rasterName Kennung des Rasters (RID)
     */
    RasterDTO loadFromOracle(String rasterName) throws RasterTerrainException;
}
