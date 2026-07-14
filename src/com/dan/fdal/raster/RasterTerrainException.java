package com.dan.fdal.raster;

/**
 * Signalisiert Fehler beim Laden/Parsen eines Höhenrasters
 * (Datei nicht lesbar, unbekanntes Format, korrupte Daten, ...).
 * <p>
 * Analog zu {@code com.dan.fdal.color.ColorAdminException}.
 */
public class RasterTerrainException extends Exception {

    public RasterTerrainException(String message) {
        super(message);
    }

    public RasterTerrainException(String message, Throwable cause) {
        super(message, cause);
    }
}
