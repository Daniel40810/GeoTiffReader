package com.dan.geotiff;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.DoubleBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipFile;

import com.dan.raster.BandStatistics;
import com.dan.raster.FileReport;
import com.dan.raster.RasterDTO;
import com.dan.raster.RasterLoader;

/**
 * Prüflauf der Phase 1 (Lesen), in NetBeans mit Umschalt+F6.
 * <p>
 * Vergleicht jede Datei aus {@code test/daten/lesen} Zelle für Zelle mit den
 * Sollwerten, die GDAL geliefert hat ({@code soll.zip}), dazu Aufbau, Lage und
 * EPSG-Nummer. Danach kommen absichtlich beschädigte Dateien: Jede muss mit
 * einer verständlichen Meldung enden, keine darf hängen oder abstürzen.
 */
public final class Phase1Check {

    private static int ok;
    private static int failed;
    private static int skipped;

    private Phase1Check() { }

    public static void main(String[] args) throws Exception {
        Path dir = Path.of(args.length > 0 ? args[0] : "test/daten/lesen");
        long start = System.nanoTime();
        boolean gdal = !GdalFallback.installations().isEmpty();
        System.out.println("GDAL für seltene Verfahren: " + (gdal ? GdalFallback.installations().get(0) : "nicht gefunden"));
        String group = "";
        try (ZipFile soll = new ZipFile(dir.resolve("soll.zip").toFile())) {
            for (String line : Files.readAllLines(dir.resolve("liste.csv"))) {
                String[] f = line.split(";", -1);
                if (!f[1].equals(group)) {
                    group = f[1];
                    System.out.println("\n" + group);
                }
                variant(dir, soll, f, gdal);
            }
        }
        System.out.println("\nRaster für die Anzeige");
        display(dir);
        System.out.println("\nBeschädigte Dateien");
        damaged(dir);
        System.out.printf("%n%d bestanden, %d fehlgeschlagen, %d übersprungen (%.1f s)%n", ok, failed, skipped,
                (System.nanoTime() - start) / 1e9);
        if (failed > 0) {
            System.exit(1);
        }
    }

    private static void variant(Path dir, ZipFile soll, String[] f, boolean gdal) {
        String name = f[0];
        List<String> problems = new ArrayList<>();
        try (GeoTiffFile t = GeoTiffFile.open(dir.resolve(name + ".tif"))) {
            if (!t.isBuiltIn() && !gdal) {
                try {
                    t.readBand(0);
                    problems.add("hätte ohne GDAL scheitern müssen");
                } catch (GeoTiffException ex) {
                    if (ex.isUnsupported() && ex.getMessage().contains("GDAL")) {
                        skipped++;
                        System.out.println("  --  " + name + ": " + t.getCompression() + ", ohne GDAL klar gemeldet");
                        return;
                    }
                    problems.add("unklare Meldung: " + ex.getMessage());
                }
            }
            int w = Integer.parseInt(f[2]);
            int h = Integer.parseInt(f[3]);
            int bands = Integer.parseInt(f[4]);
            if (t.getWidth() != w || t.getHeight() != h || t.getBandCount() != bands) {
                problems.add("Größe " + t.getWidth() + " × " + t.getHeight() + " × " + t.getBandCount());
            }
            double tolerance = Double.parseDouble(f[8]);
            ByteBuffer data;
            try (InputStream in = soll.getInputStream(soll.getEntry(name + ".f64"))) {
                data = ByteBuffer.wrap(in.readAllBytes());
            }
            DoubleBuffer want = data.asDoubleBuffer();
            for (int b = 0; b < bands && problems.isEmpty(); b++) {
                compare(t.readBand(b), want, b * w * h, tolerance, "Band " + (b + 1), problems);
                window(t, b, w, h, want, tolerance, problems);
            }
            GeoReference geo = t.getGeoReference();
            int epsg = Integer.parseInt(f[6]);
            if (geo.getEpsg() != epsg && !name.equals("hoehensystem")) {
                problems.add("EPSG " + geo.getEpsg() + " statt " + epsg);
            }
            if (name.equals("hoehensystem") && (geo.getEpsg() != 25832 || geo.getVerticalEpsg() != 5783)) {
                problems.add("EPSG " + geo.getEpsg() + " + " + geo.getVerticalEpsg() + " statt 25832 + 5783");
            }
            if (f[7].isEmpty() == geo.hasTransform()) {
                problems.add(geo.hasTransform() ? "Lage erfunden" : "Lage fehlt");
            } else if (geo.hasTransform()) {
                double[] soll6 = Arrays.stream(f[7].split(",")).mapToDouble(Double::parseDouble).toArray();
                double[] ist6 = geo.getTransform();
                for (int i = 0; i < 6; i++) {
                    if (Math.abs(soll6[i] - ist6[i]) > 1e-9 * Math.max(1, Math.abs(soll6[i]))) {
                        problems.add("Lage " + Arrays.toString(ist6));
                        break;
                    }
                }
            }
            if (t.isBuiltIn() && t.getLevelCount() - 1 != Integer.parseInt(f[9])) {
                problems.add("Übersichten " + (t.getLevelCount() - 1) + " statt " + f[9]);
            }
            for (int l = 1; l < t.getLevelCount(); l++) {
                t.read(l, 0, 0, 0, t.getWidth(l), t.getHeight(l), new float[t.getWidth(l) * t.getHeight(l)]);
            }
        } catch (IOException | RuntimeException ex) {
            problems.add(ex.getClass().getSimpleName() + ": " + ex.getMessage());
        }
        report(name, problems);
    }

    /** Ein Ausschnitt mitten im Raster, quer über Streifen- und Kachelgrenzen, einfache Genauigkeit. */
    private static void window(GeoTiffFile t, int band, int w, int h, DoubleBuffer want, double tolerance, List<String> problems)
            throws IOException {
        int x = w / 5;
        int y = h / 5;
        int ww = w / 2;
        int hh = h / 2;
        float[] part = new float[ww * hh];
        t.read(0, band, x, y, ww, hh, part);
        for (int i = 0; i < part.length; i++) {
            double s = want.get(band * w * h + (y + i / ww) * w + x + i % ww);
            boolean same = Double.isNaN(s) ? Float.isNaN(part[i]) : Math.abs(part[i] - (float) s) <= tolerance;
            if (!same) {
                problems.add("Ausschnitt: " + part[i] + " statt " + (float) s);
                return;
            }
        }
    }

    private static void compare(double[] got, DoubleBuffer want, int from, double tolerance, String what, List<String> problems) {
        int bad = 0;
        String first = "";
        for (int i = 0; i < got.length; i++) {
            double s = want.get(from + i);
            boolean same = Double.isNaN(s) ? Double.isNaN(got[i]) : tolerance == 0 ? got[i] == s : Math.abs(got[i] - s) <= tolerance;
            if (!same && bad++ == 0) {
                first = got[i] + " statt " + s + " an Stelle " + i;
            }
        }
        if (bad > 0) {
            problems.add(what + ": " + bad + " von " + got.length + " Zellen falsch, zuerst " + first);
        }
    }

    private static void report(String name, List<String> problems) {
        if (problems.isEmpty()) {
            ok++;
            System.out.println("  ok  " + name);
        } else {
            failed++;
            System.out.println("  FEHLER  " + name + ": " + String.join("; ", problems));
        }
    }

    // ------------------------------------------------------------------ Laden zur Anzeige, Statistik

    private static void display(Path dir) throws IOException {
        RasterDTO north = RasterLoader.load(dir.resolve("float32.tif"), 0);
        RasterDTO flipped = RasterLoader.load(dir.resolve("sued_oben.tif"), 0);
        RasterDTO plain = RasterLoader.load(dir.resolve("nodata_nan.tif"), 0);
        expect("Raster von Süden nach Norden erscheint mit Norden oben", same(flipped, plain, 1, 0));
        expect("Skalierung aus den Metadaten angewandt",
                same(RasterLoader.load(dir.resolve("skaliert.tif"), 0), plain, 0.1, -100));
        expect("Maske ergibt leere Zellen", same(RasterLoader.load(dir.resolve("maske_extern.tif"), 0), plain, 1, 0));
        RasterDTO second = RasterLoader.load(dir.resolve("baender3_getrennt.tif"), 1);
        expect("zweites Band gewählt", same(second, plain, 1, 7) && second.getMetadata().getBandName().equals("Band 2"));
        expect("EPSG-Nummer beim Raster", north.getMetadata().getEpsg() == 26710);

        float[][] v = {{-9999, 12, 13}, {14, -9999, 16}};
        expect("üblicher NoData-Wert ohne Angabe erkannt", Double.valueOf(-9999).equals(RasterLoader.guessNoData(v)));
        v[0][0] = -9998;
        v[1][1] = -9998;
        expect("gewöhnlicher kleinster Wert bleibt erhalten", RasterLoader.guessNoData(v) == null);
        expect("durchgehende Werte bis -9999 bleiben erhalten",
                RasterLoader.guessNoData(new float[][] {{-9999, -9998.5f, -9500, 3}}) == null);

        for (String name : new String[] {"int16", "float64", "maske_intern"}) {
            try (GeoTiffFile f = GeoTiffFile.open(dir.resolve(name + ".tif"))) {
                double[] all = Arrays.stream(f.readBand(0)).filter(x -> !Double.isNaN(x)).toArray();
                double mean = Arrays.stream(all).sum() / all.length;
                double dev = Math.sqrt(Arrays.stream(all).map(x -> (x - mean) * (x - mean)).sum() / all.length);
                BandStatistics s = BandStatistics.compute(f, 0);
                expect("Statistik " + name, s.valid() == all.length && s.empty() == f.getWidth() * f.getHeight() - all.length
                        && s.min() == Arrays.stream(all).min().orElse(0) && s.max() == Arrays.stream(all).max().orElse(0)
                        && Math.abs(s.mean() - mean) < 1e-9 * mean && Math.abs(s.deviation() - dev) < 1e-9 * mean);
                FileReport.structure(f);
            }
        }
    }

    private static boolean same(RasterDTO a, RasterDTO b, double factor, double offset) {
        for (int y = 0; y < b.getHeight(); y++) {
            for (int x = 0; x < b.getWidth(); x++) {
                double s = b.getElevation(x, y);
                double g = a.getElevation(x, y);
                // „skaliert“ speichert zehnfache Werte mit Faktor 0,01 und Versatz -100
                if (Double.isNaN(s) ? !Double.isNaN(g) : Math.abs(g - (s * factor + offset)) > 0.01) {
                    return false;
                }
            }
        }
        return a.getWidth() == b.getWidth() && a.getHeight() == b.getHeight();
    }

    private static void expect(String what, boolean good) {
        report(what, good ? List.of() : List.of("stimmt nicht"));
    }

    // ------------------------------------------------------------------ Beschädigte Dateien

    private static void damaged(Path dir) throws IOException {
        Path tmp = Files.createTempDirectory("Phase1Check_");
        Path f = tmp.resolve("defekt.tif");
        try {
            byte[] plain = Files.readAllBytes(dir.resolve("float32.tif"));
            byte[] tiles = Files.readAllBytes(dir.resolve("kacheln_128x32.tif"));
            mustFail(f, "leer", new byte[0]);
            mustFail(f, "nur Kennung", new byte[] {'I', 'I', 42, 0});
            mustFail(f, "Textdatei", "Dies ist kein Bild, sondern Text.".getBytes());
            mustFail(f, "Verweis hinter das Ende", new byte[] {'I', 'I', 42, 0, -1, -1, -1, 127});
            mustFail(f, "halbe Datei", Arrays.copyOf(plain, plain.length / 2));
            mustFail(f, "nur der Kopf", Arrays.copyOf(plain, 300));
            for (int n = 0; n < 400; n++) {
                // zufällig, aber wiederholbar überschriebene Bytes: nie ein Absturz, höchstens eine Meldung
                java.util.Random rnd = new java.util.Random(n);
                byte[] b = (n % 2 == 0 ? plain : tiles).clone();
                for (int k = 0; k < 6; k++) {
                    b[n % 4 < 2 ? rnd.nextInt(500) : rnd.nextInt(b.length)] = (byte) rnd.nextInt();
                }
                Files.write(f, b);
                try (GeoTiffFile t = GeoTiffFile.open(f)) {
                    if ((long) t.getWidth() * t.getHeight() < 5_000_000 && t.isBuiltIn()) {
                        t.readBand(0);
                    }
                } catch (GeoTiffException ex) {
                    if (ex.getMessage() == null || ex.getMessage().isBlank()) {
                        throw new IllegalStateException("Leere Meldung", ex);
                    }
                }
            }
            report("400 zufällig beschädigte Dateien ohne Absturz", List.of());
            try {
                GeoTiffFile.open(tmp.resolve("gibt-es-nicht.tif")).close();
                report("fehlende Datei", List.of("kein Fehler gemeldet"));
            } catch (GeoTiffException ex) {
                report("fehlende Datei: " + ex.getMessage().replace(tmp.toString(), "…"), List.of());
            }
        } catch (RuntimeException | IOException | Error ex) {
            ex.printStackTrace(System.out);
            report("beschädigte Dateien", List.of(ex.toString()));
        } finally {
            Files.deleteIfExists(f);
            Files.deleteIfExists(tmp);
        }
    }

    private static void mustFail(Path f, String what, byte[] content) throws IOException {
        Files.write(f, content);
        try (GeoTiffFile t = GeoTiffFile.open(f)) {
            t.readBand(0);
            report(what, List.of("kein Fehler gemeldet"));
        } catch (GeoTiffException ex) {
            report(what + ": " + ex.getMessage(), List.of());
        }
    }
}
