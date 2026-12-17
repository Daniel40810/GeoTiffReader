package com.dan.studio;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.TreeMap;

import javax.swing.JList;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.crs.CrsTransform;
import com.dan.crs.Geodesy;
import com.dan.f3dterrain.TestTiff;
import com.dan.geotiff.GeoTiffFile;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.Palettes;
import com.dan.layer.Prober.Probe;
import com.dan.layer.SceneFrame;
import com.dan.layer.Sketch;
import com.dan.layer.Style;
import com.dan.raster.Analysis;
import com.dan.raster.Analysis.Kind;
import com.dan.raster.Crop;
import com.dan.raster.Formula;
import com.dan.raster.Outline;
import com.dan.raster.Profile;
import com.dan.raster.Raster;
import com.dan.raster.RasterLoader;
import com.dan.raster.RasterLocation;
import com.dan.raster.Resampling;
import com.dan.raster.Resampling.Method;
import com.dan.raster.Step;
import com.dan.raster.Volume;
import com.dan.steuerhaus.ui.Befehlspalette;

/**
 * Prüflauf der Phase 7 (Werkzeuge), in NetBeans mit Umschalt+F6. Dauert je
 * nach Rechner 45 bis 150 Sekunden und braucht vorübergehend rund 300 MB im
 * Ordner für Zwischendateien.
 * <p>
 * Die Sollwerte stammen aus drei Quellen: von PROJ und GDAL (Dateien in
 * {@code test/daten/werkzeuge}, erzeugt mit {@code tools/pruefdaten_werkzeuge.py}),
 * von Körpern, deren Maße feststehen, und von einer zweiten Rechnung hier im
 * Prüflauf.
 */
public final class Phase7Check extends Bench {

    private static final Path DATA = Path.of("test/daten/werkzeuge");
    private static final int HEAP = 768;

    private Phase7Check() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 2) {
            measure(Path.of(args[0]), args[1]);
            return;
        }
        run("Phase7Check", () -> {
            System.out.println("Längen und Flächen gegen PROJ");
            distances();
            System.out.println("\nUmrechnen und Zuschneiden gegen GDAL, Zelle für Zelle");
            resampling();
            blocks();
            directions();
            crops();
            System.out.println("\nRasterrechner");
            formulas();
            mistakes();
            rasters();
            System.out.println("\nKörper mit bekannten Maßen");
            bodies();
            earthworks();
            degrees();
            profiles();
            System.out.println("\nGroße Raster");
            hidden();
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
            drawing();
            keys();
            terrain();
            profileDialog();
            volumeDialog();
            cropLayers();
            resampleLayers();
            calculator();
            project();
            search();
            endurance();
        });
    }

    private static String say(String format, Object... a) {
        return String.format(Locale.GERMANY, format, a);
    }

    private static double[] numbers(String text) {
        return Arrays.stream(text.split(" ")).mapToDouble(Double::parseDouble).toArray();
    }

    // ------------------------------------------------------------------ Gegen PROJ

    private static void distances() throws Exception {
        Map<String, double[]> worst = new TreeMap<>();
        double turned = 0;
        int systems = 0;
        List<String> seen = new ArrayList<>();
        for (String line : Files.readAllLines(DATA.resolve("masse.csv")).stream().skip(1).toList()) {
            String[] t = line.split(";");
            Crs crs = CrsRegistry.find(Integer.parseInt(t[1]));
            double[] xy = numbers(t[4]);
            double should = Double.parseDouble(t[2]);
            double mine = switch (t[0]) {
                case "laenge" -> Geodesy.length(crs, xy);
                case "flaeche" -> Geodesy.area(crs, xy);
                default -> Geodesy.shortest(crs, xy[0], xy[1], xy[2], xy[3]);
            };
            double[] w = worst.computeIfAbsent(t[0], k -> new double[3]);
            // Auf kurze Wege und kleine Flächen wirkt sich schon der Rundungsfehler der Koordinaten aus
            double off = Math.max(0, Math.abs(mine - should) - (t[0].equals("flaeche") ? 0.004 : 2e-6)) / should;
            w[0] = Math.max(w[0], off);
            w[1]++;
            if (t[0].equals("kurz") && should > 1000) {
                double d = Math.abs(Geodesy.direction(crs, xy[0], xy[1], xy[2], xy[3]) - Double.parseDouble(t[3]));
                turned = Math.max(turned, Math.min(d, 360 - d));
            }
            if (!seen.contains(t[1])) {
                seen.add(t[1]);
                systems++;
            }
        }
        double[] l = worst.get("laenge");
        double[] a = worst.get("flaeche");
        double[] k = worst.get("kurz");
        report(say("%.0f Strecken von 200 m bis 600 km in %d Systemen: größte Abweichung %.1e der Länge", l[1], systems, l[0]), l[0] < 5e-9, l[0]);
        report(say("%.0f Flächen von einem Garten bis zur Antarktis, auch um den Pol: größte Abweichung %.1e der Fläche", a[1], a[0]), a[0] < 2e-8, a[0]);
        report(say("%.0f kürzeste Wege bis um die halbe Erde: auf %.1e genau, die Richtung auf %.1e Grad", k[1], k[0], turned), k[0] < 1e-9 && turned < 1e-6, k[0] + " " + turned);
    }

    // ------------------------------------------------------------------ Gegen GDAL

    private static void resampling() throws Exception {
        Map<Method, double[]> worst = new TreeMap<>();
        List<String> bad = new ArrayList<>();
        int grids = 0;
        try (var files = Files.list(DATA)) {
            for (Path p : files.filter(q -> q.toString().endsWith("_soll.tif")).sorted().toList()) {
                try (GeoTiffFile should = GeoTiffFile.open(p)) {
                    String[] name = p.getFileName().toString().split("_");
                    double cell = should.getGeoReference().getTransform()[1];
                    boolean classes = name[0].equals("klassen");
                    grids++;
                    for (int b = 0; b < should.getBandCount(); b++) {
                        Method m = Method.valueOf(should.getMetadata().getDescription(b));
                        double[] w = worst.computeIfAbsent(m, q -> new double[2]);
                        double[] v = should.readBand(b);
                        try (Raster r = RasterLoader.load(DATA.resolve(name[0] + ".tif"), 0, classes, List.of(new Resampling(Integer.parseInt(name[1]), cell, 0, m)))) {
                            double[] a = r.getMetadata().getLocation().toMap(0, 0);
                            double[] t = should.getGeoReference().getTransform();
                            if (r.getWidth() != should.getWidth() || r.getHeight() != should.getHeight() || Math.hypot(a[0] - t[0], a[1] - t[3]) > 1e-6 * cell) {
                                bad.add(p.getFileName() + ": anderes Gitter, " + r.getMetadata());
                                continue;
                            }
                            for (int i = 0; i < v.length; i++) {
                                int x = i % r.getWidth();
                                if (m == Method.MEAN && x == r.getWidth() - 1) {
                                    continue; // die letzte Spalte ragt über das alte Raster hinaus; dort rechnet GDAL die Anteile anders
                                }
                                float mine = r.getElevation(x, i / r.getWidth());
                                if (Float.isNaN(mine) != Double.isNaN(v[i])) {
                                    bad.add(p.getFileName() + " " + m + " " + x + "|" + i / r.getWidth() + ": " + mine + " statt " + v[i]);
                                } else if (!Float.isNaN(mine)) {
                                    w[0] = Math.max(w[0], Math.abs(mine - v[i]));
                                }
                                w[1]++;
                            }
                        }
                    }
                }
            }
        }
        for (Method m : Method.values()) {
            double[] w = worst.get(m);
            report(say(m == Method.NEAREST ? "%s: %,.0f Zellen, jede wie in GDAL" : "%s: %,.0f Zellen, größte Abweichung %.4f m bei Höhen bis 460 m", m, w[1], w[0]), w[0] <= (m == Method.NEAREST ? 0 : 0.003), w[0]);
        }
        report("Alle " + grids + " Gitter und jede Lücke darin stimmen, auch aus einem gedrehten Raster", bad.isEmpty(), bad.stream().limit(3).toList());
    }

    /** Werden Zellen genau halb so fein, ist jeder Wert das Mittel von vier alten. */
    private static void blocks() throws Exception {
        Path p = dir.resolve("klein.tif");
        TestTiff.Cells z = (x, y) -> (x * 31 + y * 17) % 97;
        TestTiff t = new TestTiff(120, 90, z);
        t.cellX = t.cellY = 10;
        t.write(p);
        double worst = 0;
        try (Raster r = RasterLoader.load(p, 0, false, List.of(new Resampling(0, 20, 0, Method.MEAN)))) {
            for (int y = 0; y < 45; y++) {
                for (int x = 0; x < 60; x++) {
                    double should = (z.at(2 * x, 2 * y) + z.at(2 * x + 1, 2 * y) + z.at(2 * x, 2 * y + 1) + z.at(2 * x + 1, 2 * y + 1)) / 4;
                    worst = Math.max(worst, Math.abs(should - r.getElevation(x, y)));
                }
            }
            report("Doppelt so große Zellen: jede genau das Mittel der vier alten", worst < 1e-5 && r.getWidth() == 60 && r.getHeight() == 45, worst + " " + r);
        }
        // Hin und zurück: Eine ebene Fläche übersteht bilinear jedes Koordinatensystem
        t = new TestTiff(300, 260, (x, y) -> 100 + 0.25 * x + 0.5 * y);
        t.cellX = t.cellY = 20;
        t.west = 700_000;
        t.north = 5_900_000;
        t.write(p);
        worst = 0;
        int n = 0;
        try (Raster r = RasterLoader.load(p, 0, false, List.of(new Resampling(3035, 10, 0, Method.BILINEAR), new Resampling(25832, 20, 0, Method.BILINEAR)))) {
            RasterLocation l = r.getMetadata().getLocation();
            for (int y = 0; y < r.getHeight(); y++) {
                for (int x = 0; x < r.getWidth(); x++) {
                    double[] m = l.toMap(x + 0.5, y + 0.5);
                    double c = (m[0] - 700_000) / 20;
                    double q = (5_900_000 - m[1]) / 20;
                    float v = r.getElevation(x, y);
                    if (c > 3 && q > 3 && c < 297 && q < 257) {
                        worst = v != v ? 999 : Math.max(worst, Math.abs(v - (100 + 0.25 * (c - 0.5) + 0.5 * (q - 0.5))));
                        n++;
                    }
                }
            }
        }
        report(say("Nach EPSG:3035 und zurück liegt eine schiefe Ebene wieder, wo sie war (%,d Zellen, auf %.5f m)", n, worst), n > 70_000 && worst < 0.001, worst + " " + n);
        Files.delete(p);
    }

    /** Beim Umprojizieren dreht sich Gitternord, und mit ihm die Hangrichtung. */
    private static void directions() throws Exception {
        Path p = dir.resolve("hang.tif");
        TestTiff t = new TestTiff(200, 200, (x, y) -> 500 + 60 * Math.sin(x / 23.0) * Math.cos(y / 19.0));
        t.cellX = t.cellY = 30;
        t.west = 790_000;
        t.write(p);
        Step to = new Resampling(3857, 50, 0, Method.BILINEAR);
        List<Double> off = new ArrayList<>();
        double sum = 0;
        double turn = 0;
        try (Raster first = RasterLoader.load(p, 0, false, List.of(Analysis.of(Kind.ASPECT), to)); Raster last = RasterLoader.load(p, 0, false, List.of(to, Analysis.of(Kind.ASPECT)));
                Raster slope = RasterLoader.load(p, 0, false, List.of(to, Analysis.of(Kind.SLOPE)));
                Raster plain = RasterLoader.load(p, 0, Analysis.of(Kind.ASPECT))) {
            for (int y = 10; y < last.getHeight() - 10; y++) {
                for (int x = 10; x < last.getWidth() - 10; x++) {
                    if (slope.getElevation(x, y) > 4) {
                        double d = (first.getElevation(x, y) - (double) last.getElevation(x, y) + 540) % 360 - 180;
                        if (d == d) {
                            sum += d;
                            off.add(Math.abs(d));
                        }
                    }
                }
            }
            double[] m = last.getMetadata().getLocation().toMap(last.getWidth() / 2 + 0.5, last.getHeight() / 2 + 0.5);
            double[] c = plain.getMetadata().getLocation().toCell(0, 0);
            double[] q = last.getMetadata().getLocation().to(plain.getMetadata().getLocation().getCrs()).apply(m[0], m[1]);
            c = plain.getMetadata().getLocation().toCell(q[0], q[1]);
            double d = Math.abs(plain.getElevation((int) c[0], (int) c[1]) - first.getElevation(last.getWidth() / 2, last.getHeight() / 2));
            turn = Math.min(d, 360 - d);
        }
        off.sort(null);
        double most = off.get(off.size() * 95 / 100);
        double tilt = sum / off.size();
        report(say("Hangrichtungen drehen sich beim Umprojizieren mit Gitternord (hier um %.1f°): im Mittel auf %.3f°, zu 95 %% auf %.1f° wie aus umprojizierten Höhen", turn, Math.abs(tilt), most),
                off.size() > 5000 && Math.abs(tilt) < 0.05 && most < 2 && turn > 2, off.size() + " " + tilt + " " + most + " " + turn);
        Files.delete(p);
    }

    private static void crops() throws Exception {
        int cells = 0;
        List<String> bad = new ArrayList<>();
        int n = 0;
        for (String line : Files.readAllLines(DATA.resolve("zuschnitt.csv")).stream().skip(1).toList()) {
            String[] t = line.split(";");
            Path p = DATA.resolve(t[0] + ".tif");
            n++;
            try (Raster all = RasterLoader.load(p, 0); Raster r = RasterLoader.load(p, 0, false, List.of(new Crop(0, numbers(t[1]), false)))) {
                double[] corner = r.getMetadata().getLocation().toMap(0, 0);
                double[] at = all.getMetadata().getLocation().toCell(corner[0], corner[1]);
                int x0 = (int) Math.round(at[0]);
                int y0 = (int) Math.round(at[1]);
                for (int y = 0; y < all.getHeight(); y++) {
                    for (int x = 0; x < all.getWidth(); x++) {
                        boolean inside = t[2].charAt(y * all.getWidth() + x) == '1';
                        boolean there = x >= x0 && y >= y0 && x < x0 + r.getWidth() && y < y0 + r.getHeight();
                        float mine = there ? r.getElevation(x - x0, y - y0) : Float.NaN;
                        if (Float.compare(mine, inside ? all.getElevation(x, y) : Float.NaN) != 0) {
                            bad.add(t[0] + " " + x + "|" + y);
                        }
                        cells++;
                    }
                }
            }
        }
        report(say("%d Umrisse auf drei Rastern: %,d Zellen, jede wie in GDAL innerhalb oder leer", n, cells), bad.isEmpty() && n == 9, bad.stream().limit(5).toList());
        Path p = DATA.resolve("utm.tif");
        try (Raster all = RasterLoader.load(p, 0); Raster r = RasterLoader.load(p, 0, false, List.of(new Crop(25832, new double[] {690_250, 6_009_750, 691_000, 6_009_750, 691_000, 6_009_000, 690_250, 6_009_000}, true)))) {
            boolean same = r.getWidth() == 30 && r.getHeight() == 30;
            for (int i = 0; i < 900 && same; i++) {
                same = Float.compare(r.getElevation(i % 30, i / 30), all.getElevation(10 + i % 30, 10 + i / 30)) == 0;
            }
            report("Ein Rechteck auf Zellgrenzen schneidet genau diese Zellen aus", same, r);
        }
        String[] why = {"", ""};
        double[][] odd = {{1, 1, 2, 1, 2, 2}, {690_251, 6_009_749, 690_252, 6_009_749, 690_252, 6_009_748}};
        for (int i = 0; i < 2; i++) {
            try {
                RasterLoader.load(p, 0, false, List.of(new Crop(0, odd[i], true))).close();
            } catch (IOException ex) {
                why[i] = ex.getMessage();
            }
        }
        report("Liegt der Zuschnitt daneben oder ist er kleiner als eine Zelle, steht das in der Meldung", why[0].contains("neben dem Raster") && why[1].contains("kleiner als eine Zelle"), Arrays.toString(why));
    }

    // ------------------------------------------------------------------ Rasterrechner

    private interface Math3 {
        double of(double a, double b, double c);
    }

    private static void formulas() {
        Map<String, Math3> all = new LinkedHashMap<>();
        all.put("a+b*c", (a, b, c) -> a + b * c);
        all.put("(a + b) * c", (a, b, c) -> (a + b) * c);
        all.put("a - b - c", (a, b, c) -> a - b - c);
        all.put("a / b / c", (a, b, c) -> a / b / c);
        all.put("-a^2 + b*0 + c*0", (a, b, c) -> -(a * a));
        all.put("2^a^0,5 + 0*b*c", (a, b, c) -> Math.pow(2, Math.pow(a, 0.5)));
        all.put("1,5e2 * a + .25*b - 3E-1*c", (a, b, c) -> 150 * a + 0.25 * b - 0.3 * c);
        all.put("WENN(a > 2 und b < 3; c; -c)", (a, b, c) -> a > 2 && b < 3 ? c : -c);
        all.put("if(a >= 2 or not b <= 3, c, 0)", (a, b, c) -> a >= 2 || !(b <= 3) ? c : 0);
        all.put("wenn(nicht(a <> 3) ; b ; c)", (a, b, c) -> a == 3 ? b : c);
        all.put("min(a; b; c) + max(a; b) * 10", (a, b, c) -> Math.min(a, Math.min(b, c)) + Math.max(a, b) * 10);
        all.put("wurzel(abs(a)) + ln(b) + log(c)", (a, b, c) -> Math.sqrt(Math.abs(a)) + Math.log(b) + Math.log10(c));
        all.put("sin(a) * cos(b) + tan(c / 10)", (a, b, c) -> Math.sin(a) * Math.cos(b) + Math.tan(c / 10));
        all.put("grad(atan2(a; b)) - bogen(180) + pi + 0*c", (a, b, c) -> Math.toDegrees(Math.atan2(a, b)));
        all.put("runden(a * 1,26) + abrunden(b / 3) + aufrunden(c / 7)", (a, b, c) -> Math.rint(a * 1.26) + Math.floor(b / 3) + Math.ceil(c / 7));
        all.put("rest(a * 7; 5) + vorzeichen(b - c)", (a, b, c) -> a * 7 - 5 * Math.floor(a * 7 / 5) + Math.signum(b - c));
        all.put("(a = 3) + (b == 3) * 2 + (c != 3) * 4", (a, b, c) -> (a == 3 ? 1 : 0) + (b == 3 ? 2 : 0) + (c != 3 ? 4 : 0));
        all.put("exp(-a / 2) · b × c ÷ 2", (a, b, c) -> Math.exp(-a / 2) * b * c / 2);
        List<String> bad = new ArrayList<>();
        Random random = new Random(1);
        for (Map.Entry<String, Math3> e : all.entrySet()) {
            Formula f = Formula.parse(e.getKey());
            for (int i = 0; i < 60; i++) {
                double[] v = {1 + random.nextInt(5), 1 + random.nextInt(5), 0.5 + random.nextInt(8)};
                double[] in = f.getNames().stream().mapToDouble(n -> v[n.charAt(0) - 'a']).toArray();
                double mine = f.evaluate(in);
                double should = e.getValue().of(v[0], v[1], v[2]);
                if (Math.abs(mine - should) > 1e-12 * Math.max(1, Math.abs(should))) {
                    bad.add(e.getKey() + " " + Arrays.toString(v) + ": " + mine + " statt " + should);
                    break;
                }
            }
        }
        report(all.size() + " Formeln mit deutscher und englischer Schreibweise ergeben dasselbe wie in Java", bad.isEmpty(), bad);
        double nan = Double.NaN;
        boolean empty = Double.isNaN(Formula.parse("a + 1").evaluate(nan)) && Double.isNaN(Formula.parse("wenn(a > 0; 1; 2)").evaluate(nan)) && Double.isNaN(Formula.parse("a^0").evaluate(nan))
                && Double.isNaN(Formula.parse("max(a; 5)").evaluate(nan)) && Formula.parse("sonst(a; 7)").evaluate(nan) == 7 && Formula.parse("istleer(a)").evaluate(nan) == 1
                && Double.isNaN(Formula.parse("a und 0").evaluate(nan)) && Double.isNaN(Formula.parse("wenn(a > 1; a; leer)").evaluate(1));
        report("Wo ein Wert fehlt, fehlt auch das Ergebnis, außer die Formel fragt danach", empty, "nicht überall");
        Map<String, String> u = Map.of("a", "m", "b", "m", "c", "°C");
        String units = String.join("|", Formula.parse("a - b").unit(u), Formula.parse("2 * a + 5").unit(u), Formula.parse("a / b").unit(u), Formula.parse("a * c").unit(u), Formula.parse("wenn(c > 0; a; b)").unit(u),
                Formula.parse("max(c; 0) / 10").unit(u), Formula.parse("wurzel(a)").unit(u));
        report("Die Einheit ergibt sich, wo sie eindeutig ist", units.equals("m|m|||m|°C|"), units);
    }

    private static void mistakes() {
        String[][] odd = {{"", "leer"}, {"a +", "Am Ende fehlt"}, {"(a + b", "nicht geschlossen"}, {"a + b)", "zu viel"}, {"a b", "fehlt ein Rechenzeichen"}, {"sinus(a)", "gibt es nicht"},
            {"min(a)", "mindestens 2"}, {"wenn(a; b)", "3 Werte"}, {"a $ b", "Rechenzeichen"}, {"* a", "nicht zu verstehen"}, {"1.000,5 + a", "nur ein Komma"}, {"abs", "fehlt die Klammer"},
            {"a; b", "Semikolon"}, {"(".repeat(5000) + "a", "verschachtelt"}};
        List<String> bad = new ArrayList<>();
        for (String[] o : odd) {
            try {
                Formula.parse(o[0]);
                bad.add("„" + o[0] + "“ ging durch");
            } catch (Formula.Mistake ex) {
                if (!ex.getMessage().contains(o[1])) {
                    bad.add("„" + o[0].substring(0, Math.min(20, o[0].length())) + "“: " + ex.getMessage());
                }
            }
        }
        Random random = new Random(4);
        String bits = "ab2,5.;()+-*/^<>=!& wenn min x";
        int parsed = 0;
        for (int i = 0; i < 40_000; i++) {
            StringBuilder sb = new StringBuilder();
            for (int k = random.nextInt(14); k >= 0; k--) {
                sb.append(bits.charAt(random.nextInt(bits.length())));
            }
            try {
                Formula f = Formula.parse(sb.toString());
                f.evaluate(new double[f.getNames().size()]);
                parsed++;
            } catch (Formula.Mistake ex) {
                // verstanden, dass es keine Formel ist
            } catch (RuntimeException ex) {
                bad.add(sb + ": " + ex);
            }
        }
        report(say("Fehler werden in Worten gemeldet, und 40.000 Zufallstexte bringen nichts durcheinander (%,d davon waren Formeln)", parsed), bad.isEmpty() && parsed > 100, bad.stream().limit(4).toList());
    }

    private static void rasters() throws Exception {
        TestTiff a = new TestTiff(200, 150, (x, y) -> x >= 50 && x < 60 && y >= 40 && y < 45 ? -9999 : 100 + x * 0.5 + y * 0.25);
        a.cellX = a.cellY = 10;
        a.noData = -9999.0;
        a.write(dir.resolve("a.tif"));
        TestTiff b = new TestTiff(90, 70, (x, y) -> 7 + x * 0.25 - y * 0.5);
        b.cellX = b.cellY = 25;
        b.west = 499_900;
        b.north = 6_000_050;
        b.write(dir.resolve("b.tif"));
        Formula f = Formula.parse("2 * a - b");
        double worst = 0;
        int empty = 0;
        List<Raster> in = List.of(RasterLoader.load(dir.resolve("a.tif"), 0), RasterLoader.load(dir.resolve("b.tif"), 0));
        try (Raster r = RasterLoader.calculate(f, in, 0, "m")) {
            for (int y = 0; y < 150; y++) {
                for (int x = 0; x < 200; x++) {
                    double east = 500_000 + (x + 0.5) * 10;
                    double north = 6_000_000 - (y + 0.5) * 10;
                    double c = (east - 499_900) / 25 - 0.5;
                    double q = (6_000_050 - north) / 25 - 0.5;
                    float v = r.getElevation(x, y);
                    if (x >= 50 && x < 60 && y >= 40 && y < 45) {
                        empty += v != v ? 1 : 0;
                    } else {
                        worst = v != v ? 999 : Math.max(worst, Math.abs(v - (2 * (100 + x * 0.5 + y * 0.25) - (7 + c * 0.25 - q * 0.5))));
                    }
                }
            }
            report(say("Zwei Raster mit verschiedenen Zellen: Gerechnet wird auf denen des ersten, das andere bilinear dazwischen (auf %.5f)", worst), worst < 1e-3 && empty == 50 && r.getMetadata().getUnit().equals("m"),
                    worst + " " + empty);
        }
        in = List.of(RasterLoader.load(dir.resolve("a.tif"), 0));
        try (Raster r = RasterLoader.calculate(Formula.parse("x - 500000 + 0 * a"), in, 0, "m"); Raster s = RasterLoader.calculate(Formula.parse("a / (a - 100)"), List.of(RasterLoader.load(dir.resolve("a.tif"), 0)), 0, "")) {
            report("x und y sind die Koordinaten der Zellmitte, und eine Teilung durch null ergibt eine leere Zelle", r.getElevation(17, 3) == 175 && Float.isNaN(s.getElevation(0, 0)) && s.getElevation(1, 0) == 201,
                    r.getElevation(17, 3) + " " + s.getElevation(0, 0) + " " + s.getElevation(1, 0));
        }
        TestTiff nowhere = new TestTiff(50, 50, (x, y) -> x);
        nowhere.epsg = 0;
        nowhere.write(dir.resolve("nirgends.tif"));
        String why = "";
        try {
            RasterLoader.calculate(f, List.of(RasterLoader.load(dir.resolve("a.tif"), 0), RasterLoader.load(dir.resolve("nirgends.tif"), 0)), 0, "m").close();
        } catch (IOException ex) {
            why = ex.getMessage();
        }
        report("Ein Raster ohne Lage lässt sich nicht mit einem anderer Größe verrechnen, und das wird gesagt", why.contains("nirgends") && why.contains("Lage"), why);
    }

    // ------------------------------------------------------------------ Körper

    /** 400 × 400 Zellen von genau einem halben Meter am Boden. */
    private static Path body(String name, TestTiff.Cells z) throws IOException {
        TestTiff t = new TestTiff(400, 400, z);
        t.cellX = t.cellY = 0.5 * 0.9996;
        t.west = 500_000 - 200 * t.cellX;
        Path p = dir.resolve(name + ".tif");
        t.write(p);
        return p;
    }

    private static Volume volume(Raster r, Volume.Base base, double... cells) throws IOException {
        return Volume.of(r, new Outline(cells), base, () -> false, null);
    }

    private static void check(String what, String unit, double mine, double should, double allowed) {
        double off = Math.abs(mine - should) / Math.abs(should);
        report(say("%s: %,.2f %s statt %,.2f, also auf %.4f %% genau", what, mine, unit, should, 100 * off), off <= allowed, mine + " statt " + should);
    }

    private static void bodies() throws Exception {
        double[] all = {1.5, 1.5, 398.5, 1.5, 398.5, 398.5, 1.5, 398.5};
        Volume.Base ground = new Volume.Level(0);
        try (Raster r = RasterLoader.load(body("quader", (x, y) -> x >= 100 && x < 220 && y >= 150 && y < 230 ? 12.5 : 0), 0)) {
            check("Quader, 60 × 40 × 12,5 m", "m³", volume(r, ground, all).getAbove(), 30_000, 1e-7);
        }
        try (Raster r = RasterLoader.load(body("pyramide", (x, y) -> 30 * Math.max(0, 1 - Math.max(Math.abs(x + 0.5 - 200), Math.abs(y + 0.5 - 200)) / 100)), 0)) {
            check("Pyramide, 100 m breit, 30 m hoch", "m³", volume(r, ground, all).getAbove(), 100_000, 2e-4);
        }
        TestTiff.Cells cone = (x, y) -> 40 * Math.max(0, 1 - Math.hypot(x + 0.5 - 200, y + 0.5 - 200) / 100);
        try (Raster r = RasterLoader.load(body("kegel", cone), 0)) {
            Volume v = volume(r, ground, all);
            check("Kegel, 50 m Radius, 40 m hoch", "m³", v.getAbove(), Math.PI * 2500 * 40 / 3, 1e-4);
            double flat = 198.5 * 198.5 - Math.PI * 2500;
            check("Sein Mantel", "m²", v.getSurface() - flat, Math.PI * 50 * Math.hypot(50, 40), 1e-3);
            Volume top = volume(r, new Volume.Level(20), all);
            check("Seine Spitze über 20 m", "m³", top.getAbove(), Math.PI * 625 * 20 / 3, 2e-4);
        }
        try (Raster r = RasterLoader.load(body("kuppel", (x, y) -> Math.sqrt(Math.max(0, 1600 - (x + 0.5 - 200) * (x + 0.5 - 200) / 4 - (y + 0.5 - 200) * (y + 0.5 - 200) / 4))), 0)) {
            check("Halbkugel, 40 m Radius", "m³", volume(r, ground, all).getAbove(), Math.PI * 2 / 3 * 64_000, 2e-4);
        }
        try (Raster r = RasterLoader.load(body("grube", (x, y) -> 50 - cone.at(x, y)), 0)) {
            Volume v = volume(r, new Volume.Level(50), all);
            check("Dieselbe Form als Grube", "m³", v.getBelow(), Math.PI * 2500 * 40 / 3, 1e-4);
            report("Darüber liegt dort nichts", v.getAbove() < 1e-6, v.getAbove());
        }
        // Schiefe Ebene: Rauminhalt = Fläche mal Höhe im Schwerpunkt
        try (Raster r = RasterLoader.load(body("rampe", (x, y) -> 10 + 0.1 * (x + 0.5) * 0.5 + 0.05 * (y + 0.5) * 0.5), 0)) {
            double[] tri = {33.3, 41.7, 355.2, 90.4, 120.8, 377.7};
            double area = Math.abs((tri[2] - tri[0]) * (tri[5] - tri[1]) - (tri[4] - tri[0]) * (tri[3] - tri[1])) / 2 / 4;
            double height = 10 + 0.1 * (tri[0] + tri[2] + tri[4]) / 6 + 0.05 * (tri[1] + tri[3] + tri[5]) / 6;
            Volume v = volume(r, ground, tri);
            check("Ein Dreieck auf einer Rampe, dessen Seiten Zellen zerschneiden, Fläche", "m²", v.getArea(), area, 1e-8);
            check("Sein Volumen", "m³", v.getAbove(), area * height, 1e-5);
            check("Seine Oberfläche", "m²", v.getSurface(), area * Math.sqrt(1 + 0.01 + 0.0025), 1e-6);
            Volume.Rim rim = Volume.rim(r, new Outline(tri));
            Volume over = volume(r, rim.plane(), tri);
            report(say("Über der Ebene durch seinen Rand liegt nichts: %.4f m³", over.getAbove() + over.getBelow()), over.getAbove() + over.getBelow() < 0.02 * area * 0.01, over.getAbove());
        }
        // Halde am Hang: Der Kegel steht auf der Rampe
        try (Raster r = RasterLoader.load(body("halde", (x, y) -> 100 + 0.1 * x + 0.06 * y + cone.at(x, y)), 0)) {
            double[] round = new double[144];
            for (int i = 0; i < 72; i++) {
                round[2 * i] = 200 + 130 * Math.cos(i * Math.PI / 36);
                round[2 * i + 1] = 200 + 130 * Math.sin(i * Math.PI / 36);
            }
            check("Eine Halde am Hang über der Ebene durch ihren Rand", "m³", volume(r, Volume.rim(r, new Outline(round)).plane(), round).getAbove(), Math.PI * 2500 * 40 / 3, 2e-3);
        }
        // Höhen in Fuß
        TestTiff feet = new TestTiff(100, 100, (x, y) -> 10);
        feet.cellX = feet.cellY = 0.9996;
        feet.west = 499_950;
        feet.write(dir.resolve("fuss.tif"));
        try (Raster r = RasterLoader.calculate(Formula.parse("a"), List.of(RasterLoader.load(dir.resolve("fuss.tif"), 0)), 0, "ft")) {
            check("10 Fuß hoch auf 100 × 100 m", "m³", volume(r, ground, 0, 0, 100, 0, 100, 100, 0, 100).getAbove(), 30_480, 1e-6);
        }
    }

    /** Vorher und nachher, in verschiedenen Koordinatensystemen. */
    private static void earthworks() throws Exception {
        TestTiff.Cells before = (x, y) -> 200 + 0.05 * x - 0.03 * y;
        Path p = body("vorher", before);
        Path q = body("nachher", (x, y) -> before.at(x, y) + (x >= 60 && x < 160 && y >= 100 && y < 180 ? 3 : 0) - (x >= 240 && x < 340 && y >= 200 && y < 260 ? 5 : 0));
        double[] all = {2, 2, 398, 2, 398, 398, 2, 398};
        try (Raster a = RasterLoader.load(p, 0); Raster b = RasterLoader.load(q, 0); Raster far = RasterLoader.load(p, 0, false, List.of(new Resampling(3035, 0.5, 0, Method.CUBIC)))) {
            Volume v = volume(b, new Volume.Surface(a), all);
            report(say("Auftrag %,.1f m³ statt 6.000, Abtrag %,.1f m³ statt 7.500", v.getAbove(), v.getBelow()), Math.abs(v.getAbove() - 6000) < 0.1 && Math.abs(v.getBelow() - 7500) < 0.1, v.getAbove() + " " + v.getBelow());
            Volume w = volume(b, new Volume.Surface(far), all);
            report(say("Dasselbe, wenn das alte Gelände in EPSG:3035 vorliegt: %,.1f und %,.1f m³", w.getAbove(), w.getBelow()), Math.abs(w.getAbove() - 6000) < 6 && Math.abs(w.getBelow() - 7500) < 6,
                    w.getAbove() + " " + w.getBelow());
        }
    }

    /** In Grad schrumpfen die Zellen nach Norden hin. */
    private static void degrees() throws Exception {
        TestTiff t = new TestTiff(400, 1200, (x, y) -> 2);
        t.cellX = t.cellY = 0.05;
        t.west = 0;
        t.north = 70;
        t.epsg = 4326;
        Path p = dir.resolve("grad.tif");
        t.write(p);
        try (Raster r = RasterLoader.load(p, 0)) {
            RasterLocation l = r.getMetadata().getLocation();
            double should = l.area(0, 10, 20, 10, 20, 70, 0, 70);
            Volume v = volume(r, new Volume.Level(0), 0, 0, 400, 0, 400, 1200, 0, 1200);
            check("Ein Streifen von 10° bis 70° Nord, 20° breit", "km²", v.getArea() / 1e6, should / 1e6, 1e-7);
            check("Zwei Meter Wasser darauf", "km³", v.getAbove() / 1e9, should * 2 / 1e9, 1e-7);
        }
    }

    private static Profile profile(Raster r, double... xy) throws IOException {
        Sketch.Way w = new Sketch(Sketch.Kind.LINE, r.getMetadata().getLocation(), xy).way(r.getMetadata().getLocation());
        return Profile.of(r, w.cells(), w.distance(), () -> false);
    }

    private static void profiles() throws Exception {
        double step = 0.5 * 0.9996;
        double west = 500_000 - 200 * step;
        try (Raster r = RasterLoader.load(dir.resolve("rampe.tif"), 0)) {
            Profile p = profile(r, west + 20 * step, 6_000_000 - 30 * step, west + 320 * step, 6_000_000 - 30 * step, west + 320 * step, 6_000_000 - 230 * step);
            double worst = 0;
            for (int i = 0; i < p.size(); i++) {
                double d = p.getDistance(i);
                worst = Math.max(worst, Math.abs(p.getValue(i) - (10 + 0.1 * (10 + Math.min(150, d)) + 0.05 * (15 + Math.max(0, d - 150)))));
            }
            report(say("Profil über die Rampe, 250 m mit einem Knick: an %d Stellen auf %.5f m richtig", p.size(), worst), worst < 1e-4 && Math.abs(p.getLength() - 250) < 1e-5, worst + " " + p.getLength());
            double over = 150 * Math.hypot(1, 0.1) + 100 * Math.hypot(1, 0.05);
            report(say("Anstieg %.3f m, steilste Stelle %.2f %%, Weg über das Gelände %.3f m", p.getAscent(), 100 * p.getSteepest(), p.getSurface()),
                    Math.abs(p.getAscent() - 20) < 1e-3 && p.getDescent() < 1e-3 && Math.abs(p.getSteepest() - 0.1) < 1e-4 && Math.abs(p.getSurface() - over) < 1e-3, p.getAscent() + " " + p.getSteepest() + " " + p.getSurface());
        }
        try (Raster r = RasterLoader.load(dir.resolve("kegel.tif"), 0); Raster far = RasterLoader.load(dir.resolve("kegel.tif"), 0, false, List.of(new Resampling(4258, 4e-6, 0, Method.CUBIC)))) {
            double y = 6_000_000 - 200 * step;
            double[] line = {west + 40 * step, y, west + 360 * step, y};
            Profile p = profile(r, line);
            report(say("Quer über den Kegel: %.2f m hinauf und hinab, höchste Stelle %.2f m nach %.2f m", p.getAscent(), p.getValue(p.getHighest()), p.getDistance(p.getHighest())),
                    Math.abs(p.getAscent() - 40) < 0.3 && Math.abs(p.getAscent() - p.getDescent()) < 0.01 && Math.abs(p.getDistance(p.getHighest()) - 80) < 0.6, p.getAscent() + " " + p.getDistance(p.getHighest()));
            Sketch s = new Sketch(Sketch.Kind.LINE, r.getMetadata().getLocation(), line);
            Sketch.Way w = s.way(r.getMetadata().getLocation());
            Profile q = Profile.of(far, s.cells(w.xy(), far.getMetadata().getLocation()), w.distance(), () -> false);
            double worst = 0;
            for (int i = 0; i < p.size(); i++) {
                worst = Math.max(worst, Math.abs(p.getValue(i) - q.getValue(i)));
            }
            report(say("Dieselbe Strecke durch dasselbe Gelände in Länge und Breite: überall auf %.2f m gleich", worst), worst < 0.35, worst);
        }
        try (Raster r = RasterLoader.load(DATA.resolve("utm.tif"), 0)) {
            Profile p = profile(r, 690_000 - 300, 6_009_700, 690_000 + 90 * 25 + 300, 6_009_700);
            int before = 0;
            int holes = 0;
            for (int i = 0; i < p.size(); i++) {
                double x = 689_700 + p.getDistance(i) / p.getLength() * 2850;
                boolean there = x > 690_000 + 1e-6 && x < 692_250 - 1e-6 && !(x > 690_500 + 1e-6 && x < 690_675 - 1e-6);
                before += there ? 0 : 1;
                holes += there != (p.getValue(i) == p.getValue(i)) && Math.abs(x - 690_500) > 1 && Math.abs(x - 690_675) > 1 && Math.abs(x - 690_000) > 1 && Math.abs(x - 692_250) > 1 ? 1 : 0;
            }
            report(say("Außerhalb des Rasters und in seinen Lücken hat das Profil keine Werte (%d Stellen)", before), holes == 0 && before > 30, holes + " falsch");
        }
    }

    // ------------------------------------------------------------------ Große Raster

    /** Höhen, die sich aus Spalte und Zeile nachrechnen lassen. */
    private static double rough(int x, int y) {
        return 500 + 200 * Math.sin(x * 0.0021) * Math.cos(y * 0.0017) + 8 * Math.sin(x * 0.05 + y * 0.031);
    }

    /** Eine Lücke, die die Datei nicht vermerkt und keine Stichprobe trifft, bleibt auf jedem Rechenweg eine Lücke. */
    private static void hidden() throws Exception {
        TestTiff.Cells z = (x, y) -> x >= 1203 && x < 1206 && y >= 901 && y < 903 ? -9999 : rough(x, y);
        TestTiff t = new TestTiff(2600, 1900, z);
        t.cellX = t.cellY = 10;
        Path p = dir.resolve("verborgen.tif");
        t.write(p);
        double[] o = {500_000 + 500, 6_000_000 - 100, 500_000 + 25_500, 6_000_000 - 100, 500_000 + 25_500, 6_000_000 - 18_900, 500_000 + 500, 6_000_000 - 18_900};
        Map<String, List<Step>> ways = new LinkedHashMap<>();
        ways.put("Zuschnitt", List.of(new Crop(0, o, true)));
        ways.put("gröbere Zellen", List.of(new Resampling(0, 20, 0, Method.MEAN)));
        ways.put("Zuschnitt, feinere Zellen und Neigung", List.of(new Crop(0, o, true), new Resampling(0, 5, 0, Method.BILINEAR), Analysis.of(Kind.SLOPE)));
        List<String> bad = new ArrayList<>();
        for (Map.Entry<String, List<Step>> w : ways.entrySet()) {
            try (Raster r = RasterLoader.load(p, 0, false, w.getValue())) {
                boolean sampled = !r.isComplete();
                r.complete(null);
                RasterLocation l = r.getMetadata().getLocation();
                double[] c = l.toCell(500_000 + 12_045, 6_000_000 - 9_020);
                float low = r.getDistribution().getMin();
                float there = r.getElevation((int) c[0], (int) c[1]);
                boolean slope = w.getValue().size() > 1;
                // Bei gröberen Zellen bleiben neben der Lücke zwei der vier alten übrig
                boolean right = w.getKey().startsWith("gröber") ? there > 200 && there < 800 : there != there;
                if (!r.isComplete() || !right || low < (slope ? 0 : 200) || r.getDistribution().getMax() > 800 || !sampled && !w.getKey().startsWith("gröber")) {
                    bad.add(w.getKey() + ": " + there + " " + low + " " + r);
                }
            }
        }
        try (Raster r = RasterLoader.calculate(Formula.parse("a - b"), List.of(RasterLoader.source(p, 0, false, List.of()), RasterLoader.source(p, 0, false, List.of())), 0, "m")) {
            r.complete(null);
            if (r.getDistribution().getMin() != 0 || r.getDistribution().getMax() != 0 || r.getDistribution().getCount() != 2600L * 1900 - 6) {
                bad.add("Formel: " + r);
            }
        }
        report("Eine Lücke, die die Datei verschweigt, bleibt beim Zuschneiden, Umrechnen und Verrechnen leer", bad.isEmpty(), bad);
        Files.delete(p);
    }

    private static void large() throws Exception {
        TestTiff f = new TestTiff(10_000, 10_000, Phase7Check::rough);
        f.cellX = f.cellY = 10;
        Path p = dir.resolve("riesig.tif");
        f.write(p);
        String[][] jobs = {{"zuschnitt", "Zuschnitt entlang eines Umrisses aus"}, {"system", "Umprojizieren nach EPSG:3857 von"}, {"zellen", "Zellen von 25 m aus"}, {"formel", "Formel über zwei Raster mit je"}};
        for (String[] job : jobs) {
            Process run = new ProcessBuilder(ProcessHandle.current().info().command().orElse("java"), "-Xmx" + HEAP + "m", "-Xms128m", "-XX:+UseSerialGC",
                    "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-cp", System.getProperty("java.class.path"), Phase7Check.class.getName(), p.toString(), job[0])
                    .redirectErrorStream(true).start();
            List<String> lines = new ArrayList<>();
            try (BufferedReader in = new BufferedReader(new InputStreamReader(run.getInputStream(), StandardCharsets.UTF_8))) {
                in.lines().filter(l -> !l.startsWith("Picked up")).forEach(lines::add);
            }
            boolean good = run.waitFor() == 0 && lines.size() == 1;
            double first = good ? Double.parseDouble(lines.get(0).split(";")[0]) : 0;
            report(job[1] + " 10 000 × 10 000 Zellen, mit höchstens " + HEAP + " MB" + (good ? ": " + lines.get(0).split(";")[1] : ""),
                    !good ? String.join(" | ", lines) : first >= 2 ? "das erste Bild kam nicht in zwei Sekunden" : "");
        }
        Files.delete(p);
    }

    /** Läuft im eigenen Java: öffnen wie das Programm, dann ganz rechnen und an einzelnen Stellen nachmessen. */
    private static void measure(Path file, String job) throws IOException {
        long t = System.nanoTime();
        double[] o = {510_000, 5_990_000, 560_000, 5_995_000, 590_000, 5_950_000, 540_000, 5_910_000, 505_000, 5_940_000};
        Raster r = switch (job) {
            case "zuschnitt" -> RasterLoader.load(file, 0, false, List.of(new Crop(0, o, false)));
            case "system" -> RasterLoader.load(file, 0, false, List.of(new Resampling(3857, 0, 0, Method.BILINEAR)));
            case "zellen" -> RasterLoader.load(file, 0, false, List.of(new Resampling(0, 25, 0, Method.MEAN)));
            default -> RasterLoader.calculate(Formula.parse("(a - b) + wenn(a > 500; 1; 2)"), List.of(RasterLoader.source(file, 0, false, List.of()), RasterLoader.source(file, 0, false, List.of())), 0, "m");
        };
        try (r) {
            ElevationClipRange range = ElevationClipRange.forDisplay(r);
            r.overview(200_000);
            double first = (System.nanoTime() - t) / 1e9;
            r.complete(null);
            double all = (System.nanoTime() - t) / 1e9;
            RasterLocation l = r.getMetadata().getLocation();
            Crs utm = CrsRegistry.find(25832);
            Random random = new Random(8);
            double worst = 0;
            int seen = 0;
            for (int i = 0; i < 300; i++) {
                int x = random.nextInt(r.getWidth());
                int y = random.nextInt(r.getHeight());
                float v = r.getElevation(x, y);
                double[] m = l.toMap(x + 0.5, y + 0.5);
                double[] q = job.equals("system") ? l.to(utm).apply(m[0], m[1]) : m;
                double c = (q[0] - 500_000) / 10 - 0.5;
                double z = (6_000_000 - q[1]) / 10 - 0.5;
                if (v == v && c > 1 && z > 1 && c < 9998 && z < 9998) {
                    // Zwischen den Zellen und im Mittel weicht die glatte Formel um die Krümmung einer Zelle ab
                    double should = 500 + 200 * Math.sin(c * 0.0021) * Math.cos(z * 0.0017) + 8 * Math.sin(c * 0.05 + z * 0.031);
                    worst = Math.max(worst, Math.abs(v - (job.equals("formel") ? rough((int) Math.rint(c), (int) Math.rint(z)) > 500 ? 1 : 2 : should)));
                    seen++;
                }
            }
            System.gc();
            long used = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory() >> 20;
            System.out.printf(Locale.ROOT, "%.3f;", first);
            System.out.printf(Locale.GERMANY, "erstes Bild nach %.2f s, alles gerechnet nach %.1f s, %d MB belegt%n", first, all, used);
            if (range.getClipMax() <= range.getClipMin() || seen < 100 || worst > (job.equals("zellen") ? 0.1 : 0.05)) {
                System.out.println(range + " " + seen + " Stellen, Abweichung " + worst);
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

    private static double height(double x, double y) {
        return 420 + 0.36 * x + 0.22 * y + 60 * Math.sin(x * 0.018) * Math.cos(y * 0.014) + 9 * Math.sin(x * 0.11 + y * 0.07);
    }

    private static void write() throws IOException {
        TestTiff t = new TestTiff(W, H, (x, y) -> height(x, y));
        place(t);
        t.write(dir.resolve("gelaende.tif"));
        t = new TestTiff(W, H, (x, y) -> height(x, y) + 20 * Math.exp(-(Math.pow(x - 150, 2) + Math.pow(y - 100, 2)) / 400) - 15 * Math.exp(-(Math.pow(x - 280, 2) + Math.pow(y - 200, 2)) / 600));
        place(t);
        t.write(dir.resolve("spaeter.tif"));
        t = new TestTiff(W, H, (x, y) -> (x / 8 * 7 + y / 8 * 3) & 0xFF);
        place(t);
        t.type = TestTiff.Type.BYTE;
        t.photometric = 3;
        t.colours = new int[256];
        Arrays.setAll(t.colours, c -> c * 0x010305 + 0x202020 & 0xFFFFFF);
        t.write(dir.resolve("nutzung.tif"));
        t = new TestTiff(W, H, 4, (b, x, y) -> b == 0 ? 60 + x / 4 : b == 1 ? 200 - y / 4 : b == 2 ? (x + y) % 200 : 90 + (x * y) % 120);
        place(t);
        t.type = TestTiff.Type.BYTE;
        t.photometric = 2;
        t.names = new String[] {"Rot", "Grün", "Blau", "Infrarot"};
        t.write(dir.resolve("luftbild.tif"));
    }

    private static void place(TestTiff t) {
        t.cellX = t.cellY = CELL;
        t.west = EAST;
        t.north = NORTH;
    }

    private static Layer active() { return studio.layers.getActive(); }

    private static void only(String... names) throws Exception {
        run("project.new");
        open(names);
        ui(() -> {
            window.setMode(ViewPane.Mode.BOTH);
            studio.stage.setLight(false, 315, 45);
            studio.fitAll();
        });
        settled();
    }

    private static void mouse(Component view, int id, int x, int y, int button, int clicks) throws Exception {
        int held = button == MouseEvent.BUTTON3 ? InputEvent.BUTTON3_DOWN_MASK : InputEvent.BUTTON1_DOWN_MASK;
        boolean plain = id == MouseEvent.MOUSE_MOVED;
        ui(() -> view.dispatchEvent(new MouseEvent(view, id, System.currentTimeMillis(), plain ? 0 : held, x, y, clicks, false, plain || id == MouseEvent.MOUSE_DRAGGED ? MouseEvent.NOBUTTON : button)));
    }

    private static void click(Component view, int x, int y, int button, int clicks) throws Exception {
        mouse(view, MouseEvent.MOUSE_MOVED, x, y, MouseEvent.NOBUTTON, 0);
        mouse(view, MouseEvent.MOUSE_PRESSED, x, y, button, clicks);
        mouse(view, MouseEvent.MOUSE_RELEASED, x, y, button, clicks);
        mouse(view, MouseEvent.MOUSE_CLICKED, x, y, button, clicks);
    }

    private static void click(Component view, Point p) throws Exception {
        click(view, p.x, p.y, MouseEvent.BUTTON1, 1);
    }

    private static void drag(Component view, Point from, Point to) throws Exception {
        mouse(view, MouseEvent.MOUSE_MOVED, from.x, from.y, MouseEvent.NOBUTTON, 0);
        mouse(view, MouseEvent.MOUSE_PRESSED, from.x, from.y, MouseEvent.BUTTON1, 1);
        for (int i = 1; i <= 5; i++) {
            mouse(view, MouseEvent.MOUSE_DRAGGED, from.x + (to.x - from.x) * i / 5, from.y + (to.y - from.y) * i / 5, MouseEvent.BUTTON1, 1);
        }
        mouse(view, MouseEvent.MOUSE_RELEASED, to.x, to.y, MouseEvent.BUTTON1, 1);
    }

    /** Bildpunkt der Karte zu einer Stelle im Gelände, gezählt in Zellen. */
    private static Point on(double col, double row) {
        SceneFrame f = studio.stage.getFrame();
        double[] at = f.toModel(EAST + col * CELL, NORTH - row * CELL);
        double[] a = studio.map.toModel(0, 0);
        double[] b = studio.map.toModel(1, 1);
        return new Point((int) Math.floor((at[0] - a[0]) / (b[0] - a[0])), (int) Math.floor((at[1] - a[1]) / (b[1] - a[1])));
    }

    /** Koordinate in der Mitte eines Bildpunkts der Karte. */
    private static double[] coordinate(Point p) {
        double[] m = studio.map.toModel(p.x + 0.5, p.y + 0.5);
        return studio.stage.getFrame().toMap(m[0], m[1]);
    }

    private static Sketch sketch() { return studio.drawing.getSketch(); }

    private static boolean same(double[] points, double[]... should) {
        boolean good = points.length == 2 * should.length;
        for (int i = 0; good && i < should.length; i++) {
            good = Math.hypot(points[2 * i] - should[i][0], points[2 * i + 1] - should[i][1]) < 1e-6;
        }
        return good;
    }

    /** Zeichnet, ohne die Maus zu bemühen; die Punkte in Zellen. */
    private static void sketch(Sketch.Kind kind, double... cells) throws Exception {
        ui(() -> {
            SceneFrame f = studio.stage.getFrame();
            studio.drawing.start(kind, null);
            CrsTransform t = CrsTransform.between(CrsRegistry.find(25832), f.getReference().getCrs(), EAST, NORTH);
            for (int i = 0; i < cells.length; i += 2) {
                double[] c = t.apply(EAST + cells[i] * CELL, NORTH - cells[i + 1] * CELL);
                double[] m = f.toModel(c[0], c[1]);
                studio.drawing.click(f, m[0], m[1]);
            }
            studio.drawing.finish();
        });
    }

    private static void drawing() throws Exception {
        only("gelaende");
        double[] centre = studio.map.getCentre();
        double step = studio.map.getMetresPerPixel();
        Point[] p = {on(60, 50), on(260, 60), on(250, 210)};
        run("measure.line");
        for (Point q : p) {
            click(studio.map, q);
        }
        Sketch open = sketch();
        boolean active = studio.drawing.isActive();
        click(studio.map, p[2].x, p[2].y, MouseEvent.BUTTON1, 2);
        double[] c = Arrays.stream(p).flatMapToDouble(q -> Arrays.stream(coordinate(q))).toArray();
        double should = Geodesy.length(CrsRegistry.find(25832), c);
        report("Drei Klicks und ein Doppelklick auf der Karte ergeben eine Strecke durch genau diese Stellen", active && open.size() == 3 && !studio.drawing.isActive()
                && same(sketch().getPoints(), coordinate(p[0]), coordinate(p[1]), coordinate(p[2])), open.size() + " " + Arrays.toString(sketch().getPoints()));
        report(say("Ihre Länge: %,.2f m auf dem Ellipsoid, %,.2f m im Gitter", sketch().getLength(), Math.hypot(c[2] - c[0], c[3] - c[1]) + Math.hypot(c[4] - c[2], c[5] - c[3])),
                Math.abs(sketch().getLength() - should) < 1e-6, should);
        report("Die Ansicht bleibt dabei stehen, und der Doppelklick passt sie nicht ein", studio.map.isFitted() && Arrays.equals(centre, studio.map.getCentre()) && step == studio.map.getMetresPerPixel(), "bewegt");

        drag(studio.map, p[1], new Point(p[1].x + 40, p[1].y - 25));
        report("Eine Ecke lässt sich ziehen; die anderen bleiben, und die Karte auch", same(sketch().getPoints(), coordinate(p[0]), coordinate(new Point(p[1].x + 40, p[1].y - 25)), coordinate(p[2]))
                && Arrays.equals(centre, studio.map.getCentre()), Arrays.toString(sketch().getPoints()));
        String[] copied = {""};
        run("measure.copy");
        ui(() -> copied[0] = clipboard());
        report("Kopiert werden Maße und Eckpunkte", copied[0].contains("Länge genau in m") && copied[0].lines().filter(l -> l.startsWith("Punkt ")).count() == 3 && copied[0].contains("EPSG:25832"), copied[0]);

        run("measure.area");
        Point[] a = {on(80, 60), on(300, 80), on(280, 240), on(100, 220)};
        click(studio.map, a[0]);
        drag(studio.map, on(200, 200), on(220, 180));
        boolean moved = !Arrays.equals(centre, studio.map.getCentre());
        int after = sketch().size();
        Point[] b = {on(300, 80), on(280, 240), on(100, 220)};
        double[][] at = new double[4][];
        at[0] = Arrays.copyOf(sketch().getPoints(), 2);
        for (int i = 0; i < 3; i++) {
            at[i + 1] = coordinate(b[i]);
            click(studio.map, b[i]);
        }
        click(studio.map, on(10, 10));
        run("measure.undo");
        click(studio.map, 50, 50, MouseEvent.BUTTON3, 1);
        double area = Geodesy.area(CrsRegistry.find(25832), Arrays.stream(at).flatMapToDouble(Arrays::stream).toArray());
        report("Wer beim Messen zieht, verschiebt die Karte und setzt keinen Punkt; der letzte Punkt lässt sich zurücknehmen, die rechte Taste schließt ab", moved && after == 1 && !studio.drawing.isActive()
                && same(sketch().getPoints(), at), moved + " " + after + " " + Arrays.toString(sketch().getPoints()));
        report(say("Fläche %,.1f m², Umfang %,.1f m", sketch().getArea(), sketch().getLength()), Math.abs(sketch().getArea() - area) < 1e-6 * area, area);

        ui(studio::fitAll);
        run("measure.box");
        Point from = on(100, 100);
        Point to = on(200, 180);
        drag(studio.map, from, to);
        boolean done = !studio.drawing.isActive() && sketch() != null && sketch().getKind() == Sketch.Kind.BOX && same(sketch().getPoints(), coordinate(from), coordinate(to));
        double[] before = coordinate(new Point(to.x, from.y));
        drag(studio.map, new Point(to.x, from.y), new Point(to.x + 30, from.y - 20));
        double[] corners = sketch().getCorners();
        double[] now = coordinate(new Point(to.x + 30, from.y - 20));
        report("Ein Rechteck lässt sich aufziehen, und an einer Ecke gezogen bleibt es eines", done && corners.length == 8 && same(corners, new double[] {coordinate(from)[0], now[1]}, now, new double[] {now[0], coordinate(to)[1]},
                coordinateOf(coordinate(from)[0], coordinate(to)[1])) && before[0] != now[0], Arrays.toString(corners));
        run("measure.clear");
        boolean[] can = new boolean[4];
        ui(() -> {
            can[0] = window.getCommands().finde("measure.finish").geht() || window.getCommands().finde("measure.undo").geht() || window.getCommands().finde("measure.clear").geht()
                    || window.getCommands().finde("measure.copy").geht();
        });
        run("measure.line");
        click(studio.map, p[0]);
        ui(() -> {
            can[1] = window.getCommands().finde("measure.finish").geht();
            can[2] = window.getCommands().finde("measure.undo").geht() && window.getCommands().finde("measure.line").an();
        });
        run("measure.finish");
        ui(() -> can[3] = studio.drawing.isActive());
        report("Entfernen, Zurücknehmen und Abschließen sind nur da, wenn es etwas dafür gibt", sketch() != null && !can[0] && !can[1] && can[2] && can[3], Arrays.toString(can));
        run("measure.clear");
        // Zwei Seiten, die sich kreuzen
        sketch(Sketch.Kind.AREA, 50, 50, 200, 200, 200, 50, 50, 200);
        report("Ein Umriss, der sich überschneidet, bekommt keine Fläche", sketch() != null && sketch().isCrossed() && !MeasurePanel.figures(sketch()).containsKey("Fläche"), sketch());
        run("measure.clear");
    }

    private static double[] coordinateOf(double x, double y) {
        return new double[] {x, y};
    }

    private static String clipboard() {
        try {
            return (String) Toolkit.getDefaultToolkit().getSystemClipboard().getData(DataFlavor.stringFlavor);
        } catch (Exception ex) {
            return ex.toString();
        }
    }

    /** Was beim Wechsel des Bezugs, der Ansicht und der Ebenen mit einer Messung geschieht. */
    private static void keys() throws Exception {
        only("gelaende");
        sketch(Sketch.Kind.AREA, 100, 80, 220, 90, 200, 200);
        Sketch s = sketch();
        double area = s.getArea();
        Layer l = active();
        ui(() -> studio.resample(l, new Resampling(3857, 0, 0, Method.BILINEAR)));
        settled();
        boolean other = studio.stage.getFrame().getReference().getCrs().getCode() == 3857;
        Outline o = s.outline(active().getRaster().getMetadata().getLocation());
        Volume v = Volume.of(active().getRaster(), o, new Volume.Level(0), () -> false, null);
        report(say("Wird das Gelände umprojiziert, bleibt die Messung am Ort: %,.1f m², in den neuen Zellen %,.1f m²", area, v.getArea()), other && sketch() == s && Math.abs(v.getArea() / area - 1) < 1e-6, v.getArea());
        int gold = 0;
        java.awt.image.BufferedImage image = studio.map.renderSnapshot();
        SceneFrame f = studio.stage.getFrame();
        double[] c = s.getCorners();
        double[] m = new double[2];
        f.place(s.getPlace()).model(s.getPlace().toCell(c[0], c[1])[0], s.getPlace().toCell(c[0], c[1])[1], m);
        double[] a = studio.map.toModel(0, 0);
        double[] b = studio.map.toModel(1, 1);
        int px = (int) Math.round((m[0] - a[0]) / (b[0] - a[0]));
        int py = (int) Math.round((m[1] - a[1]) / (b[1] - a[1]));
        for (int i = -1; i <= 1; i++) {
            int rgb = image.getRGB(px + i, py);
            gold += (rgb >> 16 & 0xFF) > 220 && (rgb >> 8 & 0xFF) > 190 && (rgb & 0xFF) < 170 ? 1 : 0;
        }
        report("Sie steht auch im gespeicherten Bild, an der richtigen Stelle", gold == 3, gold + " an " + px + "|" + py);
        ui(() -> studio.layers.clear());
        report("Ohne Ebenen verschwindet sie", sketch() == null && !studio.drawing.isActive(), sketch());
    }

    private static void terrain() throws Exception {
        only("gelaende");
        ui(() -> {
            studio.stage.setExaggeration(2);
            studio.canvas.look(30, 50);
        });
        settled();
        int w = studio.canvas.getWidth();
        int h = studio.canvas.getHeight();
        run("measure.line");
        double[][] at = new double[3][];
        int[][] px = {{w * 2 / 5, h / 2}, {w / 2, h * 11 / 20}, {w * 3 / 5, h * 19 / 40}};
        for (int i = 0; i < 3; i++) {
            Probe q = under(studio.canvas, px[i][0], px[i][1]);
            at[i] = new double[] {q.x(), q.y()};
            click(studio.canvas, px[i][0], px[i][1], MouseEvent.BUTTON1, 1);
        }
        float yaw = studio.canvas.getViewMatrix().getYawDegrees();
        drag(studio.canvas, new Point(w / 2, h / 4), new Point(w / 2 + 40, h / 4));
        boolean turned = studio.canvas.getViewMatrix().getYawDegrees() != yaw;
        int n = sketch().size();
        click(studio.canvas, 5, 5, MouseEvent.BUTTON1, 1);
        report("Auch im Gelände setzt ein Klick den Punkt, auf den der Zeiger weist; Ziehen dreht wie sonst, und ein Klick neben das Gelände zählt nicht", turned && n == 3 && sketch().size() == 3
                && same(sketch().getPoints(), at), turned + " " + n + " " + Arrays.toString(sketch().getPoints()) + " " + Arrays.deepToString(at));
        run("measure.finish");
        settled();
        java.awt.image.BufferedImage with = studio.canvas.renderSnapshot();
        run("measure.clear");
        java.awt.image.BufferedImage without = studio.canvas.renderSnapshot();
        int changed = 0;
        for (int i = 0; i < w * h; i++) {
            changed += with.getRGB(i % w, i / w) != without.getRGB(i % w, i / w) ? 1 : 0;
        }
        report(say("Die Strecke liegt sichtbar auf dem Gelände (%,d Bildpunkte)", changed), changed > 600 && changed < w * h / 10, changed);
    }

    // ------------------------------------------------------------------ Fenster

    private interface Ready {
        boolean yes();
    }

    private static boolean wait(Ready r) throws Exception {
        boolean[] b = {false};
        for (int i = 0; i < 2000 && !b[0]; i++) {
            Thread.sleep(5);
            ui(() -> b[0] = r.yes());
        }
        return b[0];
    }

    /** Zeichnet jedes offene Fenster einmal und schließt es. */
    private static void closeDialogs() throws Exception {
        ui(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof javax.swing.JDialog j && j.isVisible()) {
                    draw(j.getRootPane());
                    j.dispose();
                }
            }
        });
    }

    private static void profileDialog() throws Exception {
        only("gelaende", "spaeter");
        ui(() -> studio.layers.setActive(layer("gelaende")));
        run("tool.profile");
        boolean asks = studio.drawing.isActive() && studio.drawing.getKind() == Sketch.Kind.LINE;
        ui(() -> {
            SceneFrame f = studio.stage.getFrame();
            double[] a = f.toModel(EAST + 40.5 * CELL, NORTH - 100.5 * CELL);
            double[] b = f.toModel(EAST + 380.5 * CELL, NORTH - 100.5 * CELL);
            studio.drawing.click(f, a[0], a[1]);
            studio.drawing.click(f, b[0], b[1]);
        });
        run("measure.finish");
        boolean opened = wait(() -> Arrays.stream(Window.getWindows()).anyMatch(w -> w.isVisible() && w instanceof javax.swing.JDialog));
        report("Gibt es keine Strecke, lässt das Höhenprofil erst eine zeichnen und öffnet sich dann", asks && opened, asks + " " + opened);
        closeDialogs();
        ProfileDialog[] d = {null};
        ui(() -> d[0] = ProfileDialog.show(window.frame, studio));
        wait(() -> d[0].getProfile() != null);
        Profile p = d[0].getProfile();
        double worst = 0;
        for (int i = 0; i < p.size(); i += 2) {
            double x = 40 + 340 * p.getDistance(i) / p.getLength();
            double low = height(Math.floor(x), 100);
            double high = height(Math.floor(x) + 1, 100);
            worst = Math.max(worst, Math.abs(p.getValue(i) - (low + (high - low) * (x - Math.floor(x)))));
        }
        report(say("Das Profil entspricht dem Gelände (%d Stellen, auf %.4f m)", p.size(), worst), p.size() > 600 && worst < 0.02, worst);
        ui(() -> d[0].getComparison().choose(layer("spaeter")));
        wait(() -> d[0].getOther() != null);
        double most = 0;
        for (int i = 0; i < p.size(); i++) {
            most = Math.max(most, d[0].getOther().getValue(i) - p.getValue(i));
        }
        String[] table = {""};
        ui(() -> table[0] = d[0].table());
        long lines = table[0].lines().dropWhile(s -> !s.startsWith("Entfernung in")).skip(1).filter(s -> s.split("\t").length == 5).count();
        report(say("Im Vergleich zeigt sich der neue Hügel: %.2f m; kopiert werden beide Reihen", most), Math.abs(most - 20) < 0.1 && lines == p.size(), most + " " + lines);
        ui(() -> {
            SceneFrame f = studio.stage.getFrame();
            double[] m = f.toModel(EAST + 40.5 * CELL, NORTH - 300.5 * CELL);
            studio.drawing.move(f, 1, m[0], m[1]);
        });
        boolean follows = wait(() -> d[0].getProfile() != null && Math.abs(d[0].getProfile().getLength() - sketch().getLength()) < 1e-6);
        report("Wird eine Ecke gezogen, folgt das Profil", follows && Math.abs(d[0].getProfile().getValue(d[0].getProfile().size() - 1) - height(40, 300)) < 0.02, follows);
        ui(() -> studio.layers.remove(layer("spaeter")));
        wait(() -> d[0].getProfile() != null && d[0].getOther() == null);
        report("Verschwindet die zweite Ebene, bleibt das Profil der ersten", d[0].getProfile() != null && d[0].getOther() == null, "nicht");
        closeDialogs();
        run("measure.clear");
    }

    private static void volumeDialog() throws Exception {
        only("gelaende", "spaeter");
        ui(() -> studio.layers.setActive(layer("spaeter")));
        sketch(Sketch.Kind.BOX, 110, 60, 190, 140);
        VolumeDialog[] d = {null};
        ui(() -> d[0] = VolumeDialog.show(window.frame, studio));
        wait(() -> d[0].getVolume() != null);
        ui(() -> d[0].choose(VolumeDialog.Reference.LEVEL, "500", null));
        wait(() -> d[0].getVolume() != null && d[0].figures().getOrDefault("Höhe der Bezugsfläche", "").startsWith("500"));
        double above = 0;
        double below = 0;
        for (int y = 60; y < 140; y++) {
            for (int x = 110; x < 190; x++) {
                double h = (float) (height(x, y) + 20 * Math.exp(-(Math.pow(x - 150, 2) + Math.pow(y - 100, 2)) / 400) - 15 * Math.exp(-(Math.pow(x - 280, 2) + Math.pow(y - 200, 2)) / 600)) - 500.0;
                double[] g = layer("spaeter").getRaster().getMetadata().getLocation().groundAt(x + 0.5, y + 0.5);
                above += Math.max(0, h) * g[0] * -g[3];
                below += Math.max(0, -h) * g[0] * -g[3];
            }
        }
        Volume v = d[0].getVolume();
        report(say("Über 500 m liegen %,.0f m³, darunter fehlen %,.0f m³; nachgerechnet auf %.1e", v.getAbove(), v.getBelow(), Math.abs(v.getAbove() / above - 1)),
                Math.abs(v.getAbove() / above - 1) < 1e-6 && Math.abs(v.getBelow() - below) < 1e-6 * above, above + " " + below);
        ui(() -> d[0].choose(VolumeDialog.Reference.LAYER, null, layer("gelaende")));
        wait(() -> d[0].getVolume() != null && d[0].figures().containsKey("Auftrag (höher als der Vergleich)"));
        // Das Rechteck reicht zwei Halbmesser weit und schneidet die Ausläufer des Hügels ab: je Richtung bleibt erf(2)
        double hill = 20 * Math.PI * 400 * CELL * CELL / 0.9996 / 0.9996 * 0.995322265 * 0.995322265;
        report(say("Gegen das frühere Gelände: ein Auftrag von %,.0f m³, als Formel %,.0f", d[0].getVolume().getAbove(), hill), Math.abs(d[0].getVolume().getAbove() / hill - 1) < 0.001, d[0].getVolume().getAbove());
        String[] t = {""};
        ui(() -> t[0] = d[0].table());
        report("Die kopierte Tabelle nennt Ebene, Bezug, Werte und alle vier Ecken", t[0].contains("spaeter") && t[0].contains("gelaende") && t[0].lines().filter(s -> s.startsWith("Ecke ")).count() == 4, t[0]);
        closeDialogs();
        run("measure.clear");
    }

    // ------------------------------------------------------------------ Neue Ebenen

    private static void cropLayers() throws Exception {
        only("gelaende");
        Layer all = active();
        ui(() -> {
            studio.zoomIn();
            studio.zoomIn();
            studio.map.arrow(1, 0);
        });
        settled();
        double[] centre = studio.map.getCentre();
        double step = studio.map.getMetresPerPixel();
        run("tool.crop");
        boolean asks = studio.drawing.isActive() && studio.drawing.getKind() == Sketch.Kind.BOX;
        drag(studio.map, on(120.2, 90.2), on(260.7, 210.7));
        settled();
        Layer cut = active();
        boolean replaced = cut != all && cut.isVisible() && !all.isVisible() && cut.getName().equals("Ausschnitt · gelaende") && sketch() == null;
        double worst = 0;
        RasterLocation l = cut.getRaster().getMetadata().getLocation();
        double[] corner = l.toMap(0.5, 0.5);
        int x0 = (int) Math.floor((corner[0] - EAST) / CELL);
        int y0 = (int) Math.floor((NORTH - corner[1]) / CELL);
        for (int i = 0; i < cut.getRaster().getWidth() * cut.getRaster().getHeight(); i++) {
            int x = i % cut.getRaster().getWidth();
            int y = i / cut.getRaster().getWidth();
            worst = Math.max(worst, Math.abs(cut.getRaster().getElevation(x, y) - height(x0 + x, y0 + y)));
        }
        report(say("Zuschneiden lässt ein Rechteck aufziehen; der Ausschnitt (%d × %d Zellen) liegt am Ort und ersetzt im Bild das Ganze", cut.getRaster().getWidth(), cut.getRaster().getHeight()),
                asks && replaced && worst < 1e-3 && Math.abs(x0 - 120) <= 2 && Math.abs(cut.getRaster().getWidth() - 140) <= 3, asks + " " + replaced + " " + worst + " " + x0);
        double[] c = studio.map.getCentre();
        double[] shown = studio.stage.getFrame().toMap(c[0], c[1]);
        double[] was = new SceneFrame(all.getRaster().getMetadata().getLocation()).toMap(centre[0], centre[1]);
        report("Der Blick bleibt, wo er war", Math.hypot(shown[0] - was[0], shown[1] - was[1]) < 0.01 && Math.abs(studio.map.getMetresPerPixel() / step - 1) < 1e-4, Arrays.toString(shown) + " " + Arrays.toString(was));

        run("analysis.slope");
        settled();
        Layer slope = active();
        Raster whole = RasterLoader.load(file("gelaende").toPath(), 0, Analysis.of(Kind.SLOPE));
        worst = 0;
        for (int y = 2; y < slope.getRaster().getHeight() - 2; y++) {
            for (int x = 2; x < slope.getRaster().getWidth() - 2; x++) {
                worst = Math.max(worst, Math.abs(slope.getRaster().getElevation(x, y) - whole.getElevation(x0 + x, y0 + y)));
            }
        }
        whole.close();
        report(say("Eine Auswertung des Ausschnitts rechnet nur darin und kommt auf dasselbe (auf %.5f°)", worst), slope.getSteps().size() == 2 && slope.getRaster().getWidth() == cut.getRaster().getWidth() && worst < 1e-3,
                slope.getSteps() + " " + worst);

        only("luftbild");
        java.awt.image.BufferedImage before = studio.map.renderSnapshot();
        sketch(Sketch.Kind.AREA, 100.31, 60.17, 330.4, 100.29, 300.13, 260.38, 90.22, 230.41);
        Outline o = sketch().outline(active().getRaster().getMetadata().getLocation());
        run("tool.crop");
        settled();
        boolean kept = sketch() != null;
        run("measure.clear");
        ui(studio::fitAll);
        Layer picture = active();
        int wrong = 0;
        int seen = 0;
        Random random = new Random(5);
        boolean colour = picture.getPicture() != null;
        double[] at = picture.getRaster().getMetadata().getLocation().toMap(0.5, 0.5);
        int px = (int) Math.floor((at[0] - EAST) / CELL);
        int py = (int) Math.floor((NORTH - at[1]) / CELL);
        java.awt.Polygon inside = new java.awt.Polygon();
        for (int i = 0; i < o.getPoints().length; i += 2) {
            inside.addPoint((int) Math.round(o.getPoints()[i] * 1000), (int) Math.round(o.getPoints()[i + 1] * 1000));
        }
        for (int i = 0; i < 3000 && colour; i++) {
            int x = random.nextInt(picture.getRaster().getWidth());
            int y = random.nextInt(picture.getRaster().getHeight());
            boolean in = inside.contains((px + x) * 1000 + 500, (py + y) * 1000 + 500);
            float red = picture.getPicture().getBand(0).getElevation(x, y);
            float blue = picture.getPicture().getBand(2).getElevation(x, y);
            wrong += in ? red == 60 + (px + x) / 4 && blue == (px + x + py + y) % 200 ? 0 : 1 : red != red && blue != blue ? 0 : 1;
            seen += in ? 1 : 0;
        }
        report(say("Auch ein Luftbild lässt sich entlang eines Umrisses zuschneiden, in allen drei Farben (%d Stellen)", seen), colour && wrong == 0 && seen > 1000 && kept && before != null, wrong + " falsch");

        only("gelaende");
        sketch(Sketch.Kind.BOX, 500, 400, 520, 420);
        said.clear();
        run("tool.crop");
        report("Liegt die Fläche neben dem Raster, entsteht keine Ebene, sondern eine Meldung", studio.layers.size() == 1 && said.stream().anyMatch(s -> s.contains("neben dem Raster")), said);
        run("measure.clear");
    }

    private static void resampleLayers() throws Exception {
        only("gelaende");
        Layer all = active();
        List<Probe> before = new ArrayList<>();
        int w = studio.map.getWidth();
        int h = studio.map.getHeight();
        for (int i = 0; i < 25; i++) {
            before.add(under(studio.map, w / 3 + i % 5 * w / 15, h / 3 + i / 5 * h / 15));
        }
        ResampleDialog[] d = {null};
        boolean[] ready = new boolean[3];
        String[] text = {""};
        ui(() -> {
            d[0] = ResampleDialog.show(window.frame, studio, all);
            ready[0] = d[0].getButton().isEnabled();
            d[0].choose("gibtesnicht", null, null);
            ready[1] = d[0].getButton().isEnabled();
            d[0].choose("3857", "50", null);
            ready[2] = d[0].getButton().isEnabled();
            text[0] = String.valueOf(d[0].getResult());
            d[0].getButton().doClick();
        });
        settled();
        Layer made = active();
        double worst = 0;
        int seen = 0;
        for (Probe p : before) {
            double[] m = all.getRaster().getMetadata().getLocation().to(CrsRegistry.find(3857)).apply(p.x(), p.y());
            double[] c = made.getRaster().getMetadata().getLocation().toCell(m[0], m[1]);
            float v = made.getRaster().getElevation((int) c[0], (int) c[1]);
            worst = v == v ? Math.max(worst, Math.abs(v - p.top().value())) : worst;
            seen += v == v ? 1 : 0;
        }
        report("Das Fenster sperrt „Als neue Ebene“, solange sich nichts ändert oder das System unbekannt ist", !ready[0] && !ready[1] && ready[2] && text[0].contains("epsg=3857") && text[0].contains("cellWidth=50.0"), Arrays.toString(ready) + " " + text[0]);
        report(say("Das Gelände liegt danach in EPSG:3857 an derselben Stelle (%d Orte, höchstens %.1f m Höhenunterschied auf einer Zelle)", seen, worst),
                made != all && made.getRaster().getMetadata().getEpsg() == 3857 && !all.isVisible() && seen >= 20 && worst < 12 && made.hasScale() && made.isRelief(), worst + " " + seen + " " + made);
        ui(() -> studio.setVisible(all, true));
        settled();
        report("Beide Fassungen passen zusammen ins Bild", studio.layers.getVisible().size() == 2 && studio.stage.getCarriers().size() == 2, names(studio.layers.getVisible()));

        only("nutzung");
        Layer classes = active();
        ui(() -> studio.resample(classes, new Resampling(25833, 15, 0, Method.CUBIC)));
        settled();
        Raster r = active().getRaster();
        int odd = 0;
        for (int i = 0; i < r.getWidth() * r.getHeight(); i += 11) {
            float v = r.getElevation(i % r.getWidth(), i / r.getWidth());
            odd += v == v && v != Math.rint(v) ? 1 : 0;
        }
        report("Farbnummern werden nie gemittelt, auch wenn jemand „kubisch“ verlangt, und behalten ihre Farben", odd == 0 && active().getStyle().mode() == Style.Mode.TABLE, odd + " " + active().getStyle());
        only("luftbild");
        ui(() -> studio.resample(active(), new Resampling(0, 40, 0, Method.MEAN)));
        settled();
        report("Ein Luftbild mit gröberen Zellen bleibt ein Farbbild", active().getPicture() != null && active().getRaster().getWidth() == W / 2
                && active().getPicture().getBand(1).getElevation(30, 40) == 180, active().getRaster() + "");
    }

    private static void calculator() throws Exception {
        only("gelaende", "spaeter", "luftbild");
        ui(() -> studio.setVisible(layer("gelaende"), true));
        CalculatorDialog[] d = {null};
        Map<String, String> says = new LinkedHashMap<>();
        ui(() -> {
            d[0] = CalculatorDialog.show(window.frame, studio);
            for (String f : new String[] {"", "a", "a7", "q + 1", "b - (c", "b - c", "(a4 - a1) / (a4 + a1)"}) {
                d[0].write(f, null, 0);
                says.put(f, d[0].getVerdict() + (d[0].getButton().isEnabled() ? " [geht]" : ""));
            }
        });
        report("Der Rechner sagt, was an einer Formel fehlt, und gibt den Knopf erst frei, wenn sie stimmt", says.get("a").contains("Farbbild") && says.get("a7").contains("Bänder 1 bis 4") && says.get("q + 1").contains("nicht in der Liste")
                && says.get("b - (c").contains("Klammer") && says.get("b - c").endsWith("[geht]") && says.get("(a4 - a1) / (a4 + a1)").endsWith("[geht]")
                && says.values().stream().filter(s -> s.endsWith("[geht]")).count() == 2, says);
        ui(() -> d[0].getButton().doClick());
        settled();
        Layer index = active();
        double worst = 0;
        for (int i = 0; i < W * H; i += 13) {
            double red = 60 + i % W / 4;
            double near = 90 + (long) (i % W) * (i / W) % 120;
            worst = Math.max(worst, Math.abs(index.getRaster().getElevation(i % W, i / W) - (near - red) / (near + red)));
        }
        report(say("Ein Vegetationsindex aus zwei Bändern des Luftbilds stimmt überall (auf %.1e)", worst), worst < 1e-6 && index.getSource().kind() == Layer.Kind.FORMULA && !index.isRelief(), worst + " " + index);

        String later = letter("spaeter");
        String first = letter("gelaende");
        ui(() -> {
            CalculatorDialog c = CalculatorDialog.show(window.frame, studio);
            c.write(later + " - " + first, null, 0);
            c.getButton().doClick();
        });
        settled();
        // Die Ebene war schon gerechnet: Der Dialog ändert sie
        Layer change = active();
        ElevationClipRange range = change.getRange();
        report(say("Der Unterschied zweier Gelände: %.2f bis %.2f, Null in der Mitte der Farben", range.getClipMin(), range.getClipMax()), change == index && studio.layers.size() == 4
                && Math.abs(change.getRaster().getElevation(150, 100) - 20) < 1e-3 && range.getClipMin() == -range.getClipMax() && range.getClipMax() > 10 && range.getClipMax() <= 20.01, change + " " + range + " " + studio.layers.size());
        report("Auf Wunsch formt das Ergebnis das Gelände, von selbst nicht", !change.isRelief() && studio.stage.getCarriers().stream().noneMatch(l -> l == change), names(studio.stage.getCarriers()));
        ui(() -> {
            CalculatorDialog c = CalculatorDialog.show(window.frame, studio);
            c.write("a - b", null, 0);
            says.put("neu", c.getVerdict());
        });
        closeDialogs();
        ui(() -> {
            for (String n : new String[] {"gelaende", "spaeter", "luftbild"}) {
                studio.layers.remove(layer(n));
            }
        });
        run("layer.reload");
        settled();
        report("Ohne die Ebenen, aus denen es entstand, steht das Ergebnis weiter und lässt sich neu laden", studio.layers.size() == 1 && change.isReady() && Math.abs(change.getRaster().getElevation(150, 100) - 20) < 1e-3, change.getError());
        run("layer.duplicate");
        run("analysis.slope");
        settled();
        report("Aus einem Ergebnis lässt sich weiterrechnen", active().isReady() && active().getAnalysis() != null && active().getSource().kind() == Layer.Kind.FORMULA && active().getRaster().getDistribution().getMax() > 1, active().getError());
        report("Palette für Unterschiede: blau unter, rot über null", Palettes.builtInNames().contains("Abweichung (eingebaut)") && !change.getPalette().getPaletteName().isEmpty(), change.getPalette().getPaletteName());
    }

    /** Buchstabe, unter dem der Rechner eine Ebene führt. */
    private static String letter(String name) {
        int i = 0;
        Layer edited = active().getSource().kind() == Layer.Kind.FORMULA ? active() : null;
        if (edited != null) {
            i = (int) edited.getSource().calculation().operands().stream().map(o -> o.name().replaceAll("\\d", "")).distinct().count();
        }
        for (Layer l : studio.layers.getLayers()) {
            if (l != edited) {
                if (l.getName().equals(name)) {
                    return String.valueOf((char) ('a' + i));
                }
                // Was die Formel schon benutzt, behält seinen Namen
                i += edited != null && edited.getSource().calculation().operands().stream().anyMatch(o -> o.source().equals(l.getSource()) && o.band() == l.getBand()) ? 0 : 1;
            }
        }
        return "?";
    }

    private static void project() throws Exception {
        only("gelaende", "spaeter", "luftbild");
        File f = dir.resolve("werkzeuge.gtstudio").toFile();
        ui(() -> studio.layers.setActive(layer("gelaende")));
        run("analysis.slope");
        settled();
        ui(() -> studio.saveProject(f));
        boolean old = Files.readString(f.toPath()).contains("version=2\n");
        ui(() -> studio.layers.setActive(layer("gelaende")));
        sketch(Sketch.Kind.AREA, 100, 60, 330, 100, 300, 260, 90, 230);
        run("tool.crop");
        settled();
        run("measure.clear");
        ui(() -> studio.resample(active(), new Resampling(3857, 55.5, 0, Method.CUBIC)));
        settled();
        run("analysis.hillshade");
        settled();
        ui(() -> {
            studio.layers.setActive(layer("spaeter"));
            CalculatorDialog c = CalculatorDialog.show(window.frame, studio);
            String a = letterOf("spaeter");
            String b = letterOf("gelaende");
            c.write("wenn(" + a + " - " + b + " > 0,5; " + a + " - " + b + "; leer)", "m", 0);
            c.getButton().doClick();
        });
        settled();
        sketch(Sketch.Kind.BOX, 120, 70, 200, 150);
        run("tool.crop");
        settled();
        run("measure.clear");
        ui(studio::fitAll);
        settled();
        List<String> was = new ArrayList<>();
        java.awt.image.BufferedImage before = studio.map.renderSnapshot();
        ui(() -> {
            studio.layers.getLayers().forEach(l -> was.add(l + " " + l.getSteps() + " " + l.getSource().title() + " " + l.isVisible() + " " + l.getStyle()));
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
            studio.layers.getLayers().forEach(l -> now.add(l + " " + l.getSteps() + " " + l.getSource().title() + " " + l.isVisible() + " " + l.getStyle()));
            changed[0] = studio.isModified();
        });
        report("Zuschnitte, Gitter, Formeln und ihre Reihenfolge stehen im Projekt (" + was.size() + " Ebenen)", was.equals(now) && was.size() == 9 && !changed[0], was + "\n" + now);
        java.awt.image.BufferedImage after = studio.map.renderSnapshot();
        int off = 0;
        for (int i = 0; i < before.getWidth() * before.getHeight(); i++) {
            off += before.getRGB(i % before.getWidth(), i / before.getWidth()) != after.getRGB(i % before.getWidth(), i / before.getWidth()) ? 1 : 0;
        }
        report("Wieder geöffnet ist die Karte Bildpunkt für Bildpunkt dieselbe", off == 0, off + " anders");
        report("Die Projektdatei nennt die kleinste Fassung, die genügt", old && text.contains("version=3\n"), text.lines().limit(3).toList());
        Random random = new Random(12);
        int opened = 0;
        for (int i = 0; i < 25; i++) {
            List<String> l = new ArrayList<>(text.lines().toList());
            for (int k = 0; k < 8; k++) {
                int at = 4 + random.nextInt(l.size() - 4);
                String key = l.get(at).contains("=") ? l.get(at).substring(0, l.get(at).indexOf('=')) : ".pfad";
                l.set(at, key.contains(".datei") || key.contains(".pfad") ? l.get(at) : key + "=" + new String[] {"", "-1", "999999", "NaN", "a +", "quatsch", "0", "1 2 3 4 5 6"}[random.nextInt(8)]);
            }
            Files.writeString(f.toPath(), String.join("\n", l));
            ui(() -> studio.openProject(f));
            opened += settled() ? 1 : 0;
        }
        report("25 verfälschte Projekte öffnen sich ohne Absturz", opened == 25, opened);
    }

    /** Wie {@link #letter}, wenn keine gerechnete Ebene ausgewählt ist. */
    private static String letterOf(String name) {
        List<Layer> all = studio.layers.getLayers().stream().filter(Layer::isReady).toList();
        List<Layer> kept = new ArrayList<>();
        for (Layer l : all) {
            if (kept.stream().noneMatch(k -> k.getSource().equals(l.getSource()) && k.getSteps().equals(l.getSteps()) && k.getBand() == l.getBand())) {
                kept.add(l);
            }
        }
        for (int i = 0; i < kept.size(); i++) {
            if (kept.get(i).getName().equals(name)) {
                return String.valueOf((char) ('a' + i));
            }
        }
        return "?";
    }

    /** Befehlssuche, Tastenliste und Hinweise nennen die Tasten, wie sie auf einer deutschen Tastatur stehen. */
    private static void search() throws Exception {
        List<String> odd = window.getCommands().alle().stream().filter(b -> b.taste != null).map(b -> Shortcuts.label(b.taste))
                .filter(t -> Arrays.stream(t.split("\\+")).anyMatch(k -> k.contains("_") || k.matches("[A-Z]{2,}"))).toList();
        boolean[] own = {false};
        ui(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof Befehlspalette) {
                    own[0] = rows(w);
                }
            }
        });
        report("Die Befehlssuche nennt jede Taste beim deutschen Namen", odd.isEmpty() && own[0], odd + " " + own[0]);
    }

    private static boolean rows(Container c) {
        for (Component k : c.getComponents()) {
            if (k instanceof JList<?> list && list.getCellRenderer() instanceof CommandRow || k instanceof Container inner && rows(inner)) {
                return true;
            }
        }
        return false;
    }

    private static void endurance() throws Exception {
        only("gelaende");
        Random random = new Random(23);
        String[] ids = {"measure.line", "measure.area", "measure.box", "measure.undo", "measure.finish", "measure.clear", "tool.crop", "analysis.slope", "analysis.aspect", "analysis.contours", "analysis.variant",
            "layer.remove", "layer.visible", "layer.up", "layer.previous", "layer.next", "view.in", "view.out", "view.fit", "view.turn0", "layer.duplicate", "layer.reload", "mode.map", "mode.both", "mode.terrain",
            "palette.next", "style.relief"};
        int[] done = {0};
        long end = System.nanoTime() + 10_000_000_000L;
        while (System.nanoTime() < end) {
            int what = random.nextInt(10);
            if (what < 4) {
                Component v = random.nextBoolean() && studio.getMode().hasTerrain() ? studio.canvas : studio.map;
                Point a = new Point(random.nextInt(v.getWidth()), random.nextInt(v.getHeight()));
                if (what == 0) {
                    drag(v, a, new Point(random.nextInt(v.getWidth()), random.nextInt(v.getHeight())));
                } else {
                    click(v, a);
                }
            } else {
                ui(() -> {
                    if (studio.layers.isEmpty()) {
                        window.open(List.of(file("gelaende")));
                    } else if (studio.layers.size() > 7) {
                        studio.layers.remove(studio.layers.getLayers().get(random.nextInt(studio.layers.size())));
                    } else if (what == 4 && active() != null && active().isReady()) {
                        studio.resample(active(), new Resampling(new int[] {0, 3857, 25833, 4258}[random.nextInt(4)], 0, 0, Method.values()[random.nextInt(4)]));
                        done[0]++;
                    } else {
                        String id = ids[random.nextInt(ids.length)];
                        if (window.getCommands().finde(id).geht()) {
                            window.getCommands().finde(id).ausfuehren();
                            done[0]++;
                        }
                    }
                    if (done[0] % 5 == 0) {
                        draw(studio.map);
                        draw(studio.canvas);
                    }
                });
            }
            Thread.sleep(random.nextInt(10));
        }
        ui(() -> window.setMode(ViewPane.Mode.BOTH));
        boolean calm = settled();
        List<String> odd = studio.layers.getLayers().stream().filter(l -> !l.isReady()).map(l -> l + ": " + l.getError()).toList();
        report(done[0] + " zufällige Handgriffe mit Maus und Befehlen, Messungen, Zuschnitte und Gitter durcheinander; danach ist alles gerechnet und gezeichnet", calm && odd.isEmpty() && done[0] > 100, odd + " " + unrest());
        ui(() -> {
            window.frame.setSize(new Dimension(1200, 800));
            window.frame.validate();
            draw(window.frame.getRootPane());
        });
        report("Und das Fenster zeichnet sich", calm, "nicht zur Ruhe gekommen");
    }
}
