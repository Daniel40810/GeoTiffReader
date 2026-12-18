package com.dan.geotiff;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.dan.crs.Crs;
import com.dan.crs.CrsBuilder;
import com.dan.crs.CrsRegistry;
import com.dan.crs.WktReader;

/**
 * Die GeoKeys einer Datei (OGC GeoTIFF 1.1) und das Koordinatensystem, das sie
 * beschreiben: nach EPSG-Nummer oder, wo diese fehlt, nach den einzelnen
 * Angaben zu Ellipsoid, Projektion und Einheit.
 */
final class GeoKeys {

    private static final int T_DIRECTORY = 34735;
    private static final int T_DOUBLES = 34736;
    private static final int T_ASCII = 34737;

    static final int MODEL_TYPE = 1024;
    static final int RASTER_TYPE = 1025;
    private static final int CITATION = 1026;
    static final int GEOGRAPHIC = 2048;
    private static final int GEOG_CITATION = 2049;
    private static final int GEODETIC_DATUM = 2050;
    private static final int ANGULAR_UNIT = 2054;
    private static final int ELLIPSOID = 2056;
    private static final int SEMI_MAJOR = 2057;
    private static final int SEMI_MINOR = 2058;
    private static final int INVERSE_FLATTENING = 2059;
    private static final int PRIME_MERIDIAN = 2051;
    private static final int PRIME_MERIDIAN_LONG = 2061;
    private static final int TO_WGS84 = 2062;
    static final int PROJECTED = 3072;
    private static final int PCS_CITATION = 3073;
    private static final int PROJECTION = 3074;
    private static final int METHOD = 3075;
    static final int LINEAR_UNIT = 3076;
    private static final int LINEAR_UNIT_SIZE = 3077;
    static final int VERTICAL = 4096;
    static final int VERTICAL_UNIT = 4099;

    /** Werte ab hier stehen für „selbst definiert“, nicht für eine EPSG-Nummer. */
    private static final int USER_DEFINED = 32767;

    private final Map<Integer, Integer> codes = new TreeMap<>();
    private final Map<Integer, double[]> numbers = new TreeMap<>();
    private final Map<Integer, String> texts = new TreeMap<>();

    private GeoKeys() { }

    static GeoKeys read(Ifd ifd) throws IOException {
        GeoKeys k = new GeoKeys();
        long[] keys = ifd.longs(T_DIRECTORY);
        double[] doubles = ifd.doubles(T_DOUBLES);
        String ascii = ifd.text(T_ASCII);
        for (int i = 4; i + 3 < keys.length; i += 4) {
            int key = (int) keys[i];
            int where = (int) keys[i + 1];
            int count = (int) keys[i + 2];
            int value = (int) keys[i + 3];
            if (where == 0) {
                k.codes.put(key, value);
            } else if (where == T_DOUBLES && value + count <= doubles.length) {
                k.numbers.put(key, java.util.Arrays.copyOfRange(doubles, value, value + count));
            } else if (where == T_ASCII && ascii != null && value < ascii.length()) {
                k.texts.put(key, ascii.substring(value, Math.min(ascii.length(), value + count)).replaceAll("[|\\s]+$", ""));
            }
        }
        return k;
    }

    boolean isEmpty() {
        return codes.isEmpty() && numbers.isEmpty() && texts.isEmpty();
    }

    int code(int key) {
        return codes.getOrDefault(key, 0);
    }

    /** EPSG-Nummer unter diesem Schlüssel oder 0. */
    int epsg(int key) {
        int v = code(key);
        return v > 0 && v < USER_DEFINED ? v : 0;
    }

    private double number(int key, double fallback) {
        double[] v = numbers.get(key);
        return v != null && v.length > 0 ? v[0] : codes.containsKey(key) ? codes.get(key) : fallback;
    }

    private boolean has(int key) {
        return numbers.containsKey(key) || codes.containsKey(key);
    }

    /** Name des Systems aus der Datei oder {@code null}. */
    String citation() {
        for (int key : new int[] {PCS_CITATION, CITATION, GEOG_CITATION}) {
            String s = texts.get(key);
            if (s != null && !s.isBlank() && !s.startsWith("ESRI PE String")) {
                return s;
            }
        }
        return null;
    }

    GeoReference.Model model() {
        return switch (code(MODEL_TYPE)) {
            case 1 -> GeoReference.Model.PROJECTED;
            case 2 -> GeoReference.Model.GEOGRAPHIC;
            case 3 -> GeoReference.Model.GEOCENTRIC;
            default -> code(PROJECTED) > 0 ? GeoReference.Model.PROJECTED
                    : code(GEOGRAPHIC) > 0 ? GeoReference.Model.GEOGRAPHIC : GeoReference.Model.UNKNOWN;
        };
    }

    /** Das beschriebene Koordinatensystem oder {@code null}. */
    Crs crs() {
        GeoReference.Model model = model();
        if (model != GeoReference.Model.PROJECTED && model != GeoReference.Model.GEOGRAPHIC) {
            return null;
        }
        boolean projected = model == GeoReference.Model.PROJECTED;
        Crs known = CrsRegistry.find(epsg(projected ? PROJECTED : GEOGRAPHIC));
        if (known != null) {
            // Ältere Programme nennen das System in Metern, schreiben die Koordinaten aber in Fuß
            double unit = projected ? linearUnit() : 0;
            return unit > 0 && known.isComputable() ? CrsBuilder.withUnit(known, unit) : known;
        }
        for (int key : new int[] {CITATION, PCS_CITATION, GEOG_CITATION}) {
            String s = texts.get(key);
            if (s != null && s.startsWith("ESRI PE String = ")) {
                Crs c = WktReader.read(s.substring(17));
                if (c != null) {
                    return c;
                }
            }
        }
        CrsBuilder b = new CrsBuilder().name(citation());
        double degrees = angularUnit();
        datum(b, degrees);
        if (projected) {
            double unit = linearUnit();
            b.unit(unit > 0 ? unit : 1);
            projection(b, degrees, unit > 0 ? unit : 1);
        } else {
            b.gon(Math.abs(degrees - 0.9) < 1e-9);
        }
        return b.build();
    }

    /** Meter je Einheit, 0, wenn die Datei keine nennt. */
    private double linearUnit() {
        return code(LINEAR_UNIT) == USER_DEFINED ? number(LINEAR_UNIT_SIZE, 0) : metres(code(LINEAR_UNIT));
    }

    /** Meter je Einheit zu einer EPSG-Einheit, 0 für unbekannte. */
    static double metres(int unit) {
        return switch (unit) {
            case 9001 -> 1;
            case 9002 -> 0.3048;
            case 9003 -> 1200.0 / 3937;
            case 9005 -> 0.3047972654;
            case 9036 -> 1000;
            case 9037, 9084 -> 0.9143984146160288;
            case 9038 -> 20.1167651215526;
            case 9039 -> 0.201167651215526;
            case 9040 -> 0.914398530744441;
            case 9041 -> 0.304799510248147;
            case 9042 -> 20.11676512155263;
            case 9062 -> 0.914398530744441 * 22;
            case 9080 -> 0.304799510248147;
            case 9093 -> 1609.344;
            case 9094 -> 0.304799710181509;
            case 9096 -> 0.9144;
            case 9098 -> 0.201168;
            default -> 0;
        };
    }

    private double angularUnit() {
        return switch (code(ANGULAR_UNIT)) {
            case 9101 -> Math.toDegrees(1);
            case 9105, 9106 -> 0.9;
            default -> 1;
        };
    }

    private void datum(CrsBuilder b, double degrees) {
        if (numbers.containsKey(TO_WGS84)) {
            b.toWgs84(numbers.get(TO_WGS84));
        }
        if (b.datum(epsg(GEOGRAPHIC)) || b.datum(epsg(GEODETIC_DATUM))) {
            return;
        }
        String name = texts.get(GEOG_CITATION);
        if (name != null) {
            for (String part : name.split("\\|")) {
                b.datum(part.replaceFirst("^.*=\\s*", "").trim());
            }
        }
        double a = number(SEMI_MAJOR, 0);
        if (a > 0) {
            double minor = number(SEMI_MINOR, 0);
            double rf = number(INVERSE_FLATTENING, minor > 0 && minor < a ? a / (a - minor) : 0);
            b.ellipsoid(a, rf);
        } else if (!b.ellipsoid(epsg(ELLIPSOID)) && citationHints(b)) {
            return;
        }
        if (has(PRIME_MERIDIAN_LONG)) {
            b.primeMeridian(number(PRIME_MERIDIAN_LONG, 0) * degrees);
        } else if (epsg(PRIME_MERIDIAN) == 8903) {
            b.primeMeridian(2.33722917);
        }
    }

    /** Manche Dateien nennen das Bezugssystem nur im Namen, etwa „WGS 84 / UTM zone 32N“. */
    private boolean citationHints(CrsBuilder b) {
        String s = citation();
        return s != null && (b.datum(s.split(" / ")[0].trim()) || s.contains("WGS 84") && b.datum(4326) || s.contains("WGS84") && b.datum(4326));
    }

    private void projection(CrsBuilder b, double degrees, double unit) {
        int conversion = epsg(PROJECTION);
        if (conversion > 16000 && conversion <= 16060 || conversion > 16100 && conversion <= 16160) {
            b.utm(conversion % 100, conversion > 16100);
            return;
        }
        double lat0 = first(degrees, 0, 3081, 3085, 3089);
        double lon0 = first(degrees, 0, 3080, 3084, 3088, 3095);
        double lat1 = first(degrees, Double.NaN, 3078);
        double lat2 = first(degrees, Double.NaN, 3079);
        double east = first(unit, 0, 3082, 3086, 3090);
        double north = first(unit, 0, 3083, 3087, 3091);
        double k = first(1, 1, 3092, 3093);
        String kind = switch (code(METHOD)) {
            case 1 -> "tmerc";
            case 3, 9815 -> "omerc";
            case 5 -> "somerc";
            case 7 -> "merc";
            case 8, 9 -> "lcc";
            case 10 -> "laea";
            case 11 -> "aea";
            case 14, 15 -> "stere";
            case 16 -> "sterea";
            case 17 -> "eqc";
            case 18 -> "cass";
            case 24 -> "sinu";
            case 28 -> "cea";
            default -> "";
        };
        b.projection(kind);
        if (kind.isEmpty()) {
            return;
        }
        b.parameter("x_0", east);
        b.parameter("y_0", north);
        b.parameter(kind.equals("omerc") ? "lonc" : "lon_0", lon0);
        switch (kind) {
            case "lcc" -> {
                b.parameter("lat_0", lat0);
                b.parameter("lat_1", Double.isNaN(lat1) ? lat0 : lat1);
                if (code(METHOD) == 8 && !Double.isNaN(lat2)) {
                    b.parameter("lat_2", lat2);
                } else {
                    b.parameter("k", k);
                }
            }
            case "aea" -> {
                b.parameter("lat_0", lat0);
                b.parameter("lat_1", Double.isNaN(lat1) ? 0 : lat1);
                b.parameter("lat_2", Double.isNaN(lat2) ? Double.isNaN(lat1) ? 0 : lat1 : lat2);
            }
            case "stere" -> {
                // Bei der polaren Abbildung steht statt der Ursprungsbreite oft die Breite, in der der Maßstab stimmt
                boolean polar = code(METHOD) == 15;
                boolean atPole = Math.abs(Math.abs(lat0) - 90) < 1e-9;
                b.parameter("lat_0", polar ? Math.copySign(90, lat0 == 0 && !Double.isNaN(lat1) ? lat1 : lat0) : lat0);
                if (polar && !Double.isNaN(lat1) && Math.abs(Math.abs(lat1) - 90) > 1e-9) {
                    b.parameter("lat_ts", lat1);
                } else if (polar && !atPole && lat0 != 0) {
                    b.parameter("lat_ts", lat0);
                } else {
                    b.parameter("k", k);
                }
            }
            case "merc" -> {
                if (!Double.isNaN(lat1) && lat1 != 0) {
                    b.parameter("lat_ts", lat1);
                } else {
                    b.parameter("k", k);
                }
            }
            case "eqc", "cea" -> {
                if (kind.equals("eqc")) {
                    b.parameter("lat_0", lat0);
                }
                b.parameter("lat_ts", Double.isNaN(lat1) ? 0 : lat1);
            }
            case "omerc" -> {
                double alpha = first(degrees, 90, 3094);
                b.parameter("lat_0", lat0);
                b.parameter("alpha", alpha);
                b.parameter("gamma", first(degrees, alpha, 3096));
                b.parameter("k", k);
                if (code(METHOD) == 3) {
                    b.parameter("no_uoff", 1);
                }
            }
            case "sinu" -> { }
            default -> {
                b.parameter("lat_0", lat0);
                if (!kind.equals("laea") && !kind.equals("cass")) {
                    b.parameter("k", k);
                }
            }
        }
    }

    private double first(double factor, double fallback, int... keys) {
        for (int k : keys) {
            if (has(k)) {
                return number(k, 0) * factor;
            }
        }
        return fallback;
    }

    // ------------------------------------------------------------------ Schreiben

    /**
     * Die drei Felder einer Datei.
     *
     * @param directory Kopf und je Schlüssel vier Zahlen
     * @param ascii     Texte, jeder mit „|“ abgeschlossen
     */
    record Block(int[] directory, double[] doubles, String ascii) { }

    /** Diese Schlüssel wieder als Felder, mit der angegebenen Art der Zellen; sonst so, wie sie gelesen wurden. */
    Block block(boolean point) {
        GeoKeys k = new GeoKeys();
        k.codes.putAll(codes);
        k.numbers.putAll(numbers);
        k.texts.putAll(texts);
        k.codes.put(RASTER_TYPE, point ? 2 : 1);
        return k.pack();
    }

    private Block pack() {
        TreeMap<Integer, int[]> entries = new TreeMap<>();
        List<Double> doubles = new ArrayList<>();
        StringBuilder ascii = new StringBuilder();
        codes.forEach((key, v) -> entries.put(key, new int[] {key, 0, 1, v}));
        numbers.forEach((key, v) -> {
            entries.put(key, new int[] {key, T_DOUBLES, v.length, doubles.size()});
            for (double d : v) {
                doubles.add(d);
            }
        });
        texts.forEach((key, v) -> {
            String t = v + "|";
            entries.put(key, new int[] {key, T_ASCII, t.length(), ascii.length()});
            ascii.append(t);
        });
        int[] dir = new int[4 + 4 * entries.size()];
        dir[0] = 1;
        dir[1] = 1;
        dir[2] = entries.containsKey(VERTICAL) ? 1 : 0;
        dir[3] = entries.size();
        int i = 4;
        for (int[] e : entries.values()) {
            System.arraycopy(e, 0, dir, i, 4);
            i += 4;
        }
        return new Block(dir, doubles.stream().mapToDouble(Double::doubleValue).toArray(), ascii.toString());
    }

    /**
     * Beschreibt ein Koordinatensystem so, wie GDAL es täte: Systeme aus dem Register nur mit ihrer Nummer, andere mit
     * Bezugssystem, Abbildung und allen Parametern.
     *
     * @param vertical     EPSG-Nummer des Höhensystems oder 0
     * @param verticalUnit EPSG-Nummer der Höheneinheit oder 0
     * @return {@code null}, wenn sich die Abbildung nicht in Schlüsseln ausdrücken lässt
     */
    static Block of(Crs crs, int vertical, int verticalUnit) {
        GeoKeys k = new GeoKeys();
        boolean geographic = crs.isGeographic();
        Crs.Parts p = crs.parts();
        k.codes.put(MODEL_TYPE, geographic ? 2 : 1);
        k.codes.put(RASTER_TYPE, 1);
        k.codes.put(ANGULAR_UNIT, p.gon() ? 9105 : 9102);
        if (vertical > 0) {
            k.codes.put(VERTICAL, vertical);
            if (verticalUnit > 0) {
                k.codes.put(VERTICAL_UNIT, verticalUnit);
            }
        }
        Crs registered = crs.getCode() > 0 ? CrsRegistry.find(crs.getCode()) : null;
        if (registered != null) {
            if (geographic) {
                k.codes.put(GEOGRAPHIC, crs.getCode());
                k.texts.put(GEOG_CITATION, crs.getName());
            } else {
                k.codes.put(PROJECTED, crs.getCode());
                k.texts.put(CITATION, crs.getName());
                k.texts.put(GEOG_CITATION, p.datum());
                k.unit(crs.getMetresPerUnit());
            }
            return k.pack();
        }
        k.texts.put(CITATION, crs.getName());
        if (p.geographic() > 0 && CrsRegistry.find(p.geographic()) != null) {
            k.codes.put(GEOGRAPHIC, p.geographic());
        } else {
            k.codes.put(GEOGRAPHIC, USER_DEFINED);
            k.codes.put(GEODETIC_DATUM, USER_DEFINED);
            k.codes.put(ELLIPSOID, USER_DEFINED);
            k.texts.put(GEOG_CITATION, "GCS Name = " + p.datum() + "|Datum = " + p.datum() + "|Primem = " + (p.primeMeridian() == 0 ? "Greenwich" : "eigener"));
            k.numbers.put(SEMI_MAJOR, new double[] {p.semiMajor()});
            if (p.inverseFlattening() > 0) {
                k.numbers.put(INVERSE_FLATTENING, new double[] {p.inverseFlattening()});
            } else {
                k.numbers.put(SEMI_MINOR, new double[] {p.semiMajor()});
            }
            k.numbers.put(PRIME_MERIDIAN_LONG, new double[] {p.primeMeridian() / (p.gon() ? 0.9 : 1)});
            if (p.toWgs84() != null) {
                k.numbers.put(TO_WGS84, p.toWgs84());
            }
        }
        if (!geographic) {
            k.codes.put(PROJECTED, USER_DEFINED);
            k.codes.put(PROJECTION, USER_DEFINED);
            k.unit(crs.getMetresPerUnit());
            if (!k.projection(p, crs.getMetresPerUnit())) {
                return null;
            }
        }
        return k.pack();
    }

    private void unit(double metres) {
        for (int code : new int[] {9001, 9002, 9003, 9036}) {
            if (Math.abs(metres(code) - metres) < 1e-12 * metres) {
                codes.put(LINEAR_UNIT, code);
                return;
            }
        }
        codes.put(LINEAR_UNIT, USER_DEFINED);
        numbers.put(LINEAR_UNIT_SIZE, new double[] {metres});
    }

    /** Abbildung und Parameter, die Umkehrung von {@link #projection(CrsBuilder, double, double)}. */
    private boolean projection(Crs.Parts p, double unit) {
        Map<String, Double> q = new java.util.HashMap<>(p.parameters());
        String kind = p.projection();
        if (kind.equals("utm")) {
            kind = "tmerc";
            q.put("lon_0", q.getOrDefault("zone", 1.0) * 6 - 183);
            q.put("k", 0.9996);
            q.put("x_0", 500000.0);
            q.put("y_0", q.containsKey("south") ? 10000000.0 : 0);
        }
        double a = p.gon() ? 1 / 0.9 : 1;
        double lat0 = q.getOrDefault("lat_0", 0.0) * a;
        double lon0 = q.getOrDefault(kind.equals("omerc") ? "lonc" : "lon_0", 0.0) * a;
        double k0 = q.getOrDefault("k", q.getOrDefault("k_0", 1.0));
        int method = switch (kind) {
            case "tmerc" -> 1;
            case "omerc" -> q.containsKey("no_uoff") ? 3 : 9815;
            case "somerc" -> 5;
            case "merc" -> 7;
            case "lcc" -> q.containsKey("lat_2") ? 8 : 9;
            case "laea" -> 10;
            case "aea" -> 11;
            case "stere" -> Math.abs(Math.abs(q.getOrDefault("lat_0", 0.0)) - 90) < 1e-9 ? 15 : 14;
            case "sterea" -> 16;
            case "eqc" -> 17;
            case "cass" -> 18;
            case "sinu" -> 24;
            case "cea" -> 28;
            default -> 0;
        };
        if (method == 0 || q.containsKey("R")) {
            return false;
        }
        codes.put(METHOD, method);
        put(3082, q.getOrDefault("x_0", 0.0) / unit);
        put(3083, q.getOrDefault("y_0", 0.0) / unit);
        switch (method) {
            case 8 -> {
                put(3078, q.get("lat_1") * a);
                put(3079, q.get("lat_2") * a);
                put(3084, lon0);
                put(3085, lat0);
                numbers.put(3086, numbers.remove(3082));
                numbers.put(3087, numbers.remove(3083));
            }
            case 9 -> {
                put(3080, lon0);
                put(3081, q.getOrDefault("lat_1", q.getOrDefault("lat_0", 0.0)) * a);
                put(3092, k0);
            }
            case 11 -> {
                put(3078, q.getOrDefault("lat_1", 0.0) * a);
                put(3079, q.getOrDefault("lat_2", 0.0) * a);
                put(3080, lon0);
                put(3081, lat0);
            }
            case 10, 14 -> {
                put(3088, lon0);
                put(3089, lat0);
                if (method == 14) {
                    put(3092, k0);
                }
            }
            case 15 -> {
                put(3095, lon0);
                if (q.containsKey("lat_ts")) {
                    put(3081, q.get("lat_ts") * a);
                } else {
                    put(3081, lat0);
                    put(3092, k0);
                }
            }
            case 7 -> {
                put(3080, lon0);
                if (q.containsKey("lat_ts") && q.get("lat_ts") != 0) {
                    put(3078, q.get("lat_ts") * a);
                } else {
                    put(3092, k0);
                }
            }
            case 17, 28 -> {
                put(3080, lon0);
                put(3078, q.getOrDefault("lat_ts", 0.0) * a);
                if (method == 17) {
                    put(3081, lat0);
                }
            }
            case 3, 9815 -> {
                put(3088, lon0);
                put(3089, lat0);
                put(3094, q.getOrDefault("alpha", 90.0) * a);
                put(3096, q.getOrDefault("gamma", q.getOrDefault("alpha", 90.0)) * a);
                put(3092, k0);
            }
            case 24 -> put(3080, lon0);
            default -> { // 1, 5, 16, 18
                put(3080, lon0);
                put(3081, lat0);
                if (method != 18) {
                    put(3092, k0);
                }
            }
        }
        return true;
    }

    private void put(int key, double value) {
        numbers.put(key, new double[] {value});
    }
}
