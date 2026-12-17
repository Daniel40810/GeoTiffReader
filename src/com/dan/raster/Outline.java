package com.dan.raster;

import java.util.Arrays;

/**
 * Ein Umriss über einem Raster, gezählt in Spalten und Zeilen voller Auflösung.
 * Er beantwortet zwei Fragen: welche Zellen mit ihrer Mitte darin liegen und
 * welcher Teil einer Zelle darin liegt.
 */
public final class Outline {

    /** Eckpunkte, abwechselnd Spalte und Zeile; der letzte ist mit dem ersten verbunden. */
    private final double[] xy;
    private final int n;

    public Outline(double... xy) {
        if (xy.length < 6 || xy.length % 2 != 0) {
            throw new IllegalArgumentException("Ein Umriss braucht wenigstens drei Punkte");
        }
        this.xy = xy.clone();
        n = xy.length / 2;
    }

    public double[] getPoints() { return xy.clone(); }

    /** Links, oben, rechts, unten. */
    double[] bounds() {
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < n; i++) {
            b[0] = Math.min(b[0], xy[2 * i]);
            b[1] = Math.min(b[1], xy[2 * i + 1]);
            b[2] = Math.max(b[2], xy[2 * i]);
            b[3] = Math.max(b[3], xy[2 * i + 1]);
        }
        return b;
    }

    /** Spalte, Zeile, Breite und Höhe des Teils eines Rasters, dessen Zellmitten im umschließenden Rechteck liegen; leer bei Breite oder Höhe 0. */
    int[] centres(int width, int height) {
        double[] b = bounds();
        int x0 = first(b[0], width);
        int y0 = first(b[1], height);
        return new int[] {x0, y0, Math.max(0, first(b[2], width) - x0), Math.max(0, first(b[3], height) - y0)};
    }

    /** Die erste Zelle, deren Mitte nicht vor {@code edge} liegt; Rundungsfehler einer Umrechnung zählen nicht. */
    private static int first(double edge, int limit) {
        return (int) Math.max(0, Math.min(limit, Math.ceil(edge - 0.5 - 1e-6)));
    }

    /** Spalte, Zeile, Breite und Höhe des Teils eines Rasters, den der Umriss berühren kann. */
    int[] touched(int width, int height) {
        double[] b = bounds();
        int x0 = (int) Math.max(0, Math.min(width, Math.floor(b[0])));
        int y0 = (int) Math.max(0, Math.min(height, Math.floor(b[1])));
        int x1 = (int) Math.max(x0, Math.min(width, Math.ceil(b[2])));
        int y1 = (int) Math.max(y0, Math.min(height, Math.ceil(b[3])));
        return new int[] {x0, y0, x1 - x0, y1 - y0};
    }

    /** Leert in einer Zeile alle Zellen, deren Mitte außerhalb liegt; {@code out[from]} gehört zur Spalte {@code col}. */
    void mask(int row, int col, float[] out, int from, int count) {
        double y = row + 0.5;
        double[] cross = new double[8];
        int k = 0;
        for (int i = 0; i < n; i++) {
            int j = i + 1 == n ? 0 : i + 1;
            double ya = xy[2 * i + 1];
            double yb = xy[2 * j + 1];
            if (ya <= y != yb <= y) {
                if (k == cross.length) {
                    cross = Arrays.copyOf(cross, 2 * k);
                }
                cross[k++] = xy[2 * i] + (y - ya) / (yb - ya) * (xy[2 * j] - xy[2 * i]);
            }
        }
        Arrays.sort(cross, 0, k);
        int at = 0;
        for (int i = 0; i + 1 < k; i += 2) {
            int in = clip(Math.ceil(cross[i] - 0.5) - col, count);
            int end = clip(Math.ceil(cross[i + 1] - 0.5) - col, count);
            if (in > at) {
                Arrays.fill(out, from + at, from + in, Float.NaN);
            }
            at = Math.max(at, end);
        }
        if (at < count) {
            Arrays.fill(out, from + at, from + count, Float.NaN);
        }
    }

    private static int clip(double v, int count) {
        return (int) Math.max(0, Math.min(count, v));
    }

    /**
     * Welcher Teil jeder Zelle einer Zeile innerhalb liegt, 0 bis 1, genau gerechnet; {@code out[0]} gehört zur Spalte
     * {@code col}. Überschneidet sich der Umriss, zählt jeder umschlossene Teil einmal.
     */
    void coverage(int row, int col, double[] out) {
        int w = out.length;
        double[] sum = new double[w + 1];
        for (int i = 0; i < n; i++) {
            int j = i + 1 == n ? 0 : i + 1;
            double xa = xy[2 * i] - col;
            double ya = xy[2 * i + 1] - row;
            double xb = xy[2 * j] - col;
            double yb = xy[2 * j + 1] - row;
            if (ya == yb || Math.min(ya, yb) >= 1 || Math.max(ya, yb) <= 0) {
                continue;
            }
            double per = (xb - xa) / (yb - ya);
            double y0 = Math.max(0, Math.min(1, ya));
            double y1 = Math.max(0, Math.min(1, yb));
            edge(sum, w, xa + (y0 - ya) * per, y0, xa + (y1 - ya) * per, y1);
        }
        double all = 0;
        for (int i = 0; i < w; i++) {
            all += sum[i];
            double v = Math.abs(all);
            out[i] = v < 1e-12 ? 0 : Math.min(1, v);
        }
    }

    /** Trägt ein Stück einer Kante ein, das innerhalb der Zeile liegt; rechts davon wächst der Anteil um seine Höhe. */
    private static void edge(double[] sum, int w, double xa, double ya, double xb, double yb) {
        double dy = yb - ya;
        if (xa == xb || Math.max(xa, xb) <= 0 || Math.min(xa, xb) >= w) {
            piece(sum, w, xa, xb, dy);
            return;
        }
        // An jeder Zellgrenze teilen
        double at = xa;
        double per = dy / (xb - xa);
        boolean right = xb > xa;
        double from = right ? Math.max(0, Math.floor(xa) + 1) : Math.min(w, Math.ceil(xa) - 1);
        for (double x = from; right ? x < xb && x <= w : x > xb && x >= 0; x += right ? 1 : -1) {
            piece(sum, w, at, x, (x - at) * per);
            at = x;
        }
        piece(sum, w, at, xb, (xb - at) * per);
    }

    /** Ein Stück innerhalb einer Zelle oder ganz außerhalb. */
    private static void piece(double[] sum, int w, double xa, double xb, double dy) {
        double middle = (xa + xb) / 2;
        if (middle <= 0) {
            sum[0] += dy;
        } else if (middle < w) {
            int i = (int) middle;
            sum[i] += dy * (1 - (middle - i));
            sum[i + 1] += dy * (middle - i);
        }
    }

    /** {@code true}: Zwei Seiten kreuzen sich; dann ist nicht eindeutig, was innen liegt. */
    public boolean isCrossed() {
        for (int i = 0; i < n; i++) {
            for (int j = i + 2; j < n; j++) {
                if ((i > 0 || j < n - 1) && crosses(i, j)) {
                    return true;
                }
            }
        }
        return false;
    }

    private boolean crosses(int i, int j) {
        int a = 2 * i;
        int b = 2 * ((i + 1) % n);
        int c = 2 * j;
        int d = 2 * ((j + 1) % n);
        return side(a, b, c) * side(a, b, d) < 0 && side(c, d, a) * side(c, d, b) < 0;
    }

    private double side(int a, int b, int p) {
        return Math.signum((xy[b] - xy[a]) * (xy[p + 1] - xy[a + 1]) - (xy[b + 1] - xy[a + 1]) * (xy[p] - xy[a]));
    }
}
