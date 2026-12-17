package com.dan.raster;

import java.io.IOException;
import java.util.Arrays;
import java.util.function.BooleanSupplier;

/**
 * Die Werte eines Rasters entlang eines Weges. Zwischen den Zellmitten wird
 * bilinear gerechnet, bei Klassen und Richtungen gilt die nächste Zelle.
 * Unveränderlich.
 */
public final class Profile {

    /** So viele Stellen hat ein Weg höchstens. */
    public static final int MOST_POINTS = 20_000;
    /** Größter Ausschnitt, der auf einmal gelesen wird. */
    private static final long PIECE_CELLS = 1 << 20;

    private final double[] distance;
    private final float[] values;
    private final double metres;
    private int lowest = -1;
    private int highest = -1;
    private final double mean;
    private double ascent;
    private double descent;
    private double surface;
    private double steepest;

    private Profile(double[] distance, float[] values, double metres) {
        this.distance = distance;
        this.values = values;
        this.metres = metres;
        double sum = 0;
        double covered = 0;
        for (int i = 0; i < values.length; i++) {
            float v = values[i];
            if (v != v) {
                continue;
            }
            lowest = lowest < 0 || v < values[lowest] ? i : lowest;
            highest = highest < 0 || v > values[highest] ? i : highest;
            if (i > 0 && values[i - 1] == values[i - 1]) {
                double d = distance[i] - distance[i - 1];
                double z = (double) v - values[i - 1];
                covered += d;
                sum += d * ((double) v + values[i - 1]) / 2;
                ascent += Math.max(0, z);
                descent += Math.max(0, -z);
                surface += Math.hypot(d, z * metres);
                if (d > 0 && Math.abs(z * metres / d) > Math.abs(steepest)) {
                    steepest = z * metres / d;
                }
            }
        }
        mean = covered > 0 ? sum / covered : lowest < 0 ? Double.NaN : values[lowest];
    }

    /**
     * Liest die Werte entlang eines Weges.
     *
     * @param cells    Stellen im Raster, abwechselnd Spalte und Zeile; außerhalb und bei {@code NaN} gibt es keinen Wert
     * @param distance Meter vom Anfang des Weges, je Stelle
     * @return {@code null}, wenn abgebrochen
     */
    public static Profile of(Raster raster, double[] cells, double[] distance, BooleanSupplier cancelled) throws IOException {
        float[] v = values(raster, cells, cancelled);
        return v == null ? null : new Profile(distance.clone(), v, raster.getMetadata().getMetresPerValue());
    }

    /** Die Werte an beliebigen Stellen; {@code null}, wenn abgebrochen. */
    static float[] values(Raster raster, double[] cells, BooleanSupplier cancelled) throws IOException {
        float[] out = new float[cells.length / 2];
        Arrays.fill(out, Float.NaN);
        for (int i = 0; i < out.length; i += 512) {
            if (cancelled.getAsBoolean()) {
                return null;
            }
            read(raster, cells, i, Math.min(out.length, i + 512), out);
        }
        return out;
    }

    private static void read(Raster raster, double[] cells, int from, int to, float[] out) throws IOException {
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        int w = raster.getWidth();
        int h = raster.getHeight();
        for (int i = from; i < to; i++) {
            double c = cells[2 * i];
            double r = cells[2 * i + 1];
            if (c >= 0 && r >= 0 && c <= w && r <= h) {
                b[0] = Math.min(b[0], c);
                b[1] = Math.min(b[1], r);
                b[2] = Math.max(b[2], c);
                b[3] = Math.max(b[3], r);
            }
        }
        if (b[0] > b[2]) {
            return;
        }
        int x = (int) Math.max(0, b[0] - 1);
        int y = (int) Math.max(0, b[1] - 1);
        int nx = (int) Math.min(w, b[2] + 2) - x;
        int ny = (int) Math.min(h, b[3] + 2) - y;
        if ((long) nx * ny > PIECE_CELLS && to - from > 1) {
            int middle = (from + to) / 2;
            read(raster, cells, from, middle, out);
            read(raster, cells, middle, to, out);
            return;
        }
        float[] v = new float[nx * ny];
        raster.readUpright(x, y, nx, ny, v);
        boolean smooth = raster.getMix() == Mix.MEAN;
        for (int i = from; i < to; i++) {
            double c = cells[2 * i];
            double r = cells[2 * i + 1];
            if (c >= 0 && r >= 0 && c <= w && r <= h) {
                out[i] = at(v, nx, ny, c - x, r - y, smooth);
            }
        }
    }

    /** Wert an einer Stelle; wo die Zelle selbst leer ist, gibt es keinen, leere Nachbarn zählen nicht mit. */
    private static float at(float[] v, int w, int h, double c, double r, boolean smooth) {
        float here = v[Math.min(h - 1, (int) r) * w + Math.min(w - 1, (int) c)];
        if (!smooth || here != here) {
            return here;
        }
        int i = (int) Math.floor(c - 0.5);
        int j = (int) Math.floor(r - 0.5);
        double fx = c - 0.5 - i;
        double fy = r - 0.5 - j;
        double sum = 0;
        double weight = 0;
        for (int k = 0; k < 4; k++) {
            int p = i + (k & 1);
            int q = j + (k >> 1);
            if (p >= 0 && q >= 0 && p < w && q < h && v[q * w + p] == v[q * w + p]) {
                double g = ((k & 1) == 0 ? 1 - fx : fx) * ((k >> 1) == 0 ? 1 - fy : fy);
                sum += g * v[q * w + p];
                weight += g;
            }
        }
        return weight > 0 ? (float) (sum / weight) : here;
    }

    // ------------------------------------------------------------------ Angaben

    public int size() { return values.length; }

    /** Meter vom Anfang des Weges. */
    public double getDistance(int i) { return distance[i]; }

    public float getValue(int i) { return values[i]; }

    /** Ganze Länge des Weges in Metern, waagerecht gemessen. */
    public double getLength() { return distance.length == 0 ? 0 : distance[distance.length - 1]; }

    public boolean isEmpty() { return lowest < 0; }

    /** Nummer der Stelle mit dem kleinsten Wert, oder −1. */
    public int getLowest() { return lowest; }

    public int getHighest() { return highest; }

    /** Mittelwert entlang des Weges. */
    public double getMean() { return mean; }

    /** Alle Anstiege zusammen, in der Einheit der Werte. */
    public double getAscent() { return ascent; }

    public double getDescent() { return descent; }

    /** {@code true}: Die Werte sind Längen; nur dann sagen Neigung und Weg über das Gelände etwas. */
    public boolean isHeight() { return metres == metres; }

    /** Länge des Weges über das Gelände in Metern. */
    public double getSurface() { return surface; }

    /** Größte Steigung, 1 = 45°, bergab negativ. */
    public double getSteepest() { return steepest; }

    /** Die Stelle, die einer Entfernung am nächsten liegt. */
    public int nearest(double d) {
        int i = Arrays.binarySearch(distance, d);
        if (i >= 0) {
            return i;
        }
        int next = -i - 1;
        return next == 0 ? 0 : next == distance.length || d - distance[next - 1] < distance[next] - d ? next - 1 : next;
    }
}
