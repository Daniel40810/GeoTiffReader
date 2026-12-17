package com.dan.raster;

import java.io.IOException;
import java.util.stream.IntStream;

/** Das Ergebnis einer {@link Formula} über Raster mit denselben Zellen. */
final class FormulaCells extends DerivedCells {

    private final Formula formula;
    private final int count;
    private final int[] block;
    private final RasterLocation place;

    /** @param sources in der Reihenfolge von {@link Formula#getNames}; danach dürfen weitere folgen, die nur die Zellen vorgeben */
    FormulaCells(Formula formula, Raster... sources) {
        super(sources[0].getWidth(), sources[0].getHeight(), sources);
        this.formula = formula;
        count = formula.getNames().size();
        block = sources[0].getBlockSize();
        place = sources[0].getMetadata().getLocation();
    }

    private interface Reader {
        void read(Raster r, float[] out) throws IOException;
    }

    @Override
    void compute(int x, int y, int w, int h, float[] out) throws IOException {
        float[][] v = load(Math.multiplyExact(w, h), (r, o) -> r.readUpright(x, y, w, h, o));
        IntStream.range(0, h).parallel().forEach(r -> {
            double[][] in = new double[count + 2][w];
            double[] one = new double[w];
            gather(v, r * w, w, in);
            for (int i = 0; i < w && formula.usesPlace(); i++) {
                locate(x + i, y + r, in, i);
            }
            formula.evaluate(in, w, one);
            put(one, w, out, r * w);
        });
    }

    @Override
    public void sample(int level, int[] cols, int[] rows, float[] out) throws IOException {
        int w = cols.length;
        float[][] v = load(out.length, (r, o) -> r.sampleUpright(cols, rows, o));
        double[][] in = new double[count + 2][w];
        double[] one = new double[w];
        for (int j = 0; j < rows.length; j++) {
            gather(v, j * w, w, in);
            for (int i = 0; i < w && formula.usesPlace(); i++) {
                locate(cols[i], rows[j], in, i);
            }
            formula.evaluate(in, w, one);
            put(one, w, out, j * w);
        }
    }

    private float[][] load(int n, Reader reader) throws IOException {
        float[][] v = new float[count][n];
        for (int i = 0; i < count; i++) {
            reader.read(source(i), v[i]);
        }
        return v;
    }

    private void gather(float[][] v, int from, int n, double[][] in) {
        for (int k = 0; k < count; k++) {
            for (int i = 0; i < n; i++) {
                in[k][i] = v[k][from + i];
            }
        }
    }

    private void locate(int col, int row, double[][] in, int i) {
        double[] p = place.toMap(col + 0.5, row + 0.5);
        in[count][i] = p[0];
        in[count + 1][i] = p[1];
    }

    /** Unendlich, etwa aus einer Teilung durch null, ist kein Ergebnis. */
    private static void put(double[] v, int n, float[] out, int at) {
        for (int i = 0; i < n; i++) {
            float f = (float) v[i];
            out[at + i] = Float.isInfinite(f) ? Float.NaN : f;
        }
    }

    @Override
    public int[] getBlockSize(int level) { return block.clone(); }

    @Override
    public int rowsPerStep(int cells) {
        Raster s = first();
        return s == null ? height : s.rowsPerStep(Math.max(1, cells / Math.max(1, count)));
    }
}
