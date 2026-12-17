package com.dan.raster;

import com.dan.crs.CrsTransform;

/**
 * Rechnet Spalten und Zeilen eines Rasters in die eines anderen um, auch über
 * verschiedene Koordinatensysteme hinweg. Genau gerechnet wird an den Knoten
 * eines Netzes, dazwischen linear; die Maschen sind so eng, dass der Fehler
 * unter {@link #ACCURACY} Zellen bleibt.
 */
final class CellMap {

    /** Größter Fehler in Zellen des Zielrasters. */
    private static final double ACCURACY = 2e-4;
    private static final int WIDEST = 256;

    private final RasterLocation from;
    private final RasterLocation to;
    private final CrsTransform transform;
    private final int spacing;

    /** @throws IllegalArgumentException mit dem Grund, wenn sich beide nicht aufeinander beziehen lassen */
    CellMap(RasterLocation from, RasterLocation to) {
        this.from = from;
        this.to = to;
        if (!from.isSameSystem(to)) {
            if (!from.isConvertible() || !to.isConvertible()) {
                throw new IllegalArgumentException("Die Koordinatensysteme lassen sich nicht ineinander umrechnen");
            }
            transform = from.to(to.getCrs());
        } else {
            transform = null;
        }
        int s = WIDEST;
        while (transform != null && s > 1 && error(s) > ACCURACY) {
            s /= 2;
        }
        spacing = s;
    }

    /** Spalte und Zeile im anderen Raster; {@code NaN}, wo es keine gibt. */
    double[] apply(double col, double row) {
        double[] p = from.toMap(col, row);
        if (transform != null) {
            p = transform.apply(p[0], p[1]);
        }
        return to.toCell(p[0], p[1]);
    }

    /** {@code true}: Ob eine Stelle noch in dieser oder schon in der nächsten Zelle liegt, entscheidet der Fehler des Netzes. */
    boolean isDoubtful(double at) {
        return transform != null && Math.abs(at - Math.rint(at)) < 2 * ACCURACY;
    }

    /** Größter Fehler in der Mitte einer Masche, an einer Auswahl von Stellen. */
    private double error(int s) {
        double worst = 0;
        int w = from.getWidth();
        int h = from.getHeight();
        for (int j = 0; j <= 8; j++) {
            for (int i = 0; i <= 8; i++) {
                double c = i / 8.0 * Math.max(0, w - s);
                double r = j / 8.0 * Math.max(0, h - s);
                double[] middle = apply(c + s / 2.0, r + s / 2.0);
                double[] side = apply(c + s / 2.0, r);
                double[] a = apply(c, r);
                double[] b = apply(c + s, r);
                double[] d = apply(c, r + s);
                double[] e = apply(c + s, r + s);
                for (int k = 0; k < 2; k++) {
                    double off = Math.max(Math.abs((a[k] + b[k] + d[k] + e[k]) / 4 - middle[k]), Math.abs((a[k] + b[k]) / 2 - side[k]));
                    worst = off > worst ? off : worst; // Stellen ohne Koordinate zählen nicht
                }
            }
        }
        return worst;
    }

    /** Zellen des anderen Rasters, die auf eine Zelle kommen, nach Spalten und nach Zeilen, in der Mitte des Rasters. */
    double[] density() {
        double c = from.getWidth() / 2.0;
        double r = from.getHeight() / 2.0;
        double[] a = apply(c - 0.5, r);
        double[] b = apply(c + 0.5, r);
        double[] d = apply(c, r - 0.5);
        double[] e = apply(c, r + 0.5);
        double x = Math.hypot(b[0] - a[0], e[0] - d[0]);
        double y = Math.hypot(b[1] - a[1], e[1] - d[1]);
        return Double.isFinite(x + y) ? new double[] {x, y} : new double[] {1, 1};
    }

    /** Netz über einem Ausschnitt. */
    Mesh mesh(int x, int y, int w, int h) {
        return new Mesh(x, y, w, h);
    }

    /** Die Knoten liegen auf Zellmitten. Aus mehreren Threads benutzbar. */
    final class Mesh {
        private final int x;
        private final int y;
        private final int nx;
        private final int ny;
        private final double[] cols;
        private final double[] rows;
        /** Drehung von Gitternord in Grad je Knoten, oder {@code null}. */
        private double[] turns;

        private Mesh(int x, int y, int w, int h) {
            this.x = x;
            this.y = y;
            nx = (w - 1) / spacing + 2;
            ny = (h - 1) / spacing + 2;
            cols = new double[nx * ny];
            rows = new double[nx * ny];
            for (int i = 0; i < cols.length; i++) {
                double[] p = apply(x + 0.5 + i % nx * spacing, y + 0.5 + i / nx * spacing);
                cols[i] = p[0];
                rows[i] = p[1];
            }
        }

        /** Kleinste und größte Spalte und Zeile: links, oben, rechts, unten; leer, wenn links größer ist als rechts. */
        double[] bounds() {
            double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
            for (int i = 0; i < cols.length; i++) {
                if (Double.isFinite(cols[i] + rows[i])) {
                    b[0] = Math.min(b[0], cols[i]);
                    b[1] = Math.min(b[1], rows[i]);
                    b[2] = Math.max(b[2], cols[i]);
                    b[3] = Math.max(b[3], rows[i]);
                }
            }
            return b;
        }

        /** Spalten und Zeilen für die Zellmitten einer Zeile des Ausschnitts. */
        void row(int r, double[] c, double[] z) {
            int j = r / spacing;
            double ty = (double) (r - j * spacing) / spacing;
            for (int i = 0; i * spacing < c.length; i++) {
                int at = j * nx + i;
                double c0 = cols[at] + (cols[at + nx] - cols[at]) * ty;
                double c1 = cols[at + 1] + (cols[at + nx + 1] - cols[at + 1]) * ty;
                double z0 = rows[at] + (rows[at + nx] - rows[at]) * ty;
                double z1 = rows[at + 1] + (rows[at + nx + 1] - rows[at + 1]) * ty;
                int first = i * spacing;
                int end = Math.min(c.length, first + spacing);
                if (Double.isFinite(c0 + c1 + z0 + z1)) {
                    for (int k = first; k < end; k++) {
                        double t = (double) (k - first) / spacing;
                        c[k] = c0 + (c1 - c0) * t;
                        z[k] = z0 + (z1 - z0) * t;
                    }
                } else {
                    for (int k = first; k < end; k++) { // am Rand dessen, was sich abbilden lässt
                        double[] p = apply(x + k + 0.5, y + r + 0.5);
                        c[k] = p[0];
                        z[k] = p[1];
                    }
                }
            }
        }

        /** Um wie viel Grad sich Richtungen gegen Gitternord ändern, für jede Zelle einer Zeile; alles 0 im selben System. */
        void turn(int r, double[] out) {
            if (transform == null) {
                java.util.Arrays.fill(out, 0);
                return;
            }
            synchronized (this) {
                if (turns == null) {
                    turns = new double[cols.length];
                    for (int i = 0; i < turns.length; i++) {
                        double[] here = from.toMap(x + 0.5 + i % nx * spacing, y + 0.5 + i / nx * spacing);
                        double[] there = to.toMap(cols[i], rows[i]);
                        turns[i] = to.getCrs().groundScale(there[0], there[1]).convergence() - from.getCrs().groundScale(here[0], here[1]).convergence();
                    }
                }
            }
            int j = r / spacing;
            double ty = (double) (r - j * spacing) / spacing;
            for (int k = 0; k < out.length; k++) {
                int at = j * nx + k / spacing;
                double tx = (double) (k % spacing) / spacing;
                double a = turns[at] + (turns[at + 1] - turns[at]) * tx;
                double b = turns[at + nx] + (turns[at + nx + 1] - turns[at + nx]) * tx;
                out[k] = a + (b - a) * ty;
            }
        }
    }
}
