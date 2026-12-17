package com.dan.raster;

import java.io.IOException;

import com.dan.geotiff.GeoTiffFile;

/** Kennzahlen eines Bandes über alle Zellen der vollen Auflösung, so gespeichert wie in der Datei. */
public record BandStatistics(long valid, long empty, double min, double max, double mean, double deviation) {

    /** Rechnet streifenweise; das Raster muss nicht in den Speicher passen. */
    public static BandStatistics compute(GeoTiffFile file, int band) throws IOException {
        int w = file.getWidth();
        int h = file.getHeight();
        int step = file.rowsPerPass(0);
        double[] buffer = new double[Math.multiplyExact(step, w)];
        long n = 0;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        double mean = 0;
        double squares = 0;
        for (int y = 0; y < h; y += step) {
            int rows = Math.min(step, h - y);
            file.read(0, band, 0, y, w, rows, buffer);
            for (int i = 0; i < rows * w; i++) {
                double v = buffer[i];
                if (Double.isNaN(v) || Double.isInfinite(v)) {
                    continue;
                }
                n++;
                min = Math.min(min, v);
                max = Math.max(max, v);
                double d = v - mean; // nach Welford: bleibt auch bei Millionen großer Werte genau
                mean += d / n;
                squares += d * (v - mean);
            }
        }
        long total = (long) w * h;
        return n == 0 ? new BandStatistics(0, total, Double.NaN, Double.NaN, Double.NaN, Double.NaN)
                : new BandStatistics(n, total - n, min, max, mean, Math.sqrt(squares / n));
    }
}
