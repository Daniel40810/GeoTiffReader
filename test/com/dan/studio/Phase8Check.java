package com.dan.studio;

import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Inflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.imageio.ImageIO;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.crs.WktReader;
import com.dan.f3dterrain.TestTiff;
import com.dan.fDialog.FDialog;
import com.dan.geotiff.CellType;
import com.dan.geotiff.GeoTiffFile;
import com.dan.geotiff.GeoTiffWriter;
import com.dan.geotiff.GeoTiffWriter.Compression;
import com.dan.geotiff.GeoTiffWriter.Settings;
import com.dan.layer.Layer;
import com.dan.layer.Sketch;
import com.dan.map.MapImage;
import com.dan.map.MapSheet;
import com.dan.raster.Analysis;
import com.dan.raster.ContourExport;
import com.dan.raster.Crop;
import com.dan.raster.Raster;
import com.dan.raster.RasterExport;
import com.dan.raster.RasterLoader;
import com.dan.raster.RasterLocation;
import com.dan.raster.Resampling;
import com.dan.raster.Step;

/**
 * Prüflauf der Phase 8 (Export), in NetBeans mit Umschalt+F6. Dauert je nach
 * Rechner 30 bis 90 Sekunden und braucht vorübergehend rund 600 MB im Ordner
 * für Zwischendateien.
 * <p>
 * Drei Säulen: Was geschrieben wird, liest der eigene Leser Bit für Bit
 * zurück. Ein fester Satz von Dateien (die „Rezepte“) wurde mit GDAL 3.12
 * geprüft; der Prüflauf schreibt ihn neu und vergleicht mit den geprüften
 * Dateien in {@code test/daten/export}, erzeugt mit
 * {@code tools/pruefdaten_export.py}. Und im Programm laufen alle Fenster
 * einmal durch.
 * <p>
 * Neue Sollwerte: {@code Phase8Check --schreiben <Ordner>}, dann das Skript.
 */
public final class Phase8Check extends Bench {

    private static final Path DATA = Path.of("test/daten/export");
    private static final Path READ = Path.of("test/daten/lesen");
    private static final int HEAP = 768;
    /** Das Datum, das in den Rezepten steht, damit sie Byte für Byte gleich herauskommen. */
    static final ZonedDateTime DATE = ZonedDateTime.of(2026, 12, 18, 12, 0, 0, 0, ZoneId.of("Europe/Berlin"));

    static final CellType[] TYPES = {type(CellType.Kind.UNSIGNED, 8), type(CellType.Kind.SIGNED, 8), type(CellType.Kind.UNSIGNED, 16),
        type(CellType.Kind.SIGNED, 16), type(CellType.Kind.UNSIGNED, 32), type(CellType.Kind.SIGNED, 32), type(CellType.Kind.UNSIGNED, 64),
        type(CellType.Kind.SIGNED, 64), type(CellType.Kind.FLOAT, 16), type(CellType.Kind.FLOAT, 32), type(CellType.Kind.FLOAT, 64)};
    static final String[] LAYOUTS = {"streifen", "kacheln", "cog"};
    static final int W = 140;
    static final int H = 100;

    /** Lage der Testraster: UTM 32 Nord, Zellen von 10 m. */
    static final double EAST = 560_000;
    static final double NORTH = 5_930_000;
    static final double CELL = 10;

    /** Selbst definierte Koordinatensysteme; GDAL liest daraus dieselben Orte wie PROJ aus dem Text. */
    static final Map<String, String> SYSTEMS = new LinkedHashMap<>();

    static {
        SYSTEMS.put("lcc", "PROJCS[\"Eigene Lambert\",GEOGCS[\"GRS 1980\",DATUM[\"unbenannt\",SPHEROID[\"GRS 1980\",6378137,298.257222101]],PRIMEM[\"Greenwich\",0],"
                + "UNIT[\"degree\",0.0174532925199433]],PROJECTION[\"Lambert_Conformal_Conic_2SP\"],PARAMETER[\"standard_parallel_1\",49],"
                + "PARAMETER[\"standard_parallel_2\",44],PARAMETER[\"latitude_of_origin\",46.5],PARAMETER[\"central_meridian\",3],"
                + "PARAMETER[\"false_easting\",700000],PARAMETER[\"false_northing\",6600000],UNIT[\"metre\",1]]");
        SYSTEMS.put("tmerc", "PROJCS[\"Eigene Gauss-Krüger\",GEOGCS[\"Bessel\",DATUM[\"unbenannt\",SPHEROID[\"Bessel 1841\",6377397.155,299.1528128],"
                + "TOWGS84[598.1,73.7,418.2,0.202,0.045,-2.455,6.7]],PRIMEM[\"Greenwich\",0],UNIT[\"degree\",0.0174532925199433]],PROJECTION[\"Transverse_Mercator\"],"
                + "PARAMETER[\"latitude_of_origin\",0],PARAMETER[\"central_meridian\",10.3333333333333],PARAMETER[\"scale_factor\",1],"
                + "PARAMETER[\"false_easting\",0],PARAMETER[\"false_northing\",-5000000],UNIT[\"metre\",1]]");
        SYSTEMS.put("aea", "PROJCS[\"Eigene Albers\",GEOGCS[\"GRS 1980\",DATUM[\"unbenannt\",SPHEROID[\"GRS 1980\",6378137,298.257222101]],PRIMEM[\"Greenwich\",0],"
                + "UNIT[\"degree\",0.0174532925199433]],PROJECTION[\"Albers_Conic_Equal_Area\"],PARAMETER[\"standard_parallel_1\",29.5],"
                + "PARAMETER[\"standard_parallel_2\",45.5],PARAMETER[\"latitude_of_center\",23],PARAMETER[\"longitude_of_center\",-96],"
                + "PARAMETER[\"false_easting\",0],PARAMETER[\"false_northing\",0],UNIT[\"metre\",1]]");
        SYSTEMS.put("laea", "PROJCS[\"Eigene Azimutal\",GEOGCS[\"Hayford\",DATUM[\"unbenannt\",SPHEROID[\"International 1924\",6378388,297]],PRIMEM[\"Greenwich\",0],"
                + "UNIT[\"degree\",0.0174532925199433]],PROJECTION[\"Lambert_Azimuthal_Equal_Area\"],PARAMETER[\"latitude_of_center\",52],"
                + "PARAMETER[\"longitude_of_center\",10],PARAMETER[\"false_easting\",4321000],PARAMETER[\"false_northing\",3210000],UNIT[\"metre\",1]]");
        SYSTEMS.put("merc", "PROJCS[\"Eigene Mercator\",GEOGCS[\"Clarke 1866\",DATUM[\"unbenannt\",SPHEROID[\"Clarke 1866\",6378206.4,294.978698213898]],"
                + "PRIMEM[\"Greenwich\",0],UNIT[\"degree\",0.0174532925199433]],PROJECTION[\"Mercator_2SP\"],PARAMETER[\"standard_parallel_1\",33],"
                + "PARAMETER[\"central_meridian\",-80],PARAMETER[\"false_easting\",0],PARAMETER[\"false_northing\",0],UNIT[\"metre\",1]]");
        SYSTEMS.put("polar", "PROJCS[\"Eigene Polar\",GEOGCS[\"WGS 84 eigen\",DATUM[\"unbenannt\",SPHEROID[\"WGS 84\",6378137,298.257223563]],PRIMEM[\"Greenwich\",0],"
                + "UNIT[\"degree\",0.0174532925199433]],PROJECTION[\"Polar_Stereographic\"],PARAMETER[\"latitude_of_origin\",-71],"
                + "PARAMETER[\"central_meridian\",0],PARAMETER[\"false_easting\",0],PARAMETER[\"false_northing\",0],UNIT[\"metre\",1]]");
        SYSTEMS.put("fuss", "PROJCS[\"Eigene in Fuß\",GEOGCS[\"GRS 1980\",DATUM[\"unbenannt\",SPHEROID[\"GRS 1980\",6378137,298.257222101]],PRIMEM[\"Greenwich\",0],"
                + "UNIT[\"degree\",0.0174532925199433]],PROJECTION[\"Transverse_Mercator\"],PARAMETER[\"latitude_of_origin\",31],"
                + "PARAMETER[\"central_meridian\",-110.166666666667],PARAMETER[\"scale_factor\",0.9999],PARAMETER[\"false_easting\",700000],"
                + "PARAMETER[\"false_northing\",0],UNIT[\"foot\",0.3048]]");
        SYSTEMS.put("geo", "GEOGCS[\"Eigenes Hayford\",DATUM[\"unbenannt\",SPHEROID[\"International 1924\",6378388,297]],PRIMEM[\"Greenwich\",0],"
                + "UNIT[\"degree\",0.0174532925199433]]");
    }

    private Phase8Check() { }

    private static CellType type(CellType.Kind k, int bits) {
        return new CellType(k, bits);
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("--gross")) {
            measure(Path.of(args[1]));
            return;
        }
        if (args.length == 2 && args[0].equals("--schreiben")) {
            Path out = Path.of(args[1]);
            Files.createDirectories(out);
            run("Rezepte", () -> {
                recipes(out);
                launch();
                ui(() -> studio.settings.setShown(StudioSettings.Extra.values()[0], false));
                screenRecipes(out);
                report("Rezepte geschrieben nach " + out, "");
            });
            return;
        }
        run("Phase8Check", () -> {
            System.out.println("Schreiben und mit dem eigenen Leser zurücklesen");
            types();
            sizes();
            lzw();
            copies();
            systems();
            failures();
            System.out.println("\nCOG nach den Regeln von GDAL, nachgebaut");
            cogRules();
            System.out.println("\nAbgeleitete Ebenen und Höhenlinien");
            derived();
            contours();
            measurement();
            System.out.println("\nGroße Raster");
            large();
            System.out.println("\nIm Programm");
            launch();
            ui(() -> {
                for (StudioSettings.Extra e : StudioSettings.Extra.values()) {
                    studio.settings.setShown(e, false);
                }
            });
            sheet();
            dialogs();
            keys();
            System.out.println("\nGeprüft von GDAL");
            gdal();
        });
    }

    private static String say(String format, Object... a) {
        return String.format(Locale.GERMANY, format, a);
    }

    // ------------------------------------------------------------------ Testwerte

    /** Kleinster und größter Wert, den die Testwerte eines Typs annehmen; bei 64 Bit nur so weit, wie Kommazahlen genau sind. */
    static double[] range(CellType t) {
        return switch (t.kind()) {
            case UNSIGNED -> new double[] {0, t.bits() == 64 ? 0x1p50 : Math.pow(2, t.bits()) - 1};
            case SIGNED -> t.bits() == 64 ? new double[] {-0x1p50, 0x1p50} : new double[] {-Math.pow(2, t.bits() - 1), Math.pow(2, t.bits() - 1) - 1};
            default -> new double[] {-1000, 1000};
        };
    }

    /** Der Testwert einer Zelle; {@code NaN} = keine Daten. Das Skript rechnet genauso. */
    static double value(CellType t, int band, int x, int y) {
        if ((x * 3 + y * 5) % 97 == 0) {
            return Double.NaN;
        }
        double[] r = range(t);
        if (t.isInteger() && y == 0 && x < 2) {
            return r[x]; // die Grenzen des Typs
        }
        double base = ((x * 7919L + y * 104729L + band * 31L) % 1000) / 999.0;
        double v = r[0] + base * (r[1] - r[0]);
        if (t.isInteger()) {
            return Math.rint(v) + 0.0; // ohne -0.0, die es in Ganzzahlen nicht gibt
        }
        return t.bits() == 16 ? Float.float16ToFloat(Float.floatToFloat16((float) v)) : t.bits() == 32 ? (float) v : v;
    }

    /** NoData je Aufbau: bei Ganzzahlen ab 16 Bit ein Wert, den die Testwerte nie haben, sonst die Maske. */
    static Double noData(CellType t, int layout) {
        if (t.isInteger()) {
            return t.bits() == 8 || layout > 0 ? null : range(t)[0] + 1;
        }
        return layout == 0 ? Double.valueOf(Double.NaN) : layout == 1 ? Double.valueOf(-2048) : null;
    }

    static Settings settings(Compression c, int layout) {
        return switch (layout) {
            case 0 -> new Settings(c, 0, false, false);
            case 1 -> new Settings(c, 32, true, false);
            default -> new Settings(c, 32, true, true);
        };
    }

    static GeoTiffWriter synthetic(CellType t, int bands, int layout) {
        GeoTiffWriter.Source src = (band, y, rows, out) -> {
            for (int r = 0; r < rows; r++) {
                for (int x = 0; x < W; x++) {
                    out[r * W + x] = value(t, band, x, y + r);
                }
            }
        };
        GeoTiffWriter w = new GeoTiffWriter(W, H, bands, t, src).transform(new double[] {EAST, CELL, 0, NORTH, 0, -CELL})
                .crs(CrsRegistry.find(25832), null).band(0, "Höhe <über NN> & mehr", "m", 1, 0);
        Double nd = noData(t, layout);
        if (nd != null) {
            w.noData(nd);
        } else {
            w.mask(t.isInteger());
        }
        return w;
    }

    static String name(CellType t, Compression c, int layout) {
        return "t_" + t.gdalName() + "_" + c.name().toLowerCase(Locale.ROOT) + "_" + LAYOUTS[layout] + ".tif";
    }

    // ------------------------------------------------------------------ Rezepte für GDAL

    /** Schreibt alle Dateien, die GDAL prüft, ohne das Programm; dazu {@code info.csv} mit den Sollwerten. */
    static void recipes(Path out) throws Exception {
        List<String> info = new ArrayList<>();
        for (CellType t : TYPES) {
            for (Compression c : Compression.values()) {
                for (int layout = 0; layout < 3; layout++) {
                    synthetic(t, 1, layout).write(out.resolve(name(t, c, layout)), settings(c, layout), () -> false, null);
                }
            }
        }
        for (Compression c : Compression.values()) {
            CellType u8 = TYPES[0];
            synthetic(u8, 3, 2).photometric(GeoTiffWriter.Photometric.RGB, -1).write(out.resolve("rgb_" + c.name().toLowerCase(Locale.ROOT) + ".tif"),
                    settings(c, 2), () -> false, null);
        }
        GeoTiffWriter p = new GeoTiffWriter(W, H, 1, TYPES[0], (band, y, rows, o) -> {
            for (int i = 0; i < rows * W; i++) {
                o[i] = (i % W / 9 + (y + i / W) / 7) % 12;
            }
        }).transform(new double[] {EAST, CELL, 0, NORTH, 0, -CELL}).crs(CrsRegistry.find(25832), null).colours(palette()).classes(true);
        p.write(out.resolve("farbtabelle.tif"), settings(Compression.DEFLATE, 1), () -> false, null);
        synthetic(TYPES[9], 1, 0).write(out.resolve("bigtiff_streifen.tif"), new Settings(Compression.LZW, 0, false, false, true), () -> false, null);
        synthetic(TYPES[9], 1, 2).write(out.resolve("bigtiff_cog.tif"), new Settings(Compression.DEFLATE, 32, true, true, true), () -> false, null);
        synthetic(TYPES[3], 1, 0).transform(new double[] {EAST, 8.66, 5, NORTH, 5, -8.66}).write(out.resolve("gedreht.tif"), settings(Compression.LZW, 0),
                () -> false, null);
        synthetic(TYPES[3], 1, 0).transform(new double[] {EAST, CELL, 0, NORTH - H * CELL, 0, CELL}).write(out.resolve("sued_oben.tif"),
                settings(Compression.LZW, 0), () -> false, null);
        for (var e : SYSTEMS.entrySet()) {
            Crs crs = WktReader.read(e.getValue());
            new GeoTiffWriter(4, 3, 1, TYPES[0], (b, y, rows, o) -> Arrays.fill(o, 0, rows * 4, 7)).transform(new double[] {1000, 10, 0, 2000, 0, -10})
                    .crs(crs, null).write(out.resolve("system_" + e.getKey() + ".tif"), settings(Compression.NONE, 0), () -> false, null);
            info.add("system;" + e.getKey() + ";" + e.getValue());
        }
        try (var files = Files.list(READ)) {
            for (Path f : files.sorted().toList()) {
                String n = f.getFileName().toString();
                if (!n.endsWith(".tif") || n.startsWith("fremd_") || n.startsWith("komplex_")) {
                    continue;
                }
                try (RasterExport e = RasterExport.ofFile(f)) {
                    e.write(out.resolve("k_gt_" + n), new Settings(Compression.LZW, 0, false, false), () -> false, null);
                    e.write(out.resolve("k_cog_" + n), Settings.cog(Compression.DEFLATE), () -> false, null);
                }
            }
        }
        derivedRecipes(out, info);
        Files.write(out.resolve("info.csv"), info, StandardCharsets.UTF_8);
    }

    static int[] palette() {
        int[] c = new int[256];
        for (int i = 0; i < 12; i++) {
            c[i] = new int[] {0x1B9E77, 0xD95F02, 0x7570B3, 0xE7298A, 0x66A61E, 0xE6AB02, 0xA6761D, 0x666666, 0x8DD3C7, 0xFFFFB3, 0xBEBADA, 0xFB8072}[i];
        }
        return c;
    }

    /** Ein Kegel mit der Spitze in der Mitte: Höhenlinien darauf sind Kreise mit bekanntem Halbmesser. */
    static final int CONE = 240;
    static final double PEAK = 800;
    static final double FALL = 0.5;

    static double cone(int x, int y) {
        double dx = (x + 0.5 - CONE / 2.0) * CELL;
        double dy = (y + 0.5 - CONE / 2.0) * CELL;
        return PEAK - FALL * Math.hypot(dx, dy);
    }

    static void derivedRecipes(Path out, List<String> info) throws Exception {
        TestTiff t = new TestTiff(CONE, CONE, Phase8Check::cone);
        t.cellX = t.cellY = CELL;
        t.west = EAST;
        t.north = NORTH;
        t.epsg = 32632;
        Path dem = out.resolve("kegel_quelle.tif.daten");
        t.write(dem);
        double cx = EAST + CONE / 2.0 * CELL;
        double cy = NORTH - CONE / 2.0 * CELL;
        info.add("kegel;mitte;" + cx + " " + cy + ";32632;" + PEAK + " " + FALL);
        double[] polygon = {cx - 700, cy - 200, cx - 100, cy + 800, cx + 900, cy + 300, cx + 500, cy - 900};
        List<Step> crop = List.of(new Crop(32632, polygon, false));
        try (RasterExport e = RasterExport.ofSteps(dem, false, crop)) {
            e.write(out.resolve("ab_zuschnitt.tif"), settings(Compression.DEFLATE, 2), () -> false, null);
        }
        dump(RasterLoader.source(dem, 0, false, crop), out.resolve("ab_zuschnitt.werte"));
        List<Step> warp = List.of(new Resampling(3857, 0, 0, Resampling.Method.BILINEAR));
        try (RasterExport e = RasterExport.ofSteps(dem, false, warp)) {
            e.write(out.resolve("ab_umgerechnet.tif"), settings(Compression.DEFLATE, 2), () -> false, null);
        }
        dump(RasterLoader.source(dem, 0, false, warp), out.resolve("ab_umgerechnet.werte"));
        try (Raster r = RasterLoader.load(dem, 0, Analysis.of(Analysis.Kind.SLOPE))) {
            RasterExport.of(r, "Hangneigung").write(out.resolve("ab_neigung.tif"), settings(Compression.LZW, 1), () -> false, null);
            dumpOpen(r, out.resolve("ab_neigung.werte"));
        }
        try (Raster r = RasterLoader.load(dem, 0)) {
            ContourExport.write(r, 50, 5, out.resolve("hl_wgs84.geojson"), true, () -> false);
            ContourExport.write(r, 50, 5, out.resolve("hl_eigen.geojson"), false, () -> false);
            RasterLocation place = r.getMetadata().getLocation();
            Sketch area = new Sketch(Sketch.Kind.AREA, place, polygon);
            MeasureExport.write(area, out.resolve("messung_flaeche.geojson"));
            Sketch line = new Sketch(Sketch.Kind.LINE, place, cx - 1000, cy - 1000, cx, cy + 500, cx + 1100, cy - 300);
            MeasureExport.write(line, out.resolve("messung_strecke.geojson"));
            info.add(say("messung_flaeche;soll;%s;%s", area.getArea(), area.getLength()).replace(',', '.').replace(";", ";"));
            info.add(say("messung_strecke;soll;%s", line.getLength()).replace(',', '.'));
        }
    }

    private static void dump(Raster r, Path p) throws IOException {
        try (r) {
            dumpOpen(r, p);
        }
    }

    private static void dumpOpen(Raster r, Path p) throws IOException {
        var g = r.window(0, 0, r.getWidth(), r.getHeight(), r.getWidth() * r.getHeight());
        ByteBuffer b = ByteBuffer.allocate(8 + 4 * g.values().length).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(r.getWidth()).putInt(r.getHeight());
        for (float v : g.values()) {
            b.putFloat(v);
        }
        Files.write(p, b.array());
    }

    /** Was nur mit dem Programm geht: Bild mit World-Datei und Kartenblatt. */
    static void screenRecipes(Path out) throws Exception {
        ui(() -> studio.layers.clear());
        markers().write(dir.resolve("marken.tif"));
        open("marken");
        ui(() -> {
            window.setMode(ViewPane.Mode.MAP);
            if (studio.stage.isLight()) {
                window.getCommands().finde("light.on").ausfuehren(); // ohne Schummerung liegt jede Marke symmetrisch um ihre Mitte
            }
        });
        settled();
        List<String> info = new ArrayList<>(Files.readAllLines(out.resolve("info.csv")));
        for (int[] m : MARKS) {
            info.add(say("marke;%d;%s %s", m[2], EAST + (m[0] + 0.5) * CELL, NORTH - (m[1] + 0.5) * CELL).replace(',', '.'));
        }
        MapImage[] image = {null};
        MapSheet[] sheet = {null};
        ui(() -> {
            double[] all = studio.map.getContentExtent();
            image[0] = MapImage.of(studio.stage, all, 560);
            sheet[0] = MapSheet.of(studio.stage, all, new MapSheet.Options(MapSheet.Size.A4, true, 10_000, "Prüfblatt mit Ümläuten", true), DATE);
        });
        image[0].write(out.resolve("karte.png"), false, () -> false);
        image[0].write(out.resolve("karte.jpg"), true, () -> false);
        sheet[0].writePdf(out.resolve("blatt.pdf"), () -> false);
        double[] box = sheet[0].getMapBox();
        info.add(say("blatt;mitte;%s %s;%d;%s %s %s %s", EAST + 0.5 * MW * CELL, NORTH - 0.5 * MH * CELL, sheet[0].getScale(), box[0], box[1], box[2], box[3])
                .replace(',', '.'));
        Files.write(out.resolve("info.csv"), info, StandardCharsets.UTF_8);
    }

    static final int MW = 300;
    static final int MH = 220;
    /** Helle Marken an bekannten Stellen: Spalte, Zeile, Nummer. */
    static final int[][] MARKS = {{40, 30, 1}, {250, 40, 2}, {150, 110, 3}, {60, 190, 4}, {270, 200, 5}};

    static TestTiff markers() {
        TestTiff t = new TestTiff(MW, MH, (x, y) -> {
            for (int[] m : MARKS) {
                if (Math.abs(x - m[0]) <= 2 && Math.abs(y - m[1]) <= 2) {
                    return 1000;
                }
            }
            return 100 + (x + y) % 7;
        });
        t.cellX = t.cellY = CELL;
        t.west = EAST;
        t.north = NORTH;
        t.epsg = 32632;
        return t;
    }

    // ------------------------------------------------------------------ Eigener Leser

    /** Alle Zahlentypen, Kompressionen und Aufbauten: Werte, NoData, Maske und Übersichten. */
    private static void types() throws Exception {
        Path out = Files.createDirectories(dir.resolve("typen"));
        for (CellType t : TYPES) {
            List<String> wrong = new ArrayList<>();
            int files = 0;
            long bytes = 0;
            for (Compression c : Compression.values()) {
                for (int layout = 0; layout < 3; layout++) {
                    Path f = out.resolve(name(t, c, layout));
                    synthetic(t, 1, layout).write(f, settings(c, layout), () -> false, null);
                    files++;
                    bytes += Files.size(f);
                    String why = check(f, t, 1, layout);
                    if (!why.isEmpty()) {
                        wrong.add(f.getFileName() + ": " + why);
                    }
                }
            }
            report(say("%s: %d Dateien (3 Kompressionen; Streifen, Kacheln mit Übersichten, COG), Werte Bit für Bit, Grenzen des Typs, NoData, Maske, Übersichten",
                    t.gdalName(), files), wrong.isEmpty(), wrong);
        }
        List<String> wrong = new ArrayList<>();
        for (Compression c : Compression.values()) {
            Path f = out.resolve("rgb_" + c.name() + ".tif");
            synthetic(TYPES[0], 3, 2).photometric(GeoTiffWriter.Photometric.RGB, -1).write(f, settings(c, 2), () -> false, null);
            String why = check(f, TYPES[0], 3, 2);
            try (GeoTiffFile g = GeoTiffFile.open(f)) {
                if (!g.isColourImage()) {
                    why += " kein Farbbild";
                }
            }
            if (!why.isEmpty()) {
                wrong.add(f.getFileName() + ": " + why);
            }
        }
        report("Farbbild mit drei Bändern und Maske, alle Kompressionen", wrong.isEmpty(), wrong);
    }

    /** Liest eine geschriebene Testdatei mit dem eigenen Leser und vergleicht alles; leer, wenn es stimmt. */
    static String check(Path f, CellType t, int bands, int layout) throws IOException {
        try (GeoTiffFile g = GeoTiffFile.open(f)) {
            if (!g.getCellType().equals(t) || g.getBandCount() != bands || g.getWidth() != W || g.getHeight() != H) {
                return "Typ " + g.getCellType() + " " + g.getBandCount();
            }
            Double nd = noData(t, layout);
            boolean sameNd = nd == null ? g.getNoData() == null : g.getNoData() != null && Double.compare(g.getNoData(), nd) == 0;
            if (!sameNd || g.hasMask() != (nd == null && t.isInteger())) {
                return "NoData " + g.getNoData() + ", Maske " + g.hasMask();
            }
            if (!Arrays.equals(g.getGeoReference().getTransform(), new double[] {EAST, CELL, 0, NORTH, 0, -CELL}) || g.getGeoReference().getEpsg() != 25832) {
                return "Lage";
            }
            if (!g.getMetadata().getDescription(0).equals("Höhe <über NN> & mehr") || !g.getMetadata().getUnit(0).equals("m")) {
                return "Name des Bandes";
            }
            double[] got = new double[W * H];
            for (int b = 0; b < bands; b++) {
                g.read(0, b, 0, 0, W, H, got);
                for (int i = 0; i < got.length; i++) {
                    double want = value(t, b, i % W, i / W);
                    if (Double.compare(got[i], want) != 0) {
                        return say("Band %d, Zelle %d: %s statt %s", b, i, got[i], want);
                    }
                }
            }
            int levels = layout == 0 ? 1 : 4;
            if (g.getLevelCount() != levels) {
                return g.getLevelCount() + " statt " + levels + " Stufen";
            }
            // Jede Übersicht ist das Mittel der Zellen mit Daten aus der größeren Stufe
            double[] prev = new double[W * H];
            for (int i = 0; i < prev.length; i++) {
                prev[i] = value(t, 0, i % W, i / W);
            }
            int pw = W;
            int ph = H;
            for (int l = 1; l < levels; l++) {
                int w = g.getWidth(l);
                int h = g.getHeight(l);
                if (w != (pw + 1) / 2 || h != (ph + 1) / 2) {
                    return "Größe der Übersicht " + l;
                }
                double[] own = new double[w * h];
                g.read(l, 0, 0, 0, w, h, own);
                double[] want = new double[w * h];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        double sum = 0;
                        int n = 0;
                        for (int k = 0; k < 4; k++) {
                            int xx = Math.min(2 * x + (k & 1), pw - 1);
                            int yy = Math.min(2 * y + (k >> 1), ph - 1);
                            double v = prev[yy * pw + xx];
                            if (v == v) {
                                sum += v;
                                n++;
                            }
                        }
                        double m = n == 0 ? Double.NaN : sum / n;
                        want[y * w + x] = n == 0 ? Double.NaN : t.isInteger() ? Math.floor(m + 0.5)
                                : t.bits() == 16 ? Float.float16ToFloat(Float.floatToFloat16((float) m)) : t.bits() == 32 ? (float) m : m;
                    }
                }
                for (int i = 0; i < own.length; i++) {
                    if (Double.compare(own[i], want[i]) != 0) {
                        return say("Übersicht %d, Zelle %d: %s statt %s", l, i, own[i], want[i]);
                    }
                }
                prev = want;
                pw = w;
                ph = h;
            }
        }
        return "";
    }

    /** Größen, die an Grenzen stoßen: eine Zelle, eine Zeile, eine Spalte, krumme Maße, große Kacheln. */
    private static void sizes() throws Exception {
        int[][] shapes = {{1, 1}, {1, 900}, {900, 1}, {513, 511}, {16, 16}, {17, 33}, {1025, 3}};
        List<String> wrong = new ArrayList<>();
        int n = 0;
        for (int[] s : shapes) {
            for (Settings set : new Settings[] {new Settings(Compression.LZW, 0, false, false), new Settings(Compression.DEFLATE, 16, true, false),
                Settings.cog(Compression.LZW), new Settings(Compression.NONE, 256, true, false, true)}) {
                int w = s[0];
                int h = s[1];
                GeoTiffWriter.Source src = (b, y, rows, out) -> {
                    for (int i = 0; i < rows * w; i++) {
                        out[i] = ((i % w) * 31 + (y + i / w) * 17) % 251;
                    }
                };
                Path f = dir.resolve("groesse.tif");
                new GeoTiffWriter(w, h, 1, TYPES[2], src).write(f, set, () -> false, null);
                n++;
                try (GeoTiffFile g = GeoTiffFile.open(f)) {
                    double[] v = new double[w * h];
                    g.read(0, 0, 0, 0, w, h, v);
                    for (int i = 0; i < v.length; i++) {
                        if (v[i] != ((i % w) * 31 + (i / w) * 17) % 251) {
                            wrong.add(w + "×" + h + " " + set);
                            break;
                        }
                    }
                    if (g.isBigTiff() != set.bigTiff()) {
                        wrong.add(w + "×" + h + " BigTIFF");
                    }
                }
            }
        }
        report(say("%d Dateien mit 1 × 1 bis 1025 × 3 Zellen, Kacheln zu 16 bis 512, auch als BigTIFF", n), wrong.isEmpty(), wrong);
    }

    /** LZW an seinen Grenzen: Rauschen füllt die Tabelle immer wieder, lange Läufe wachsen bis 12 Bit. */
    private static void lzw() throws Exception {
        java.util.Random random = new java.util.Random(8);
        List<String> wrong = new ArrayList<>();
        String[] kinds = {"Rauschen", "eine Farbe", "Treppe", "fast gleich"};
        for (int k = 0; k < kinds.length; k++) {
            int w = 1024;
            int h = 300;
            double[] all = new double[w * h];
            for (int i = 0; i < all.length; i++) {
                all[i] = switch (k) {
                    case 0 -> random.nextInt(256);
                    case 1 -> 77;
                    case 2 -> i / 37 % 256;
                    default -> random.nextInt(50) == 0 ? random.nextInt(256) : 128;
                };
            }
            GeoTiffWriter.Source src = (b, y, rows, out) -> System.arraycopy(all, y * w, out, 0, rows * w);
            Path f = dir.resolve("lzw.tif");
            new GeoTiffWriter(w, h, 1, TYPES[0], src).write(f, new Settings(Compression.LZW, 0, false, false), () -> false, null);
            try (GeoTiffFile g = GeoTiffFile.open(f)) {
                double[] v = new double[w * h];
                g.read(0, 0, 0, 0, w, h, v);
                if (!Arrays.equals(v, all)) {
                    wrong.add(kinds[k]);
                }
            }
        }
        report("LZW mit Rauschen, einer Farbe, Treppen und fast gleichen Werten; die Tabelle läuft voll und beginnt neu", wrong.isEmpty(), wrong);
    }

    /** Alle Lesedateien aus Phase 1, unverändert neu geschrieben: Der eigene Leser sieht dasselbe wie im Original. */
    private static void copies() throws Exception {
        List<String> wrong = new ArrayList<>();
        int n = 0;
        try (var files = Files.list(READ)) {
            for (Path f : files.sorted().toList()) {
                String name = f.getFileName().toString();
                if (!name.endsWith(".tif") || name.startsWith("fremd_") || name.startsWith("komplex_")) {
                    continue;
                }
                for (int cog = 0; cog < 2; cog++) {
                    Path copy = dir.resolve("kopie.tif");
                    try (RasterExport e = RasterExport.ofFile(f)) {
                        e.write(copy, cog == 1 ? Settings.cog(Compression.DEFLATE) : new Settings(Compression.LZW, 0, false, false), () -> false, null);
                    }
                    n++;
                    String why = same(f, copy);
                    if (!why.isEmpty()) {
                        wrong.add(name + (cog == 1 ? " als COG" : "") + ": " + why);
                    }
                }
            }
        }
        report(say("%d Kopien der %d Lesedateien aus Phase 1, als GeoTIFF und als COG: Werte, Masken, NoData, Lage, System, Farbtabellen, Namen, Einheiten, Skalierung",
                n, n / 2), wrong.isEmpty(), wrong);
    }

    /** Was der eigene Leser in zwei Dateien sieht; leer, wenn gleich. */
    static String same(Path a, Path b) throws IOException {
        try (GeoTiffFile x = GeoTiffFile.open(a); GeoTiffFile y = GeoTiffFile.open(b)) {
            if (x.getWidth() != y.getWidth() || x.getHeight() != y.getHeight() || x.getBandCount() != y.getBandCount()) {
                return "Größe";
            }
            if (!GeoTiffWriter.storable(x.getCellType()).equals(y.getCellType())) {
                return "Typ " + y.getCellType();
            }
            boolean bothNaN = x.getNoData() != null && y.getNoData() != null && x.getNoData().isNaN() && y.getNoData().isNaN();
            if (!java.util.Objects.equals(x.getNoData(), y.getNoData()) && !bothNaN) {
                return "NoData " + x.getNoData() + " / " + y.getNoData();
            }
            var gx = x.getGeoReference();
            var gy = y.getGeoReference();
            if (!Arrays.equals(gx.getTransform(), gy.getTransform())) {
                return "Lage " + Arrays.toString(gy.getTransform());
            }
            if (gx.getEpsg() != gy.getEpsg() || gx.getVerticalEpsg() != gy.getVerticalEpsg() || gx.isPixelIsPoint() != gy.isPixelIsPoint()
                    || (gx.getCrs() == null) != (gy.getCrs() == null) || gx.getCrs() != null && !gx.getCrs().getName().equals(gy.getCrs().getName())) {
                return "System " + gy.getCrs();
            }
            if (!Arrays.equals(x.getColorTable(), y.getColorTable()) || x.isColourImage() != y.isColourImage()) {
                return "Farben";
            }
            for (int band = 0; band < x.getBandCount(); band++) {
                var mx = x.getMetadata();
                var my = y.getMetadata();
                if (!mx.getDescription(band).equals(my.getDescription(band)) || !mx.getUnit(band).equals(my.getUnit(band)) || mx.getScale(band) != my.getScale(band)
                        || mx.getOffset(band) != my.getOffset(band) || !x.getBandMeaning(band).equals(y.getBandMeaning(band))) {
                    return "Angaben zu Band " + band;
                }
                int w = x.getWidth();
                int step = Math.max(1, (1 << 20) / w);
                double[] p = new double[w * step];
                double[] q = new double[w * step];
                for (int r = 0; r < x.getHeight(); r += step) {
                    int rows = Math.min(step, x.getHeight() - r);
                    x.read(0, band, 0, r, w, rows, p);
                    y.read(0, band, 0, r, w, rows, q);
                    for (int i = 0; i < rows * w; i++) {
                        if (Double.compare(p[i], q[i]) != 0) {
                            return say("Band %d, Zeile %d: %s statt %s", band, r + i / w, q[i], p[i]);
                        }
                    }
                }
            }
        }
        return "";
    }

    /** Selbst definierte Systeme kommen über die GeoKeys an dieselben Orte zurück. */
    private static void systems() throws Exception {
        List<String> wrong = new ArrayList<>();
        double worst = 0;
        for (var e : SYSTEMS.entrySet()) {
            Crs crs = WktReader.read(e.getValue());
            Path f = dir.resolve("system.tif");
            new GeoTiffWriter(4, 3, 1, TYPES[0], (b, y, rows, o) -> Arrays.fill(o, 0, rows * 4, 7)).transform(new double[] {1000, 10, 0, 2000, 0, -10})
                    .crs(crs, null).write(f, settings(Compression.NONE, 0), () -> false, null);
            try (GeoTiffFile g = GeoTiffFile.open(f)) {
                Crs back = g.getGeoReference().getCrs();
                if (back == null || back.isGeographic() != crs.isGeographic()) {
                    wrong.add(e.getKey());
                    continue;
                }
                double[][] probe = crs.isGeographic() ? new double[][] {{10, 50}, {-60, -30}} : new double[][] {{1000, 2000}, {250_000, 300_000}, {-80_000, 900_000}};
                for (double[] p : probe) {
                    double[] a = crs.toLonLat(p[0], p[1]);
                    double[] b = back.toLonLat(p[0], p[1]);
                    worst = Math.max(worst, Math.hypot(a[0] - b[0], a[1] - b[1]));
                }
            }
        }
        report(say("%d selbst definierte Systeme (Lambert, Gauß-Krüger mit sieben Parametern, Albers, Azimutal, Mercator, polar, Fuß, Länge/Breite) "
                + "zurückgelesen: Abweichung %.1e°", SYSTEMS.size(), worst), wrong.isEmpty() && worst < 1e-9, wrong + " " + worst);
    }

    /** Abbrechen, volle Ordner, verbotene Orte: Es bleibt nichts zurück, und das alte Ziel bleibt unberührt. */
    private static void failures() throws Exception {
        Path target = dir.resolve("abbruch.tif");
        Files.writeString(target, "alt");
        int[] asked = {0};
        GeoTiffWriter big = synthetic(TYPES[9], 1, 2);
        boolean done = big.write(target, settings(Compression.DEFLATE, 2), () -> ++asked[0] > 3, null);
        boolean clean;
        try (var files = Files.list(dir)) {
            clean = files.noneMatch(p -> p.getFileName().toString().endsWith(".part") || p.getFileName().toString().startsWith(".geotiff-studio"));
        }
        report("Abgebrochen bleibt das alte Ziel unberührt, und es bleiben keine Zwischendateien", !done && Files.readString(target).equals("alt") && clean,
                done + " " + clean);
        String reason = "";
        try {
            synthetic(TYPES[0], 1, 0).write(dir.resolve("gibt_es_nicht").resolve("x.tif"), settings(Compression.LZW, 0), () -> false, null);
        } catch (IOException ex) {
            reason = ex.getMessage();
        }
        report("Ein fehlender Ordner wird genannt: „" + reason + "“", reason.startsWith("Den Ordner gibt es nicht"), reason);
        String nodata = "";
        try {
            new GeoTiffWriter(4, 4, 1, TYPES[0], (b, y, r, o) -> Arrays.fill(o, 0, r * 4, Double.NaN)).write(dir.resolve("leer.tif"),
                    settings(Compression.LZW, 0), () -> false, null);
        } catch (RuntimeException ex) {
            nodata = ex.getMessage();
        }
        report("Ganzzahlen ohne Daten, aber ohne NoData-Wert und Maske werden abgelehnt", nodata.contains("weder"), nodata);
    }

    // ------------------------------------------------------------------ COG

    /** Die Regeln aus GDALs validate_cloud_optimized_geotiff.py, hier nachgebaut, für jede COG-Datei des Prüflaufs. */
    private static void cogRules() throws Exception {
        List<String> wrong = new ArrayList<>();
        int n = 0;
        List<Path> all = new ArrayList<>();
        try (var files = Files.list(dir.resolve("typen"))) {
            files.filter(p -> p.toString().endsWith("_cog.tif") || p.getFileName().toString().startsWith("rgb_")).sorted().forEach(all::add);
        }
        for (Path f : all) {
            n++;
            String why = Cog.check(f);
            if (!why.isEmpty()) {
                wrong.add(f.getFileName() + ": " + why);
            }
        }
        Path copy = dir.resolve("kopie_cog.tif");
        for (String name : List.of("maske_intern.tif", "farbtabelle.tif", "baender5_getrennt_kacheln.tif", "bigtiff.tif", "uebersichten.tif")) {
            try (RasterExport e = RasterExport.ofFile(READ.resolve(name))) {
                e.write(copy, Settings.cog(Compression.LZW), () -> false, null);
            }
            n++;
            String why = Cog.check(copy);
            if (!why.isEmpty()) {
                wrong.add(name + ": " + why);
            }
        }
        report(say("%d COG-Dateien: Strukturtext, Verzeichnisse vorn, kleinste Übersicht zuerst, Blöcke in Zeilenfolge, Vor- und Nachspann, "
                + "Maske hinter ihrem Block", n),
                wrong.isEmpty(), wrong);
    }

    /** Liest den Aufbau einer TIFF-Datei selbst, unabhängig vom Leser des Programms. */
    static final class Cog {
        private Cog() { }

        record Ifd(long at, long subfile, int width, int height, long[] offsets, long[] counts) { }

        static List<Ifd> ifds(ByteBuffer b) {
            boolean big = b.getShort(2) == 43;
            long at = big ? b.getLong(8) : b.getInt(4) & 0xFFFFFFFFL;
            List<Ifd> out = new ArrayList<>();
            while (at != 0) {
                int p = (int) at;
                long n = big ? b.getLong(p) : b.getShort(p) & 0xFFFF;
                int entry = big ? 20 : 12;
                p += big ? 8 : 2;
                Map<Integer, long[]> t = new TreeMap<>();
                for (int i = 0; i < n; i++) {
                    int e = p + i * entry;
                    int tag = b.getShort(e) & 0xFFFF;
                    int type = b.getShort(e + 2);
                    long count = big ? b.getLong(e + 4) : b.getInt(e + 4) & 0xFFFFFFFFL;
                    int size = switch (type) {
                        case 3 -> 2;
                        case 4 -> 4;
                        case 16 -> 8;
                        default -> 0;
                    };
                    if (size == 0) {
                        continue;
                    }
                    int slot = big ? 8 : 4;
                    int v = size * count <= slot ? e + (big ? 12 : 8) : (int) (big ? b.getLong(e + 12) : b.getInt(e + 8) & 0xFFFFFFFFL);
                    long[] values = new long[(int) count];
                    for (int k = 0; k < count; k++) {
                        values[k] = switch (size) {
                            case 2 -> b.getShort(v + 2 * k) & 0xFFFF;
                            case 4 -> b.getInt(v + 4 * k) & 0xFFFFFFFFL;
                            default -> b.getLong(v + 8 * k);
                        };
                    }
                    t.put(tag, values);
                }
                long[] none = new long[] {0};
                out.add(new Ifd(at, t.getOrDefault(254, none)[0], (int) t.get(256)[0], (int) t.get(257)[0], t.getOrDefault(324, t.get(273)),
                        t.getOrDefault(325, t.get(279))));
                long next = p + n * entry;
                at = big ? b.getLong((int) next) : b.getInt((int) next) & 0xFFFFFFFFL;
            }
            return out;
        }

        /** Leer, wenn die Datei allen Regeln folgt, sonst die erste verletzte. */
        static String check(Path f) throws IOException {
            ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(f)).order(ByteOrder.LITTLE_ENDIAN);
            boolean big = b.getShort(2) == 43;
            int start = big ? 16 : 8;
            String head = new String(Arrays.copyOfRange(b.array(), start, start + 43), StandardCharsets.ISO_8859_1);
            if (!head.startsWith("GDAL_STRUCTURAL_METADATA_SIZE=")) {
                return "kein Strukturtext";
            }
            int size = Integer.parseInt(head.substring(30, 36));
            String md = new String(Arrays.copyOfRange(b.array(), start + 43, start + 43 + size), StandardCharsets.ISO_8859_1);
            if (!md.contains("LAYOUT=IFDS_BEFORE_DATA") || !md.contains("BLOCK_ORDER=ROW_MAJOR") || !md.contains("KNOWN_INCOMPATIBLE_EDITION=NO")) {
                return "Strukturtext unvollständig";
            }
            boolean maskInterleaved = md.contains("MASK_INTERLEAVED_WITH_IMAGERY=YES");
            long expected = start + 43 + size;
            expected += expected % 2;
            List<Ifd> ifds = ifds(b);
            List<Ifd> images = ifds.stream().filter(i -> (i.subfile & 4) == 0).toList();
            List<Ifd> masks = ifds.stream().filter(i -> (i.subfile & 4) != 0).toList();
            if (images.get(0).at != expected) {
                return "Hauptverzeichnis bei " + images.get(0).at + " statt " + expected;
            }
            for (int i = 1; i < ifds.size(); i++) {
                if (ifds.get(i).at < ifds.get(i - 1).at) {
                    return "Verzeichnisse nicht aufsteigend";
                }
            }
            long lastIfd = ifds.get(ifds.size() - 1).at;
            for (int i = 1; i < images.size(); i++) {
                if (images.get(i).width > images.get(i - 1).width || images.get(i).height > images.get(i - 1).height) {
                    return "Übersichten nicht kleiner werdend";
                }
            }
            for (int i = images.size() - 1; i >= 0; i--) {
                Ifd im = images.get(i);
                if (im.offsets[0] < lastIfd) {
                    return "Daten vor dem letzten Verzeichnis";
                }
                if (i > 0 && im.offsets[0] > images.get(i - 1).offsets[0]) {
                    return "Stufe " + i + " liegt hinter der größeren";
                }
                Ifd mask = masks.stream().filter(m -> m.width == im.width && m.height == im.height).findFirst().orElse(null);
                long last = 0;
                for (int k = 0; k < im.offsets.length; k++) {
                    long off = im.offsets[k];
                    long cnt = im.counts[k];
                    if (off < last) {
                        return "Block " + k + " nicht in Zeilenfolge";
                    }
                    if ((b.getInt((int) off - 4) & 0xFFFFFFFFL) != cnt) {
                        return "Vorspann von Block " + k;
                    }
                    if (cnt >= 4 && b.getInt((int) (off + cnt - 4)) != b.getInt((int) (off + cnt))) {
                        return "Nachspann von Block " + k;
                    }
                    last = off;
                    if (mask != null && maskInterleaved) {
                        if (mask.offsets[k] != off + cnt + 8) {
                            return "Maske nicht hinter Block " + k;
                        }
                        last = mask.offsets[k];
                    }
                }
            }
            if (!masks.isEmpty() != maskInterleaved) {
                return "Maske nicht vermerkt";
            }
            return "";
        }
    }

    // ------------------------------------------------------------------ Abgeleitete Ebenen

    private static void derived() throws Exception {
        Path out = Files.createDirectories(dir.resolve("abgeleitet"));
        List<String> info = new ArrayList<>();
        derivedRecipes(out, info);
        String[][] cases = {{"ab_zuschnitt", "Zuschnitt entlang eines Umrisses, Werte aus der Datei"}, {"ab_umgerechnet", "Umprojiziert nach EPSG:3857, bilinear"},
            {"ab_neigung", "Hangneigung als Float32"}};
        for (String[] c : cases) {
            Path tif = out.resolve(c[0] + ".tif");
            ByteBuffer want = ByteBuffer.wrap(Files.readAllBytes(out.resolve(c[0] + ".werte"))).order(ByteOrder.LITTLE_ENDIAN);
            int w = want.getInt();
            int h = want.getInt();
            String why = "";
            try (GeoTiffFile g = GeoTiffFile.open(tif)) {
                double[] v = new double[w * h];
                g.read(0, 0, 0, 0, w, h, v);
                int gaps = 0;
                for (int i = 0; i < v.length; i++) {
                    float x = want.getFloat();
                    gaps += x != x ? 1 : 0;
                    if (!(x == v[i] || x != x && v[i] != v[i])) {
                        why = say("Zelle %d: %s statt %s", i, v[i], x);
                        break;
                    }
                }
                why += g.getCellType().gdalName().equals("Float32") && g.getNoData() != null && g.getNoData().isNaN() ? "" : " Typ/NoData";
                report(say("%s: %d × %d Zellen, %s leer, genau die gezeigten Werte", c[1], w, h, say("%,d", gaps)), why.isBlank(), why);
            }
        }
        // Ein reiner Zuschnitt liest unmittelbar aus der Datei, auch bei Zahlen, die 32 Bit nicht fassen
        // Die Quelle schreibt der eigene Schreiber, den GDAL für Float64 geprüft hat; TestTiff kennt diesen Typ nicht
        Path f64 = dir.resolve("genau.tif");
        new GeoTiffWriter(90, 70, 1, TYPES[10], (b, y, rows, o) -> {
            for (int i = 0; i < rows * 90; i++) {
                o[i] = 1e10 + i % 90 * 1e-3 + (y + i / 90);
            }
        }).transform(new double[] {EAST, CELL, 0, NORTH, 0, -CELL}).crs(CrsRegistry.find(25832), null).write(f64, settings(Compression.LZW, 0), () -> false, null);
        double[] p = {EAST + 105, NORTH - 105, EAST + 605, NORTH - 105, EAST + 405, NORTH - 605};
        Path cut = dir.resolve("genau_zuschnitt.tif");
        try (RasterExport e = RasterExport.ofSteps(f64, false, List.of(new Crop(25832, p, false)))) {
            e.write(cut, settings(Compression.DEFLATE, 0), () -> false, null);
        }
        String why = "";
        int inside = 0;
        try (GeoTiffFile g = GeoTiffFile.open(cut)) {
            double[] t0 = g.getGeoReference().getTransform();
            int x0 = (int) Math.round((t0[0] - EAST) / CELL);
            int y0 = (int) Math.round((NORTH - t0[3]) / CELL);
            double[] v = new double[g.getWidth() * g.getHeight()];
            g.read(0, 0, 0, 0, g.getWidth(), g.getHeight(), v);
            for (int i = 0; i < v.length; i++) {
                if (v[i] == v[i]) {
                    inside++;
                    double want = 1e10 + (x0 + i % g.getWidth()) * 1e-3 + (y0 + i / g.getWidth());
                    if (v[i] != want) {
                        why = say("Zelle %d: %s statt %s", i, v[i], want);
                    }
                }
            }
            why += g.getCellType().gdalName().equals("Float64") ? "" : " Typ " + g.getCellType();
        }
        report(say("Ein Zuschnitt einer Float64-Datei bleibt Float64, %d Zellen auf alle Stellen genau", inside), why.isEmpty() && inside > 500, why);
    }

    /** Höhenlinien eines Kegels sind Kreise: Jeder Punkt liegt im richtigen Abstand von der Spitze. */
    private static void contours() throws Exception {
        Path out = dir.resolve("abgeleitet");
        double cx = EAST + CONE / 2.0 * CELL;
        double cy = NORTH - CONE / 2.0 * CELL;
        for (String which : new String[] {"hl_eigen", "hl_wgs84"}) {
            String text = Files.readString(out.resolve(which + ".geojson"));
            Matcher m = Pattern.compile("\"hoehe\": ([0-9.]+).*?\"coordinates\": \\[ (.*?) \\] \\}").matcher(text);
            Crs utm = CrsRegistry.find(32632);
            var back = com.dan.crs.CrsTransform.between(CrsRegistry.wgs84(), utm, 9.9, 53.5);
            int lines = 0;
            double worst = 0;
            while (m.find()) {
                lines++;
                double r = (PEAK - Double.parseDouble(m.group(1))) / FALL;
                for (String pt : m.group(2).split("\\], \\[")) {
                    String[] xy = pt.replace("[", "").replace("]", "").split(", ");
                    double x = Double.parseDouble(xy[0]);
                    double y = Double.parseDouble(xy[1]);
                    if (which.equals("hl_wgs84")) {
                        double[] u = back.apply(x, y);
                        x = u[0];
                        y = u[1];
                    }
                    double d = Math.hypot(x - cx, y - cy);
                    if (d < (CONE / 2.0 - 1) * CELL) {
                        worst = Math.max(worst, Math.abs(d - r) / CELL);
                    }
                }
            }
            // 11 volle Kreise; die Höhen 0 bis 200 reichen über den Rand und zerfallen in je 4 Bögen in den Ecken
            report(say("Höhenlinien %s: %d Linien um den Gipfel, jeder Punkt höchstens %.3f Zellen vom wahren Kreis", which.endsWith("wgs84") ? "in WGS 84"
                    : "in UTM", lines, worst), lines == 11 + 5 * 4 && worst < 0.03, lines + " " + worst);
        }
        TestTiff t = new TestTiff(7000, 5000, (x, y) -> Math.sin(x / 300.0) * 50 + Math.cos(y / 200.0) * 40);
        t.cellX = t.cellY = CELL;
        t.west = EAST;
        t.north = NORTH;
        Path huge = dir.resolve("viel.tif");
        t.write(huge);
        try (Raster r = RasterLoader.load(huge, 0)) {
            long start = System.nanoTime();
            ContourExport.Result res = ContourExport.write(r, 10, 5, dir.resolve("viel.geojson"), true, () -> false);
            report(say("Bei 35 Millionen Zellen mittelt der Export je %d × %d Zellen, %,d Linien in %.1f s", res.thinning(), res.thinning(),
                    res.lines(), (System.nanoTime() - start) / 1e9), res.thinning() == 2 && res.lines() > 100, res);
        }
        Files.delete(huge);
    }

    /** Eine Messung als GeoJSON: Länge und Fläche stehen darin, der Ring läuft gegen den Uhrzeigersinn. */
    private static void measurement() throws Exception {
        String text = Files.readString(dir.resolve("abgeleitet").resolve("messung_flaeche.geojson"));
        Matcher m = Pattern.compile("\"coordinates\": \\[ \\[ (.*?) \\] \\]").matcher(text);
        boolean ccw = false;
        if (m.find()) {
            String[] pts = m.group(1).split("\\], \\[");
            double a = 0;
            for (int i = 0; i + 1 < pts.length; i++) {
                String[] p = pts[i].replace("[", "").split(", ");
                String[] q = pts[i + 1].replace("[", "").replace("]", "").split(", ");
                a += Double.parseDouble(p[0]) * Double.parseDouble(q[1]) - Double.parseDouble(q[0]) * Double.parseDouble(p[1]);
            }
            ccw = a > 0 && pts.length == 5;
        }
        report("Eine Fläche als Polygon mit Umfang und Fläche, der Ring geschlossen und gegen den Uhrzeigersinn", ccw && text.contains("\"flaeche_m2\": ")
                && text.contains("\"umfang_m\": "), text.length());
    }

    // ------------------------------------------------------------------ Große Raster

    private static void large() throws Exception {
        TestTiff t = new TestTiff(10_000, 10_000, (x, y) -> (float) (Math.sin(x / 700.0) * 300 + Math.cos(y / 450.0) * 200 + (x ^ y) % 7));
        t.cellX = t.cellY = CELL;
        t.west = EAST;
        t.north = NORTH;
        Path big = dir.resolve("gross.tif");
        t.write(big);
        Process p = new ProcessBuilder(ProcessHandle.current().info().command().orElse("java"), "-Xmx" + HEAP + "m", "-Xms128m", "-XX:+UseSerialGC",
                "-Dstdout.encoding=UTF-8", "-cp", System.getProperty("java.class.path"), Phase8Check.class.getName(), "--gross", big.toString())
                .redirectErrorStream(true).start();
        String output = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8).lines().filter(l -> !l.startsWith("Picked up"))
                .reduce("", (a, b) -> a + b);
        boolean good = p.waitFor() == 0 && output.startsWith("ok;");
        report(good ? output.substring(3) : "10.000 × 10.000 Zellen als COG", good ? "" : output);
        Files.deleteIfExists(big);
        Files.deleteIfExists(dir.resolve("gross_cog.tif"));
    }

    /** Läuft im eigenen Java mit begrenztem Speicher. */
    private static void measure(Path big) throws Exception {
        long start = System.nanoTime();
        Path out = big.resolveSibling("gross_cog.tif");
        long[] peak = {0};
        try (RasterExport e = RasterExport.ofFile(big)) {
            e.write(out, Settings.cog(Compression.DEFLATE), () -> false, v -> {
                Runtime r = Runtime.getRuntime();
                peak[0] = Math.max(peak[0], r.totalMemory() - r.freeMemory());
            });
        }
        double seconds = (System.nanoTime() - start) / 1e9;
        String rules = Cog.check(out);
        String values = same(big, out);
        System.out.println(say("ok;10.000 × 10.000 Zellen (400 MB) als COG in %.1f s, höchstens %d MB belegt, %s, %s, %d MB auf der Platte", seconds,
                peak[0] >> 20, rules.isEmpty() ? "nach den COG-Regeln" : "COG-Regeln: " + rules, values.isEmpty() ? "Werte gleich" : "Werte: " + values,
                Files.size(out) >> 20).replace("ok;", rules.isEmpty() && values.isEmpty() ? "ok;" : "FEHLER;"));
        System.exit(rules.isEmpty() && values.isEmpty() ? 0 : 1);
    }

    // ------------------------------------------------------------------ Kartenblatt

    private static void sheet() throws Exception {
        markers().write(dir.resolve("marken.tif"));
        open("marken");
        ui(() -> window.setMode(ViewPane.Mode.MAP));
        settled();
        MapSheet[] s = {null};
        MapSheet.Options options = new MapSheet.Options(MapSheet.Size.A4, true, 10_000, "Prüfblatt (Ümläute)", true);
        ui(() -> s[0] = MapSheet.of(studio.stage, studio.map.getContentExtent(), options, DATE));
        Path pdf = dir.resolve("blatt.pdf");
        s[0].writePdf(pdf, () -> false);
        Pdf p = Pdf.read(pdf);
        report("Das PDF hat einen gültigen Aufbau: Verweistabelle, alle Objekte an ihrer Stelle, Ströme vollständig", p.problem.isEmpty(), p.problem);
        String page = p.text();
        boolean words = page.contains("(Pr\\374fblatt \\(\\334ml\\344ute\\)) Tj") && page.contains("(Ma\\337stab 1 : 10.000) Tj") && page.contains("(N) Tj")
                && page.contains("(EPSG:32632 ");
        report("Titel mit Umlauten, Maßstab, Nordpfeil und System stehen als Text darin", words, page.length());
        Matcher m = Pattern.compile("/GPTS \\[ ([-0-9. ]+) \\]").matcher(p.objects.get(3));
        boolean geo = m.find() && p.objects.get(3).contains("/EPSG 32632") && p.objects.get(3).contains("/Bounds [ 0 1 0 0 1 0 1 1 ]");
        double worst = Double.NaN;
        if (geo) {
            double[] g = Arrays.stream(m.group(1).trim().split(" ")).mapToDouble(Double::parseDouble).toArray();
            Crs utm = CrsRegistry.find(32632);
            double[] box = s[0].getMapBox();
            double[][] corners = {{box[0], box[1]}, {box[0], box[1] + box[3]}, {box[0] + box[2], box[1] + box[3]}, {box[0] + box[2], box[1]}};
            // Die Mitte der Karte ist die Mitte des Rasters; die Ecken liegen um die halbe Breite mal Maßstab daneben
            double[] c0 = utm.fromLonLat(g[1], g[0]);
            double[] c2 = utm.fromLonLat(g[5], g[4]);
            double[] mid = {(c0[0] + c2[0]) / 2, (c0[1] + c2[1]) / 2};
            worst = Math.hypot(mid[0] - (EAST + MW * CELL / 2), mid[1] - (NORTH - MH * CELL / 2));
            double diagonal = Math.hypot(c2[0] - c0[0], c2[1] - c0[1]);
            double want = Math.hypot(box[2], box[3]) * 10_000 / 1000;
            report(say("Die Lage im PDF: Mitte der Karte %.3f m neben der Mitte des Rasters, Diagonale %.1f m bei %.1f m Soll (1 : 10.000)", worst, diagonal, want),
                    worst < 0.05 && Math.abs(diagonal / want - 1) < 2e-3 && corners.length == 4, worst + " " + diagonal + " " + want);
        } else {
            report("Das PDF trägt seine Lage", false, p.objects.get(3));
        }
        BufferedImage look = s[0].preview(2, () -> false);
        report("Die Vorschau zeigt dasselbe Blatt", look != null && look.getWidth() == 594 && look.getHeight() == 420, look);
    }

    /** Ein PDF so weit gelesen, wie es die Prüfung braucht. */
    static final class Pdf {
        final Map<Integer, String> objects = new TreeMap<>();
        final Map<Integer, byte[]> streams = new TreeMap<>();
        String problem = "";

        static Pdf read(Path f) throws IOException {
            Pdf p = new Pdf();
            byte[] all = Files.readAllBytes(f);
            String s = new String(all, StandardCharsets.ISO_8859_1);
            if (!s.startsWith("%PDF-1.7") || !s.endsWith("%%EOF\n")) {
                p.problem = "Kopf oder Ende";
                return p;
            }
            int at = Integer.parseInt(s.substring(s.lastIndexOf("startxref") + 10, s.lastIndexOf("%%EOF")).trim());
            if (!s.startsWith("xref", at)) {
                p.problem = "startxref zeigt nicht auf die Tabelle";
                return p;
            }
            String[] lines = s.substring(at).split("\n");
            int count = Integer.parseInt(lines[1].split(" ")[1]);
            for (int i = 1; i < count; i++) {
                int off = Integer.parseInt(lines[2 + i].substring(0, 10));
                if (!s.startsWith(i + " 0 obj\n", off)) {
                    p.problem = "Objekt " + i + " nicht an seiner Stelle";
                    return p;
                }
                int end = s.indexOf("\nendobj", off);
                String body = s.substring(off + (i + " 0 obj\n").length(), end);
                int stream = body.indexOf("\nstream\n");
                if (stream >= 0) {
                    Matcher len = Pattern.compile("/Length (\\d+)").matcher(body);
                    int n = len.find() ? Integer.parseInt(len.group(1)) : -1;
                    int from = off + (i + " 0 obj\n").length() + stream + 8;
                    if (n < 0 || !s.startsWith("\nendstream", from + n)) {
                        p.problem = "Länge des Stroms von Objekt " + i;
                        return p;
                    }
                    p.streams.put(i, Arrays.copyOfRange(all, from, from + n));
                    body = body.substring(0, stream);
                }
                p.objects.put(i, body);
            }
            if (!s.contains("/Root 1 0 R")) {
                p.problem = "ohne Wurzel";
            }
            return p;
        }

        /** Der entpackte Inhalt der Seite. */
        String text() throws Exception {
            for (var e : streams.entrySet()) {
                String dict = objects.get(e.getKey());
                if (dict.contains("/FlateDecode") && !dict.contains("/Image")) {
                    Inflater inf = new Inflater();
                    inf.setInput(e.getValue());
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    byte[] buf = new byte[1 << 16];
                    while (!inf.finished()) {
                        int n = inf.inflate(buf);
                        if (n == 0 && inf.needsInput()) {
                            break;
                        }
                        out.write(buf, 0, n);
                    }
                    inf.end();
                    return out.toString(StandardCharsets.ISO_8859_1);
                }
            }
            return "";
        }
    }

    // ------------------------------------------------------------------ Fenster

    private static FDialog dialog() throws Exception {
        FDialog[] d = {null};
        until(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof FDialog f && f.isVisible()) {
                    d[0] = f;
                }
            }
            return d[0] != null;
        });
        return d[0];
    }

    private static void closeDialogs() throws Exception {
        ui(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof FDialog f && f.isVisible()) {
                    f.dispose();
                }
            }
        });
    }

    private static boolean gone(FDialog d) throws Exception {
        return until(() -> !d.isDisplayable());
    }

    private static void dialogs() throws Exception {
        TestTiff t = new TestTiff(400, 300, (x, y) -> 300 + 0.4 * x + 40 * Math.sin(y / 30.0));
        t.cellX = t.cellY = CELL;
        t.west = EAST;
        t.north = NORTH;
        t.write(dir.resolve("hoehen.tif"));
        open("hoehen");
        Layer dem = layer("hoehen");
        ui(() -> studio.layers.setActive(dem));

        // GeoTIFF: als COG, mit gemerkten Einstellungen
        GeoTiffDialog[] g = {null};
        ui(() -> g[0] = GeoTiffDialog.show(window.frame, studio, dem));
        Path cog = dir.resolve("hoehen_cog.tif");
        ui(() -> {
            g[0].choose(GeoTiffDialog.Format.COG, Compression.LZW, null, null, cog.toFile());
            g[0].getForm().getButton().doClick();
        });
        boolean closed = gone(g[0].getForm().dialog);
        String rules = Files.exists(cog) ? Cog.check(cog) : "fehlt";
        String values = Files.exists(cog) ? same(file("hoehen").toPath(), cog) : "fehlt";
        report("„Ebene als GeoTIFF“ schreibt ein COG im Hintergrund, meldet es und schließt", closed && rules.isEmpty() && values.isEmpty()
                && said.stream().anyMatch(x -> x.startsWith("COG gespeichert: hoehen_cog.tif")), closed + " " + rules + " " + values + " " + said);
        ui(() -> g[0] = GeoTiffDialog.show(window.frame, studio, dem));
        boolean remembered = g[0].settings().compression() == Compression.LZW && g[0].settings().cog();
        Path source = file("hoehen").toPath();
        String before = sha(source);
        ui(() -> {
            g[0].choose(null, null, null, null, source.toFile());
            g[0].getForm().getButton().doClick();
        });
        String refused = g[0].getForm().status.getText();
        report("Die Einstellungen bleiben gemerkt; die geöffnete Quelldatei lässt sich nicht überschreiben", remembered && refused.contains("ist als Ebene geöffnet")
                && sha(source).equals(before), remembered + " " + refused);
        closeDialogs();

        // Zuschnitt und Auswertung als GeoTIFF
        Layer cut = new Layer(dem.getSource(), 0, dem.getPaletteName(), null, List.of(new Crop(32632, new double[] {EAST + 500, NORTH - 500, EAST + 2500,
            NORTH - 500, EAST + 2500, NORTH - 2000, EAST + 500, NORTH - 2000}, true)));
        ui(() -> {
            studio.layers.add(cut, 0);
            studio.loader.load(cut);
        });
        settled();
        String explained = GeoTiffDialog.explain(cut);
        Path cutFile = dir.resolve("hoehen_ausschnitt.tif");
        try (RasterExport e = GeoTiffDialog.content(studio, cut)) {
            e.write(cutFile, Settings.cog(Compression.DEFLATE), () -> false, null);
        }
        String cutValues;
        try (GeoTiffFile f = GeoTiffFile.open(cutFile)) {
            cutValues = f.getWidth() == 200 && f.getHeight() == 150 && f.getCellType().gdalName().equals("Float32") ? "" : f.getWidth() + "×" + f.getHeight();
        }
        report("Ein Zuschnitt kommt mit allen Bändern und seinen Werten in die Datei: „" + explained + "“", cutValues.isEmpty()
                && explained.startsWith("Alle Bänder zugeschnitten"), cutValues);
        ui(() -> studio.layers.setActive(dem));
        run("analysis.slope");
        settled();
        Layer slope = studio.layers.getActive();
        report("Eine Auswertung wird mit ihren gerechneten Werten geschrieben: „" + GeoTiffDialog.explain(slope) + "“",
                GeoTiffDialog.explain(slope).equals("Die gerechneten Werte") && slope.getAnalysis() != null, slope);

        // Bild mit World-Datei
        ui(() -> studio.layers.setActive(dem));
        ImageDialog[] im = {null};
        ui(() -> im[0] = ImageDialog.show(window.frame, studio));
        Path png = dir.resolve("karte.png");
        ui(() -> {
            im[0].choose(ImageDialog.Area.ALL, ImageDialog.Kind.PNG, 800, png.toFile());
            im[0].getForm().getButton().doClick();
        });
        gone(im[0].getForm().dialog);
        boolean files = Files.exists(png) && Files.exists(dir.resolve("karte.pgw")) && Files.exists(dir.resolve("karte.png.aux.xml"));
        String aux = files ? Files.readString(dir.resolve("karte.png.aux.xml")) : "";
        double[] world = files ? Files.readAllLines(dir.resolve("karte.pgw")).stream().mapToDouble(Double::parseDouble).toArray() : new double[6];
        BufferedImage img = files ? ImageIO.read(png.toFile()) : null;
        report(say("„Karte als Bild“ schreibt PNG, World-Datei und System (%s), ein Bildpunkt misst %.3f m", aux.replaceAll("(?s).*<SRS>|</SRS>.*", ""),
                Math.hypot(world[0], world[1])), files && aux.contains("EPSG:32632") && img != null && img.getWidth() == 800
                && Math.abs(Math.hypot(world[0], world[1]) - 400 * CELL / 800 * 1.0) < 0.2, aux);

        // Höhenlinien
        ContourDialog[] cd = {null};
        ui(() -> cd[0] = ContourDialog.show(window.frame, studio, dem));
        Path lines = dir.resolve("linien.geojson");
        ui(() -> {
            cd[0].choose("20", 5, true, lines.toFile());
            cd[0].getForm().getButton().doClick();
        });
        gone(cd[0].getForm().dialog);
        String json = Files.exists(lines) ? Files.readString(lines) : "";
        int features = json.split("\"Feature\"", -1).length - 1;
        report(say("„Höhenlinien als GeoJSON“ schreibt %d Linien in Länge und Breite, ohne Feld crs", features), features > 10 && !json.contains("\"crs\"")
                && json.contains("\"zaehllinie\": true"), json.length());

        // Kartenblatt
        SheetDialog[] sd = {null};
        ui(() -> sd[0] = SheetDialog.show(window.frame, studio));
        Path pdf = dir.resolve("karte.pdf");
        ui(() -> sd[0].choose("Höhen", MapSheet.Size.A3, false, 25_000L, true, pdf.toFile()));
        boolean scaled = sd[0].getSheet() != null && sd[0].getSheet().getScale() == 25_000 && sd[0].getSheet().getWidth() == 297;
        ui(() -> sd[0].getForm().getButton().doClick());
        gone(sd[0].getForm().dialog);
        Pdf p = Files.exists(pdf) ? Pdf.read(pdf) : new Pdf();
        String drawn = p.problem.isEmpty() ? p.text() : "";
        int gridLines = drawn.split("1 1 1 RG", -1).length - 1; // die Gitterlinien sind weiß
        report(say("„Kartenblatt als PDF“: A3 hoch, 1 : 25.000, georeferenziert, %d weiße Gitterlinien", gridLines), scaled && p.problem.isEmpty()
                && p.objects.size() > 5 && p.objects.get(3).contains("/VP") && p.objects.get(3).contains("/MediaBox [ 0 0 841.8898 1190.5512 ]")
                && gridLines >= 4, p.problem + " " + p.objects.get(3));
    }

    private static void keys() throws Exception {
        Map<String, String> want = Map.of("export.geotiff", "ctrl T", "export.image", "ctrl shift W", "export.contours", "ctrl shift J",
                "export.sheet", "ctrl shift P", "export.measure", "ctrl shift Y");
        List<String> wrong = new ArrayList<>();
        for (var e : want.entrySet()) {
            var b = window.getCommands().finde(e.getKey());
            if (b == null || b.taste == null || !b.taste.toString().equals(e.getValue()) || !b.gruppe.equals("Datei/Exportieren")) {
                wrong.add(e.getKey() + " " + (b == null ? "fehlt" : b.taste + " " + b.gruppe));
            }
        }
        report("Fünf Befehle unter Datei › Exportieren, jeder mit eigener Taste", wrong.isEmpty(), wrong);
    }

    // ------------------------------------------------------------------ GDAL

    /** Schreibt die Rezepte neu und vergleicht mit den Dateien, die GDAL geprüft hat. */
    private static void gdal() throws Exception {
        Path csv = DATA.resolve("gdal.csv");
        if (!Files.exists(csv)) {
            report("Urteil von GDAL vorhanden", "test/daten/export/gdal.csv fehlt; siehe tools/pruefdaten_export.py");
            return;
        }
        Path mine = Files.createDirectories(dir.resolve("rezepte"));
        recipes(mine);
        screenRecipes(mine);
        Path theirs = Files.createDirectories(dir.resolve("geprueft"));
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(DATA.resolve("geprueft.zip")))) {
            for (ZipEntry e = zip.getNextEntry(); e != null; e = zip.getNextEntry()) {
                Files.copy(zip, theirs.resolve(e.getName()));
            }
        }
        Map<String, List<String>> groups = new TreeMap<>();
        Map<String, int[]> counts = new TreeMap<>();
        for (String line : Files.readAllLines(csv, StandardCharsets.UTF_8).stream().skip(1).toList()) {
            String[] t = line.split(";", 4);
            String name = t[0];
            String group = group(name);
            int[] c = counts.computeIfAbsent(group, k -> new int[3]);
            c[0]++;
            Path now = mine.resolve(name);
            String problem = "";
            if (!Files.exists(now)) {
                problem = "nicht neu geschrieben";
            } else if (sha(now).equals(t[1])) {
                c[1]++;
            } else if (Files.exists(theirs.resolve(name))) {
                problem = equivalent(theirs.resolve(name), now);
                c[2] += problem.isEmpty() ? 1 : 0;
            } else if (name.startsWith("k_")) {
                problem = same(READ.resolve(name.replaceFirst("^k_(gt|cog)_", "")), now);
                c[2] += problem.isEmpty() ? 1 : 0;
            } else {
                problem = "anders als die geprüfte Datei";
            }
            if (!t[2].equals("ok")) {
                problem += (problem.isEmpty() ? "" : "; ") + "GDAL: " + t[2];
            }
            if (!problem.isEmpty()) {
                groups.computeIfAbsent(group, k -> new ArrayList<>()).add(name + ": " + problem);
            }
        }
        for (var e : counts.entrySet()) {
            int[] c = e.getValue();
            List<String> wrong = groups.getOrDefault(e.getKey(), List.of());
            String how = c[2] == 0 ? "Byte für Byte die geprüften" : say("%d Byte für Byte, %d gleichwertig", c[1], c[2]);
            report(say("%s: %d Dateien, %s, GDAL findet nichts auszusetzen", e.getKey(), c[0], how), wrong.isEmpty(), wrong);
        }
    }

    private static String group(String name) {
        if (name.startsWith("t_")) {
            return "Alle Zahlentypen × Kompressionen × Aufbauten";
        }
        if (name.startsWith("k_")) {
            return "Kopien der Lesedateien aus Phase 1";
        }
        if (name.startsWith("ab_")) {
            return "Zuschnitt, Umprojektion, Auswertung";
        }
        if (name.startsWith("hl_") || name.startsWith("messung_")) {
            return "Höhenlinien und Messungen als GeoJSON";
        }
        if (name.startsWith("karte") || name.startsWith("blatt")) {
            return "Bild mit World-Datei und Kartenblatt";
        }
        return "Farbbild, Farbtabelle, BigTIFF, gedreht, Süden oben, eigene Systeme";
    }

    /**
     * Gleich, auch wenn die Bytes es nicht sind (ein anderes zlib oder JDK packt und zeichnet etwas anders): TIFF nach dem eigenen
     * Leser, Bilder nach den Bildpunkten mit kleiner Toleranz, PDF nach Aufbau, Lage und Text, GeoJSON nach Aufbau und Zahlen bis
     * auf die letzte geschriebene Stelle.
     */
    private static String equivalent(Path a, Path b) throws Exception {
        String n = a.getFileName().toString();
        if (n.endsWith(".tif")) {
            return same(a, b);
        }
        if (n.endsWith(".png") || n.endsWith(".jpg")) {
            BufferedImage x = ImageIO.read(a.toFile());
            BufferedImage y = ImageIO.read(b.toFile());
            if (x.getWidth() != y.getWidth() || x.getHeight() != y.getHeight()) {
                return "andere Größe " + y.getWidth() + " × " + y.getHeight();
            }
            boolean jpeg = n.endsWith(".jpg");
            long sum = 0;
            long far = 0;
            for (int r = 0; r < x.getHeight(); r++) {
                for (int c = 0; c < x.getWidth(); c++) {
                    int p = x.getRGB(c, r);
                    int q = y.getRGB(c, r);
                    int worst = 0;
                    for (int shift = 0; shift < 32; shift += 8) {
                        int d = Math.abs((p >>> shift & 0xFF) - (q >>> shift & 0xFF));
                        sum += d;
                        worst = Math.max(worst, d);
                    }
                    far += worst > (jpeg ? 16 : 8) ? 1 : 0;
                }
            }
            double cells = (double) x.getWidth() * x.getHeight();
            double mean = sum / cells / 4;
            return mean <= (jpeg ? 2 : 1) && far <= cells * (jpeg ? 0.02 : 0.01) ? "" : say("Bildpunkte im Mittel %.2f daneben, %d weit", mean, far);
        }
        if (n.endsWith(".pdf")) {
            Pdf x = Pdf.read(a);
            Pdf y = Pdf.read(b);
            if (!y.problem.isEmpty()) {
                return y.problem;
            }
            Map<Integer, String> px = new TreeMap<>();
            Map<Integer, String> py = new TreeMap<>();
            x.objects.forEach((k, v) -> px.put(k, v.replaceAll("/Length \\d+", "")));
            y.objects.forEach((k, v) -> py.put(k, v.replaceAll("/Length \\d+", "")));
            return px.equals(py) && x.text().equals(y.text()) ? "" : "anderer Inhalt";
        }
        if (n.endsWith(".geojson")) {
            return sameJson(Files.readString(a), Files.readString(b));
        }
        return "anders";
    }

    /** Derselbe Text bis auf die Zahlen; jede Zahl höchstens eine Einheit ihrer letzten Stelle daneben. */
    private static String sameJson(String x, String y) {
        Pattern number = Pattern.compile("-?\\d+(\\.\\d+)?([eE][-+]?\\d+)?");
        if (!number.matcher(x).replaceAll("#").equals(number.matcher(y).replaceAll("#"))) {
            return "anderer Aufbau";
        }
        Matcher m = number.matcher(x);
        Matcher k = number.matcher(y);
        while (m.find() && k.find()) {
            String t = m.group();
            int dot = t.indexOf('.');
            double unit = Math.pow(10, -(dot < 0 || t.contains("e") || t.contains("E") ? 0 : t.length() - dot - 1));
            double d = Math.abs(Double.parseDouble(t) - Double.parseDouble(k.group()));
            if (d > unit * 1.01 && d > Math.abs(Double.parseDouble(t)) * 1e-12) {
                return "Zahl " + t + " / " + k.group();
            }
        }
        return "";
    }

    static String sha(Path f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(f)) {
            byte[] buf = new byte[1 << 16];
            for (int n = in.read(buf); n > 0; n = in.read(buf)) {
                md.update(buf, 0, n);
            }
        }
        return HexFormat.of().formatHex(md.digest());
    }
}
