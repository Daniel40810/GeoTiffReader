package com.dan.layer;

import com.dan.crs.Crs;
import com.dan.crs.CrsTransform;
import com.dan.raster.RasterLocation;

/**
 * Das gemeinsame Maß von Karte und 3D-Bild. Ein Raster gibt Nullpunkt,
 * Maßstab und Richtung vor; alle anderen liegen darin an ihrem richtigen Ort,
 * auch wenn ihre Dateien ein anderes Koordinatensystem benutzen.
 */
public final class SceneFrame {

    /** Länge der längeren Seite des Bezugsrasters im Modell. Der Wert ist frei gewählt und begrenzt nur die Rundungsfehler. */
    public static final float MODEL_SIZE = 256f;

    /** Höchstens so viele Längen des größeren Rasters dürfen zwei auseinanderliegen, um noch zusammen zu erscheinen. */
    private static final double NEAR = 5;

    private final RasterLocation reference;
    /** Modelleinheiten je Meter am Boden. */
    private final double scale;
    private final double a;
    private final double b;
    private final double c;
    private final double d;
    private final double det;

    public SceneFrame(RasterLocation reference) {
        this.reference = reference;
        scale = MODEL_SIZE / Math.max(reference.getGroundWidth(), reference.getGroundHeight());
        a = reference.getEastPerColumn() * scale;
        b = reference.getEastPerRow() * scale;
        c = reference.getNorthPerColumn() * scale;
        d = reference.getNorthPerRow() * scale;
        det = a * d - b * c;
    }

    public RasterLocation getReference() { return reference; }

    public double getUnitsPerMetre() { return scale; }

    /** Modell-X und Modell-Y zu Spalte und Zeile des Bezugsrasters. */
    private void fromReference(double col, double row, double[] out) {
        double x = col - reference.getWidth() / 2.0;
        double y = row - reference.getHeight() / 2.0;
        out[0] = x * a + y * b;
        out[1] = x * c + y * d;
    }

    private double[] toReference(double x, double y) {
        return new double[] {(x * d - y * b) / det + reference.getWidth() / 2.0, (y * a - x * c) / det + reference.getHeight() / 2.0};
    }

    /** Koordinate im System des Bezugsrasters zu einer Stelle im Modell. */
    public double[] toMap(double x, double y) {
        double[] cell = toReference(x, y);
        return reference.toMap(cell[0], cell[1]);
    }

    /** Stelle im Modell zu einer Koordinate im System des Bezugsrasters. */
    public double[] toModel(double mapX, double mapY) {
        double[] cell = reference.toCell(mapX, mapY);
        double[] out = new double[2];
        fromReference(cell[0], cell[1], out);
        return out;
    }

    /**
     * Winkel vom Oben des Modells zu geografisch Nord an dieser Stelle, im Uhrzeigersinn, in Grad. In UTM sind es höchstens
     * wenige Grad, in polaren Systemen kann Norden überall liegen. 0, wenn das System unbekannt ist.
     */
    public double northAngle(double x, double y) {
        Crs crs = reference.getCrs();
        if (crs == null || !crs.isComputable()) {
            return 0;
        }
        double[] here = toMap(x, y);
        double[] ll = crs.toLonLat(here[0], here[1]);
        double[] north = crs.fromLonLat(ll[0], ll[1] + 1e-4);
        double[] up = toModel(north[0], north[1]);
        double angle = Math.toDegrees(Math.atan2(up[0] - x, up[1] - y));
        return Double.isFinite(angle) ? angle : 0;
    }

    // ------------------------------------------------------------------ Andere Raster

    /** Wo die Zellen eines Rasters im Modell liegen. Aus mehreren Threads benutzbar. */
    public final class Placement {
        private final RasterLocation place;
        private final boolean same;
        private final CrsTransform forth;
        private final CrsTransform back;
        /** {@code false}: Der Ort im Bezugssystem ist nicht zu berechnen. */
        private final boolean known;

        private Placement(RasterLocation place) {
            this.place = place;
            same = place == reference;
            boolean convert = !same && !place.isSameSystem(reference);
            known = !convert || comparable(place, reference);
            convert &= known;
            forth = convert ? place.to(reference.getCrs()) : null;
            back = convert ? reference.to(place.getCrs()) : null;
        }

        public RasterLocation getLocation() { return place; }

        public SceneFrame getFrame() { return SceneFrame.this; }

        /** Modell-X und Modell-Y zu Spalte und Zeile; {@code NaN}, wenn der Ort im Bezugssystem keine Koordinate hat. */
        public void model(double col, double row, double[] out) {
            if (!known) {
                out[0] = Double.NaN;
                out[1] = Double.NaN;
                return;
            }
            if (same) {
                fromReference(col, row, out);
                return;
            }
            double[] p = place.toMap(col, row);
            if (forth != null) {
                p = forth.apply(p[0], p[1]);
            }
            double[] cell = reference.toCell(p[0], p[1]);
            fromReference(cell[0], cell[1], out);
        }

        /** Spalte und Zeile zu einer Stelle im Modell. */
        public double[] cell(double x, double y) {
            double[] cell = toReference(x, y);
            if (same) {
                return cell;
            }
            if (!known) {
                return new double[] {Double.NaN, Double.NaN};
            }
            double[] p = reference.toMap(cell[0], cell[1]);
            if (back != null) {
                p = back.apply(p[0], p[1]);
            }
            return place.toCell(p[0], p[1]);
        }
    }

    public Placement place(RasterLocation other) {
        return new Placement(other);
    }

    // ------------------------------------------------------------------ Was zusammen passt

    private static boolean comparable(RasterLocation p, RasterLocation q) {
        return p.isConvertible() && q.isConvertible();
    }

    /**
     * Warum zwei Ebenen nicht zusammen in ein Bild passen, oder {@code null}, wenn sie es tun. Beide müssen eine Lage
     * haben und dürfen nicht zu weit auseinanderliegen. Zwei Fassungen desselben Rasters passen immer.
     */
    public static String conflict(Layer p, Layer q) {
        return conflict(p.getRaster().getMetadata().getLocation(), q.getRaster().getMetadata().getLocation());
    }

    static String conflict(RasterLocation pl, RasterLocation ql) {
        if (pl.isSameAs(ql)) {
            return null;
        }
        if (!pl.isMetric() || !ql.isMetric()) {
            return "nicht beide eine Lage haben";
        }
        if (!pl.isSameSystem(ql) && !comparable(pl, ql)) {
            return "sich ihre Koordinatensysteme nicht ineinander umrechnen lassen";
        }
        SceneFrame f = new SceneFrame(pl);
        Placement other = f.place(ql);
        double x0 = Double.MAX_VALUE;
        double y0 = Double.MAX_VALUE;
        double x1 = -Double.MAX_VALUE;
        double y1 = -Double.MAX_VALUE;
        double[] at = new double[2];
        for (int i = 0; i < 4; i++) {
            other.model((i & 1) * (double) ql.getWidth(), (i >> 1) * (double) ql.getHeight(), at);
            if (!Double.isFinite(at[0] + at[1])) {
                return "sie zu weit auseinanderliegen";
            }
            x0 = Math.min(x0, at[0]);
            x1 = Math.max(x1, at[0]);
            y0 = Math.min(y0, at[1]);
            y1 = Math.max(y1, at[1]);
        }
        double w = pl.getGroundWidth() * f.scale / 2;
        double h = pl.getGroundHeight() * f.scale / 2;
        double gap = Math.max(Math.max(x0 - w, -w - x1), Math.max(y0 - h, -h - y1));
        return gap > NEAR * Math.max(MODEL_SIZE, Math.max(x1 - x0, y1 - y0)) ? "sie zu weit auseinanderliegen" : null;
    }
}
