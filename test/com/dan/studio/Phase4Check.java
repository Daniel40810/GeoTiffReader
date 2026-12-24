package com.dan.studio;

import java.awt.Component;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

import javax.swing.DefaultListModel;
import javax.swing.JDialog;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.KeyStroke;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.f3dterrain.F3DScene;
import com.dan.f3dterrain.TestTiff;
import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileChooserMode;
import com.dan.ffilechooser.FFileFilter;
import com.dan.flabel.FLabel;
import com.dan.georaster.GeoRasterCatalog;
import com.dan.layer.Layer;
import com.dan.layer.LayerStack;
import com.dan.layer.Prober.Probe;
import com.dan.layer.Prober.Reading;
import com.dan.layer.Stage.ViewState;
import com.dan.layer.Style;
import com.dan.raster.RasterLocation;
import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.Befehle;
import com.dan.steuerhaus.thema.Thema;
import com.dan.steuerhaus.ui.Befehlspalette;

/**
 * Prüflauf der Phase 4 (Oberfläche), in NetBeans mit Umschalt+F6. Dauert je
 * nach Rechner 15 bis 45 Sekunden.
 * <p>
 * Bedient das echte Programm ({@link Bench}). Die Raster entstehen aus einer
 * Formel über Ost- und Nordwert, deshalb ist an jeder Stelle im Bild bekannt,
 * welcher Wert dort stehen muss, gleich in welchem Koordinatensystem die Datei
 * ist.
 */
public final class Phase4Check extends Bench {

    private static final double EAST = 560_000;
    private static final double NORTH = 5_930_000;
    private static final int CELLS = 240;
    private static final double CELL = 20;
    private static final double TILE = CELLS * CELL;
    /** Länge und Breite eines Ortes auf Spitzbergen; im polaren System EPSG:3413 liegt Norden dort weit neben dem Kartenrand oben. */
    private static final double[] POLAR = {15.7, 78.05};

    private Phase4Check() { }

    public static void main(String[] args) throws Exception {
        run("Phase4Check", () -> {
            System.out.println("Projektdatei und Einstellungen");
            project();
            settings();
            write();
            System.out.println("\nBefehle, Menü und Tasten");
            launch();
            commands();
            System.out.println("\nMehrere Ebenen in einer Szene");
            scene();
            System.out.println("\nWas nicht zusammenpasst");
            conflicts();
            northArrow();
            System.out.println("\nEbenenliste und Dateien");
            layers();
            System.out.println("\nProjekt und Sitzung im laufenden Programm");
            sessions();
            System.out.println("\nDauerlauf");
            endurance();
        });
    }

    // ------------------------------------------------------------------ Testdateien

    /** Höhe an einer Stelle in ETRS89 / UTM 32N, glatt genug, um zwischen den Zellen zu vergleichen. */
    private static double height(double e, double n) {
        double x = (e - EAST) / 1000;
        double y = (n - NORTH) / 1000;
        return 420 + 18 * x - 11 * y + 60 * Math.sin(x * 0.9) * Math.cos(y * 0.7);
    }

    private static void tile(String name, double west, double north) throws IOException {
        TestTiff t = new TestTiff(CELLS, CELLS, (x, y) -> height(west + (x + 0.5) * CELL, north - (y + 0.5) * CELL));
        t.cellX = t.cellY = CELL;
        t.west = west;
        t.north = north;
        t.write(dir.resolve(name + ".tif"));
    }

    /** Vier Kacheln, die südöstliche in Länge und Breite; dazu Dateien, die nicht dazu passen. */
    private static void write() throws IOException {
        tile("nw", EAST, NORTH);
        tile("no", EAST + TILE, NORTH);
        tile("sw", EAST, NORTH - TILE);
        tile("so", EAST + TILE, NORTH - TILE);
        tile("weit", EAST + 200_000, NORTH - 100_000);
        Crs utm = CrsRegistry.find(25832);
        double[] a = utm.toLonLat(EAST + TILE, NORTH - TILE);
        double[] b = utm.toLonLat(EAST + 2 * TILE, NORTH - 2 * TILE);
        double dx = (b[0] - a[0]) / CELLS;
        double dy = (a[1] - b[1]) / CELLS;
        TestTiff degrees = new TestTiff(CELLS, CELLS, (x, y) -> {
            double[] p = utm.fromLonLat(a[0] + (x + 0.5) * dx, a[1] - (y + 0.5) * dy);
            return height(p[0], p[1]);
        });
        degrees.epsg = 4326;
        degrees.cellX = dx;
        degrees.cellY = dy;
        degrees.west = a[0];
        degrees.north = a[1];
        degrees.write(dir.resolve("so grad.tif"));
        TestTiff counts = new TestTiff(CELLS, CELLS, (x, y) -> 1000.0 * (x + y));
        counts.cellX = counts.cellY = CELL;
        counts.west = EAST;
        counts.north = NORTH;
        counts.write(dir.resolve("einwohner.tif"));
        TestTiff nowhere = new TestTiff(CELLS, CELLS, (x, y) -> x + y);
        nowhere.epsg = 0;
        nowhere.write(dir.resolve("ohne lage.tif"));
        double[] pole = CrsRegistry.find(3413).fromLonLat(POLAR[0], POLAR[1]);
        TestTiff polar = new TestTiff(CELLS, CELLS, (x, y) -> 300 + x + y);
        polar.epsg = 3413;
        polar.cellX = polar.cellY = CELL;
        polar.west = pole[0] - TILE / 2;
        polar.north = pole[1] + TILE / 2;
        polar.write(dir.resolve("polar.tif"));
    }

    // ------------------------------------------------------------------ Projekt und Einstellungen

    private static void project() throws IOException {
        Path folder = Files.createDirectories(dir.resolve("Projekte"));
        String odd = "  Höhe = 5 # ! : \\ „ü“\tTab\nzweite Zeile";
        List<Project.Entry> entries = List.of(
                new Project.Entry(Layer.Source.of(folder.resolve("Süd & Ost #1.tif").toFile()), 2, "Viridis (eingebaut)", odd, false,
                        new Style(Style.Mode.PICTURE, 7, 3, 2, Style.Stretch.MANUAL, -12.5f, 1e6f, 9, Style.Division.COUNT, true, 0.35f, Boolean.TRUE)),
                new Project.Entry(Layer.Source.bundled(), 0, PALETTE, "", true, Style.PLAIN.withMode(Style.Mode.CLASSES)),
                new Project.Entry(Layer.Source.oracle("17"), 0, "", "Aus Oracle", true, null));
        Project p = new Project(entries, 1, new Project.View(2, 123.25f, 41.5f, 561234.5678901234, -0.1, 812.25, 1e7, 2.5f, true), new Project.Light(false, 200, 12, false));
        Path f = folder.resolve("Prüf – 1." + Project.EXTENSION);
        p.write(f);
        report("Ein Projekt kommt unverändert zurück, auch mit Sonderzeichen", Project.read(f).equals(p), Project.read(f));

        Files.createFile(folder.resolve("Süd & Ost #1.tif"));
        Path moved = dir.resolve("Umgezogen");
        Files.move(folder, moved);
        report("Nach dem Umzug des ganzen Ordners sind die Dateien wieder da",
                Project.read(moved.resolve(f.getFileName())).layers().get(0).source().file().isFile(), "nicht gefunden");
        Files.createDirectories(folder);
        Files.move(moved.resolve("Süd & Ost #1.tif"), folder.resolve("Süd & Ost #1.tif"));
        report("Zieht nur die Projektdatei um, gilt der alte Ort der Dateien",
                Project.read(moved.resolve(f.getFileName())).layers().get(0).source().file().isFile(), "nicht gefunden");

        String text = p.toText(dir);
        Random r = new Random(4);
        String problem = "";
        for (int i = 0; i < 3000 && problem.isEmpty(); i++) {
            String broken = damage(text, r);
            try {
                Project.parse(broken, dir);
            } catch (IOException ex) {
                // die Absage ist in Ordnung, ein Absturz nicht
            } catch (RuntimeException | OutOfMemoryError ex) {
                problem = ex + " bei: " + broken;
            }
        }
        report("3000 beschädigte Projektdateien: gelesen oder verständlich abgelehnt", problem);
        List<Project.Entry> odds = Project.parse("version=1\nebenen=1\nebene.1.name=Alt\nebene.1.datei=a:<b>\\u0000.tif\n", dir).layers();
        report("Eine Ebene mit unmöglichem Dateinamen bleibt als fehlende Datei erhalten",
                odds.size() == 1 && odds.get(0).name().equals("Alt") && !odds.get(0).source().file().isFile(), odds);
        File suggested = new File(dir.toFile(), Dialogs.fileName("Höhen 10:30 \"Harz\" <a|b> ?*\\/.png"));
        report("Ein Ebenenname mit Doppelpunkt ergibt einen gültigen Vorschlag zum Speichern",
                Dialogs.isValid(suggested) && suggested.getParentFile().equals(dir.toFile()) && !Dialogs.isValid(new File(dir.toFile(), "10:30.png")), suggested);
        report("Eine Datei, die kein Projekt ist, und eines aus der Zukunft werden abgelehnt",
                refused("Hallo").contains("keine Projektdatei") && refused(text.replace("version=1", "version=9")).contains("neueren Fassung"), refused("Hallo"));
    }

    /** Einzelne Zeichen vertauscht, Stücke gelöscht, Zahlen eingestreut. */
    private static String damage(String text, Random r) {
        StringBuilder broken = new StringBuilder(text);
        for (int k = r.nextInt(6); k >= 0; k--) {
            int at = r.nextInt(broken.length());
            switch (r.nextInt(3)) {
                case 0 -> broken.setCharAt(at, (char) (32 + r.nextInt(96)));
                case 1 -> broken.delete(at, Math.min(broken.length(), at + r.nextInt(40)));
                default -> broken.insert(at, r.nextInt());
            }
            if (broken.isEmpty()) {
                broken.append('x');
            }
        }
        return broken.toString();
    }

    private static String refused(String text) {
        try {
            Project.parse(text, null);
            return "angenommen";
        } catch (IOException ex) {
            return ex.getMessage();
        }
    }

    private static void settings() throws IOException {
        File home = dir.resolve("Einstellungen").toFile();
        StudioSettings s = new StudioSettings(home);
        for (int i = 1; i <= 12; i++) {
            s.addRecent(dir.resolve("Datei " + i + ".tif").toFile());
        }
        s.addRecent(dir.resolve("Datei 6.tif").toFile());
        s.setStart(StudioSettings.Start.EMPTY);
        s.setCoordinates(StudioSettings.Coordinates.DMS);
        s.setPalette(PALETTE);
        s.save();
        StudioSettings again = new StudioSettings(home);
        List<File> recent = again.getRecent();
        report("Die neun zuletzt geöffneten Dateien bleiben gemerkt, die jüngste vorn, keine doppelt",
                recent.size() == 9 && recent.get(0).getName().equals("Datei 6.tif") && recent.get(1).getName().equals("Datei 12.tif") && new HashSet<>(recent).size() == 9, recent);
        report("Einstellungen überdauern den Neustart", again.getStart() == StudioSettings.Start.EMPTY && again.getCoordinates() == StudioSettings.Coordinates.DMS
                && again.getPalette().equals(PALETTE), "anders gelesen");
        File file = new File(home, "einstellungen.properties");
        Files.write(file.toPath(), new byte[] {(byte) 0xFF, 0, 1, 2, '\\', 'u', 'z', '=', 3});
        StudioSettings broken = new StudioSettings(home);
        report("Mit einer beschädigten Einstellungsdatei gelten die Vorgaben (die Meldung darüber gehört dazu)",
                broken.getStart() == StudioSettings.Start.SESSION && broken.getRecent().isEmpty(), broken.getStart());
        file.delete();
    }

    // ------------------------------------------------------------------ Befehle

    /** Öffnet die Befehlssuche in jedem Thema und nennt die, in denen ihre Bildlaufleiste helle Flächen hat. */
    private static String brightInSearch() throws Exception {
        List<String> bright = new ArrayList<>();
        ui(() -> {
            Thema before = Thema.aktuell();
            for (Thema t : Thema.values()) {
                t.anwenden();
                window.showPalette();
                for (Window w : Window.getWindows()) {
                    if (w instanceof Befehlspalette && w.isVisible()) {
                        bright(t, scrollBar(((Befehlspalette) w).getContentPane()), bright);
                        w.setVisible(false);
                    }
                }
            }
            before.anwenden();
        });
        return String.join(", ", bright);
    }

    /** Füllt das Fenster „GeoRaster laden“ ohne Datenbank mit mehr Einträgen, als hineinpassen. */
    private static String brightInRasterList() throws Exception {
        List<String> bright = new ArrayList<>();
        var create = GeoRasterOpenDialog.class.getDeclaredConstructor(Window.class, Studio.class, OracleLink.class);
        var build = GeoRasterOpenDialog.class.getDeclaredMethod("build", Window.class);
        create.setAccessible(true);
        build.setAccessible(true);
        ui(() -> {
            Thema before = Thema.aktuell();
            for (Thema t : Thema.values()) {
                t.anwenden();
                try {
                    GeoRasterOpenDialog d = create.newInstance(window.frame, studio, studio.oracle);
                    build.invoke(d, window.frame);
                    @SuppressWarnings("unchecked")
                    var items = (DefaultListModel<GeoRasterOpenDialog.Item>) d.list.getModel();
                    for (int i = 1; i <= 60; i++) {
                        items.addElement(new GeoRasterOpenDialog.Item(new GeoRasterCatalog.Entry(null, "Raster " + i, null, "nur für die Prüfung")));
                    }
                    d.dialog.validate();
                    bright(t, scrollBar(d.dialog.getContentPane()), bright);
                    d.dialog.dispose();
                } catch (ReflectiveOperationException ex) {
                    bright.add(ex.toString());
                }
            }
            before.anwenden();
        });
        return String.join(", ", bright);
    }

    /** Nennt die Bildlaufflächen von FStyle, deren Akzent nicht der des Themas ist. */
    private static String foreignScrollPanes() throws Exception {
        List<String> foreign = new ArrayList<>();
        int[] seen = {0};
        ui(() -> {
            Thema before = Thema.aktuell();
            for (Thema t : Thema.values()) {
                t.anwenden();
                scrollPanes(window.frame.getRootPane(), p -> {
                    seen[0]++;
                    if (!t.primaer.equals(p.getAccentColor())) {
                        foreign.add(t.name + ": " + p.getAccentColor());
                    }
                });
            }
            before.anwenden();
        });
        return seen[0] < 2 ? "nur " + seen[0] + " gefunden" : String.join(", ", foreign);
    }

    private static void scrollPanes(Container in, java.util.function.Consumer<com.dan.ftable.FScrollPane> each) {
        for (Component c : in.getComponents()) {
            if (c instanceof com.dan.ftable.FScrollPane p) {
                each.accept(p);
            } else if (c instanceof Container inner) {
                scrollPanes(inner, each);
            }
        }
    }

    /** Baut den Dialog zum Öffnen, Speichern und den für Ordner, ohne sie zu zeigen, und nennt, was nicht stimmt. */
    private static String chooser() throws Exception {
        List<String> wrong = new ArrayList<>();
        ui(() -> {
            FFileChooser open = Dialogs.chooser(window.frame, FFileChooserMode.OPEN_FILE, "Öffnen", dir.toFile(), Dialogs.RASTERS, Dialogs.PROJECTS,
                    FFileFilter.ALL_FILES);
            FFileChooser save = Dialogs.chooser(window.frame, FFileChooserMode.SAVE_FILE, "Speichern", dir.toFile(), Dialogs.PROJECTS);
            FFileChooser folder = Dialogs.chooser(window.frame, FFileChooserMode.SELECT_DIRECTORY, "Ordner", null);
            if (open.getFilter() != Dialogs.RASTERS || save.getFilter() != Dialogs.PROJECTS) {
                wrong.add("Filter: " + open.getFilter() + ", " + save.getFilter());
            }
            if (!"Öffnen".equals(open.getTitle()) || !"Ordner".equals(folder.getTitle())) {
                wrong.add("Titel: " + open.getTitle() + ", " + folder.getTitle());
            }
            if (!dir.toFile().equals(open.getCurrentDirectory())) {
                wrong.add("Ordner: " + open.getCurrentDirectory());
            }
            if (!save.isConfirmOverwrite() || !save.isAutoExtension()) {
                wrong.add("ohne Rückfrage oder Endung");
            }
            if (!Look.deep().equals(open.getComponentPaneColor())) {
                wrong.add("Grund: " + open.getComponentPaneColor());
            }
            FFileChooser.getMemory().put("ffilechooser.sort", "size,desc");
            if (!"size,desc".equals(studio.settings.raw().text("ffilechooser.sort", ""))) {
                wrong.add("nicht gemerkt");
            }
            FFileChooser.getMemory().put("ffilechooser.sort", null);
            if (studio.settings.raw().hat("ffilechooser.sort")) {
                wrong.add("nicht vergessen");
            }
            for (FFileChooser c : new FFileChooser[] {open, save, folder}) {
                c.dispose();
            }
        });
        return String.join(", ", wrong);
    }

    /** Malt die Leiste und meldet sie, wenn sie helle Flächen hat oder gar nicht zu sehen ist. */
    private static void bright(Thema t, JScrollBar bar, List<String> into) {
        BufferedImage image = new BufferedImage(Math.max(1, bar.getWidth()), Math.max(1, bar.getHeight()), BufferedImage.TYPE_INT_RGB);
        bar.paint(image.getGraphics());
        int light = 0;
        for (int rgb : image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth())) {
            light += (rgb >> 16 & 255) > 170 && (rgb >> 8 & 255) > 170 && (rgb & 255) > 170 ? 1 : 0; // Gold ist kein Hell
        }
        if (!bar.isVisible() || bar.getHeight() < 50 || light > 0) {
            into.add(t.name + " (" + light + " helle Bildpunkte, " + bar.getHeight() + " hoch)");
        }
    }

    /** Setzt die Antworten der Datenbank ins Fenster „Verbindungen“ und misst, ob sie Platz haben. */
    private static String longAnswer() throws Exception {
        List<String> wrong = new ArrayList<>();
        ConnectionDialog[] d = {null};
        ui(() -> d[0] = ConnectionDialog.show(window.frame, studio, studio.oracle));
        for (String text : new String[] {"Verbunden: Oracle Database 21c Enterprise Edition 21.3.0.0.0\nSpatial 21.3.0.0.0 · 1.234 GeoRaster lesbar",
            "ORA-12541: Verbindung nicht möglich. Kein Listener bei Host localhost Port 1521. (CONNECTION_ID=6mN9tqVbRKyR0d6bYw3Ztw==)\n"
                + "https://docs.oracle.com/error-help/db/ora-12541/"}) {
            ui(() -> {
                d[0].fail(text);
                d[0].dialog.validate();
            });
            ui(() -> {
                javax.swing.JTextArea a = d[0].status;
                try {
                    double end = a.modelToView2D(text.length()).getMaxY();
                    if (end > a.getHeight()) {
                        wrong.add("Text braucht " + end + " von " + a.getHeight() + " Bildpunkten");
                    }
                } catch (javax.swing.text.BadLocationException ex) {
                    wrong.add(ex.toString());
                }
                java.awt.Rectangle mine = javax.swing.SwingUtilities.convertRectangle(a.getParent(), a.getBounds(), d[0].dialog);
                List<FLabel> labels = new ArrayList<>();
                collect(d[0].dialog, labels);
                for (FLabel l : labels) {
                    if (l.isShowing() && !l.getText().isBlank() && javax.swing.SwingUtilities.convertRectangle(l.getParent(), l.getBounds(), d[0].dialog).intersects(mine)) {
                        wrong.add("überdeckt „" + l.getText() + "“");
                    }
                }
            });
        }
        ui(() -> d[0].dialog.dispose());
        return String.join(", ", wrong);
    }

    /** Fährt im Hauptfenster und im Fenster zum Speichern als GeoRaster über jede Beschriftung und vergleicht ihr Bild vorher und nachher. */
    private static String glowing() throws Exception {
        List<FLabel> labels = new ArrayList<>();
        GeoRasterSaveDialog[] d = {null};
        ui(() -> {
            d[0] = GeoRasterSaveDialog.show(window.frame, studio, studio.oracle, studio.layers.getActive());
            collect(window.frame.getRootPane(), labels);
            for (Window w : Window.getWindows()) {
                if (w instanceof JDialog && w.isVisible()) {
                    collect(w, labels);
                }
            }
        });
        Thread.sleep(400); // der Inhalt des Fensters wird im Hintergrund beschrieben
        List<int[]> before = new ArrayList<>();
        ui(() -> labels.forEach(l -> {
            before.add(pixels(l));
            l.dispatchEvent(new MouseEvent(l, MouseEvent.MOUSE_ENTERED, System.currentTimeMillis(), 0, 2, 2, 0, false));
        }));
        Thread.sleep(500);
        Set<String> bright = new HashSet<>();
        ui(() -> {
            for (int i = 0; i < labels.size(); i++) {
                if (!java.util.Arrays.equals(before.get(i), pixels(labels.get(i)))) {
                    bright.add("„" + labels.get(i).getText() + "“");
                }
                labels.get(i).dispatchEvent(new MouseEvent(labels.get(i), MouseEvent.MOUSE_EXITED, System.currentTimeMillis(), 0, -1, -1, 0, false));
            }
            for (Window w : Window.getWindows()) {
                if (w instanceof JDialog && w.isVisible()) {
                    w.dispose();
                }
            }
        });
        return labels.size() < 20 ? "nur " + labels.size() + " Beschriftungen gefunden" : String.join(", ", bright);
    }

    private static void collect(Container in, List<FLabel> into) {
        for (Component c : in.getComponents()) {
            if (c instanceof FLabel l && l.getWidth() > 0 && l.getHeight() > 0) {
                into.add(l);
            } else if (c instanceof Container inner) {
                collect(inner, into);
            }
        }
    }

    private static int[] pixels(Component c) {
        BufferedImage image = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        c.paint(image.getGraphics());
        return image.getRGB(0, 0, image.getWidth(), image.getHeight(), null, 0, image.getWidth());
    }

    private static JScrollBar scrollBar(Container in) {
        for (Component c : in.getComponents()) {
            JScrollBar b = c instanceof JScrollPane p ? p.getVerticalScrollBar() : c instanceof Container inner ? scrollBar(inner) : null;
            if (b != null) {
                return b;
            }
        }
        return null;
    }

    private static void commands() throws Exception {
        open("nw", "no");
        Befehle all = window.getCommands();
        List<String> missing = all.alle().stream().filter(b -> b.imMenue() && b.taste == null).map(b -> b.name).toList();
        long menu = all.alle().stream().filter(Befehl::imMenue).count();
        report("Jeder der " + menu + " Befehle im Menü hat eine Taste", missing.isEmpty(), missing);
        report("Keine Taste ist doppelt vergeben oder steuert schon die Ansicht", all.tastenFehler().isEmpty(), all.tastenFehler());
        List<String> unknown = all.alle().stream().filter(b -> b.taste != null && KeyStroke.getKeyStroke(b.taste) == null).map(b -> b.taste).toList();
        report("Java kennt jede dieser Tasten", unknown.isEmpty(), unknown);
        Set<String> names = new HashSet<>();
        List<String> twice = all.alle().stream().filter(b -> b.imMenue() && !names.add(b.gruppe + "/" + b.name)).map(b -> b.name).toList();
        report("Kein Menü nennt zwei Befehle gleich", twice.isEmpty(), twice);

        // Alles ausführen, was kein Fenster öffnet und die Zwischenablage in Ruhe lässt
        List<String> done = new ArrayList<>();
        List<String> stuck = new ArrayList<>();
        Set<String> skip = Set.of("app.exit", "image.copy", "tool.copyCoordinate", "help.keys", "layer.rename", "project.save");
        for (Befehl b : all.alle()) {
            boolean fromDatabase = b.kennung.startsWith("palette.") && !b.imMenue() && !b.name.endsWith("(eingebaut)");
            if (fromDatabase || b.name.endsWith("…") || skip.contains(b.kennung) || b.kennung.startsWith("file.") || b.kennung.startsWith("layer.re") || b.kennung.startsWith("project.")) {
                continue;
            }
            ui(() -> {
                Befehl now = window.getCommands().finde(b.kennung);
                if (now.geht()) {
                    boolean before = now.an();
                    now.ausfuehren();
                    done.add(b.kennung);
                    if (now.istSchalter() && !b.kennung.matches("(theme|palette|mode)\\..*|style\\.(ramp|classes|picture|table)")) {
                        if (now.an() == before) {
                            stuck.add(b.name);
                        }
                        now.ausfuehren();
                    }
                }
            });
        }
        settled();
        ui(() -> draw(window.frame.getRootPane()));
        report(done.size() + " Befehle nacheinander ausgeführt, Schalter hin und zurück", stuck.isEmpty() && done.size() > 50, done.size() + " " + stuck);
        long dialogs = java.util.Arrays.stream(Window.getWindows()).filter(w -> w instanceof JDialog && w.isVisible()).count();
        report("Keiner davon hat ein Fenster offen gelassen", dialogs == 0, dialogs);
        report("Die Befehlssuche zeigt in beiden Themen eine dunkle Bildlaufleiste", brightInSearch());
        report("Ebenso die Liste der GeoRaster, wenn sie länger ist als das Fenster", brightInRasterList());
        report("Alle Bildlaufflächen im Hauptfenster tragen die Farben des Themas, auch nach einem Wechsel", foreignScrollPanes());
        report("Die Dateiauswahl wählt den ersten Filter, trägt den Grund des Themas und merkt sich ihre Schalter in den Einstellungen", chooser());
        report("„Verbindungen zu Oracle“ zeigt eine lange Antwort ganz und überdeckt nichts", longAnswer());
        report("Keine Beschriftung leuchtet auf, wenn die Maus darüberfährt", glowing());
        run("project.new");
        settled();
    }

    // ------------------------------------------------------------------ Szene

    private static void scene() throws Exception {
        report("Vier Kacheln öffnen sich zusammen, eine davon in Länge und Breite",
                open("nw", "no", "sw", "so grad") && studio.layers.getVisible().size() == 4, names(studio.layers.getVisible()));
        F3DScene s = studio.canvas.getScene();
        double[][] corner = new double[4][2];
        String[] name = {"nw", "no", "sw", "so grad"};
        for (F3DScene.Part p : s.getParts()) {
            int i = List.of(name).indexOf(p.layer().getName());
            p.place().model((i & 1) == 0 ? CELLS : 0, i < 2 ? CELLS : 0, corner[i]);
        }
        double off = 0;
        for (double[] c : corner) {
            off = Math.max(off, Math.hypot(c[0] - corner[0][0], c[1] - corner[0][1]) / s.getFrame().getUnitsPerMetre());
        }
        report(String.format(Locale.GERMANY, "Ihre gemeinsame Ecke liegt auf %.1f mm genau an einer Stelle", off * 1000), off < 0.01, off + " m");

        Component canvas = studio.canvas;
        report("Das Bild ist auf alle vier eingepasst", under(canvas, canvas.getWidth() / 2, canvas.getHeight() / 2) != null
                && under(canvas, 3, 3) == null && under(canvas, canvas.getWidth() - 4, canvas.getHeight() - 4) == null, "nicht eingepasst");
        values("Der Wert unter der Maus stimmt an 300 Stellen mit der Formel überein");

        ui(() -> studio.stage.setExaggeration(4));
        run("view.top");
        settled();
        values("Ebenso senkrecht von oben und vierfach überhöht");

        // Dieselbe Gegend einmal in Metern, einmal in Grad. „nw“ kommt zuerst und gibt das Maß vor, es bleibt sichtbar
        run("project.new");
        open("nw");
        open("no", "sw", "so grad", "so");
        run("view.top");
        settled();
        Crs utm = CrsRegistry.find(25832);
        double worst = 0;
        int compared = 0;
        for (int i = 0; i < 12; i++) {
            int x = canvas.getWidth() / 2 + 15 + 12 * i;
            int y = canvas.getHeight() / 2 + 20 + 9 * i;
            ui(() -> {
                studio.setVisible(layer("so"), true);
                studio.setVisible(layer("so grad"), false);
            });
            settled();
            Probe metres = under(canvas, x, y);
            ui(() -> {
                studio.setVisible(layer("so grad"), true);
                studio.setVisible(layer("so"), false);
            });
            settled();
            Probe degrees = under(canvas, x, y);
            if (metres != null && degrees != null && metres.top().layer() == layer("so") && degrees.top().layer() == layer("so grad")) {
                double[] p = utm.fromLonLat(degrees.x(), degrees.y());
                worst = Math.max(worst, Math.hypot(p[0] - metres.x(), p[1] - metres.y()));
                compared++;
            }
        }
        report(String.format(Locale.GERMANY, "Beide Fassungen der südöstlichen Kachel zeigen im selben Bildpunkt denselben Ort (Abweichung höchstens %.2f m)", worst),
                compared == 12 && worst < 1, compared + " Stellen, " + worst + " m");

        ui(() -> studio.layers.remove(layer("so")));
        settled();
        Object mesh = studio.canvas.getScene().getParts().get(0).mesh();
        ui(() -> studio.loader.setPalette(studio.layers.getLayers().get(0), "Glut (eingebaut)"));
        Thread.sleep(200);
        settled();
        report("Eine andere Palette färbt nur um, das Netz bleibt dasselbe", studio.canvas.getScene().getParts().get(0).mesh() == mesh, "neu gebaut");
    }

    private static void values(String what) throws Exception {
        Component c = studio.canvas;
        Crs utm = CrsRegistry.find(25832);
        Random r = new Random(11);
        int hits = 0;
        double worst = 0;
        Set<Layer> seen = new HashSet<>();
        for (int tries = 0; tries < 3000 && hits < 300; tries++) {
            Probe p = under(c, r.nextInt(c.getWidth()), r.nextInt(c.getHeight()));
            if (p == null) {
                continue;
            }
            hits++;
            Reading top = p.top();
            seen.add(top.layer());
            RasterLocation place = top.layer().getRaster().getMetadata().getLocation();
            double[] at = place.toMap(top.column() + 0.5, top.row() + 0.5);
            double[] here = {p.x(), p.y()};
            if (place.getCrs().isGeographic()) {
                at = utm.fromLonLat(at[0], at[1]);
                here = utm.fromLonLat(here[0], here[1]);
            }
            worst = Math.max(worst, Math.abs(top.value() - height(at[0], at[1])));
            worst = Math.max(worst, Math.hypot(at[0] - here[0], at[1] - here[1]) > CELL * 0.75 ? 999 : 0);
        }
        report(what, hits == 300 && seen.size() == 4 && worst < 0.02, hits + " Stellen, " + seen.size() + " Ebenen, Abweichung " + worst);
    }

    // ------------------------------------------------------------------ Sichtbarkeit

    private static void conflicts() throws Exception {
        for (String[] t : new String[][] {{"weit", "Eine Kachel in 200 km Entfernung"}, {"ohne lage", "Eine Datei ohne Lage"}}) {
            run("layer.all");
            settled();
            open(t[0]);
            report(t[1] + " erscheint allein", names(studio.layers.getVisible()).equals(t[0]), names(studio.layers.getVisible()));
            said.clear();
            ui(() -> {
                studio.layers.setActive(layer("nw"));
                studio.setVisible(layer("nw"), true);
            });
            settled();
            report("Wird eine andere eingeblendet, weicht sie, und das Programm sagt warum",
                    names(studio.layers.getVisible()).equals("nw") && said.stream().anyMatch(m -> m.contains("„" + t[0] + "“") && m.contains("ausgeblendet, weil")), said);
            ui(() -> studio.layers.remove(layer(t[0])));
        }
        run("layer.all");
        settled();
        open("einwohner");
        Layer people = layer("einwohner");
        report("Zahlen, die keine Höhen sind, verdrängen das Gelände nicht, sie liegen darauf", studio.layers.getVisible().size() == 5 && !people.isRelief()
                && studio.canvas.getScene().getParts().size() == 4 && studio.canvas.getScene().isDraped(), names(studio.layers.getVisible()));
        ui(() -> studio.layers.remove(people));
        said.clear();
        run("layer.all");
        settled();
        report("„Alle zeigen“ holt die vier Kacheln zurück", studio.layers.getVisible().size() == 4 && studio.canvas.getScene().getParts().size() == 4,
                names(studio.layers.getVisible()));
    }

    /**
     * In EPSG:3413 läuft der Meridian 45° West senkrecht, jeder andere um seinen Abstand davon gedreht: Auf 15,7° Ost zeigt
     * Norden 60,7° nach links. In UTM 32 ist es an der Prüfstelle weniger als ein Grad.
     */
    private static void northArrow() throws Exception {
        open("nw");
        double[] c = studio.map.getCentre();
        double[] p = studio.stage.getFrame().toMap(c[0], c[1]);
        double[] ll = CrsRegistry.find(25832).toLonLat(p[0], p[1]);
        double utm = -Math.toDegrees(Math.atan(Math.tan(Math.toRadians(ll[0] - 9)) * Math.sin(Math.toRadians(ll[1]))));
        double[] seen = {arrow(studio.map), 0, 0};
        open("polar");
        seen[1] = arrow(studio.map);
        ui(() -> studio.canvas.getViewMatrix().setYawDegrees(20));
        ui(() -> studio.canvas.getViewMatrix().setPitchDegrees(0));
        settled();
        seen[2] = arrow(studio.canvas);
        double polar = -(POLAR[0] + 45);
        report(String.format(Locale.GERMANY, "Der Nordpfeil zeigt nach geografisch Nord: in UTM %.1f°, in EPSG:3413 %.1f° auf der Karte und %.1f° im Gelände, das um 20° gedreht ist",
                seen[0], seen[1], seen[2]), Math.abs(seen[0] - utm) < 1 && Math.abs(seen[1] - polar) < 1 && Math.abs(seen[2] - (polar - 20)) < 1,
                java.util.Arrays.toString(seen) + " statt " + utm + ", " + polar + ", " + (polar - 20));
        double exact = studio.stage.getFrame().northAngle(studio.map.getCentre()[0], studio.map.getCentre()[1]);
        report(String.format(Locale.GERMANY, "Der Winkel selbst stimmt auf %.4f°", Math.abs(exact - polar)), Math.abs(exact - polar) < 0.01, exact + " statt " + polar);
        ui(() -> studio.layers.remove(layer("polar")));
        run("layer.all");
        settled();
    }

    /** Liest die Richtung des Nordpfeils aus der achtfach vergrößerten Ecke: Die helle Hälfte liegt links, die dunkle rechts von ihm. */
    private static double arrow(Component view) throws Exception {
        double[][] half = new double[2][3];
        ui(() -> {
            BufferedImage corner = new BufferedImage(512, 512, BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = corner.createGraphics();
            g.scale(8, 8);
            g.translate(76 - view.getWidth(), -12);
            view.paint(g);
            g.dispose();
            for (int y = 0; y < 512; y++) {
                for (int x = 0; x < 512; x++) {
                    int v = corner.getRGB(x, y) & 0xFFFFFF;
                    int k = v == 0xF1D58A ? 0 : v == 0xA8772A ? 1 : -1;
                    if (k >= 0) {
                        half[k][0] += x;
                        half[k][1] += y;
                        half[k][2]++;
                    }
                }
            }
        });
        double dx = half[1][0] / half[1][2] - half[0][0] / half[0][2];
        double dy = half[1][1] / half[1][2] - half[0][1] / half[0][2];
        return Math.toDegrees(Math.atan2(dy, dx));
    }

    // ------------------------------------------------------------------ Liste

    private static void layers() throws Exception {
        ui(() -> studio.layers.setActive(layer("nw")));
        run("layer.duplicate");
        run("layer.duplicate");
        settled();
        report("Duplikate bekommen eigene Namen", layer("nw (2)") != null && layer("nw (3)") != null, names(studio.layers.getLayers()));
        ui(() -> {
            studio.layers.remove(layer("nw (2)"));
            studio.layers.remove(layer("nw (3)"));
            studio.layers.setActive(layer("nw"));
        });
        int before = studio.layers.getLayers().indexOf(layer("nw"));
        run("layer.up");
        settled();
        report("Umordnen ändert die Reihenfolge in Liste und Szene", studio.layers.getLayers().indexOf(layer("nw")) == before - 1
                && studio.canvas.getScene().getParts().get(before - 1).layer() == layer("nw"), names(studio.layers.getLayers()));

        int count = studio.layers.size();
        open("nw", "no");
        report("Was schon offen ist, wird ausgewählt statt doppelt geöffnet", studio.layers.size() == count && studio.layers.getActive() == layer("no"),
                names(studio.layers.getLayers()));

        said.clear();
        ui(() -> window.open(List.of(dir.resolve("gibt es nicht.tif").toFile())));
        until(() -> layer("gibt es nicht").getState() == Layer.State.FAILED);
        Layer gone = layer("gibt es nicht");
        report("Eine fehlende Datei bleibt mit Begründung in der Liste, alles andere weiter im Bild",
                gone.getError().startsWith("Die Datei gibt es nicht") && !said.isEmpty() && studio.canvas.getScene().getParts().size() == 4, gone.getError());
        ui(() -> studio.loader.setSource(gone, Layer.Source.of(file("so"))));
        settled();
        report("Ihr lässt sich eine andere Datei zuordnen", gone.isReady() && gone.getName().equals("so") && studio.canvas.getScene().getParts().size() == 5, gone.getError());

        Path folder = Files.createDirectories(dir.resolve("Ablage"));
        Files.writeString(folder.resolve("Notiz.txt"), "kein Raster");
        Files.copy(file("nw").toPath(), folder.resolve("b.tif"));
        Files.copy(file("no").toPath(), folder.resolve("a.TIFF"));
        run("project.new");
        FileDrop drop = new FileDrop(studio, window::open);
        ui(() -> drop.accept(List.of(folder.toFile())));
        settled();
        report("Ein Ordner, auf das Fenster gezogen, öffnet die Raster darin", studio.layers.size() == 2 && studio.canvas.getScene().getParts().size() == 2,
                names(studio.layers.getLayers()));
        said.clear();
        ui(() -> drop.accept(List.of(folder.resolve("Notiz.txt").toFile())));
        report("Eine Textdatei wird mit einer Meldung abgelehnt", studio.layers.size() == 2 && said.size() == 1, said);
        run("project.new");
    }

    // ------------------------------------------------------------------ Sitzung

    private static void sessions() throws Exception {
        open("nw", "no", "so grad");
        ui(() -> {
            studio.layers.setActive(layer("no"));
            studio.layers.rename(layer("no"), "Nordost, geprüft");
            studio.layers.setVisible(layer("nw"), false);
            studio.loader.setPalette(layer("so grad"), "Viridis (eingebaut)");
            studio.stage.setExaggeration(2.5f);
        });
        settled();
        ui(() -> {
            studio.canvas.setYaw(211);
            studio.canvas.zoomIn();
            studio.canvas.zoomIn();
            studio.canvas.pan(40, -25);
        });
        Thread.sleep(250);
        settled();
        ViewState[] v = new ViewState[2];
        String[] content = new String[2];
        File f = dir.resolve("Harburg." + Project.EXTENSION).toFile();
        ui(() -> {
            v[0] = studio.getView();
            studio.saveProject(f);
            content[0] = studio.snapshot().content();
        });
        report("Nach dem Speichern gilt das Projekt als unverändert, nach einer Änderung nicht mehr", changes(), "falsch gemerkt");
        run("project.new");
        until(() -> studio.canvas.getScene() == null);
        report("„Neues Projekt“ räumt auf", studio.layers.isEmpty() && studio.getProjectFile() == null, names(studio.layers.getLayers()));
        ui(() -> studio.openProject(f));
        settled();
        Thread.sleep(250);
        ui(() -> {
            v[1] = studio.getView();
            content[1] = studio.snapshot().content();
        });
        report("Wieder geöffnet sind Ebenen, Reihenfolge, Namen, Paletten und Sichtbarkeit dieselben",
                content[0].equals(content[1]) && studio.layers.getActive() == layer("Nordost, geprüft") && !studio.isModified(), content[1]);
        report("Auch der Blick ist derselbe", same(v[0], v[1]));

        Random r = new Random(8);
        String text = Files.readString(f.toPath());
        Path broken = dir.resolve("Beschädigt." + Project.EXTENSION);
        for (int i = 0; i < 80; i++) {
            Files.writeString(broken, damage(text, r));
            ui(() -> studio.openProject(broken.toFile()));
            if (i % 4 == 0) {
                settled();
            }
        }
        ui(() -> studio.openProject(f));
        boolean calm = settled();
        Thread.sleep(250);
        ui(() -> {
            v[1] = studio.getView();
            content[1] = studio.snapshot().content();
        });
        report("80 beschädigte Projekte im Programm geöffnet, danach steht das heile wieder da wie zuvor",
                !calm ? "nicht zur Ruhe gekommen" : !content[0].equals(content[1]) ? content[1] : same(v[0], v[1]));

        ui(() -> window.remember());
        Studio[] next = new Studio[1];
        Studio first = studio;
        StudioWindow old = window;
        ui(() -> {
            next[0] = new Studio(new StudioSettings(dir.resolve("Einstellungen").toFile()));
            next[0].canvas.setSize(first.canvas.getSize());
            next[0].map.setSize(first.map.getSize());
            next[0].start(List.of());
        });
        studio = next[0];
        settled();
        Thread.sleep(250);
        ui(() -> {
            v[1] = studio.getView();
            content[1] = studio.snapshot().content();
        });
        report("Der nächste Programmstart macht dort weiter", !content[0].equals(content[1]) ? content[1] : !f.equals(studio.getProjectFile()) ? "ohne Projekt" : same(v[0], v[1]));
        ui(() -> studio.layers.clear());
        studio = first;
        window = old;
        run("project.new");
    }

    private static boolean changes() throws Exception {
        boolean[] b = new boolean[4];
        ui(() -> {
            b[0] = studio.isModified();
            studio.layers.setVisible(layer("nw"), true);
            b[1] = studio.isModified();
            studio.layers.setVisible(layer("nw"), false);
            b[2] = studio.isModified();
            studio.canvas.setYaw(studio.canvas.getViewMatrix().getYawDegrees());
            b[3] = studio.isModified();
        });
        return !b[0] && b[1] && !b[2] && !b[3];
    }

    private static String same(ViewState a, ViewState b) {
        boolean good = b != null && a.reference().getName().equals(b.reference().getName()) && Math.abs(a.yaw() - b.yaw()) < 0.01 && Math.abs(a.pitch() - b.pitch()) < 0.01
                && Math.abs(a.across() / b.across() - 1) < 0.01 && Math.abs(a.exaggeration() - b.exaggeration()) < 0.001
                && Math.hypot(a.x() - b.x(), a.y() - b.y()) < a.across() / 200;
        return good ? "" : a + " statt " + b;
    }

    // ------------------------------------------------------------------ Dauerlauf

    private static void endurance() throws Exception {
        Random r = new Random(2026);
        String[] files = {"nw", "no", "sw", "so", "so grad", "weit", "einwohner", "ohne lage", "gibt es nicht"};
        int steps = 0;
        for (long end = System.nanoTime() + 5_000_000_000L; System.nanoTime() < end; steps++) {
            int what = r.nextInt(13);
            int i = r.nextInt(1000);
            File f = file(files[i % files.length]);
            ui(() -> {
                LayerStack all = studio.layers;
                Layer l = all.isEmpty() ? null : all.getLayers().get(i % all.size());
                if (l == null || what == 0) {
                    studio.open(List.of(f));
                    return;
                }
                switch (what) {
                    case 1 -> all.remove(l);
                    case 2 -> studio.setVisible(l, !l.isVisible());
                    case 3 -> all.move(l, i % all.size());
                    case 4 -> studio.loader.load(l);
                    case 5 -> studio.loader.setPalette(l, i % 2 == 0 ? "Glut (eingebaut)" : PALETTE);
                    case 6 -> studio.stage.setExaggeration(0.5f + i / 200f);
                    case 7 -> studio.canvas.rotate(i, i % 7 - 3);
                    case 8 -> studio.stage.setCommonRange(i % 2 == 0);
                    case 9 -> studio.loader.setSource(l, Layer.Source.of(f));
                    case 10 -> {
                        if (all.size() < 8) {
                            studio.duplicate(l);
                        }
                    }
                    case 11 -> studio.canvas.zoomIn();
                    default -> {
                        if (i < 100) {
                            studio.newProject();
                        }
                    }
                }
            });
            Thread.sleep(r.nextInt(15));
        }
        boolean good = settled();
        report(steps + " zufällige Handgriffe in schneller Folge; danach zeigen Karte und Szene genau die sichtbaren Ebenen", good,
                names(studio.layers.getVisible()) + " sichtbar, Szene: " + studio.canvas.getScene());
        List<Layer> v = studio.layers.getVisible();
        boolean together = v.stream().allMatch(a -> v.stream().allMatch(b -> a == b || com.dan.layer.SceneFrame.conflict(a, b) == null));
        report("Sichtbar ist nur, was zusammenpasst", together, names(v));
    }
}
