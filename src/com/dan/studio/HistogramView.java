package com.dan.studio;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.Path2D;
import java.util.Locale;
import java.util.function.DoubleUnaryOperator;

import javax.swing.JComponent;

import com.dan.layer.Colouring;
import com.dan.map.Decoration;
import com.dan.raster.RoundStep;
import com.dan.raster.Summary;
import com.dan.steuerhaus.thema.Thema;

/**
 * Das Histogramm: je Klasse ein Balken in der Farbe, die diese Werte auf der
 * Karte haben. Wer mit der Maus auf eine Klasse zeigt, sieht ihre Grenzen, ihren
 * Anteil und wie viele Zellen darunter liegen.
 */
final class HistogramView extends JComponent {

    private static final long serialVersionUID = 1L;

    private static final int LEFT = 58;
    private static final int RIGHT = 14;
    private static final int TOP = 30;
    private static final int BOTTOM = 42;

    private final transient Colouring colours;
    private final String what;
    private final String unit;
    private final boolean compass;
    private transient Summary data;
    private long[] counts = {};
    private long most;
    private boolean logarithmic;
    private int hover = -1;
    private String waiting = "";

    /**
     * @param what    was gemessen ist
     * @param unit    Einheit der Werte oder leer
     * @param compass die Werte sind Himmelsrichtungen
     */
    HistogramView(Colouring colours, String what, String unit, boolean compass) {
        this.colours = colours;
        this.what = what;
        this.unit = unit;
        this.compass = compass;
        setPreferredSize(new Dimension(700, 320));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                point(classAt(e.getX()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                point(-1);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    void set(Summary s) {
        data = s;
        counts = new long[s == null ? 0 : s.getClassCount()];
        most = 0;
        for (int i = 0; i < counts.length; i++) {
            counts[i] = s.getCount(i);
            most = Math.max(most, counts[i]);
        }
        hover = -1;
        repaint();
    }

    /** Text anstelle des Bildes, solange gerechnet wird. */
    void setWaiting(String text) {
        waiting = text;
        repaint();
    }

    void setLogarithmic(boolean on) {
        logarithmic = on;
        repaint();
    }

    private void point(int i) {
        if (i != hover) {
            hover = i;
            repaint();
        }
    }

    private int classAt(int x) {
        int w = getWidth() - LEFT - RIGHT;
        return counts.length == 0 || x < LEFT || x >= LEFT + w ? -1 : (int) ((long) (x - LEFT) * counts.length / w);
    }

    /** Höhe eines Balkens, 0 bis 1. */
    private double share(long n) {
        return n == 0 ? 0 : logarithmic ? (Math.log10(n) + 0.3) / (Math.log10(Math.max(2, most)) + 0.3) : (double) n / most;
    }

    private double xOf(double value) {
        return LEFT + (value - data.getLow(0)) / (data.getClassWidth() * counts.length) * (getWidth() - LEFT - RIGHT);
    }

    static String percent(double share) {
        double p = 100 * share;
        return p == 0 ? "0 %" : p < 0.01 ? "unter 0,01 %" : String.format(Locale.GERMANY, p < 1 ? "%.2f %%" : "%.1f %%", p);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = Look.smooth(g0);
        int w = getWidth() - LEFT - RIGHT;
        int h = getHeight() - TOP - BOTTOM;
        g.setColor(Look.deep());
        g.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
        g.setFont(Look.font(12f));
        FontMetrics fm = g.getFontMetrics();
        if (data == null || data.getValid() == 0) {
            String t = data == null ? waiting : "Keine Zelle hat einen Wert";
            g.setColor(Look.quiet());
            g.drawString(t, (getWidth() - fm.stringWidth(t)) / 2, getHeight() / 2);
            g.dispose();
            return;
        }
        int base = TOP + h;
        grid(g, fm, w, h, base);
        // Ab drei Bildpunkten je Balken bleibt dazwischen eine Lücke
        double step = (double) w / counts.length;
        double gap = step >= 8 ? 2 : step >= 3 ? 1 : 0;
        for (int i = 0; i < counts.length; i++) {
            if (counts[i] == 0) {
                continue;
            }
            double bh = Math.max(1, share(counts[i]) * h);
            double x = LEFT + i * step + gap / 2;
            g.setColor(i == hover ? Thema.mische(colour(i), Color.WHITE, 0.35) : colour(i));
            g.fill(bar(x, base - bh, step - gap, bh, Math.min(3, (step - gap) / 3)));
        }
        g.setColor(Look.line());
        g.drawLine(LEFT, base, LEFT + w, base);
        axis(g, fm, w, base);
        if (!compass) {
            marks(g, fm, base);
        }
        if (hover >= 0) {
            tip(g, fm, step);
        }
        g.dispose();
    }

    private Color colour(int i) {
        if (colours == null || colours.isPicture() || colours.getContour() != null) {
            return Look.primary();
        }
        int rgb = colours.argb((float) (data.getLow(i) + (colours.isDiscrete() ? 0 : data.getClassWidth() / 2)));
        Color c = new Color(rgb);
        // Was im Dunkel des Hintergrunds verschwände, wird etwas aufgehellt
        int bright = (c.getRed() * 299 + c.getGreen() * 587 + c.getBlue() * 114) / 1000;
        return bright < 60 ? Thema.mische(c, Color.WHITE, (60 - bright) / 200.0) : c;
    }

    /** Ein Balken, oben abgerundet. */
    private static Path2D bar(double x, double y, double w, double h, double r) {
        double q = Math.min(r, h);
        Path2D p = new Path2D.Double();
        p.moveTo(x, y + h);
        p.lineTo(x, y + q);
        p.quadTo(x, y, x + q, y);
        p.lineTo(x + w - q, y);
        p.quadTo(x + w, y, x + w, y + q);
        p.lineTo(x + w, y + h);
        p.closePath();
        return p;
    }

    /** Waagerechte Linien mit ihrem Anteil, bei logarithmischer Höhe mit der Zahl der Zellen. */
    private void grid(Graphics2D g, FontMetrics fm, int w, int h, int base) {
        Color faint = Thema.mische(Look.deep(), Look.line(), 0.6);
        if (logarithmic) {
            for (long n = 1; n <= most; n *= 10) {
                line(g, fm, w, base - (int) Math.round(share(n) * h), String.format(Locale.GERMANY, "%,d", n), faint, n == 1 || Math.log10(most) < 7 || Math.round(Math.log10(n)) % 2 == 0);
            }
            g.setColor(Look.quiet());
            g.drawString("Zellen je Klasse", LEFT, TOP - 12);
            return;
        }
        double all = data.getValid();
        double step = RoundStep.atLeast(100 * most / all / 4);
        for (double p = 0; p <= 100 * most / all; p += step) {
            line(g, fm, w, base - (int) Math.round(p / 100 * all / most * h), Decoration.label(p, step) + " %", faint, true);
        }
        g.setColor(Look.quiet());
        g.drawString("Anteil der Zellen je Klasse", LEFT, TOP - 12);
    }

    private static void line(Graphics2D g, FontMetrics fm, int w, int y, String text, Color faint, boolean named) {
        g.setColor(faint);
        g.drawLine(LEFT, y, LEFT + w, y);
        if (named) {
            g.setColor(Look.quiet());
            g.drawString(text, LEFT - 8 - fm.stringWidth(text), y + 4);
        }
    }

    private void axis(Graphics2D g, FontMetrics fm, int w, int base) {
        double low = data.getLow(0);
        double high = data.getLow(counts.length);
        double step = compass ? 45 : RoundStep.atLeast((high - low) / Math.max(2, w / 90));
        String[] names = {"N", "NO", "O", "SO", "S", "SW", "W", "NW"};
        for (double k = Math.ceil(low / step - 1e-9); k * step <= high + 1e-9 * step; k++) {
            int x = (int) Math.round(xOf(k * step));
            String t = compass ? names[(int) Math.floorMod(Math.round(k), 8L)] : Decoration.label(k * step, step);
            g.setColor(Look.line());
            g.drawLine(x, base, x, base + 4);
            g.setColor(Look.quiet());
            g.drawString(t, Math.max(2, Math.min(getWidth() - fm.stringWidth(t) - 2, x - fm.stringWidth(t) / 2)), base + 18);
        }
        String below = compass ? "Himmelsrichtung, in die der Hang abfällt" : unit.isEmpty() ? what : what + " in " + unit;
        g.drawString(below, LEFT + (w - fm.stringWidth(below)) / 2, base + 36);
    }

    /** Mittelwert und Median als senkrechte Linien; liegen sie dicht beieinander, stehen die Namen auf verschiedenen Seiten. */
    private void marks(Graphics2D g, FontMetrics fm, int base) {
        double mean = data.getMean();
        double median = data.percentile(50);
        mark(g, fm, base, mean, "Mittel", mean >= median);
        mark(g, fm, base, median, "Median", mean < median);
        g.setStroke(new BasicStroke(1f));
    }

    private void mark(Graphics2D g, FontMetrics fm, int base, double value, String name, boolean right) {
        int x = (int) Math.round(xOf(value));
        int w = fm.stringWidth(name);
        boolean after = right ? x + 6 + w < getWidth() - 4 : x - 6 - w < LEFT + 170;
        g.setColor(Look.deep());
        g.setStroke(new BasicStroke(3.4f));
        g.drawLine(x, TOP - 8, x, base);
        g.setColor(Look.text());
        g.setStroke(new BasicStroke(1.2f));
        g.drawLine(x, TOP - 8, x, base);
        g.setColor(Look.text());
        g.drawString(name, after ? x + 5 : x - 5 - w, TOP - 12);
    }

    private void tip(Graphics2D g, FontMetrics fm, double step) {
        double digits = data.getClassWidth();
        double low = data.getLow(hover);
        String u = unit.isEmpty() ? "" : unit.equals("°") ? unit : " " + unit;
        long below = 0;
        for (int i = 0; i < hover; i++) {
            below += counts[i];
        }
        String[] lines = {
            Decoration.label(low, digits) + " bis " + Decoration.label(low + digits, digits) + u,
            percent((double) counts[hover] / data.getValid()) + " · " + String.format(Locale.GERMANY, "%,d", counts[hover]) + (counts[hover] == 1 ? " Zelle" : " Zellen"),
            compass ? "" : "darunter " + percent((double) below / data.getValid())};
        int tw = 0;
        for (String s : lines) {
            tw = Math.max(tw, fm.stringWidth(s));
        }
        int rows = compass ? 2 : 3;
        int bw = tw + 20;
        int bh = rows * 17 + 12;
        int cx = (int) (LEFT + (hover + 0.5) * step);
        int x = cx + 12 + bw > getWidth() - 4 ? cx - 12 - bw : cx + 12;
        int y = TOP + 6;
        g.setColor(Look.surface());
        g.fillRoundRect(x, y, bw, bh, 10, 10);
        g.setColor(Look.line());
        g.drawRoundRect(x, y, bw, bh, 10, 10);
        for (int i = 0; i < rows; i++) {
            g.setColor(i == 0 ? Look.text() : Look.quiet());
            g.drawString(lines[i], x + 10, y + 19 + 17 * i);
        }
    }
}
