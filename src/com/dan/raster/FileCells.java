package com.dan.raster;

import java.io.IOException;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import com.dan.geotiff.GeoTiffFile;
import com.dan.geotiff.RasterSource;
import com.dan.geotiff.GeoTiffFile.CellRow;

/** Ein Band einer Quelle: einer Datei oder eines GeoRasters. */
record FileCells(RasterSource file, int band) implements Cells {

    /** So viele Zellen gehen höchstens auf einmal durch; danach lässt sich abbrechen und der Fortschritt melden. */
    private static final int STEP_CELLS = 16 << 20;

    @Override
    public int getLevelCount() { return file.getLevelCount(); }

    @Override
    public int getWidth(int level) { return file.getWidth(level); }

    @Override
    public int getHeight(int level) { return file.getHeight(level); }

    @Override
    public int[] getBlockSize(int level) { return file.getBlockSize(level); }

    @Override
    public double getScale() { return file.getMetadata().getScale(band); }

    @Override
    public double getOffset() { return file.getMetadata().getOffset(band); }

    @Override
    public boolean isNoDataKnown() { return file.getNoData() != null || file.hasMask(); }

    @Override
    public boolean isWhole() {
        return file.getCellType().isInteger() && getScale() == Math.rint(getScale()) && getOffset() == Math.rint(getOffset());
    }

    @Override
    public boolean isDirect() { return file.isBuiltIn(); }

    @Override
    public void read(int level, int x, int y, int w, int h, float[] out) throws IOException {
        file.read(level, band, x, y, w, h, out);
    }

    @Override
    public void sample(int level, int[] cols, int[] rows, float[] out) throws IOException {
        file.sample(level, band, cols, rows, out);
    }

    @Override
    public long sampleCost(int level, int[] cols, int[] rows) {
        return file.sampleCost(level, cols, rows);
    }

    @Override
    public void scan(int level, int x, int y, int w, int h, CellRow sink) throws IOException {
        file.scan(level, band, x, y, w, h, sink);
    }

    @Override
    public boolean pass(BooleanSupplier cancelled, DoubleConsumer progress, CellRow sink) throws IOException {
        int w = file.getWidth();
        int h = file.getHeight();
        int block = file.getBlockSize(0)[1];
        int step = block >= h ? h : wholeBlocks(w, block, STEP_CELLS);
        for (int y = 0; y < h; y += step) {
            if (cancelled.getAsBoolean()) {
                return false;
            }
            int top = y;
            file.scan(0, band, 0, y, w, Math.min(step, h - y), (cx, cy, v, n) -> sink.accept(cx, top + cy, v, n));
            if (progress != null) {
                progress.accept(Math.min(1, (double) (y + (long) step) / h));
            }
        }
        return true;
    }

    /** Ganze Datenblöcke, zusammen mindestens {@code cells} Zellen, damit keiner zweimal entpackt wird. */
    private static int wholeBlocks(int w, int block, int cells) {
        int few = Math.max(1, cells / w);
        return Math.max(1, (few + block - 1) / block) * block;
    }

    @Override
    public int rowsPerStep(int cells) {
        int w = file.getWidth();
        // Ein unkomprimierter Streifen lässt sich auch zum Teil lesen
        boolean partial = file instanceof GeoTiffFile f && !f.isCompressed() && !f.isTiled();
        int rows = partial ? Math.max(1, cells / w) : wholeBlocks(w, file.getBlockSize(0)[1], cells);
        return Math.min(rows, file.getHeight());
    }

    @Override
    public void close() throws IOException {
        file.close();
    }
}
