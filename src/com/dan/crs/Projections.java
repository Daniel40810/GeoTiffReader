package com.dan.crs;

import static java.lang.Math.PI;
import static java.lang.Math.abs;
import static java.lang.Math.asin;
import static java.lang.Math.atan;
import static java.lang.Math.atan2;
import static java.lang.Math.cos;
import static java.lang.Math.cosh;
import static java.lang.Math.exp;
import static java.lang.Math.hypot;
import static java.lang.Math.log;
import static java.lang.Math.pow;
import static java.lang.Math.sin;
import static java.lang.Math.sinh;
import static java.lang.Math.sqrt;
import static java.lang.Math.tan;

/**
 * Die eingebauten Kartenprojektionen. Grundlage sind die Formeln der IOGP
 * (Guidance Note 7-2) und von Snyder (Map Projections – A Working Manual),
 * für die transversale Mercator-Projektion die Reihen von Krüger in der
 * Fassung von Karney (sechste Ordnung).
 */
final class Projections {

    private static final double HALF_PI = PI / 2;

    private Projections() { }

    private static double limit(double v) {
        return Math.max(-1, Math.min(1, v));
    }

    /** Hilfsgrößen der Krüger-Reihen; liefert auch die Meridianbogenlänge. */
    private static final class Krueger {
        final Ellipsoid ell;
        final double radius;
        final double[] alpha;
        final double[] beta;

        Krueger(Ellipsoid ell) {
            this.ell = ell;
            double n = ell.f() / (2 - ell.f());
            double n2 = n * n;
            double n3 = n2 * n;
            double n4 = n2 * n2;
            double n5 = n4 * n;
            double n6 = n3 * n3;
            radius = ell.a() / (1 + n) * (1 + n2 / 4 + n4 / 64 + n6 / 256);
            alpha = new double[] {
                n / 2 - 2 * n2 / 3 + 5 * n3 / 16 + 41 * n4 / 180 - 127 * n5 / 288 + 7891 * n6 / 37800,
                13 * n2 / 48 - 3 * n3 / 5 + 557 * n4 / 1440 + 281 * n5 / 630 - 1983433 * n6 / 1935360,
                61 * n3 / 240 - 103 * n4 / 140 + 15061 * n5 / 26880 + 167603 * n6 / 181440,
                49561 * n4 / 161280 - 179 * n5 / 168 + 6601661 * n6 / 7257600,
                34729 * n5 / 80640 - 3418889 * n6 / 1995840,
                212378941 * n6 / 319334400};
            beta = new double[] {
                n / 2 - 2 * n2 / 3 + 37 * n3 / 96 - n4 / 360 - 81 * n5 / 512 + 96199 * n6 / 604800,
                n2 / 48 + n3 / 15 - 437 * n4 / 1440 + 46 * n5 / 105 - 1118711 * n6 / 3870720,
                17 * n3 / 480 - 37 * n4 / 840 - 209 * n5 / 4480 + 5569 * n6 / 90720,
                4397 * n4 / 161280 - 11 * n5 / 504 - 830251 * n6 / 7257600,
                4583 * n5 / 161280 - 108847 * n6 / 3991680,
                20648693 * n6 / 638668800};
        }

        double arc(double phi) {
            double chi = atan(sinh(ell.isometric(phi)));
            double xi = chi;
            for (int j = 1; j <= 6; j++) {
                xi += alpha[j - 1] * sin(2 * j * chi);
            }
            return radius * xi;
        }

        double latitude(double arc) {
            double xi = arc / radius;
            double chi = xi;
            for (int j = 1; j <= 6; j++) {
                chi -= beta[j - 1] * sin(2 * j * xi);
            }
            return abs(chi) >= HALF_PI ? chi : ell.fromIsometric(Ellipsoid.asinh(tan(chi)));
        }
    }

    static final class TransverseMercator extends Projection {
        private final Krueger s;
        private final double scale;
        private final double origin;

        TransverseMercator(Ellipsoid ell, double lat0, double k) {
            s = new Krueger(ell);
            scale = s.radius * k;
            origin = s.arc(lat0) * k;
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double t = sinh(s.ell.isometric(phi));
            double c = cos(lam);
            double xi0 = atan2(t, c);
            double eta0 = Ellipsoid.asinh(sin(lam) / hypot(t, c));
            double xi = xi0;
            double eta = eta0;
            for (int j = 1; j <= 6; j++) {
                xi += s.alpha[j - 1] * sin(2 * j * xi0) * cosh(2 * j * eta0);
                eta += s.alpha[j - 1] * cos(2 * j * xi0) * sinh(2 * j * eta0);
            }
            // Jenseits von rund 80° Abstand zum Mittelmeridian laufen die Reihen auseinander
            out[0] = abs(eta0) > 2.63 ? Double.NaN : scale * eta;
            out[1] = scale * xi - origin;
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double xi = (y + origin) / scale;
            double eta = x / scale;
            double xi0 = xi;
            double eta0 = eta;
            for (int j = 1; j <= 6; j++) {
                xi0 -= s.beta[j - 1] * sin(2 * j * xi) * cosh(2 * j * eta);
                eta0 -= s.beta[j - 1] * cos(2 * j * xi) * sinh(2 * j * eta);
            }
            double sh = sinh(eta0);
            double c = cos(xi0);
            out[0] = abs(eta) > 2.63 ? Double.NaN : atan2(sh, c);
            out[1] = s.ell.fromIsometric(Ellipsoid.asinh(sin(xi0) / hypot(sh, c)));
        }
    }

    static final class LambertConic extends Projection {
        private final Ellipsoid ell;
        private final double n;
        private final double af;
        private final double rho0;

        LambertConic(Ellipsoid ell, double lat0, double lat1, double lat2, double k) {
            this.ell = ell;
            double m1 = ell.parallel(lat1);
            double psi1 = ell.isometric(lat1);
            n = abs(lat1 - lat2) < 1e-10 ? sin(lat1) : (log(m1) - log(ell.parallel(lat2))) / (ell.isometric(lat2) - psi1);
            af = ell.a() * k * m1 * exp(n * psi1) / n;
            rho0 = rho(lat0);
        }

        private double rho(double phi) {
            return abs(abs(phi) - HALF_PI) < 1e-12 ? phi * n > 0 ? 0 : Double.NaN : af * exp(-n * ell.isometric(phi));
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double r = rho(phi);
            out[0] = r * sin(n * lam);
            out[1] = rho0 - r * cos(n * lam);
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double sign = Math.signum(n);
            double dy = rho0 - y;
            double r = hypot(x, dy) * sign;
            out[0] = r == 0 ? 0 : atan2(sign * x, sign * dy) / n;
            out[1] = r == 0 ? sign * HALF_PI : ell.fromIsometric(-log(r / af) / n);
        }
    }

    static final class AlbersConic extends Projection {
        private final Ellipsoid ell;
        private final double n;
        private final double c;
        private final double rho0;

        AlbersConic(Ellipsoid ell, double lat0, double lat1, double lat2) {
            this.ell = ell;
            double m1 = ell.parallel(lat1);
            double m2 = ell.parallel(lat2);
            double q1 = ell.authalic(lat1);
            n = abs(lat1 - lat2) < 1e-10 ? sin(lat1) : (m1 * m1 - m2 * m2) / (ell.authalic(lat2) - q1);
            c = m1 * m1 + n * q1;
            rho0 = rho(lat0);
        }

        private double rho(double phi) {
            return ell.a() * sqrt(Math.max(0, c - n * ell.authalic(phi))) / n;
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double r = rho(phi);
            out[0] = r * sin(n * lam);
            out[1] = rho0 - r * cos(n * lam);
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double sign = Math.signum(n);
            double dy = rho0 - y;
            double r = hypot(x, dy) * n / ell.a();
            double q = (c - r * r) / n;
            out[0] = atan2(sign * x, sign * dy) / n;
            out[1] = abs(q) > ell.authalic(HALF_PI) * (1 + 1e-12) ? Double.NaN : ell.fromAuthalic(q);
        }
    }

    static final class LambertAzimuthal extends Projection {
        private final Ellipsoid ell;
        private final double qp;
        private final double rq;
        private final double d;
        private final double sinB;
        private final double cosB;
        private final int pole;

        LambertAzimuthal(Ellipsoid ell, double lat0) {
            this.ell = ell;
            qp = ell.authalic(HALF_PI);
            rq = ell.a() * sqrt(qp / 2);
            pole = abs(abs(lat0) - HALF_PI) < 1e-9 ? lat0 > 0 ? 1 : -1 : 0;
            double b = asin(limit(ell.authalic(lat0) / qp));
            sinB = sin(b);
            cosB = cos(b);
            d = pole != 0 ? 1 : ell.a() * ell.parallel(lat0) / (rq * cosB);
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double q = ell.authalic(phi);
            if (pole != 0) {
                double rho = ell.a() * sqrt(Math.max(0, qp - pole * q));
                out[0] = rho * sin(lam);
                out[1] = -pole * rho * cos(lam);
                return;
            }
            double sb = limit(q / qp);
            double cb = sqrt(1 - sb * sb);
            double w = 1 + sinB * sb + cosB * cb * cos(lam);
            double b = w < 1e-10 ? Double.NaN : rq * sqrt(2 / w);
            out[0] = b * d * cb * sin(lam);
            out[1] = b / d * (cosB * sb - sinB * cb * cos(lam));
        }

        @Override
        void unproject(double x, double y, double[] out) {
            if (pole != 0) {
                double r = hypot(x, y) / ell.a();
                double q = pole * (qp - r * r);
                out[0] = atan2(x, -pole * y);
                out[1] = abs(q) > qp * (1 + 1e-12) ? Double.NaN : ell.fromAuthalic(q);
                return;
            }
            double xs = x / d;
            double ys = y * d;
            double rho = hypot(xs, ys);
            if (rho < 1e-12 * ell.a()) {
                out[0] = 0;
                out[1] = ell.fromAuthalic(qp * sinB);
                return;
            }
            if (rho > 2 * rq) {
                out[0] = out[1] = Double.NaN;
                return;
            }
            double ce = 2 * asin(rho / (2 * rq));
            out[0] = atan2(xs * sin(ce), rho * cosB * cos(ce) - ys * sinB * sin(ce));
            out[1] = ell.fromAuthalic(qp * (cos(ce) * sinB + ys * sin(ce) * cosB / rho));
        }
    }

    static final class Mercator extends Projection {
        private final Ellipsoid ell;
        private final double ak;

        Mercator(Ellipsoid ell, double k) {
            this.ell = ell;
            ak = ell.a() * k;
        }

        @Override
        void project(double lam, double phi, double[] out) {
            out[0] = ak * lam;
            out[1] = abs(phi) > HALF_PI - 1e-10 ? Double.NaN : ak * ell.isometric(phi);
        }

        @Override
        void unproject(double x, double y, double[] out) {
            out[0] = x / ak;
            out[1] = ell.fromIsometric(y / ak);
        }
    }

    /** Rechnet Breiten des Ellipsoids mit den Formeln der Kugel, wie es die Kartendienste im Netz tun. */
    static final class WebMercator extends Projection {
        private final double a;

        WebMercator(double a) {
            this.a = a;
        }

        @Override
        void project(double lam, double phi, double[] out) {
            out[0] = a * lam;
            out[1] = abs(phi) > HALF_PI - 1e-10 ? Double.NaN : a * Ellipsoid.asinh(tan(phi));
        }

        @Override
        void unproject(double x, double y, double[] out) {
            out[0] = x / a;
            out[1] = atan(sinh(y / a));
        }
    }

    static final class PolarStereographic extends Projection {
        private final Ellipsoid ell;
        private final int sign;
        private final double ak;

        PolarStereographic(Ellipsoid ell, boolean south, double latTrue, double k) {
            this.ell = ell;
            sign = south ? -1 : 1;
            double e = ell.e();
            ak = abs(latTrue - HALF_PI) < 1e-10 ? 2 * ell.a() * k / sqrt(pow(1 + e, 1 + e) * pow(1 - e, 1 - e))
                    : ell.a() * ell.parallel(latTrue) * exp(ell.isometric(latTrue));
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double p = sign * phi;
            double rho = p > HALF_PI - 1e-14 ? 0 : p < -HALF_PI + 1e-10 ? Double.NaN : ak * exp(-ell.isometric(p));
            out[0] = rho * sin(lam);
            out[1] = -sign * rho * cos(lam);
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double rho = hypot(x, y);
            out[0] = rho == 0 ? 0 : atan2(x, -sign * y);
            out[1] = rho == 0 ? sign * HALF_PI : sign * ell.fromIsometric(-log(rho / ak));
        }
    }

    static final class ObliqueStereographic extends Projection {
        private final Ellipsoid ell;
        private final double s0;
        private final double c0;
        private final double r;

        ObliqueStereographic(Ellipsoid ell, double lat0, double k) {
            this.ell = ell;
            double chi = atan(sinh(ell.isometric(lat0)));
            s0 = sin(chi);
            c0 = cos(chi);
            r = 2 * ell.a() * k * ell.parallel(lat0) / c0;
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double chi = atan(sinh(ell.isometric(phi)));
            double w = r / (1 + s0 * sin(chi) + c0 * cos(chi) * cos(lam));
            out[0] = w * cos(chi) * sin(lam);
            out[1] = w * (c0 * sin(chi) - s0 * cos(chi) * cos(lam));
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double[] q = sphere(x, y, r, s0, c0);
            out[0] = q[0];
            out[1] = ell.fromIsometric(Ellipsoid.asinh(tan(q[1])));
        }

        /** Umkehrung der stereografischen Abbildung einer Kugel mit dem Durchmesser {@code d}: Länge, Breite. */
        static double[] sphere(double x, double y, double d, double s0, double c0) {
            double rho = hypot(x, y);
            if (rho < 1e-9) {
                return new double[] {0, atan2(s0, c0)};
            }
            double ce = 2 * atan(rho / d);
            return new double[] {atan2(x * sin(ce), rho * c0 * cos(ce) - y * s0 * sin(ce)),
                asin(limit(cos(ce) * s0 + y * sin(ce) * c0 / rho))};
        }
    }

    static final class DoubleStereographic extends Projection {
        private final Ellipsoid ell;
        private final double n;
        private final double logC;
        private final double s0;
        private final double c0;
        private final double d;

        DoubleStereographic(Ellipsoid ell, double lat0, double k) {
            this.ell = ell;
            double e2 = ell.e2();
            double sin = sin(lat0);
            n = sqrt(1 + e2 * pow(cos(lat0), 4) / (1 - e2));
            double psi = ell.isometric(lat0);
            double chi = asin(Math.tanh(n * psi));
            double c = (n + sin) * (1 - sin(chi)) / ((n - sin) * (1 + sin(chi)));
            logC = log(c) / 2;
            double chi0 = asin(Math.tanh(n * psi + logC));
            s0 = sin(chi0);
            c0 = cos(chi0);
            d = 2 * k * sqrt(ell.meridian(lat0) * ell.primeVertical(lat0));
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double chi = asin(Math.tanh(n * ell.isometric(phi) + logC));
            double l = n * lam;
            double w = d / (1 + sin(chi) * s0 + cos(chi) * c0 * cos(l));
            out[0] = w * cos(chi) * sin(l);
            out[1] = w * (sin(chi) * c0 - cos(chi) * s0 * cos(l));
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double[] q = ObliqueStereographic.sphere(x, y, d, s0, c0);
            out[0] = q[0] / n;
            out[1] = ell.fromIsometric((Ellipsoid.asinh(tan(q[1])) - logC) / n);
        }
    }

    static final class SwissOblique extends Projection {
        private final Ellipsoid ell;
        private final double c;
        private final double k0;
        private final double r;
        private final double s0;
        private final double c0;

        SwissOblique(Ellipsoid ell, double lat0, double k) {
            this.ell = ell;
            double e2 = ell.e2();
            c = sqrt(1 + e2 * pow(cos(lat0), 4) / (1 - e2));
            s0 = sin(lat0) / c;
            c0 = sqrt(1 - s0 * s0);
            k0 = Ellipsoid.atanh(s0) - c * ell.isometric(lat0);
            r = k * sqrt(ell.meridian(lat0) * ell.primeVertical(lat0));
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double b = atan(sinh(c * ell.isometric(phi) + k0));
            double l = c * lam;
            out[0] = r * atan2(sin(l), s0 * tan(b) + c0 * cos(l));
            out[1] = r * Ellipsoid.atanh(limit(c0 * sin(b) - s0 * cos(b) * cos(l)));
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double l = x / r;
            double b = atan(sinh(y / r));
            out[0] = atan2(sin(l), c0 * cos(l) - s0 * tan(b)) / c;
            out[1] = ell.fromIsometric((Ellipsoid.atanh(limit(c0 * sin(b) + s0 * cos(b) * cos(l))) - k0) / c);
        }
    }

    static final class ObliqueMercator extends Projection {
        /** Abstand des Kartenmittelpunkts vom Schnitt der Hauptlinie mit dem Äquator der Hilfskugel. */
        final double lonOffset;
        private final Ellipsoid ell;
        private final double b;
        private final double ab;
        private final double logH;
        private final double sg;
        private final double cg;
        private final double sr;
        private final double cr;
        private final double u0;

        ObliqueMercator(Ellipsoid ell, double lat0, double alpha, double gamma, double k, boolean atCentre) {
            this.ell = ell;
            double e2 = ell.e2();
            b = sqrt(1 + e2 * pow(cos(lat0), 4) / (1 - e2));
            double s = sin(lat0);
            double a = ell.a() * b * k * sqrt(1 - e2) / (1 - e2 * s * s);
            ab = a / b;
            double d = Math.max(1, b * sqrt(1 - e2) / ell.parallel(lat0) / (1 - e2 * s * s));
            double root = sqrt(d * d - 1);
            double f = d + (lat0 < 0 ? -root : root);
            logH = log(f) - b * ell.isometric(lat0);
            double gamma0 = asin(limit(sin(alpha) / d));
            sg = sin(gamma0);
            cg = cos(gamma0);
            lonOffset = asin(limit((f - 1 / f) / 2 * tan(gamma0))) / b;
            double u = abs(abs(alpha) - HALF_PI) < 1e-10 ? ab * b * abs(lonOffset) : abs(ab * atan(root / cos(alpha)));
            u0 = !atCentre ? 0 : lat0 < 0 ? -u : u;
            sr = sin(gamma);
            cr = cos(gamma);
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double q = logH + b * ell.isometric(phi);
            double s = sinh(q);
            double l = b * lam;
            double v = sin(l);
            double v1 = ab * Ellipsoid.atanh(limit((v * cg - s * sg) / cosh(q)));
            double u = ab * atan2(s * cg + v * sg, cos(l)) - u0;
            out[0] = v1 * cr + u * sr;
            out[1] = u * cr - v1 * sr;
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double v1 = (x * cr - y * sr) / ab;
            double u = (y * cr + x * sr + u0) / ab;
            double s = -sinh(v1);
            double v = sin(u);
            out[0] = -atan2(s * cg - v * sg, cos(u)) / b;
            out[1] = ell.fromIsometric((Ellipsoid.atanh(limit((v * cg + s * sg) / cosh(v1))) - logH) / b);
        }
    }

    /** Krovak mit Achsen nach Osten und Norden; beide Koordinaten sind in Tschechien und der Slowakei negativ. */
    static final class Krovak extends Projection {
        private static final double PSEUDO = Math.toRadians(78.5);
        private final Ellipsoid ell;
        private final double b;
        private final double logT0;
        private final double n = sin(PSEUDO);
        private final double rk;
        private final double sa;
        private final double ca;

        Krovak(Ellipsoid ell, double latC, double alpha, double k) {
            this.ell = ell;
            double e2 = ell.e2();
            double s = sin(latC);
            b = sqrt(1 + e2 * pow(cos(latC), 4) / (1 - e2));
            logT0 = Ellipsoid.atanh(s / b) - b * ell.isometric(latC);
            double r0 = k * ell.a() * sqrt(1 - e2) / (1 - e2 * s * s) / tan(PSEUDO);
            rk = r0 * exp(n * Ellipsoid.atanh(n));
            sa = sin(alpha);
            ca = cos(alpha);
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double u = atan(sinh(logT0 + b * ell.isometric(phi)));
            double v = -b * lam;
            double st = ca * sin(u) + sa * cos(u) * cos(v);
            double theta = n * asin(limit(cos(u) * sin(v) / sqrt(1 - st * st)));
            double r = rk * exp(-n * Ellipsoid.atanh(st));
            out[0] = -r * sin(theta);
            out[1] = -r * cos(theta);
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double d = atan2(-x, -y) / n;
            double t = atan(sinh(log(rk / hypot(x, y)) / n));
            double u = asin(limit(ca * sin(t) - sa * cos(t) * cos(d)));
            out[0] = -asin(limit(cos(t) * sin(d) / cos(u))) / b;
            out[1] = ell.fromIsometric((Ellipsoid.asinh(tan(u)) - logT0) / b);
        }
    }

    static final class Cassini extends Projection {
        private final Krueger s;
        private final double origin;
        private final boolean hyperbolic;

        Cassini(Ellipsoid ell, double lat0, boolean hyperbolic) {
            s = new Krueger(ell);
            origin = s.arc(lat0);
            this.hyperbolic = hyperbolic;
        }

        @Override
        void project(double lam, double phi, double[] out) {
            double nu = s.ell.primeVertical(phi);
            double t = tan(phi) * tan(phi);
            double c = s.ell.e2() / (1 - s.ell.e2()) * cos(phi) * cos(phi);
            double a = lam * cos(phi);
            double a2 = a * a;
            out[0] = nu * a * (1 - t * a2 / 6 - (8 - t + 8 * c) * t * a2 * a2 / 120);
            double y = s.arc(phi) - origin + nu * tan(phi) * a2 * (0.5 + (5 - t + 6 * c) * a2 / 24);
            out[1] = hyperbolic ? y - y * y * y / (6 * nu * s.ell.meridian(phi)) : y;
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double phi1 = s.latitude(origin + y);
            double nu = s.ell.primeVertical(phi1);
            double t = tan(phi1) * tan(phi1);
            double d = x / nu;
            double lam = d * (1 - d * d * t * (1.0 / 3 - (1 + 3 * t) * d * d / 15)) / cos(phi1);
            double phi = phi1 - nu * tan(phi1) / s.ell.meridian(phi1) * d * d * (0.5 - (1 + 3 * t) * d * d / 24);
            // Die Umkehrreihe ist kürzer als die Reihe hin: mit deren Fehlbetrag nachziehen
            double[] p = new double[2];
            for (int i = 0; i < 12; i++) {
                project(lam, phi, p);
                double dLam = (x - p[0]) / (s.ell.primeVertical(phi) * cos(phi));
                double dPhi = (y - p[1]) / s.ell.meridian(phi);
                lam += dLam;
                phi += dPhi;
                if (abs(dLam) + abs(dPhi) < 1e-14) {
                    break;
                }
            }
            out[0] = lam;
            out[1] = phi;
        }
    }

    static final class Equirectangular extends Projection {
        private final Krueger s;
        private final double origin;
        private final double width;

        Equirectangular(Ellipsoid ell, double lat0, double latTrue) {
            s = new Krueger(ell);
            origin = s.arc(lat0);
            width = ell.a() * ell.parallel(latTrue);
        }

        @Override
        void project(double lam, double phi, double[] out) {
            out[0] = width * lam;
            out[1] = s.arc(phi) - origin;
        }

        @Override
        void unproject(double x, double y, double[] out) {
            out[0] = x / width;
            out[1] = s.latitude(y + origin);
        }
    }

    static final class CylindricalEqualArea extends Projection {
        private final Ellipsoid ell;
        private final double k;

        CylindricalEqualArea(Ellipsoid ell, double k) {
            this.ell = ell;
            this.k = k;
        }

        @Override
        void project(double lam, double phi, double[] out) {
            out[0] = ell.a() * k * lam;
            out[1] = ell.a() * ell.authalic(phi) / (2 * k);
        }

        @Override
        void unproject(double x, double y, double[] out) {
            double q = 2 * k * y / ell.a();
            out[0] = x / (ell.a() * k);
            out[1] = abs(q) > ell.authalic(HALF_PI) * (1 + 1e-9) ? Double.NaN : ell.fromAuthalic(q);
        }
    }

    static final class Sinusoidal extends Projection {
        private final Krueger s;

        Sinusoidal(Ellipsoid ell) {
            s = new Krueger(ell);
        }

        @Override
        void project(double lam, double phi, double[] out) {
            out[0] = s.ell.a() * s.ell.parallel(phi) * lam;
            out[1] = s.arc(phi);
        }

        @Override
        void unproject(double x, double y, double[] out) {
            out[1] = s.latitude(y);
            double lam = x / (s.ell.a() * s.ell.parallel(out[1]));
            out[0] = abs(lam) > PI + 1e-9 || abs(out[1]) > HALF_PI ? Double.NaN : lam;
        }
    }
}
