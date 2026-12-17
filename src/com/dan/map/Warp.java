package com.dan.map;

import com.dan.layer.SceneFrame;

/**
 * Rechnet Bildpunkte eines Kartenausschnitts in Spalten und Zeilen eines
 * Rasters um. Genau gerechnet wird an den Knoten eines Gitters alle 16
 * Bildpunkte, dazwischen linear; bei Rastern im System der Karte ist auch das
 * genau.
 */
final class Warp {

    private static final int SPACING = 16;

    private final int nx;
    private final int ny;
    private final double[] cols;
    private final double[] rows;
    private final boolean complete;

    Warp(MapRenderer.Region r, SceneFrame.Placement place) {
        nx = r.width() / SPACING + 2;
        ny = r.height() / SPACING + 2;
        cols = new double[nx * ny];
        rows = new double[nx * ny];
        boolean all = true;
        for (int j = 0; j < ny; j++) {
            for (int i = 0; i < nx; i++) {
                double[] c = place.cell(r.left() + i * SPACING * r.step(), r.top() - j * SPACING * r.step());
                cols[j * nx + i] = c[0];
                rows[j * nx + i] = c[1];
                all &= Double.isFinite(c[0] + c[1]);
            }
        }
        complete = all;
    }

    /** Der Teil des Rasters, der im Bild liegen kann: links, oben, rechts, unten; {@code null}, wenn keiner. */
    double[] bounds(int width, int height) {
        double[] b = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < cols.length; i++) {
            if (Double.isFinite(cols[i] + rows[i])) {
                b[0] = Math.min(b[0], cols[i]);
                b[1] = Math.min(b[1], rows[i]);
                b[2] = Math.max(b[2], cols[i]);
                b[3] = Math.max(b[3], rows[i]);
            }
        }
        b[0] = Math.max(0, b[0]);
        b[1] = Math.max(0, b[1]);
        b[2] = Math.min(width, b[2]);
        b[3] = Math.min(height, b[3]);
        return b[0] < b[2] && b[1] < b[3] ? b : null;
    }

    /** Wie viele Zellen im Mittel auf einen Bildpunkt kommen, nach Spalten und nach Zeilen. */
    double cellsPerPixelX() {
        return perPixel(cols);
    }

    double cellsPerPixelY() {
        return perPixel(rows);
    }

    private double perPixel(double[] v) {
        double least = Double.MAX_VALUE;
        // Gedreht zählen beide Richtungen; maßgeblich ist die Stelle, an der die Zellen am größten erscheinen
        for (int j = 0; j + 1 < ny; j++) {
            for (int i = 0; i + 1 < nx; i++) {
                int at = j * nx + i;
                double d = Math.hypot(v[at + 1] - v[at], v[at + nx] - v[at]);
                if (d < least) {
                    least = d;
                }
            }
        }
        return least == Double.MAX_VALUE ? 1 : Math.max(1e-9, least / SPACING);
    }

    /** Spalte und Zeile für jeden Bildpunkt einer Bildzeile; {@code NaN}, wo es keine gibt. {@code false}: in der ganzen Zeile keine. */
    boolean row(int y, double[] c, double[] r) {
        double fy = (y + 0.5) / SPACING;
        int j = (int) fy;
        double ty = fy - j;
        boolean any = complete;
        for (int i = 0; i * SPACING < c.length; i++) {
            int at = j * nx + i;
            double c0 = cols[at] + (cols[at + nx] - cols[at]) * ty;
            double c1 = cols[at + 1] + (cols[at + nx + 1] - cols[at + 1]) * ty;
            double r0 = rows[at] + (rows[at + nx] - rows[at]) * ty;
            double r1 = rows[at + 1] + (rows[at + nx + 1] - rows[at + 1]) * ty;
            any |= Double.isFinite(c0 + c1 + r0 + r1);
            double dc = (c1 - c0) / SPACING;
            double dr = (r1 - r0) / SPACING;
            int from = i * SPACING;
            int to = Math.min(c.length, from + SPACING);
            for (int x = from; x < to; x++) {
                c[x] = c0 + (x - from + 0.5) * dc;
                r[x] = r0 + (x - from + 0.5) * dr;
            }
        }
        return any;
    }
}
