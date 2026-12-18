package com.dan.crs;

import java.util.ArrayList;
import java.util.List;

/**
 * Geodätisches Bezugssystem: Ellipsoid, Nullmeridian und die bekannten
 * Übergänge nach WGS 84. Welcher Übergang gilt, hängt vom Ort ab – für NAD 27
 * etwa sind es in Florida andere Werte als in Kanada.
 */
final class Datum {

    private static final double ARC_SECOND = Math.PI / 180 / 3600;

    /**
     * Drehung, Verschiebung und Maßstab im Raum mit sieben Parametern.
     *
     * @param r        Drehmatrix mal Maßstab, zeilenweise
     * @param inverted die Parameter beschreiben den umgekehrten Weg
     */
    private record Helmert(double[] t, double[] r, double scale, boolean inverted, double[] given) {

        static Helmert parse(String text) {
            char flag = text.charAt(0);
            String[] v = (flag == 'i' || flag == 'e' ? text.substring(1) : text).split(",");
            double[] d = new double[7];
            for (int i = 0; i < 7; i++) {
                d[i] = Double.parseDouble(v[i]) * (i < 3 ? 1 : i < 6 ? ARC_SECOND : 1e-6);
            }
            double m = 1 + d[6];
            double[] r;
            if (flag == 'e') {
                double cx = Math.cos(d[3]);
                double sx = Math.sin(d[3]);
                double cy = Math.cos(d[4]);
                double sy = Math.sin(d[4]);
                double cz = Math.cos(d[5]);
                double sz = Math.sin(d[5]);
                r = new double[] {cy * cz, cx * sz + sx * sy * cz, sx * sz - cx * sy * cz,
                    -cy * sz, cx * cz - sx * sy * sz, sx * cz + cx * sy * sz,
                    sy, -sx * cy, cx * cy};
            } else {
                // Kleine Winkel: Das Register setzt die vereinfachte Matrix voraus
                r = new double[] {1, -d[5], d[4], d[5], 1, -d[3], -d[4], d[3], 1};
            }
            double[] given = new double[7];
            for (int i = 0; i < 7; i++) {
                given[i] = Double.parseDouble(v[i]);
            }
            // Nur die gewöhnliche Schreibweise mit kleinen Winkeln lässt sich unverändert weitergeben
            return new Helmert(new double[] {d[0], d[1], d[2]}, r, m, flag == 'i', flag == 'i' || flag == 'e' ? null : given);
        }

        double[] apply(double[] p, boolean backwards) {
            double[] out = new double[3];
            if (backwards == inverted) {
                for (int i = 0; i < 3; i++) {
                    out[i] = t[i] + scale * (r[3 * i] * p[0] + r[3 * i + 1] * p[1] + r[3 * i + 2] * p[2]);
                }
            } else {
                for (int i = 0; i < 3; i++) {
                    out[i] = (r[i] * (p[0] - t[0]) + r[3 + i] * (p[1] - t[1]) + r[6 + i] * (p[2] - t[2])) / scale;
                }
            }
            return out;
        }
    }

    /** Übergang von einem Bezugssystem nach WGS 84 mit seinem Gültigkeitsgebiet. */
    static final class Shift {
        /** In Metern, negativ: unbekannt. */
        final double accuracy;
        private final double[] area;
        /** Nur für Seegebiete bestimmt; an Land hat jeder andere Übergang Vorrang. */
        private final boolean offshore;
        /** Der Weg führt über räumliche Koordinaten und wechselt damit das Ellipsoid. */
        private final boolean spatial;
        private final List<Helmert> steps;
        private final double dLam;
        private final double dPhi;
        /** Ellipsoid nach dem Zuschlag, wenn es nicht das eigene ist, sonst {@code null}. */
        private final Ellipsoid between;

        private Shift(double accuracy, double[] area, boolean offshore, boolean spatial, List<Helmert> steps, double dLam, double dPhi,
                      Ellipsoid between) {
            this.accuracy = accuracy;
            this.area = area;
            this.offshore = offshore;
            this.spatial = spatial;
            this.steps = steps;
            this.dLam = dLam;
            this.dPhi = dPhi;
            this.between = between;
        }

        /** Liest die Schreibweise von {@code epsg.txt}; sie ist dort im Kopf erklärt. */
        static Shift parse(String text, double accuracy, double[] area) {
            boolean offshore = text.startsWith("o");
            List<Helmert> steps = new ArrayList<>();
            double[] d = new double[2];
            boolean spatial = false;
            Ellipsoid between = null;
            for (String s : (offshore ? text.substring(1) : text).split(";")) {
                if (s.startsWith("g")) {
                    String[] v = s.substring(1).split(",");
                    d[0] = Math.toRadians(Double.parseDouble(v[0]));
                    d[1] = Math.toRadians(Double.parseDouble(v[1]));
                } else if (s.startsWith("E")) {
                    String[] v = s.substring(1).split(",");
                    between = Ellipsoid.ofInverseFlattening(Double.parseDouble(v[0]), Double.parseDouble(v[1]));
                } else if (s.equals("0")) {
                    spatial = true;
                } else if (!s.equals("n")) {
                    spatial = true;
                    steps.add(Helmert.parse(s));
                }
            }
            return new Shift(accuracy, area, offshore, spatial, List.copyOf(steps), d[0], d[1], between);
        }

        /** Die sieben Parameter (Meter, Bogensekunden, ppm), wenn der Übergang aus genau einer solchen Drehung besteht; sonst {@code null}. */
        double[] sevenParameters() {
            boolean plain = steps.size() == 1 && dLam == 0 && dPhi == 0 && between == null && steps.get(0).given() != null;
            return plain ? steps.get(0).given().clone() : null;
        }

        private Shift withUnknownAccuracy() {
            return new Shift(-1, null, false, spatial, steps, dLam, dPhi, between);
        }

        private Ellipsoid surface(Ellipsoid own, Ellipsoid wgs84) {
            return !spatial ? wgs84 : between != null ? between : own;
        }

        /** Länge und Breite nach räumlichen Koordinaten in WGS 84. */
        double[] toWgs84(Ellipsoid own, Ellipsoid wgs84, double lam, double phi) {
            double[] c = surface(own, wgs84).toCartesian(lam + dLam, phi + dPhi);
            for (Helmert h : steps) {
                c = h.apply(c, false);
            }
            return c;
        }

        /** Umkehrung von {@link #toWgs84}. */
        double[] fromWgs84(Ellipsoid own, Ellipsoid wgs84, double[] spatialPoint) {
            double[] c = spatialPoint;
            for (int i = steps.size() - 1; i >= 0; i--) {
                c = steps.get(i).apply(c, true);
            }
            double[] p = surface(own, wgs84).fromCartesian(c);
            p[0] -= dLam;
            p[1] -= dPhi;
            return p;
        }
    }

    /** EPSG-Nummer des geografischen Systems, 0 für selbst definierte. */
    final int code;
    /** EPSG-Nummer des Datums; mehrere geografische Systeme können dasselbe haben. */
    final int frame;
    final String name;
    final Ellipsoid ellipsoid;
    /** Länge des Nullmeridians gegen Greenwich in Grad. */
    final double primeMeridian;
    /** Längen und Breiten dieses Systems stehen in Gon (400 je Vollkreis), nicht in Grad. */
    final boolean gon;
    final List<Shift> shifts;
    /** Außerhalb der Gebiete aller Übergänge gelten Länge und Breite als gleich mit WGS 84. */
    private final boolean ballpark;

    Datum(int code, int frame, String name, Ellipsoid ellipsoid, double primeMeridian, boolean gon, List<Shift> shifts, boolean ballpark) {
        this.code = code;
        this.frame = frame;
        this.name = name;
        this.ellipsoid = ellipsoid;
        this.primeMeridian = primeMeridian;
        this.gon = gon;
        this.shifts = List.copyOf(shifts);
        this.ballpark = ballpark;
    }

    /**
     * Der Übergang nach WGS 84 für einen Ort: der genaueste, dessen Gebiet ihn enthält, bei Gleichstand der mit dem
     * kleineren Gebiet (dieselbe Wahl trifft PROJ). {@code null}: keine Parameter bekannt, Länge und Breite gelten als gleich.
     */
    Shift shiftAt(double lon, double lat) {
        Shift best = null;
        for (Shift s : shifts) {
            if (Area.contains(s.area, lon, lat) && (best == null || !s.offshore && better(s, best))) {
                best = s;
            }
        }
        if (best == null && !ballpark && !shifts.isEmpty()) {
            // Außerhalb aller Gebiete, für die Parameter veröffentlicht sind: die ersten, mit unbekannter Genauigkeit
            return shifts.get(0).withUnknownAccuracy();
        }
        return best;
    }

    private static boolean better(Shift s, Shift than) {
        return s.accuracy >= 0 && s.accuracy < than.accuracy
                || s.accuracy == than.accuracy && Area.size(s.area) < Area.size(than.area);
    }

    boolean sameAs(Datum o) {
        return this == o || frame != 0 && frame == o.frame
                || name.equals(o.name) && ellipsoid.equals(o.ellipsoid) && primeMeridian == o.primeMeridian;
    }
}
