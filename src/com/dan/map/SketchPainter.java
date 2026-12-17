package com.dan.map;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;

import com.dan.layer.SceneFrame;
import com.dan.layer.Sketch;
import com.dan.raster.MeasureText;

/** Malt eine {@link Sketch} über Karte oder 3D-Bild: Linien, Ecken, Längen und Fläche. */
public final class SketchPainter {

    /** Bildet Stellen des Modells auf den Bildschirm ab. */
    public interface Screen {
        /**
         * @param out Bildpunkt; {@code NaN}, wenn die Stelle nicht abzubilden ist
         * @return {@code false}: Sie liegt hinter dem Gelände
         */
        boolean at(double modelX, double modelY, double[] out);
    }

    private static final Color LINE = new Color(0xF1, 0xD5, 0x8A);
    private static final Color SHADOW = new Color(0x12, 0x15, 0x19, 170);
    private static final Color FILL = new Color(0xF1, 0xD5, 0x8A, 46);
    private static final Color PLATE = new Color(0x12, 0x15, 0x19, 205);
    /** Stücke je Seite; im Gelände und in anderen Koordinatensystemen sind Seiten nicht gerade. */
    private static final int PIECES = 96;
    /** Kürzere Seiten bekommen keine Beschriftung, und mehr als so viele auch nicht. */
    private static final double LABEL_FROM = 64;
    private static final int MOST_LABELS = 16;

    private SketchPainter() { }

    /**
     * @param size Größe des Bildes
     * @param fill auch die Fläche tönen; im 3D-Bild läge sie nicht auf dem Gelände
     */
    public static void paint(Graphics2D g0, Dimension size, Sketch s, SceneFrame frame, Screen screen, boolean fill, Font font) {
        if (s == null || frame == null) {
            return;
        }
        SceneFrame.Placement place = frame.place(s.getPlace());
        double[] c = s.getCorners();
        int n = c.length / 2;
        int sides = s.getSides();
        double[][] line = new double[sides][];
        boolean[][] seen = new boolean[sides][PIECES + 1];
        double[] at = new double[2];
        for (int i = 0; i < sides; i++) {
            int j = (i + 1) % n;
            line[i] = new double[2 * PIECES + 2];
            for (int k = 0; k <= PIECES; k++) {
                double t = (double) k / PIECES;
                seen[i][k] = project(s, place, screen, c[2 * i] + (c[2 * j] - c[2 * i]) * t, c[2 * i + 1] + (c[2 * j + 1] - c[2 * i + 1]) * t, at);
                line[i][2 * k] = at[0];
                line[i][2 * k + 1] = at[1];
            }
        }
        Graphics2D g = (Graphics2D) g0.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        if (fill && s.isClosed() && sides > 2) {
            Path2D area = new Path2D.Double(Path2D.WIND_EVEN_ODD);
            for (double[] l : line) {
                append(area, l, null, true);
            }
            g.setColor(FILL);
            g.fill(area);
        }
        Path2D visible = new Path2D.Double();
        Path2D hidden = new Path2D.Double();
        for (int i = 0; i < sides; i++) {
            append(visible, line[i], seen[i], true);
            append(hidden, line[i], seen[i], false);
        }
        g.setColor(new Color(LINE.getRed(), LINE.getGreen(), LINE.getBlue(), 110));
        g.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[] {4, 5}, 0));
        g.draw(hidden);
        g.setColor(SHADOW);
        g.setStroke(new BasicStroke(4.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(visible);
        g.setColor(LINE);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(visible);
        for (int i = 0; i < n; i++) {
            if (project(s, place, screen, c[2 * i], c[2 * i + 1], at) && at[0] == at[0]) {
                Ellipse2D dot = new Ellipse2D.Double(at[0] - 4, at[1] - 4, 8, 8);
                g.setColor(LINE);
                g.fill(dot);
                g.setColor(SHADOW);
                g.setStroke(new BasicStroke(1.4f));
                g.draw(dot);
            }
        }
        g.setFont(font);
        double[] centre = s.isClosed() && sides > 2 && s.isMeasurable() ? centroid(c) : null;
        double[] middle = {Double.NaN, Double.NaN};
        if (centre != null) {
            project(s, place, screen, centre[0], centre[1], middle);
        }
        List<Rectangle> taken = new ArrayList<>();
        if (middle[0] == middle[0]) {
            label(g, MeasureText.area(s.getArea(), s.isMetric()), middle[0], middle[1], size, taken);
        }
        for (int i = 0; i < sides && sides <= MOST_LABELS; i++) {
            double[] l = line[i];
            double x = l[PIECES];
            double y = l[PIECES + 1];
            double dx = l[2 * PIECES] - l[0];
            double dy = l[2 * PIECES + 1] - l[1];
            double long0 = Math.hypot(dx, dy);
            if (long0 >= LABEL_FROM && seen[i][PIECES / 2]) {
                // Quer zur Seite, bei Flächen nach außen, sonst nach oben
                double nx = -dy / long0;
                double ny = dx / long0;
                boolean flip = middle[0] == middle[0] ? nx * (x - middle[0]) + ny * (y - middle[1]) < 0 : ny > 0 || ny == 0 && nx < 0;
                String text = MeasureText.length(s.getSide(i), s.isMetric());
                int out = flip ? -1 : 1;
                // Ist dort kein Platz, dann auf der anderen Seite, sonst gar nicht
                if (!label(g, text, x + out * nx * 22, y + out * ny * 14, size, taken)) {
                    label(g, text, x - out * nx * 22, y - out * ny * 14, size, taken);
                }
            }
        }
        g.dispose();
    }

    private static boolean project(Sketch s, SceneFrame.Placement place, Screen screen, double x, double y, double[] out) {
        double[] cell = s.getPlace().toCell(x, y);
        place.model(cell[0], cell[1], out);
        return Double.isFinite(out[0] + out[1]) && screen.at(out[0], out[1], out);
    }

    /** Hängt die Stücke an, die sichtbar sind, wie verlangt; {@code seen == null}: alle, als ein Zug. */
    private static void append(Path2D path, double[] l, boolean[] seen, boolean wanted) {
        boolean open = seen == null && path.getCurrentPoint() != null;
        for (int k = 0; k <= PIECES; k++) {
            double x = l[2 * k];
            double y = l[2 * k + 1];
            boolean good = Double.isFinite(x + y) && (seen == null || seen[k] == wanted || k > 0 && open && seen[k - 1] == wanted);
            if (good && open) {
                path.lineTo(x, y);
            } else if (good) {
                path.moveTo(x, y);
            }
            open = good && (seen == null || seen[k] == wanted);
        }
    }

    /** Schwerpunkt eines Umrisses; bei einem überschnittenen das Mittel der Ecken. */
    private static double[] centroid(double[] c) {
        int n = c.length / 2;
        double a = 0;
        double x = 0;
        double y = 0;
        double mx = 0;
        double my = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            double xi = c[2 * i] - c[0];
            double yi = c[2 * i + 1] - c[1];
            double xj = c[2 * j] - c[0];
            double yj = c[2 * j + 1] - c[1];
            double z = xi * yj - xj * yi;
            a += z;
            x += (xi + xj) * z;
            y += (yi + yj) * z;
            mx += xi / n;
            my += yi / n;
        }
        double size = 0;
        for (int i = 0; i < n; i++) {
            size = Math.max(size, Math.hypot(c[2 * i] - c[0], c[2 * i + 1] - c[1]));
        }
        boolean fine = Math.abs(a) > 1e-3 * size * size && Math.hypot(x / (3 * a), y / (3 * a)) <= size;
        return new double[] {c[0] + (fine ? x / (3 * a) : mx), c[1] + (fine ? y / (3 * a) : my)};
    }

    /** @return {@code false}: Dort steht schon eine andere */
    private static boolean label(Graphics2D g, String text, double x, double y, Dimension size, List<Rectangle> taken) {
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(text) + 12;
        int h = fm.getHeight() + 2;
        if (x < 0 || y < 0 || x > size.width || y > size.height) {
            return true; // die Stelle liegt außerhalb des Bildes
        }
        // Am Rand rückt die Beschriftung ganz ins Bild
        Rectangle r = new Rectangle((int) Math.round(Math.max(w / 2.0 + 3, Math.min(size.width - w / 2.0 - 3, x)) - w / 2.0),
                (int) Math.round(Math.max(h / 2.0 + 3, Math.min(size.height - h / 2.0 - 3, y)) - h / 2.0), w, h);
        if (taken.stream().anyMatch(r::intersects)) {
            return false;
        }
        taken.add(r);
        g.setColor(PLATE);
        g.fillRoundRect(r.x, r.y, w, h, 8, 8);
        g.setColor(LINE);
        g.drawString(text, r.x + 6, r.y + 1 + fm.getAscent());
        return true;
    }
}
