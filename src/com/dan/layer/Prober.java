package com.dan.layer;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

import javax.swing.SwingUtilities;

import com.dan.raster.Picture;
import com.dan.raster.Raster;
import com.dan.raster.RasterLocation;

/**
 * Schlägt nach, was an einer Stelle liegt, in Karte und 3D-Bild gleich.
 * Aufgerufen im Oberflächen-Thread; gelesen wird im Hintergrund, denn bei einer
 * großen Datei kann die Zelle erst zu entpacken sein.
 */
public final class Prober {

    /**
     * Werte einer Ebene an einer Stelle.
     *
     * @param column  Spalte, ab 0
     * @param value   Wert der Zelle
     * @param colours Werte der drei Bänder eines Farbbildes, sonst {@code null}
     */
    public record Reading(Layer layer, int column, int row, float value, float[] colours) { }

    /**
     * Was an einer Stelle liegt.
     *
     * @param modelX Stelle im gemeinsamen Maß
     * @param x      Koordinate im System der obersten Datei
     * @param top    oberste Ebene mit Daten; gibt es keine, die oberste ohne Wert ({@code NaN})
     * @param height die Höhe darunter, wenn sie aus einer anderen Ebene stammt, sonst {@code null}
     */
    public record Probe(double modelX, double modelY, double x, double y, Reading top, Reading height) { }

    private record Target(Layer layer, Raster raster, Picture picture, SceneFrame.Placement place, int column, int row, boolean relief) { }

    private final Stage stage;
    private final ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Wert unter der Maus");
        t.setDaemon(true);
        return t;
    });
    private Consumer<Probe> listener = p -> { };
    private volatile int number;

    public Prober(Stage stage) {
        this.stage = stage;
    }

    /** Bekommt das Ergebnis, oder {@code null}, wenn dort nichts liegt. */
    public void setListener(Consumer<Probe> l) {
        listener = l;
    }

    /** Unter der Maus liegt nichts. */
    public void clear() {
        number++;
        listener.accept(null);
    }

    /** Fragt nach einer Stelle im gemeinsamen Maß. */
    public void ask(double x, double y) {
        int mine = ++number;
        SceneFrame frame = stage.getFrame();
        List<Target> targets = new ArrayList<>();
        int solid = 0;
        if (frame != null) {
            for (Layer l : stage.getStack().getVisible()) {
                RasterLocation location = l.getRaster().getMetadata().getLocation();
                SceneFrame.Placement p = frame.place(location);
                double[] c = p.cell(x, y);
                if (c[0] >= 0 && c[1] >= 0 && c[0] < location.getWidth() && c[1] < location.getHeight()) {
                    // Durch Höhenlinien schaut man hindurch; sie zählen nur, wenn darunter nichts liegt
                    targets.add(l.isLines() ? targets.size() : solid, new Target(l, l.getRaster(), l.getPicture(), p, (int) c[0], (int) c[1], l.isRelief()));
                    solid += l.isLines() ? 0 : 1;
                }
            }
        }
        if (targets.isEmpty()) {
            listener.accept(null);
            return;
        }
        background.execute(() -> {
            if (mine != number) {
                return;
            }
            Target first = null;
            Reading top = null;
            Reading height = null;
            for (Target t : targets) {
                Reading r = top == null || t.relief && height == null ? read(t) : null;
                boolean data = r != null && (r.value == r.value || r.colours != null && (r.colours[1] == r.colours[1] || r.colours[2] == r.colours[2]));
                if (data && t.relief && height == null) {
                    height = r;
                }
                if (data && top == null) {
                    top = r;
                    first = t;
                }
            }
            Target of = first == null ? targets.get(0) : first;
            Reading shown = top != null ? top : new Reading(of.layer, of.column, of.row, Float.NaN, null);
            Reading below = height == shown ? null : height;
            double[] cell = of.place.cell(x, y);
            double[] map = of.place.getLocation().toMap(cell[0], cell[1]);
            SwingUtilities.invokeLater(() -> {
                if (mine == number) {
                    listener.accept(new Probe(x, y, map[0], map[1], shown, below));
                }
            });
        });
    }

    private static Reading read(Target t) {
        if (t.picture == null) {
            return new Reading(t.layer, t.column, t.row, t.raster.getElevation(t.column, t.row), null);
        }
        Raster alpha = t.picture.getAlpha();
        if (alpha != null && alpha.getElevation(t.column, t.row) <= 0) {
            return new Reading(t.layer, t.column, t.row, Float.NaN, null);
        }
        float[] v = new float[3];
        for (int i = 0; i < 3; i++) {
            v[i] = t.picture.getBand(i).getElevation(t.column, t.row);
        }
        return new Reading(t.layer, t.column, t.row, v[0], v);
    }
}
