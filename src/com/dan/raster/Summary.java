package com.dan.raster;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

/**
 * Kennzahlen und Histogramm eines Rasters über alle Zellen der vollen
 * Auflösung, gezählt in den Werten, die auch zu sehen sind. Unveränderlich.
 */
public final class Summary {

    /** Ungefähr so viele Klassen hat ein Histogramm höchstens. */
    private static final int CLASSES = 60;
    /** Jede Klasse ist intern noch einmal so oft geteilt; daraus ergeben sich die Perzentile. */
    private static final int FINE = 1024;

    private final long valid;
    private final long empty;
    private final double min;
    private final double max;
    private final double mean;
    private final double deviation;
    private final double direction;
    private final double focus;
    private final double first;
    private final double width;
    private final int fine;
    private final long[] counts;

    private Summary(long cells, double first, double width, int fine, long[] counts, List<Part> parts) {
        this.first = first;
        this.width = width;
        this.fine = fine;
        this.counts = counts;
        long n = 0;
        double m = 0;
        double squares = 0;
        double lo = Double.POSITIVE_INFINITY;
        double hi = Double.NEGATIVE_INFINITY;
        double north = 0;
        double east = 0;
        for (Part p : parts) {
            if (p.n == 0) {
                continue;
            }
            double mine = p.reference + p.sum / p.n;
            double d = mine - m;
            squares += p.squares - p.sum * p.sum / p.n + d * d * n * p.n / (n + p.n);
            m += d * p.n / (n + p.n);
            n += p.n;
            lo = Math.min(lo, p.min);
            hi = Math.max(hi, p.max);
            north += p.north;
            east += p.east;
            for (int i = 0; i < counts.length; i++) {
                counts[i] += p.counts[i];
            }
        }
        valid = n;
        empty = cells - n;
        min = n == 0 ? Double.NaN : lo;
        max = n == 0 ? Double.NaN : hi;
        mean = n == 0 ? Double.NaN : m;
        deviation = n == 0 ? Double.NaN : Math.sqrt(Math.max(0, squares / n));
        direction = n == 0 ? Double.NaN : Mix.direction(north / n, east / n);
        focus = n == 0 ? Double.NaN : Math.hypot(north, east) / n;
    }

    /** Zwischenstand eines Threads. */
    private static final class Part {
        private final long[] counts;
        private long n;
        private double reference;
        private double sum;
        private double squares;
        private double min = Double.POSITIVE_INFINITY;
        private double max = Double.NEGATIVE_INFINITY;
        private double north;
        private double east;

        Part(int classes) {
            counts = new long[classes];
        }

        void add(double[] v, int count, double first, double perClass, boolean angles) {
            for (int i = 0; i < count; i++) {
                double d = v[i];
                if (d != d) {
                    continue;
                }
                if (n++ == 0) {
                    reference = d; // Summen um einen typischen Wert herum bleiben auch bei Milliarden Zellen genau
                }
                double x = d - reference;
                sum += x;
                squares += x * x;
                min = d < min ? d : min;
                max = d > max ? d : max;
                counts[(int) Math.max(0, Math.min(counts.length - 1, (d - first) * perClass))]++;
                if (angles) {
                    north += Mix.north((float) d);
                    east += Mix.east((float) d);
                }
            }
        }
    }

    /**
     * Zählt alle Zellen in Klassen mit runden Grenzen. Nicht im Oberflächen-Thread aufrufen.
     *
     * @param cancelled wird bei großen Rastern mehrmals gefragt
     * @param progress  erhält Werte von 0 bis 1, oder {@code null}
     * @return {@code null}, wenn abgebrochen
     */
    public static Summary of(Raster r, BooleanSupplier cancelled, DoubleConsumer progress) throws IOException {
        boolean twice = !r.isComplete();
        ValueDistribution d = r.exactDistribution(cancelled, progress == null ? null : p -> progress.accept(p / 2));
        if (d == null) {
            return null;
        }
        DoubleConsumer rest = progress == null ? null : twice ? p -> progress.accept(0.5 + p / 2) : progress;
        Analysis a = r.getMetadata().getAnalysis();
        if (a != null && a.isAngle()) {
            return count(r, 0, 10, 36, FINE, cancelled, rest);
        }
        double lo = d.getMin();
        double hi = d.getMax();
        double step = hi > lo ? RoundStep.atLeast((hi - lo) / CLASSES) : Math.max(1e-6, Math.abs(lo) / 100);
        boolean whole = r.isWhole() && hi - lo < 1e9;
        if (whole) {
            // Breiten wie 2,5 ließen mal zwei, mal drei ganze Zahlen in eine Klasse fallen
            step = step <= 1 ? 1 : step != Math.rint(step) ? RoundStep.atLeast(step * 1.01) : step;
        }
        double first = Math.floor(lo / step + 1e-9) * step;
        int n = (int) Math.max(1, Math.floor((hi - first) / step + 1e-9) + 1);
        return count(r, first, step, n, whole && step <= FINE ? (int) step : FINE, cancelled, rest);
    }

    /**
     * Zählt in {@code classes} gleich breite Klassen von {@code from} bis {@code to}; was außerhalb liegt, zählt zur ersten
     * oder letzten.
     */
    public static Summary of(Raster r, double from, double to, int classes) throws IOException {
        return count(r, from, (to - from) / classes, classes, 1, () -> false, null);
    }

    private static Summary count(Raster r, double first, double width, int classes, int fine, BooleanSupplier cancelled, DoubleConsumer progress)
            throws IOException {
        int n = Math.multiplyExact(classes, fine);
        double perClass = fine / width;
        Analysis a = r.getMetadata().getAnalysis();
        boolean angles = a != null && a.isAngle();
        ConcurrentLinkedQueue<Part> idle = new ConcurrentLinkedQueue<>();
        List<Part> parts = new ArrayList<>();
        boolean done = r.passShown(cancelled, progress, (x, y, v, c) -> {
            Part p = idle.poll();
            if (p == null) {
                p = new Part(n);
                synchronized (parts) {
                    parts.add(p);
                }
            }
            p.add(v, c, first, perClass, angles);
            idle.add(p);
        });
        return done ? new Summary((long) r.getWidth() * r.getHeight(), first, width, fine, new long[n], parts) : null;
    }

    /** Zellen mit einem Wert. */
    public long getValid() { return valid; }

    /** Zellen ohne Daten. */
    public long getEmpty() { return empty; }

    public double getMin() { return min; }

    public double getMax() { return max; }

    public double getMean() { return mean; }

    /** Standardabweichung der Grundgesamtheit. */
    public double getDeviation() { return deviation; }

    /** Bei Richtungen die mittlere, 0 bis 360; {@code NaN}, wenn es keine gibt. */
    public double getDirection() { return direction; }

    /** Bei Richtungen, wie einig sie sich sind: 1 = alle gleich, 0 = gleichmäßig verteilt. */
    public double getFocus() { return focus; }

    public int getClassCount() { return counts.length / fine; }

    public double getClassWidth() { return width; }

    /** Untere Grenze einer Klasse; der Wert selbst gehört dazu, die obere Grenze erst zur nächsten. */
    public double getLow(int i) { return first + i * width; }

    public long getCount(int i) {
        long s = 0;
        for (int k = i * fine; k < (i + 1) * fine; k++) {
            s += counts[k];
        }
        return s;
    }

    /** Der Wert, unter dem {@code percent} Prozent der Zellen liegen, auf 1/1000 der Klassenbreite genau. */
    public double percentile(double percent) {
        if (valid == 0) {
            return Double.NaN;
        }
        double rank = percent / 100 * (valid - 1);
        double part = width / fine;
        boolean whole = part == 1;
        long below = 0;
        for (int i = 0; i < counts.length; i++) {
            if (below + counts[i] > rank) {
                double v = first + part * (whole ? i : i + (rank - below + 0.5) / counts[i]);
                return Math.max(min, Math.min(max, v));
            }
            below += counts[i];
        }
        return max;
    }
}
