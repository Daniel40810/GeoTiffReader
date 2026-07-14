package com.dan.fdal.raster;

import java.awt.image.BufferedImage;

/**
 * Container für ein geladenes Höhenmodell (DEM).
 * <p>
 * Hält die rohen Höhenwerte als {@code float[][]} (Zeile = Y, Spalte = X) für
 * schnellen wahlfreien Zugriff im {@code TerrainMeshBuilder}, sowie optional
 * das Ursprungsbild (z.B. für Vorschau/Debug-Zwecke).
 * <p>
 * Analog zu {@code com.dan.fdal.color.ColorDTO} als reines Datenobjekt ohne
 * I/O- oder Rendering-Logik.
 */
public final class RasterDTO {

    private final float[][] heightValues;   // [row][col] = [y][x], row 0 = oben
    private final RasterMetadataDTO metadata;
    private final BufferedImage previewImage; // optional, kann null sein

    public RasterDTO(float[][] heightValues, RasterMetadataDTO metadata, BufferedImage previewImage) {
        if (heightValues == null || heightValues.length == 0) {
            throw new IllegalArgumentException("heightValues darf nicht leer sein");
        }
        this.heightValues = heightValues;
        this.metadata = metadata;
        this.previewImage = previewImage;
    }

    public RasterDTO(float[][] heightValues, RasterMetadataDTO metadata) {
        this(heightValues, metadata, null);
    }

    /**
     * Höhenwert an Pixel-Position (x = Spalte, y = Zeile).
     * Wirft {@link ArrayIndexOutOfBoundsException} bei ungültigen Koordinaten -
     * bewusst kein stilles Clamping, damit Aufrufer (z.B. TerrainMeshBuilder)
     * Grenzen selbst kontrolliert behandeln.
     */
    public float getElevation(int x, int y) {
        return heightValues[y][x];
    }

    /**
     * Wie {@link #getElevation(int, int)}, aber mit Clamping auf gültige
     * Grenzen - praktisch für Rand-Interpolation beim Mesh-Bau.
     */
    public float getElevationClamped(int x, int y) {
        int cx = Math.max(0, Math.min(getWidth() - 1, x));
        int cy = Math.max(0, Math.min(getHeight() - 1, y));
        return heightValues[cy][cx];
    }

    public int getWidth() {
        return heightValues[0].length;
    }

    public int getHeight() {
        return heightValues.length;
    }

    public float[][] getHeightValues() {
        return heightValues;
    }

    public RasterMetadataDTO getMetadata() {
        return metadata;
    }

    public BufferedImage getPreviewImage() {
        return previewImage;
    }

    public boolean hasPreviewImage() {
        return previewImage != null;
    }

    @Override
    public String toString() {
        return "RasterDTO{" +
                "size=" + getWidth() + "x" + getHeight() +
                ", metadata=" + metadata +
                '}';
    }
}
