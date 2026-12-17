package com.dan.raster;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.crs.CrsTransform;
import com.dan.crs.GroundScale;
import com.dan.geotiff.GeoReference;

/**
 * Lage eines Rasters: wo jede Zelle auf der Erde liegt und wie groß sie am
 * Boden ist. Gezählt wird in Zellen voller Auflösung nach dem Drehen auf
 * „Norden oben“. Unveränderlich.
 */
public final class RasterLocation {

    /** Woher die Einheit der Koordinaten bekannt ist. */
    public enum Basis {
        /** Das Koordinatensystem steht fest. */
        KNOWN,
        /** Kein Koordinatensystem angegeben, aus den Zahlen geschlossen. */
        ASSUMED,
        /** Das Raster hat keine Lage; die Zellen gelten als quadratisch. */
        NONE
    }

    private final int width;
    private final int height;
    /** x = t[0] + Spalte·t[1] + Zeile·t[2]; y = t[3] + Spalte·t[4] + Zeile·t[5], an der Zellecke. */
    private final double[] transform;
    private final Crs crs;
    private final Basis basis;
    /** Meter nach Osten und Norden je Spalte und je Zeile: {Ost/Spalte, Ost/Zeile, Nord/Spalte, Nord/Zeile}. */
    private final double[] ground;

    private RasterLocation(int width, int height, double[] transform, Crs crs, Basis basis, double[] ground) {
        this.width = width;
        this.height = height;
        this.transform = transform;
        this.crs = crs;
        this.basis = basis;
        this.ground = ground;
    }

    /**
     * @param width Spalten des Rasters
     * @param flipX die Spalten werden von rechts nach links gezeigt
     */
    static RasterLocation of(GeoReference geo, int width, int height, boolean flipX, boolean flipY) {
        double[] t = geo.getTransform();
        if (t == null) {
            return new RasterLocation(width, height, new double[] {0, 1, 0, height, 0, -1}, null, Basis.NONE, new double[] {1, 0, 0, -1});
        }
        if (flipX) {
            t = new double[] {t[0] + width * t[1], -t[1], t[2], t[3] + width * t[4], -t[4], t[5]};
        }
        if (flipY) {
            t = new double[] {t[0] + height * t[2], t[1], -t[2], t[3] + height * t[5], t[4], -t[5]};
        }

        Crs crs = geo.getCrs();
        Basis basis = Basis.KNOWN;
        if (crs == null) {
            basis = Basis.ASSUMED;
            crs = looksLikeDegrees(t, width, height) ? CrsRegistry.wgs84() : null;
        }
        return new RasterLocation(width, height, t, crs, basis, ground(t, width / 2.0, height / 2.0, crs));
    }

    /** Alle Ecken im Bereich von Länge und Breite und Zellen kleiner als ein Grad: dann sind es wohl Grad. */
    private static boolean looksLikeDegrees(double[] t, int w, int h) {
        for (int i = 0; i < 4; i++) {
            double c = (i & 1) * (double) w;
            double r = (i >> 1) * (double) h;
            double x = t[0] + c * t[1] + r * t[2];
            double y = t[3] + c * t[4] + r * t[5];
            if (x < -181 || x > 361 || y < -91 || y > 91) {
                return false;
            }
        }
        return Math.hypot(t[1], t[4]) < 1 && Math.hypot(t[2], t[5]) < 1;
    }

    /** Meter am Boden je Spalte und Zeile an einer Stelle des Rasters. */
    private static double[] ground(double[] t, double col, double row, Crs crs) {
        double unit = crs == null ? 1 : crs.getMetresPerUnit();
        double[] plain = {t[1] * unit, t[2] * unit, t[4] * unit, t[5] * unit};
        if (crs == null || !crs.isComputable()) {
            return plain;
        }
        double x = t[0] + col * t[1] + row * t[2];
        double y = t[3] + col * t[4] + row * t[5];
        GroundScale s = crs.groundScale(x, y);
        if (!s.isValid()) {
            return plain;
        }
        // Längen nach dem Bodenmaß, Richtungen nach dem Gitter der Karte: „Norden oben“ heißt hier Gitternord
        double sx = s.alongX();
        double sy = s.alongY();
        return new double[] {t[1] * sx, t[2] * sx, t[4] * sy, t[5] * sy};
    }

    /** {@code true}: Beide Raster haben dieselben Zellen am selben Ort, etwa zwei Bänder einer Datei. */
    public boolean isSameAs(RasterLocation o) {
        return o == this || width == o.width && height == o.height && java.util.Arrays.equals(transform, o.transform) && basis == o.basis
                && (crs == o.crs || crs != null && o.crs != null && crs.getCode() > 0 && crs.getCode() == o.crs.getCode());
    }

    public int getWidth() { return width; }

    public int getHeight() { return height; }

    /** Das Koordinatensystem, auch ein angenommenes; {@code null}, wenn unbekannt. */
    public Crs getCrs() { return crs; }

    public Basis getBasis() { return basis; }

    /** {@code true}: Es gibt Koordinaten, die sich in andere Systeme umrechnen lassen. */
    public boolean isConvertible() { return crs != null && crs.isComputable(); }

    /** {@code true}: Entfernungen sind in Metern bekannt (oder begründet angenommen). */
    public boolean isMetric() { return basis != Basis.NONE; }

    /** Koordinate zu Spalte und Zeile; (0, 0) ist die äußere Ecke der ersten Zelle, (0,5; 0,5) ihre Mitte. */
    public double[] toMap(double col, double row) {
        return new double[] {transform[0] + col * transform[1] + row * transform[2], transform[3] + col * transform[4] + row * transform[5]};
    }

    /** Spalte und Zeile zu einer Koordinate (Umkehrung von {@link #toMap}). */
    public double[] toCell(double x, double y) {
        double det = transform[1] * transform[5] - transform[2] * transform[4];
        double dx = x - transform[0];
        double dy = y - transform[3];
        return new double[] {(dx * transform[5] - dy * transform[2]) / det, (dy * transform[1] - dx * transform[4]) / det};
    }

    /** Meter nach Osten (Gitterrichtung x) je Schritt um eine Spalte und um eine Zeile, in der Mitte des Rasters. */
    public double getEastPerColumn() { return ground[0]; }
    public double getEastPerRow() { return ground[1]; }
    /** Meter nach Norden (Gitterrichtung y) je Schritt um eine Spalte und um eine Zeile. */
    public double getNorthPerColumn() { return ground[2]; }
    public double getNorthPerRow() { return ground[3]; }

    /**
     * Wie {@link #getEastPerColumn} und die drei folgenden, aber an einer beliebigen Stelle: Ost je Spalte, Ost je Zeile,
     * Nord je Spalte, Nord je Zeile.
     */
    public double[] groundAt(double col, double row) {
        return basis == Basis.NONE ? ground.clone() : ground(transform, col, row, crs);
    }

    /** Breite einer Zelle am Boden in Metern. */
    public double getCellWidth() { return Math.hypot(ground[0], ground[2]); }

    /** Höhe einer Zelle am Boden in Metern. */
    public double getCellHeight() { return Math.hypot(ground[1], ground[3]); }

    /** Länge der oberen Kante am Boden in Metern, mit dem Maß in der Mitte des Rasters. */
    public double getGroundWidth() { return getCellWidth() * width; }

    public double getGroundHeight() { return getCellHeight() * height; }

    /** Umschließendes Rechteck: minX, minY, maxX, maxY. */
    public double[] getExtent() {
        double[] e = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < 4; i++) {
            double[] p = toMap((i & 1) * (double) width, (i >> 1) * (double) height);
            e[0] = Math.min(e[0], p[0]);
            e[1] = Math.min(e[1], p[1]);
            e[2] = Math.max(e[2], p[0]);
            e[3] = Math.max(e[3], p[1]);
        }
        return e;
    }

    /** Umrechnung von Koordinaten des Rasters in ein anderes System, mit den Datumsparametern für seine Mitte. */
    public CrsTransform to(Crs target) {
        double[] c = toMap(width / 2.0, height / 2.0);
        return CrsTransform.between(crs, target, c[0], c[1]);
    }

    /** Mitte des Rasters als Länge und Breite in WGS 84 oder {@code null}. */
    public double[] getCentreWgs84() {
        if (!isConvertible()) {
            return null;
        }
        double[] c = toMap(width / 2.0, height / 2.0);
        double[] p = to(CrsRegistry.wgs84()).apply(c[0], c[1]);
        return Double.isFinite(p[0]) && Double.isFinite(p[1]) ? p : null;
    }
}
