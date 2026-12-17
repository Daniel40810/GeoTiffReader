package com.dan.raster;

import java.io.IOException;

/** Ein Ausschnitt eines anderen Rasters, auf Wunsch entlang eines Umrisses. */
final class CropCells extends DerivedCells {

    private final int left;
    private final int top;
    /** In Zellen der Quelle, oder {@code null} für das ganze Rechteck. */
    private final Outline outline;
    private final int[] block;
    private final boolean whole;

    /** @param window Spalte, Zeile, Breite und Höhe in der Quelle */
    CropCells(Raster source, int[] window, Outline outline) {
        super(window[2], window[3], source);
        left = window[0];
        top = window[1];
        this.outline = outline;
        block = source.getBlockSize();
        whole = source.isWhole();
    }

    @Override
    void compute(int x, int y, int w, int h, float[] out) throws IOException {
        source(0).readUpright(left + x, top + y, w, h, out);
        for (int r = 0; r < h && outline != null; r++) {
            outline.mask(top + y + r, left + x, out, r * w, w);
        }
    }

    @Override
    public void sample(int level, int[] cols, int[] rows, float[] out) throws IOException {
        source(0).sampleUpright(shift(cols, left), shift(rows, top), out);
        if (outline != null) {
            float[] one = new float[1];
            for (int j = 0; j < rows.length; j++) {
                for (int i = 0; i < cols.length; i++) {
                    one[0] = out[j * cols.length + i];
                    if (one[0] == one[0]) {
                        outline.mask(top + rows[j], left + cols[i], one, 0, 1);
                        out[j * cols.length + i] = one[0];
                    }
                }
            }
        }
    }

    private static int[] shift(int[] at, int by) {
        int[] out = at.clone();
        for (int i = 0; i < out.length; i++) {
            out[i] += by;
        }
        return out;
    }

    @Override
    public long sampleCost(int level, int[] cols, int[] rows) {
        return super.sampleCost(level, shift(cols, left), shift(rows, top));
    }

    @Override
    public int[] getBlockSize(int level) { return block.clone(); }

    @Override
    public boolean isWhole() { return whole; }

    @Override
    public int rowsPerStep(int cells) {
        Raster s = first();
        // Günstig sind ganze Blöcke der Quelle, auch wenn davon links und rechts etwas übrig bleibt
        return s == null ? height : Math.min(height, s.rowsPerStep((int) Math.min(64 << 20, (long) cells * s.getWidth() / width)));
    }

    @Override
    int firstRows(int step) {
        return Math.min(height, step - top % step);
    }
}
