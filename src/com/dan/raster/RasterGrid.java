package com.dan.raster;

/**
 * Ein rechteckiger Ausschnitt des Rasters, auf ein Gitter ausgedünnt. Zeile 0
 * ist der Nordrand, Spalte 0 der Westrand.
 *
 * @param cols   Lage der Gitterspalten im Raster, gezählt in Zellen voller Auflösung; die Mitte der ersten Zelle ist 0,5
 * @param rows   Lage der Gitterzeilen
 * @param values die Werte zeilenweise, {@code NaN} = keine Daten
 * @param stepX  Zellen voller Auflösung, die auf eine Gitterspalte kommen
 * @param stepY  Zellen voller Auflösung, die auf eine Gitterzeile kommen
 */
public record RasterGrid(double[] cols, double[] rows, float[] values, double stepX, double stepY) {

    public int width() {
        return cols.length;
    }

    public int height() {
        return rows.length;
    }

    /** {@code true}: Jeder Gitterpunkt ist eine Zelle des Rasters. */
    public boolean isFullResolution() {
        return stepX <= 1 && stepY <= 1;
    }
}
