package com.dan.map;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BooleanSupplier;

import com.dan.layer.Colouring;
import com.dan.layer.Style;
import com.dan.raster.Contours;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;

/**
 * Zeichnet Höhenlinien in ein Kartenbild. Wird es zu eng, bleiben nur die
 * stärkeren Linien stehen, danach nur jede zweite davon und so weiter; was zu
 * sehen ist, liegt also immer auf einer der gewählten Höhen.
 */
final class ContourPainter {

    /** Auf so viele Bildpunkte kommt ein Punkt des Gitters, aus dem die Linien entstehen. */
    private static final double SPACING = 1.6;
    /** So viele Bildpunkte liegen im Mittel mindestens zwischen zwei Linien; in einem Vorschaubild genügt weniger. */
    private static final double LEAST_GAP = 3;
    private static final double TINY_GAP = 1.2;
    private static final int TINY = 100;
    private static final double STRONG = 1.9;
    /** Etwa so weit liegen zwei Beschriftungen auseinander. */
    private static final double LABEL_GAP = 230;
    private static final Font FONT = new Font(Font.SANS_SERIF, Font.PLAIN, 11);

    private static final Color BROWN = new Color(0x5E, 0x3A, 0x1C);
    private static final Color BLACK = new Color(0x14, 0x14, 0x14);

    private ContourPainter() { }

    /** Eine Linie in Bildpunkten. */
    private record Trace(double[] xy, int points) { }

    static void draw(BufferedImage image, MapRenderer.Region region, MapRenderer.Item item, double stroke, boolean labels, BooleanSupplier cancelled)
            throws IOException {
        if (item.opacity() <= 0) {
            return;
        }
        Raster raster = item.raster();
        Warp warp = new Warp(region, item.place());
        double[] b = warp.bounds(raster.getWidth(), raster.getHeight());
        if (b == null) {
            return;
        }
        double across = warp.cellsPerPixelX() * SPACING;
        double down = warp.cellsPerPixelY() * SPACING;
        int budget = (int) Math.max(4096, Math.min(4 << 20, (b[2] - b[0] + 4) / Math.max(1, across) * ((b[3] - b[1] + 4) / Math.max(1, down)) * 1.25));
        RasterGrid grid = raster.window(b[0] - 2, b[1] - 2, b[2] + 2, b[3] + 2, budget);
        if (grid == null) {
            grid = raster.overview(budget);
        }
        if (cancelled.getAsBoolean()) {
            return;
        }
        Colouring.Contour look = item.colours().getContour();
        int sparse = thinning(grid, look, 1 / warp.cellsPerPixelX(), 1 / warp.cellsPerPixelY(), Math.max(region.width(), region.height()) < TINY ? TINY_GAP : LEAST_GAP);
        double step = look.step() * sparse;
        double[] p = new double[2];
        Map<Long, List<Trace>> found = new TreeMap<>();
        Contours.trace(grid, raster.getWidth(), raster.getHeight(), step, (level, xy, n, closed) -> {
            double[] out = new double[2 * n];
            for (int i = 0; i < n; i++) {
                item.place().model(xy[2 * i], xy[2 * i + 1], p);
                out[2 * i] = (p[0] - region.left()) / region.step();
                out[2 * i + 1] = (region.top() - p[1]) / region.step();
            }
            found.computeIfAbsent(level, k -> new ArrayList<>()).add(new Trace(out, n));
        });
        if (cancelled.getAsBoolean()) {
            return;
        }
        Graphics2D g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, item.opacity()));
        double width = look.style().width() * stroke;
        found.forEach((level, lines) -> {
            Path2D path = new Path2D.Double();
            for (Trace t : lines) {
                boolean pen = false;
                for (int i = 0; i < t.points; i++) {
                    double x = t.xy[2 * i];
                    double y = t.xy[2 * i + 1];
                    if (!(Math.abs(x) < 1e6 && Math.abs(y) < 1e6)) {
                        pen = false; // dort hat das Koordinatensystem der Karte keine Stelle
                    } else if (pen) {
                        path.lineTo(x, y);
                    } else {
                        path.moveTo(x, y);
                        pen = true;
                    }
                }
            }
            boolean strong = level % look.every() == 0;
            g.setColor(colour(item.colours(), look, level * step));
            g.setStroke(new BasicStroke((float) (strong ? width * STRONG : width), BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
            g.draw(path);
        });
        if (labels && look.style().labels()) {
            // Sind die dünnen Linien weggefallen, trägt jede verbliebene ihre Höhe
            labels(g, region, item, look, step, sparse > 1 ? 1 : look.every(), found, Math.max(1, stroke * 0.85));
        }
        g.dispose();
    }

    /** Farbe der Linie auf einer Höhe. */
    static Color colour(Colouring c, Colouring.Contour look, double height) {
        return switch (look.style().ink()) {
            case BROWN -> BROWN;
            case BLACK -> BLACK;
            case WHITE -> Color.WHITE;
            case PALETTE -> new Color(c.getRamp(c.getRange().normalize((float) height)));
        };
    }

    /** Die wievielte der gewählten Linien noch gezeichnet wird, damit sie im Mittel nicht zu einer Fläche verschmelzen. */
    private static int thinning(RasterGrid g, Colouring.Contour look, double pixelsPerColumn, double pixelsPerRow, double gap) {
        int nx = g.width();
        int ny = g.height();
        float[] v = g.values();
        double change = 0;
        long n = 0;
        int every = Math.max(1, nx * ny / 200_000); // eine Auswahl der Zeilen genügt
        for (int j = 0; j + 1 < ny; j += every) {
            for (int i = 0; i + 1 < nx; i++) {
                int at = j * nx + i;
                double dx = (v[at + 1] - (double) v[at]) / ((g.cols()[i + 1] - g.cols()[i]) * pixelsPerColumn);
                double dy = (v[at + nx] - (double) v[at]) / ((g.rows()[j + 1] - g.rows()[j]) * pixelsPerRow);
                double d = Math.sqrt(dx * dx + dy * dy);
                if (d == d) {
                    change += d;
                    n++;
                }
            }
        }
        double needed = n == 0 ? 0 : change / n * gap / look.step();
        int f = 1;
        for (int i = 0; f < needed && f < 100_000_000; i++) {
            f = i == 0 ? look.every() : f * (i % 3 == 1 ? 2 : i % 3 == 2 ? 2 : 5) / (i % 3 == 0 ? 2 : 1);
        }
        return f;
    }

    // ------------------------------------------------------------------ Beschriftung

    /** Ein Platz für eine Beschriftung: Mitte, Richtung der Linie und Abstand vom Mittelpunkt des Feldes. */
    private record Place(double x, double y, double angle, double off, double height) { }

    /**
     * Schreibt die Höhe an die stärkeren Linien. Die Karte ist dafür in Felder geteilt, die fest am Gelände hängen, und in
     * jedem steht höchstens eine Zahl; deshalb springen sie beim Verschieben nicht.
     *
     * @param size Faktor für Schrift und Abstände; größer als 1 für den Druck
     */
    private static void labels(Graphics2D g, MapRenderer.Region region, MapRenderer.Item item, Colouring.Contour look, double step, int every,
                               Map<Long, List<Trace>> found, double size) {
        FontRenderContext frc = new FontRenderContext(null, true, true);
        java.awt.Font font = size == 1 ? FONT : FONT.deriveFont((float) (FONT.getSize2D() * size));
        double field = Math.pow(2, Math.rint(Math.log(LABEL_GAP * size * region.step()) / Math.log(2))) / region.step();
        double left = region.left() / region.step();
        double top = region.top() / region.step();
        Map<Long, Place> best = new HashMap<>();
        found.forEach((level, lines) -> {
            if (level % every != 0) {
                return;
            }
            double height = level * step;
            double half = font.getStringBounds(Decoration.label(height, look.step()), frc).getWidth() / 2 + 3 * size;
            for (Trace t : lines) {
                double[] along = lengths(t);
                for (int i = 1; i + 1 < t.points; i++) {
                    double x = t.xy[2 * i];
                    double y = t.xy[2 * i + 1];
                    if (!(x > half && y > half && x < region.width() - half && y < region.height() - half)) {
                        continue;
                    }
                    double fx = (left + x) / field;
                    double fy = (top - y) / field;
                    long key = (long) Math.floor(fx) << 32 ^ (long) Math.floor(fy) & 0xFFFFFFFFL;
                    double off = Math.hypot(fx - Math.floor(fx) - 0.5, fy - Math.floor(fy) - 0.5);
                    Place p = best.get(key);
                    if (off < 0.45 && (p == null || off < p.off)) {
                        Place q = place(t, along, i, half, off, height);
                        if (q != null) {
                            best.put(key, q);
                        }
                    }
                }
            }
        });
        for (Place p : best.values()) {
            GlyphVector text = font.createGlyphVector(frc, Decoration.label(p.height, look.step()));
            Rectangle2D box = text.getLogicalBounds();
            AffineTransform at = AffineTransform.getTranslateInstance(p.x, p.y);
            at.rotate(p.angle);
            at.translate(-box.getCenterX(), font.getLineMetrics("0", frc).getAscent() * 0.38);
            Shape s = at.createTransformedShape(text.getOutline());
            Color ink = colour(item.colours(), look, p.height);
            boolean dark = (ink.getRed() * 299 + ink.getGreen() * 587 + ink.getBlue() * 114) / 1000 < 128;
            g.setColor(dark ? new Color(0xFA, 0xF6, 0xEA, 225) : new Color(0x1A, 0x1D, 0x21, 210));
            g.setStroke(new BasicStroke((float) (3.4 * size), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.draw(s);
            g.setColor(ink);
            g.fill(s);
        }
    }

    private static double[] lengths(Trace t) {
        double[] out = new double[t.points];
        for (int i = 1; i < t.points; i++) {
            out[i] = out[i - 1] + Math.hypot(t.xy[2 * i] - t.xy[2 * i - 2], t.xy[2 * i + 1] - t.xy[2 * i - 1]);
        }
        return out;
    }

    /** Der Platz um einen Punkt der Linie, oder {@code null}, wenn sie dort zu kurz oder zu krumm für die Zahl ist. */
    private static Place place(Trace t, double[] along, int i, double half, double off, double height) {
        int a = i;
        int b = i;
        while (a > 0 && along[i] - along[a] < half) {
            a--;
        }
        while (b < t.points - 1 && along[b] - along[i] < half) {
            b++;
        }
        double length = along[b] - along[a];
        if (!(along[i] - along[a] >= half && along[b] - along[i] >= half)) {
            return null;
        }
        double dx = t.xy[2 * b] - t.xy[2 * a];
        double dy = t.xy[2 * b + 1] - t.xy[2 * a + 1];
        if (!(Math.hypot(dx, dy) > 0.9 * length)) {
            return null;
        }
        double angle = Math.atan2(dy, dx);
        if (angle > Math.PI / 2) {
            angle -= Math.PI;
        } else if (angle <= -Math.PI / 2) {
            angle += Math.PI;
        }
        return new Place(t.xy[2 * i], t.xy[2 * i + 1], angle, off, height);
    }
}
