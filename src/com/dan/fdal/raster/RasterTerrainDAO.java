package com.dan.fdal.raster;

import java.io.File;

/**
 * Zugriffs-Vertrag für Höhenraster-Daten (DEM), unabhängig von der Quelle.
 * <p>
 * Phase 1: nur {@link #loadFromFile(File)} implementiert (lokale GeoTIFF/TIFF).
 * Phase 5: {@link #loadFromOracle(String)} wird produktiv implementiert
 * (Oracle GeoRaster via JDBC) - die Methode ist bereits Teil des Vertrags,
 * damit ShowRoom-Code (SpatialTerrainStudio) schon jetzt gegen das finale
 * Interface entwickelt werden kann.
 * <p>
 * Analog zum DAO-Pattern aus {@code com.dan.fdal.color.ColorAdminDAO}.
 */
public interface RasterTerrainDAO {

    /**
     * Lädt ein Höhenraster aus einer lokalen Datei (GeoTIFF/TIFF).
     *
     * @param file Pfad zur Datei
     * @return geladenes Raster mit Höhenwerten und Metadaten
     * @throws RasterTerrainException bei I/O- oder Format-Fehlern
     */
    RasterDTO loadFromFile(File file) throws RasterTerrainException;

    /**
     * Wie {@link #loadFromFile(File)}, aber mit manuellem NoData-Override.
     * Nützlich, wenn eine Datei keinen GDAL_NODATA-Tag (42113) gesetzt hat,
     * aber ein bekannter Sentinel-Wert (z.B. -9999) aus der Höhen-Range
     * ausgeschlossen werden soll.
     *
     * @param file           Pfad zur Datei
     * @param noDataOverride NoData-Wert, überschreibt einen eventuell im
     *                        Tag gesetzten Wert; {@code null} = kein Override
     * @return geladenes Raster mit Höhenwerten und Metadaten
     * @throws RasterTerrainException bei I/O- oder Format-Fehlern
     */
    RasterDTO loadFromFile(File file, Float noDataOverride) throws RasterTerrainException;

    /**
     * Lädt ein Höhenraster aus Oracle GeoRaster.
     * <p>
     * <b>Phase 5</b> - in Phase 1-4 wirft die Standard-Implementierung
     * {@link UnsupportedOperationException}.
     *
     * @param rasterName Name/Identifier des GeoRaster-Objekts in der DB
     * @return geladenes Raster mit Höhenwerten und Metadaten
     * @throws RasterTerrainException bei DB- oder Format-Fehlern
     */
    RasterDTO loadFromOracle(String rasterName) throws RasterTerrainException;
}
