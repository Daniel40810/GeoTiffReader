package com.dan.studio;

import java.awt.Dimension;
import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.zip.GZIPInputStream;

import com.dan.f3dterrain.TestTiff;
import com.dan.geotiff.GeoTiffFile;
import com.dan.layer.Colouring;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.Palettes;
import com.dan.layer.Prober.Probe;
import com.dan.layer.SceneFrame;
import com.dan.layer.Style;
import com.dan.map.MapRenderer;
import com.dan.raster.Analysis;
import com.dan.raster.Analysis.Gradient;
import com.dan.raster.Analysis.Kind;
import com.dan.raster.Analysis.Variant;
import com.dan.raster.Contours;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.RasterLoader;
import com.dan.raster.RasterLocation;
import com.dan.raster.Summary;

/**
 * Prüflauf der Phase 6 (Auswertung), in NetBeans mit Umschalt+F6. Dauert je
 * nach Rechner 30 bis 90 Sekunden und braucht vorübergehend rund 600 MB im
 * Ordner für Zwischendateien.
 * <p>
 * Die Sollwerte stammen aus drei Quellen: von GDAL (Dateien in
 * {@code test/daten/auswertung}, erzeugt mit
 * {@code tools/pruefdaten_auswertung.py}), von Körpern, deren Neigung und
 * Krümmung feststehen, und von einer zweiten, einfachen Rechnung hier im
 * Prüflauf.
 */
public final class Phase6Check extends Bench {

    private static final Path DATA = Path.of("test/daten/auswertung");
    private static final String[] FILES = {"berg", "loecher", "rechteck", "ganzzahl", "utm", "grad", "mercator"};
    private static final int HEAP = 768;

    private Phase6Check() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 2) {
            measure(Path.of(args[0]), Analysis.of(Kind.valueOf(args[1])));
            return;
        }
        run("Phase6Check", () -> {
            System.out.println("Gegen GDAL, Zelle für Zelle");
            gdal();
            contours();
            statistics();
            System.out.println("\nKörper mit bekannter Neigung und Krümmung");
            planes();
            latitude();
            curvature();
            cone();
            System.out.println("\nGroße Raster");
            windows();
            large();
            System.out.println("\nIm Programm");
            write();
            launch();
            ui(() -> {
                for (StudioSettings.Extra e : StudioSettings.Extra.values()) {
                    studio.settings.setShown(e, false);
                }
                studio.canvas.setShowOverlay(false);
            });
            layers();
            colours();
            lines();
            terrain();
            settings();
            dialog();
            project();
            endurance();
        });
    }

    private static String say(String format, Object... a) {
        return String.format(Locale.GERMANY, format, a);
    }

    // ------------------------------------------------------------------ Gegen GDAL

    /** Wie weit zwei Werte auseinanderliegen; Richtungen auf dem kürzeren Weg. */
    private static double off(Kind kind, double a, double b) {
        double d = Math.abs(a - b);
        return kind == Kind.ASPECT ? Math.min(d, 360 - d) : d;
    }

    private static void gdal() throws Exception {
        TreeMap<String, double[]> worst = new TreeMap<>();
        TreeMap<String, List<String>> wrong = new TreeMap<>();
        List<String> order = new ArrayList<>();
        for (String name : FILES) {
            try (GeoTiffFile should = GeoTiffFile.open(DATA.resolve(name + "_soll.tif"))) {
                for (int b = 0; b < should.getBandCount(); b++) {
                    String title = should.getMetadata().getDescription(b);
                    String[] t = title.split(" ");
                    Analysis a = new Analysis(Kind.valueOf(t[0]), Variant.valueOf(t[1]), Gradient.valueOf(t[2]), 200, 30, t[0].equals("HILLSHADE") ? 2 : 1);
                    String key = a.kind() + ", " + a.variant() + (a.kind().usesGradient() ? ", n" + a.gradient().toString().substring(1) : "");
                    if (!order.contains(key)) {
                        order.add(key);
                    }
                    double[] w = worst.computeIfAbsent(key, k -> new double[4]);
                    List<String> bad = wrong.computeIfAbsent(key, k -> new ArrayList<>());
                    double[] v = should.readBand(b);
                    int nx = should.getWidth();
                    int ny = should.getHeight();
                    try (Raster r = RasterLoader.load(DATA.resolve(name + ".tif"), 0, a)) {
                        for (int i = 0; i < v.length; i++) {
                            int x = i % nx;
                            int y = i / nx;
                            if ((x == 0 || x == nx - 1) && (y == 0 || y == ny - 1)) {
                                continue; // an den vier Ecken ergänzt GDAL nur nach einer Seite
                            }
                            float mine = r.getElevation(x, y);
                            if (Float.isNaN(mine) != Double.isNaN(v[i])) {
                                bad.add(name + " " + x + "|" + y + ": " + mine + " statt " + v[i]);
                            } else if (!Float.isNaN(mine)) {
                                double d = off(a.kind(), mine, v[i]);
                                w[0] = Math.max(w[0], d);
                                w[1] += d > 0 ? 1 : 0;
                                w[2]++;
                            }
                            w[3]++;
                        }
                    }
                }
            }
        }
        for (String key : order) {
            double[] w = worst.get(key);
            boolean steps = key.startsWith("Schummerung");
            double limit = steps ? 1 : key.contains("Prozent") ? 0.02 : key.startsWith("Hang") ? 0.01 : 0.0005;
            report(say(steps ? "%s: %,.0f Zellen, höchstens %.0f Stufe Unterschied, bei %.2f %% der Zellen" : "%s: %,.0f Zellen, größte Abweichung %.5f", key, w[3], w[0], 100 * w[1] / w[2]),
                    wrong.get(key).isEmpty() && w[0] <= limit && (!steps || w[1] < 0.02 * w[2]), wrong.get(key).stream().limit(3).toList() + " " + w[0]);
        }
    }

    private record Line(double level, double[] xy) {
        double length() {
            double s = 0;
            for (int i = 2; i < xy.length; i += 2) {
                s += Math.hypot(xy[i] - xy[i - 2], xy[i + 1] - xy[i - 1]);
            }
            return s;
        }
    }

    private static List<Line> trace(Raster r, double step, double... window) throws IOException {
        List<Line> out = new ArrayList<>();
        RasterGrid g = window.length == 0 ? r.overview(1 << 22) : r.window(window[0], window[1], window[2], window[3], 1 << 22);
        Contours.trace(g, r.getWidth(), r.getHeight(), step, (k, xy, n, closed) -> {
            double[] p = Arrays.copyOf(xy, 2 * n);
            if (closed && !(p[0] == p[2 * n - 2] && p[1] == p[2 * n - 1])) {
                throw new IllegalStateException("Als geschlossen gemeldet, aber offen");
            }
            out.add(new Line(k * step, p));
        });
        return out;
    }

    /** Größter Abstand eines Punktes der einen Linien von den anderen auf derselben Höhe. */
    private static double apart(List<Line> from, List<Line> to) {
        double worst = 0;
        for (Line a : from) {
            for (int i = 0; i < a.xy.length; i += 2) {
                double best = Double.MAX_VALUE;
                for (Line b : to) {
                    for (int k = 2; k < b.xy.length && Math.abs(a.level - b.level) < 1e-6; k += 2) {
                        best = Math.min(best, distance(a.xy[i], a.xy[i + 1], b.xy[k - 2], b.xy[k - 1], b.xy[k], b.xy[k + 1]));
                    }
                }
                worst = Math.max(worst, best);
            }
        }
        return worst;
    }

    private static double distance(double x, double y, double x0, double y0, double x1, double y1) {
        double dx = x1 - x0;
        double dy = y1 - y0;
        double l = dx * dx + dy * dy;
        double t = l == 0 ? 0 : Math.max(0, Math.min(1, ((x - x0) * dx + (y - y0) * dy) / l));
        return Math.hypot(x0 + t * dx - x, y0 + t * dy - y);
    }

    private static void contours() throws Exception {
        TreeMap<String, List<Line>> should = new TreeMap<>();
        TreeMap<String, Double> steps = new TreeMap<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new GZIPInputStream(Files.newInputStream(DATA.resolve("hoehenlinien.csv.gz"))), StandardCharsets.US_ASCII))) {
            for (String l = in.readLine(); l != null; l = in.readLine()) {
                String[] t = l.split(";");
                steps.put(t[0], Double.valueOf(t[1]));
                should.computeIfAbsent(t[0], k -> new ArrayList<>()).add(new Line(Double.parseDouble(t[2]), Arrays.stream(t[3].split(" ")).mapToDouble(Double::parseDouble).toArray()));
            }
        }
        double far = 0;
        double length = 0;
        double more = 0;
        int[] saddles = {0};
        int count = 0;
        List<String> numbers = new ArrayList<>();
        for (String name : FILES) {
            try (Raster r = RasterLoader.load(DATA.resolve(name + ".tif"), 0)) {
                List<Line> mine = trace(r, steps.get(name));
                List<Line> gdal = should.get(name);
                far = Math.max(far, Math.max(apart(mine, gdal), apart(gdal, mine)));
                double a = mine.stream().mapToDouble(Line::length).sum();
                double b = gdal.stream().mapToDouble(Line::length).sum();
                length += b;
                more = Math.max(more, Math.abs((a - saddles(r, steps.get(name), saddles)) / b - 1));
                count += gdal.size();
                if (!levels(mine).equals(levels(gdal))) {
                    numbers.add(name + ": " + levels(mine) + " statt " + levels(gdal));
                }
            }
        }
        report(say("Höhenlinien: %d Linien, zusammen %,.0f Zellen lang, kein Punkt mehr als %.5f Zellen neben der anderen Linie", count, length, far), far < 0.002, far);
        report(say("Höhenlinien: auf %.4f %% gleich lang, abgesehen von %d Sattelfeldern; dort entscheidet hier die Höhe der Mitte, GDAL verbindet immer gleich", 100 * more, saddles[0]),
                more < 1e-5 && saddles[0] > 10, more);
        report("Höhenlinien: dieselben Höhen, auch am Rand und neben Löchern", numbers.isEmpty(), numbers);
    }

    /**
     * In einem Sattelfeld liegen zwei gegenüberliegende Ecken über der Linie und zwei darunter; welche zusammenhängen, ist
     * Ansichtssache. Liefert, um wie viel länger die Linien dadurch hier sind als bei GDAL.
     */
    private static double saddles(Raster r, double step, int[] count) {
        double sum = 0;
        for (int y = 0; y + 1 < r.getHeight(); y++) {
            for (int x = 0; x + 1 < r.getWidth(); x++) {
                double ul = r.getElevation(x, y);
                double ur = r.getElevation(x + 1, y);
                double ll = r.getElevation(x, y + 1);
                double lr = r.getElevation(x + 1, y + 1);
                double all = ul + ur + ll + lr;
                for (double k = Math.ceil(Math.min(Math.min(ul, lr), Math.min(ur, ll)) / step); all == all && k * step <= Math.max(Math.max(ul, lr), Math.max(ur, ll)); k++) {
                    double l = k * step;
                    if (ul >= l == lr >= l && ur >= l == ll >= l && ul >= l != ur >= l) {
                        double top = (l - ul) / (ur - ul);
                        double bottom = (l - ll) / (lr - ll);
                        double left = (l - ul) / (ll - ul);
                        double right = (l - ur) / (lr - ur);
                        double always = Math.hypot(bottom, 1 - left) + Math.hypot(1 - top, right);
                        double other = Math.hypot(top, left) + Math.hypot(1 - bottom, 1 - right);
                        boolean high = all / 4 >= l;
                        sum += high == ul >= l ? 0 : other - always;
                        count[0]++;
                    }
                }
            }
        }
        return sum;
    }

    private static TreeSet<Double> levels(List<Line> lines) {
        TreeSet<Double> out = new TreeSet<>();
        lines.forEach(l -> out.add(l.level));
        return out;
    }

    private static void statistics() throws Exception {
        List<String> wrong = new ArrayList<>();
        double worst = 0;
        for (String l : Files.readAllLines(DATA.resolve("kennzahlen.csv"))) {
            String[] t = l.split(";");
            double[] v = Arrays.stream(t, 1, t.length).mapToDouble(Double::parseDouble).toArray();
            try (Raster r = RasterLoader.load(DATA.resolve(t[0] + ".tif"), 0)) {
                Summary s = Summary.of(r, v[4], v[5], v.length - 6);
                worst = Math.max(worst, Math.max(Math.abs(s.getMean() - v[2]), Math.abs(s.getDeviation() - v[3])));
                if (s.getMin() != v[0] || s.getMax() != v[1]) {
                    wrong.add(t[0] + ": Grenzen " + s.getMin() + " " + s.getMax());
                }
                for (int i = 0; i < v.length - 6; i++) {
                    if (s.getCount(i) != (long) v[i + 6]) {
                        wrong.add(t[0] + ", Klasse " + i + ": " + s.getCount(i) + " statt " + (long) v[i + 6]);
                    }
                }
            }
        }
        report(say("Kennzahlen: kleinster und größter Wert genau, Mittel und Standardabweichung auf %.1e, 7 Histogramme Klasse für Klasse gleich", worst),
                wrong.isEmpty() && worst < 1e-9, wrong + " " + worst);

        // Die eigene Einteilung des Programms, nachgezählt
        try (Raster r = RasterLoader.load(DATA.resolve("loecher.tif"), 0)) {
            Summary s = Summary.of(r, () -> false, null);
            double[] v = sorted(r);
            boolean good = s.getValid() == v.length && s.getEmpty() == r.getWidth() * r.getHeight() - v.length;
            for (int i = 0; i < s.getClassCount(); i++) {
                double lo = s.getLow(i);
                double hi = s.getLow(i + 1);
                good &= s.getCount(i) == Arrays.stream(v).filter(d -> d >= lo && d < hi).count();
            }
            double most = 0;
            for (int p = 1; p < 100; p++) {
                most = Math.max(most, Math.abs(s.percentile(p) - v[(int) Math.round(p / 100.0 * (v.length - 1))]));
            }
            report(say("Eigene Klassen mit runden Grenzen sind richtig gezählt, Perzentile höchstens %.2f m neben den sortierten Zellen", most), good && most < 0.5, most);
        }
        // Nord liegt in der Mitte zwischen 350 und 10 Grad
        TestTiff valley = new TestTiff(40, 40, (x, y) -> y * 10 + (x < 20 ? x : 40 - x));
        valley.epsg = 25832;
        valley.cellX = valley.cellY = 10;
        Path f = dir.resolve("richtung.tif");
        valley.write(f);
        try (Raster r = RasterLoader.load(f, 0, Analysis.of(Kind.ASPECT))) {
            Summary s = Summary.of(r, () -> false, null);
            report(say("Mittlere Richtung von Hängen nach Nordnordwest und Nordnordost: %.1f°, das arithmetische Mittel wäre %.0f°", s.getDirection(), s.getMean()),
                    off(Kind.ASPECT, s.getDirection(), 0) < 0.5 && s.getMean() > 100 && s.getFocus() > 0.95, s.getDirection() + " " + s.getFocus());
        }
    }

    private static double[] sorted(Raster r) {
        double[] v = new double[r.getWidth() * r.getHeight()];
        int n = 0;
        for (int i = 0; i < v.length; i++) {
            float e = r.getElevation(i % r.getWidth(), i / r.getWidth());
            if (e == e) {
                v[n++] = e;
            }
        }
        v = Arrays.copyOf(v, n);
        Arrays.sort(v);
        return v;
    }

    // ------------------------------------------------------------------ Körper

    /** Eine schiefe Ebene in jeder Lage, die ein Raster haben kann; gerechnet wird mit den Koordinaten der Karte. */
    private static void planes() throws Exception {
        double slope = 23;
        double to = 250;
        double tan = Math.tan(Math.toRadians(slope));
        double e = -tan * Math.sin(Math.toRadians(to));
        double n = -tan * Math.cos(Math.toRadians(to));
        double worstSlope = 0;
        double worstAspect = 0;
        List<String> bad = new ArrayList<>();
        double c = Math.cos(Math.toRadians(30)) * 10;
        double s = Math.sin(Math.toRadians(30)) * 10;
        double[][] all = {{500_000, 10, 0, 6_000_000, 0, -10}, {500_000, 10, 0, 6_000_000, 0, 10}, {500_000, -10, 0, 6_000_000, 0, -10}, {500_000, 25, 0, 6_000_000, 0, -4},
            {500_000, c, s, 6_000_000, s, -c}, {500_000, 0, 10, 6_000_000, 10, 0}, {500_000, 0, -10, 6_000_000, -10, 0}, {500_000, c, -2 * s, 6_000_000, -s, -2 * c}};
        String[] names = {"Norden oben", "Süden oben", "Osten links", "Zellen 25 × 4 m", "um 30° gedreht", "Zeilen und Spalten vertauscht", "ebenso, rückwärts", "gedreht und gestreckt"};
        for (int i = 0; i < all.length; i++) {
            double[] t = all[i];
            // Auf dem Mittelmeridian ist ein Kartenmeter 1/0,9996 Meter am Boden
            TestTiff f = new TestTiff(50, 40, (x, y) -> 300 + ((x + 0.5) * t[1] + (y + 0.5) * t[2]) / 0.9996 * e + ((x + 0.5) * t[4] + (y + 0.5) * t[5]) / 0.9996 * n);
            f.transform = t;
            Path p = dir.resolve("ebene" + i + ".tif");
            f.write(p);
            for (Gradient g : Gradient.values()) {
                try (Raster a = RasterLoader.load(p, 0, Analysis.of(Kind.SLOPE).withGradient(g)); Raster b = RasterLoader.load(p, 0, Analysis.of(Kind.ASPECT).withGradient(g))) {
                    double ws = 0;
                    double wa = 0;
                    for (int k = 0; k < 2000; k++) {
                        ws = Math.max(ws, Math.abs(a.getElevation(k % 50, k / 50) - slope));
                        wa = Math.max(wa, off(Kind.ASPECT, b.getElevation(k % 50, k / 50), to));
                    }
                    worstSlope = Math.max(worstSlope, ws);
                    worstAspect = Math.max(worstAspect, wa);
                    if (!(ws < 0.01 && wa < 0.01)) {
                        bad.add(names[i] + ", " + g + ": " + ws + "° und " + wa + "°");
                    }
                }
            }
        }
        report(say("Schiefe Ebene in 8 Lagen, gedreht, gespiegelt, gestreckt: überall %.0f° nach %.0f°, bis in die Ecken (auf %.4f° und %.4f°)", slope, to, worstSlope, worstAspect),
                bad.isEmpty(), bad);
    }

    /** In Länge und Breite werden die Zellen nach Norden hin schmaler; wer mit einem Maß für alle rechnet, liegt daneben. */
    private static void latitude() throws Exception {
        int rows = 1500;
        double south = 45;
        double north = 70;
        double cell = (north - south) / rows;
        double perRadian = 900_000;
        TestTiff f = new TestTiff(200, rows, (x, y) -> Math.toRadians((x + 0.5) * cell) * perRadian);
        f.epsg = 4326;
        f.cellX = f.cellY = cell;
        f.west = 8;
        f.north = north;
        Path p = dir.resolve("breite.tif");
        f.write(p);
        double worst = 0;
        double same = 0;
        try (Raster r = RasterLoader.load(p, 0, Analysis.of(Kind.SLOPE))) {
            for (int y = 0; y < rows; y++) {
                double lat = Math.toRadians(north - (y + 0.5) * cell);
                double e2 = 0.0066943799901413165;
                double radius = 6378137 / Math.sqrt(1 - e2 * Math.sin(lat) * Math.sin(lat)) * Math.cos(lat);
                double mid = 6378137 / Math.sqrt(1 - e2 * Math.pow(Math.sin(Math.toRadians(57.5)), 2)) * Math.cos(Math.toRadians(57.5));
                double should = Math.toDegrees(Math.atan(perRadian / radius));
                worst = Math.max(worst, Math.abs(r.getElevation(100, y) - should));
                same = Math.max(same, Math.abs(Math.toDegrees(Math.atan(perRadian / mid)) - should));
            }
        }
        report(say("Raster von 45° bis 70° Nord: jede Zeile hat ihre eigene Zellbreite, die Neigung stimmt auf %.4f° (mit einer Breite für alle wären es %.1f°)", worst, same),
                worst < 0.01, worst);
    }

    private interface Body {
        /** Höhe in Metern über einer Stelle, gezählt von der Mitte aus nach Osten und Norden. */
        double at(double e, double n);
    }

    private interface Known {
        /** Sollwerte: in Fallrichtung, quer, Mittel; {@code null} = hier nicht prüfen. */
        double[] at(double e, double n);
    }

    private static void curvature() throws Exception {
        double r = 1000;
        // Höhen um null, sonst rundet die Datei mit ihren 32 Bit je Zelle zu grob
        Body ball = (e, n) -> Math.sqrt(r * r - e * e - n * n) - r;
        double a = Math.toRadians(35);
        Body barrel = (e, n) -> {
            double q = e * Math.cos(a) + n * Math.sin(a);
            return Math.sqrt(r * r - q * q) - r;
        };
        double steep = 0.6;
        check("Kugel mit 1 km Radius: 1/1000 in jeder Richtung, auch auf dem Gipfel", ball, (e, n) -> new double[] {1 / r, 1 / r, 1 / r}, 3e-6);
        check("Schale mit 1 km Radius: −1/1000", (e, n) -> -ball.at(e, n), (e, n) -> new double[] {-1 / r, -1 / r, -1 / r}, 3e-6);
        check("Walze, um 35° gedreht: gewölbt in Fallrichtung, gerade quer dazu", barrel, (e, n) -> Math.abs(e * Math.cos(a) + n * Math.sin(a)) < 30 ? null : new double[] {1 / r, 0, 1 / r / 2}, 3e-6);
        // Quer zum Hang ist ein Kegel so gekrümmt wie die Kugel, die ihn dort berührt
        check("Kegel: gerade in Fallrichtung, quer umso stärker gewölbt, je näher die Spitze", (e, n) -> -steep * Math.hypot(e, n), (e, n) -> {
            double d = Math.hypot(e, n);
            double k = steep / (d * Math.sqrt(1 + steep * steep));
            return d < 150 ? null : new double[] {0, k, k / 2};
        }, 2e-5);
        check("Sattel: in der Mitte heben sich beide Richtungen auf", (e, n) -> (e * e - n * n) / 2000, (e, n) -> Math.hypot(e, n) > 1 ? null : new double[] {0, 0, 0}, 1e-6);
    }

    private static void check(String what, Body body, Known known, double limit) throws Exception {
        double worst = 0;
        int cells = 0;
        Variant[] variants = {Variant.PROFILE, Variant.TANGENT, Variant.MEAN};
        double c = Math.cos(Math.toRadians(20)) * 5;
        double s = Math.sin(Math.toRadians(20)) * 5;
        double[][] all = {{500_000 - 251.25, 7.5, 0, 6_000_000 + 252.5, 0, -5}, {500_000 - 33.5 * c - 50.5 * s, c, s, 6_000_000 - 33.5 * s + 50.5 * c, s, -c}};
        for (double[] t : all) {
            TestTiff f = new TestTiff(67, 101, (x, y) -> body.at((t[0] + (x + 0.5) * t[1] + (y + 0.5) * t[2] - 500_000) / 0.9996, (t[3] + (x + 0.5) * t[4] + (y + 0.5) * t[5] - 6_000_000) / 0.9996));
            f.transform = t;
            Path p = dir.resolve("koerper.tif");
            f.write(p);
            for (int v = 0; v < 3; v++) {
                try (Raster r = RasterLoader.load(p, 0, Analysis.of(Kind.CURVATURE).withVariant(variants[v]))) {
                    for (int y = 0; y < 101; y++) {
                        for (int x = 0; x < 67; x++) {
                            boolean rim = x == 0 || y == 0 || x == 66 || y == 100;
                            float mine = r.getElevation(x, y);
                            if (rim != Float.isNaN(mine)) {
                                report(what, "Der Rand muss leer sein und nur er, " + x + "|" + y + ": " + mine);
                                return;
                            }
                            double[] k = known.at((t[0] + (x + 0.5) * t[1] + (y + 0.5) * t[2] - 500_000) / 0.9996, (t[3] + (x + 0.5) * t[4] + (y + 0.5) * t[5] - 6_000_000) / 0.9996);
                            if (!rim && k != null) {
                                worst = Math.max(worst, Math.abs(mine - k[v]));
                                cells++;
                            }
                        }
                    }
                }
            }
            Files.delete(p);
        }
        report(what + say(" (%,d Werte, auf %.1e genau)", cells, worst), worst < limit, worst);
    }

    /** Um einen Kegel sind Höhenlinien Kreise; jeder ist geschlossen und hat den richtigen Radius. */
    private static void cone() throws Exception {
        TestTiff f = new TestTiff(301, 301, (x, y) -> 1000 - 2 * Math.hypot(x - 150, y - 150));
        Path p = dir.resolve("kegel.tif");
        f.write(p);
        try (Raster r = RasterLoader.load(p, 0)) {
            List<Line> lines = trace(r, 25);
            double worst = 0;
            int closed = 0;
            for (Line l : lines) {
                double radius = (1000 - l.level) / 2;
                closed += l.xy[0] == l.xy[l.xy.length - 2] && l.xy[1] == l.xy[l.xy.length - 1] ? 1 : 0;
                for (int i = 0; i < l.xy.length; i += 2) {
                    boolean rim = l.xy[i] < 1 || l.xy[i + 1] < 1 || l.xy[i] > 300 || l.xy[i + 1] > 300;
                    worst = rim || radius < 5 ? worst : Math.max(worst, Math.abs(Math.hypot(l.xy[i] - 150.5, l.xy[i + 1] - 150.5) - radius));
                }
            }
            // Bis 700 m sind es ganze Kreise, darunter schneidet der Rand sie in vier Bögen
            report(say("Höhenlinien um einen Kegel: %d geschlossene Kreise, Radius auf %.3f Zellen genau", closed, worst), closed == 12 && lines.size() > closed && worst < 0.03,
                    closed + " von " + lines.size() + ", " + worst);
            List<Line> part = trace(r, 25, 60, 80, 130, 190);
            report("Ein Ausschnitt zieht dieselben Linien wie das ganze Raster", !part.isEmpty() && apart(part.stream().map(l -> inside(l, 62, 82, 128, 188)).toList(), lines) < 1e-9, "weichen ab");
        }
    }

    private static Line inside(Line l, double x0, double y0, double x1, double y1) {
        double[] out = new double[l.xy.length];
        int n = 0;
        for (int i = 0; i < l.xy.length; i += 2) {
            if (l.xy[i] > x0 && l.xy[i] < x1 && l.xy[i + 1] > y0 && l.xy[i + 1] < y1) {
                out[n++] = l.xy[i];
                out[n++] = l.xy[i + 1];
            }
        }
        return new Line(l.level, Arrays.copyOf(out, n));
    }

    // ------------------------------------------------------------------ Große Raster

    private static double rough(double x, double y) {
        return 600 + 120 * Math.sin(x / 190) * Math.cos(y / 230) + 25 * Math.sin(x / 17 + y / 29) + 2 * Math.sin(x * 1.7) * Math.cos(y * 2.1);
    }

    /** Neigung oder Richtung an einer Zelle, einzeln und geradeheraus gerechnet; {@code NaN} in den Lücken. */
    private static double direct(Kind kind, TestTiff.Cells z, int x, int y, int w, int h) {
        double[] v = new double[9];
        double[][] near = new double[3][3];
        if (z.at(x, y) == -9999) {
            return Double.NaN;
        }
        for (int j = -1; j <= 1; j++) {
            for (int i = -1; i <= 1; i++) {
                near[j + 1][i + 1] = x + i < 0 || y + j < 0 || x + i >= w || y + j >= h ? Double.NaN : (float) z.at(x + i, y + j);
            }
        }
        boolean rim = x == 0 || y == 0 || x == w - 1 || y == h - 1;
        if (rim) {
            return Double.NEGATIVE_INFINITY;
        }
        for (int i = 0; i < 9; i++) {
            double d = near[i / 3][i % 3];
            v[i] = d == -9999 ? near[1][1] : d;
        }
        double e = (v[2] + 2 * v[5] + v[8] - v[0] - 2 * v[3] - v[6]) / 80;
        double n = (v[0] + 2 * v[1] + v[2] - v[6] - 2 * v[7] - v[8]) / 80;
        return kind == Kind.SLOPE ? Math.toDegrees(Math.atan(Math.hypot(e, n))) : (Math.toDegrees(Math.atan2(-e, -n)) + 360) % 360;
    }

    private static void windows() throws Exception {
        int w = 2600;
        int h = 1900;
        // Die Lücken vermerkt die Datei nicht, und keine Stichprobe trifft sie; ohne Lage gilt eine Zelle als 1 m
        TestTiff.Cells z = (x, y) -> x >= 1203 && x < 1206 && y >= 901 && y < 903 ? -9999 : rough(x, y);
        for (int kind = 0; kind < 2; kind++) {
            Kind k = kind == 0 ? Kind.SLOPE : Kind.ASPECT;
            TestTiff f = new TestTiff(w, h, z);
            f.cellX = f.cellY = 10 * 0.9996;
            Path p = dir.resolve("gross.tif");
            f.write(p);
            Random random = new Random(3);
            try (Raster r = RasterLoader.load(p, 0, Analysis.of(k))) {
                boolean sampled = !r.isComplete();
                double first = wrongness(r, k, z, w, h, random, 100);
                r.complete(null);
                double second = wrongness(r, k, z, w, h, random, 400);
                for (int y = 898; y < 906; y++) {
                    for (int x = 1200; x < 1209; x++) {
                        second = Math.max(second, difference(k, r.getElevation(x, y), direct(k, z, x, y, w, h)));
                    }
                }
                report(say("%s von 4,9 Millionen Zellen: einzelne Zellen stimmen, auch neben Lücken, die die Datei verschweigt (auf %.4f°)", k, second), sampled && r.isComplete() && second < 0.02,
                        first + " " + second);
                RasterGrid g = r.overview(60_000);
                double off = 0;
                for (int i = 0; i < 40; i++) {
                    int c = 1 + random.nextInt(g.width() - 2);
                    int q = 1 + random.nextInt(g.height() - 2);
                    int sx = (int) g.stepX();
                    int sy = (int) g.stepY();
                    int x0 = (int) Math.round(g.cols()[c] - sx / 2.0);
                    int y0 = (int) Math.round(g.rows()[q] - sy / 2.0);
                    double sum = 0;
                    double east = 0;
                    double north = 0;
                    int n = 0;
                    for (int y = y0; y < y0 + sy; y++) {
                        for (int x = x0; x < x0 + sx; x++) {
                            double d = direct(k, z, x, y, w, h);
                            if (Double.isFinite(d)) {
                                sum += d;
                                east += Math.sin(Math.toRadians(d));
                                north += Math.cos(Math.toRadians(d));
                                n++;
                            }
                        }
                    }
                    double focus = Math.hypot(east, north) / n;
                    double should = k == Kind.SLOPE ? sum / n : (Math.toDegrees(Math.atan2(east, north)) + 360) % 360;
                    if (k == Kind.SLOPE || focus > 0.95) {
                        off = Math.max(off, difference(k, g.values()[q * g.width() + c], should));
                    }
                }
                report(say(k == Kind.SLOPE ? "Ihre Übersicht ist das Mittel der Neigungen, nicht die Neigung des Mittels (auf %.3f°)" : "Ihre Übersicht ist die mittlere Richtung (auf %.2f°)", off),
                        g.stepX() > 4 && off < (k == Kind.SLOPE ? 0.01 : 1.5), off);
                RasterGrid part = r.window(1300, 1000, 1360, 1040, 100_000);
                double worst = 0;
                for (int i = 0; i < part.values().length; i++) {
                    worst = Math.max(worst, difference(k, part.values()[i], direct(k, z, (int) part.cols()[i % part.width()], (int) part.rows()[i / part.width()], w, h)));
                }
                report("Ein naher Ausschnitt wird in voller Auflösung gerechnet", part.isFullResolution() && worst < 0.02, worst);
            }
            Files.delete(p);
        }
    }

    private static double difference(Kind k, double mine, double should) {
        return Double.isInfinite(should) ? 0 : Double.isNaN(mine) || Double.isNaN(should) ? Double.isNaN(mine) == Double.isNaN(should) ? 0 : 999 : off(k, mine, should);
    }

    private static double wrongness(Raster r, Kind k, TestTiff.Cells z, int w, int h, Random random, int n) {
        double worst = 0;
        for (int i = 0; i < n; i++) {
            int x = random.nextInt(w);
            int y = random.nextInt(h);
            worst = Math.max(worst, difference(k, r.getElevation(x, y), direct(k, z, x, y, w, h)));
        }
        return worst;
    }

    private static void large() throws Exception {
        TestTiff f = new TestTiff(10_000, 10_000, Phase6Check::rough);
        Path p = dir.resolve("riesig.tif");
        f.write(p);
        for (Kind k : new Kind[] {Kind.SLOPE, Kind.ASPECT, Kind.CURVATURE}) {
            Process run = new ProcessBuilder(ProcessHandle.current().info().command().orElse("java"), "-Xmx" + HEAP + "m", "-Xms128m", "-XX:+UseSerialGC",
                    "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-cp", System.getProperty("java.class.path"), Phase6Check.class.getName(), p.toString(), k.name())
                    .redirectErrorStream(true).start();
            List<String> lines = new ArrayList<>();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(run.getInputStream(), StandardCharsets.UTF_8))) {
                in.lines().filter(l -> !l.startsWith("Picked up")).forEach(lines::add);
            }
            boolean good = run.waitFor() == 0 && lines.size() == 1;
            double first = good ? Double.parseDouble(lines.get(0).split(";")[0]) : 0;
            report(k + " von 10 000 × 10 000 Zellen, frisch gestartet mit höchstens " + HEAP + " MB" + (good ? ": " + lines.get(0).split(";")[1] : ""),
                    !good ? String.join(" | ", lines) : first >= 1.5 ? "das erste Bild kam nicht in anderthalb Sekunden" : "");
        }
        Files.delete(p);
    }

    /** Läuft im eigenen Java: öffnen wie das Programm, dann ganz rechnen. */
    private static void measure(Path file, Analysis a) throws IOException {
        long t = System.nanoTime();
        try (Raster r = RasterLoader.load(file, 0, a)) {
            ElevationClipRange range = ElevationClipRange.forDisplay(r);
            r.overview(200_000);
            double first = (System.nanoTime() - t) / 1e9;
            r.complete(null);
            double all = (System.nanoTime() - t) / 1e9;
            System.gc();
            long used = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory() >> 20;
            System.out.printf(Locale.ROOT, "%.3f;", first);
            System.out.printf(Locale.GERMANY, "erstes Bild nach %.2f s, alles gerechnet nach %.1f s, %d MB belegt%n", first, all, used);
            if (range.getClipMax() <= range.getClipMin()) {
                System.exit(2);
            }
        }
    }

    // ------------------------------------------------------------------ Im Programm

    private static final int W = 420;
    private static final int H = 320;
    private static final double CELL = 20;
    private static final double EAST = 560_000;
    private static final double NORTH = 5_930_000;

    private static double height(int x, int y) {
        return 420 + 0.36 * x + 0.22 * y + 60 * Math.sin(x * 0.018) * Math.cos(y * 0.014) + 9 * Math.sin(x * 0.11 + y * 0.07);
    }

    private static void write() throws IOException {
        for (int i = 0; i < 2; i++) {
            TestTiff t = new TestTiff(W, H, i == 0 ? Phase6Check::height : (x, y) -> (x * 7 + y * 3) & 0xFF);
            t.cellX = t.cellY = CELL;
            t.west = EAST;
            t.north = NORTH;
            if (i == 1) {
                t.type = TestTiff.Type.BYTE;
                t.photometric = 3;
                t.colours = new int[256];
                Arrays.setAll(t.colours, c -> c * 0x010203 & 0xFFFFFF);
            }
            t.write(dir.resolve(i == 0 ? "hoehen.tif" : "landbedeckung.tif"));
        }
    }

    private static Layer active() { return studio.layers.getActive(); }

    private static void only(String name) throws Exception {
        run("project.new");
        open(name);
        ui(() -> studio.stage.setLight(false, 315, 45));
        settled();
    }

    private static void make(Kind k) throws Exception {
        run("analysis." + k.name().toLowerCase(Locale.ROOT));
        settled();
    }

    private static void layers() throws Exception {
        only("hoehen");
        Layer heights = active();
        ui(() -> studio.map.look(20, 10, studio.map.getMetresPerPixel() / 2));
        settled();
        double[] centre = studio.map.getCentre();
        double step = studio.map.getMetresPerPixel();
        List<String> bad = new ArrayList<>();
        for (Kind k : Kind.values()) {
            make(k);
            Layer l = active();
            if (l.getAnalysis() == null || l.getAnalysis().kind() != k || !l.isReady() || !l.isVisible() || !l.getName().equals(k + " · hoehen")) {
                bad.add(k + ": " + l + " " + l.getError());
            }
            if (!l.getPalette().getPaletteName().equals(Palettes.nameFor(l.getAnalysis())) || l.isRelief() || l.hasScale()) {
                bad.add(k + ": Palette " + l.getPalette().getPaletteName() + ", Gelände " + l.isRelief());
            }
        }
        report("Jede der sechs Auswertungen legt ihr Ergebnis als eigene Ebene über die Höhen, in ihrer eigenen Palette", bad.isEmpty() && studio.layers.size() == 7, bad + " " + names(studio.layers.getLayers()));
        report("Dabei bleibt der Blick, wo er war", Math.hypot(centre[0] - studio.map.getCentre()[0], centre[1] - studio.map.getCentre()[1]) < 1e-9 && step == studio.map.getMetresPerPixel(), "verschoben");
        report("Auch wenn schon eine Auswertung ausgewählt ist, gelten die Höhen der Datei", heights.getRaster().getMetadata().getAnalysis() == null
                && studio.layers.getLayers().stream().filter(l -> l != heights).allMatch(l -> l.getSource().equals(heights.getSource())), names(studio.layers.getLayers()));
        ui(() -> {
            for (Layer l : List.copyOf(studio.layers.getLayers())) {
                studio.setVisible(l, l == heights || l.getName().startsWith("Hangneigung"));
            }
        });
        settled();
        TestTiff.Cells z = (x, y) -> height(x, y);
        double worst = 0;
        double below = 0;
        int seen = 0;
        Random random = new Random(5);
        for (int i = 0; i < 60; i++) {
            Probe p = under(studio.map, 30 + random.nextInt(studio.map.getWidth() - 60), 30 + random.nextInt(studio.map.getHeight() - 60));
            if (p != null && p.top().layer().getAnalysis() != null && p.height() != null) {
                double d = direct(Kind.SLOPE, z, p.top().column(), p.top().row(), W, H);
                if (Double.isFinite(d)) {
                    // direct rechnet mit 10 m je Zelle, hier sind es 20 m auf der Karte
                    double s = Math.toDegrees(Math.atan(Math.tan(Math.toRadians(d)) * 10 / active(p).getCellWidth()));
                    worst = Math.max(worst, Math.abs(s - p.top().value()));
                    below = Math.max(below, Math.abs(p.height().value() - height(p.top().column(), p.top().row())));
                    seen++;
                }
            }
        }
        report(say("Unter der Maus stehen die Neigung und die Höhe darunter (%d Stellen, auf %.4f°)", seen, worst), seen > 30 && worst < 0.01 && below < 0.01, seen + " " + worst + " " + below);

        ui(() -> studio.layers.remove(heights));
        settled();
        report("Ohne die Ebene mit den Höhen bleibt das Ergebnis stehen", studio.layers.size() == 6 && studio.layers.getLayers().stream().allMatch(Layer::isReady), names(studio.layers.getLayers()));
        only("landbedeckung");
        boolean[] can = {true};
        ui(() -> can[0] = window.getCommands().finde("analysis.slope").geht());
        report("Aus Farbnummern lässt sich nichts rechnen, der Befehl ist dort gesperrt", !can[0], "nicht gesperrt");
    }

    private static RasterLocation active(Probe p) {
        return p.top().layer().getRaster().getMetadata().getLocation();
    }

    /** Die Karte, ein Bildpunkt je Zelle. */
    private static BufferedImage picture(boolean labels) throws IOException {
        List<MapRenderer.Item> items = MapRenderer.items(studio.stage);
        SceneFrame f = studio.stage.getFrame();
        RasterLocation l = f.getReference();
        double step = l.getCellWidth() * f.getUnitsPerMetre();
        return MapRenderer.render(new MapRenderer.Region(-W * step / 2, H * step / 2, step, W, H), items, null, 1, labels, () -> false);
    }

    private static int worse(int a, int b) {
        int d = 0;
        for (int s = 0; s < 24; s += 8) {
            d = Math.max(d, Math.abs((a >> s & 0xFF) - (b >> s & 0xFF)));
        }
        return d;
    }

    private static void colours() throws Exception {
        for (Kind k : new Kind[] {Kind.SLOPE, Kind.ASPECT, Kind.HILLSHADE, Kind.CURVATURE}) {
            only("hoehen");
            make(k);
            BufferedImage image = picture(false);
            Raster r = active().getRaster();
            Colouring c = studio.stage.getColouring(active());
            int worst = 0;
            for (int i = 0; i < W * H; i++) {
                int x = i % W;
                int y = i / W;
                if (x > 0 && y > 0 && x < W - 1 && y < H - 1) {
                    worst = Math.max(worst, worse(image.getRGB(x, y), c.argb(r.getElevation(x, y))));
                }
            }
            float lo = c.getRange().getClipMin();
            float hi = c.getRange().getClipMax();
            boolean range = switch (k) {
                case ASPECT -> lo == 0 && hi == 360;
                case HILLSHADE -> lo >= 0 && hi <= 255;
                case CURVATURE -> lo == -hi && hi > 0;
                default -> lo >= 0 && hi < 90;
            };
            report(say("%s auf der Karte: jeder Bildpunkt hat die Farbe seines Wertes (höchstens %d von 255 Stufen daneben), Skala von %s bis %s", k, worst,
                    r.getMetadata().format(lo), r.getMetadata().format(hi)), worst <= 3 && range, worst + " " + lo + " " + hi);
        }
        // Vergrößert: zwischen 350 und 10 Grad geht es über Norden, nicht über Süden
        TestTiff t = new TestTiff(60, 60, (x, y) -> 3000 + y * 10 + 0.06 * (x - 30) * (x - 30));
        t.cellX = t.cellY = 10;
        t.write(dir.resolve("nordhang.tif"));
        only("nordhang");
        make(Kind.ASPECT);
        SceneFrame f = studio.stage.getFrame();
        double step = SceneFrame.MODEL_SIZE / 60 / 2.5;
        BufferedImage near = MapRenderer.render(MapRenderer.Region.around(0, 0, step, 100, 100), MapRenderer.items(studio.stage), null, () -> false);
        int south = studio.stage.getColouring(active()).argb(180);
        int north = studio.stage.getColouring(active()).argb(0);
        int closest = 255;
        int farthest = 0;
        for (int i = 0; i < 10_000; i++) {
            closest = Math.min(closest, worse(near.getRGB(i % 100, i / 100), south));
            farthest = Math.max(farthest, worse(near.getRGB(i % 100, i / 100), north));
        }
        report("Ein Nordhang bleibt beim Vergrößern nordblau, auch wo die Richtung von 359° auf 1° springt", f != null && closest > 100 && farthest < 90, closest + " " + farthest);
    }

    private static void lines() throws Exception {
        only("hoehen");
        run("analysis.contours");
        settled();
        Layer l = active();
        report("Höhenlinien liegen als eigene Ebene über den Höhen, die darunter sichtbar bleiben", l.isLines() && l.getName().equals("Höhenlinien · hoehen") && studio.layers.getVisible().size() == 2
                && studio.stage.getCarriers().equals(List.of(layer("hoehen"))), names(studio.layers.getVisible()));
        Colouring.Contour auto = studio.stage.getColouring(l).getContour();
        ui(() -> studio.setVisible(layer("hoehen"), false));
        ui(() -> studio.loader.setStyle(l, l.getStyle().withLines(new Style.Lines(20, Style.Ink.BLACK, 1, true))));
        settled();
        BufferedImage image = picture(false);
        int wrong = 0;
        int missed = 0;
        int on = 0;
        for (int y = 2; y < H - 2; y++) {
            for (int x = 2; x < W - 2; x++) {
                double h = height(x, y);
                double gx = (height(x + 1, y) - height(x - 1, y)) / 2;
                double gy = (height(x, y + 1) - height(x, y - 1)) / 2;
                // Abstand zur nächsten Linie in Bildpunkten
                double away = Math.abs(h - Math.rint(h / 20) * 20) / Math.max(1e-6, Math.hypot(gx, gy));
                int alpha = image.getRGB(x, y) >>> 24;
                wrong += away > 2.6 && alpha > 8 ? 1 : 0;
                missed += away < 0.2 && Math.hypot(gx, gy) > 0.3 && alpha < 60 ? 1 : 0;
                on += alpha > 60 ? 1 : 0;
            }
        }
        report(say("Alle 20 m eine Linie: %,d Bildpunkte liegen darauf, keiner daneben, keine Linie fehlt", on), on > 5000 && wrong == 0 && missed == 0, wrong + " daneben, " + missed + " fehlen");
        double[] steps = new double[5];
        ui(() -> steps[0] = studio.stage.getColouring(l).getContour().step());
        String[] ids = {"lines.denser", "lines.wider", "lines.wider", "lines.auto"};
        for (int i = 0; i < 4; i++) {
            run(ids[i]);
            int at = i + 1;
            ui(() -> steps[at] = studio.stage.getColouring(l).getContour().step());
        }
        report("Dichter, weiter und automatisch: 20, 10, 20, 25 und der passende Abstand", Arrays.equals(steps, new double[] {20, 10, 20, 25, auto.step()}), Arrays.toString(steps));
        ui(() -> studio.loader.setStyle(l, l.getStyle().withLines(new Style.Lines(0.001f, Style.Ink.PALETTE, 1, true))));
        long t = System.nanoTime();
        boolean calm = settled();
        double seconds = (System.nanoTime() - t) / 1e9;
        long inked = Arrays.stream(picture(true).getRGB(0, 0, W, H, null, 0, W)).filter(p -> p >>> 24 > 60).count();
        report(say("Ein Abstand von einem Millimeter legt nichts lahm: Es bleiben nur so viele Linien, wie Platz haben (%.1f s)", seconds), calm && seconds < 10 && inked > 5000 && inked < 0.75 * W * H, inked);

        // Beschriftungen hängen am Gelände, nicht am Fenster
        ui(() -> studio.loader.setStyle(l, l.getStyle().withLines(new Style.Lines(10, Style.Ink.BLACK, 1, true))));
        settled();
        List<MapRenderer.Item> items = MapRenderer.items(studio.stage);
        double s = SceneFrame.MODEL_SIZE / W / 2.4;
        BufferedImage a = MapRenderer.render(new MapRenderer.Region(-60, 50, s, 700, 500), items, null, 1, true, () -> false);
        BufferedImage b = MapRenderer.render(new MapRenderer.Region(-60 + 37 * s, 50 - 21 * s, s, 700, 500), items, null, 1, true, () -> false);
        BufferedImage plain = MapRenderer.render(new MapRenderer.Region(-60, 50, s, 700, 500), items, null, 1, false, () -> false);
        int text = 0;
        int moved = 0;
        for (int y = 60; y < 420; y++) {
            for (int x = 80; x < 600; x++) {
                text += worse(a.getRGB(x, y), plain.getRGB(x, y)) > 60 ? 1 : 0;
                moved += worse(a.getRGB(x, y), b.getRGB(x - 37, y - 21)) > 60 ? 1 : 0;
            }
        }
        report(say("Die Zahlen an den Linien bleiben beim Verschieben an ihrer Stelle (%d Bildpunkte Schrift)", text), text > 200 && moved < text / 20, text + " " + moved);
    }

    private static void terrain() throws Exception {
        only("hoehen");
        Layer heights = active();
        make(Kind.SLOPE);
        Layer slope = active();
        report("Im Gelände liegt die Neigung auf den Höhen", studio.stage.getCarriers().equals(List.of(heights)) && studio.canvas.getScene().isDraped(), names(studio.stage.getCarriers()));
        run("view.top");
        ui(() -> studio.stage.setExaggeration(1));
        settled();
        ui(() -> {
            studio.canvas.setYaw(0);
            double[] c = studio.map.getCentre();
            studio.map.look(c[0], c[1], studio.map.getMetresPerPixel() * 0.8);
            studio.canvas.look(c[0], c[1], studio.map.getMetresPerPixel());
        });
        settled();
        BufferedImage from = studio.canvas.renderSnapshot();
        BufferedImage map = studio.map.renderSnapshot();
        double sum = 0;
        int n = 0;
        for (int y = map.getHeight() / 2 - 100; y < map.getHeight() / 2 + 100; y++) {
            for (int x = map.getWidth() / 2 - 120; x < map.getWidth() / 2 + 120; x++) {
                sum += worse(map.getRGB(x, y), from.getRGB(x - map.getWidth() / 2 + from.getWidth() / 2, y - map.getHeight() / 2 + from.getHeight() / 2));
                n++;
            }
        }
        report(say("Von oben zeigt das Gelände dasselbe wie die Karte (im Mittel %.2f Stufen Unterschied)", sum / n), sum / n < 6, sum / n);
        ui(() -> studio.setVisible(heights, false));
        settled();
        report("Ohne Höhen darunter liegt sie flach, statt Neigungen als Berge zu zeigen", studio.stage.isFlat(), "nicht flach");
        ui(() -> studio.layers.remove(slope));
        ui(() -> {
            studio.layers.setActive(heights);
            studio.contours();
        });
        settled();
        report("Höhenlinien allein bringen ihr Gelände mit", !studio.stage.isFlat() && studio.stage.isScaled() && studio.stage.getCarriers().equals(List.of(active())), names(studio.stage.getCarriers()));
    }

    private static void settings() throws Exception {
        only("hoehen");
        make(Kind.SLOPE);
        Layer l = active();
        float before = l.getRaster().getElevation(100, 100);
        run("analysis.variant");
        settled();
        float percent = l.getRaster().getElevation(100, 100);
        report("Von Grad auf Prozent: dieselbe Ebene, neu gerechnet, mit neuer Einheit", l.getRaster().getMetadata().getUnit().equals("%")
                && Math.abs(percent - 100 * Math.tan(Math.toRadians(before))) < 0.001 && studio.layers.size() == 2, percent + " " + before);
        run("analysis.gradient");
        settled();
        report("Das Verfahren lässt sich wechseln", l.getAnalysis().gradient() == Gradient.ZEVENBERGEN_THORNE && l.getRaster().getElevation(100, 100) != percent, l.getAnalysis());
        ui(() -> studio.loader.setStyle(l, l.getStyle().withRange(5, 20)));
        run("analysis.variant");
        settled();
        report("Grenzen von Hand gelten nicht weiter, wenn die Einheit wechselt", l.getStyle().stretch() == Style.Stretch.AUTO, l.getStyle());

        ui(() -> studio.stage.setLight(true, 90, 20));
        make(Kind.HILLSHADE);
        Layer shade = active();
        report("Eine Schummerung beginnt mit dem Licht der Ansicht", shade.getAnalysis().azimuth() == 90 && shade.getAnalysis().altitude() == 20, shade.getAnalysis());
        ui(() -> {
            for (int a = 0; a < 360; a += 5) {
                studio.loader.setAnalysis(shade, shade.getAnalysis().withLight(a, 50));
            }
        });
        settled();
        Analysis last = shade.getAnalysis();
        Raster should = RasterLoader.load(file("hoehen").toPath(), 0, last);
        boolean same = true;
        for (int i = 0; i < W * H; i += 7) {
            same &= shade.getRaster().getElevation(i % W, i / W) == should.getElevation(i % W, i / W);
        }
        should.close();
        report("72 Drehungen des Lichts in einem Zug: Gültig ist am Ende die letzte", last.azimuth() == 355 && same, last);
        run("layer.duplicate");
        settled();
        report("Eine Kopie rechnet dasselbe", active() != shade && active().getAnalysis().equals(last) && active().isReady(), active().getAnalysis());
    }

    private static void dialog() throws Exception {
        only("hoehen");
        for (int i = 0; i < 3; i++) {
            if (i == 1) {
                make(Kind.ASPECT);
            } else if (i == 2) {
                run("analysis.contours");
                settled();
            }
            StatisticsDialog[] d = new StatisticsDialog[1];
            Layer l = active();
            ui(() -> d[0] = StatisticsDialog.show(window.frame, l, studio.stage.getColouring(l)));
            for (int k = 0; k < 1000 && d[0].getSummary() == null; k++) {
                Thread.sleep(5);
                ui(() -> { });
            }
            String[] table = {""};
            ui(() -> {
                for (java.awt.Window w : java.awt.Window.getWindows()) {
                    if (w instanceof javax.swing.JDialog j && j.isVisible()) {
                        draw(j.getRootPane());
                        j.dispose();
                    }
                }
                table[0] = d[0].getSummary() == null ? "" : d[0].table();
            });
            long total = table[0].lines().skip(1).dropWhile(s -> !s.startsWith("von")).skip(1).mapToLong(s -> Long.parseLong(s.split("\t")[2])).sum();
            report(new String[] {"Statistik der Höhen", "der Hangrichtung", "der Höhenlinien, also wieder der Höhen"}[i] + ": Die Klassen der kopierten Tabelle ergeben zusammen alle Zellen",
                    total > 0 && total == d[0].getSummary().getValid() && (i == 1) == table[0].contains("Mittlere Richtung"), table[0]);
        }
    }

    private static void project() throws Exception {
        only("hoehen");
        File f = dir.resolve("auswertung.gtstudio").toFile();
        ui(() -> studio.saveProject(f));
        boolean old = Files.readString(f.toPath()).contains("version=1\n");
        for (Kind k : Kind.values()) {
            make(k);
            run("analysis.variant");
        }
        settled();
        ui(() -> {
            Layer shade = layer("Schummerung · hoehen");
            studio.loader.setAnalysis(shade, new Analysis(Kind.HILLSHADE, Variant.COMBINED, Gradient.ZEVENBERGEN_THORNE, 123, 37, 2.5f));
        });
        run("analysis.contours");
        ui(() -> studio.loader.setStyle(active(), active().getStyle().withLines(new Style.Lines(12.5f, Style.Ink.WHITE, 1.7f, false)).withOpacity(0.6f)));
        settled();
        BufferedImage before = picture(true);
        List<String> was = new ArrayList<>();
        ui(() -> {
            studio.layers.getLayers().forEach(l -> was.add(l + " " + l.getAnalysis() + " " + l.getStyle().lines() + " " + l.getPalette().getPaletteName()));
            studio.saveProject(f);
        });
        String text = Files.readString(f.toPath());
        run("project.new");
        settled();
        ui(() -> studio.openProject(f));
        settled();
        List<String> now = new ArrayList<>();
        boolean[] changed = {true};
        ui(() -> {
            studio.layers.getLayers().forEach(l -> now.add(l + " " + l.getAnalysis() + " " + l.getStyle().lines() + " " + l.getPalette().getPaletteName()));
            changed[0] = studio.isModified();
        });
        report("Auswertungen, Licht und Linien stehen im Projekt", was.equals(now) && was.size() == 8 && !changed[0], was + "\n" + now);
        BufferedImage after = picture(true);
        int worst = 0;
        for (int i = 0; i < W * H; i++) {
            worst = Math.max(worst, worse(before.getRGB(i % W, i / W), after.getRGB(i % W, i / W)));
        }
        report("Wieder geöffnet ist die Karte Bildpunkt für Bildpunkt dieselbe", worst == 0, worst);
        report("Ohne Auswertung bleibt die Projektdatei für das Programm aus Phase 5 lesbar, mit einer sagt sie, dass sie neuer ist", old && text.contains("version=2\n"), text.lines().limit(3).toList());

        // Unsinnige Angaben: gerechnet wird mit dem nächstliegenden
        Random random = new Random(11);
        int opened = 0;
        for (int i = 0; i < 25; i++) {
            List<String> l = new ArrayList<>(text.lines().toList());
            for (int k = 0; k < 6; k++) {
                int at = 4 + random.nextInt(l.size() - 4);
                String key = l.get(at).split("=")[0];
                l.set(at, key.contains(".datei") || key.contains(".pfad") ? l.get(at) : key + "=" + new String[] {"", "-1", "999999", "NaN", "prozent", "quatsch", "0"}[random.nextInt(7)]);
            }
            Files.writeString(f.toPath(), String.join("\n", l));
            ui(() -> studio.openProject(f));
            opened += settled() ? 1 : 0;
        }
        report("25 verfälschte Projekte mit Auswertungen öffnen sich ohne Absturz", opened == 25, opened);
    }

    private static void endurance() throws Exception {
        only("hoehen");
        Random random = new Random(21);
        String[] ids = {"analysis.slope", "analysis.aspect", "analysis.hillshade", "analysis.roughness", "analysis.position", "analysis.curvature", "analysis.contours", "analysis.variant",
            "analysis.gradient", "analysis.light", "lines.denser", "lines.wider", "lines.ink", "lines.labels", "layer.remove", "layer.visible", "layer.up", "layer.down", "layer.previous",
            "layer.next", "view.in", "view.out", "view.fit", "view.turn0", "layer.duplicate", "style.classes", "style.ramp", "style.lines", "style.relief", "style.division", "palette.next",
            "layer.reload", "mode.map", "mode.both", "style.clear", "style.opaque", "colour.common", "light.right"};
        int[] done = {0};
        long end = System.nanoTime() + 8_000_000_000L;
        while (System.nanoTime() < end) {
            String id = ids[random.nextInt(ids.length)];
            ui(() -> {
                if (studio.layers.isEmpty()) {
                    window.open(List.of(file("hoehen")));
                } else if (studio.layers.size() > 9) {
                    studio.layers.remove(studio.layers.getLayers().get(random.nextInt(studio.layers.size())));
                } else if (window.getCommands().finde(id).geht()) {
                    window.getCommands().finde(id).ausfuehren();
                    done[0]++;
                }
                if (done[0] % 5 == 0) {
                    draw(studio.map);
                    draw(studio.canvas);
                }
            });
            Thread.sleep(random.nextInt(12));
        }
        boolean calm = settled();
        List<Layer> odd = studio.layers.getLayers().stream().filter(l -> !l.isReady()).toList();
        report(done[0] + " zufällige Handgriffe an Auswertungen und Ebenen; danach ist alles gerechnet und gezeichnet", calm && odd.isEmpty() && done[0] > 100, calm + " " + odd);
        ui(() -> window.frame.setSize(new Dimension(1200, 800)));
        ui(() -> window.frame.validate());
        ui(() -> draw(window.frame.getRootPane()));
        report("Und das Fenster zeichnet sich", calm, "nicht zur Ruhe gekommen");
    }
}
