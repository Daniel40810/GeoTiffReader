package com.dan.studio;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Robot;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.event.MouseWheelEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import javax.swing.JComboBox;
import javax.swing.JList;
import javax.swing.JRootPane;
import javax.swing.RootPaneContainer;
import javax.swing.SwingUtilities;
import javax.swing.ToolTipManager;
import javax.swing.plaf.basic.BasicSliderUI;
import javax.swing.plaf.basic.ComboPopup;
import javax.swing.text.JTextComponent;

import com.dan.f3dterrain.F3DRenderer;
import com.dan.f3dterrain.F3DScene;
import com.dan.f3dterrain.F3DTerrainCanvas;
import com.dan.f3dterrain.F3DViewMatrix;
import com.dan.fslider.FSlider;
import com.dan.layer.Layer;
import com.dan.map.MapCanvas;
import com.dan.map.MapRenderer;

/**
 * Regie der Erklärvideos: startet das Programm, bedient es mit Maus und Befehlen und nimmt nach jedem Schritt ein Bild
 * des Fensters auf.
 *
 * <p>Aufgenommen wird nicht der Bildschirm, sondern das Fenster malt sich {@link #MASS}-fach vergrößert in ein Bild
 * (3072 × 1728 bei 1536 × 864). Karte und Gelände rechnen ihr Bild dafür mit denselben Zeichnern in dieser Feinheit, so
 * bleiben sie auch im Zoom scharf. Bewegungen entstehen Bild für Bild: Jedes wartet, bis beide Ansichten fertig sind, wie
 * lange das dauert, spielt keine Rolle. Mauszeiger, Zoom, Untertitel und Ton setzt danach der Schnitt
 * ({@code tools/erklaervideos/schnitt.py}).</p>
 *
 * <p>Eine Folge ist eine Unterklasse mit {@link #drehen()}. Ausgabe: {@code platten/*.jpg} und {@code aufnahme.json} im
 * Ordner aus {@code -Dfilm.ziel}.</p>
 */
abstract class Regie {

    /** Vergrößerung der Aufnahme gegenüber der Oberfläche. */
    static final int MASS = 2;
    static final int BREITE = 1536;
    static final int HOEHE = 864;
    /** Bilder je Sekunde einer Bewegung, wie im Film. */
    static final int TAKT = 30;

    private final File ziel;
    /** Der Heimordner für diese Aufnahme. */
    protected final File heim;
    private final ExecutorService schreiber = Executors.newFixedThreadPool(2);
    private final Map<String, Rectangle> orte = new LinkedHashMap<>();
    private final Map<String, Integer> reihen = new LinkedHashMap<>();
    private byte[] zuletzt;
    protected Robot robot;
    protected Studio studio;
    protected StudioWindow window;

    Regie(File ziel, File heim) {
        this.ziel = ziel;
        this.heim = heim;
    }

    /** Die Schritte und Bilder dieser Folge. */
    abstract void drehen() throws Exception;

    /** Einstellungen vor dem Start. */
    void einrichten(StudioSettings s) { }

    static void start(Callable<Regie> r) throws Exception {
        int ende = 1;
        try {
            Regie x = r.call();
            x.aufbauen();
            x.drehen();
            x.abschliessen();
            ende = 0;
        } catch (Throwable t) {
            t.printStackTrace();
        }
        System.exit(ende);
    }

    static File ordner(String property) {
        String p = System.getProperty(property);
        if (p == null || p.isBlank()) {
            throw new IllegalArgumentException("-D" + property + " fehlt");
        }
        File f = new File(p);
        f.mkdirs();
        return f;
    }

    private void aufbauen() throws Exception {
        new File(ziel, "platten").mkdirs();
        System.setProperty("awt.useSystemAAFontSettings", "on");
        Locale.setDefault(Locale.GERMANY);
        MouseEvent.getMouseModifiersText(0);
        ToolTipManager.sharedInstance().setEnabled(false);
        robot = new Robot();
        robot.setAutoDelay(4);
        robot.mouseMove(BREITE / 2, HOEHE - 2);
        edt(() -> {
            StudioSettings s = new StudioSettings(new File(heim, ".geotiffstudio"));
            s.setStart(StudioSettings.Start.EMPTY);
            s.raw().setze("thema", "nautik");
            s.raw().setze("fenster.maximiert", "false");
            einrichten(s);
            studio = new Studio(s);
            window = new StudioWindow(studio);
            // Unter Windows malt das Programm mit Segoe UI; anderswo vertritt sie die maßgleiche Selawik
            String schrift = System.getProperty("film.schrift");
            if (schrift != null) {
                com.dan.fstyle.FTheme.getInstance().setFontFamily(schrift);
            }
            window.open(new String[0]);
            window.frame.setBounds(0, 0, BREITE, HOEHE);
        });
        ruhe(1500);
    }

    private void abschliessen() throws Exception {
        schreiber.shutdown();
        schreiber.awaitTermination(5, TimeUnit.MINUTES);
        StringBuilder s = new StringBuilder("{\n  \"mass\": ").append(MASS).append(",\n  \"breite\": ").append(BREITE).append(",\n  \"hoehe\": ")
                .append(HOEHE).append(",\n  \"reihen\": {");
        String trenn = "\n";
        for (Map.Entry<String, Integer> e : reihen.entrySet()) {
            s.append(trenn).append("    \"").append(e.getKey()).append("\": ").append(e.getValue());
            trenn = ",\n";
        }
        s.append("\n  },\n  \"orte\": {");
        trenn = "\n";
        for (Map.Entry<String, Rectangle> e : orte.entrySet()) {
            Rectangle r = e.getValue();
            s.append(trenn).append(String.format(Locale.ROOT, "    \"%s\": [%d, %d, %d, %d]", e.getKey(), r.x, r.y, r.width, r.height));
            trenn = ",\n";
        }
        s.append("\n  }\n}\n");
        Files.write(new File(ziel, "aufnahme.json").toPath(), s.toString().getBytes(StandardCharsets.UTF_8));
        System.out.println(reihen.values().stream().mapToInt(Integer::intValue).sum() + " Bilder, " + orte.size() + " Orte");
    }

    /** Legt eine der mitgelieferten Dateien in den Heimordner, als läge sie dort seit je. */
    protected File karte(String name) throws IOException {
        File datei = new File(heim, "Karten/" + name);
        datei.getParentFile().mkdirs();
        Files.copy(new File(System.getProperty("film.werkzeug", "tools/erklaervideos"), "daten/" + name).toPath(), datei.toPath(),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        return datei;
    }

    // ------------------------------------------------------------------ Aufnehmen

    /** Ein Bild des ruhenden Fensters unter diesem Namen. */
    protected void bild(String name) throws Exception {
        reihen.put(name, 0);
        aufnehmen(name, false);
        System.out.println("Bild " + name);
    }

    /** Bilder in dem Tempo, in dem das Programm von selbst weiterkommt, bis {@code fertig}; gleiche fallen weg. */
    protected void bewegung(String name, BooleanSupplier fertig, int grenze) throws Exception {
        reihen.put(name, 0);
        for (int i = 0; i < grenze; i++) {
            boolean ende = holen(fertig::getAsBoolean);
            aufnehmen(name, true);
            if (ende) {
                break;
            }
        }
        System.out.println("Bewegung " + name + ": " + reihen.get(name));
    }

    /** Ein Schritt einer Bewegung: vom Anteil {@code von} bis zum Anteil {@code bis} des ganzen Weges. */
    protected interface Schritt {
        void gehe(double von, double bis) throws Exception;
    }

    /**
     * Eine Bewegung von {@code sekunden} Dauer, Bild für Bild: weich anfahren, weich anhalten. Das erste Bild zeigt den
     * Anfang, das letzte das Ende; dieselbe Kurve fährt {@code Film.zieh} im Schnitt.
     */
    protected void fahrt(String name, double sekunden, Schritt schritt) throws Exception {
        int n = (int) Math.round(sekunden * TAKT);
        reihen.put(name, 0);
        double vorher = 0;
        for (int i = 0; i <= n; i++) {
            double q = (double) i / n;
            double p = q * q * (3 - 2 * q);
            if (i > 0) {
                schritt.gehe(vorher, p);
            }
            vorher = p;
            ruhig();
            aufnehmen(name, false);
        }
        System.out.println("Fahrt " + name + ": " + (n + 1));
    }

    private boolean aufnehmen(String name, boolean nurNeues) throws Exception {
        BufferedImage b = foto();
        byte[] roh = ((DataBufferByte) b.getRaster().getDataBuffer()).getData();
        if (nurNeues && zuletzt != null && java.util.Arrays.equals(roh, zuletzt)) {
            return false;
        }
        zuletzt = roh;
        int nr = reihen.merge(name, 1, Integer::sum);
        File f = new File(new File(ziel, "platten"), String.format("%s_%03d.jpg", name, nr));
        schreiber.submit(() -> {
            ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
            try (OutputStream o = Files.newOutputStream(f.toPath()); ImageOutputStream io = ImageIO.createImageOutputStream(o)) {
                ImageWriteParam p = w.getDefaultWriteParam();
                p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                p.setCompressionQuality(0.95f);
                w.setOutput(io);
                w.write(null, new IIOImage(b, null, null), p);
            } catch (IOException x) {
                x.printStackTrace();
            } finally {
                w.dispose();
            }
        });
        return true;
    }

    /** Hauptfenster und alles, was darüber offen ist, vergrößert gemalt. */
    private BufferedImage foto() throws Exception {
        BufferedImage b = new BufferedImage(BREITE * MASS, HOEHE * MASS, BufferedImage.TYPE_3BYTE_BGR);
        holen(() -> {
            Graphics2D g = b.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setColor(new Color(0x07101A));
            g.fillRect(0, 0, b.getWidth(), b.getHeight());
            g.scale(MASS, MASS);
            scharf(() -> malen(g, window.frame));
            // erst, was über dem Hauptfenster aufklappt, dann die Dialoge, darüber deren Auswahllisten
            for (int ebene = 0; ebene < 3; ebene++) {
                for (Window w : Window.getWindows()) {
                    int e = w instanceof Dialog ? 1 : w.getOwner() instanceof Dialog ? 2 : 0;
                    if (w.isShowing() && w != window.frame && e == ebene) {
                        malen(g, w);
                    }
                }
            }
            g.dispose();
            return null;
        });
        return b;
    }

    private static void malen(Graphics2D g, Window w) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.translate(w.getX(), w.getY());
        if (w instanceof RootPaneContainer c) {
            JRootPane r = c.getRootPane();
            g2.translate(r.getX(), r.getY());
            r.paint(g2);
        } else {
            w.paint(g2);
        }
        g2.dispose();
    }

    // ------------------------------------------------------------------ Karte und Gelände in der Feinheit der Aufnahme

    private Object grossesGelaende;

    /** Malt, während beide Ansichten statt ihres Bildes eines in {@link #MASS}-facher Feinheit zeigen. */
    private void scharf(Runnable malen) throws Exception {
        F3DTerrainCanvas c = studio.canvas;
        Field vorn = feld(F3DTerrainCanvas.class, "front");
        Field laeuft = feld(F3DTerrainCanvas.class, "renderInProgress");
        Field wartet = feld(F3DTerrainCanvas.class, "renderQueued");
        Object gelaende = vorn.get(c);
        boolean mitGelaende = c.isShowing() && gelaende != null && c.getScene() != null && !laeuft.getBoolean(c);
        Field karteVorn = feld(MapCanvas.class, "front");
        Object karte = karteVorn.get(studio.map);
        boolean mitKarte = studio.map.isShowing() && karte != null && studio.map.hasContent();
        try {
            if (mitGelaende) {
                vorn.set(c, gelaende(c));
                laeuft.setBoolean(c, true); // sonst bestellte das Malen gleich wieder eines in gewöhnlicher Größe
            }
            if (mitKarte) {
                karteVorn.set(studio.map, karte(karte));
            }
            malen.run();
        } finally {
            if (mitGelaende) {
                vorn.set(c, gelaende);
                laeuft.setBoolean(c, false);
                wartet.setBoolean(c, false);
            }
            if (mitKarte) {
                karteVorn.set(studio.map, karte);
            }
        }
    }

    private Object gelaende(F3DTerrainCanvas c) throws Exception {
        int w = c.getWidth() * MASS;
        int h = c.getHeight() * MASS;
        Class<?> art = Class.forName("com.dan.f3dterrain.F3DFrame");
        if (grossesGelaende == null || feld(art, "width").getInt(grossesGelaende) != w || feld(art, "height").getInt(grossesGelaende) != h) {
            Constructor<?> neu = art.getDeclaredConstructor(int.class, int.class);
            neu.setAccessible(true);
            grossesGelaende = neu.newInstance(w, h);
        }
        var kopie = F3DViewMatrix.class.getDeclaredMethod("copy");
        kopie.setAccessible(true);
        F3DViewMatrix blick = (F3DViewMatrix) kopie.invoke(c.getViewMatrix());
        blick.setFitScale(c.getViewMatrix().getFitScale() * MASS);
        blick.setScreenCenter(w / 2, h / 2);
        var zeichne = F3DRenderer.class.getDeclaredMethod("render", art, F3DScene.class, F3DViewMatrix.class);
        zeichne.setAccessible(true);
        zeichne.invoke(c.getRenderer(), grossesGelaende, c.getScene(), blick);
        return grossesGelaende;
    }

    @SuppressWarnings("unchecked")
    private Object karte(Object jetzt) throws Exception {
        MapCanvas m = studio.map;
        double x = feld(MapCanvas.class, "centreX").getDouble(m);
        double y = feld(MapCanvas.class, "centreY").getDouble(m);
        double scale = feld(MapCanvas.class, "scale").getDouble(m);
        var items = (List<MapRenderer.Item>) feld(MapCanvas.class, "items").get(m);
        MapRenderer.Light licht = studio.stage.isLight() ? new MapRenderer.Light(studio.stage.getAzimuth(), studio.stage.getAltitude()) : null;
        MapRenderer.Region r = MapRenderer.Region.around(x, y, 1 / (scale * MASS), m.getWidth() * MASS + 2 * MASS, m.getHeight() * MASS + 2 * MASS);
        BufferedImage bild = MapRenderer.render(r, items, licht, () -> false);
        Class<?> art = jetzt.getClass();
        Constructor<?> neu = art.getDeclaredConstructors()[0];
        neu.setAccessible(true);
        return neu.newInstance(bild, r, feld(art, "frame").get(jetzt), feld(art, "numbers").get(jetzt));
    }

    /** Die Stelle im Gelände, an der diese Zelle der ersten Ebene zu sehen ist, in Bildpunkten der Ansicht. */
    protected double[] imGelaende(double spalte, double zeile) throws Exception {
        double[] n = naechste(spalte, zeile);
        if (n[2] > 5) {
            throw new IllegalStateException("Zelle " + spalte + " | " + zeile + " ist verdeckt, die nächste liegt " + n[2] + " Zellen daneben");
        }
        return n;
    }

    /** Die erste dieser Zellen, die im Gelände nicht verdeckt ist. */
    protected int[] sichtbar(int[][] zellen) throws Exception {
        for (int[] z : zellen) {
            if (naechste(z[0], z[1])[2] <= 5) {
                return z;
            }
        }
        throw new IllegalStateException("Alle Zellen sind verdeckt");
    }

    /** Bildpunkt, der dieser Zelle am nächsten kommt, und wie viele Zellen er daneben liegt. */
    private double[] naechste(double spalte, double zeile) throws Exception {
        return holen(() -> {
            F3DTerrainCanvas c = studio.canvas;
            Object bild = feld(F3DTerrainCanvas.class, "front").get(c);
            var at = bild.getClass().getDeclaredMethod("at", int.class, int.class);
            at.setAccessible(true);
            var ort = c.getScene().getParts().get(0).place();
            double[] best = {Double.NaN, Double.NaN, Double.MAX_VALUE};
            for (int y = 0; y < c.getHeight(); y += 2) {
                for (int x = 0; x < c.getWidth(); x += 2) {
                    Object h = at.invoke(bild, x, y);
                    if (h == null) {
                        continue;
                    }
                    double[] z = ort.cell(feld(h.getClass(), "x").getDouble(h), feld(h.getClass(), "y").getDouble(h));
                    double d = Math.hypot(z[0] - spalte, z[1] - zeile);
                    if (d < best[2]) {
                        best = new double[] {x, y, d};
                    }
                }
            }
            return best;
        });
    }

    /** Merkt sich, wo im Gelände das Kreuz steht, das den Mauszeiger der Karte zeigt. */
    protected void kreuz(String name) throws Exception {
        Point p = holen(() -> {
            var stelle = F3DTerrainCanvas.class.getDeclaredMethod("toScreen", double[].class);
            stelle.setAccessible(true);
            return (Point) stelle.invoke(studio.canvas, feld(F3DTerrainCanvas.class, "twin").get(studio.canvas));
        });
        ort(name, flaeche(studio.canvas, new Rectangle(p.x - 20, p.y - 20, 40, 40)));
    }

    /** Dieselbe Stelle auf der Karte. */
    protected double[] aufDerKarte(double spalte, double zeile) throws Exception {
        return holen(() -> {
            double[] p = new double[2];
            studio.canvas.getScene().getParts().get(0).place().model(spalte, zeile, p);
            double[] anfang = studio.map.toModel(0, 0);
            double[] eins = studio.map.toModel(1, 1);
            return new double[] {(p[0] - anfang[0]) / (eins[0] - anfang[0]), (p[1] - anfang[1]) / (eins[1] - anfang[1])};
        });
    }

    private static Field feld(Class<?> c, String name) throws NoSuchFieldException {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }

    // ------------------------------------------------------------------ Orte

    /** Merkt sich eine Fläche in Koordinaten des Fensters. */
    protected void ort(String name, Rectangle r) {
        orte.put(name, r);
    }

    protected Rectangle ort(String name, Component c) throws Exception {
        Rectangle r = flaeche(c, null);
        ort(name, r);
        return r;
    }

    /** Ein Punkt in einem Bauteil, als Fläche ohne Ausdehnung. */
    protected Rectangle punkt(String name, Component c, double x, double y) throws Exception {
        Rectangle r = flaeche(c, new Rectangle((int) Math.round(x), (int) Math.round(y), 0, 0));
        ort(name, r);
        return r;
    }

    /** Die Fläche eines Bauteils oder eines Teils davon auf dem Schirm (gleich Fenster: Es beginnt bei 0, 0). */
    protected static Rectangle flaeche(Component c, Rectangle teil) throws Exception {
        return holen(() -> {
            Rectangle r = teil == null ? new Rectangle(0, 0, c.getWidth(), c.getHeight()) : new Rectangle(teil);
            Point p = c.getLocationOnScreen();
            r.translate(p.x, p.y);
            return r;
        });
    }

    /** Alle Bauteile dieser Klasse unter {@code c}. */
    protected static <T extends Component> List<T> alle(Container c, Class<T> k) {
        List<T> l = new ArrayList<>();
        for (Component x : c.getComponents()) {
            if (k.isInstance(x)) {
                l.add(k.cast(x));
            }
            if (x instanceof Container y) {
                l.addAll(alle(y, k));
            }
        }
        return l;
    }

    // ------------------------------------------------------------------ Bedienen

    /** Führt einen Befehl aus, wie seine Taste oder sein Menüpunkt. */
    protected void befehl(String id) throws Exception {
        edt(() -> window.getCommands().finde(id).ausfuehren());
        ruhig();
    }

    /** Führt einen Befehl aus und nimmt das Ergebnis unter {@code name} auf. */
    protected void befehl(String id, String name) throws Exception {
        befehl(id);
        bild(name);
    }

    /** Stößt einen Befehl an, der ein Fenster öffnet und wartet, bis es zugeht. */
    protected void fenster(String id) throws Exception {
        SwingUtilities.invokeLater(() -> window.getCommands().finde(id).ausfuehren());
        for (int i = 0; i < 100 && holen(() -> dialog() == null); i++) {
            Thread.sleep(50);
        }
        ruhe(600);
    }

    /** Trägt im obersten Fenster als Ziel D:\Karten\NAME ein, wie es unter Windows aussieht; gesucht wird das Feld mit dieser Endung. */
    protected void ziel(String name) throws Exception {
        setzeZiel("D:\\Karten\\" + name);
    }

    /** Trägt im obersten Fenster ein Ziel ein, in das Feld, das schon eine Datei dieser Art nennt. */
    protected void setzeZiel(String pfad) throws Exception {
        String endung = pfad.substring(pfad.lastIndexOf('.'));
        edt(() -> {
            for (JTextComponent t : alle((Container) dialog(), JTextComponent.class)) {
                if (t.getText().endsWith(endung)) {
                    t.setText(pfad);
                }
            }
        });
        ruhe(100);
    }

    /** Kürzt den Weg im Dateifenster so, wie er unter Windows aussieht: D: > Karten. */
    protected void windowsWeg() throws Exception {
        Container weg = teil(dialog(), "breadcrumbBar");
        edt(() -> {
            Component[] c = weg.getComponents();
            for (int i = 0; i < c.length; i++) {
                if (c[i] instanceof JLabel l && (i == 0 || l.getText().equals("home") || l.getText().equals(heim.getName()))) {
                    if (i == 0) {
                        l.setText("D:");
                    } else {
                        l.setVisible(false);
                        c[i - 1].setVisible(false);
                    }
                }
            }
        });
        ruhe(200);
    }

    /** Dreht das Gelände mit gedrückter Maustaste; Zeigerstellen NAME_von und NAME_bis. */
    protected void drehe(String name, double x, double y, double dx, double dy, double yaw, double pitch, double sekunden) throws Exception {
        F3DTerrainCanvas c = studio.canvas;
        punkt(name + "_von", c, x, y);
        punkt(name + "_bis", c, x + dx, y + dy);
        zeiger(c, x, y);
        maus(c, MouseEvent.MOUSE_PRESSED, x, y, 1, 1);
        fahrt(name, sekunden, (a, b) -> {
            edt(() -> c.rotate((float) (yaw * (b - a)), (float) (pitch * (b - a))));
            zeiger(c, x + dx * b, y + dy * b);
        });
        maus(c, MouseEvent.MOUSE_RELEASED, x + dx, y + dy, 1, 1);
        ruhig();
    }

    /** Vergrößert eine Ansicht mit dem Mausrad; die Stelle heißt NAME_hier. */
    protected void vergroessere(String name, Component c, double x, double y, double rasten, double sekunden) throws Exception {
        punkt(name + "_hier", c, x, y);
        zeiger(c, x, y);
        fahrt(name, sekunden, (a, b) -> rad(c, x, y, rasten * (b - a)));
    }

    /** Klickt die Ecken auf der Karte an und schließt ab; Stellen NAME_0 …, dazwischen Fahrten NAME_1 … */
    protected void zeichne(String name, int[][] zellen, double sekunden) throws Exception {
        double[][] p = new double[zellen.length][];
        for (int i = 0; i < p.length; i++) {
            p[i] = aufDerKarte(zellen[i][0], zellen[i][1]);
            punkt(name + "_" + i, studio.map, p[i][0], p[i][1]);
        }
        zeiger(studio.map, p[0][0], p[0][1]);
        bild(name + "_vor");
        druecke();
        for (int i = 1; i < p.length; i++) {
            double[] von = p[i - 1];
            double[] bis = p[i];
            fahrt(name + "_" + i, sekunden, (a, b) -> zeiger(studio.map, von[0] + (bis[0] - von[0]) * b, von[1] + (bis[1] - von[1]) * b));
            druecke();
        }
        befehl("measure.finish");
        ruhe(500);
        ruhig();
    }

    /** Wartet, bis ein anderes Fenster als dieses oben liegt. */
    protected Window naechstes(Window bisher) throws Exception {
        for (int i = 0; i < 200; i++) {
            Window w = holen(Regie::dialog);
            if (w != bisher) {
                ruhe(500);
                return w;
            }
            Thread.sleep(50);
        }
        throw new IllegalStateException("Es kommt kein anderes Fenster");
    }

    /** Wartet, bis eine Bedingung im Oberflächen-Thread gilt. */
    protected void bis(java.util.concurrent.Callable<Boolean> bedingung) throws Exception {
        for (int i = 0; i < 1200; i++) {
            if (holen(bedingung)) {
                ruhe(300);
                return;
            }
            Thread.sleep(50);
        }
        throw new IllegalStateException("Darauf wartet die Regie vergeblich");
    }

    /** Der Knopf eines Befehls in der Werkzeugleiste. */
    protected CommandButton werkzeug(String id) throws Exception {
        for (CommandButton b : holen(() -> alle((Container) window.frame.getRootPane(), CommandButton.class))) {
            if (id.equals(teil(b, "id")) && holen(b::isShowing)) {
                return b;
            }
        }
        throw new IllegalStateException("Kein Knopf für " + id);
    }

    /** Der sichtbare Knopf im obersten Fenster, dessen Aufschrift so beginnt. */
    protected Component knopf(String anfang) throws Exception {
        return holen(() -> alle((Container) dialog(), AbstractButton.class).stream()
                .filter(b -> b.isShowing() && b.getText() != null && b.getText().startsWith(anfang)).findFirst().orElseThrow());
    }

    /** Ein Mausereignis in einer Ansicht; {@code taste}: 0 = keine, 1 = links, 3 = rechts. */
    protected void maus(Component c, int art, double x, double y, int taste, int klicks) throws Exception {
        int maske = taste == 1 ? InputEvent.BUTTON1_DOWN_MASK : taste == 3 ? InputEvent.BUTTON3_DOWN_MASK : 0;
        edt(() -> c.dispatchEvent(new MouseEvent(c, art, System.currentTimeMillis(), art == MouseEvent.MOUSE_RELEASED ? 0 : maske, (int) Math.round(x),
                (int) Math.round(y), klicks, false, taste == 1 ? MouseEvent.BUTTON1 : taste == 3 ? MouseEvent.BUTTON3 : MouseEvent.NOBUTTON)));
    }

    /** Setzt den wirklichen Mauszeiger auf diese Stelle; das Programm fragt ihn, in welcher Ansicht er steht. */
    protected void zeiger(Component c, double x, double y) throws Exception {
        Rectangle r = flaeche(c, new Rectangle((int) Math.round(x), (int) Math.round(y), 0, 0));
        robot.mouseMove(r.x, r.y);
        ruhe(25);
    }

    /** Stellt den Mauszeiger an den unteren Rand, wo er nichts berührt. */
    protected void parken() throws Exception {
        robot.mouseMove(BREITE / 2, HOEHE - 2);
        ruhe(120);
        ruhig();
    }

    /** Dreht das Mausrad um {@code rasten}, auch um Bruchteile; negativ: näher heran. */
    protected void rad(Component c, double x, double y, double rasten) throws Exception {
        edt(() -> {
            Point p = c.getLocationOnScreen();
            c.dispatchEvent(new MouseWheelEvent(c, MouseEvent.MOUSE_WHEEL, System.currentTimeMillis(), 0, (int) Math.round(x), (int) Math.round(y),
                    p.x + (int) Math.round(x), p.y + (int) Math.round(y), 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, (int) rasten, rasten));
        });
    }

    /** Klickt an der Stelle, an der der Mauszeiger steht. */
    protected void druecke() throws Exception {
        robot.mousePress(InputEvent.BUTTON1_DOWN_MASK);
        robot.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
        ruhe(120);
        ruhig();
    }

    /** Zeigt auf ein Bauteil, nimmt das auf (vor_NAME), klickt und nimmt das Ergebnis auf (NAME); merkt sich die Stelle. */
    protected void anklicken(String name, Component c) throws Exception {
        anklicken(name, flaeche(c, null));
    }

    protected void anklicken(String name, Rectangle r) throws Exception {
        ort(name, r);
        robot.mouseMove(r.x + r.width / 2, r.y + r.height / 2);
        ruhe(450);
        bild("vor_" + name);
        druecke();
        ruhe(350);
        bild(name);
    }

    /** Schließt alle Fenster über dem Hauptfenster. */
    protected void schliessen() throws Exception {
        edt(() -> {
            for (Window w : Window.getWindows()) {
                if (w instanceof Dialog && w.isVisible()) {
                    w.dispose();
                }
            }
        });
        ruhe(150);
        ruhig();
    }

    /** Das oberste Fenster über dem Hauptfenster. */
    protected static Window dialog() {
        Window oben = null;
        for (Window w : Window.getWindows()) {
            if (w instanceof Dialog && w.isShowing()) {
                oben = w;
            }
        }
        return oben;
    }

    /** Tippt einen Text in das Feld, das den Fokus hat; nach jedem Zeichen ein Bild der Reihe NAME. */
    protected void tippe(String name, JTextComponent feld, String text) throws Exception {
        reihen.put(name, 0);
        edt(feld::requestFocusInWindow);
        ruhe(150);
        for (int i = 1; i <= text.length(); i++) {
            String bisher = text.substring(0, i);
            edt(() -> feld.setText(bisher));
            ruhe(120);
            aufnehmen(name, false);
        }
        System.out.println("Getippt " + name + ": " + text);
    }

    /** Wählt in einer Auswahlliste: aufklappen (NAME_auf), auf den Eintrag zeigen (NAME_zeig), nehmen (NAME). */
    protected void waehle(String name, JComboBox<?> box, Object eintrag) throws Exception {
        anklicken(name + "_auf", box);
        JList<?> liste = holen(() -> ((ComboPopup) box.getUI().getAccessibleChild(box, 0)).getList());
        Rectangle r = holen(() -> {
            for (int i = 0; i < liste.getModel().getSize(); i++) {
                if (String.valueOf(liste.getModel().getElementAt(i)).equals(String.valueOf(eintrag))) {
                    liste.ensureIndexIsVisible(i);
                    return flaeche(liste, liste.getCellBounds(i, i));
                }
            }
            throw new IllegalArgumentException(eintrag + " steht nicht zur Wahl");
        });
        ort(name + "_eintrag", r);
        robot.mouseMove(r.x + r.width / 2, r.y + r.height / 2);
        ruhe(300);
        bild(name + "_zeig");
        druecke();
        parken(); // sonst leuchtet auf, was nach dem Zuklappen unter dem Zeiger liegt
        ruhe(300);
        bild(name);
    }

    /**
     * Zieht einen Regler, die Ansichten folgen Bild für Bild. Merkt sich die Griffstellen als NAME_von und NAME_bis; der
     * Zeiger fährt im Schnitt geradeaus dazwischen.
     */
    protected void regler(String name, FSlider s, int von, int bis, double sekunden) throws Exception {
        edt(() -> {
            s.setAnimated(false);
            s.setValueIsAdjusting(true);
        });
        ort(name + "_von", griff(s, von));
        ort(name + "_bis", griff(s, bis));
        Field zeigt = feld(FSlider.class, "displayFrac");
        fahrt(name, sekunden, (a, b) -> {
            double wert = von + (bis - von) * b;
            edt(() -> {
                s.setValue((int) Math.round(wert));
                try {
                    zeigt.setDouble(s, (wert - s.getMinimum()) / (s.getMaximum() - s.getMinimum()));
                } catch (IllegalAccessException x) {
                    throw new IllegalStateException(x);
                }
            });
            Rectangle g = griff(s, wert);
            robot.mouseMove(g.x, g.y);
            ruhe(15);
        });
        edt(() -> s.setValueIsAdjusting(false));
        ruhig();
    }

    /** Wo der Griff bei diesem Wert steht. */
    protected Rectangle griff(FSlider s, double wert) throws Exception {
        Rectangle bahn = holen(() -> (Rectangle) feld(BasicSliderUI.class, "trackRect").get(s.getUI()));
        double anteil = (wert - s.getMinimum()) / (s.getMaximum() - s.getMinimum());
        return flaeche(s, new Rectangle((int) Math.round(bahn.x + anteil * bahn.width), s.getHeight() / 2, 0, 0));
    }

    /** Ein Bauteil, das das Programm für sich behält. */
    @SuppressWarnings("unchecked")
    protected static <T> T teil(Object von, String name) throws Exception {
        return (T) feld(von.getClass(), name).get(von);
    }

    // ------------------------------------------------------------------ Warten

    /** {@code true}: Alles ist gelesen und gerechnet, beide Ansichten zeigen den jetzigen Stand in der passenden Feinheit. */
    protected boolean fertig() {
        F3DScene s = studio.canvas.getScene();
        boolean gelaende = !studio.getMode().hasTerrain() || s != null && studio.scene.isUpToDate() && studio.canvas.isUpToDate();
        return studio.layers.getLayers().stream().noneMatch(l -> l.isLoading() || l.getProgress() < 1) && studio.stage.isUpToDate() && gelaende
                && (!studio.getMode().hasMap() || studio.map.isUpToDate());
    }

    /** Wartet, bis {@link #fertig()} auch nach der Pause gilt, nach der die Ansicht feiner nachlädt. */
    protected void ruhig() throws Exception {
        if (holen(() -> studio.layers.getVisible().isEmpty() && studio.layers.getLayers().stream().noneMatch(Layer::isLoading))) {
            ruhe(200);
            return;
        }
        long ende = System.currentTimeMillis() + 20_000;
        for (int gut = 0; gut < 2;) {
            if (System.currentTimeMillis() > ende) {
                throw new IllegalStateException("Die Ansichten kommen nicht zur Ruhe");
            }
            if (holen(this::fertig)) {
                gut++;
                Thread.sleep(gut < 2 ? 135 : 0);
            } else {
                gut = 0;
                Thread.sleep(8);
            }
        }
        edt(() -> { });
    }

    protected static void ruhe(long ms) throws Exception {
        Thread.sleep(ms);
        edt(() -> { });
    }

    protected static void edt(Runnable r) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            r.run();
        } else {
            SwingUtilities.invokeAndWait(r);
        }
    }

    protected static <T> T holen(Callable<T> c) throws Exception {
        if (SwingUtilities.isEventDispatchThread()) {
            return c.call();
        }
        Object[] o = new Object[1];
        Exception[] f = new Exception[1];
        SwingUtilities.invokeAndWait(() -> {
            try {
                o[0] = c.call();
            } catch (Exception x) {
                f[0] = x;
            }
        });
        if (f[0] != null) {
            throw f[0];
        }
        @SuppressWarnings("unchecked")
        T t = (T) o[0];
        return t;
    }
}
