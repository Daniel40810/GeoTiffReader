package com.dan.crs;

/**
 * Umrechnung von Koordinaten zwischen zwei Systemen. Wechselt dabei das
 * geodätische Bezugssystem, wird über WGS 84 mit den Parametern gerechnet,
 * die das EPSG-Register für die Gegend nennt; {@link #getAccuracy()} sagt, wie genau
 * das ist. Gitterdateien (BeTA2007, NADCON, OSTN15) werden nicht verwendet.
 */
public final class CrsTransform {

    private final Crs source;
    private final Crs target;
    /** Übergang der Quelle nach WGS 84 und des Ziels; {@code null}: keiner bekannt. */
    private final Datum.Shift forth;
    private final Datum.Shift back;
    private final boolean datumChange;

    private CrsTransform(Crs source, Crs target, Datum.Shift forth, Datum.Shift back, boolean datumChange) {
        this.source = source;
        this.target = target;
        this.forth = forth;
        this.back = back;
        this.datumChange = datumChange;
    }

    /**
     * @param x eine Koordinate im Quellsystem aus der Gegend, um die es geht; sie bestimmt die Parameter des Übergangs
     */
    public static CrsTransform between(Crs source, Crs target, double x, double y) {
        if (source.datum().sameAs(target.datum())) {
            return new CrsTransform(source, target, null, null, false);
        }
        double[] p = source.toLonLat(x, y);
        return new CrsTransform(source, target, source.datum().shiftAt(p[0], p[1]), target.datum().shiftAt(p[0], p[1]), true);
    }

    public Crs getSource() { return source; }
    public Crs getTarget() { return target; }

    /** {@code true}: Quelle und Ziel beruhen auf verschiedenen geodätischen Bezugssystemen. */
    public boolean isDatumChange() { return datumChange; }

    /** Genauigkeit des Wechsels des Bezugssystems in Metern; 0 ohne Wechsel, negativ: unbekannt. */
    public double getAccuracy() {
        if (!datumChange) {
            return 0;
        }
        return forth == null || back == null || forth.accuracy < 0 || back.accuracy < 0 ? -1 : forth.accuracy + back.accuracy;
    }

    /** Koordinate im Zielsystem; {@code NaN}, wo eine der Abbildungen nicht definiert ist. */
    public double[] apply(double x, double y) {
        double[] p = source.toRadians(x, y);
        if (forth != null || back != null) {
            Ellipsoid wgs84 = CrsRegistry.wgs84().datum().ellipsoid;
            double[] c = forth == null ? wgs84.toCartesian(p[0], p[1]) : forth.toWgs84(source.datum().ellipsoid, wgs84, p[0], p[1]);
            p = back == null ? wgs84.fromCartesian(c) : back.fromWgs84(target.datum().ellipsoid, wgs84, c);
        }
        return target.fromRadians(p[0], p[1]);
    }
}
