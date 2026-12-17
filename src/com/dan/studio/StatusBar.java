package com.dan.studio;

import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import javax.swing.JComponent;
import javax.swing.Timer;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.crs.CrsTransform;
import com.dan.layer.Prober.Probe;
import com.dan.layer.Prober.Reading;
import com.dan.raster.CoordinateText;
import com.dan.raster.FileReport;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;

/**
 * Die Zeile unter allem: links Meldungen und der Fortschritt beim Lesen großer
 * Dateien, rechts Koordinate, Wert und Zelle unter der Maus. Ein Klick auf die
 * Koordinate wechselt ihre Schreibweise.
 */
final class StatusBar extends JComponent {

    private static final long serialVersionUID = 1L;

    private static final int GAP = 18;
    /** So lange bleibt eine Meldung hell, danach tritt sie zurück. */
    private static final int BRIGHT_MILLIS = 6000;

    private String message = "";
    private Studio.Tone tone = Studio.Tone.INFO;
    private boolean bright;
    private double progress = 1;
    private String reading = "";
    private transient Probe probe;
    /** Platz für drei Farbwerte und eine Höhe statt für einen Wert. */
    private boolean wide;
    private StudioSettings.Coordinates style = StudioSettings.Coordinates.FILE;
    private transient Runnable click = () -> { };
    private transient RasterLocation from;
    private transient CrsTransform toDegrees;
    private final Timer fade = new Timer(BRIGHT_MILLIS, e -> {
        bright = false;
        repaint();
    });

    StatusBar() {
        setOpaque(true);
        setPreferredSize(new Dimension(200, 28));
        fade.setRepeats(false);
        setToolTipText("");
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (overCoordinate(e)) {
                    click.run();
                }
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                setCursor(overCoordinate(e) ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
            }
        };
        addMouseListener(m);
        addMouseMotionListener(m);
    }

    private boolean overCoordinate(MouseEvent e) {
        return e.getX() > getWidth() - widths()[0] - widths()[1] - widths()[2] - widths()[3];
    }

    @Override
    public String getToolTipText(MouseEvent e) {
        return overCoordinate(e) ? "Klick: " + style + "; wechselt die Schreibweise der Koordinate" : null;
    }

    void setClick(Runnable r) {
        click = r;
    }

    void setMessage(String text, Studio.Tone tone) {
        message = text;
        this.tone = tone;
        bright = true;
        fade.restart();
        repaint();
    }

    /** @param value 0 bis 1; ab 1 verschwindet der Balken */
    void setProgress(String what, double value) {
        reading = what;
        progress = value;
        repaint();
    }

    void setProbe(Probe p) {
        probe = p;
        wide = p == null ? wide : p.top().colours() != null || p.height() != null;
        repaint();
    }

    void setStyle(StudioSettings.Coordinates s) {
        style = s;
        repaint();
    }

    // ------------------------------------------------------------------ Texte

    /** Koordinate, Wert und Zelle unter der Maus, oder leere Texte. */
    String[] texts() {
        if (probe == null) {
            return new String[] {"", "", "", ""};
        }
        Reading top = probe.top();
        RasterLocation place = top.layer().getRaster() == null ? null : top.layer().getRaster().getMetadata().getLocation();
        if (place == null) {
            return new String[] {"", "", "", ""};
        }
        String value = value(top) + (probe.height() == null || probe.height().layer().getRaster() == null ? "" : " · Höhe " + value(probe.height()));
        Crs crs = place.getCrs();
        String system = style != StudioSettings.Coordinates.FILE && place.isConvertible() ? "WGS 84"
                : crs == null ? "" : crs.getCode() > 0 ? "EPSG:" + crs.getCode() : crs.getName();
        return new String[] {coordinate(place), value, "Zelle " + (top.column() + 1) + " | " + (top.row() + 1), system};
    }

    private static String value(Reading r) {
        if (r.colours() != null) {
            StringBuilder sb = new StringBuilder();
            for (float v : r.colours()) {
                sb.append(sb.isEmpty() ? "" : " | ").append(Float.isNaN(v) ? "–" : FileReport.number(v));
            }
            return sb.toString();
        }
        RasterMetadataDTO m = r.layer().getRaster().getMetadata();
        boolean angle = m.getAnalysis() != null && m.getAnalysis().isAngle();
        if (Float.isNaN(r.value())) {
            return angle ? "ohne Richtung" : "keine Daten"; // eben, oder es fehlen die Höhen
        }
        return m.formatWithUnit(r.value()) + (angle ? " " + CoordinateText.direction(r.value()) : "");
    }

    private String coordinate(RasterLocation place) {
        if (!place.isMetric()) {
            return "";
        }
        if (style != StudioSettings.Coordinates.FILE && place.isConvertible()) {
            if (from != place) {
                from = place;
                toDegrees = place.to(CrsRegistry.wgs84());
            }
            double[] p = toDegrees.apply(probe.x(), probe.y());
            return style == StudioSettings.Coordinates.DMS ? CoordinateText.dms(p[0], p[1]) : CoordinateText.pair(p, CrsRegistry.wgs84());
        }
        return CoordinateText.pair(new double[] {probe.x(), probe.y()}, place.getCrs());
    }

    /** Zum Kopieren: die Koordinate, wie sie hier steht, oder leer. */
    String coordinateUnderMouse() {
        return texts()[0];
    }

    // ------------------------------------------------------------------ Zeichnen

    /** Feste Breiten, damit die Angaben beim Bewegen der Maus nicht springen. */
    private int[] widths() {
        FontMetrics fm = getFontMetrics(Look.font(12f));
        return new int[] {fm.stringWidth("564.267,06 m Ost, 5.113.037,98 m Nord ") + GAP, fm.stringWidth(wide ? "255 | 255 | 255 · Höhe 1.234,56 m" : "337,5° Nordwesten") + GAP, fm.stringWidth("Zelle 88888 | 88888") + GAP,
            fm.stringWidth("EPSG:88888") + GAP};
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = Look.smooth(g0);
        int w = getWidth();
        int h = getHeight();
        g.setColor(Look.deep());
        g.fillRect(0, 0, w, h);
        g.setColor(Look.line());
        g.drawLine(0, 0, w, 0);
        g.setFont(Look.font(12f));
        FontMetrics fm = g.getFontMetrics();
        int base = (h + fm.getAscent() - fm.getDescent()) / 2;

        String[] texts = texts();
        int[] widths = widths();
        int x = w;
        for (int i = 3; i >= 0; i--) {
            x -= widths[i];
            g.setColor(Look.line());
            g.drawLine(x, 6, x, h - 7);
            g.setColor(i == 0 || i == 1 ? Look.text() : Look.quiet());
            g.drawString(Look.clip(texts[i], fm, widths[i] - GAP / 2), x + GAP / 2, base);
        }
        int right = x - GAP;
        int left = 12;
        if (progress < 1) {
            String t = reading + " " + (int) (progress * 100) + " %";
            g.setColor(Look.text());
            g.drawString(t, left, base);
            left += fm.stringWidth(reading + " 100 %") + 10;
            g.setColor(Look.line());
            g.fillRoundRect(left, h / 2 - 3, 120, 6, 6, 6);
            g.setColor(Look.primary());
            g.fillRoundRect(left, h / 2 - 3, (int) (120 * progress), 6, 6, 6);
            left += 120 + GAP;
        }
        Color c = tone == Studio.Tone.ERROR ? Look.ERROR : bright ? Look.text() : Look.quiet();
        if (bright && tone == Studio.Tone.SUCCESS) {
            c = Look.primary();
        }
        g.setColor(c);
        g.drawString(Look.clip(message, fm, right - left), left, base);
        g.dispose();
    }
}
