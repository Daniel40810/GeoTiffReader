package com.dan.f3dterrain;

import java.awt.image.BufferedImage;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.stream.IntStream;

import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.RasterLoader;
import com.dan.raster.ValueDistribution;

/**
 * Prüflauf der Phase 3 (große Dateien und Tempo), in NetBeans mit
 * Umschalt+F6. Dauert je nach Rechner 15 bis 60 Sekunden und braucht
 * vorübergehend 500 MB Platz im Ordner für Zwischendateien.
 * <p>
 * Die Dateien entstehen aus einer Formel. So ist jede Zelle, jeder Mittelwert
 * und die Verteilung der Werte nachzurechnen. Zum Schluss öffnet ein frisch
 * gestartetes Java mit höchstens 768 MB Arbeitsspeicher Raster aus 10 000 ×
 * 10 000 Zellen und misst die Zeit bis zum ersten Bild.
 */
public final class Phase3Check {

    private static final int BIG = 10_000;
    private static final int HEAP = 768;
    private static int ok;
    private static int failed;

    private Phase3Check() { }

    public static void main(String[] args) throws Exception {
        if (args.length > 0) {
            measure(Path.of(args[0]));
            return;
        }
        long start = System.nanoTime();
        Path dir = Files.createTempDirectory("Phase3Check_");
        try {
            System.out.println("Verteilung der Werte, verglichen mit sortierten Zellen");
            distribution();
            System.out.println("\nRaster über 4 Millionen Zellen: Stichprobe, Übersichten, Ausschnitte");
            rasters(dir);
            System.out.println("\nAbbrechen");
            cancel(dir);
            System.out.println("\nAnsicht und Netz");
            view(dir);
            System.out.println("\n" + group(BIG) + " × " + group(BIG) + " Zellen mit höchstens " + HEAP + " MB Arbeitsspeicher, Java jedes Mal frisch gestartet");
            big(dir);
        } finally {
            try (var files = Files.list(dir)) {
                for (Path p : files.toList()) {
                    Files.deleteIfExists(p);
                }
            }
            Files.deleteIfExists(dir);
        }
        System.out.printf("%n%d bestanden, %d fehlgeschlagen (%.1f s)%n", ok, failed, (System.nanoTime() - start) / 1e9);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void report(String what, String problem) {
        if (problem == null || problem.isEmpty()) {
            ok++;
            System.out.println("  ok      " + what);
        } else {
            failed++;
            System.out.println("  FEHLER  " + what + ": " + problem);
        }
    }

    private static String group(long n) {
        return String.format(Locale.GERMANY, "%,d", n).replace('.', ' ');
    }

    /** Zufallszahl von 0 bis 1, immer dieselbe für dieselbe Zelle. */
    private static double noise(int x, int y) {
        int h = x * 0x9E3779B1 ^ y * 0x85EBCA77;
        h = (h ^ h >>> 15) * 0xC2B2AE3D;
        return ((h ^ h >>> 13) & 0xFFFF) / 65536.0;
    }

    /** Hügel mit feinem Rauschen; die Tabellen machen es schnell genug für hundert Millionen Zellen. */
    private static TestTiff.Cells hills(int w, int h) {
        double[] a = IntStream.range(0, w).mapToDouble(x -> Math.sin(x * 0.0021)).toArray();
        double[] b = IntStream.range(0, h).mapToDouble(y -> Math.cos(y * 0.0017)).toArray();
        double[] c = IntStream.range(0, w + h).mapToDouble(i -> 70 * Math.sin(i * 0.013)).toArray();
        return (x, y) -> Math.round((600 + 320 * a[x] * b[y] + c[x + y] + 3 * noise(x, y)) * 64) / 64.0;
    }

    // ------------------------------------------------------------------ Verteilung

    private static void distribution() {
        int n = 1_000_000;
        float[][] sets = new float[4][n];
        for (int i = 0; i < n; i++) {
            double r = noise(i, 7);
            sets[0][i] = (float) (200 + 900 * r * r);
            sets[1][i] = (float) (-5 + 10 * r);
            sets[2][i] = Math.round(40 * r);
            sets[3][i] = (float) Math.pow(10, 12 * r - 6);
        }
        String[] names = {"Höhen", "Werte um null", "41 Klassen", "zwölf Größenordnungen"};
        for (int s = 0; s < sets.length; s++) {
            ValueDistribution d = ValueDistribution.of(sets[s]);
            float[] sorted = sets[s].clone();
            Arrays.sort(sorted);
            String problem = d.getMin() != sorted[0] || d.getMax() != sorted[n - 1] || d.getCount() != n ? "Grenzen " + d.getMin() + " bis " + d.getMax() : "";
            for (double p : new double[] {0, 1, 2, 25, 50, 75, 98, 99.9, 100}) {
                float want = sorted[(int) (p / 100 * (n - 1))];
                float got = d.percentile(p);
                // 1/1000 des Wertes, oder bei Werten nahe null 1/1000 des Bereichs
                if (Math.abs(got - want) > 1e-3 * Math.max(Math.abs(want), s == 1 ? 10 : 1e-9)) {
                    problem = p + " %: " + got + " statt " + want;
                }
            }
            report(names[s], problem);
        }
    }

    // ------------------------------------------------------------------ Raster

    private static void rasters(Path dir) throws IOException {
        int w = 2437;
        int h = 2011;
        TestTiff.Cells hills = hills(w, h);
        TestTiff.Cells gaps = (x, y) -> (x / 90 + y / 70) % 11 == 0 || noise(x, y) < 0.02 ? -9999 : hills.at(x, y);

        TestTiff t = new TestTiff(w, h, hills);
        raster("Kacheln, Deflate, Kommazahlen", dir, t, hills);
        t = new TestTiff(w, h, hills);
        t.tile = 0;
        t.stripRows = 1;
        t.deflate = false;
        raster("einzelne Zeilen, unkomprimiert", dir, t, hills);
        t = new TestTiff(w, h, hills);
        t.tile = 0;
        t.stripRows = h;
        raster("ein einziger Streifen, Deflate", dir, t, hills);
        t = new TestTiff(w, h, hills);
        t.overviews = true;
        raster("mit Übersichten in der Datei", dir, t, hills);
        t = new TestTiff(w, h, gaps);
        t.noData = -9999.0;
        raster("Lücken mit NoData-Wert", dir, t, gaps);
        t = new TestTiff(w, h, gaps);
        raster("Lücken, deren NoData-Wert die Datei verschweigt", dir, t, gaps);
        TestTiff.Cells rare = (x, y) -> x == 1801 && y == 1203 ? -9999 : hills.at(x, y);
        t = new TestTiff(w, h, rare);
        raster("eine einzige Lücke, die keine Stichprobe trifft", dir, t, rare);
        t = new TestTiff(w, h, gaps);
        t.noData = -9999.0;
        t.southUp = true;
        raster("Zeilen von Süden nach Norden", dir, t, gaps);
        TestTiff.Cells whole = (x, y) -> Math.round(hills.at(x, y) * 10);
        t = new TestTiff(w, h, whole);
        t.floats = false;
        t.scale = 0.1;
        t.offset = -50;
        raster("ganze Zahlen mit Faktor 0,1 und Versatz −50", dir, t, whole);
        t = new TestTiff(w, h, hills);
        t.cellX = 1;
        t.cellY = 2.5;
        raster("Zellen von 1 × 2,5 Metern", dir, t, hills);
    }

    private static void raster(String what, Path dir, TestTiff t, TestTiff.Cells cells) throws IOException {
        Path f = dir.resolve("raster.tif");
        t.write(f);
        String problem;
        try (Raster r = RasterLoader.load(f, 0)) {
            problem = compare(r, t, cells);
        } catch (IOException | RuntimeException ex) {
            problem = ex.toString();
        }
        report(what, problem);
    }

    private static String compare(Raster r, TestTiff t, TestTiff.Cells cells) throws IOException {
        int w = r.getWidth();
        int h = r.getHeight();
        // So müssen die Zellen nach dem Laden aussehen: Norden oben, skaliert, Lücken leer
        float[] want = new float[w * h];
        IntStream.range(0, h).parallel().forEach(y -> {
            for (int x = 0; x < w; x++) {
                double v = cells.at(x, t.southUp ? h - 1 - y : y);
                want[y * w + x] = v == -9999 ? Float.NaN : (float) ((float) v * t.scale + t.offset);
            }
        });
        if (r.isComplete()) {
            return "gilt schon als vollständig, der Weg für große Raster wurde nicht benutzt";
        }
        String p = grid("Vorschau", r.overview(160_000), want, w, h, t.overviews ? Mode.MEANS : Mode.SAMPLES, t.overviews ? 2 : 0);
        if (p.isEmpty()) {
            p = grid("Ausschnitt vor dem Durchlesen", r.window(700, 300, 1000, 650, 200_000), want, w, h, Mode.CELLS, 0);
        }
        double[] seen = {0};
        if (!r.complete(x -> seen[0] = x) || seen[0] != 1) {
            return "Durchlesen endete bei " + seen[0];
        }
        if (p.isEmpty()) {
            p = grid("Übersicht", r.overview(160_000), want, w, h, Mode.MEANS, 0.01);
        }
        for (int[] c : new int[][] {{0, 0, 350, 300}, {w - 300, h - 310, w + 50, h + 50}, {1200, 900, 1500, 1300}}) {
            p = p.isEmpty() ? grid("Ausschnitt " + Arrays.toString(c), r.window(c[0], c[1], c[2], c[3], 200_000), want, w, h, Mode.CELLS, 0) : p;
        }
        for (int[] c : new int[][] {{301, 203, 1640, 1502}, {0, 0, w, h / 2}}) {
            p = p.isEmpty() ? grid("gröberer Ausschnitt " + Arrays.toString(c), r.window(c[0], c[1], c[2], c[3], 100_000), want, w, h, Mode.MEANS, 0.01) : p;
        }
        for (int i = 0; p.isEmpty() && i < 2000; i++) {
            int x = (int) (noise(i, 1) * w);
            int y = (int) (noise(i, 2) * h);
            if (Float.compare(r.getElevation(x, y), want[y * w + x]) != 0) {
                p = "Zelle " + x + ", " + y + ": " + r.getElevation(x, y) + " statt " + want[y * w + x];
            }
        }
        if (p.isEmpty()) {
            float[] sorted = want.clone();
            Arrays.sort(sorted);
            int n = sorted.length;
            while (Float.isNaN(sorted[n - 1])) {
                n--;
            }
            ValueDistribution d = r.getDistribution();
            if (d.getCount() != n || d.getMin() != sorted[0] || d.getMax() != sorted[n - 1]) {
                p = d.getCount() + " Werte von " + d.getMin() + " bis " + d.getMax() + " statt " + n + " von " + sorted[0] + " bis " + sorted[n - 1];
            } else if (Math.abs(d.percentile(50) / sorted[n / 2] - 1) > 1e-3) {
                p = "Median " + d.percentile(50) + " statt " + sorted[n / 2];
            }
        }
        return p;
    }

    /** Wofür ein Gitterpunkt steht: jede Zelle, einzelne Zellen mit Abstand, Mittelwerte. */
    private enum Mode { CELLS, SAMPLES, MEANS }

    /** Vergleicht jeden Gitterpunkt mit der Zelle oder dem Mittel der Zellen, für die er steht. */
    private static String grid(String what, RasterGrid g, float[] want, int w, int h, Mode mode, double tolerance) {
        if (g == null) {
            return what + " fehlt";
        }
        if (g.isFullResolution() != (mode == Mode.CELLS)) {
            return what + " mit Schritt " + g.stepX() + " × " + g.stepY();
        }
        for (int j = 0; j < g.height(); j++) {
            for (int i = 0; i < g.width(); i++) {
                double col = g.cols()[i];
                double row = g.rows()[j];
                float got = g.values()[j * g.width() + i];
                double[] soll;
                if (mode == Mode.MEANS) {
                    // Randfelder sind schmaler; ihre Mitte verrät die Breite
                    double rx = Math.min(g.stepX() / 2, Math.min(col, w - col));
                    double ry = Math.min(g.stepY() / 2, Math.min(row, h - row));
                    soll = field(want, w, (int) Math.round(col - rx), (int) Math.round(row - ry), (int) Math.round(col + rx), (int) Math.round(row + ry));
                    if (soll[3] == Math.round(g.stepX() * g.stepY())) {
                        soll[0] = soll[2] - tolerance;
                        soll[1] = soll[2] + tolerance;
                    }
                } else {
                    float cell = want[(int) row * w + (int) col];
                    soll = new double[] {cell, cell, cell};
                }
                if (Double.isNaN(soll[2]) ? !Float.isNaN(got) : !(got >= soll[0] - 1e-3 && got <= soll[1] + 1e-3)) {
                    return what + ": " + got + " statt " + soll[2] + " bei Spalte " + col + ", Zeile " + row;
                }
            }
        }
        return "";
    }

    /**
     * Kleinster und größter Wert, Mittel und Anzahl der Zellen eines Feldes. Am Rand und an Lücken zählen in den
     * Übersichten alle Teilfelder gleich viel; dort muss der Gitterpunkt nur zwischen den Grenzen liegen.
     */
    private static double[] field(float[] v, int w, int x0, int y0, int x1, int y1) {
        double lo = Double.MAX_VALUE;
        double hi = -Double.MAX_VALUE;
        double s = 0;
        int n = 0;
        for (int y = y0; y < y1; y++) {
            for (int x = x0; x < x1; x++) {
                double d = v[y * w + x];
                if (d == d) {
                    s += d;
                    n++;
                    lo = Math.min(lo, d);
                    hi = Math.max(hi, d);
                }
            }
        }
        return new double[] {lo, hi, n == 0 ? Double.NaN : s / n, n};
    }

    // ------------------------------------------------------------------ Abbrechen

    private static void cancel(Path dir) throws Exception {
        int n = 7000;
        Path f = dir.resolve("abbruch.tif");
        new TestTiff(n, n, hills(n, n)).write(f);
        Raster r = RasterLoader.load(f, 0);
        CompletableFuture<Boolean> started = new CompletableFuture<>();
        CompletableFuture<Boolean> done = CompletableFuture.supplyAsync(() -> {
            try {
                return r.complete(p -> started.complete(true));
            } catch (IOException ex) {
                throw new IllegalStateException(ex);
            }
        });
        started.get();
        long t = System.nanoTime();
        r.close();
        boolean finished = done.get();
        long ms = (System.nanoTime() - t) / 1_000_000;
        report("Schließen beendet das Durchlesen, nach " + ms + " ms", finished || r.isComplete() ? "lief bis zum Ende" : ms > 1000 ? "zu langsam" : "");
        report("Danach ist die Datei frei und lässt sich löschen", Files.deleteIfExists(f) ? "" : "nicht gelöscht");
    }

    // ------------------------------------------------------------------ Ansicht

    private static void view(Path dir) throws IOException {
        int w = 3000;
        int h = 2400;
        TestTiff t = new TestTiff(w, h, hills(w, h));
        Path f = dir.resolve("ansicht.tif");
        t.write(f);
        try (Raster r = RasterLoader.load(f, 0)) {
            r.complete(null);
            ElevationClipRange clip = ElevationClipRange.forDisplay(r);
            RasterGrid base = r.overview(TerrainMeshBuilder.DEFAULT_VERTEX_BUDGET);
            F3DMeshNode mesh = TerrainMeshBuilder.build(r, clip, 1, base, null);
            F3DColorizer colours = new F3DColorizer(TerrainPalettes.builtIn(), clip);
            F3DRenderer renderer = new F3DRenderer();
            BufferedImage image = new BufferedImage(1200, 800, BufferedImage.TYPE_INT_ARGB);
            F3DViewMatrix v = new F3DViewMatrix();
            v.setYawDegrees(30);
            v.setPitchDegrees(50);
            v.fitTo(mesh, 1200, 800);
            v.setScreenCenter(600, 400);
            v.setMaxZoom(1000);
            renderer.render(image, mesh, v, colours);
            v.setZoom(12);

            int vertex = base.width() * (base.height() / 3) + base.width() / 4;
            float[] before = project(v, mesh, vertex);
            v.pan(137, -61, mesh);
            float[] after = project(v, mesh, vertex);
            report("Verschieben bewegt das Gelände mit der Maus", Math.hypot(after[0] - before[0] - 137, after[1] - before[1] + 61) < 0.05 ? "" : "daneben");
            v.zoomAt(1.5f, after[0] - 600, after[1] - 400, mesh);
            float[] zoomed = project(v, mesh, vertex);
            report("Beim Zoomen bleibt die Stelle unter dem Mauszeiger stehen", Math.hypot(zoomed[0] - after[0], zoomed[1] - after[1]) < 0.05 ? "" : "wandert");

            v.fitTo(mesh, 1200, 800);
            v.setZoom(9);
            int[] one = picture(renderer, image, mesh, v, colours);
            v.anchor(renderer.render(image, mesh, v, colours).middle(), mesh);
            F3DRenderer.Surface seen = renderer.render(image, mesh, v, colours);
            int[] two = picture(renderer, image, mesh, v, colours);
            long changed = IntStream.range(0, one.length).filter(i -> far(one[i], two[i])).count();
            report("Der Drehpunkt springt auf das Gelände, ohne dass sich das Bild ändert",
                    Math.abs(seen.middle()) < 1e-3 && changed < one.length / 500 ? "" : changed + " Bildpunkte, Tiefe " + seen.middle());

            TerrainDetail.Window window = TerrainDetail.withMargin(TerrainDetail.visible(seen.points(), mesh, r), r, 200_000);
            RasterGrid detail = TerrainDetail.load(r, base, window, 200_000);
            report("Beim Heranzoomen wird das Netz feiner: Maschen von " + step(base) + " statt " + step(detail),
                    detail != null && detail.stepX() < base.stepX() ? "" : "nicht feiner");
            F3DMeshNode fine = TerrainMeshBuilder.build(r, clip, 1, base, detail);
            report("Grobes und feines Netz schließen aneinander an, ohne sich zu überdecken", seam(fine, mesh, base, detail));
            report("Das feine Netz deckt das ganze Bild", TerrainDetail.suffices(detail, window,
                    TerrainDetail.visible(renderer.render(image, fine, v, colours).points(), fine, r), r, 200_000) ? "" : "Ausschnitt zu klein");
            v.setZoom(1000);
            seen = renderer.render(image, mesh, v, colours);
            window = TerrainDetail.withMargin(TerrainDetail.visible(seen.points(), mesh, r), r, 200_000);
            detail = TerrainDetail.load(r, base, window, 200_000);
            report("Ganz nah ist jede Zelle eine Ecke", detail != null && detail.isFullResolution() ? "" : "Schritt " + step(detail));
        }
    }

    private static String step(RasterGrid g) {
        return g == null ? "–" : Math.round(g.stepX()) + " × " + Math.round(g.stepY()) + " Zellen";
    }

    private static float[] project(F3DViewMatrix v, F3DMeshNode mesh, int vertex) {
        int n = mesh.getVertexCount();
        float[][] s = new float[3][n];
        v.projectAll(mesh, s[0], s[1], s[2]);
        return new float[] {s[0][vertex], s[1][vertex]};
    }

    private static int[] picture(F3DRenderer renderer, BufferedImage image, F3DMeshNode mesh, F3DViewMatrix v, F3DColorizer colours) {
        renderer.render(image, mesh, v, colours);
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static boolean far(int a, int b) {
        return Math.abs((a >> 16 & 255) - (b >> 16 & 255)) + Math.abs((a >> 8 & 255) - (b >> 8 & 255)) + Math.abs((a & 255) - (b & 255)) > 12;
    }

    /** Von oben gesehen müssen die Dreiecke zusammen genau die Fläche des Rasters haben, keines darf verkehrt herum liegen. */
    private static String seam(F3DMeshNode fine, F3DMeshNode coarse, RasterGrid base, RasterGrid detail) {
        double area = 0;
        int[] t = new int[3];
        for (int i = 0; i < fine.getTriangleCount(); i++) {
            fine.getTriangleVertices(i, t);
            double a = cross(fine, t);
            if (a < 0) {
                return "Dreieck " + i + " zeigt nach unten";
            }
            area += a;
        }
        double whole = 0;
        for (int i = 0; i < coarse.getTriangleCount(); i++) {
            coarse.getTriangleVertices(i, t);
            whole += cross(coarse, t);
        }
        return Math.abs(area / whole - 1) < 1e-4 ? "" : "Fläche " + area / whole + "-fach, Ausschnitt " + detail.width() + " × " + detail.height();
    }

    private static double cross(F3DMeshNode m, int[] t) {
        return (double) (m.getX(t[1]) - m.getX(t[0])) * (m.getY(t[2]) - m.getY(t[0]))
                - (double) (m.getY(t[1]) - m.getY(t[0])) * (m.getX(t[2]) - m.getX(t[0]));
    }

    // ------------------------------------------------------------------ 10 000 × 10 000 Zellen

    private static void big(Path dir) throws Exception {
        TestTiff.Cells hills = hills(BIG, BIG);
        TestTiff t = new TestTiff(BIG, BIG, hills);
        t.tile = 0;
        t.deflate = false;
        big("unkomprimiert, Streifen", dir, t);
        t = new TestTiff(BIG, BIG, hills);
        big("Deflate, Kacheln zu 256", dir, t);
        t = new TestTiff(BIG, BIG, hills);
        t.tile = 512;
        t.floats = false;
        t.overviews = true;
        big("Deflate, Kacheln zu 512, mit Übersichten", dir, t);
    }

    private static void big(String what, Path dir, TestTiff t) throws Exception {
        Path f = dir.resolve("gross.tif");
        t.write(f);
        Process p = new ProcessBuilder(ProcessHandle.current().info().command().orElse("java"), "-Xmx" + HEAP + "m", "-Xms128m", "-XX:+UseSerialGC",
                "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "-cp", System.getProperty("java.class.path"), Phase3Check.class.getName(), f.toString())
                .redirectErrorStream(true).start();
        List<String> lines = new ArrayList<>();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String l = in.readLine(); l != null; l = in.readLine()) {
                if (!l.startsWith("Picked up")) {
                    lines.add(l);
                }
            }
        }
        boolean good = p.waitFor() == 0 && lines.size() == 1;
        double first = good ? Double.parseDouble(lines.get(0).split(";")[0]) : 0;
        report(what + (good ? ": " + lines.get(0).split(";")[1] : ""), !good ? String.join(" | ", lines) : first >= 1 ? "das erste Bild kam nicht in einer Sekunde" : "");
        Files.delete(f);
    }

    /** Läuft im eigenen Java: öffnen wie das Programm, zeichnen, durchlesen, an einer Stelle ganz nah herangehen. */
    private static void measure(Path file) throws IOException {
        long t = System.nanoTime();
        Raster raster = RasterLoader.load(file, 0);
        RasterLoaderWorker.Result r = RasterLoaderWorker.Result.of(raster, CompletableFuture.completedFuture(TerrainPalettes.builtIn()), "", null);
        F3DViewMatrix v = new F3DViewMatrix();
        v.fitTo(r.mesh(), 1600, 900);
        v.setScreenCenter(800, 450);
        BufferedImage image = new BufferedImage(1600, 900, BufferedImage.TYPE_INT_ARGB);
        new F3DRenderer().render(image, r.mesh(), v, r.colorizer());
        double first = (System.nanoTime() - t) / 1e9;
        raster.complete(null);
        double all = (System.nanoTime() - t) / 1e9;
        t = System.nanoTime();
        RasterGrid g = raster.window(5000, 5000, 5400, 5400, 200_000);
        double near = (System.nanoTime() - t) / 1e9;
        System.gc();
        long used = Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory() >> 20;
        TestTiff.Cells hills = hills(BIG, BIG);
        for (int i = 0; i < g.values().length; i++) {
            if (Math.abs(g.values()[i] - hills.at((int) g.cols()[i % g.width()], (int) g.rows()[i / g.width()])) > 0.51) {
                System.out.println("falscher Wert im Ausschnitt");
                System.exit(1);
            }
        }
        System.out.println(first + ";" + String.format(Locale.GERMANY, "erstes Bild nach %.2f s, alles gelesen nach %.1f s, naher Ausschnitt in %.0f ms, %d MB belegt",
                first, all, near * 1000, used));
        raster.close();
    }
}
