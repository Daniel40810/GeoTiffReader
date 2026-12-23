package com.dan.map;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.dan.layer.Colouring;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Layer;
import com.dan.layer.Stage;
import com.dan.layer.Style;
import com.dan.raster.FileReport;
import com.dan.raster.RasterMetadataDTO;
import com.dan.raster.RoundStep;

/**
 * Was eine Karte lesbar macht: Legende, Maßstab und Nordpfeil. Gezeichnet wird
 * auf Karte und 3D-Bild und ebenso in den Export.
 */
public final class Decoration {

    private static final Color PANEL = new Color(0x12, 0x15, 0x19, 190);
    private static final Color TEXT = new Color(255, 255, 255, 230);
    private static final Color QUIET = new Color(255, 255, 255, 150);
    private static final Color GOLD = new Color(0xF1, 0xD5, 0x8A);
    private static final int EDGE = 12;
    private static final int LEGEND = 176;
    private static final int MAX_ROWS = 12;

    private Decoration() { }

    // ------------------------------------------------------------------ Maßstab

    /**
     * Maßstabsbalken unten rechts.
     *
     * @param metresPerPixel Meter am Boden je Bildpunkt, waagerecht im Bild
     * @param metric         {@code false}: Das Raster nennt keine Lage, gezählt werden Zellen
     */
    public static void scaleBar(Graphics2D g, Dimension size, double metresPerPixel, boolean metric, Font font) {
        if (!(metresPerPixel > 0) || Double.isInfinite(metresPerPixel)) {
            return;
        }
        double length = barLength(metresPerPixel, Math.min(200, size.width / 4.0));
        int w = (int) Math.round(length / metresPerPixel);
        String text = metric ? distance(length) : FileReport.number(length) + (length == 1 ? " Zelle" : " Zellen");
        g.setFont(font.deriveFont(Font.BOLD, 12f));
        FontMetrics fm = g.getFontMetrics();
        int box = Math.max(w, fm.stringWidth(text)) + 24;
        int x = size.width - EDGE - box;
        int y = size.height - EDGE - 40;
        g.setColor(PANEL);
        g.fillRoundRect(x, y, box, 40, 12, 12);
        int left = x + (box - w) / 2;
        g.setColor(TEXT);
        g.drawString(text, x + (box - fm.stringWidth(text)) / 2, y + 17);
        for (int i = 0; i < 4; i++) {
            int a = left + w * i / 4;
            int b = left + w * (i + 1) / 4;
            g.setColor(i % 2 == 0 ? TEXT : new Color(0x55, 0x5C, 0x66));
            g.fillRect(a, y + 24, b - a, 6);
        }
        g.setColor(TEXT);
        g.setStroke(new BasicStroke(1f));
        g.drawRect(left, y + 24, w - 1, 5);
    }

    /** Die größte runde Strecke (1, 2 oder 5 mal einer Zehnerpotenz), die in so viele Bildpunkte passt. */
    static double barLength(double metresPerPixel, double pixels) {
        double most = metresPerPixel * pixels;
        double power = Math.pow(10, Math.floor(Math.log10(most)));
        double f = most / power;
        return (f >= 5 ? 5 : f >= 2 ? 2 : 1) * power;
    }

    static String distance(double metres) {
        return metres >= 1000 ? FileReport.number(metres / 1000) + " km" : metres >= 1 ? FileReport.number(metres) + " m"
                : metres >= 0.01 ? FileReport.number(Math.round(metres * 1e4) / 100.0) + " cm" : FileReport.number(metres * 1000) + " mm";
    }

    // ------------------------------------------------------------------ Nordpfeil

    /**
     * Nordpfeil oben rechts, nach geografisch Nord.
     *
     * @param yaw   Drehung der Ansicht in Grad, abzüglich des Winkels zu geografisch Nord; 0 = Norden oben
     * @param pitch Neigung; je flacher der Blick, desto flacher liegt der Pfeil
     */
    public static void north(Graphics2D g, Dimension size, double yaw, double pitch, Font font) {
        int r = 32;
        int cx = size.width - EDGE - r;
        int cy = EDGE + r;
        g.setColor(PANEL);
        g.fillOval(cx - r, cy - r, 2 * r, 2 * r);
        double squeeze = Math.max(0.3, Math.cos(Math.toRadians(pitch)));
        AffineTransform t = new AffineTransform();
        t.translate(cx, cy);
        t.scale(1, squeeze);
        t.rotate(Math.toRadians(-yaw)); // das Gelände dreht sich gegen die Blickrichtung
        Path2D light = new Path2D.Double();
        light.moveTo(0, -15);
        light.lineTo(-8, 15);
        light.lineTo(0, 9);
        light.closePath();
        Path2D dark = new Path2D.Double();
        dark.moveTo(0, -15);
        dark.lineTo(8, 15);
        dark.lineTo(0, 9);
        dark.closePath();
        g.setColor(GOLD);
        g.fill(t.createTransformedShape(light));
        g.setColor(new Color(0xA8, 0x77, 0x2A));
        g.fill(t.createTransformedShape(dark));
        g.setFont(font.deriveFont(Font.BOLD, 11f));
        g.setColor(TEXT);
        FontMetrics fm = g.getFontMetrics();
        double[] n = {0, -15};
        t.transform(n, 0, n, 0, 1);
        double dx = n[0] - cx;
        double dy = n[1] - cy;
        double d = Math.max(1, Math.hypot(dx, dy));
        double out = r - 9;
        g.drawString("N", (float) (cx + dx / d * out - fm.stringWidth("N") / 2.0), (float) (cy + dy / d * out + 4));
    }

    // ------------------------------------------------------------------ Legende

    /**
     * Eine Zeile mit Farbfeld oder Linie.
     *
     * @param line Strichstärke, 0 = Farbfeld
     */
    record Row(int rgb, String text, float line) {
        Row(int rgb, String text) {
            this(rgb, text, 0);
        }
    }

    /** Ein Eintrag der Legende: Verlauf, Klassen oder die Bänder eines Bildes. */
    record Entry(String title, String unit, Colouring ramp, List<Row> rows, boolean compass) {
        Entry(String title, String unit, Colouring ramp, List<Row> rows) {
            this(title, unit, ramp, rows, false);
        }

        int height() {
            return 22 + (ramp != null ? 40 : rows.size() * 17 + 4);
        }
    }

    /** Die Einträge der Legende aller sichtbaren Ebenen, die oberste zuerst. */
    static List<Entry> entries(Stage stage) {
        List<Entry> out = new ArrayList<>();
        for (Layer l : stage.getStack().getVisible()) {
            Entry e = entry(l, stage.getColouring(l), out);
            if (e != null) {
                out.add(e);
            }
        }
        return out;
    }

    /**
     * Eine Marke unter einem Verlauf.
     *
     * @param at   Stelle auf dem Verlauf, 0 bis Breite
     * @param from linker Rand der Beschriftung
     */
    record Tick(double at, double from, String text) { }

    /** Runde Werte unter einem Verlauf der Breite {@code w}, höchstens fünf, ohne dass sich Beschriftungen berühren. */
    static List<Tick> ticks(ElevationClipRange range, double w, java.util.function.ToDoubleFunction<String> width, double gap) {
        double low = range.getClipMin();
        double high = range.getClipMax();
        if (!(high > low)) {
            return List.of(new Tick(0, 0, FileReport.number(low)));
        }
        for (int most = 4; most >= 1; most--) {
            double step = RoundStep.atLeast((high - low) / most);
            List<Tick> at = new ArrayList<>();
            boolean fits = true;
            double end = Double.NEGATIVE_INFINITY;
            for (double k = Math.ceil(low / step - 1e-9); k * step <= high + 1e-9 * step; k++) {
                double px = (k * step - low) / (high - low) * w;
                String text = label(k * step, step);
                double tw = width.applyAsDouble(text);
                double from = Math.max(0, Math.min(w - tw, px - tw / 2));
                fits &= from > end + gap;
                end = from + tw;
                at.add(new Tick(px, from, text));
            }
            if (fits && !at.isEmpty()) {
                return at;
            }
        }
        String a = label(low, (high - low) / 100);
        String b = label(high, (high - low) / 100);
        return List.of(new Tick(0, 0, a), new Tick(w, w - width.applyAsDouble(b), b));
    }

    /** Himmelsrichtungen statt Grad: N, O, S, W und wieder N, soweit der Verlauf sie umfasst. */
    static List<Tick> compassTicks(ElevationClipRange range, double w, java.util.function.ToDoubleFunction<String> width) {
        String[] names = {"N", "O", "S", "W", "N"};
        double span = (double) range.getClipMax() - range.getClipMin();
        List<Tick> out = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            double t = (90 * i - range.getClipMin()) / span;
            if (t >= 0 && t <= 1) {
                double tw = width.applyAsDouble(names[i]);
                out.add(new Tick(t * w, Math.max(0, Math.min(w - tw, t * w - tw / 2)), names[i]));
            }
        }
        return out;
    }

    /** Legende der sichtbaren Ebenen oben links, die oberste zuerst; was nicht mehr passt, bleibt weg. */
    public static void legend(Graphics2D g, Dimension size, Stage stage, Font font) {
        List<Entry> entries = new ArrayList<>();
        int height = 10;
        int left = 0;
        List<Layer> visible = stage.getStack().getVisible();
        for (Layer l : visible) {
            Entry e = entry(l, stage.getColouring(l), entries);
            if (e == null) {
                continue;
            }
            if (height + e.height() > size.height - 2 * EDGE - 50) {
                left++;
                continue;
            }
            entries.add(e);
            height += e.height();
        }
        if (entries.isEmpty() || size.width < 2.2 * LEGEND) {
            return;
        }
        height += left > 0 ? 16 : 0;
        g.setColor(PANEL);
        g.fillRoundRect(EDGE, EDGE, LEGEND, height, 12, 12);
        int x = EDGE + 10;
        int y = EDGE + 6;
        int w = LEGEND - 20;
        for (Entry e : entries) {
            g.setFont(font.deriveFont(Font.BOLD, 12f));
            g.setColor(TEXT);
            FontMetrics fm = g.getFontMetrics();
            String unit = e.unit.isEmpty() ? "" : " [" + e.unit + "]";
            g.drawString(clip(e.title, fm, w - fm.stringWidth(unit)) + unit, x, y + 13);
            int at = y + 20;
            g.setFont(font.deriveFont(Font.PLAIN, 11f));
            fm = g.getFontMetrics();
            if (e.ramp != null) {
                for (int i = 0; i < w; i++) {
                    g.setColor(new Color(e.ramp.getRamp((float) i / (w - 1))));
                    g.fillRect(x + i, at, 1, 12);
                }
                if (e.compass) {
                    compass(g, fm, e.ramp.getRange(), x, at + 12, w);
                } else {
                    ticks(g, fm, e.ramp.getRange(), x, at + 12, w);
                }
            } else {
                for (Row r : e.rows) {
                    if (r.line > 0) {
                        g.setStroke(new BasicStroke(r.line));
                        g.setColor(new Color(0xEC, 0xE6, 0xD6)); // Papier, damit auch dunkle Linien zu sehen sind
                        g.fillRect(x, at + 1, 18, 12);
                        g.setColor(new Color(r.rgb));
                        g.drawLine(x + 1, at + 7, x + 17, at + 7);
                        g.setStroke(new BasicStroke(1f));
                    } else if (r.rgb != 0) {
                        g.setColor(new Color(r.rgb));
                        g.fillRect(x, at + 1, 18, 12);
                        g.setColor(new Color(255, 255, 255, 70));
                        g.drawRect(x, at + 1, 17, 11);
                    }
                    g.setColor(TEXT);
                    g.drawString(clip(r.text, fm, w - 26), x + (r.rgb != 0 ? 26 : 0), at + 11);
                    at += 17;
                }
            }
            y += e.height();
        }
        if (left > 0) {
            g.setColor(QUIET);
            g.drawString(left == 1 ? "und eine weitere Ebene" : "und " + left + " weitere Ebenen", x, y + 11);
        }
    }

    /** Himmelsrichtungen statt Grad. */
    private static void compass(Graphics2D g, FontMetrics fm, ElevationClipRange range, int x, int y, int w) {
        g.setColor(TEXT);
        for (Tick t : compassTicks(range, w - 1, fm::stringWidth)) {
            g.drawLine((int) (x + t.at()), y, (int) (x + t.at()), y + 3);
            g.drawString(t.text(), (float) (x + t.from()), y + 15);
        }
    }

    /** Runde Werte unter dem Verlauf, höchstens fünf. */
    private static void ticks(Graphics2D g, FontMetrics fm, ElevationClipRange range, int x, int y, int w) {
        g.setColor(TEXT);
        List<Tick> at = ticks(range, w - 1, fm::stringWidth, 6);
        boolean marks = at.size() > 1 || range.getClipMax() > range.getClipMin();
        for (Tick t : at) {
            if (marks) {
                g.drawLine((int) Math.round(x + t.at()), y, (int) Math.round(x + t.at()), y + 3);
            }
            g.drawString(t.text(), (float) (x + t.from()), y + 15);
        }
    }

    /** Ein Wert mit so vielen Stellen, wie die Schrittweite verlangt. */
    public static String label(double v, double step) {
        if (Math.abs(v) >= 1e7 || Math.abs(step) < 1e-5) {
            return FileReport.number(Math.abs(v) < step * 1e-6 ? 0 : v);
        }
        double s = Math.abs(step);
        int digits = 0;
        while (digits < 6 && Math.abs(s * Math.pow(10, digits) - Math.rint(s * Math.pow(10, digits))) > 1e-6 * Math.pow(10, digits) * s) {
            digits++;
        }
        String t = String.format(Locale.GERMANY, "%,." + digits + "f", Math.abs(v) < s * 1e-6 ? 0 : v);
        return t.replace('-', '−');
    }

    private static Entry entry(Layer l, Colouring c, List<Entry> before) {
        RasterMetadataDTO m = l.getRaster().getMetadata();
        if (c.isPicture()) {
            List<Row> rows = new ArrayList<>();
            String[] names = m.getBandNames();
            int[] bands = l.getStyle().bands();
            boolean plain = m.getAppearance().colourBands() != null && java.util.Arrays.equals(bands, m.getAppearance().colourBands()) && names.length <= 4;
            for (int i = 0; i < 3 && !plain; i++) {
                rows.add(new Row(new int[] {0xFFE05555, 0xFF55C065, 0xFF5588E8}[i], bands[i] < names.length ? names[bands[i]] : ""));
            }
            return plain ? null : new Entry(l.getName(), "", null, rows); // ein gewöhnliches Luftbild erklärt sich selbst
        }
        if (c.isRamp()) {
            if (m.getAppearance().greyImage()) {
                return null;
            }
            for (Entry e : before) {
                // Kacheln mit gemeinsamer Skala brauchen nur eine Legende
                if (e.ramp != null && e.unit.equals(m.getUnit()) && same(e.ramp, c)) {
                    return null;
                }
            }
            return new Entry(l.getName(), m.getUnit(), c, List.of(), isCompass(l));
        }
        List<Row> rows = new ArrayList<>();
        Colouring.Contour lines = c.getContour();
        if (lines != null) {
            String unit = m.getUnit().isEmpty() ? "" : " " + m.getUnit();
            for (int strong = 0; strong < 2; strong++) {
                double step = strong == 0 ? lines.step() : lines.step() * lines.every();
                rows.add(new Row(0xFF000000 | ContourPainter.colour(c, lines, (c.getRange().getClipMin() + c.getRange().getClipMax()) / 2).getRGB(),
                        "alle " + label(step, step) + unit, strong == 0 ? 1.2f : 2.4f));
            }
            return new Entry(l.getName(), "", null, rows);
        }
        List<Colouring.Step> steps = c.getSteps();
        boolean single = c.isDiscrete();
        // Die größten Werte stehen oben, einzelne Klassen in ihrer Reihenfolge
        double least = steps.stream().mapToDouble(s -> s.high() - s.low()).filter(d -> d > 0).min().orElse(1);
        double digits = l.getStyle().division() == Style.Division.COUNT ? Math.pow(10, Math.floor(Math.log10(least)) - 1) : least;
        for (int i = 0; i < steps.size(); i++) {
            Colouring.Step s = steps.get(single ? i : steps.size() - 1 - i);
            if (rows.size() == MAX_ROWS - 1 && steps.size() > MAX_ROWS) {
                rows.add(new Row(0, "und " + (steps.size() - i) + " weitere"));
                break;
            }
            rows.add(new Row(s.rgb(), single ? FileReport.number(s.low()) : label(s.low(), digits) + " – " + label(s.high(), digits)));
        }
        return rows.isEmpty() ? null : new Entry(l.getName(), m.getUnit(), null, rows);
    }

    /** {@code true}: Die Werte sind Himmelsrichtungen. */
    public static boolean isCompass(Layer l) {
        return l.getRaster().getMetadata().getAnalysis() != null && l.getRaster().getMetadata().getAnalysis().isAngle();
    }

    private static boolean same(Colouring a, Colouring b) {
        return a.getRange().getClipMin() == b.getRange().getClipMin() && a.getRange().getClipMax() == b.getRange().getClipMax()
                && a.getRamp(0) == b.getRamp(0) && a.getRamp(0.37f) == b.getRamp(0.37f) && a.getRamp(1) == b.getRamp(1);
    }

    private static String clip(String text, FontMetrics fm, int width) {
        if (fm.stringWidth(text) <= width) {
            return text;
        }
        int n = text.length();
        while (n > 0 && fm.stringWidth(text.substring(0, n) + "…") > width) {
            n--;
        }
        return text.substring(0, n) + "…";
    }
}
