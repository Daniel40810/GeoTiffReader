package com.dan.geotiff;

import java.io.IOException;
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
}
