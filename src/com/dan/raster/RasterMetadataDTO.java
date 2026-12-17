package com.dan.raster;

/**
 * Angaben zu einem geladenen Band: Herkunft, Lage, Wertebereich und Umgang
 * mit fehlenden Werten. Unveränderlich.
 */
public final class RasterMetadataDTO {

    private final String sourceName;
    private final int epsg;
    private final RasterLocation location;
    private final float minValue;
    private final float maxValue;
    private final int band;
    private final String[] bandNames;
    private final String unit;
    private final Double guessedNoData;
    private final int fullWidth;
    private final int fullHeight;

    /**
     * @param epsg          EPSG-Nummer oder 0
     * @param location      Lage, Größe und Bodenmaß des geladenen Rasters
     * @param band          geladenes Band, ab 0
     * @param bandNames     Anzeigenamen aller Bänder der Quelle
     * @param unit          Einheit der Werte oder leer
     * @param guessedNoData Wert, der ohne Angabe in der Datei als „keine Daten“ erkannt wurde, oder {@code null}
     * @param fullWidth     Spalten der Datei; größer als beim geladenen Raster, wenn nur eine Übersicht geladen wurde
     */
    public RasterMetadataDTO(String sourceName, int epsg, RasterLocation location, float minValue, float maxValue, int band,
                             String[] bandNames, String unit, Double guessedNoData,
                             int fullWidth, int fullHeight) {
        this.sourceName = sourceName;
        this.epsg = epsg;
        this.location = location;
        this.minValue = minValue;
        this.maxValue = maxValue;
        this.band = band;
        this.bandNames = bandNames.clone();
        this.unit = unit;
        this.guessedNoData = guessedNoData;
        this.fullWidth = fullWidth;
        this.fullHeight = fullHeight;
    }

    public String getSourceName() { return sourceName; }
    public int getEpsg() { return epsg; }
    public RasterLocation getLocation() { return location; }
    /** Kleinster gültiger Wert; 0, wenn das Band keine Daten enthält. */
    public float getMinValue() { return minValue; }
    public float getMaxValue() { return maxValue; }
    public int getWidth() { return location.getWidth(); }
    public int getHeight() { return location.getHeight(); }
    public int getBand() { return band; }
    public int getBandCount() { return bandNames.length; }
    public String[] getBandNames() { return bandNames.clone(); }
    public String getBandName() { return bandNames[band]; }
    public String getUnit() { return unit; }

    /** Meter je Höheneinheit; ohne Angabe gelten die Werte als Meter. {@code NaN}: Die Einheit ist keine Länge (etwa % oder °C). */
    public double getMetresPerValue() {
        return switch (unit.trim().toLowerCase(java.util.Locale.ROOT).replaceAll("[ ._]", "")) {
            case "", "m", "meter", "meters", "metre", "metres", "müa", "münn", "münhn", "mnn", "mnhn", "masl" -> 1;
            case "dm", "decimeter", "decimetre" -> 0.1;
            case "cm", "centimeter", "centimetre", "centimeters", "centimetres" -> 0.01;
            case "mm", "millimeter", "millimetre", "millimeters", "millimetres" -> 0.001;
            case "km", "kilometer", "kilometre", "kilometers", "kilometres" -> 1000;
            case "ft", "foot", "feet", "internationalfoot", "intlft" -> 0.3048;
            case "ft(us)", "ftus", "us-ft", "usft", "ussurveyfoot", "ussurveyfeet", "ussft", "footus", "foot(us)" -> 1200.0 / 3937;
            default -> Double.NaN;
        };
    }

    public Double getGuessedNoData() { return guessedNoData; }
    public int getFullWidth() { return fullWidth; }
    public int getFullHeight() { return fullHeight; }
    /** {@code true}: Die volle Auflösung passte nicht in den Speicher, geladen ist eine Übersicht. */
    public boolean isReduced() { return getWidth() < fullWidth || getHeight() < fullHeight; }

    @Override
    public String toString() {
        return sourceName + ", " + bandNames[band] + ", " + getWidth() + " x " + getHeight()
                + (epsg > 0 ? ", EPSG:" + epsg : "") + ", Werte " + minValue + " .. " + maxValue;
    }
}
