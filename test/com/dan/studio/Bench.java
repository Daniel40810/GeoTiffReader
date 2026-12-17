package com.dan.studio;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.BooleanSupplier;

import javax.swing.SwingUtilities;

import com.dan.f3dterrain.F3DScene;
import com.dan.layer.Layer;
import com.dan.layer.Prober.Probe;

/**
 * Prüfstand für das ganze Programm, ohne es auf den Bildschirm zu bringen:
 * Fenster, Befehle und Ansichten sind dieselben wie sonst, nur Einstellungen
 * und Dateien liegen in einem vorübergehenden Ordner.
 */
abstract class Bench {

    static final String PALETTE = "Elevation (eingebaut)";

    private static int ok;
    private static int failed;
    private static volatile Throwable crash;

    static Path dir;
    static Studio studio;
    static StudioWindow window;
    static volatile Probe probe;
    static volatile int probes;
    static final List<String> said = new ArrayList<>();

    /** Ein Abschnitt des Prüflaufs. */
    interface Part {
        void run() throws Exception;
    }

    /** Führt alles aus, räumt auf und beendet Java. */
    static void run(String name, Part all) throws Exception {
        long start = System.nanoTime();
        MouseEvent.getMouseModifiersText(0);
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            crash = e;
            e.printStackTrace();
        });
        dir = Files.createTempDirectory(name + "_");
        try {
            all.run();
        } catch (Exception | Error ex) { // sonst liefe Java weiter, weil das Fenster noch da ist
            ex.printStackTrace();
            report("Der Prüflauf kam bis zum Ende", ex.toString());
        } finally {
            ui(() -> {
                if (studio != null) {
                    studio.layers.clear();
                }
            });
            try (var files = Files.walk(dir)) {
                for (Path p : files.sorted(Comparator.reverseOrder()).toList()) {
                    p.toFile().delete();
                }
            }
        }
        System.out.printf("%n%d bestanden, %d fehlgeschlagen (%.1f s)%n", ok, failed, (System.nanoTime() - start) / 1e9);
        System.exit(failed > 0 ? 1 : 0);
    }

    static void report(String what, String problem) {
        String p = problem == null || problem.isEmpty() ? crash == null ? "" : "Ausnahme: " + crash : problem;
        crash = null;
        if (p.isEmpty()) {
            ok++;
            System.out.println("  ok      " + what);
        } else {
            failed++;
            System.out.println("  FEHLER  " + what + ": " + p);
        }
    }

    static void report(String what, boolean good, Object otherwise) {
        report(what, good ? "" : String.valueOf(otherwise));
    }

    // ------------------------------------------------------------------ Programm ohne Bildschirm

    static void launch() throws Exception {
        ui(() -> {
            StudioSettings s = new StudioSettings(dir.resolve("Einstellungen").toFile());
            s.setPalette(PALETTE);
            studio = new Studio(s);
            window = new StudioWindow(studio);
            window.frame.addNotify();
            window.frame.setSize(new Dimension(1400, 900));
            window.frame.validate();
            studio.setMessages((text, tone) -> said.add(text));
            studio.prober.setListener(p -> {
                probe = p;
                probes++;
            });
        });
    }

    static void ui(Runnable r) throws Exception {
        SwingUtilities.invokeAndWait(r);
    }

    /** Was sonst Windows beim Zeichnen des Fensters auslöst. */
    static void draw(Component c) {
        BufferedImage image = new BufferedImage(c.getWidth(), c.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics g = image.getGraphics();
        c.paint(g);
        g.dispose();
    }

    static boolean until(BooleanSupplier done) throws Exception {
        boolean[] b = {false};
        for (long end = System.nanoTime() + 20_000_000_000L; System.nanoTime() < end; Thread.sleep(5)) {
            ui(() -> {
                draw(studio.canvas);
                draw(studio.map);
                b[0] = done.getAsBoolean();
            });
            if (b[0]) {
                return true;
            }
        }
        return false;
    }

    /** Wartet, bis alles geöffnet ist, die Szene genau die sichtbaren Höhen zeigt und die Karte fertig ist. */
    static boolean settled() throws Exception {
        return until(() -> {
            F3DScene s = studio.canvas.getScene();
            List<Layer> shown = s == null ? List.of() : s.getParts().stream().map(F3DScene.Part::layer).toList();
            boolean terrain = !studio.getMode().hasTerrain()
                    || shown.equals(studio.stage.getCarriers()) && studio.scene.isUpToDate() && studio.canvas.isUpToDate();
            return studio.layers.getLayers().stream().noneMatch(l -> l.isLoading() || l.getProgress() < 1) && studio.stage.isUpToDate()
                    && terrain && (!studio.getMode().hasMap() || studio.map.isUpToDate());
        });
    }

    /** Worauf {@link #settled} noch warten würde. */
    static String unrest() throws Exception {
        StringBuilder sb = new StringBuilder();
        ui(() -> {
            F3DScene s = studio.canvas.getScene();
            sb.append("öffnet ").append(names(studio.layers.getLayers().stream().filter(Layer::isLoading).toList()));
            sb.append("; liest ").append(names(studio.layers.getLayers().stream().filter(l -> l.getProgress() < 1).toList()));
            sb.append("; Gelände ").append(s == null ? "leer" : s.getParts().stream().map(F3DScene.Part::layer).toList()).append(" statt ").append(studio.stage.getCarriers());
            sb.append(", Szene ").append(studio.scene.isUpToDate()).append(", Bild ").append(studio.canvas.isUpToDate()).append(", Karte ").append(studio.map.isUpToDate());
        });
        return sb.toString();
    }

    /** Eine der Testdateien. */
    static File file(String name) {
        return dir.resolve(name + ".tif").toFile();
    }

    static boolean open(String... names) throws Exception {
        ui(() -> window.open(java.util.Arrays.stream(names).map(Bench::file).toList()));
        return settled();
    }

    static void run(String id) throws Exception {
        ui(() -> window.getCommands().finde(id).ausfuehren());
    }

    static Layer layer(String name) {
        return studio.layers.getLayers().stream().filter(l -> l.getName().equals(name)).findFirst().orElse(null);
    }

    static String names(List<Layer> layers) {
        return String.join(", ", layers.stream().map(Layer::getName).toList());
    }

    /** Was in dieser Ansicht unter einem Bildpunkt liegt, oder {@code null}. */
    static Probe under(Component view, int x, int y) throws Exception {
        int[] before = new int[1];
        ui(() -> {
            before[0] = probes; // erst hier: Eine ältere Antwort kann noch unterwegs gewesen sein
            view.dispatchEvent(new MouseEvent(view, MouseEvent.MOUSE_MOVED, System.currentTimeMillis(), 0, x, y, 0, false));
        });
        for (int i = 0; i < 2000 && probes == before[0]; i++) {
            Thread.sleep(1);
        }
        ui(() -> { });
        return probe;
    }
}
