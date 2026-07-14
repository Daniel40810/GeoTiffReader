package com.dan.fdal.raster;

/**
 * Metadaten zu einem Höhenraster (DEM).
 * <p>
 * Enthält alles, was für Georeferenzierung, Höhen-Normalisierung und
 * UI-Anzeige gebraucht wird, aber selbst keine Pixel-/Höhendaten.
 * <p>
 * Unveränderlich (immutable) nach Konstruktion — DTO-Pattern analog
 * zu {@code com.dan.fdal.color.ColorDTO}.
 */
public final class RasterMetadataDTO {

    private final String sourceName;   // z.B. "dem_alpen.tif" oder "Oracle: DEM_2023"
    private final String crs;          // z.B. "EPSG:4326"

    private final double minX;
    private final double minY;
    private final double maxX;
    private final double maxY;

    private final float minElevation;
    private final float maxElevation;

    private final int width;
    private final int height;

    /** noDataValue: Pixelwert, der "keine Daten" markiert (z.B. -9999), oder null wenn nicht gesetzt. */
    private final Float noDataValue;

    public RasterMetadataDTO(String sourceName, String crs,
                              double minX, double minY, double maxX, double maxY,
                              float minElevation, float maxElevation,
                              int width, int height,
                              Float noDataValue) {
        this.sourceName = sourceName;
        this.crs = crs;
        this.minX = minX;
        this.minY = minY;
        this.maxX = maxX;
        this.maxY = maxY;
        this.minElevation = minElevation;
        this.maxElevation = maxElevation;
        this.width = width;
        this.height = height;
        this.noDataValue = noDataValue;
    }

    public String getSourceName() {
        return sourceName;
    }

    public String getCrs() {
        return crs;
    }

    public double getMinX() {
        return minX;
    }

    public double getMinY() {
        return minY;
    }

    public double getMaxX() {
        return maxX;
    }

    public double getMaxY() {
        return maxY;
    }

    public float getMinElevation() {
        return minElevation;
    }

    public float getMaxElevation() {
        return maxElevation;
    }

    public float getElevationRange() {
        return maxElevation - minElevation;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }

    public Float getNoDataValue() {
        return noDataValue;
    }

    public boolean hasNoDataValue() {
        return noDataValue != null;
    }

    /** Verhältnis Breite/Höhe des geographischen Extents (nicht der Pixel!). */
    public double getGeoAspectRatio() {
        double geoWidth = maxX - minX;
        double geoHeight = maxY - minY;
        if (geoHeight == 0) {
            return 1.0;
        }
        return geoWidth / geoHeight;
    }

    @Override
    public String toString() {
        return "RasterMetadataDTO{" +
                "sourceName='" + sourceName + '\'' +
                ", crs='" + crs + '\'' +
                ", extent=[" + minX + "," + minY + " .. " + maxX + "," + maxY + "]" +
                ", elevation=[" + minElevation + " .. " + maxElevation + "]" +
                ", size=" + width + "x" + height +
                '}';
    }
}
