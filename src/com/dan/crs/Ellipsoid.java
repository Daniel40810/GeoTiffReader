package com.dan.crs;

/**
 * Erdellipsoid mit den Hilfsbreiten, aus denen sich die Kartenprojektionen
 * zusammensetzen. Alle Winkel im Bogenmaß.
 *
 * @param a große Halbachse in Metern
 * @param f Abplattung, 0 für eine Kugel
 */
record Ellipsoid(double a, double f) {

    static Ellipsoid ofInverseFlattening(double a, double rf) {
        return new Ellipsoid(a, rf == 0 ? 0 : 1 / rf);
    }

    double e2() { return f * (2 - f); }

    double e() { return Math.sqrt(e2()); }

    /** Isometrische Breite: die Ordinate der Mercator-Projektion für den Radius 1. */
    double isometric(double phi) {
        double e = e();
        double s = Math.sin(phi);
        return asinh(Math.tan(phi)) - e * atanh(e * s);
    }

    /** Breite zur isometrischen Breite (Newton-Verfahren nach Karney, auch am Pol stabil). */
    double fromIsometric(double psi) {
        if (Math.abs(psi) > 300) {
            return Math.copySign(Math.PI / 2, psi);
        }
        double e2 = e2();
        double e = Math.sqrt(e2);
        double want = Math.sinh(psi);
        double t = want / Math.sqrt(1 - e2);
        if (Math.abs(want) < 10) {
            t = want;
        }
        for (int i = 0; i < 12; i++) {
            double r = Math.hypot(1, t);
            double sigma = Math.sinh(e * atanh(e * t / r));
            double ti = t * Math.hypot(1, sigma) - sigma * r;
            double d = (want - ti) / Math.hypot(1, ti) * (1 + (1 - e2) * t * t) / ((1 - e2) * r);
            t += d;
            if (Math.abs(d) <= 1e-15 * Math.max(1, Math.abs(t))) {
                break;
            }
        }
        return Math.atan(t);
    }

    /** Halbmesser des Breitenkreises geteilt durch a. */
    double parallel(double phi) {
        double s = Math.sin(phi);
        return Math.cos(phi) / Math.sqrt(1 - e2() * s * s);
    }

    /** Querkrümmungsradius. */
    double primeVertical(double phi) {
        double s = Math.sin(phi);
        return a / Math.sqrt(1 - e2() * s * s);
    }

    /** Meridiankrümmungsradius. */
    double meridian(double phi) {
        double s = Math.sin(phi);
        double w = 1 - e2() * s * s;
        return a * (1 - e2()) / (w * Math.sqrt(w));
    }

    /** Maß der Fläche zwischen Äquator und Breite, Grundlage der flächentreuen Abbildungen. */
    double authalic(double phi) {
        double s = Math.sin(phi);
        double e = e();
        if (e < 1e-9) {
            return 2 * s;
        }
        return (1 - e * e) * (s / (1 - e * e * s * s) + atanh(e * s) / e);
    }

    double fromAuthalic(double q) {
        double qp = authalic(Math.PI / 2);
        double b = Math.asin(Math.max(-1, Math.min(1, q / qp)));
        double e2 = e2();
        if (e2 < 1e-18) {
            return b;
        }
        double e4 = e2 * e2;
        double e6 = e4 * e2;
        double phi = b + (e2 / 3 + 31 * e4 / 180 + 517 * e6 / 5040) * Math.sin(2 * b)
                + (23 * e4 / 360 + 251 * e6 / 3780) * Math.sin(4 * b) + 761 * e6 / 45360 * Math.sin(6 * b);
        for (int i = 0; i < 4; i++) {
            double c = Math.cos(phi);
            if (c < 1e-7) {
                break;
            }
            double s = Math.sin(phi);
            double w = 1 - e2 * s * s;
            double d = w * w / (2 * c * (1 - e2)) * (q - authalic(phi));
            phi += d;
            if (Math.abs(d) < 1e-15) {
                break;
            }
        }
        return phi;
    }

    /** Geozentrische Koordinaten eines Punktes auf dem Ellipsoid. */
    double[] toCartesian(double lam, double phi) {
        double n = primeVertical(phi);
        return new double[] {n * Math.cos(phi) * Math.cos(lam), n * Math.cos(phi) * Math.sin(lam), n * (1 - e2()) * Math.sin(phi)};
    }

    /** Länge und Breite eines geozentrischen Punktes; die Höhe entfällt. */
    double[] fromCartesian(double[] p) {
        double e2 = e2();
        double r = Math.hypot(p[0], p[1]);
        double phi = Math.atan2(p[2], r * (1 - e2));
        for (int i = 0; i < 12; i++) {
            double next = Math.atan2(p[2] + e2 * primeVertical(phi) * Math.sin(phi), r);
            boolean done = Math.abs(next - phi) < 1e-15;
            phi = next;
            if (done) {
                break;
            }
        }
        return new double[] {Math.atan2(p[1], p[0]), phi};
    }

    static double asinh(double x) {
        double a = Math.abs(x);
        double r = a < 1e-4 ? a - a * a * a / 6 : Math.log(a + Math.hypot(a, 1));
        return Math.copySign(a < 1e-4 ? r : refineAsinh(a, r), x);
    }

    /** Eine Newton-Stufe: nimmt kleinen Werten den Auslöschungsfehler des Logarithmus. */
    private static double refineAsinh(double a, double r) {
        return a > 1e8 ? r : r - (Math.sinh(r) - a) / Math.cosh(r);
    }

    static double atanh(double x) {
        return 0.5 * (Math.log1p(x) - Math.log1p(-x));
    }
}
