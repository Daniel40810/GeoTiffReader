package com.dan.raster;

import java.io.IOException;
import java.util.Arrays;
import java.util.stream.IntStream;

import com.dan.raster.Resampling.Method;

/**
 * Ein anderes Raster auf einem neuen Gitter, auch in einem anderen
 * Koordinatensystem. Gerechnet wird wie in {@code gdalwarp}: Eine Zelle hat
 * Daten, wenn die alte Zelle unter ihrer Mitte welche hat, fehlende Nachbarn
 * zählen nicht mit, und werden die Zellen größer, wächst der Bereich, aus dem
 * ein Wert entsteht, im selben Maß.
 */
final class WarpCells extends DerivedCells {

    /** So viele Zellen der Quelle stehen höchstens auf einmal im Speicher. */
    private static final long SOURCE_CELLS = 24 << 20;
    /** Auf so viele Zellen darf eine Stelle einer Stichprobe kommen, damit sie genau gerechnet wird, sonst nur auf eine Masche genau. */
    private static final int DENSE = 4;
    /** Geringe Unterschiede der Zellgröße, wie sie jede Umprojektion mit sich bringt, ändern den Bereich noch nicht. */
    private static final double SAME_SIZE = 1.05;
    /** Auf einer Zellgrenze entscheidet nicht der Rundungsfehler. */
    private static final double EDGE = 1e-9;

    private final CellMap map;
    private final Method method;
    private final boolean angles;
    private final boolean whole;
    /** Alte Zellen je neuer Zelle. */
    private final double densityX;
    private final double densityY;
    /** So weit reicht ein Wert nach jeder Seite, in alten Zellen. */
    private final double reachX;
    private final double reachY;

    /** @throws IllegalArgumentException wenn sich beide Gitter nicht aufeinander beziehen lassen */
    WarpCells(Raster source, RasterLocation grid, Method wanted) {
        super(grid.getWidth(), grid.getHeight(), source);
        map = new CellMap(grid, source.getMetadata().getLocation());
        method = source.getMix() == Mix.NEAREST ? Method.NEAREST : wanted;
        angles = source.getMix() == Mix.ANGLE;
        whole = method == Method.NEAREST && source.isWhole();
        double[] d = map.density();
        boolean mean = method == Method.MEAN;
        densityX = mean ? d[0] : d[0] > SAME_SIZE ? d[0] : 1;
        densityY = mean ? d[1] : d[1] > SAME_SIZE ? d[1] : 1;
        double radius = switch (method) {
            case NEAREST -> 0;
            case BILINEAR -> 1;
            case CUBIC -> 2;
            case MEAN -> 0.5;
        };
        reachX = radius * densityX;
        reachY = radius * densityY;
    }

    @Override
    public boolean isWhole() { return whole; }

    @Override
    void compute(int x, int y, int w, int h, float[] out) throws IOException {
        compute(x, y, w, h, out, 0, w);
    }

    /** @param stride Abstand der Zeilen in {@code out} */
    private void compute(int x, int y, int w, int h, float[] out, int offset, int stride) throws IOException {
        Raster s = source(0);
        CellMap.Mesh mesh = map.mesh(x, y, w, h);
        double[] b = mesh.bounds();
        int bx = (int) Math.max(0, Math.floor(b[0] - reachX) - 2);
        int by = (int) Math.max(0, Math.floor(b[1] - reachY) - 2);
        int bw = (int) Math.min(s.getWidth(), Math.ceil(b[2] + reachX) + 2) - bx;
        int bh = (int) Math.min(s.getHeight(), Math.ceil(b[3] + reachY) + 2) - by;
        if (b[0] > b[2] || bw <= 0 || bh <= 0) {
            for (int r = 0; r < h; r++) {
                Arrays.fill(out, offset + r * stride, offset + r * stride + w, Float.NaN);
            }
            return;
        }
        if ((long) bw * bh > SOURCE_CELLS && (w > 1 || h > 1)) {
            // Geteilt wird so, dass die Teile möglichst wenig gemeinsam lesen
            if (h > 1 && (h >= 64 || h * 4 >= w)) {
                int top = h / 2;
                compute(x, y, w, top, out, offset, stride);
                compute(x, y + top, w, h - top, out, offset + top * stride, stride);
            } else {
                int left = w / 2;
                compute(x, y, left, h, out, offset, stride);
                compute(x + left, y, w - left, h, out, offset + left, stride);
            }
            return;
        }
        float[] v = new float[Math.multiplyExact(bw, bh)];
        s.readUpright(bx, by, bw, bh, v);
        IntStream.range(0, h).parallel().forEach(r -> {
            double[] c = new double[w];
            double[] z = new double[w];
            mesh.row(r, c, z);
            Kernel k = new Kernel(v, bx, by, bw, bh);
            int at = offset + r * stride;
            for (int i = 0; i < w; i++) {
                if (map.isDoubtful(c[i]) || map.isDoubtful(z[i])) {
                    double[] p = map.apply(x + i + 0.5, y + r + 0.5); // dicht an einer Zellgrenze zählt die genaue Lage
                    c[i] = p[0];
                    z[i] = p[1];
                }
                out[at + i] = k.value(c[i], z[i]);
            }
            if (angles) {
                mesh.turn(r, c);
                for (int i = 0; i < w; i++) {
                    float a = out[at + i];
                    if (a == a && c[i] != 0) {
                        double t = (a + c[i]) % 360;
                        a = (float) (t < 0 ? t + 360 : t);
                        out[at + i] = a >= 360 ? 0 : a;
                    }
                }
            }
        });
    }

    /** Macht aus einem Ausschnitt der alten Zellen neue Werte; je Thread einer. */
    private final class Kernel {
        private final float[] v;
        private final int bx;
        private final int by;
        private final int bw;
        private final int bh;
        private double[] wx = new double[8];
        private double[] wy = new double[8];

        Kernel(float[] v, int bx, int by, int bw, int bh) {
            this.v = v;
            this.bx = bx;
            this.by = by;
            this.bw = bw;
            this.bh = bh;
        }

        /** Wert an einer Stelle der Quelle; {@code NaN} außerhalb. */
        float value(double col, double row) {
            double c = col - bx;
            double r = row - by;
            if (method == Method.MEAN) {
                return c == c && r == r ? spread(Method.MEAN, c, r) : Float.NaN;
            }
            int i = (int) Math.floor(c + EDGE);
            int j = (int) Math.floor(r + EDGE);
            if (!(c >= -EDGE && r >= -EDGE) || i >= bw || j >= bh) {
                return Float.NaN;
            }
            float here = v[j * bw + i];
            if (method == Method.NEAREST || here != here) {
                return here;
            }
            if (densityX == 1 && densityY == 1 && !angles) {
                if (method == Method.CUBIC) {
                    float f = cubic(c - 0.5, r - 0.5);
                    return f == f ? f : bilinear(c - 0.5, r - 0.5);
                }
                return bilinear(c - 0.5, r - 0.5);
            }
            float f = spread(method, c, r);
            return f == f ? f : spread(Method.BILINEAR, c, r);
        }

        private float bilinear(double c, double r) {
            int i = (int) Math.floor(c);
            int j = (int) Math.floor(r);
            double fx = c - i;
            double fy = r - j;
            if (i >= 0 && j >= 0 && i + 1 < bw && j + 1 < bh) {
                int at = j * bw + i;
                double t = v[at] * (1 - fx) + v[at + 1] * fx;
                double b = v[at + bw] * (1 - fx) + v[at + bw + 1] * fx;
                double all = t * (1 - fy) + b * fy;
                if (all == all) {
                    return (float) all;
                }
            }
            double sum = 0;
            double weight = 0;
            for (int q = 0; q < 2; q++) {
                for (int p = 0; p < 2; p++) {
                    if (i + p >= 0 && i + p < bw && j + q >= 0 && j + q < bh) {
                        float a = v[(j + q) * bw + i + p];
                        double g = (p == 0 ? 1 - fx : fx) * (q == 0 ? 1 - fy : fy);
                        if (a == a) {
                            sum += g * a;
                            weight += g;
                        }
                    }
                }
            }
            return weight > 1e-9 ? (float) (sum / weight) : Float.NaN;
        }

        /** {@code NaN}, wenn eine der 16 Zellen fehlt. */
        private float cubic(double c, double r) {
            int i = (int) Math.floor(c) - 1;
            int j = (int) Math.floor(r) - 1;
            if (i < 0 || j < 0 || i + 3 >= bw || j + 3 >= bh) {
                return Float.NaN;
            }
            double sum = 0;
            for (int p = 0; p < 4; p++) {
                wx[p] = cubicWeight(c - i - p);
            }
            for (int q = 0; q < 4; q++) {
                int at = (j + q) * bw + i;
                sum += cubicWeight(r - j - q) * (wx[0] * v[at] + wx[1] * v[at + 1] + wx[2] * v[at + 2] + wx[3] * v[at + 3]);
            }
            return (float) sum;
        }

        /** Mit einem Bereich, der mit den Zellen gewachsen ist. */
        private float spread(Method m, double c, double r) {
            double radius = m == Method.CUBIC ? 2 : m == Method.MEAN ? 0.5 : 1;
            int i0 = (int) Math.max(0, Math.floor(c - radius * densityX + EDGE));
            int j0 = (int) Math.max(0, Math.floor(r - radius * densityY + EDGE));
            int i1 = (int) Math.min(bw, Math.ceil(c + radius * densityX - EDGE));
            int j1 = (int) Math.min(bh, Math.ceil(r + radius * densityY - EDGE));
            if (i1 <= i0 || j1 <= j0) {
                return Float.NaN;
            }
            wx = weights(m, wx, i0, i1, c, densityX);
            wy = weights(m, wy, j0, j1, r, densityY);
            double sum = 0;
            double east = 0;
            double weight = 0;
            for (int j = j0; j < j1; j++) {
                double g = wy[j - j0];
                if (g == 0) {
                    continue;
                }
                int at = j * bw;
                for (int i = i0; i < i1; i++) {
                    float a = v[at + i];
                    double f = g * wx[i - i0];
                    if (a != a) {
                        continue;
                    }
                    if (angles) {
                        double t = Math.toRadians(a);
                        sum += f * Math.cos(t);
                        east += f * Math.sin(t);
                        weight += f;
                    } else {
                        sum += f * a;
                        weight += f;
                    }
                }
            }
            // Fehlen dem kubischen Bereich zu viele Zellen, überwiegen die mit negativem Gewicht
            if (!(weight > (m == Method.CUBIC ? 0.2 * densityX * densityY : 1e-9))) {
                return Float.NaN;
            }
            return angles ? Mix.direction(sum / weight, east / weight) : (float) (sum / weight);
        }

        private double[] weights(Method m, double[] w, int from, int to, double at, double density) {
            double[] out = to - from <= w.length ? w : new double[2 * (to - from)];
            for (int i = from; i < to; i++) {
                out[i - from] = switch (m) {
                    case MEAN -> Math.min(i + 1, at + density / 2) - Math.max(i, at - density / 2);
                    case CUBIC -> cubicWeight((at - i - 0.5) / density);
                    default -> Math.max(0, 1 - Math.abs((at - i - 0.5) / density));
                };
            }
            return out;
        }

        private static double cubicWeight(double d) {
            double a = Math.abs(d);
            return a < 1 ? (1.5 * a - 2.5) * a * a + 1 : a < 2 ? ((-0.5 * a + 2.5) * a - 4) * a + 2 : 0;
        }
    }

    // ------------------------------------------------------------------ Stichprobe

    @Override
    public void sample(int level, int[] cols, int[] rows, float[] out) throws IOException {
        int w = cols[cols.length - 1] - cols[0] + 1;
        int h = rows[rows.length - 1] - rows[0] + 1;
        if ((long) w * h <= (long) DENSE * cols.length * rows.length) {
            float[] v = new float[w * h];
            compute(cols[0], rows[0], w, h, v);
            for (int j = 0, i = 0; j < rows.length; j++) {
                for (int c : cols) {
                    out[i++] = v[(rows[j] - rows[0]) * w + c - cols[0]];
                }
            }
            return;
        }
        // Eine weit gestreute Stichprobe nimmt vorlieb mit einer alten Zelle aus der Nähe; sie dient nur dem ersten Bild
        Scatter s = new Scatter(cols, rows);
        if (s.cols == null) {
            Arrays.fill(out, Float.NaN);
            return;
        }
        float[] v = new float[Math.multiplyExact(s.cols.length, s.rows.length)];
        source(0).sampleUpright(s.cols, s.rows, v);
        for (int i = 0; i < out.length; i++) {
            int a = near(s.cols, s.at[2 * i], source(0).getWidth());
            int b = near(s.rows, s.at[2 * i + 1], source(0).getHeight());
            out[i] = a < 0 || b < 0 ? Float.NaN : v[b * s.cols.length + a];
        }
    }

    /** Nummer der Stelle, die einer Spalte oder Zeile am nächsten liegt, oder −1 außerhalb des Rasters. */
    private static int near(int[] at, double v, int limit) {
        if (!(v >= 0 && v < limit)) {
            return -1;
        }
        int i = Arrays.binarySearch(at, (int) v);
        if (i >= 0) {
            return i;
        }
        int next = -i - 1;
        return next == 0 ? 0 : next == at.length || v - at[next - 1] < at[next] - v ? next - 1 : next;
    }

    /** Welche Kreuzungen der Quelle für eine weit gestreute Stichprobe zu lesen sind. */
    private final class Scatter {
        private static final int NODES = 64;
        /** Spalte und Zeile in der Quelle je Stelle. */
        final double[] at;
        int[] cols;
        int[] rows;

        Scatter(int[] c, int[] r) {
            Raster s = first();
            at = new double[2 * c.length * r.length];
            // Für eine Stichprobe genügt es, die Lage an wenigen Knoten genau zu kennen
            double[][] nodes = new double[(NODES + 1) * (NODES + 1)][];
            IntStream.range(0, nodes.length).parallel().forEach(i -> nodes[i] = map.apply(width * (double) (i % (NODES + 1)) / NODES, height * (double) (i / (NODES + 1)) / NODES));
            IntStream.range(0, r.length).parallel().forEach(j -> {
                double v = (r[j] + 0.5) / height * NODES;
                int q = Math.min(NODES - 1, (int) v);
                for (int i = 0; i < c.length; i++) {
                    double u = (c[i] + 0.5) / width * NODES;
                    int p = Math.min(NODES - 1, (int) u);
                    int n = q * (NODES + 1) + p;
                    double[] exact = null;
                    for (int k = 0; k < 2; k++) {
                        double a = nodes[n][k] + (nodes[n + 1][k] - nodes[n][k]) * (u - p);
                        double b = nodes[n + NODES + 1][k] + (nodes[n + NODES + 2][k] - nodes[n + NODES + 1][k]) * (u - p);
                        double z = a + (b - a) * (v - q);
                        if (!Double.isFinite(z)) {
                            exact = exact == null ? map.apply(c[i] + 0.5, r[j] + 0.5) : exact;
                            z = exact[k];
                        }
                        at[2 * (j * c.length + i) + k] = z;
                    }
                }
            });
            if (s != null) {
                // Die alten Spalten entlang der mittleren Zeile: Liegen die Stellen in Gruppen, tun es auch die gelesenen Blöcke
                cols = lines(2 * (r.length / 2) * c.length, 2, c.length, s.getWidth());
                rows = lines(2 * (c.length / 2) + 1, 2 * c.length, r.length, s.getHeight());
                cols = rows == null ? null : cols;
            }
        }

        /** Aufsteigend und ohne Wiederholung; {@code null}, wenn keine im Raster liegt. */
        private int[] lines(int from, int step, int count, int limit) {
            int[] all = IntStream.range(0, count).mapToDouble(i -> at[from + i * step]).filter(v -> v >= 0 && v < limit).mapToInt(v -> (int) v).sorted().distinct().toArray();
            return all.length == 0 ? null : all;
        }
    }

    @Override
    public long sampleCost(int level, int[] cols, int[] rows) {
        long dense = (long) (cols[cols.length - 1] - cols[0] + 1) * (rows[rows.length - 1] - rows[0] + 1);
        if (dense <= (long) DENSE * cols.length * rows.length) {
            return dense;
        }
        Scatter s = new Scatter(cols, rows);
        return s.cols == null ? 1 : super.sampleCost(level, s.cols, s.rows);
    }
}
