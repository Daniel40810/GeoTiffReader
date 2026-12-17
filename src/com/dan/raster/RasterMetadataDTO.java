package com.dan.raster;

/**
 * Angaben zu einem geladenen Band: Herkunft, Lage, Name und Einheit.
 * Unveränderlich.
 */
public final class RasterMetadataDTO {

    private final String sourceName;
    private final int epsg;
    private final RasterLocation location;
    private final int band;
    private final String[] bandNames;
    private final String unit;
    private final Appearance appearance;
    private final Analysis analysis;

    /**
     * @param epsg       EPSG-Nummer oder 0
     * @param location   Lage, Größe und Bodenmaß des Rasters
     * @param band       geladenes Band, ab 0
     * @param bandNames  Anzeigenamen aller Bänder der Quelle
     * @param unit       Einheit der Werte oder leer
     * @param appearance Hinweise der Datei auf ihre Darstellung
     */
    public RasterMetadataDTO(String sourceName, int epsg, RasterLocation location, int band, String[] bandNames, String unit, Appearance appearance) {
        this(sourceName, epsg, location, band, bandNames, unit, appearance, null);
    }

    private RasterMetadataDTO(String sourceName, int epsg, RasterLocation location, int band, String[] bandNames, String unit, Appearance appearance,
                              Analysis analysis) {
        this.sourceName = sourceName;
        this.epsg = epsg;
        this.location = location;
        this.band = band;
        this.bandNames = bandNames.clone();
        this.unit = unit;
        this.appearance = appearance;
        this.analysis = analysis;
    }

    /** Dasselbe Band, aber gezeigt wird eine Auswertung davon. */
    RasterMetadataDTO of(Analysis a) {
        return new RasterMetadataDTO(sourceName, epsg, location, band, bandNames, a.unit(unit), a.appearance(), a);
    }

    public String getSourceName() { return sourceName; }
    public int getEpsg() { return epsg; }
    public RasterLocation getLocation() { return location; }
    public int getWidth() { return location.getWidth(); }
    public int getHeight() { return location.getHeight(); }
    public int getBand() { return band; }
    public int getBandCount() { return bandNames.length; }
    public String[] getBandNames() { return bandNames.clone(); }
    public String getBandName() { return bandNames[band]; }
    public String getUnit() { return unit; }
    public Appearance getAppearance() { return appearance; }

    /** Die Auswertung, aus der die Werte stammen, oder {@code null}, wenn sie so in der Datei stehen. */
    public Analysis getAnalysis() { return analysis; }

    /** Ein Wert ohne Einheit; gerechnete mit so vielen Stellen, wie sie hergeben. */
    public String format(float v) {
        return analysis == null || v != v ? FileReport.number(v) : analysis.format(v);
    }

    /** Ein Wert mit Einheit; Gradzeichen stehen ohne Abstand. */
    public String formatWithUnit(float v) {
        return format(v) + (unit.isEmpty() ? "" : unit.equals("°") ? unit : " " + unit);
    }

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

    @Override
    public String toString() {
        return sourceName + ", " + bandNames[band] + ", " + getWidth() + " x " + getHeight()
                + (epsg > 0 ? ", EPSG:" + epsg : "");
    }
}
