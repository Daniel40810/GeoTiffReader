package com.dan.raster;

/**
 * Angaben zu einem geladenen Band: Herkunft, Lage, Wertebereich und Umgang
 * mit fehlenden Werten. Unveränderlich.
 */
public final class RasterMetadataDTO {

    private final String sourceName;
    private final int epsg;
    private final double minX;
    private final double minY;
    private final double maxX;
    private final double maxY;
    private final float minValue;
    private final float maxValue;
    private final int width;
    private final int height;
    private final int band;
    private final String[] bandNames;
    private final String unit;
    private final Double guessedNoData;
    private final int fullWidth;
    private final int fullHeight;

    /**
     * @param epsg          EPSG-Nummer oder 0
     * @param band          geladenes Band, ab 0
     * @param bandNames     Anzeigenamen aller Bänder der Quelle
     * @param unit          Einheit der Werte oder leer
     * @param guessedNoData Wert, der ohne Angabe in der Datei als „keine Daten“ erkannt wurde, oder {@code null}
     * @param fullWidth     Spalten der Datei; größer als {@code width}, wenn nur eine Übersicht geladen wurde
     */
    public RasterMetadataDTO(String sourceName, int epsg, double minX, double minY, double maxX, double maxY,
                             float minValue, float maxValue, int width, int height,
                             int band, String[] bandNames, String unit, Double guessedNoData,
                             int fullWidth, int fullHeight) {
        this.sourceName = sourceName;
        this.epsg = epsg;
        this.minX = minX;
        this.minY = minY;
        this.maxX = maxX;
        this.maxY = maxY;
        this.minValue = minValue;
        this.maxValue = maxValue;
        this.width = width;
        this.height = height;
        this.band = band;
        this.bandNames = bandNames.clone();
        this.unit = unit;
        this.guessedNoData = guessedNoData;
        this.fullWidth = fullWidth;
        this.fullHeight = fullHeight;
    }

    public String getSourceName() { return sourceName; }
    public int getEpsg() { return epsg; }
    public double getMinX() { return minX; }
    public double getMinY() { return minY; }
    public double getMaxX() { return maxX; }
    public double getMaxY() { return maxY; }
    /** Kleinster gültiger Wert; 0, wenn das Band keine Daten enthält. */
    public float getMinValue() { return minValue; }
    public float getMaxValue() { return maxValue; }
    public int getWidth() { return width; }
    public int getHeight() { return height; }
    public int getBand() { return band; }
    public int getBandCount() { return bandNames.length; }
    public String[] getBandNames() { return bandNames.clone(); }
    public String getBandName() { return bandNames[band]; }
    public String getUnit() { return unit; }
    public Double getGuessedNoData() { return guessedNoData; }
    public int getFullWidth() { return fullWidth; }
    public int getFullHeight() { return fullHeight; }
    /** {@code true}: Die volle Auflösung passte nicht in den Speicher, geladen ist eine Übersicht. */
    public boolean isReduced() { return width < fullWidth || height < fullHeight; }

    @Override
    public String toString() {
        return sourceName + ", " + bandNames[band] + ", " + width + " x " + height
                + (epsg > 0 ? ", EPSG:" + epsg : "") + ", Werte " + minValue + " .. " + maxValue;
    }
}
