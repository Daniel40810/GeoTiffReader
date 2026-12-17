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
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

import javax.swing.JComponent;

import com.dan.layer.Colouring;
import com.dan.map.Decoration;
import com.dan.raster.MeasureText;
import com.dan.raster.Profile;
import com.dan.raster.RasterMetadataDTO;
import com.dan.raster.RoundStep;
import com.dan.steuerhaus.thema.Thema;

/**
 * Ein Profil als Schnitt durch das Gelände, gefüllt mit den Farben der Karte,
 * auf Wunsch mit einem zweiten als Linie darüber. Wer mit der Maus darauf
 * zeigt, sieht Entfernung und Werte; die Stelle erscheint auch in Karte und
 * 3D-Bild.
 */
final class ProfileView extends JComponent {

    private static final long serialVersionUID = 1L;

    /** Zwei Farben, die auf beiden dunklen Themen auch bei Farbenblindheit auseinanderzuhalten sind. */
    static final Color FIRST = new Color(0xB9, 0x8A, 0x2C);
    static final Color SECOND = new Color(0x3E, 0x93, 0xCC);

    private static final int LEFT = 64;
    private static final int RIGHT = 16;
    private static final int TOP = 34;
    private static final int BOTTOM = 42;

    /**
     * Was zu sehen ist.
     *
     * @param second  ein zweites Profil an denselben Stellen oder {@code null}
     * @param names   Namen der Ebenen
     * @param meta    Angaben zum ersten Raster
     * @param colours Farben der Füllung oder {@code null}
     * @param corners Nummern der Stellen, an denen der Weg abknickt
     */
    record Content(Profile first, Profile second, String[] names, RasterMetadataDTO meta, Colouring colours, int[] corners, boolean metric) { }

    private final transient IntConsumer pointer;
    private transient Content data;
    private String waiting = "";
    private int hover = -1;
    private double low;
    private double high;

    /** @param pointer bekommt die Nummer der Stelle unter der Maus, −1, wenn dort keine ist */
    ProfileView(IntConsumer pointer) {
        this.pointer = pointer;
        setPreferredSize(new Dimension(760, 320));
        MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                point(at(e.getX()));
            }

            @Override
            public void mouseDragged(MouseEvent e) {
                point(at(e.getX()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                point(-1);
            }
        };
        addMouseListener(mouse);
        addMouseMotionListener(mouse);
    }

    void set(Content c) {
        data = c;
        hover = -1;
        low = Double.POSITIVE_INFINITY;
        high = Double.NEGATIVE_INFINITY;
        if (c != null) {
            for (Profile p : c.second == null ? List.of(c.first) : List.of(c.first, c.second)) {
                if (!p.isEmpty()) {
                    low = Math.min(low, p.getValue(p.getLowest()));
                    high = Math.max(high, p.getValue(p.getHighest()));
                }
            }
            double air = high > low ? (high - low) * 0.06 : Math.max(0.5, Math.abs(low) * 1e-3);
            low -= air;
            high += air;
        }
        repaint();
    }

    /** Text anstelle des Bildes. */
    void setWaiting(String text) {
        waiting = text;
        repaint();
    }

    private void point(int i) {
        if (i != hover) {
            hover = i;
            pointer.accept(i);
            repaint();
        }
    }

    private int at(int x) {
        int w = getWidth() - LEFT - RIGHT;
        return data == null || data.first.isEmpty() && (data.second == null || data.second.isEmpty()) || x < LEFT - 4 || x > LEFT + w + 4 ? -1
                : data.first.nearest((double) (x - LEFT) / w * data.first.getLength());
    }

    private double xOf(int i) {
        return LEFT + data.first.getDistance(i) / data.first.getLength() * (getWidth() - LEFT - RIGHT);
    }

    private double yOf(double v) {
        return TOP + (high - v) / (high - low) * (getHeight() - TOP - BOTTOM);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = Look.smooth(g0);
        g.setColor(Look.deep());
        g.fillRoundRect(0, 0, getWidth(), getHeight(), 12, 12);
        g.setFont(Look.font(12f));
        FontMetrics fm = g.getFontMetrics();
        if (data == null || !(high > low)) {
            String t = data == null ? waiting : "Entlang der Strecke hat die Ebene keine Werte";
            g.setColor(Look.quiet());
            g.drawString(t, (getWidth() - fm.stringWidth(t)) / 2, getHeight() / 2);
            g.dispose();
            return;
        }
        int w = getWidth() - LEFT - RIGHT;
        int base = getHeight() - BOTTOM;
        fill(g, w, base);
        grid(g, fm, w, base);
        for (int i : data.corners) {
            g.setColor(Thema.mische(Look.deep(), Look.text(), 0.35));
            g.setStroke(new BasicStroke(1f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND, 1, new float[] {2, 4}, 0));
            g.drawLine((int) xOf(i), TOP, (int) xOf(i), base);
        }
        line(g, data.first, data.second == null ? Look.text() : FIRST);
        if (data.second != null) {
            line(g, data.second, SECOND);
        }
        g.setStroke(new BasicStroke(1f));
        head(g, fm, w, base);
        if (hover >= 0) {
            tip(g, fm, base);
        }
        g.dispose();
    }

    /** Jede Spalte unter der Linie bekommt die Farbe ihres Wertes, gedämpft, damit Linie und Gitter lesbar bleiben. */
    private void fill(Graphics2D g, int w, int base) {
        for (int x = 0; x < w; x++) {
            int i = data.first.nearest((double) x / w * data.first.getLength());
            float v = data.first.getValue(i);
            if (v != v) {
                continue;
            }
            int rgb = data.colours == null || data.colours.isPicture() || data.colours.getContour() != null ? 0 : data.colours.argb(v);
            Color c = rgb >>> 24 == 0 ? FIRST : new Color(rgb);
            g.setColor(Thema.mische(Look.deep(), c, data.second == null ? 0.62 : 0.3));
            g.drawLine(LEFT + x, (int) Math.round(yOf(v)), LEFT + x, base);
        }
    }

    private void line(Graphics2D g, Profile p, Color c) {
        Path2D path = new Path2D.Double();
        boolean open = false;
        for (int i = 0; i < p.size(); i++) {
            float v = p.getValue(i);
            if (v != v) {
                open = false;
            } else if (open) {
                path.lineTo(xOf(i), yOf(v));
            } else {
                path.moveTo(xOf(i), yOf(v));
                open = true;
            }
        }
        g.setColor(c);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(path);
    }

    private void grid(Graphics2D g, FontMetrics fm, int w, int base) {
        Color faint = Thema.mische(Look.deep(), Look.line(), 0.8);
        double step = RoundStep.atLeast((high - low) / Math.max(2, (base - TOP) / 48));
        for (double k = Math.ceil(low / step - 1e-9); k * step <= high + 1e-9 * step; k++) {
            int y = (int) Math.round(yOf(k * step));
            g.setColor(new Color(faint.getRed(), faint.getGreen(), faint.getBlue(), 150));
            g.drawLine(LEFT, y, LEFT + w, y);
            String t = Decoration.label(k * step, step);
            g.setColor(Look.quiet());
            g.drawString(t, LEFT - 8 - fm.stringWidth(t), y + 4);
        }
        g.setColor(Look.line());
        g.drawLine(LEFT, base, LEFT + w, base);
        double length = data.first.getLength();
        boolean km = data.metric && length >= 5000;
        double unit = km ? 1000 : 1;
        double along = RoundStep.atLeast(length / unit / Math.max(2, w / 90));
        for (int k = 0; k * along <= length / unit * (1 + 1e-9); k++) {
            int x = (int) Math.round(LEFT + k * along * unit / length * w);
            String t = Decoration.label(k * along, along);
            g.setColor(Look.line());
            g.drawLine(x, base, x, base + 4);
            g.setColor(Look.quiet());
            g.drawString(t, Math.max(2, Math.min(getWidth() - fm.stringWidth(t) - 2, x - fm.stringWidth(t) / 2)), base + 18);
        }
        String below = "Entfernung in " + (km ? "km" : data.metric ? "m" : "Zellen");
        g.drawString(below, LEFT + (w - fm.stringWidth(below)) / 2, base + 36);
    }

    /** Oben links, was gemessen ist, rechts die Überhöhung oder, bei zwei Profilen, welche Linie welche ist. */
    private void head(Graphics2D g, FontMetrics fm, int w, int base) {
        String unit = data.meta.getUnit();
        String what = data.meta.getAnalysis() != null ? data.meta.getAnalysis().kind().toString() : data.first.isHeight() && !data.meta.isFormula() ? "Höhe" : "Wert";
        String left = unit.isEmpty() ? what : what + " in " + unit;
        g.setColor(Look.quiet());
        g.drawString(left, LEFT, TOP - 14);
        int x = getWidth() - RIGHT;
        if (data.second != null) {
            Color[] c = {FIRST, SECOND};
            for (int i = 1; i >= 0; i--) {
                String t = Look.clip(data.names[i], fm, Math.max(40, (w - fm.stringWidth(left) - 80) / 2));
                x -= fm.stringWidth(t);
                g.setColor(Look.text());
                g.drawString(t, x, TOP - 14);
                g.setColor(c[i]);
                g.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g.drawLine(x - 24, TOP - 18, x - 8, TOP - 18);
                g.setStroke(new BasicStroke(1f));
                x -= 42;
            }
        } else if (data.first.isHeight() && data.metric) {
            double across = data.first.getLength() / w;
            double up = (high - low) * data.meta.getMetresPerValue() / (base - TOP);
            String t = "Überhöhung " + Decoration.label(across / up, across / up < 10 ? 0.1 : 1) + "-fach";
            g.drawString(t, x - fm.stringWidth(t), TOP - 14);
        }
    }

    private void tip(Graphics2D g, FontMetrics fm, int base) {
        int x = (int) Math.round(xOf(hover));
        g.setColor(Look.text());
        g.setStroke(new BasicStroke(1f));
        g.drawLine(x, TOP, x, base);
        List<String> lines = new ArrayList<>();
        lines.add(MeasureText.length(data.first.getDistance(hover), data.metric) + " vom Anfang");
        Profile[] all = {data.first, data.second};
        Color[] inks = {data.second == null ? Look.text() : FIRST, SECOND};
        for (int i = 0; i < 2; i++) {
            if (all[i] == null) {
                continue;
            }
            float v = all[i].getValue(hover);
            lines.add((data.second == null ? "" : data.names[i] + ": ") + (v != v ? "keine Daten" : data.meta.formatWithUnit(rounded(v))));
            if (v == v) {
                double y = yOf(v);
                g.setColor(Look.deep());
                g.fillOval(x - 6, (int) y - 6, 12, 12);
                g.setColor(inks[i]);
                g.fillOval(x - 4, (int) y - 4, 8, 8);
            }
        }
        if (data.second != null && data.first.getValue(hover) == data.first.getValue(hover) && data.second.getValue(hover) == data.second.getValue(hover)) {
            lines.add("Unterschied: " + data.meta.formatWithUnit(rounded(data.second.getValue(hover) - (double) data.first.getValue(hover))));
        } else if (data.second == null && data.first.isHeight()) {
            lines.add("Steigung: " + MeasureText.slope(slope(hover)));
        }
        int tw = 0;
        for (String s : lines) {
            tw = Math.max(tw, fm.stringWidth(s));
        }
        int bw = tw + 20;
        int bh = lines.size() * 17 + 12;
        int bx = x + 12 + bw > getWidth() - 4 ? x - 12 - bw : x + 12;
        int by = TOP + 6;
        g.setColor(Look.surface());
        g.fillRoundRect(bx, by, bw, bh, 10, 10);
        g.setColor(Look.line());
        g.drawRoundRect(bx, by, bw, bh, 10, 10);
        for (int i = 0; i < lines.size(); i++) {
            g.setColor(i == 1 || data.second != null && i == 2 ? Look.text() : Look.quiet());
            g.drawString(lines.get(i), bx + 10, by + 19 + 17 * i);
        }
    }

    /** Auf ein Zehntausendstel der gezeigten Spanne; zwischen zwei Zellen wäre mehr nur Schein. */
    private float rounded(double v) {
        double unit = Math.pow(10, Math.floor(Math.log10(high - low)) - 3);
        double per = Math.rint(1 / unit);
        return (float) (per >= 1 ? Math.rint(v * per) / per : Math.rint(v / unit) * unit);
    }

    /** Steigung an einer Stelle, gemessen über je einen Schritt nach beiden Seiten. */
    private double slope(int i) {
        Profile p = data.first;
        int a = Math.max(0, i - 1);
        int b = Math.min(p.size() - 1, i + 1);
        double d = p.getDistance(b) - p.getDistance(a);
        return d > 0 ? ((double) p.getValue(b) - p.getValue(a)) * data.meta.getMetresPerValue() / d : Double.NaN;
    }
}
