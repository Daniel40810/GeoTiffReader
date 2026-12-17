package com.dan.raster;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import com.dan.geotiff.GeoTiffFile;

/**
 * Ein Durchgang durch alle Zellen eines Bandes auf allen Kernen. Dabei
 * entstehen zugleich die Kennzahlen, die Verteilung der Werte und auf Wunsch
 * Übersichten. Gesammelt wird nur das Ergebnis, nie das Raster selbst.
 */
final class BandScan {

    /** So viele Zellen gehen höchstens auf einmal durch; danach lässt sich abbrechen und der Fortschritt melden. */
    private static final int STEP_CELLS = 16 << 20;

    private final GeoTiffFile file;
    private final int band;
    private final double scale;
    private final double offset;
    private final boolean scaled;
    private final Float sentinel;
    private final ConcurrentLinkedQueue<Part> idle = new ConcurrentLinkedQueue<>();
    private final List<Part> parts = new ArrayList<>();
    private Reduction reduction;
    private boolean distribution;

    /** @param sentinel Wert, der zusätzlich als „keine Daten“ gilt, so wie er in der Datei steht, oder {@code null} */
    BandScan(GeoTiffFile file, int band, Float sentinel) {
        this.file = file;
        this.band = band;
        this.scale = file.getMetadata().getScale(band);
        this.offset = file.getMetadata().getOffset(band);
        this.scaled = scale != 1 || offset != 0;
        this.sentinel = sentinel;
    }

    /** Sammelt die Verteilung der angezeigten (skalierten) Werte. */
    BandScan withDistribution() {
        distribution = true;
        return this;
    }

    /** Legt eine verkleinerte Fassung an, {@code factor × factor} Zellen werden zu einer. */
    BandScan withReduction(int factor, boolean nearest) {
        reduction = new Reduction(file.getWidth(), file.getHeight(), factor, nearest);
        return this;
    }

    /** Zwischenstand eines Threads. */
    private final class Part {
        private long n;
        private double reference;
        private double sum;
        private double squares;
        private double min = Double.POSITIVE_INFINITY;
        private double max = Double.NEGATIVE_INFINITY;
        private float[] shown = new float[0];
        private final ValueDistribution values = distribution ? new ValueDistribution() : null;
        /** Die Werte ohne Skalierung; nur so ist ein nicht vermerkter NoData-Wert zu erkennen. */
        private final ValueDistribution stored = distribution && scaled ? new ValueDistribution() : null;

        void add(double[] v, int count) {
            if (shown.length < count) {
                shown = new float[count];
            }
            for (int i = 0; i < count; i++) {
                double d = v[i];
                if (!(Math.abs(d) <= Double.MAX_VALUE) || sentinel != null && (float) d == sentinel) {
                    shown[i] = Float.NaN;
                    continue;
                }
                if (n++ == 0) {
                    reference = d; // Summen um einen typischen Wert herum: bleiben auch bei Milliarden Zellen genau
                }
                double x = d - reference;
                sum += x;
                squares += x * x;
                if (d < min) {
                    min = d;
                }
                if (d > max) {
                    max = d;
                }
                shown[i] = (float) d;
            }
            if (scaled) {
                if (stored != null) {
                    stored.add(shown, count);
                }
                for (int i = 0; i < count; i++) {
                    shown[i] = (float) (v[i] * scale + offset) + (shown[i] - shown[i]); // NaN bleibt NaN
                }
            }
            if (values != null) {
                values.add(shown, count);
            }
        }
    }

    /**
     * Läuft durch das Band.
     *
     * @param progress erhält Werte von 0 bis 1, oder {@code null}
     * @return {@code false}, wenn abgebrochen
     */
    boolean run(BooleanSupplier cancelled, DoubleConsumer progress) throws IOException {
        int w = file.getWidth();
        int h = file.getHeight();
        int block = file.getBlockSize(0)[1];
        int few = Math.max(1, STEP_CELLS / w);
        int step = block >= h ? h : Math.max(1, (few + block - 1) / block) * block;
        for (int y = 0; y < h; y += step) {
            if (cancelled.getAsBoolean()) {
                return false;
            }
            int top = y;
            file.scan(0, band, 0, y, w, Math.min(step, h - y), (cx, cy, v, n) -> {
                Part p = idle.poll();
                if (p == null) {
                    p = new Part();
                    synchronized (parts) {
                        parts.add(p);
                    }
                }
                p.add(v, n);
                if (reduction != null) {
                    reduction.add(cx, top + cy, p.shown, n);
                }
                idle.add(p);
            });
            if (progress != null) {
                progress.accept(Math.min(1, (double) (y + (long) step) / h));
            }
        }
        return true;
    }

    BandStatistics statistics() {
        long n = 0;
        double mean = 0;
        double squares = 0;
        double min = Double.POSITIVE_INFINITY;
        double max = Double.NEGATIVE_INFINITY;
        for (Part p : parts) {
            if (p.n == 0) {
                continue;
            }
            double m = p.reference + p.sum / p.n;
            double s = p.squares - p.sum * p.sum / p.n;
            double d = m - mean;
            squares += s + d * d * n * p.n / (n + p.n);
            mean += d * p.n / (n + p.n);
            n += p.n;
            min = Math.min(min, p.min);
            max = Math.max(max, p.max);
        }
        long total = (long) file.getWidth() * file.getHeight();
        return n == 0 ? new BandStatistics(0, total, Double.NaN, Double.NaN, Double.NaN, Double.NaN)
                : new BandStatistics(n, total - n, min, max, mean, Math.sqrt(Math.max(0, squares / n)));
    }

    ValueDistribution distribution() {
        return merge(false);
    }

    /** Verteilung der Werte, wie sie in der Datei stehen. */
    ValueDistribution storedDistribution() {
        return merge(scaled);
    }

    private ValueDistribution merge(boolean stored) {
        ValueDistribution out = new ValueDistribution();
        for (Part p : parts) {
            out.add(stored ? p.stored : p.values);
        }
        return out;
    }

    /** Die Übersichten, von fein nach grob, jede halb so groß wie die vorige. */
    List<MemoryLevel> levels() {
        return reduction == null ? List.of() : reduction.levels();
    }

    /** Sammelt Mittelwerte von Feldern aus {@code factor × factor} Zellen, oder nimmt deren mittlere Zelle. */
    private static final class Reduction {
        private static final int LOCKS = 1024;
        private final int factor;
        private final boolean nearest;
        private final int fullWidth;
        private final int fullHeight;
        private final int width;
        private final int height;
        private final float[] sums;
        private final short[] counts;
        private final Object[] locks = new Object[LOCKS];

        Reduction(int fullWidth, int fullHeight, int factor, boolean nearest) {
            this.factor = factor;
            this.nearest = nearest;
            this.fullWidth = fullWidth;
            this.fullHeight = fullHeight;
            width = (fullWidth + factor - 1) / factor;
            height = (fullHeight + factor - 1) / factor;
            sums = new float[Math.multiplyExact(width, height)];
            counts = new short[sums.length];
            java.util.Arrays.setAll(locks, i -> new Object());
        }

        void add(int x, int y, float[] v, int n) {
            int line = y / factor;
            if (nearest) {
                if (y == Math.min(line * factor + factor / 2, fullHeight - 1)) {
                    pick(x, line * width, v, n);
                }
                return;
            }
            int at = line * width + x / factor;
            int left = factor - x % factor;
            synchronized (locks[line % LOCKS]) {
                for (int i = 0; i < n; at++) {
                    int end = Math.min(n, i + left);
                    double s = 0;
                    int c = 0;
                    for (; i < end; i++) {
                        if (v[i] == v[i]) {
                            s += v[i];
                            c++;
                        }
                    }
                    sums[at] += (float) s;
                    counts[at] += (short) c;
                    left = factor;
                }
            }
        }

        /** Nimmt aus einer Zeile die mittleren Zellen der Felder; jede kommt genau einmal vor. */
        private void pick(int x, int start, float[] v, int n) {
            for (int c = x / factor; c < width; c++) {
                int centre = Math.min(c * factor + factor / 2, fullWidth - 1) - x;
                if (centre >= n) {
                    return;
                }
                if (centre >= 0 && v[centre] == v[centre]) {
                    sums[start + c] = v[centre];
                    counts[start + c] = 1;
                }
            }
        }

        List<MemoryLevel> levels() {
            List<MemoryLevel> out = new ArrayList<>();
            float[] s = sums;
            short[] c = counts;
            int w = width;
            int h = height;
            int f = factor;
            while (true) {
                int nw = (w + 1) / 2;
                int nh = (h + 1) / 2;
                boolean more = (long) w * h > 1 << 16 && w > 2 && h > 2;
                float[] s2 = more ? new float[nw * nh] : null;
                short[] c2 = more ? new short[nw * nh] : null;
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        int i = y * w + x;
                        float mean = c[i] == 0 ? Float.NaN : s[i] / (c[i] & 0xFFFF);
                        if (more) {
                            int j = (y >> 1) * nw + (x >> 1);
                            if (nearest ? c2[j] == 0 && c[i] != 0 : c[i] != 0) {
                                s2[j] += mean;
                                c2[j]++;
                            }
                        }
                        s[i] = mean;
                    }
                }
                out.add(new MemoryLevel(f, w, h, s));
                if (!more) {
                    return out;
                }
                s = s2;
                c = c2;
                w = nw;
                h = nh;
                f *= 2;
            }
        }
    }
}
