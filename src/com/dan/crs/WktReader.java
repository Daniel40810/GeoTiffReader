package com.dan.crs;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Liest Koordinatensysteme im Textformat WKT: WKT 1 nach GDAL und nach ESRI
 * (wie in {@code .prj}-Dateien) und WKT 2. Nennt der Text eine EPSG-Nummer,
 * gilt diese; sonst wird das System aus seinen Angaben zusammengesetzt und im
 * Register wiedergesucht.
 */
public final class WktReader {

    /** Ein Glied {@code NAME["Text", Zahl, GLIED[…]]}. */
    private static final class Node {
        final String name;
        final List<String> values = new ArrayList<>();
        final List<Node> children = new ArrayList<>();

        Node(String name) {
            this.name = name;
        }

        Node child(String... names) {
            for (String n : names) {
                for (Node c : children) {
                    if (c.name.equals(n)) {
                        return c;
                    }
                }
            }
            return null;
        }

        String text() {
            return values.isEmpty() ? "" : values.get(0);
        }

        double number(int i, double fallback) {
            try {
                return i < values.size() ? Double.parseDouble(values.get(i)) : fallback;
            } catch (NumberFormatException ex) {
                return fallback;
            }
        }

        /** EPSG-Nummer aus AUTHORITY oder ID, 0 ohne. */
        int epsg() {
            for (Node c : children) {
                if ((c.name.equals("AUTHORITY") || c.name.equals("ID")) && c.values.size() >= 2 && c.values.get(0).equalsIgnoreCase("EPSG")) {
                    return (int) c.number(1, 0);
                }
            }
            return 0;
        }
    }

    /** Tiefer verschachtelt ist kein Koordinatensystem; schützt vor absichtlich kaputten Dateien. */
    private static final int MAX_DEPTH = 30;

    private final String text;
    private int pos;
    private int depth;

    private WktReader(String text) {
        this.text = text;
    }

    /** @return das Koordinatensystem oder {@code null}, wenn der Text keines beschreibt */
    public static Crs read(String wkt) {
        if (wkt == null || wkt.isBlank()) {
            return null;
        }
        try {
            String s = wkt.strip();
            if (s.startsWith("\uFEFF")) {
                s = s.substring(1);
            }
            if (s.regionMatches(true, 0, "EPSG:", 0, 5)) {
                return CrsRegistry.find(Integer.parseInt(s.substring(5).trim()));
            }
            return crs(new WktReader(s).node());
        } catch (RuntimeException ex) {
            return null; // kein oder ein fehlerhafter Text: dann eben ohne Koordinatensystem
        }
    }

    // ------------------------------------------------------------------ Zerlegen

    private Node node() {
        if (++depth > MAX_DEPTH) {
            throw new IllegalArgumentException("Zu tief verschachtelt");
        }
        skip();
        int from = pos;
        while (pos < text.length() && (Character.isLetterOrDigit(text.charAt(pos)) || text.charAt(pos) == '_')) {
            pos++;
        }
        Node n = new Node(text.substring(from, pos).toUpperCase(Locale.ROOT));
        skip();
        char open = text.charAt(pos);
        if (n.name.isEmpty() || open != '[' && open != '(') {
            throw new IllegalArgumentException("Kein WKT");
        }
        pos++;
        while (true) {
            skip();
            char c = text.charAt(pos);
            if (c == ']' || c == ')') {
                pos++;
                depth--;
                return n;
            }
            if (c == ',') {
                pos++;
            } else if (c == '"') {
                n.values.add(quoted());
            } else if (Character.isLetter(c)) {
                int at = pos;
                while (Character.isLetterOrDigit(text.charAt(at)) || text.charAt(at) == '_') {
                    at++;
                }
                int word = at;
                while (Character.isWhitespace(text.charAt(at))) {
                    at++;
                }
                if (text.charAt(at) == '[' || text.charAt(at) == '(') {
                    n.children.add(node());
                } else {
                    n.values.add(text.substring(pos, word));
                    pos = at;
                }
            } else {
                int at = pos;
                while ("+-.0123456789eE".indexOf(text.charAt(at)) >= 0) {
                    at++;
                }
                if (at == pos) {
                    throw new IllegalArgumentException("Unerwartetes Zeichen " + c);
                }
                n.values.add(text.substring(pos, at));
                pos = at;
            }
        }
    }

    private String quoted() {
        StringBuilder sb = new StringBuilder();
        pos++;
        while (true) {
            char c = text.charAt(pos++);
            if (c == '"') {
                if (pos < text.length() && text.charAt(pos) == '"') {
                    pos++;
                } else {
                    return sb.toString();
                }
            }
            sb.append(c);
        }
    }

    private void skip() {
        while (Character.isWhitespace(text.charAt(pos))) {
            pos++;
        }
    }

    // ------------------------------------------------------------------ Deuten

    private static Crs crs(Node n) {
        switch (n.name) {
            case "COMPD_CS", "COMPOUNDCRS", "BOUNDCRS", "SOURCECRS" -> {
                for (Node c : n.children) {
                    Crs r = switch (c.name) {
                        case "PROJCS", "GEOGCS", "PROJCRS", "PROJECTEDCRS", "GEOGCRS", "GEOGRAPHICCRS", "GEODCRS", "GEODETICCRS", "COMPOUNDCRS",
                             "BOUNDCRS", "SOURCECRS" -> crs(c);
                        default -> null;
                    };
                    if (r != null) {
                        return r;
                    }
                }
                return null;
            }
            case "PROJCS", "GEOGCS", "PROJCRS", "PROJECTEDCRS", "GEOGCRS", "GEOGRAPHICCRS", "GEODCRS", "GEODETICCRS" -> { }
            default -> {
                return null;
            }
        }
        Crs known = CrsRegistry.find(n.epsg());
        if (known != null && known.isComputable()) {
            return known;
        }
        boolean projected = n.name.startsWith("PROJ");
        CrsBuilder b = new CrsBuilder().name(n.text().replace('_', ' '));
        Node base = projected ? n.child("GEOGCS", "BASEGEOGCRS", "BASEGEODCRS") : n;
        double degrees = angleUnit(base);
        datum(b, base, degrees);
        if (!projected) {
            b.gon(Math.abs(degrees - 0.9) < 1e-6);
        } else {
            double unit = lengthUnit(n, n.name.equals("PROJCS") ? n.child("UNIT") : axisUnit(n));
            b.unit(unit);
            projection(b, n, n.name.equals("PROJCS") ? n : n.child("CONVERSION"), degrees, unit);
        }
        Crs made = b.build();
        // Eine Nummer, deren Abbildung nicht eingebaut ist, soll trotzdem in der Auskunft stehen
        return known != null && (made == null || !made.isComputable()) ? known : made;
    }

    private static void datum(CrsBuilder b, Node base, double degrees) {
        if (base == null) {
            return;
        }
        Node d = base.child("DATUM", "GEODETICDATUM", "TRF", "ENSEMBLE");
        Node pm = base.child("PRIMEM", "PRIMEMERIDIAN");
        double lon = pm == null ? 0 : pm.number(1, 0) * (pm.child("ANGLEUNIT") != null ? Math.toDegrees(pm.child("ANGLEUNIT").number(1, Math.PI / 180))
                : base.name.equals("GEOGCS") ? 1 : degrees);
        b.datum(base.epsg());
        Node ell = null;
        if (d != null) {
            b.datum(d.epsg());
            b.datum(d.text());
            ell = d.child("SPHEROID", "ELLIPSOID");
        }
        b.datum(base.text());
        if (ell != null) {
            Node length = ell.child("LENGTHUNIT");
            b.ellipsoid(ell.number(1, 0) * (length == null ? 1 : length.number(1, 1)), ell.number(2, 0));
            b.primeMeridian(lon);
            Node shift = d.child("TOWGS84");
            if (shift != null) {
                double[] v = new double[shift.values.size()];
                for (int i = 0; i < v.length; i++) {
                    v[i] = shift.number(i, 0);
                }
                b.toWgs84(v);
            }
        }
    }

    /** Grad je Winkeleinheit des geografischen Systems. */
    private static double angleUnit(Node geog) {
        if (geog == null) {
            return 1;
        }
        Node u = geog.child("UNIT", "ANGLEUNIT");
        Node cs = geog.child("AXIS");
        if (u == null && cs != null) {
            u = cs.child("ANGLEUNIT");
        }
        return u == null ? 1 : tidy(Math.toDegrees(u.number(1, Math.PI / 180)));
    }

    private static double tidy(double degrees) {
        return Math.abs(degrees - 1) < 1e-7 ? 1 : Math.abs(degrees - 0.9) < 1e-7 ? 0.9 : degrees;
    }

    private static Node axisUnit(Node n) {
        Node u = n.child("LENGTHUNIT", "UNIT");
        Node axis = n.child("AXIS");
        return u != null || axis == null ? u : axis.child("LENGTHUNIT", "UNIT");
    }

    private static double lengthUnit(Node n, Node unit) {
        double v = unit == null ? 1 : unit.number(1, 1);
        return v > 0 ? v : 1;
    }

    private static String key(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static void projection(CrsBuilder b, Node crs, Node from, double degrees, double unit) {
        Node method = from == null ? null : from.child("PROJECTION", "METHOD");
        if (method == null) {
            b.projection("");
            return;
        }
        String m = key(method.text());
        Map<String, Double> p = new HashMap<>();
        for (Node c : from.children) {
            if (!c.name.equals("PARAMETER")) {
                continue;
            }
            double v = c.number(1, 0);
            String k = canonical(key(c.text()));
            Node angle = c.child("ANGLEUNIT");
            Node length = c.child("LENGTHUNIT");
            if (angle != null) {
                v *= tidy(Math.toDegrees(angle.number(1, Math.PI / 180)));
            } else if (length != null) {
                v *= length.number(1, 1);
            } else if (k.equals("x_0") || k.equals("y_0")) {
                v *= unit;
            } else if (!k.equals("k")) {
                v *= degrees;
            }
            p.put(k, v);
        }
        if (p.containsKey("lat_n")) {
            // Nur dieser Kegelentwurf trennt die Breite des wahren Maßstabs vom Nullpunkt
            p.put(m.equals("lambertconicconformal1spvariantb") ? "lat_1" : "lat_0", p.get("lat_n"));
        }
        Node ext = crs.child("EXTENSION");
        if (ext != null && ext.values.size() > 1 && ext.values.get(1).contains("+a=6378137 +b=6378137")
                || m.contains("pseudomercator") || m.equals("mercatorauxiliarysphere")) {
            b.projection("webmerc");
            put(b, p, "lon_0", "x_0", "y_0");
            return;
        }
        if (m.equals("mercator1spspherical")) {
            b.projection("merc");
            b.spherical();
            put(b, p, "lon_0", "k", "x_0", "y_0");
            return;
        }
        if (m.endsWith("spherical")) {
            m = m.substring(0, m.length() - 9);
            if (!m.startsWith("equidistant")) {
                b.spherical();
            }
        }
        if (!m.contains("oblique") && !m.contains("rectified") && p.containsKey("lonc")) {
            p.putIfAbsent("lon_0", p.get("lonc"));
        }
        boolean two = p.containsKey("lat_1") && p.containsKey("lat_2");
        switch (m) {
            case "transversemercator", "gausskruger", "transversemercatorcomplex" -> {
                b.projection("tmerc");
                put(b, p, "lat_0", "lon_0", "k", "x_0", "y_0");
            }
            case "lambertconformalconic", "lambertconformalconic1sp", "lambertconformalconic2sp", "lambertconicconformal1sp",
                 "lambertconicconformal1spvariantb", "lambertconicconformal2sp" -> {
                b.projection("lcc");
                if (!two) {
                    p.putIfAbsent("lat_1", p.getOrDefault("lat_0", 0.0));
                    p.remove("lat_2");
                }
                put(b, p, "lat_0", "lon_0", "lat_1", "lat_2", "k", "x_0", "y_0");
            }
            case "albersconicequalarea", "albers", "albersequalarea" -> {
                b.projection("aea");
                put(b, p, "lat_0", "lon_0", "lat_1", "lat_2", "x_0", "y_0");
            }
            case "lambertazimuthalequalarea" -> {
                b.projection("laea");
                put(b, p, "lat_0", "lon_0", "x_0", "y_0");
            }
            case "polarstereographic", "polarstereographicvarianta", "polarstereographicvariantb", "stereographicnorthpole", "stereographicsouthpole" -> {
                b.projection("stere");
                double lat = p.getOrDefault("lat_1", p.getOrDefault("lat_0", 90.0));
                boolean southern = m.endsWith("southpole") || lat < 0;
                if (Math.abs(Math.abs(lat) - 90) > 1e-9) {
                    b.parameter("lat_ts", lat);
                    p.remove("k");
                }
                p.put("lat_0", southern ? -90.0 : 90.0);
                put(b, p, "lat_0", "lon_0", "k", "x_0", "y_0");
            }
            case "stereographic" -> {
                b.projection("stere");
                put(b, p, "lat_0", "lon_0", "k", "x_0", "y_0");
            }
            case "obliquestereographic", "doublestereographic" -> {
                b.projection("sterea");
                put(b, p, "lat_0", "lon_0", "k", "x_0", "y_0");
            }
            case "mercator", "mercator1sp", "mercator2sp", "mercatorvarianta", "mercatorvariantb" -> {
                b.projection("merc");
                if (p.getOrDefault("lat_1", 0.0) != 0) {
                    b.parameter("lat_ts", p.get("lat_1"));
                    p.remove("k");
                }
                put(b, p, "lon_0", "k", "x_0", "y_0");
            }
            case "hotineobliquemercator", "hotineobliquemercatorazimuthnaturalorigin", "hotineobliquemercatorvarianta", "rectifiedskeworthomorphicnaturalorigin",
                 "hotineobliquemercatorazimuthcenter", "hotineobliquemercatorvariantb", "rectifiedskeworthomorphiccenter", "obliquemercator",
                 "swissobliquecylindrical" -> oblique(b, p, m);
            case "krovak", "krovaknorthorientated" -> {
                b.projection("krovak");
                p.putIfAbsent("alpha", 30.2881397527778);
                put(b, p, "lat_0", "lon_0", "alpha", "k", "x_0", "y_0");
            }
            case "cassinisoldner", "cassini", "hyperboliccassinisoldner" -> {
                b.projection("cass");
                if (m.startsWith("hyperbolic")) {
                    b.parameter("hyperbolic", 1);
                }
                put(b, p, "lat_0", "lon_0", "x_0", "y_0");
            }
            case "equirectangular", "equidistantcylindrical", "platecarree", "equidistantcylindricalellipsoidal" -> {
                b.projection("eqc");
                if (p.containsKey("lat_1")) {
                    b.parameter("lat_ts", p.get("lat_1"));
                }
                put(b, p, "lat_0", "lon_0", "x_0", "y_0");
            }
            case "cylindricalequalarea", "lambertcylindricalequalarea", "behrmann" -> {
                b.projection("cea");
                if (m.equals("behrmann")) {
                    p.put("lat_1", 30.0);
                }
                if (p.containsKey("lat_1")) {
                    b.parameter("lat_ts", p.get("lat_1"));
                }
                put(b, p, "lon_0", "x_0", "y_0");
            }
            case "sinusoidal" -> {
                b.projection("sinu");
                put(b, p, "lon_0", "x_0", "y_0");
            }
            default -> b.projection("");
        }
    }

    private static void oblique(CrsBuilder b, Map<String, Double> p, String m) {
        double alpha = p.getOrDefault("alpha", 90.0);
        if (m.equals("swissobliquecylindrical") || Math.abs(alpha - 90) < 1e-9 && !p.containsKey("gamma") | p.getOrDefault("gamma", 90.0) == 90
                && Math.abs(p.getOrDefault("lat_0", 0.0)) > 1) {
            // Azimut 90° am Kartenmittelpunkt ist die schweizerische und ungarische Zylinderprojektion
            b.projection("somerc");
            if (p.containsKey("lonc")) {
                p.put("lon_0", p.get("lonc"));
            }
            put(b, p, "lat_0", "lon_0", "k", "x_0", "y_0");
            return;
        }
        b.projection("omerc");
        if (!p.containsKey("lonc") && p.containsKey("lon_0")) {
            p.put("lonc", p.get("lon_0"));
        }
        p.put("alpha", alpha);
        p.putIfAbsent("gamma", alpha);
        put(b, p, "lat_0", "lonc", "alpha", "gamma", "k", "x_0", "y_0");
        if (m.equals("hotineobliquemercator") || m.endsWith("naturalorigin") || m.endsWith("varianta")) {
            b.parameter("no_uoff", 1);
        }
    }

    private static void put(CrsBuilder b, Map<String, Double> p, String... keys) {
        for (String k : keys) {
            if (p.containsKey(k)) {
                b.parameter(k, p.get(k));
            }
        }
    }

    /** Die vielen Schreibweisen der Parameter auf die Kurznamen von PROJ zurückgeführt. */
    private static String canonical(String k) {
        return switch (k) {
            case "latitudeoforigin", "latitudeofcenter", "latitudeoffalseorigin", "latitudeofprojectioncentre",
                 "latitudeofprojectioncenter", "centralparallel" -> "lat_0";
            case "latitudeofnaturalorigin" -> "lat_n";
            case "centralmeridian", "longitudeofnaturalorigin", "longitudeoffalseorigin", "longitudeoforigin", "straightverticallongitudefrompole" -> "lon_0";
            case "longitudeofcenter", "longitudeofprojectioncentre", "longitudeofprojectioncenter" -> "lonc";
            case "standardparallel1", "latitudeof1ststandardparallel", "latitudeofstandardparallel" -> "lat_1";
            case "standardparallel2", "latitudeof2ndstandardparallel" -> "lat_2";
            case "pseudostandardparallel1", "latitudeofpseudostandardparallel" -> "lat_ps";
            case "scalefactor", "scalefactoratnaturalorigin", "scalefactoroninitialline", "scalefactoratprojectioncentre",
                 "scalefactoronpseudostandardparallel", "projectionplaneorigin" -> "k";
            case "azimuth", "azimuthofinitialline", "azimuthatprojectioncentre", "colatitudeofconeaxis" -> "alpha";
            case "rectifiedgridangle", "anglefromrectifiedtoskewgrid", "xyplanerotation" -> "gamma";
            case "falseeasting", "eastingatfalseorigin", "eastingatprojectioncentre" -> "x_0";
            case "falsenorthing", "northingatfalseorigin", "northingatprojectioncentre" -> "y_0";
            default -> k;
        };
    }
}
