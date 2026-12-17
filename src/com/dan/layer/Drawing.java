package com.dan.layer;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Was gerade gezeichnet wird oder zuletzt gezeichnet wurde. Karte und 3D-Bild
 * zeigen und ändern dieselbe Zeichnung. Benutzt im Oberflächen-Thread.
 */
public final class Drawing {

    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private Sketch sketch;
    /** Stelle unter der Maus im System der Zeichnung; gehört noch nicht dazu. */
    private double[] hover;
    private Sketch.Kind active;
    private Runnable next;

    public void addListener(Runnable r) {
        listeners.add(r);
    }

    public void removeListener(Runnable r) {
        listeners.remove(r);
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }

    /** Was bisher feststeht, oder {@code null}. */
    public Sketch getSketch() { return sketch; }

    /** {@code true}: Klicks setzen Punkte. */
    public boolean isActive() { return active != null; }

    public Sketch.Kind getKind() { return active != null ? active : sketch == null ? null : sketch.getKind(); }

    /** Die Zeichnung mit der Stelle unter der Maus als nächstem Punkt, oder {@code null}, wenn es nichts zu zeigen gibt. */
    public Sketch getPreview() {
        if (active == null || hover == null || sketch == null) {
            return sketch;
        }
        double[] p = sketch.getPoints();
        double[] q = Arrays.copyOf(p, p.length + 2);
        q[p.length] = hover[0];
        q[p.length + 1] = hover[1];
        return new Sketch(active, sketch.getPlace(), q);
    }

    /**
     * Beginnt eine neue Zeichnung.
     *
     * @param then läuft, sobald sie fertig ist, oder {@code null}
     */
    public void start(Sketch.Kind kind, Runnable then) {
        active = kind;
        sketch = null;
        hover = null;
        next = then;
        changed();
    }

    /**
     * Setzt den nächsten Punkt; ein Rechteck ist mit dem zweiten fertig.
     *
     * @param f das Maß, in dem die Modellstelle gezählt ist
     */
    public void click(SceneFrame f, double modelX, double modelY) {
        double[] p = active == null ? null : toMap(f, modelX, modelY);
        if (p == null) {
            return;
        }
        double[] old = sketch == null ? new double[0] : sketch.getPoints();
        int n = old.length;
        if (n >= 2 && old[n - 2] == p[0] && old[n - 1] == p[1]) {
            return;
        }
        double[] all = Arrays.copyOf(old, n + 2);
        all[n] = p[0];
        all[n + 1] = p[1];
        sketch = new Sketch(active, sketch == null ? f.getReference() : sketch.getPlace(), all);
        hover = null;
        if (active == Sketch.Kind.BOX && sketch.size() == 2) {
            finish();
        } else {
            changed();
        }
    }

    /** Die Maus steht über einer Stelle; {@code NaN}: über keiner. */
    public void hover(SceneFrame f, double modelX, double modelY) {
        if (active != null) {
            hover = f != null && modelX == modelX ? toMap(f, modelX, modelY) : null;
            changed();
        }
    }

    /** Verschiebt eine Ecke der fertigen oder entstehenden Zeichnung. */
    public void move(SceneFrame f, int corner, double modelX, double modelY) {
        double[] p = sketch == null ? null : toMap(f, modelX, modelY);
        if (p == null) {
            return;
        }
        double[] all = sketch.getPoints();
        if (sketch.getKind() == Sketch.Kind.BOX && sketch.size() == 2) {
            all[corner == 0 || corner == 3 ? 0 : 2] = p[0]; // die Nachbarecken gehen mit
            all[corner < 2 ? 1 : 3] = p[1];
        } else {
            all[2 * corner] = p[0];
            all[2 * corner + 1] = p[1];
        }
        sketch = new Sketch(sketch.getKind(), sketch.getPlace(), all);
        changed();
    }

    /** {@code true}: Es gibt einen Punkt, der sich zurücknehmen lässt. */
    public boolean canUndo() { return active != null && sketch != null; }

    public void undo() {
        if (canUndo()) {
            double[] p = sketch.getPoints();
            sketch = p.length == 2 ? null : new Sketch(active, sketch.getPlace(), Arrays.copyOf(p, p.length - 2));
            changed();
        }
    }

    /** {@code true}: Mit den bisherigen Punkten lässt sich schon etwas messen. */
    public boolean canFinish() { return active != null && sketch != null && sketch.isMeasurable(); }

    /** Schließt die Zeichnung ab; reichen die Punkte nicht, verschwindet sie. */
    public void finish() {
        if (active == null) {
            return;
        }
        boolean good = canFinish();
        Runnable then = next;
        active = null;
        hover = null;
        next = null;
        sketch = good ? sketch : null;
        changed();
        if (good && then != null) {
            then.run();
        }
    }

    /** Verwirft die Zeichnung. */
    public void clear() {
        active = null;
        sketch = null;
        hover = null;
        next = null;
        changed();
    }

    private double[] toMap(SceneFrame f, double x, double y) {
        double[] p;
        if (sketch == null || sketch.getPlace() == f.getReference()) {
            p = f.toMap(x, y);
        } else {
            double[] cell = f.place(sketch.getPlace()).cell(x, y);
            p = sketch.getPlace().toMap(cell[0], cell[1]);
        }
        return Double.isFinite(p[0] + p[1]) ? p : null;
    }
}
