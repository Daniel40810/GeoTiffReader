package com.dan.map;

import java.awt.Cursor;
import java.awt.Point;
import java.awt.event.MouseEvent;

import javax.swing.JComponent;
import javax.swing.SwingUtilities;

import com.dan.layer.Drawing;
import com.dan.layer.SceneFrame;
import com.dan.layer.Sketch;

/**
 * Zeichnen mit der Maus, in Karte und 3D-Bild gleich: Ein Klick setzt einen
 * Punkt, Doppelklick oder rechte Taste schließen ab, Ecken lassen sich ziehen.
 * Ein Rechteck lässt sich auch aufziehen. Wer dabei anderswo zieht, verschiebt
 * die Ansicht wie sonst.
 */
public final class Pen {

    /** Die Ansicht, in der gezeichnet wird. */
    public interface Paper {
        /** Modellstelle unter einem Bildpunkt oder {@code null}. */
        double[] modelAt(int x, int y);

        /** Bildpunkt einer Modellstelle, siehe {@link SketchPainter.Screen}. */
        SketchPainter.Screen screen();

        SceneFrame frame();
    }

    /** So nah muss die Maus an eine Ecke heran, und so weit darf sie bei einem Klick wandern. */
    private static final int GRAB = 8;
    private static final int STILL = 4;

    private final JComponent view;
    private final Paper paper;
    private Drawing drawing;
    private int corner = -1;
    private Point pressed;
    private boolean boxing;
    private boolean wandered;
    /** Der Doppelklick gehört noch zur eben fertigen Zeichnung. */
    private boolean justFinished;

    public Pen(JComponent view, Paper paper) {
        this.view = view;
        this.paper = paper;
    }

    public void use(Drawing d) {
        drawing = d;
        d.addListener(() -> {
            view.setCursor(d.isActive() ? Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR) : null);
            view.repaint();
        });
    }

    /** Was zu malen ist, oder {@code null}. */
    public Sketch getSketch() { return drawing == null ? null : drawing.getPreview(); }

    private boolean ready() {
        return drawing != null && paper.frame() != null;
    }

    /** @return {@code true}: Die Ansicht soll nichts weiter tun */
    public boolean pressed(MouseEvent e) {
        pressed = e.getPoint();
        wandered = false;
        boxing = false;
        corner = ready() && SwingUtilities.isLeftMouseButton(e) ? cornerAt(e.getX(), e.getY()) : -1;
        return corner >= 0;
    }

    public boolean dragged(MouseEvent e) {
        if (pressed != null && pressed.distance(e.getPoint()) > STILL && !wandered) {
            wandered = true;
            boxing = corner < 0 && ready() && drawing.isActive() && drawing.getKind() == Sketch.Kind.BOX && drawing.getSketch() == null && SwingUtilities.isLeftMouseButton(e)
                    && !e.isShiftDown();
            if (boxing) {
                click(pressed.x, pressed.y);
            }
        }
        if (corner >= 0 || boxing) {
            double[] m = paper.modelAt(e.getX(), e.getY());
            if (m != null && corner >= 0 && wandered) {
                drawing.move(paper.frame(), corner, m[0], m[1]);
            } else if (m != null && boxing) {
                drawing.hover(paper.frame(), m[0], m[1]);
            }
            return true;
        }
        return false;
    }

    public boolean released(MouseEvent e) {
        boolean mine = corner >= 0 || boxing;
        if (boxing) {
            click(e.getX(), e.getY());
        }
        boxing = false;
        boolean grabbed = corner >= 0 && wandered;
        corner = -1;
        justFinished = false;
        if (!grabbed && !wandered && ready() && drawing.isActive()) {
            if (SwingUtilities.isRightMouseButton(e) || SwingUtilities.isLeftMouseButton(e) && e.getClickCount() >= 2) {
                drawing.finish();
                justFinished = true;
            } else if (SwingUtilities.isLeftMouseButton(e)) {
                click(e.getX(), e.getY());
                justFinished = !drawing.isActive();
            }
            mine = true;
        }
        if (drawing != null && drawing.isActive()) {
            view.setCursor(Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR));
        }
        return mine;
    }

    /** {@code true}: Dieser Klick hat gezeichnet; er passt die Ansicht nicht ein. */
    public boolean isBusy() { return justFinished || drawing != null && drawing.isActive(); }

    public void moved(MouseEvent e) {
        if (!ready()) {
            return;
        }
        if (drawing.isActive()) {
            double[] m = paper.modelAt(e.getX(), e.getY());
            drawing.hover(paper.frame(), m == null ? Double.NaN : m[0], m == null ? 0 : m[1]);
        }
        if (drawing.getSketch() != null) {
            boolean near = cornerAt(e.getX(), e.getY()) >= 0;
            view.setCursor(near ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : drawing.isActive() ? Cursor.getPredefinedCursor(Cursor.CROSSHAIR_CURSOR) : null);
        }
    }

    public void exited() {
        if (drawing != null && drawing.isActive()) {
            drawing.hover(null, Double.NaN, 0);
        }
    }

    private void click(int x, int y) {
        double[] m = paper.modelAt(x, y);
        if (m != null) {
            drawing.click(paper.frame(), m[0], m[1]);
        }
    }

    /** Nummer der Ecke unter der Maus oder −1; die gerade gesetzte zählt erst, wenn alles fertig ist. */
    private int cornerAt(int x, int y) {
        Sketch s = drawing.getSketch();
        if (s == null) {
            return -1;
        }
        double[] c = s.getCorners();
        int n = c.length / 2 - (drawing.isActive() ? 1 : 0);
        SceneFrame.Placement place = paper.frame().place(s.getPlace());
        double[] at = new double[2];
        int best = -1;
        double nearest = GRAB;
        for (int i = 0; i < n; i++) {
            double[] cell = s.getPlace().toCell(c[2 * i], c[2 * i + 1]);
            place.model(cell[0], cell[1], at);
            if (Double.isFinite(at[0] + at[1]) && paper.screen().at(at[0], at[1], at)) {
                double d = Math.hypot(at[0] - x, at[1] - y);
                if (d <= nearest) {
                    nearest = d;
                    best = i;
                }
            }
        }
        return best;
    }
}
