package com.dan.crs;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Kartenprojektion: Länge und Breite (Bogenmaß) auf dem Ellipsoid in Meter und
 * zurück. Beschrieben wird sie mit den Kurznamen von PROJ, etwa
 * {@code tmerc lat_0=0 lon_0=9 k=1 x_0=3500000}; Winkel in Grad, Längen in
 * Metern, x nach Osten und y nach Norden.
 */
abstract class Projection {

    /** Länge des Mittelmeridians, bezogen auf den Nullmeridian des Systems. */
    private double lon0;
    private double falseEast;
    private double falseNorth;

    /** Länge bezogen auf den Mittelmeridian; Ergebnis in {@code out} ohne Zuschläge. */
    abstract void project(double lam, double phi, double[] out);

    /** Umkehrung von {@link #project}; außerhalb des Abbildbaren steht {@code NaN} in {@code out}. */
    abstract void unproject(double x, double y, double[] out);

    final void forward(double lon, double lat, double[] out) {
        project(wrap(lon - lon0), lat, out);
        out[0] += falseEast;
        out[1] += falseNorth;
    }

    final void inverse(double x, double y, double[] out) {
        unproject(x - falseEast, y - falseNorth, out);
        out[0] = wrap(out[0] + lon0);
    }

    static double wrap(double lam) {
        if (Math.abs(lam) <= Math.PI) {
            return lam;
        }
        double w = lam - 2 * Math.PI * Math.floor((lam + Math.PI) / (2 * Math.PI));
        return w;
    }

    /** Die Angaben einer Beschreibung; Schalter ohne Wert stehen mit 1 darin. */
    static Map<String, Double> parameters(String definition) {
        Map<String, Double> p = new HashMap<>();
        String[] parts = definition.trim().split("\\s+");
        for (int i = 1; i < parts.length; i++) {
            int eq = parts[i].indexOf('=');
            p.put(eq < 0 ? parts[i] : parts[i].substring(0, eq), eq < 0 ? 1.0 : Double.parseDouble(parts[i].substring(eq + 1)));
        }
        return p;
    }

    /** Name der Abbildung auf Deutsch, für die Auskunft. */
    static String displayName(String definition) {
        return switch (definition.split(" ", 2)[0]) {
            case "utm" -> "UTM, Zone " + Math.round(parameters(definition).get("zone")) + (definition.endsWith(" south") ? " Süd" : " Nord");
            case "tmerc" -> "Transversale Mercator-Projektion";
            case "lcc" -> "Lamberts winkeltreuer Kegelentwurf";
            case "laea" -> "Lamberts flächentreue Azimutalprojektion";
            case "aea" -> "Albers-Kegelprojektion (flächentreu)";
            case "merc" -> "Mercator-Projektion";
            case "webmerc" -> "Web Mercator";
            case "stere" -> "Stereografische Projektion";
            case "sterea" -> "Schiefachsige stereografische Doppelprojektion";
            case "somerc" -> "Schiefachsige Zylinderprojektion (Schweiz)";
            case "omerc" -> "Schiefachsige Mercator-Projektion";
            case "krovak" -> "Krovak-Projektion";
            case "cass" -> "Cassini-Soldner-Projektion";
            case "eqc" -> "Rechteckige Plattkarte";
            case "cea" -> "Flächentreue Zylinderprojektion";
            case "sinu" -> "Sinusoidal-Projektion";
            default -> "";
        };
    }

    /**
     * @param datum Ellipsoid des Bezugssystems; {@code R=} in der Beschreibung ersetzt es durch eine Kugel
     * @throws IllegalArgumentException bei unbekannter Projektion
     */
    static Projection of(String definition, Ellipsoid datum) {
        String kind = definition.trim().split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
        Map<String, Double> p = parameters(definition);
        Ellipsoid ell = p.containsKey("R") ? new Ellipsoid(p.get("R"), 0) : datum;
        double k = p.getOrDefault("k_0", p.getOrDefault("k", 1.0));
        double lat0 = angle(p, "lat_0", 0);
        double lon0 = angle(p, "lon_0", 0);
        double east = p.getOrDefault("x_0", 0.0);
        double north = p.getOrDefault("y_0", 0.0);
        Projection out;
        switch (kind) {
            case "utm" -> {
                k = 0.9996;
                lat0 = 0;
                lon0 = Math.toRadians(p.get("zone") * 6 - 183);
                east = 500000;
                north = p.containsKey("south") ? 10000000 : 0;
                out = new Projections.TransverseMercator(ell, lat0, k);
            }
            case "tmerc" -> out = new Projections.TransverseMercator(ell, lat0, k);
            case "lcc" -> {
                double lat1 = angle(p, "lat_1", Math.toDegrees(lat0));
                double lat2 = angle(p, "lat_2", Math.toDegrees(lat1));
                out = new Projections.LambertConic(ell, p.containsKey("lat_0") ? lat0 : p.containsKey("lat_2") ? 0 : lat1, lat1, lat2, k);
            }
            case "aea" -> out = new Projections.AlbersConic(ell, lat0, angle(p, "lat_1", 0), angle(p, "lat_2", p.getOrDefault("lat_1", 0.0)));
            case "laea" -> out = new Projections.LambertAzimuthal(ell, lat0);
            case "merc" -> out = new Projections.Mercator(ell, p.containsKey("lat_ts") ? ell.parallel(Math.abs(angle(p, "lat_ts", 0))) : k);
            case "webmerc" -> out = new Projections.WebMercator(ell.a());
            case "stere" -> out = Math.abs(Math.abs(lat0) - Math.PI / 2) < 1e-9
                    ? new Projections.PolarStereographic(ell, lat0 < 0, p.containsKey("lat_ts") ? Math.abs(angle(p, "lat_ts", 0)) : Math.PI / 2, k)
                    : new Projections.ObliqueStereographic(ell, lat0, k);
            case "sterea" -> out = new Projections.DoubleStereographic(ell, lat0, k);
            case "somerc" -> out = new Projections.SwissOblique(ell, lat0, k);
            case "omerc" -> {
                double alpha = angle(p, "alpha", 90);
                Projections.ObliqueMercator o = new Projections.ObliqueMercator(ell, lat0, alpha, angle(p, "gamma", Math.toDegrees(alpha)), k,
                        !p.containsKey("no_uoff") && !p.containsKey("no_off"));
                lon0 = angle(p, "lonc", Math.toDegrees(lon0)) - o.lonOffset;
                out = o;
            }
            case "krovak" -> out = new Projections.Krovak(ell, angle(p, "lat_0", 49.5), angle(p, "alpha", 30.2881397527778), p.getOrDefault("k", 0.9999));
            case "cass" -> out = new Projections.Cassini(ell, lat0, p.containsKey("hyperbolic"));
            case "eqc" -> out = new Projections.Equirectangular(ell, lat0, angle(p, "lat_ts", 0));
            case "cea" -> out = new Projections.CylindricalEqualArea(ell, p.containsKey("lat_ts") ? ell.parallel(angle(p, "lat_ts", 0)) : k);
            case "sinu" -> out = new Projections.Sinusoidal(ell);
            default -> throw new IllegalArgumentException("Unbekannte Projektion: " + kind);
        }
        out.lon0 = lon0;
        out.falseEast = east;
        out.falseNorth = north;
        return out;
    }

    private static double angle(Map<String, Double> p, String key, double fallbackDegrees) {
        return Math.toRadians(p.getOrDefault(key, fallbackDegrees));
    }
}
