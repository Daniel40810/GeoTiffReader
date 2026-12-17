package com.dan.crs;

/**
 * Was eine Koordinateneinheit am Boden bedeutet: die 2×2-Abbildung von
 * Koordinatenschritten auf Meter nach Osten und Norden. Damit stimmen
 * Entfernungen auch in Systemen, die stark verzerren – Web Mercator dehnt
 * Schleswig-Holstein auf das 1,7-Fache.
 *
 * @param east  Meter nach Osten je Schritt in x und in y
 * @param north Meter nach Norden je Schritt in x und in y
 */
public record GroundScale(double[] east, double[] north) {

    static GroundScale at(Crs crs, double x, double y) {
        Ellipsoid ell = crs.datum().ellipsoid;
        // Schrittweite rund 10 m am Boden: klein gegen die Krümmung, groß gegen die Rechengenauigkeit
        double h = crs.isGeographic() ? 1e-4 : 10 / crs.getMetresPerUnit();
        double[] c = crs.toRadians(x, y);
        double n = ell.primeVertical(c[1]) * Math.cos(c[1]);
        double m = ell.meridian(c[1]);
        double[] xa = crs.toRadians(x - h, y);
        double[] xb = crs.toRadians(x + h, y);
        double[] ya = crs.toRadians(x, y - h);
        double[] yb = crs.toRadians(x, y + h);
        return new GroundScale(
                new double[] {n * Projection.wrap(xb[0] - xa[0]) / (2 * h), n * Projection.wrap(yb[0] - ya[0]) / (2 * h)},
                new double[] {m * (xb[1] - xa[1]) / (2 * h), m * (yb[1] - ya[1]) / (2 * h)});
    }

    /** Meter je Einheit in x-Richtung. */
    public double alongX() { return Math.hypot(east[0], north[0]); }

    /** Meter je Einheit in y-Richtung. */
    public double alongY() { return Math.hypot(east[1], north[1]); }

    /** Quadratmeter am Boden je Flächeneinheit der Karte. */
    public double area() { return Math.abs(east[0] * north[1] - east[1] * north[0]); }

    /** Winkel vom geografischen Norden zur y-Achse in Grad, nach Osten positiv (Meridiankonvergenz). */
    public double convergence() { return Math.toDegrees(Math.atan2(east[1], north[1])); }

    public boolean isValid() {
        return Double.isFinite(alongX()) && Double.isFinite(alongY()) && alongX() > 0 && alongY() > 0;
    }
}
