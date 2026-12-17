package com.dan.raster;

import java.io.IOException;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;
import java.util.stream.IntStream;

import com.dan.geotiff.GeoTiffFile.CellRow;

/**
 * Zellen, die nirgends fertig vorliegen: Jeder Ausschnitt wird aus anderen
 * Rastern gerechnet, wenn er gebraucht wird, immer in voller Auflösung. Dadurch
 * braucht ein Ergebnis weder Platz auf der Platte noch mehr Arbeitsspeicher
 * als eine Datei. Gezählt wird, wenn die Unterklasse nichts anderes sagt, mit
 * Norden oben.
 */
abstract class DerivedCells implements Cells {

    /** So viele Zellen gehen mindestens auf einmal durch. */
    static final int STEP_CELLS = 4 << 20;

    final int width;
    final int height;
    private volatile List<Raster> sources;

    DerivedCells(int width, int height, Raster... sources) {
        this.width = width;
        this.height = height;
        this.sources = List.of(sources);
    }

    /** Das Raster, aus dem gerechnet wird. */
    final Raster source(int i) throws IOException {
        List<Raster> s = sources;
        if (s.isEmpty()) {
            throw new IOException("Das Raster ist geschlossen");
        }
        return s.get(i);
    }

    /** Das erste Raster oder {@code null}, wenn geschlossen. */
    final Raster first() {
        List<Raster> s = sources;
        return s.isEmpty() ? null : s.get(0);
    }

    /** Rechnet einen Ausschnitt, zeilenweise in {@code out}. */
    abstract void compute(int x, int y, int w, int h, float[] out) throws IOException;

    @Override
    public int getLevelCount() { return 1; }

    @Override
    public int getWidth(int level) { return width; }

    @Override
    public int getHeight(int level) { return height; }

    @Override
    public int[] getBlockSize(int level) { return new int[] {256, 256}; }

    @Override
    public double getScale() { return 1; }

    @Override
    public double getOffset() { return 0; }

    /** Die Quellen haben das schon geklärt, siehe {@link Raster#readShown}. */
    @Override
    public boolean isNoDataKnown() { return true; }

    @Override
    public boolean isWhole() { return false; }

    @Override
    public boolean isDirect() {
        return sources.stream().allMatch(Raster::isDirect);
    }

    @Override
    public void read(int level, int x, int y, int w, int h, float[] out) throws IOException {
        compute(x, y, w, h, out);
    }

    @Override
    public void scan(int level, int x, int y, int w, int h, CellRow sink) throws IOException {
        int step = Math.min(h, Math.max(1, STEP_CELLS / w));
        float[] v = new float[Math.multiplyExact(w, step)];
        for (int r = 0; r < h; r += step) {
            int n = Math.min(step, h - r);
            compute(x, y + r, w, n, v);
            hand(v, w, n, r, sink);
        }
    }

    /** @param top Zeilennummer, die {@code sink} für die erste Zeile bekommt */
    private static void hand(float[] v, int w, int h, int top, CellRow sink) {
        IntStream.range(0, h).parallel().forEach(r -> {
            double[] row = new double[w];
            for (int i = 0; i < w; i++) {
                row[i] = v[r * w + i];
            }
            sink.accept(0, top + r, row, w);
        });
    }

    @Override
    public boolean pass(BooleanSupplier cancelled, DoubleConsumer progress, CellRow sink) throws IOException {
        int step = Math.min(height, rowsPerStep(STEP_CELLS));
        float[] v = new float[Math.multiplyExact(width, step)];
        int n = firstRows(step);
        for (int y = 0; y < height; y += n, n = Math.min(step, height - y)) {
            if (cancelled.getAsBoolean()) {
                return false;
            }
            compute(0, y, width, n, v);
            if (cancelled.getAsBoolean()) {
                return false; // das Lesen kann selbst abgebrochen worden sein
            }
            hand(v, width, n, y, sink);
            if (progress != null) {
                progress.accept((double) (y + n) / height);
            }
        }
        return true;
    }

    /** Zeilen des ersten Schritts; weniger als sonst, wenn danach keine Datenblöcke mehr zweimal zu entpacken sind. */
    int firstRows(int step) { return step; }

    @Override
    public int rowsPerStep(int cells) {
        return Math.min(height, Math.max(1, cells / width));
    }

    @Override
    public long sampleCost(int level, int[] cols, int[] rows) {
        long cost = 0;
        for (Raster r : sources) {
            cost += r.sampleCost(cols, rows);
        }
        return Math.max(1, cost);
    }

    /** Bricht ab, was gerade läuft. */
    @Override
    public void stop() {
        sources.forEach(Raster::stop);
    }

    /** Gibt auch die Quellen frei; was schon gerechnet im Speicher steht, bleibt benutzbar. */
    @Override
    public void close() throws IOException {
        List<Raster> s = sources;
        sources = List.of();
        for (Raster r : s) {
            r.close();
        }
    }
}
