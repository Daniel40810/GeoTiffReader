package com.dan.raster;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import com.dan.geotiff.RasterSource;

/** Kennzahlen eines Bandes über alle Zellen der vollen Auflösung, so gespeichert wie in der Datei. */
public record BandStatistics(long valid, long empty, double min, double max, double mean, double deviation) {

    /** Rechnet auf allen Kernen; das Raster muss nicht in den Speicher passen. */
    public static BandStatistics compute(RasterSource file, int band) throws IOException {
        return compute(file, band, () -> false, null);
    }

    /**
     * @param cancelled wird bei großen Bändern mehrmals gefragt
     * @param progress  erhält Werte von 0 bis 1, oder {@code null}
     * @return {@code null}, wenn abgebrochen
     */
    public static BandStatistics compute(RasterSource file, int band, BooleanSupplier cancelled, DoubleConsumer progress) throws IOException {
        BandScan scan = new BandScan(new FileCells(file, band), null);
        return scan.run(cancelled, progress) ? scan.statistics() : null;
    }
}
