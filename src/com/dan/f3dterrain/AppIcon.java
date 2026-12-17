package com.dan.f3dterrain;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Das Programmsymbol: dunkle Kachel mit Goldkante, darauf ein Höhenmodell.
 * Dieselbe Machart wie die Symbole der übrigen Programme (nachtblauer Grund,
 * Goldband mit Verlauf, wenige flache Farben).
 *
 * <p>Gemalt statt als Bilddatei, damit Fenster, Taskleiste und die
 * {@code .ico} aus einer Quelle kommen.</p>
 */
public final class AppIcon {

    /** Die Entwürfe; {@link #DEFAULT} legt fest, welcher gilt. */
    public enum Style {
        /** Kartenkachel: türkises Wasser, Höhenschichten von Grün bis Weinrot, goldene Schichtkanten und Ortsmarke. */
        KACHEL,
        /** Doppelgipfel mit Licht- und Schattenseite über goldenen Wellen. */
        GIPFEL
    }

    /** Der Entwurf für Fenster und Taskleiste. Zum Wechseln hier den anderen eintragen. */
    public static final Style DEFAULT = Style.KACHEL;

    private static final Color NIGHT_TOP = new Color(0x22344B);
    private static final Color NIGHT_BOTTOM = new Color(0x0E1723);
    private static final Color GOLD_LIGHT = new Color(0xF1D58A);
    private static final Color GOLD_DARK = new Color(0xA8772A);
    private static final Color GOLD = new Color(0xDDB45C);

    private AppIcon() { }

    /** Das Symbol in den Größen, die Fenster und Taskleiste brauchen. */
    public static List<BufferedImage> images() {
        List<BufferedImage> out = new ArrayList<>();
        for (int size : new int[] {16, 20, 24, 32, 40, 48, 64, 128, 256}) {
            out.add(paint(size, DEFAULT));
        }
        return out;
    }

    public static BufferedImage paint(int size, Style style) {
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        float d = size;
        boolean small = size <= 32;

        // Kachel
        float arc = d * 0.40f;
        g.setPaint(new GradientPaint(0, 0, NIGHT_TOP, 0, d, NIGHT_BOTTOM));
        g.fill(new RoundRectangle2D.Float(0, 0, d, d, arc, arc));

        // Goldkante: ein Band mit Verlauf, etwas eingerückt
        float inset = small ? Math.max(1f, d * 0.055f) : d * 0.045f;
        float band = small ? Math.max(1f, d * 0.06f) : d * 0.024f;
        float innerArc = arc - 2 * inset * 0.9f;
        g.setPaint(new GradientPaint(0, 0, GOLD_LIGHT, d, d, GOLD_DARK));
        g.setStroke(new BasicStroke(band));
        g.draw(new RoundRectangle2D.Float(inset, inset, d - 2 * inset, d - 2 * inset, innerArc, innerArc));

        if (style == Style.GIPFEL) {
            peaks(g, d, small);
        } else {
            map(g, d, small);
        }
        g.dispose();
        return img;
    }

    // ------------------------------------------------------------------ Kartenkachel

    /** Schrägsicht: Kachelkoordinaten u, v (je -1..1) auf das Symbol; die Höhe schiebt nach oben. */
    private static double isoX(double u, double v) {
        return 0.5 + (u - v) * 0.192;
    }

    private static double isoY(double u, double v) {
        return 0.635 + (u + v) * 0.112;
    }

    /** Eine Wasserkachel, darauf die Höhenschichten des Landes. */
    private static void map(Graphics2D g, float d, boolean small) {
        float plate = d * (small ? 0.07f : 0.045f);
        Path2D tile = new Path2D.Float();
        tile.moveTo(isoX(-1, -1) * d, isoY(-1, -1) * d);
        tile.lineTo(isoX(1, -1) * d, isoY(1, -1) * d);
        tile.lineTo(isoX(1, 1) * d, isoY(1, 1) * d);
        tile.lineTo(isoX(-1, 1) * d, isoY(-1, 1) * d);
        tile.closePath();
        slab(g, d, tile, plate, 0x24A09B, 0x125C60, !small);

        // Oberseite und Flanke je Schicht, von unten nach oben; Größe, Mitte (u, v)
        int[][] colors = small
                ? new int[][] {{0x7DBB6E, 0x437F49}, {0xEBD08A, 0xA98437}, {0xCF4650, 0x821F2B}}
                : new int[][] {{0x6FB06A, 0x3C7743}, {0xA9C670, 0x6C8A3E}, {0xEBD08A, 0xAD8A3F}, {0xDE9150, 0x9A5526}, {0xC8404A, 0x7E1E2A}};
        double[][] plan = small
                ? new double[][] {{0.82, -0.10, -0.06}, {0.55, -0.20, -0.16}, {0.28, -0.30, -0.24}}
                : new double[][] {{0.84, -0.08, -0.04}, {0.67, -0.14, -0.10}, {0.50, -0.20, -0.16}, {0.34, -0.26, -0.21}, {0.19, -0.31, -0.26}};
        float step = d * (small ? 0.095f : 0.046f);
        float lift = 0;
        for (int i = 0; i < plan.length; i++) {
            lift += step;
            slab(g, d, contour(d, plan[i][0], plan[i][1], plan[i][2], lift), step, colors[i][0], colors[i][1], !small);
        }
        if (!small) {
            double[] top = plan[plan.length - 1];
            pin(g, d, (float) isoX(top[1], top[2]) * d, (float) isoY(top[1], top[2]) * d - lift);
        }
    }

    /** Höhenlinie mit einer Bucht im Osten; nach oben hin wird sie runder. */
    private static Shape contour(float d, double size, double cu, double cv, float lift) {
        Path2D p = new Path2D.Float();
        int n = 120;
        for (int k = 0; k < n; k++) {
            double a = 2 * Math.PI * k / n;
            double bay = Math.exp(-Math.pow(angle(a - 0.25), 2) / 0.16) * 0.42 * size;
            double r = size * (1 + 0.09 * Math.sin(3 * a + 0.6) + 0.05 * Math.sin(5 * a + 2.0) - bay);
            double u = cu + r * Math.cos(a);
            double v = cv + r * Math.sin(a);
            double x = isoX(u, v) * d;
            double y = isoY(u, v) * d - lift;
            if (k == 0) {
                p.moveTo(x, y);
            } else {
                p.lineTo(x, y);
            }
        }
        p.closePath();
        return p;
    }

    private static double angle(double a) {
        return Math.atan2(Math.sin(a), Math.cos(a));
    }

    /** Platte: Oberseite, nach unten gezogene Flanke, goldene Kante. */
    private static void slab(Graphics2D g, float d, Shape top, float thick, int light, int shade, boolean edge) {
        Area side = new Area(top);
        int steps = Math.max(2, Math.round(thick));
        for (int s = 1; s <= steps; s++) {
            side.add(new Area(AffineTransform.getTranslateInstance(0, thick * s / steps).createTransformedShape(top)));
        }
        g.setColor(new Color(shade));
        g.fill(side);
        g.setColor(new Color(light));
        g.fill(top);
        if (edge) {
            g.setPaint(new GradientPaint(d * 0.15f, 0, GOLD_LIGHT, d * 0.85f, 0, GOLD_DARK));
            g.setStroke(new BasicStroke(d * 0.009f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(top);
        }
    }

    /** Ortsmarke in Gold, Spitze auf (x, y). */
    private static void pin(Graphics2D g, float d, float x, float y) {
        float r = d * 0.056f;
        float cy = y - r * 2.25f;
        Path2D drop = new Path2D.Float();
        drop.moveTo(x - r * 0.86f, cy + r * 0.5f);
        drop.lineTo(x, y);
        drop.lineTo(x + r * 0.86f, cy + r * 0.5f);
        drop.closePath();
        Area pin = new Area(new Ellipse2D.Float(x - r, cy - r, 2 * r, 2 * r));
        pin.add(new Area(drop));
        float hole = r * 0.40f;
        pin.subtract(new Area(new Ellipse2D.Float(x - hole, cy - hole, 2 * hole, 2 * hole)));
        g.setPaint(new GradientPaint(x - r, cy - r, GOLD_LIGHT, x + r, y, GOLD_DARK));
        g.fill(pin);
    }

    // ------------------------------------------------------------------ Doppelgipfel

    private static void peaks(Graphics2D g, float d, boolean small) {
        float base = d * (small ? 0.78f : 0.69f);
        // hinterer Gipfel (türkis), vorderer Gipfel (weinrot) - Licht von links (Nordwest wie in der Schummerung)
        facet(g, d, base, 0.665f, small ? 0.36f : 0.335f, 0.40f, 0.87f, 0x2FB3AC, 0x136264);
        facet(g, d, base, 0.405f, small ? 0.22f : 0.20f, 0.13f, 0.71f, 0xD24C50, 0x7E1E2A);
        // goldene Spitze
        float tipY = (small ? 0.22f : 0.20f) * d;
        Path2D cap = new Path2D.Float();
        cap.moveTo(d * 0.405f, tipY);
        cap.lineTo(d * 0.332f, d * 0.345f);
        cap.lineTo(d * 0.372f, d * 0.325f);
        cap.lineTo(d * 0.405f, d * 0.375f);
        cap.lineTo(d * 0.447f, d * 0.330f);
        cap.lineTo(d * 0.486f, d * 0.352f);
        cap.closePath();
        g.setPaint(new GradientPaint(d * 0.33f, 0, GOLD_LIGHT, d * 0.49f, 0, GOLD_DARK));
        g.fill(cap);
        if (!small) {
            waves(g, d);
        }
    }

    private static void facet(Graphics2D g, float d, float base, float tipX, float tipY,
                              float left, float right, int light, int shade) {
        Path2D l = new Path2D.Float();
        l.moveTo(tipX * d, tipY * d);
        l.lineTo(left * d, base);
        l.lineTo((tipX + 0.035f) * d, base);
        l.closePath();
        Path2D r = new Path2D.Float();
        r.moveTo(tipX * d, tipY * d);
        r.lineTo((tipX + 0.035f) * d, base);
        r.lineTo(right * d, base);
        r.closePath();
        Area whole = new Area(l);
        whole.add(new Area(r));
        g.setColor(new Color(shade));
        g.fill(whole);
        g.setColor(new Color(light));
        g.fill(l);
    }

    /** Zwei goldene Wellen am unteren Rand. */
    private static void waves(Graphics2D g, float d) {
        g.setColor(GOLD);
        g.setStroke(new BasicStroke(d * 0.03f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int k = 0; k < 2; k++) {
            Path2D wave = new Path2D.Float();
            for (int i = 0; i <= 48; i++) {
                float t = i / 48f;
                float x = d * (0.15f + 0.70f * t);
                float y = d * (0.775f + k * 0.075f) + (float) Math.sin(t * Math.PI * 5 + k * 0.9) * d * 0.016f;
                if (i == 0) {
                    wave.moveTo(x, y);
                } else {
                    wave.lineTo(x, y);
                }
            }
            g.draw(wave);
        }
    }
}
