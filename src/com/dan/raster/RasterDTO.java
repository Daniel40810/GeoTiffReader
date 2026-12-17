package com.dan.raster;

/**
 * Die Zellwerte eines Bandes im Speicher. Zeile 0 ist der Nordrand, Spalte 0
 * der Westrand; Zellen ohne Daten sind {@code NaN}.
 */
public final class RasterDTO {

    private final float[][] values;
    private final RasterMetadataDTO metadata;

    public RasterDTO(float[][] values, RasterMetadataDTO metadata) {
        if (values == null || values.length == 0 || values[0].length == 0) {
            throw new IllegalArgumentException("values darf nicht leer sein");
        }
        this.values = values;
        this.metadata = metadata;
    }

    /** Wert an (Spalte, Zeile); {@code NaN} = keine Daten. */
    public float getElevation(int x, int y) {
        return values[y][x];
    }

    public int getWidth() { return values[0].length; }
    public int getHeight() { return values.length; }
    public float[][] getHeightValues() { return values; }
    public RasterMetadataDTO getMetadata() { return metadata; }

    @Override
    public String toString() {
        return "RasterDTO{" + getWidth() + "x" + getHeight() + ", " + metadata + '}';
    }
}
