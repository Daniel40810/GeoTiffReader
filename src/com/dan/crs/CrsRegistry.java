package com.dan.crs;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Verzeichnis der Koordinatensysteme des EPSG-Registers ({@code epsg.txt}
 * neben dieser Klasse). Es wird beim ersten Zugriff einmal gelesen.
 */
public final class CrsRegistry {

    private static final CrsRegistry INSTANCE = new CrsRegistry();

    /** WGS 84, Länge und Breite in Grad. */
    public static final int WGS84 = 4326;

    private record Row(String name, int datum, String definition, double unit, double[] area) { }

    private final Map<Integer, Row> rows = new TreeMap<>();
    private final Map<Integer, Datum> datums = new HashMap<>();
    private final Map<Integer, Integer> byDatumCode = new HashMap<>();
    private final Map<Integer, Ellipsoid> ellipsoids = new HashMap<>();
    private final Map<String, List<Integer>> byDatumName = new HashMap<>();
    private final Map<Integer, Crs> cache = new HashMap<>();
    private Map<String, List<Integer>> byDefinition;

    private CrsRegistry() {
        try (InputStream in = CrsRegistry.class.getResourceAsStream("epsg.txt")) {
            if (in == null) {
                throw new IllegalStateException("Das Verzeichnis der Koordinatensysteme fehlt im Programm (Clean and Build)");
            }
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String[] datum = null;
            List<Datum.Shift> shifts = new ArrayList<>();
            boolean ballpark = false;
            for (String line = r.readLine(); line != null; line = r.readLine()) {
                if (line.startsWith("#")) {
                    continue;
                }
                String[] f = line.split("\\|", -1);
                if (f[0].equals("T")) {
                    if (f[1].equals("b")) {
                        ballpark = true;
                    } else {
                        shifts.add(Datum.Shift.parse(f[1], Double.parseDouble(f[2]), area(f[3])));
                    }
                    continue;
                }
                if (datum != null) {
                    datum(datum, shifts, ballpark);
                    datum = null;
                    shifts.clear();
                    ballpark = false;
                }
                if (f[0].equals("D")) {
                    datum = f;
                } else {
                    rows.put(Integer.valueOf(f[0]), new Row(f[1], Integer.parseInt(f[2]), f[3],
                            f[4].isEmpty() ? 1 : Double.parseDouble(f[4]), area(f[5])));
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private void datum(String[] f, List<Datum.Shift> shifts, boolean ballpark) {
        int code = Integer.parseInt(f[1]);
        Ellipsoid ell = Ellipsoid.ofInverseFlattening(Double.parseDouble(f[3]), Double.parseDouble(f[4]));
        datums.put(code, new Datum(code, f[7].isEmpty() ? 0 : Integer.parseInt(f[7]), f[2], ell, Double.parseDouble(f[5]), f[6].equals("g"), shifts, ballpark));
        if (!f[7].isEmpty()) {
            byDatumCode.putIfAbsent(Integer.valueOf(f[7]), code);
            ellipsoids.putIfAbsent(Integer.valueOf(f[8]), ell);
            for (String n : f[9].split(";")) {
                named(n, code);
            }
        }
        named(f[2], code);
    }

    private void named(String name, int code) {
        List<Integer> l = byDatumName.computeIfAbsent(key(name), k -> new ArrayList<>(1));
        if (!l.contains(code)) {
            l.add(code);
        }
    }

    private static double[] area(String s) {
        if (s.isEmpty()) {
            return null;
        }
        String[] v = s.split(",");
        return new double[] {Double.parseDouble(v[0]), Double.parseDouble(v[1]), Double.parseDouble(v[2]), Double.parseDouble(v[3])};
    }

    /** Das System zu einer EPSG-Nummer oder {@code null}. */
    public static Crs find(int epsg) {
        return INSTANCE.get(epsg);
    }

    /** WGS 84, das System der Satellitennavigation. */
    public static Crs wgs84() {
        return INSTANCE.get(WGS84);
    }

    private synchronized Crs get(int epsg) {
        Row r = rows.get(epsg);
        return r == null ? null : cache.computeIfAbsent(epsg, k -> new Crs(epsg, r.name, datums.get(r.datum), r.definition, r.unit, r.area));
    }

    /**
     * Systeme, deren Nummer mit dem Text beginnt oder deren Name alle seine Wörter enthält. Veraltete stehen hinten.
     *
     * @param lon Ort, für den das System taugen soll, oder {@code NaN}
     */
    public static List<Crs> search(String text, double lon, double lat, int limit) {
        String[] words = fold(text.trim()).replaceFirst("^epsg:?\\s*", "").split("[\\s/]+");
        List<Integer> hits = new ArrayList<>();
        for (Map.Entry<Integer, Row> e : INSTANCE.rows.entrySet()) {
            Row r = e.getValue();
            if (r.definition.isEmpty() || !Double.isNaN(lon) && !Area.contains(r.area, lon, lat)) {
                continue;
            }
            String name = fold(r.name) + synonyms(r);
            boolean all = true;
            for (String w : words) {
                all &= name.contains(w) || words.length == 1 && String.valueOf(e.getKey()).startsWith(w);
            }
            if (all) {
                hits.add(e.getKey());
            }
        }
        hits.sort(Comparator.comparing((Integer c) -> INSTANCE.rows.get(c).name.endsWith("(veraltet)"))
                .thenComparing(c -> swapped(INSTANCE.rows.get(c).name)));
        List<Crs> out = new ArrayList<>();
        for (int c : hits.subList(0, Math.min(limit, hits.size()))) {
            out.add(find(c));
        }
        return out;
    }

    /** Kleinbuchstaben ohne Umlaute: „Gauß-Krüger“ findet „Gauss-Kruger“. */
    private static String fold(String s) {
        return s.toLowerCase(Locale.ROOT).replace("ß", "ss").replace("ue", "u").replace('ü', 'u').replace('ä', 'a').replace('ö', 'o');
    }

    /** Gebräuchliche Namen, die im Register nicht vorkommen. */
    private static String synonyms(Row r) {
        return r.definition.startsWith("webmerc") ? " web mercator google osm" : r.definition.startsWith("laea") ? " laea europa azimutal"
                : r.definition.equals("longlat") ? " lange breite grad" : "";
    }

    /**
     * Die gebräuchlichen Systeme für einen Ort (Grad): WGS 84, UTM mit WGS 84 und – in Europa – ETRS89, LAEA Europa,
     * Web Mercator und die Landessysteme, kleine Gebiete zuerst.
     */
    public static List<Crs> suitable(double lon, double lat) {
        List<Integer> codes = new ArrayList<>(List.of(WGS84));
        int zone = (int) Math.floor((lon + 180) / 6) % 60 + 1;
        if (Math.abs(lat) < 84) {
            codes.add((lat < 0 ? 32700 : 32600) + zone);
        }
        for (int c : new int[] {25800 + zone, 3034, 3035, 3857}) {
            Row r = INSTANCE.rows.get(c);
            if (r != null && Area.contains(r.area, lon, lat)) {
                codes.add(c);
            }
        }
        List<Integer> local = new ArrayList<>();
        for (Map.Entry<Integer, Row> e : INSTANCE.rows.entrySet()) {
            Row r = e.getValue();
            if (!r.definition.isEmpty() && !r.definition.equals("longlat") && !r.name.endsWith("(veraltet)")
                    && Area.contains(r.area, lon, lat) && Area.width(r.area) < 40 && !codes.contains(e.getKey())) {
                local.add(e.getKey());
            }
        }
        local.sort(Comparator.comparingDouble((Integer c) -> Area.size(INSTANCE.rows.get(c).area)).thenComparing(c -> c));
        codes.addAll(local);
        List<Crs> out = new ArrayList<>();
        for (int c : codes) {
            out.add(find(c));
        }
        return out;
    }

    /** Zahl der Systeme, die sich umrechnen lassen. */
    public static int size() {
        return (int) INSTANCE.rows.values().stream().filter(r -> !r.definition.isEmpty()).count();
    }

    /** Alle Nummern, auch solcher Systeme, deren Abbildung nicht eingebaut ist. */
    public static Collection<Integer> codes() {
        return Collections.unmodifiableCollection(INSTANCE.rows.keySet());
    }

    // ------------------------------------------------------------------ für selbst definierte Systeme

    /** Bezugssystem zur Nummer des Datums (etwa 6314) oder des geografischen Systems (4314), sonst {@code null}. */
    static Datum datum(int code) {
        Datum d = INSTANCE.datums.get(code);
        if (d == null) {
            Integer g = INSTANCE.byDatumCode.get(code);
            d = g == null ? null : INSTANCE.datums.get(g);
        }
        return d;
    }

    /** Alle Bezugssysteme dieses Namens; gültige vor veralteten. */
    static List<Datum> datums(String name) {
        List<Datum> out = new ArrayList<>();
        for (int c : INSTANCE.byDatumName.getOrDefault(key(name), List.of())) {
            Row r = INSTANCE.rows.get(c);
            out.add(r != null && r.name.endsWith("(veraltet)") ? out.size() : 0, INSTANCE.datums.get(c));
        }
        return out;
    }

    static Ellipsoid ellipsoid(int code) {
        return INSTANCE.ellipsoids.get(code);
    }

    /** Namen ohne Groß- und Kleinschreibung, Trennzeichen und das „D_“ und „GCS_“ der ESRI-Schreibweise. */
    private static String key(String name) {
        String s = name.startsWith("D_") ? name.substring(2) : name.startsWith("GCS_") ? name.substring(4) : name;
        return s.toLowerCase(Locale.ROOT).replaceAll("\\bensemble$", "").replaceAll("[^a-z0-9+]", "");
    }

    /**
     * Das System des Registers, das dieselbe Abbildung auf demselben Bezugssystem beschreibt, sonst {@code crs} selbst.
     * Dateien nennen oft nur die Einzelheiten und nicht die Nummer.
     */
    static Crs identify(Crs crs) {
        if (crs.datum().code == 0) {
            return crs;
        }
        if (crs.isGeographic()) {
            Crs same = find(crs.datum().code);
            return same != null && same.isGeographic() ? same : crs;
        }
        synchronized (INSTANCE) {
            if (INSTANCE.byDefinition == null) {
                INSTANCE.byDefinition = new HashMap<>();
                for (Map.Entry<Integer, Row> e : INSTANCE.rows.entrySet()) {
                    Row r = e.getValue();
                    if (!r.definition.isEmpty() && !r.definition.equals("longlat")) {
                        INSTANCE.byDefinition.computeIfAbsent(signature(INSTANCE.datums.get(r.datum), r.definition, r.unit), k -> new ArrayList<>()).add(e.getKey());
                    }
                }
            }
        }
        List<Integer> hits = INSTANCE.byDefinition.get(signature(crs.datum(), crs.definition(), crs.getMetresPerUnit()));
        if (hits == null) {
            return crs;
        }
        // Mehrere Nummern für dasselbe: gültige vor veralteten, 31467 vor der Fassung „(E-N)“ 5677, sonst die mit dem ähnlichsten Namen, sonst die kleinste
        int best = 0;
        double rank = -1;
        String wanted = key(crs.getName());
        for (int c : hits) {
            String n = INSTANCE.rows.get(c).name;
            double v = (n.endsWith("(veraltet)") ? 0 : 1000) - (swapped(n) ? 200 : 0) + (key(n).equals(wanted) ? 500 : 0) + common(key(n), wanted);
            if (v > rank) {
                rank = v;
                best = c;
            }
        }
        return find(best);
    }

    /** Zweitfassungen mit ausdrücklich genannter Achsenfolge; hier ist die Folge immer Ost, Nord. */
    private static boolean swapped(String name) {
        return name.endsWith("E-N)") || name.endsWith("N-E)");
    }

    private static int common(String a, String b) {
        int n = 0;
        while (n < a.length() && n < b.length() && a.charAt(n) == b.charAt(n)) {
            n++;
        }
        return n;
    }

    private static String signature(Datum datum, String definition, double unit) {
        Map<String, Double> p = new TreeMap<>(Projection.parameters(definition));
        String kind = definition.split(" ", 2)[0];
        if (kind.equals("utm")) {
            kind = "tmerc";
            double zone = p.remove("zone");
            p.put("lon_0", zone * 6 - 183);
            p.put("k", 0.9996);
            p.put("x_0", 500000.0);
            if (p.remove("south") != null) {
                p.put("y_0", 10000000.0);
            }
        }
        if (p.containsKey("k_0")) {
            p.put("k", p.remove("k_0"));
        }
        if (kind.equals("lcc") && (!p.containsKey("lat_2") || p.get("lat_2").equals(p.get("lat_1")))) {
            p.remove("lat_2");
            p.putIfAbsent("lat_1", p.getOrDefault("lat_0", 0.0));
        } else if (kind.equals("lcc") && p.get("lat_1") < p.get("lat_2")) {
            p.put("lat_2", p.put("lat_1", p.get("lat_2")));
        }
        if (kind.equals("omerc") && !p.containsKey("gamma") && p.containsKey("alpha")) {
            p.put("gamma", p.get("alpha"));
        }
        p.computeIfPresent("alpha", (k, v) -> (v + 360) % 360);
        p.computeIfPresent("gamma", (k, v) -> (v + 360) % 360);
        if (kind.equals("webmerc")) {
            p.clear();
        }
        if (datum.ellipsoid.f() == 0 && p.getOrDefault("R", 0.0) == datum.ellipsoid.a()) {
            p.remove("R");
        }
        StringBuilder sb = new StringBuilder().append(datum.frame != 0 ? datum.frame : datum.code).append(' ').append(kind);
        p.forEach((k, v) -> {
            boolean scale = k.equals("k");
            if (scale ? Math.abs(v - 1) < 1e-11 : Math.abs(v) < 1e-9) {
                return;
            }
            boolean length = k.equals("x_0") || k.equals("y_0");
            // Längen auf Zentimeter, Winkel auf 1e-7 Grad, Maßstäbe auf 1e-9: so weit runden die Programme verschieden
            sb.append(' ').append(k).append('=').append(Math.round(v * (length ? 100 : scale ? 1e9 : 1e7)));
        });
        return sb.append(" u=").append(Math.round(unit * 1e8)).toString();
    }
}
