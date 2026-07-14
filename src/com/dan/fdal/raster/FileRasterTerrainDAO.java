package com.dan.fdal.raster;

import java.io.File;

/**
 * Standard-{@link RasterTerrainDAO}-Implementierung für Phase 1-4:
 * liest ausschließlich lokale (Geo-)TIFF-Dateien über {@link GeoTIFFReader}.
 * <p>
 * {@link #loadFromOracle(String)} ist bewusst als
 * {@link UnsupportedOperationException} implementiert - die produktive
 * Oracle-GeoRaster-Anbindung folgt in Phase 5
 * ({@code OracleRasterTerrainDAO}, separate Implementierung mit
 * {@code ConnectionProvider}-Injection analog zu {@code ColorAdminDAO}).
 */
public class FileRasterTerrainDAO implements RasterTerrainDAO {

    @Override
    public RasterDTO loadFromFile(File file) throws RasterTerrainException {
        return GeoTIFFReader.read(file);
    }

    @Override
    public RasterDTO loadFromFile(File file, Float noDataOverride) throws RasterTerrainException {
        return GeoTIFFReader.read(file, noDataOverride);
    }

    @Override
    public RasterDTO loadFromOracle(String rasterName) throws RasterTerrainException {
        throw new UnsupportedOperationException(
                "Oracle GeoRaster-Anbindung ist erst ab Phase 5 verfügbar. " +
                "Nutze in der Zwischenzeit loadFromFile(File) für lokale GeoTIFFs.");
    }
}
