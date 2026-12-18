package com.dan.geotiff;

import java.io.Closeable;
import java.io.IOException;

/**
 * Woraus die Zellen eines Rasters kommen: eine GeoTIFF-Datei ({@link GeoTiffFile}) oder eine andere Quelle mit denselben
 * Angaben, etwa ein GeoRaster in Oracle. Stufe 0 ist die volle Auflösung, darüber folgen die Übersichten von fein nach
 * grob. Zellen ohne Daten liefert jede Quelle als {@code NaN}; Skalierung und Versatz sind nicht angewandt.
 */
public interface RasterSource extends Closeable {

    /** Öffnet eine Quelle. Jeder Aufruf liefert eine eigene, die der Aufrufer schließt. */
    @FunctionalInterface
    interface Opener {
        RasterSource open() throws IOException;
    }

    /** Öffnet eine GeoTIFF-Datei. */
    static Opener file(java.nio.file.Path path) {
        return () -> GeoTiffFile.open(path);
    }

    /** Kurzer Name für Fenster und Meldungen: der Dateiname oder die Tabelle mit Nummer. */
    String getName();

    int getWidth();

    int getHeight();

    int getBandCount();

    CellType getCellType();

    GeoReference getGeoReference();

    /** Namen, Einheiten, Skalierung und Versatz der Bänder. */
    GdalMetadata getMetadata();

    /** Der Wert für „keine Daten“, wenn es genau einen für alle Bänder gibt, sonst {@code null}. */
    Double getNoData();

    /** {@code true}: Es gibt Zellen ohne Daten, die sich nicht durch einen einzigen Wert beschreiben lassen. */
    boolean hasMask();

    /** Stufen einschließlich der vollen Auflösung. */
    int getLevelCount();

    int getWidth(int level);

    int getHeight(int level);

    /** Breite und Höhe der Datenblöcke einer Stufe; am günstigsten wird in ganzen Blöcken gelesen. */
    int[] getBlockSize(int level);

    /** {@code false}: Vor dem ersten Lesen wird die ganze Quelle umgewandelt. */
    boolean isBuiltIn();

    /** Farbtabelle (0xRRGGBB je Wert) oder {@code null}. */
    int[] getColorTable() throws IOException;

    /** {@code true}: Die ersten drei Bänder sind Rot, Grün und Blau. */
    boolean isColourImage();

    /** {@code true}: Der Wert 0 steht für Weiß, der größte für Schwarz. */
    boolean isWhiteZero();

    /** Bedeutung eines Bandes, etwa „Rot“ oder „Alpha“; sonst leer. Bänder zählen ab 0. */
    String getBandMeaning(int band);

    /** Günstige Zeilenzahl, um eine Stufe von oben nach unten durchzulesen. */
    int rowsPerPass(int level);

    /** Liest einen Ausschnitt zeilenweise in {@code out}. */
    void read(int level, int band, int x, int y, int w, int h, double[] out) throws IOException;

    /** Liest einen Ausschnitt zeilenweise in {@code out}. */
    void read(int level, int band, int x, int y, int w, int h, float[] out) throws IOException;

    /** Reicht einen Ausschnitt zeilenweise durch, aus mehreren Threads und ohne feste Reihenfolge. */
    void scan(int level, int band, int x, int y, int w, int h, GeoTiffFile.CellRow sink) throws IOException;

    /** Liest die Kreuzungen der angegebenen Spalten und Zeilen, beide aufsteigend. */
    void sample(int level, int band, int[] cols, int[] rows, float[] out) throws IOException;

    /** Zellen, die für eine solche Stichprobe zu entpacken wären; Maß für ihre Dauer. */
    long sampleCost(int level, int[] cols, int[] rows);

    /** Das ganze Band in voller Auflösung. */
    default double[] readBand(int band) throws IOException {
        double[] out = new double[Math.multiplyExact(getWidth(), getHeight())];
        read(0, band, 0, 0, getWidth(), getHeight(), out);
        return out;
    }
}
