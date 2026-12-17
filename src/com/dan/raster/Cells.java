package com.dan.raster;

import java.io.Closeable;
import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import com.dan.geotiff.GeoTiffFile.CellRow;

/**
 * Woher die Zellen eines Rasters kommen: aus einer Datei ({@link FileCells})
 * oder aus einer Rechnung über ein anderes Raster ({@link AnalysisCells}).
 * Gezählt wird in der Zellfolge der Datei; Zellen ohne Daten sind {@code NaN}.
 */
interface Cells extends Closeable {

    /** Stufen einschließlich der vollen Auflösung (Stufe 0), darüber die fertigen Übersichten. */
    int getLevelCount();

    int getWidth(int level);

    int getHeight(int level);

    /** Breite und Höhe der Datenblöcke einer Stufe; am günstigsten wird in ganzen Blöcken gelesen. */
    int[] getBlockSize(int level);

    /** Faktor und Versatz, mit denen die gelieferten Werte noch zu nehmen sind. */
    double getScale();

    double getOffset();

    /** {@code false}: Es ist nicht vermerkt, welcher Wert „keine Daten“ bedeutet. */
    boolean isNoDataKnown();

    /** {@code true}: Die gezeigten Werte sind ganze Zahlen. */
    boolean isWhole();

    /** {@code false}: Vor dem ersten Lesen wird die ganze Datei umgewandelt; einzelne Blöcke auszulassen spart dann nichts. */
    boolean isDirect();

    /** Liest einen Ausschnitt zeilenweise in {@code out}. */
    void read(int level, int x, int y, int w, int h, float[] out) throws IOException;

    /** Liest die Kreuzungen der angegebenen Spalten und Zeilen, beide aufsteigend. */
    void sample(int level, int[] cols, int[] rows, float[] out) throws IOException;

    /** Zellen, die für eine solche Stichprobe zu entpacken wären; Maß für ihre Dauer. */
    long sampleCost(int level, int[] cols, int[] rows);

    /** Reicht einen Ausschnitt zeilenweise durch, aus mehreren Threads und ohne feste Reihenfolge; gezählt wird im Ausschnitt. */
    void scan(int level, int x, int y, int w, int h, CellRow sink) throws IOException;

    /**
     * Reicht einmal alle Zellen der vollen Auflösung durch, jede genau einmal.
     *
     * @param cancelled wird zwischendurch gefragt
     * @param progress  erhält Werte von 0 bis 1, oder {@code null}
     * @return {@code false}, wenn abgebrochen
     */
    boolean pass(BooleanSupplier cancelled, DoubleConsumer progress, CellRow sink) throws IOException;

    /** {@code true}: Beim letzten {@link #pass} zeigte sich, dass er mit falschen Annahmen begann; er ist zu wiederholen. */
    boolean mustRepeat();

    /** Günstige Zeilenzahl, um ein Raster am Stück durchzulesen, zusammen mindestens {@code cells} Zellen. */
    int rowsPerStep(int cells);
}
