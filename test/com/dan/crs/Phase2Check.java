package com.dan.crs;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.GZIPInputStream;

import com.dan.f3dterrain.Exaggeration;
import com.dan.f3dterrain.F3DMeshNode;
import com.dan.f3dterrain.F3DScene;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Palettes;
import com.dan.geotiff.GeoTiffFile;
import com.dan.raster.CoordinateText;
import com.dan.raster.Raster;
import com.dan.raster.RasterLoader;
import com.dan.raster.RasterLocation;

/**
 * Prüflauf der Phase 2 (Lage), in NetBeans mit Umschalt+F6.
 * <p>
 * Die Sollwerte in {@code test/daten/lage} stammen von PROJ und GDAL: Punkte
 * in jedem umrechenbaren Koordinatensystem des Registers, Systeme als Text,
 * Dateien mit den verschiedenen Arten, eine Lage anzugeben, und gemessene
 * Entfernungen auf dem Ellipsoid.
 */
public final class Phase2Check {

    private static int ok;
    private static int failed;

    private Phase2Check() { }

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args.length > 0 ? args[0] : "test/daten/lage");
        long start = System.nanoTime();
        System.out.println("Umrechnung gegen PROJ, größte Abweichung (Soll auf 0,01 mm gerundet)");
        points(dir);
        System.out.println("\nKoordinatensysteme als Text, ohne EPSG-Nummer");
        texts(dir);
        broken(dir);
        System.out.println("\nDateien: Abbildung wie GDAL, Ecken in WGS 84 wie PROJ, Maße am Boden, 3D-Netz");
        for (String line : Files.readAllLines(dir.resolve("liste.csv"))) {
            if (!line.startsWith("#")) {
                file(dir, line.split(";"));
            }
        }
        System.out.println("\nÜberhöhung und Schreibweise");
        exaggeration(dir);
        writing();
        System.out.printf(Locale.GERMANY, "%n%d bestanden, %d fehlgeschlagen (%.1f s)%n", ok, failed, (System.nanoTime() - start) / 1e9);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static List<String> lines(Path gz) throws IOException {
        try (InputStream in = new GZIPInputStream(Files.newInputStream(gz));
             BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            return r.lines().filter(l -> !l.startsWith("#")).toList();
        }
    }

    /** Meter zwischen zwei Punkten in Grad, für kleine Abstände. */
    private static double metres(double[] p, double lon, double lat) {
        double dLon = Math.abs(p[0] - lon) % 360;
        return Math.hypot(Math.min(dLon, 360 - dLon) * Math.cos(Math.toRadians(lat)), p[1] - lat) * 111320;
    }

    private static final class Worst {
        int systems;
        int points;
        int last;
        double forward;
        double inverse;
        double wgs84;
        String where = "";
    }

    private static void points(Path dir) throws IOException {
        Map<String, Worst> kinds = new TreeMap<>();
        for (String line : lines(dir.resolve("punkte.csv.gz"))) {
            String[] f = line.split(";");
            int code = Integer.parseInt(f[0]);
            double[] v = Arrays.stream(f).mapToDouble(Double::parseDouble).toArray();
            Crs crs = CrsRegistry.find(code);
            String name = crs.isGeographic() ? "Länge und Breite" : crs.getProjectionName().replaceFirst(", Zone.*", "");
            Worst w = kinds.computeIfAbsent(name, k -> new Worst());
            w.points++;
            w.systems += w.last == code ? 0 : 1;
            w.last = code;
            double[] p = crs.fromLonLat(v[1], v[2]);
            double unit = crs.isGeographic() ? 111320 : crs.getMetresPerUnit();
            double forward = Math.hypot(p[0] - v[3], p[1] - v[4]) * unit;
            double inverse = metres(crs.toLonLat(v[3], v[4]), v[1], v[2]);
            double wgs84 = metres(CrsTransform.between(crs, CrsRegistry.wgs84(), v[3], v[4]).apply(v[3], v[4]), v[5], v[6]);
            if (!(Math.max(forward, Math.max(inverse, wgs84)) <= Math.max(w.forward, Math.max(w.inverse, w.wgs84)))) {
                w.where = crs.toString();
            }
            w.forward = worse(w.forward, forward);
            w.inverse = worse(w.inverse, inverse);
            w.wgs84 = worse(w.wgs84, wgs84);
        }
        kinds.forEach((name, w) -> report(String.format(Locale.GERMANY, "%-46s %4d Systeme, %5d Punkte: hin %.2f mm, zurück %.2f mm, nach WGS 84 %.2f mm",
                name, w.systems, w.points, w.forward * 1000, w.inverse * 1000, w.wgs84 * 1000),
                w.forward < 0.001 && w.inverse < 0.001 && w.wgs84 < 0.001 ? "" : w.where));
    }

    private static double worse(double a, double b) {
        return Double.isNaN(b) ? Double.POSITIVE_INFINITY : Math.max(a, b);
    }

    private static void texts(Path dir) throws IOException {
        Map<String, int[]> count = new TreeMap<>();
        Map<String, String> bad = new TreeMap<>();
        for (String line : lines(dir.resolve("texte.tsv.gz"))) {
            String[] f = line.split("\t");
            double[] v = Arrays.stream(f[2].split(";")).mapToDouble(Double::parseDouble).toArray();
            int[] n = count.computeIfAbsent(f[1], k -> new int[2]);
            n[0]++;
            Crs crs = WktReader.read(f[3]);
            if (crs == null || !crs.isComputable()) {
                bad.putIfAbsent(f[1], f[0] + " nicht gelesen");
                continue;
            }
            n[1] += crs.getCode() > 0 ? 1 : 0;
            double[] p = crs.fromLonLat(v[0], v[1]);
            double d = Math.hypot(p[0] - v[2], p[1] - v[3]) * (crs.isGeographic() ? 111320 : crs.getMetresPerUnit());
            if (!(d < 0.001)) {
                bad.putIfAbsent(f[1], f[0] + " um " + d + " m daneben");
            }
        }
        count.forEach((k, n) -> report(k + ": " + n[0] + " Texte richtig gerechnet, " + n[1] + " davon im Register wiedergefunden", bad.getOrDefault(k, "")));
    }

    /** Texte, die mitten im Wort enden, und Unsinn: Es muss „nicht zu deuten“ herauskommen, nie ein Absturz. */
    private static void broken(Path dir) throws IOException {
        int n = 0;
        String problem = "";
        List<String> texts = new ArrayList<>(List.of("", "EPSG:", "EPSG:abc", "EPSG:999999", "PROJCS[", "\"", "[]", "A[A", "A[".repeat(100000),
                "PROJCS[\"x\",GEOGCS[\"y\",DATUM[\"z\",SPHEROID[\"s\",0,0]]],PROJECTION[\"Transverse_Mercator\"]]"));
        List<String> whole = lines(dir.resolve("texte.tsv.gz"));
        for (int i = 0; i < 3; i++) {
            String t = whole.get(i).split("\t")[3];
            for (int end = 1; end < t.length(); end++) {
                texts.add(t.substring(0, end));
            }
        }
        for (String t : texts) {
            n++;
            try {
                WktReader.read(t);
            } catch (RuntimeException | StackOverflowError ex) {
                problem = ex + " bei " + t.substring(0, Math.min(80, t.length()));
            }
        }
        report(n + " unvollständige Texte ohne Absturz", problem);
    }

    private static void file(Path dir, String[] f) {
        String problem = "";
        try (GeoTiffFile t = GeoTiffFile.open(dir.resolve(f[0] + ".tif"))) {
            double[] soll = Arrays.stream(f[2].split(",")).mapToDouble(Double::parseDouble).toArray();
            double[] ist = t.getGeoReference().getTransform();
            for (int i = 0; i < 6; i++) {
                if (ist == null || Math.abs(ist[i] - soll[i]) > 1e-9 * Math.max(1, Math.abs(soll[i]))) {
                    problem = "Abbildung " + Arrays.toString(ist);
                }
            }
            Raster raster = RasterLoader.load(t, 0);
            RasterLocation place = raster.getMetadata().getLocation();
            if (problem.isEmpty() && !place.isConvertible()) {
                problem = "kein Koordinatensystem";
            }
            if (problem.isEmpty()) {
                problem = corners(place, t.getGeoReference().getTransform(), t.getWidth(), t.getHeight(), f[3].split(","));
            }
            if (problem.isEmpty()) {
                problem = ground(place, f[4].split(" "));
            }
            if (problem.isEmpty()) {
                problem = mesh(raster, f[0]);
            }
        } catch (IOException | RuntimeException ex) {
            problem = ex.getClass().getSimpleName() + ": " + ex.getMessage();
        }
        report(f[0] + ": " + f[1], problem);
    }

    /** Ecken der Datei in ihrer eigenen Zählung; die Lage des geladenen Rasters muss dieselben Orte nennen. */
    private static String corners(RasterLocation place, double[] t, int w, int h, String[] soll) {
        CrsTransform toWgs84 = place.to(CrsRegistry.wgs84());
        double[][] at = {{0, 0}, {w, 0}, {w, h}, {0, h}, {w / 2.0, h / 2.0}};
        for (int i = 0; i < 5; i++) {
            double x = t[0] + at[i][0] * t[1] + at[i][1] * t[2];
            double y = t[3] + at[i][0] * t[4] + at[i][1] * t[5];
            double[] p = toWgs84.apply(x, y);
            String[] s = soll[i].split(" ");
            double d = metres(p, Double.parseDouble(s[0]), Double.parseDouble(s[1]));
            if (!(d < 0.002)) {
                return "Ecke " + (i + 1) + " um " + d + " m daneben: " + place.getCrs();
            }
            double[] cell = place.toCell(x, y);
            double[] back = place.toMap(cell[0], cell[1]);
            boolean corner = i == 4 ? Math.abs(cell[0] - w / 2.0) + Math.abs(cell[1] - h / 2.0) < 1e-6
                    : Math.abs(cell[0] - Math.round(cell[0] / w) * w) + Math.abs(cell[1] - Math.round(cell[1] / h) * h) < 1e-6;
            if (!corner || Math.hypot(back[0] - x, back[1] - y) > 1e-6) {
                return "Ecke " + (i + 1) + " liegt im geladenen Raster bei " + Arrays.toString(cell);
            }
        }
        return "";
    }

    private static String ground(RasterLocation place, String[] soll) {
        double w = Double.parseDouble(soll[0]);
        double h = Double.parseDouble(soll[1]);
        double dw = Math.abs(place.getGroundWidth() / w - 1);
        double dh = Math.abs(place.getGroundHeight() / h - 1);
        return dw < 1e-4 && dh < 1e-4 ? "" : "am Boden " + place.getGroundWidth() + " × " + place.getGroundHeight() + " statt " + w + " × " + h;
    }

    /** Das Netz ohne Überhöhung: Längen und Höhen im selben Maßstab, richtig herum, alle Flächen nach oben. */
    private static String mesh(Raster raster, String name) throws IOException {
        RasterLocation place = raster.getMetadata().getLocation();
        ElevationClipRange clip = ElevationClipRange.exact(raster);
        F3DScene scene = F3DScene.of(raster, clip, Palettes.builtIn(), 1f);
        F3DMeshNode m = scene.getParts().get(0).mesh();
        double s = scene.getFrame().getUnitsPerMetre();
        int w = m.getGridWidth();
        int h = m.getGridHeight();
        int a = m.gridIndex(0, 0);
        int b = m.gridIndex(w - 1, 0);
        int c = m.gridIndex(0, h - 1);
        double width = Math.hypot(m.getX(b) - m.getX(a), m.getY(b) - m.getY(a)) / s;
        double height = Math.hypot(m.getX(c) - m.getX(a), m.getY(c) - m.getY(a)) / s;
        double relief = (m.getMaxZ() - m.getMinZ()) / s;
        double wantWidth = place.getGroundWidth();
        double wantHeight = place.getGroundHeight();
        double wantRelief = clip.getClipMax() - clip.getClipMin();
        if (Math.abs(width / wantWidth - 1) > 1e-4 || Math.abs(height / wantHeight - 1) > 1e-4 || Math.abs(relief / wantRelief - 1) > 1e-3) {
            return "Netz " + width + " × " + height + " × " + relief + " statt " + wantWidth + " × " + wantHeight + " × " + wantRelief;
        }
        int[] v = new int[3];
        int top = a;
        for (int t = 0; t < m.getTriangleCount(); t++) {
            m.getTriangleVertices(t, v);
            double up = (double) (m.getX(v[1]) - m.getX(v[0])) * (m.getY(v[2]) - m.getY(v[0]))
                    - (double) (m.getY(v[1]) - m.getY(v[0])) * (m.getX(v[2]) - m.getX(v[0]));
            if (!(up > 0)) {
                return "Dreieck " + t + " zeigt nach unten, das Gelände ist gespiegelt";
            }
            for (int i : v) {
                top = m.getZ(i) > m.getZ(top) ? i : top;
            }
        }
        // Der Gipfel steht in Spalte 17, Zeile 4 der nicht gespiegelten Fassung
        double[] g = place.toMap(17.5, 4.5);
        double[] middle = place.toMap(w / 2.0, h / 2.0);
        if (Math.signum(m.getX(top)) != Math.signum(g[0] - middle[0]) || Math.signum(m.getY(top)) != Math.signum(g[1] - middle[1])) {
            return "Gipfel am falschen Ort: " + m.getX(top) + ", " + m.getY(top);
        }
        return "";
    }

    private static void exaggeration(Path dir) throws IOException {
        Raster r = RasterLoader.load(dir.resolve("utm32.tif"), 0);
        ElevationClipRange clip = ElevationClipRange.forDisplay(r);
        F3DMeshNode one = F3DScene.of(r, clip, Palettes.builtIn(), 1f).getParts().get(0).mesh();
        F3DMeshNode five = F3DScene.of(r, clip, Palettes.builtIn(), 5f).getParts().get(0).mesh();
        float ratio = (five.getMaxZ() - five.getMinZ()) / (one.getMaxZ() - one.getMinZ());
        report("Überhöhung 5 macht die Höhen fünfmal so hoch", Math.abs(ratio - 5) < 1e-4 ? "" : "Faktor " + ratio);
        report("Der höchste Punkt wird nicht abgeschnitten", clip.getClipMax() == clip.getRawMax() ? "" : clip.toString());
        Raster wide = RasterLoader.load(dir.resolve("laea.tif"), 0);
        float f = Exaggeration.suggest(wide, ElevationClipRange.forDisplay(wide));
        report("Flaches Gelände wird von allein überhöht: " + Exaggeration.format(f), f > 1 && f < 10 ? "" : "Faktor " + f);
        float steep = Exaggeration.suggest(r, clip);
        report("Steiles Gelände bleibt " + Exaggeration.format(steep), steep >= 1 && steep <= 1.5 ? "" : "Faktor " + steep);
    }

    private static void writing() {
        Object[][] in = {{"54,3233", 54.3233}, {"54.3233", 54.3233}, {"-10,5", -10.5}, {"−10.5", -10.5}, {"574.123,45", 574123.45}, {"574,123.45", 574123.45},
            {"6.020.000", 6020000.0}, {"54°19'24\"N", 54 + 19 / 60.0 + 24 / 3600.0}, {"122° 11′ 40″ W", -(122 + 11 / 60.0 + 40 / 3600.0)},
            {"10 O", 10.0}, {"S 33,9", -33.9}, {"abc", Double.NaN}, {"", Double.NaN}};
        List<String> wrong = new ArrayList<>();
        for (Object[] i : in) {
            double v = CoordinateText.parse((String) i[0]);
            if (Math.abs(v - (Double) i[1]) > 1e-9 || Double.isNaN(v) != Double.isNaN((Double) i[1])) {
                wrong.add(i[0] + " als " + v);
            }
        }
        report(in.length + " Schreibweisen von Koordinaten gelesen", String.join("; ", wrong));
        List<Crs> found = CrsRegistry.search("Gauß Krüger zone 3", 10, 54, 20);
        report("Suche nach „Gauß Krüger zone 3“", found.stream().anyMatch(c -> c.getCode() == 31467) ? "" : found.toString());
        List<Crs> local = CrsRegistry.suitable(10.1, 54.3);
        report("Vorschläge für Kiel: " + local.size() + " Systeme", local.stream().map(Crs::getCode).toList().containsAll(
                List.of(4326, 32632, 25832, 3035, 3857, 31467)) ? "" : local.toString());
    }

    private static void report(String what, String problem) {
        if (problem.isEmpty()) {
            ok++;
            System.out.println("  ok  " + what);
        } else {
            failed++;
            System.out.println("  FEHLER  " + what + ": " + problem);
        }
    }
}
