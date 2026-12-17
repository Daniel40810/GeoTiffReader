package com.dan.crs;

/**
 * Längen und Flächen auf dem Ellipsoid für Linien und Umrisse, die in einer
 * Karte gezeichnet sind. Gemessen wird, was gezeichnet ist: Zwischen zwei
 * Punkten gilt die in der Karte gerade Linie, auch wo der kürzeste Weg über die
 * Erde ein anderer wäre ({@link #shortest}). Das Ergebnis hängt dadurch nicht
 * davon ab, wie stark die Karte verzerrt.
 */
public final class Geodesy {

    /** So lang ist ein Stück höchstens, das als gerade gilt, in Metern. */
    private static final double PIECE = 1000;
    private static final int LEAST_PIECES = 8;
    private static final int MOST_PIECES = 20_000;

    private Geodesy() { }

    /** Länge des Linienzugs in Metern; {@code xy} sind Koordinaten im System {@code crs}, abwechselnd x und y. */
    public static double length(Crs crs, double... xy) {
        double sum = 0;
        for (int i = 2; i < xy.length; i += 2) {
            sum += along(crs, xy[i - 2], xy[i - 1], xy[i], xy[i + 1], LEAST_PIECES);
        }
        return sum;
    }

    /**
     * Entfernung jedes Punktes vom ersten, entlang des Linienzugs, in Metern. Gedacht für dicht liegende Punkte: Was unter
     * einem Kilometer ist, gilt als gerade.
     */
    public static double[] distances(Crs crs, double... xy) {
        double[] out = new double[xy.length / 2];
        for (int i = 1; i < out.length; i++) {
            out[i] = out[i - 1] + along(crs, xy[2 * i - 2], xy[2 * i - 1], xy[2 * i], xy[2 * i + 1], 1);
        }
        return out;
    }

    /** Länge der in der Karte geraden Linie zwischen zwei Punkten. */
    private static double along(Crs crs, double x0, double y0, double x1, double y1, int least) {
        Ellipsoid e = crs.datum().ellipsoid;
        double[] from = cartesian(crs, e, x0, y0);
        int n = Math.max(least, pieces(distance(from, cartesian(crs, e, x1, y1))));
        double sum = 0;
        for (int k = 1; k <= n; k++) {
            double t = (double) k / n;
            double[] to = cartesian(crs, e, x0 + (x1 - x0) * t, y0 + (y1 - y0) * t);
            double chord = distance(from, to);
            sum += chord + chord * chord * chord / (24 * e.a() * e.a()); // der Bogen über der Sehne
            from = to;
        }
        return sum;
    }

    private static int pieces(double chord) {
        return chord == chord ? (int) Math.max(1, Math.min(MOST_PIECES, Math.ceil(chord / PIECE))) : 1;
    }

    private static double[] cartesian(Crs crs, Ellipsoid e, double x, double y) {
        double[] p = crs.toRadians(x, y);
        return e.toCartesian(p[0], p[1]);
    }

    private static double distance(double[] p, double[] q) {
        return Math.sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1]) + (p[2] - q[2]) * (p[2] - q[2]));
    }

    /**
     * Fläche innerhalb eines Umrisses in Quadratmetern, immer positiv; die letzte Seite führt zum ersten Punkt zurück.
     * Überschneidet sich der Umriss, heben sich Teile mit verschiedenem Umlaufsinn auf.
     */
    public static double area(Crs crs, double... xy) {
        Ellipsoid e = crs.datum().ellipsoid;
        int n = xy.length / 2;
        if (n < 3) {
            return 0;
        }
        // Die Fläche zwischen Äquator und einem Stück des Umrisses ist das Integral der authalischen Breite über die Länge.
        // Gezählt wird von der Breite des ersten Punktes aus, sonst gingen kleine Flächen in großen Zahlen unter
        double base = e.authalic(crs.toRadians(xy[0], xy[1])[1]);
        double sum = 0;
        double turn = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double x0 = xy[2 * i];
            double y0 = xy[2 * i + 1];
            double dx = xy[2 * j] - x0;
            double dy = xy[2 * j + 1] - y0;
            int parts = Math.max(LEAST_PIECES, pieces(distance(cartesian(crs, e, x0, y0), cartesian(crs, e, x0 + dx, y0 + dy))));
            double[] a = crs.toRadians(x0, y0);
            double qa = e.authalic(a[1]) - base;
            for (int k = 1; k <= parts; k++) {
                double[] m = crs.toRadians(x0 + dx * (k - 0.5) / parts, y0 + dy * (k - 0.5) / parts);
                double[] b = crs.toRadians(x0 + dx * k / parts, y0 + dy * k / parts);
                double qm = e.authalic(m[1]) - base;
                double qb = e.authalic(b[1]) - base;
                double lm = Projection.wrap(m[0] - a[0]);
                double lb = lm + Projection.wrap(b[0] - m[0]);
                // Simpson: Breite und Länge als Parabeln über dem Stück
                sum += (qa * (4 * lm - lb) + 4 * qm * lb + qb * (3 * lb - 4 * lm)) / 6;
                turn += lb;
                a = b;
                qa = qb;
            }
        }
        if (Math.abs(turn) > Math.PI) {
            // Der Umriss läuft einmal um einen Pol: Es zählt die Seite, auf der er liegt
            double pole = e.authalic(Math.copySign(Math.PI / 2, base)) - base;
            sum = Math.abs(turn) * Math.abs(pole) - Math.abs(sum) * Math.signum(sum * turn * pole);
        }
        return Math.abs(sum) * e.a() * e.a() / 2;
    }

    /**
     * Kürzeste Entfernung zweier Punkte über das Ellipsoid in Metern; {@code NaN}, wenn einer keine Lage hat oder sie sich
     * fast genau gegenüberliegen.
     */
    public static double shortest(Crs crs, double x0, double y0, double x1, double y1) {
        return inverse(crs, x0, y0, x1, y1)[0];
    }

    /** Richtung, in der der kürzeste Weg beginnt, in Grad von geografisch Nord im Uhrzeigersinn; {@code NaN} wie bei {@link #shortest}. */
    public static double direction(Crs crs, double x0, double y0, double x1, double y1) {
        return inverse(crs, x0, y0, x1, y1)[1];
    }

    /** Entfernung und Richtung nach Vincenty. */
    private static double[] inverse(Crs crs, double x0, double y0, double x1, double y1) {
        Ellipsoid ell = crs.datum().ellipsoid;
        double[] p = crs.toRadians(x0, y0);
        double[] q = crs.toRadians(x1, y1);
        double f = ell.f();
        double b = ell.a() * (1 - f);
        double u1 = Math.atan((1 - f) * Math.tan(p[1]));
        double u2 = Math.atan((1 - f) * Math.tan(q[1]));
        double l = Projection.wrap(q[0] - p[0]);
        double su1 = Math.sin(u1);
        double cu1 = Math.cos(u1);
        double su2 = Math.sin(u2);
        double cu2 = Math.cos(u2);
        double lambda = l;
        for (int i = 0; i < 200; i++) {
            double sl = Math.sin(lambda);
            double cl = Math.cos(lambda);
            double ss = Math.hypot(cu2 * sl, cu1 * su2 - su1 * cu2 * cl);
            if (ss == 0) {
                return new double[] {0, Double.NaN};
            }
            double cs = su1 * su2 + cu1 * cu2 * cl;
            double sigma = Math.atan2(ss, cs);
            double sa = cu1 * cu2 * sl / ss;
            double c2a = 1 - sa * sa;
            double c2m = c2a < 1e-15 ? 0 : cs - 2 * su1 * su2 / c2a;
            double c = f / 16 * c2a * (4 + f * (4 - 3 * c2a));
            double next = l + (1 - c) * f * sa * (sigma + c * ss * (c2m + c * cs * (2 * c2m * c2m - 1)));
            if (!(Math.abs(next) <= Math.PI)) {
                return new double[] {Double.NaN, Double.NaN};
            }
            boolean done = Math.abs(next - lambda) < 1e-13;
            lambda = next;
            if (done) {
                double k2 = c2a * (ell.a() * ell.a() - b * b) / (b * b);
                double ka = 1 + k2 / 16384 * (4096 + k2 * (-768 + k2 * (320 - 175 * k2)));
                double kb = k2 / 1024 * (256 + k2 * (-128 + k2 * (74 - 47 * k2)));
                double ds = kb * ss * (c2m + kb / 4 * (cs * (2 * c2m * c2m - 1) - kb / 6 * c2m * (4 * ss * ss - 3) * (4 * c2m * c2m - 3)));
                double azimuth = Math.toDegrees(Math.atan2(cu2 * Math.sin(lambda), cu1 * su2 - su1 * cu2 * Math.cos(lambda)));
                return new double[] {b * ka * (sigma - ds), azimuth < 0 ? azimuth + 360 : azimuth};
            }
        }
        return new double[] {Double.NaN, Double.NaN};
    }
}
