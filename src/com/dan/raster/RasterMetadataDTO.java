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
    private final Origin origin;

    /** Wo die Werte herkommen: so aus der Datei, aus ihnen gemittelt oder das Ergebnis einer Formel. */
    private enum Origin { FILE, MIXED, FORMULA }

    /**
     * @param epsg       EPSG-Nummer oder 0
     * @param location   Lage, Größe und Bodenmaß des Rasters
     * @param band       geladenes Band, ab 0
     * @param bandNames  Anzeigenamen aller Bänder der Quelle
     * @param unit       Einheit der Werte oder leer
     * @param appearance Hinweise der Datei auf ihre Darstellung
     */
    public RasterMetadataDTO(String sourceName, int epsg, RasterLocation location, int band, String[] bandNames, String unit, Appearance appearance) {
        this(sourceName, epsg, location, band, bandNames, unit, appearance, null, Origin.FILE);
    }

    private RasterMetadataDTO(String sourceName, int epsg, RasterLocation location, int band, String[] bandNames, String unit, Appearance appearance,
                              Analysis analysis, Origin origin) {
        this.sourceName = sourceName;
        this.epsg = epsg;
        this.location = location;
        this.band = band;
        this.bandNames = bandNames.clone();
        this.unit = unit;
        this.appearance = appearance;
        this.analysis = analysis;
        this.origin = origin;
    }

    /** Dasselbe Band, aber gezeigt wird eine Auswertung davon. */
    RasterMetadataDTO of(Analysis a) {
        return new RasterMetadataDTO(sourceName, epsg, location, band, bandNames, a.unit(unit), a.appearance(), a, origin);
    }

    /**
     * Dasselbe Band auf anderen Zellen.
     *
     * @param mixed die Werte sind Mittel aus denen des Bandes
     */
    RasterMetadataDTO at(RasterLocation l, boolean mixed) {
        int code = l.getCrs() == location.getCrs() || l.getCrs() == null ? epsg : l.getCrs().getCode();
        return new RasterMetadataDTO(sourceName, code, l, band, bandNames, unit, appearance, analysis, mixed && origin == Origin.FILE ? Origin.MIXED : origin);
    }

    /** Das Ergebnis einer Formel auf den Zellen dieses Bandes. */
    RasterMetadataDTO of(String formula, String itsUnit) {
        return new RasterMetadataDTO(formula, epsg, location, 0, new String[] {formula}, itsUnit, Appearance.PLAIN, null, Origin.FORMULA);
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

    /** {@code true}: Die Werte sind das Ergebnis einer Formel. */
    public boolean isFormula() { return origin == Origin.FORMULA; }

    /** Ein Wert ohne Einheit; gerechnete mit so vielen Stellen, wie sie hergeben. */
    public String format(float v) {
        if (analysis != null && v == v) {
            return analysis.format(v);
        }
        return origin == Origin.FILE ? FileReport.number(v) : FileReport.number(significant(v));
    }

    /** Auf sechs gültige Stellen gerundet; mehr gibt eine Rechnung mit {@code float} kaum her. */
    private static double significant(double v) {
        if (v == 0 || !(Math.abs(v) <= Double.MAX_VALUE)) {
            return v;
        }
        double unit = Math.pow(10, Math.floor(Math.log10(Math.abs(v))) - 5);
        double per = Math.rint(1 / unit);
        return per >= 1 ? Math.rint(v * per) / per : Math.rint(v / unit) * unit;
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
