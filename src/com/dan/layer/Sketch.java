package com.dan.layer;

import java.util.stream.DoubleStream;

import com.dan.crs.CrsTransform;
import com.dan.crs.Geodesy;
import com.dan.raster.Crop;
import com.dan.raster.Outline;
import com.dan.raster.Profile;
import com.dan.raster.RasterLocation;

/**
 * Eine Strecke, eine Fläche oder ein Rechteck, in die Karte gezeichnet.
 * Gemerkt sind Koordinaten im System des Rasters, das beim Zeichnen das Maß
 * vorgab; sie bleiben am Ort, auch wenn später ein anderes es vorgibt.
 * Unveränderlich.
 */
public final class Sketch {

    public enum Kind {
        LINE("Strecke", 2), AREA("Fläche", 3), BOX("Rechteck", 2);

        private final String title;
        /** So viele Punkte sind wenigstens nötig. */
        private final int least;

        Kind(String title, int least) {
            this.title = title;
            this.least = least;
        }

        @Override
        public String toString() { return title; }
    }

    /** Stücke, in die eine Seite zerlegt wird, wenn ein anderes Koordinatensystem sie krümmt. */
    private static final int BENDS = 64;

    private final Kind kind;
    private final RasterLocation place;
    /** Abwechselnd x und y; beim Rechteck zwei gegenüberliegende Ecken. */
    private final double[] points;

    public Sketch(Kind kind, RasterLocation place, double... points) {
        this.kind = kind;
        this.place = place;
        this.points = points.clone();
    }

    public Kind getKind() { return kind; }

    /** Das Raster, in dessen System die Punkte stehen. */
    public RasterLocation getPlace() { return place; }

    public double[] getPoints() { return points.clone(); }

    public int size() { return points.length / 2; }

    public boolean isClosed() { return kind != Kind.LINE; }

    /** {@code true}: Es gibt genug Punkte, um etwas zu messen. */
    public boolean isMeasurable() {
        if (size() < kind.least) {
            return false;
        }
        return isClosed() ? getArea() > 0 : getLength() > 0;
    }

    /** {@code true}: Längen sind Meter, sonst Zellen. */
    public boolean isMetric() { return place.isMetric(); }

    /** Eckpunkte; beim Rechteck alle vier, sobald es zwei Punkte gibt. */
    public double[] getCorners() {
        if (kind != Kind.BOX || size() < 2) {
            return points.clone();
        }
        return new double[] {points[0], points[1], points[2], points[1], points[2], points[3], points[0], points[3]};
    }

    /** Länge der Strecke oder Umfang, in Metern. */
    public double getLength() {
        double[] c = getCorners();
        return c.length < 4 ? 0 : place.length(isClosed() && c.length > 4 ? DoubleStream.concat(DoubleStream.of(c), DoubleStream.of(c[0], c[1])).toArray() : c);
    }

    /** Länge einer Seite, ab 0; bei Flächen führt die letzte zum ersten Punkt zurück. */
    public double getSide(int i) {
        double[] c = getCorners();
        int j = (2 * i + 2) % c.length;
        return place.length(c[2 * i], c[2 * i + 1], c[j], c[j + 1]);
    }

    /** Zahl der Seiten. */
    public int getSides() {
        int n = getCorners().length / 2;
        return n < 2 ? 0 : isClosed() && n > 2 ? n : n - 1;
    }

    /** Fläche in Quadratmetern; 0 bei einer Strecke. */
    public double getArea() {
        double[] c = getCorners();
        return isClosed() && c.length >= 6 ? place.area(c) : 0;
    }

    /** Kürzeste Entfernung zwischen Anfang und Ende einer Strecke in Metern, {@code NaN}, wenn sie sich nicht bestimmen lässt. */
    public double getShortest() {
        int n = points.length;
        return n < 4 ? Double.NaN : place.isConvertible() ? Geodesy.shortest(place.getCrs(), points[0], points[1], points[n - 2], points[n - 1])
                : place.length(points[0], points[1], points[n - 2], points[n - 1]);
    }

    /** Richtung vom Anfang zum Ende einer Strecke, in Grad von Nord im Uhrzeigersinn; {@code NaN}, wenn sie sich nicht bestimmen lässt. */
    public double getDirection() {
        int n = points.length;
        if (n < 4 || !place.isMetric()) {
            return Double.NaN;
        }
        if (place.isConvertible()) {
            return Geodesy.direction(place.getCrs(), points[0], points[1], points[n - 2], points[n - 1]);
        }
        double a = Math.toDegrees(Math.atan2(points[n - 2] - points[0], points[n - 1] - points[1]));
        return a < 0 ? a + 360 : a;
    }

    /** {@code true}: Der Umriss überschneidet sich selbst, seine Fläche ist dann nicht eindeutig. */
    public boolean isCrossed() {
        double[] c = getCorners();
        return isClosed() && c.length >= 8 && new Outline(c).isCrossed();
    }

    // ------------------------------------------------------------------ In einem Raster

    /** Rechnet Koordinaten der Zeichnung in solche eines Rasters um. */
    private CrsTransform to(RasterLocation other) {
        if (place.isSameSystem(other)) {
            return null;
        }
        if (!place.isConvertible() || !other.isConvertible()) {
            throw new IllegalArgumentException("Die Messung lässt sich nicht in das Koordinatensystem dieser Ebene umrechnen");
        }
        return CrsTransform.between(place.getCrs(), other.getCrs(), points[0], points[1]);
    }

    /** Eckpunkte im System eines anderen Rasters; Seiten, die dort krumm wären, bekommen Zwischenpunkte. */
    private double[] corners(RasterLocation other) {
        double[] c = getCorners();
        CrsTransform t = to(other);
        if (t == null) {
            return c;
        }
        int n = c.length / 2;
        DoubleStream.Builder out = DoubleStream.builder();
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            for (int k = 0; k < BENDS; k++) {
                double f = (double) k / BENDS;
                double[] p = t.apply(c[2 * i] + (c[2 * j] - c[2 * i]) * f, c[2 * i + 1] + (c[2 * j + 1] - c[2 * i + 1]) * f);
                out.add(p[0]);
                out.add(p[1]);
            }
        }
        return out.build().toArray();
    }

    /** Der Umriss in Zellen eines Rasters. */
    public Outline outline(RasterLocation other) {
        double[] c = corners(other);
        for (int i = 0; i < c.length; i += 2) {
            double[] cell = other.toCell(c[i], c[i + 1]);
            if (!Double.isFinite(cell[0] + cell[1])) {
                throw new IllegalArgumentException("Die Messung liegt außerhalb des Koordinatensystems dieser Ebene");
            }
            c[i] = cell[0];
            c[i + 1] = cell[1];
        }
        return new Outline(c);
    }

    /** Der Zuschnitt eines Rasters auf diese Fläche. */
    public Crop crop(RasterLocation other) {
        return new Crop(other.getCrs() == null ? 0 : other.getCrs().getCode(), corners(other), kind == Kind.BOX);
    }

    /**
     * Dicht liegende Stellen entlang der Strecke.
     *
     * @param xy       Koordinaten im System der Zeichnung
     * @param cells    Spalte und Zeile im Raster, {@code NaN}, wo es keine gibt
     * @param distance Meter vom Anfang
     * @param corners  Nummern der Stellen, an denen der Weg abknickt
     */
    public record Way(double[] xy, double[] cells, double[] distance, int[] corners) { }

    /** Der Weg durch ein Raster, zwei Stellen je Zelle; ein sehr langer mit höchstens {@link Profile#MOST_POINTS}. */
    public Way way(RasterLocation other) {
        double[] c = getCorners();
        if (isClosed()) {
            c = DoubleStream.concat(DoubleStream.of(c), DoubleStream.of(c[0], c[1])).toArray();
        }
        int sides = c.length / 2 - 1;
        double[] length = new double[sides];
        double all = 0;
        for (int i = 0; i < sides; i++) {
            length[i] = place.length(c[2 * i], c[2 * i + 1], c[2 * i + 2], c[2 * i + 3]);
            all += length[i];
        }
        double cell = other.isMetric() ? Math.min(other.getCellWidth(), other.getCellHeight()) : 1;
        double step = Math.max(cell / 2, all / (Profile.MOST_POINTS - sides - 1));
        DoubleStream.Builder out = DoubleStream.builder();
        int[] corners = new int[sides - 1];
        int count = 0;
        for (int i = 0; i < sides; i++) {
            if (i > 0) {
                corners[i - 1] = count;
            }
            int n = (int) Math.max(1, Math.ceil(length[i] / step - 1e-9));
            for (int k = 0; k < n; k++) {
                out.add(c[2 * i] + (c[2 * i + 2] - c[2 * i]) * k / n);
                out.add(c[2 * i + 1] + (c[2 * i + 3] - c[2 * i + 1]) * k / n);
            }
            count += n;
        }
        out.add(c[2 * sides]);
        out.add(c[2 * sides + 1]);
        double[] xy = out.build().toArray();
        return new Way(xy, cells(xy, other), place.distances(xy), corners);
    }

    /** Spalte und Zeile in einem Raster zu Koordinaten im System der Zeichnung. */
    public double[] cells(double[] xy, RasterLocation other) {
        CrsTransform t = to(other);
        double[] cells = new double[xy.length];
        for (int i = 0; i < xy.length; i += 2) {
            double[] p = t == null ? new double[] {xy[i], xy[i + 1]} : t.apply(xy[i], xy[i + 1]);
            double[] q = other.toCell(p[0], p[1]);
            cells[i] = q[0];
            cells[i + 1] = q[1];
        }
        return cells;
    }
}
