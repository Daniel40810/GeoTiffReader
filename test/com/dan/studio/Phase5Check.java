package com.dan.studio;

import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Random;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.f3dterrain.TestTiff;
import com.dan.layer.Colouring;
import com.dan.layer.Layer;
import com.dan.layer.LayerStack;
import com.dan.layer.Palettes;
import com.dan.layer.Prober.Probe;
import com.dan.layer.SceneFrame;
import com.dan.layer.Stage.ViewState;
import com.dan.layer.Style;
import com.dan.map.Decoration;
import com.dan.map.MapRenderer;

/**
 * Prüflauf der Phase 5 (Kartenansicht), in NetBeans mit Umschalt+F6. Dauert je
 * nach Rechner 30 bis 60 Sekunden.
 * <p>
 * Bedient das echte Programm ({@link Bench}). Alle Raster entstehen aus
 * Formeln, deshalb ist für jeden Bildpunkt bekannt, welche Farbe er haben muss:
 * beim Höhenraster, beim Luftbild und bei der Satellitenszene, in der Karte und
 * auf dem Gelände.
 */
public final class Phase5Check extends Bench {

    private static final double EAST = 560_000;
    private static final double NORTH = 5_930_000;
    private static final int W = 400;
    private static final int H = 300;
    private static final double CELL = 20;
    private static final String GREY = Palettes.GREY_NAME;
    private static final Crs UTM = CrsRegistry.find(25832);

    private Phase5Check() { }

    public static void main(String[] args) throws Exception {
        run("Phase5Check", () -> {
            write();
            launch();
            ui(() -> {
                for (StudioSettings.Extra e : StudioSettings.Extra.values()) {
                    studio.settings.setShown(e, false);
                }
                studio.canvas.setShowOverlay(false);
            });
            System.out.println("Farben, jeder Bildpunkt gegen die Formel");
            pictures();
            satellite();
            heights();
            classes();
            System.out.println("\nLage und Maßstab");
            place();
            scale();
            cells();
            System.out.println("\nKarte und Gelände");
            above();
            draped();
            coupled();
            modes();
            System.out.println("\nProjekt");
            project();
            System.out.println("\nFremde und große Dateien, Dauerlauf");
            foreign();
            large();
            endurance();
        });
    }

    // ------------------------------------------------------------------ Testdateien

    private static int red(int x, int y) { return x * 7 + y * 3 & 0xFF; }

    private static int green(int x, int y) { return (x ^ y) & 0xFF; }

    private static int blue(int x, int y) { return x * y / 7 & 0xFF; }

    /** Deckkraft: links durchsichtig, rechts deckend, dazwischen ein Übergang. */
    private static int cover(int x) { return Math.max(0, Math.min(255, 2 * x - 200)); }

    private static int table(int i) { return (i * 37 & 0xFF) << 16 | (i * 91 & 0xFF) << 8 | 255 - i; }

    /** Landbedeckung: Felder zu 25 Zellen mit Kennzahlen, die nicht lückenlos sind. */
    private static int kind(int x, int y) { return new int[] {11, 21, 42, 43, 81, 95}[(x / 25 * 5 + y / 25 * 3) % 6]; }

    private static double height(double e, double n) {
        double x = (e - EAST) / 1000;
        double y = (n - NORTH) / 1000;
        return 420 + 18 * x - 11 * y + 60 * Math.sin(x * 0.9) * Math.cos(y * 0.7);
    }

    private static double heightOf(int x, int y) { return height(EAST + (x + 0.5) * CELL, NORTH - (y + 0.5) * CELL); }

    /** Sechs Bänder einer Satellitenszene in der Reihenfolge, in der Sentinel-2 sie zählt. */
    private static double reflectance(int band, int x, int y) {
        return 300 + 400 * band + (900 + 250 * band) * (1 + Math.sin(x * 0.031 * (band + 1)) * Math.cos(y * 0.023 * (6 - band)));
    }

    private static TestTiff at(TestTiff t) {
        t.cellX = t.cellY = CELL;
        t.west = EAST;
        t.north = NORTH;
        return t;
    }

    private static void write() throws IOException {
        TestTiff.Bands rgb = (b, x, y) -> b == 0 ? red(x, y) : b == 1 ? green(x, y) : b == 2 ? blue(x, y) : cover(x);
        for (int bands = 3; bands <= 4; bands++) {
            TestTiff t = at(new TestTiff(W, H, bands, rgb));
            t.type = TestTiff.Type.BYTE;
            t.photometric = 2;
            t.alpha = bands == 4;
            t.write(dir.resolve(bands == 3 ? "luftbild.tif" : "luftbild mit rand.tif"));
        }
        TestTiff palette = at(new TestTiff(W, H, (x, y) -> kind(x, y)));
        palette.type = TestTiff.Type.BYTE;
        palette.photometric = 3;
        palette.colours = new int[256];
        Arrays.setAll(palette.colours, Phase5Check::table);
        palette.write(dir.resolve("landbedeckung.tif"));
        for (int p = 0; p < 2; p++) {
            TestTiff grey = at(new TestTiff(W, H, Phase5Check::red));
            grey.type = TestTiff.Type.BYTE;
            grey.photometric = p;
            grey.write(dir.resolve(p == 0 ? "negativ.tif" : "grau.tif"));
        }
        TestTiff scene = at(new TestTiff(W, H, 6, Phase5Check::reflectance));
        scene.type = TestTiff.Type.UINT16;
        scene.names = new String[] {"B02", "B03", "B04", "B05", "B08", "B11"};
        scene.write(dir.resolve("szene.tif"));
        at(new TestTiff(W, H, Phase5Check::heightOf)).write(dir.resolve("hoehen.tif"));
        at(new TestTiff(W, H, (x, y) -> 3 * x - 2 * y)).write(dir.resolve("ebene.tif"));

        // Dieselben Höhen in anderen Koordinatensystemen
        for (int epsg : new int[] {4326, 3857}) {
            Crs crs = CrsRegistry.find(epsg);
            double[] a = crs.fromLonLat(UTM.toLonLat(EAST, NORTH)[0], UTM.toLonLat(EAST, NORTH)[1]);
            double[] b = crs.fromLonLat(UTM.toLonLat(EAST + W * CELL, NORTH - H * CELL)[0], UTM.toLonLat(EAST + W * CELL, NORTH - H * CELL)[1]);
            double dx = (b[0] - a[0]) / W;
            double dy = (a[1] - b[1]) / H;
            TestTiff t = new TestTiff(W, H, (x, y) -> {
                double[] p = crs.toLonLat(a[0] + (x + 0.5) * dx, a[1] - (y + 0.5) * dy);
                double[] q = UTM.fromLonLat(p[0], p[1]);
                return height(q[0], q[1]);
            });
            t.epsg = epsg;
            t.cellX = dx;
            t.cellY = dy;
            t.west = a[0];
            t.north = a[1];
            t.write(dir.resolve("hoehen " + epsg + ".tif"));
        }
    }

    // ------------------------------------------------------------------ Vergleichen

    private interface Expected {
        /** Farbe der Zelle, {@code 0xAARRGGBB}. */
        int at(int x, int y);
    }

    /** Öffnet nur diese Dateien, die letzte liegt oben. */
    private static void only(String... names) throws Exception {
        run("project.new");
        for (String n : names) {
            open(n);
        }
        light(false);
    }

    private static void light(boolean on) throws Exception {
        ui(() -> studio.stage.setLight(on, 315, 45));
        settled();
    }

    private static Layer top() { return studio.layers.getVisible().get(0); }

    private static void style(Layer l, Style s) throws Exception {
        ui(() -> studio.loader.setStyle(l, s));
        settled();
    }

    /** Die Karte, ein Bildpunkt je Zelle der obersten Ebene. */
    private static BufferedImage map() throws IOException {
        SceneFrame f = studio.stage.getFrame();
        SceneFrame.Placement place = f.place(top().getRaster().getMetadata().getLocation());
        double[] p = new double[2];
        double[] q = new double[2];
        place.model(0, 0, p);
        place.model(W, 0, q);
        MapRenderer.Light light = studio.stage.isLight() ? new MapRenderer.Light(studio.stage.getAzimuth(), studio.stage.getAltitude()) : null;
        return MapRenderer.render(new MapRenderer.Region(p[0], p[1], (q[0] - p[0]) / W, W, H), MapRenderer.items(studio.stage), light, () -> false);
    }

    private static int apart(int p, int q) {
        int d = 0;
        for (int s = 0; s < 32; s += 8) {
            d = Math.max(d, Math.abs((p >> s & 0xFF) - (q >> s & 0xFF)));
        }
        return d;
    }

    /** Größter Unterschied einer Farbe, in Stufen von 255; der äußerste Rand bleibt außen vor. */
    private static String compare(BufferedImage image, Expected e, int allowed) {
        int worst = 0;
        String where = "";
        for (int y = 1; y < H - 1; y++) {
            for (int x = 1; x < W - 1; x++) {
                int d = apart(image.getRGB(x, y), e.at(x, y));
                if (d > worst) {
                    worst = d;
                    where = String.format("bei %d, %d um %d Stufen: %08X statt %08X", x, y, d, image.getRGB(x, y), e.at(x, y));
                }
            }
        }
        return worst <= allowed ? "" : where;
    }

    private static int grey(double v) {
        int g = (int) Math.max(0, Math.min(255, Math.round(v)));
        return 0xFF << 24 | g << 16 | g << 8 | g;
    }

    private static int rgb(int r, int g, int b) { return 0xFF << 24 | r << 16 | g << 8 | b; }

    /** Wert, unter dem dieser Anteil aller Zellen liegt. */
    private static double percentile(TestTiff.Cells c, double percent) {
        double[] v = new double[W * H];
        for (int i = 0; i < v.length; i++) {
            v[i] = c.at(i % W, i / W);
        }
        Arrays.sort(v);
        return v[(int) Math.round(percent / 100 * (v.length - 1))];
    }

    // ------------------------------------------------------------------ Farben

    private static void pictures() throws Exception {
        only("luftbild");
        report("Luftbild: jede der 120 000 Zellen hat genau ihre Farbe", compare(map(), (x, y) -> rgb(red(x, y), green(x, y), blue(x, y)), 0));
        only("luftbild mit rand");
        BufferedImage m = map();
        report("Sein Rand ist so durchsichtig, wie die Datei es sagt",
                compare(m, (x, y) -> m.getRGB(x, y) & 0xFFFFFF | cover(x) << 24, 1));
        only("grau", "luftbild mit rand");
        report("Durch ihn scheint die Ebene darunter, im richtigen Verhältnis gemischt", compare(map(), (x, y) -> {
            double a = cover(x) / 255.0;
            int u = red(x, y);
            return rgb((int) Math.round(a * red(x, y) + (1 - a) * u), (int) Math.round(a * green(x, y) + (1 - a) * u), (int) Math.round(a * blue(x, y) + (1 - a) * u));
        }, 2));
        only("landbedeckung");
        report("Landbedeckung: die Farbtabelle der Datei gilt", compare(map(), (x, y) -> 0xFF << 24 | table(kind(x, y)), 0));
        only("grau");
        report("Graustufenbild: Helligkeit gleich Wert", compare(map(), (x, y) -> grey(red(x, y)), 0));
        only("negativ");
        report("Steht 0 für Weiß, ist es umgekehrt", compare(map(), (x, y) -> grey(255 - red(x, y)), 0));
        only("luftbild");
        style(top(), top().getStyle().withBands(2, 0, 1));
        report("Vertauschte Bänder vertauschen die Farben", compare(map(), (x, y) -> rgb(blue(x, y), red(x, y), green(x, y)), 0));
    }

    private static void satellite() throws Exception {
        only("szene");
        Style s = top().getStyle();
        report("Satellitenszene: B04, B03 und B02 werden von selbst Rot, Grün und Blau", s.mode() == Style.Mode.PICTURE && Arrays.equals(s.bands(), new int[] {2, 1, 0}), s);
        for (int[] bands : new int[][] {{2, 1, 0}, {4, 2, 1}}) {
            style(top(), s.withBands(bands[0], bands[1], bands[2]));
            double[][] ends = new double[3][];
            for (int i = 0; i < 3; i++) {
                int b = bands[i];
                TestTiff.Cells one = (x, y) -> Math.round(reflectance(b, x, y));
                ends[i] = new double[] {percentile(one, 2), percentile(one, 98)};
            }
            report(bands[0] == 2 ? "Gespreizt wird jedes Band für sich vom 2. bis zum 98. Hundertstel" : "Ebenso mit Infrarot, Rot und Grün als Falschfarben", compare(map(), (x, y) -> {
                int c = 0xFF;
                for (int i = 0; i < 3; i++) {
                    double v = (Math.round(reflectance(bands[i], x, y)) - ends[i][0]) / (ends[i][1] - ends[i][0]);
                    c = c << 8 | (int) Math.round(255 * Math.max(0, Math.min(1, v)));
                }
                return c;
            }, 2));
        }
    }

    private static void heights() throws Exception {
        only("hoehen");
        Layer l = top();
        ui(() -> studio.loader.setPalette(l, GREY));
        TestTiff.Cells c = (x, y) -> (float) heightOf(x, y);
        double low = percentile(c, 0);
        double high = percentile(c, 100);
        Style s = l.getStyle();
        style(l, s.withStretch(Style.Stretch.FULL));
        report("Höhenraster: die Farbe läuft gleichmäßig vom kleinsten zum größten Wert", compare(map(), (x, y) -> grey(255 * (c.at(x, y) - low) / (high - low)), 1));
        style(l, s.withRange(350, 450));
        report("Von Hand auf 350 bis 450 begrenzt", compare(map(), (x, y) -> grey(255 * (c.at(x, y) - 350) / 100), 1));
        style(l, s.withRange(350, 450).withReversed(true));
        report("Und umgekehrt", compare(map(), (x, y) -> grey(255 - 255 * (c.at(x, y) - 350) / 100), 1));
        style(l, s.withRange(350, 450).withOpacity(0.5f));
        report("Halb deckend", compare(map(), (x, y) -> grey(255 * (c.at(x, y) - 350) / 100) & 0xFFFFFF | 128 << 24, 2));

        // Eine schiefe Ebene hat überall dieselbe, bekannte Helligkeit
        only("ebene");
        Layer plane = top();
        ui(() -> {
            studio.stage.setLight(true, 70, 30);
            studio.stage.setExaggeration(2);
        });
        style(plane, plane.getStyle().withMode(Style.Mode.CLASSES).withDivision(Style.Division.EQUAL).withClasses(2));
        double zx = 2 * 3 / CELL;
        double zy = 2 * 2 / CELL;
        double a = Math.toRadians(70);
        double h = Math.toRadians(30);
        double lit = 0.35 + 0.65 * Math.max(0, (-zx * Math.cos(h) * Math.sin(a) - zy * Math.cos(h) * Math.cos(a) + Math.sin(h)) / Math.sqrt(zx * zx + zy * zy + 1));
        List<Colouring.Step> steps = studio.stage.getColouring(plane).getSteps();
        BufferedImage m = map();
        int off = 0;
        for (int[] p : new int[][] {{20, 280}, {380, 20}}) {
            int full = steps.get(p[0] < 200 ? 0 : 1).rgb();
            for (int k = 0; k < 24; k += 8) {
                off = Math.max(off, (int) Math.abs((m.getRGB(p[0], p[1]) >> k & 0xFF) - (full >> k & 0xFF) * lit));
            }
        }
        report(String.format(Locale.GERMANY, "Schattierung: eine schiefe Ebene, zweifach überhöht, ist auf %.0f %% abgedunkelt", lit * 100), off <= 2, off + " Stufen daneben");
        ui(() -> {
            studio.stage.setExaggeration(1);
        });
    }

    private static void classes() throws Exception {
        only("hoehen");
        Layer l = top();
        Style s = l.getStyle().withMode(Style.Mode.CLASSES).withStretch(Style.Stretch.FULL);
        TestTiff.Cells c = (x, y) -> (float) heightOf(x, y);
        for (Style.Division d : new Style.Division[] {Style.Division.ROUND, Style.Division.EQUAL, Style.Division.COUNT}) {
            style(l, s.withDivision(d).withClasses(6));
            List<Colouring.Step> steps = studio.stage.getColouring(l).getSteps();
            int[] count = new int[steps.size()];
            String p = compare(map(), (x, y) -> {
                int i = 0;
                while (i < steps.size() - 1 && c.at(x, y) >= steps.get(i + 1).low()) {
                    i++;
                }
                count[i]++;
                return steps.get(i).rgb();
            }, 0);
            boolean good = steps.size() > 2 && steps.size() <= 6 && steps.get(0).low() <= percentile(c, 0) && steps.get(steps.size() - 1).high() >= percentile(c, 100);
            for (int i = 0; i < steps.size(); i++) {
                double width = steps.get(i).high() - steps.get(i).low();
                good &= i == 0 || steps.get(i).low() == steps.get(i - 1).high();
                good &= switch (d) {
                    case ROUND -> width == steps.get(0).high() - steps.get(0).low() && steps.get(i).low() % 5 == 0;
                    case EQUAL -> Math.abs(width - (percentile(c, 100) - percentile(c, 0)) / 6) < 0.01;
                    default -> Math.abs(count[i] / (double) ((W - 2) * (H - 2)) - 1 / 6.0) < 0.01;
                };
            }
            report("Klassen, " + d + ": Grenzen stimmen mit der Legende und jede Zelle liegt in ihrer Klasse", p.isEmpty() && good, p + " " + steps + " " + Arrays.toString(count));
        }
        only("landbedeckung");
        style(top(), top().getStyle().withMode(Style.Mode.CLASSES).withDivision(Style.Division.VALUES));
        List<Colouring.Step> steps = studio.stage.getColouring(top()).getSteps();
        report("Klassen, einzelne Werte: jede der sechs Kennzahlen hat ihre eigene Farbe",
                steps.size() == 6 && steps.stream().mapToInt(Colouring.Step::rgb).distinct().count() == 6
                        ? compare(map(), (x, y) -> steps.stream().filter(e -> e.low() == kind(x, y)).findFirst().orElseThrow().rgb(), 0) : steps.toString());
    }

    // ------------------------------------------------------------------ Lage

    /** Bild der Karte, so wie sie im Fenster steht. */
    private static BufferedImage shown(java.awt.Component c) throws Exception {
        settled();
        BufferedImage image = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        ui(() -> {
            Graphics2D g = image.createGraphics();
            c.paint(g);
            g.dispose();
        });
        return image;
    }

    /** Stelle in UTM zu einem Bildpunkt der Karte, ohne die Ebenen zu fragen. */
    private static double[] utm(double x, double y) {
        double[] m = studio.map.toModel(x, y);
        SceneFrame f = studio.stage.getFrame();
        double[] p = f.toMap(m[0], m[1]);
        double[] lonLat = f.getReference().getCrs().toLonLat(p[0], p[1]);
        return UTM.fromLonLat(lonLat[0], lonLat[1]);
    }

    private static void place() throws Exception {
        for (String[] t : new String[][] {{"hoehen", "hoehen 4326"}, {"hoehen 4326", "hoehen 3857"}, {"hoehen 3857", "hoehen"}}) {
            only(t);
            Layer l = top();
            ui(() -> studio.loader.setPalette(l, GREY));
            style(l, l.getStyle().withRange(350, 450));
            ui(() -> {
                studio.zoomIn();
                studio.zoomIn();
            });
            BufferedImage image = shown(studio.map);
            Random r = new Random(5);
            double worst = 0;
            double colour = 0;
            int hits = 0;
            for (int i = 0; i < 2000 && hits < 200; i++) {
                int x = r.nextInt(image.getWidth());
                int y = r.nextInt(image.getHeight());
                Probe p = under(studio.map, x, y);
                if (p == null || p.top().layer() != l || p.top().column() < 1 || p.top().row() < 1 || p.top().column() > W - 2 || p.top().row() > H - 2) {
                    continue;
                }
                hits++;
                double[] u = utm(x + 0.5, y + 0.5);
                double v = height(u[0], u[1]);
                worst = Math.max(worst, Math.abs(p.top().value() - v));
                colour = Math.max(colour, apart(image.getRGB(x, y), grey(255 * (v - 350) / 100)));
            }
            report(String.format(Locale.GERMANY, "%s über %s: Farbe und Wert stimmen an %d Stellen mit dem Ort überein (höchstens %.0f Stufen, %.2f m)",
                    system(l), system(studio.stage.getReference()), hits, colour, worst), hits == 200 && colour <= 2 && worst < 0.8, "zu ungenau");
        }
    }

    private static String system(Layer l) {
        return "EPSG:" + l.getRaster().getMetadata().getLocation().getCrs().getCode();
    }

    private static void scale() throws Exception {
        double worst = 0;
        for (String f : new String[] {"hoehen", "hoehen 4326", "hoehen 3857"}) {
            only(f);
            int y = studio.map.getHeight() / 2;
            double[] p = utm(studio.map.getWidth() / 2.0 - 200, y);
            double[] q = utm(studio.map.getWidth() / 2.0 + 200, y);
            worst = Math.max(worst, Math.abs(Math.hypot(p[0] - q[0], p[1] - q[1]) / (400 * studio.map.getMetresPerPixel()) - 1));
        }
        report(String.format(Locale.GERMANY, "Die Karte rechnet in Metern am Boden, auch aus Grad und Web-Mercator (Abweichung %.2f %%)", worst * 100), worst < 0.003, "zu ungenau");

        Random r = new Random(3);
        String problem = "";
        Font font = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
        for (int i = 0; i < 300 && problem.isEmpty(); i++) {
            double metres = Math.pow(10, r.nextDouble() * 9 - 4);
            BufferedImage image = new BufferedImage(1000, 60, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = image.createGraphics();
            Decoration.scaleBar(g, new Dimension(1000, 60), metres, true, font);
            g.dispose();
            int from = -1;
            int to = -1;
            for (int x = 0; x < 1000; x++) {
                if ((image.getRGB(x, 60 - 12 - 40 + 24) & 0xFF) > 180) {
                    from = from < 0 ? x : from;
                    to = x + 1;
                }
            }
            double length = (to - from) * metres;
            double power = Math.pow(10, Math.floor(Math.log10(length * 1.01)));
            double nearest = Arrays.stream(new double[] {1, 2, 5, 10}).map(f -> f * power).boxed().min((p, q) -> Double.compare(Math.abs(p - length), Math.abs(q - length))).orElseThrow();
            if (from < 0 || Math.abs(length - nearest) > 0.51 * metres || to - from > 200 || to - from < 75) {
                problem = (to - from) + " Bildpunkte zu " + metres + " m";
            }
        }
        report("Der Maßstabsbalken ist bei 300 Vergrößerungen auf den Bildpunkt genau 1, 2 oder 5 mal eine Zehnerpotenz lang", problem);
    }

    private static void cells() throws Exception {
        only("luftbild");
        double step = CELL / 40;
        ui(() -> {
            double[] m = new double[2];
            studio.stage.getFrame().place(top().getRaster().getMetadata().getLocation()).model(123.5, 87.5, m);
            studio.map.look(m[0], m[1], step);
        });
        BufferedImage image = shown(studio.map);
        int cx = image.getWidth() / 2;
        int cy = image.getHeight() / 2;
        String problem = "";
        for (int dy = -3; dy <= 3; dy++) {
            for (int dx = -3; dx <= 3; dx++) {
                int e = rgb(red(123 + dx, 87 + dy), green(123 + dx, 87 + dy), blue(123 + dx, 87 + dy));
                for (int[] c : new int[][] {{-17, -17}, {16, -17}, {-17, 16}, {16, 16}}) {
                    int got = image.getRGB(cx + 40 * dx + c[0], cy + 40 * dy + c[1]);
                    problem = apart(got, e) <= 1 ? problem : String.format("Zelle %d, %d: %08X statt %08X", 123 + dx, 87 + dy, got, e);
                }
            }
        }
        report("Ganz nah heran ist jede Zelle eine Fläche in ihrer Farbe", problem);
    }

    // ------------------------------------------------------------------ Karte und Gelände

    /** Beide Ansichten mit demselben Blick senkrecht von oben, Bildpunkt für Bildpunkt. */
    private static double[] difference() throws Exception {
        run("view.top");
        settled();
        ui(() -> {
            studio.canvas.setYaw(0);
            double[] c = studio.map.getCentre();
            studio.map.look(c[0], c[1], studio.map.getMetresPerPixel() * 0.8);
            c = studio.map.getCentre();
            studio.canvas.look(c[0], c[1], studio.map.getMetresPerPixel());
        });
        BufferedImage p = shown(studio.map);
        BufferedImage q = shown(studio.canvas);
        double sum = 0;
        int worst = 0;
        int n = 0;
        for (int y = 40; y < Math.min(p.getHeight(), q.getHeight()) - 40; y++) {
            for (int x = 40; x < p.getWidth() - 40; x++) {
                double[] u = utm(x + 0.5, y + 0.5);
                int qx = x - p.getWidth() / 2 + q.getWidth() / 2;
                if (u[0] > EAST + 3 * CELL && u[1] < NORTH - 3 * CELL && u[0] < EAST + (W - 3) * CELL && u[1] > NORTH - (H - 3) * CELL && qx >= 0 && qx < q.getWidth()) {
                    int d = apart(p.getRGB(x, y) | 0xFF << 24, q.getRGB(qx, y) | 0xFF << 24);
                    sum += d;
                    worst = Math.max(worst, d);
                    n++;
                }
            }
        }
        return new double[] {sum / n, worst, n};
    }

    private static void above() throws Exception {
        only("hoehen");
        double[] d = difference();
        report(String.format(Locale.GERMANY, "Von oben zeigt das Gelände dasselbe wie die Karte (im Mittel %.2f Stufen Unterschied)", d[0]), d[0] < 1.5 && d[2] > 50_000, Arrays.toString(d));
        light(true);
        d = difference();
        report(String.format(Locale.GERMANY, "Ebenso mit Schattierung (%.2f Stufen)", d[0]), d[0] < 3, Arrays.toString(d));
        only("hoehen 4326", "hoehen");
        d = difference();
        report(String.format(Locale.GERMANY, "Ebenso, wenn eine andere Datei das Maß vorgibt (%.2f Stufen)", d[0]), d[0] < 1.5, Arrays.toString(d));
    }

    private static void draped() throws Exception {
        // Ein Bild ohne harte Kanten, damit ein halber Bildpunkt Versatz nicht stört
        TestTiff soft = new TestTiff(800, 600, 3, (b, x, y) -> 128 + 120 * Math.sin((x * (b + 1) + y * (3 - b)) * 0.02));
        at(soft).cellX = CELL / 2;
        soft.cellY = CELL / 2;
        soft.type = TestTiff.Type.BYTE;
        soft.photometric = 2;
        soft.write(dir.resolve("weich.tif"));
        only("hoehen", "weich");
        report("Ein Luftbild verdrängt die Höhen nicht, es liegt darauf", studio.layers.getVisible().size() == 2 && studio.canvas.getScene().getParts().size() == 1
                && studio.canvas.getScene().getParts().get(0).layer() == layer("hoehen") && studio.canvas.getScene().isDraped(), names(studio.layers.getVisible()));
        double[] d = difference();
        report(String.format(Locale.GERMANY, "Es liegt an derselben Stelle wie auf der Karte (im Mittel %.2f Stufen Unterschied)", d[0]), d[0] < 2.5, Arrays.toString(d));
        only("weich");
        d = difference();
        report(String.format(Locale.GERMANY, "Ohne Höhen liegt es eben da (%.2f Stufen)", d[0]), d[0] < 2.5, Arrays.toString(d));
        only("hoehen", "szene");
        d = difference();
        report(String.format(Locale.GERMANY, "Ebenso die Satellitenszene auf dem Gelände (%.2f Stufen)", d[0]), d[0] < 4, Arrays.toString(d));
        Probe p = under(studio.map, studio.map.getWidth() / 2, studio.map.getHeight() / 2);
        double[] u = utm(studio.map.getWidth() / 2 + 0.5, studio.map.getHeight() / 2 + 0.5);
        report("Unter der Maus stehen die Werte der drei Bänder und die Höhe darunter", p != null && p.top().colours() != null && p.height() != null
                && p.top().colours()[0] == Math.round(reflectance(2, p.top().column(), p.top().row())) && Math.abs(p.height().value() - height(u[0], u[1])) < 0.8, p);
    }

    /** Wie weit die Mitten der beiden Ansichten auseinanderliegen, in Bildpunkten, und das Verhältnis ihrer Maßstäbe. */
    private static double[] gap() {
        double[] p = studio.map.getCentre();
        double[] q = studio.canvas.getCentre();
        double step = studio.map.getMetresPerPixel() * studio.stage.getFrame().getUnitsPerMetre();
        return new double[] {Math.hypot(p[0] - q[0], p[1] - q[1]) / step, studio.map.getMetresPerPixel() / studio.canvas.getMetresPerPixel()};
    }

    private static void coupled() throws Exception {
        only("hoehen", "weich");
        run("view.oblique");
        settled();
        Random r = new Random(12);
        double far = 0;
        double zoom = 0;
        for (int i = 0; i < 60; i++) {
            int what = r.nextInt(5);
            int a = r.nextInt(81) - 40;
            int b = r.nextInt(81) - 40;
            ui(() -> {
                switch (what) {
                    case 0 -> studio.map.pan(a, b);
                    case 1 -> studio.map.dispatchEvent(new MouseWheelEvent(studio.map, MouseWheelEvent.MOUSE_WHEEL, 0, 0, 200 + a, 200 + b, 0, false,
                            MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, a > 10 ? 1 : -1));
                    case 2 -> studio.canvas.pan(a, b);
                    case 3 -> studio.canvas.zoom(1 + a / 100f);
                    default -> studio.canvas.rotate(a, b / 4f);
                }
            });
            settled();
            double[] g = gap();
            far = Math.max(far, g[0]);
            zoom = Math.max(zoom, Math.abs(g[1] - 1));
        }
        report(String.format(Locale.GERMANY, "Nach 60 Bewegungen mal hier, mal dort zeigen beide dieselbe Stelle gleich groß (höchstens %.1f Bildpunkte auseinander)", far),
                far < 2 && zoom < 0.01, far + " Bildpunkte, Maßstab " + zoom);

        run("view.fit");
        run("mode.map");
        ui(() -> studio.show(layer("hoehen"), EAST + 100.5 * CELL, NORTH - 200.5 * CELL));
        run("mode.both");
        settled();
        double[] p = studio.map.getMarker();
        double[] q = studio.canvas.getMarker();
        boolean marked = p != null && q != null && Math.hypot(p[0] - q[0], p[1] - q[1]) < 1e-6 && Math.abs(q[2] - heightOf(100, 200)) < 2;
        run("mode.terrain");
        run("mode.map");
        report("Eine markierte Stelle ist in beiden Ansichten markiert, auch nach dem Umschalten", marked && studio.map.hasMarker(), Arrays.toString(p) + " " + Arrays.toString(q));
        run("mode.both");
        settled();
        ui(() -> {
            for (int i = 0; i < 80; i++) {
                studio.zoomIn();
            }
        });
        settled();
        double pixels = CELL / 2 / studio.map.getMetresPerPixel();
        double[] g = gap();
        report(String.format(Locale.GERMANY, "Ganz nah heran ist eine Zelle des Luftbilds %.0f Bildpunkte groß, in beiden Ansichten", pixels),
                Math.abs(pixels - 160) < 1 && g[0] < 2 && Math.abs(g[1] - 1) < 0.01, Arrays.toString(g));
        ui(() -> {
            for (int i = 0; i < 160; i++) {
                studio.canvas.zoomOut();
            }
        });
        settled();
        double size = W * CELL / studio.map.getMetresPerPixel();
        g = gap();
        report(String.format(Locale.GERMANY, "Ganz weit weg bleibt das Raster als Fleck von %.0f Bildpunkten zu sehen, in beiden Ansichten", size),
                Math.abs(size - 24) < 1 && g[0] < 2 && Math.abs(g[1] - 1) < 0.01, Arrays.toString(g));
    }

    private static void modes() throws Exception {
        run("view.fit");
        ui(() -> {
            studio.map.look(20, -10, studio.map.getMetresPerPixel() / 3);
            studio.canvas.look(20, -10, studio.map.getMetresPerPixel());
            studio.canvas.setYaw(140);
        });
        settled();
        double[] centre = studio.map.getCentre();
        double step = studio.map.getMetresPerPixel();
        String problem = "";
        for (String m : new String[] {"map", "terrain", "map", "both", "terrain", "both"}) {
            run("mode." + m);
            settled();
            double[] c = m.equals("terrain") ? studio.canvas.getCentre() : studio.map.getCentre();
            double s = m.equals("terrain") ? studio.canvas.getMetresPerPixel() : studio.map.getMetresPerPixel();
            double off = Math.hypot(c[0] - centre[0], c[1] - centre[1]) / (step * studio.stage.getFrame().getUnitsPerMetre());
            if (off > 3 || Math.abs(s / step - 1) > 0.01) {
                problem += m + ": " + off + " Bildpunkte, Maßstab " + s / step + "; ";
            }
            BufferedImage image = window.snapshot();
            if (image.getWidth() < (m.equals("both") ? studio.map.getWidth() + studio.canvas.getWidth() : 600)) {
                problem += m + ": Bild nur " + image.getWidth() + " breit; ";
            }
        }
        problem += studio.canvas.getViewMatrix().getYawDegrees() == 140 ? "" : "anders gedreht";
        report("Karte, Gelände und beides nebeneinander: der Blick bleibt beim Umschalten derselbe", problem);
        run("view.fit");
        settled();
        boolean whole = studio.map.isFitted() && studio.canvas.isFitted();
        run("mode.map");
        settled();
        double wide = studio.map.getMetresPerPixel();
        run("mode.both");
        settled();
        report("Was ganz zu sehen war, bleibt es, auch wenn die Karte breiter wird", whole && studio.map.isFitted() && studio.canvas.isFitted() && wide <= studio.map.getMetresPerPixel(), wide);
    }

    // ------------------------------------------------------------------ Projekt

    private static void project() throws Exception {
        only("hoehen", "landbedeckung", "szene", "luftbild mit rand");
        style(layer("hoehen"), layer("hoehen").getStyle().withMode(Style.Mode.CLASSES).withDivision(Style.Division.COUNT).withClasses(5).withReversed(true));
        style(layer("landbedeckung"), layer("landbedeckung").getStyle().withOpacity(0.4f));
        style(layer("szene"), layer("szene").getStyle().withBands(4, 2, 1).withRange(200, 2500).withOpacity(0.7f));
        File f = dir.resolve("Darstellung." + Project.EXTENSION).toFile();
        List<Style> before = new ArrayList<>();
        BufferedImage[] image = new BufferedImage[2];
        image[0] = map();
        ViewState[] v = new ViewState[2];
        ui(() -> {
            studio.layers.getLayers().forEach(l -> before.add(l.getStyle()));
            v[0] = studio.getView();
            studio.saveProject(f);
        });
        run("project.new");
        ui(() -> studio.openProject(f));
        settled();
        List<Style> after = studio.layers.getLayers().stream().map(Layer::getStyle).toList();
        image[1] = map();
        ui(() -> v[1] = studio.getView());
        report("Farbbänder, Klassen, Wertebereich und Deckkraft stehen im Projekt", before.equals(after) && !studio.isModified(), after);
        report("Wieder geöffnet ist die Karte Bildpunkt für Bildpunkt dieselbe", compare(image[1], (x, y) -> image[0].getRGB(x, y), 0));
        report("War alles zu sehen, ist es das wieder", v[0].whole() && v[1].whole() && studio.map.isFitted() && studio.canvas.isFitted(), v[1]);

        // So schrieb Phase 4 ihre Projekte
        Path old = dir.resolve("Alt." + Project.EXTENSION);
        Files.writeString(old, """
                version=1
                ebenen=2
                ausgewaehlt=1
                ebene.1.name=Bild
                ebene.1.datei=luftbild.tif
                ebene.1.band=1
                ebene.1.palette=Elevation (eingebaut)
                ebene.1.sichtbar=ja
                ebene.2.name=Berg
                ebene.2.datei=hoehen.tif
                ebene.2.band=1
                ebene.2.palette=Elevation (eingebaut)
                ebene.2.sichtbar=ja
                licht.schummerung=nein
                """);
        ui(() -> studio.openProject(old.toFile()));
        settled();
        report("Ein Projekt aus der vorigen Fassung zeigt das Luftbild jetzt in seinen Farben und gilt als unverändert",
                studio.isModified() ? "verändert" : compare(map(), (x, y) -> rgb(red(x, y), green(x, y), blue(x, y)), 0));
    }

    // ------------------------------------------------------------------ Fremde Dateien

    private static void foreign() throws Exception {
        File[] files = new File("test/daten/lesen").listFiles((d, n) -> n.endsWith(".tif"));
        if (files == null) {
            System.out.println("  –       test/daten/lesen nicht gefunden, übersprungen");
            return;
        }
        Arrays.sort(files);
        List<String> bad = new ArrayList<>();
        int shown = 0;
        for (File f : files) {
            run("project.new");
            ui(() -> studio.open(List.of(f)));
            boolean calm = settled();
            Layer l = studio.layers.isEmpty() ? null : studio.layers.getLayers().get(0);
            if (l == null || l.getState() == Layer.State.FAILED) {
                continue; // was nicht zu lesen ist, prüft Phase 1
            }
            boolean blank = true;
            for (float v : l.getRaster().overview(10_000).values()) {
                blank &= Float.isNaN(v);
            }
            if (blank) {
                continue;
            }
            BufferedImage image = shown(studio.map);
            boolean empty = true;
            for (int i = 0; i < 40_000 && empty; i++) {
                empty = apart(image.getRGB(i % 200 * image.getWidth() / 200, i / 200 * image.getHeight() / 200), studio.map.getBackground().getRGB()) < 3;
            }
            shown++;
            if (!calm || empty || studio.canvas.getScene() == null) {
                bad.add(f.getName() + (!calm ? " ohne Ruhe" : empty ? " leer" : " ohne Szene"));
            }
        }
        report(shown + " Testdateien aus Phase 1 erscheinen in der Karte und im Gelände", bad.isEmpty() && shown > 20, bad);
    }

    private static void large() throws Exception {
        int n = 8000;
        TestTiff t = new TestTiff(n, n, 3, (b, x, y) -> (x >> b) + (y >> 2 - b) & 0xFF);
        t.type = TestTiff.Type.BYTE;
        t.photometric = 2;
        t.write(dir.resolve("gross.tif"));
        run("project.new");
        run("mode.map");
        long start = System.nanoTime();
        ui(() -> window.open(List.of(file("gross"))));
        until(() -> !studio.layers.isEmpty() && studio.layers.getLayers().get(0).isReady() && studio.map.isUpToDate());
        double first = (System.nanoTime() - start) / 1e9;
        settled();
        double all = (System.nanoTime() - start) / 1e9;
        double worst = 0;
        for (int i = 0; i < 14; i++) {
            long s = System.nanoTime();
            ui(() -> studio.map.zoomIn());
            until(() -> studio.map.isUpToDate());
            worst = Math.max(worst, (System.nanoTime() - s) / 1e9);
        }
        report(String.format(Locale.GERMANY, "Farbbild mit 8 000 × 8 000 Zellen: Karte nach %.2f s, alles gelesen nach %.1f s, jeder Zoomschritt in höchstens %.2f s", first, all, worst),
                first < 4 && worst < 3, "zu langsam");
        run("mode.both");
    }

    // ------------------------------------------------------------------ Dauerlauf

    private static void endurance() throws Exception {
        Random r = new Random(2027);
        String[] files = {"luftbild", "luftbild mit rand", "landbedeckung", "grau", "szene", "hoehen", "hoehen 4326", "hoehen 3857", "ebene", "gibt es nicht"};
        File project = dir.resolve("Darstellung." + Project.EXTENSION).toFile();
        int steps = 0;
        run("project.new");
        for (long end = System.nanoTime() + 8_000_000_000L; System.nanoTime() < end; steps++) {
            int what = r.nextInt(14);
            int i = r.nextInt(1000);
            File f = file(files[i % files.length]);
            ui(() -> {
                LayerStack all = studio.layers;
                Layer l = all.isEmpty() ? null : all.getLayers().get(i % all.size());
                if (l == null || what == 0) {
                    studio.open(List.of(f));
                    return;
                }
                Style s = l.getStyle();
                switch (what) {
                    case 1 -> studio.loader.setStyle(l, s.withMode(Style.Mode.values()[i % 4]));
                    case 2 -> studio.loader.setStyle(l, s.withBands(i % 7, i / 7 % 7, i / 49 % 7));
                    case 3 -> studio.loader.setStyle(l, s.withStretch(Style.Stretch.values()[i % 4]).withOpacity(i % 11 / 10f));
                    case 4 -> studio.loader.setStyle(l, s.withDivision(Style.Division.values()[i % 4]).withClasses(i % 25));
                    case 5 -> studio.loader.setStyle(l, s.withRelief(i % 3 == 0 ? null : (Boolean) (i % 3 == 1)));
                    case 6 -> studio.loader.setStyle(l, s.withRange(i - 500, i / 3f));
                    case 7 -> window.setMode(ViewPane.Mode.values()[i % 3]);
                    case 8 -> {
                        if (studio.getMode().hasMap()) {
                            studio.map.pan(i % 90 - 45, i % 70 - 35);
                        } else {
                            studio.canvas.pan(i % 90 - 45, i % 70 - 35);
                        }
                    }
                    case 9 -> studio.zoomIn();
                    case 10 -> studio.fitAll();
                    case 11 -> all.remove(l);
                    case 12 -> studio.setVisible(l, !l.isVisible());
                    default -> {
                        if (i < 200) {
                            studio.openProject(project);
                        } else {
                            studio.zoomOut();
                        }
                    }
                }
            });
            Thread.sleep(r.nextInt(15));
        }
        ui(() -> window.setMode(ViewPane.Mode.BOTH));
        boolean good = settled();
        report(steps + " zufällige Handgriffe an Darstellung, Ansicht und Ebenen; danach sind beide Bilder auf dem Stand", good,
                names(studio.layers.getVisible()) + " sichtbar, Szene: " + studio.canvas.getScene());
        double[] g = studio.stage.getFrame() == null ? new double[] {0, 1} : gap();
        boolean whole = studio.map.isFitted() && studio.canvas.isFitted();
        report("Und beide zeigen dieselbe Stelle", whole || g[0] < 2 && Math.abs(g[1] - 1) < 0.01, Arrays.toString(g));
        double[] before = {studio.map.getMetresPerPixel(), studio.canvas.getMetresPerPixel()};
        ui(() -> studio.fitAll());
        settled();
        report("Steht dort, dass alles zu sehen ist, dann stimmt das", !whole || studio.stage.getFrame() == null || Math.abs(studio.map.getMetresPerPixel() / before[0] - 1) < 0.02
                && Math.abs(studio.canvas.getMetresPerPixel() / before[1] - 1) < 0.02, Arrays.toString(before));
    }
}
