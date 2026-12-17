package com.dan.studio;

import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JPanel;

import com.dan.flabel.FLabel;
import com.dan.layer.Sketch;
import com.dan.raster.CoordinateText;
import com.dan.raster.FileReport;
import com.dan.raster.MeasureText;
import com.dan.steuerhaus.Befehle;

/** Bereich „Messen“: Werkzeuge als Symbole, darunter die Maße der Zeichnung, schon während sie entsteht. */
final class MeasurePanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Studio studio;
    private final Figures figures = new Figures(1);
    private final FLabel hint = Dialogs.label("", Look.quiet());

    MeasurePanel(Studio studio, Supplier<Befehle> register) {
        this.studio = studio;
        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setOpaque(false);
        JPanel tools = new JPanel(new GridLayout(2, 4, 2, 2));
        tools.setOpaque(false);
        StudioIcon[] icons = {StudioIcon.RULER, StudioIcon.AREA, StudioIcon.BOX, StudioIcon.REMOVE, StudioIcon.PROFILE, StudioIcon.VOLUME, StudioIcon.CROP, StudioIcon.CALCULATOR};
        String[] ids = {"measure.line", "measure.area", "measure.box", "measure.clear", "tool.profile", "tool.volume", "tool.crop", "tool.calculator"};
        for (int i = 0; i < icons.length; i++) {
            tools.add(new CommandButton(icons[i], ids[i], register));
        }
        for (JComponent c : new JComponent[] {tools, hint, figures}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            add(c);
            add(Box.createVerticalStrut(4));
        }
        tools.setMaximumSize(new Dimension(Integer.MAX_VALUE, tools.getPreferredSize().height));
        studio.drawing.addListener(this::sync);
        sync();
    }

    private void sync() {
        Sketch s = studio.drawing.getPreview();
        boolean active = studio.drawing.isActive();
        String text = !active ? s == null ? "Nichts gemessen" : s.isCrossed() ? "Der Umriss überschneidet sich" : ""
                : s == null ? studio.drawing.getKind() == Sketch.Kind.BOX ? "Aufziehen oder zwei Ecken anklicken" : "Ersten Punkt anklicken" : "Doppelklick schließt ab";
        hint.setText(text);
        hint.setVisible(!text.isEmpty());
        hint.setMaximumSize(new Dimension(Integer.MAX_VALUE, hint.getPreferredSize().height));
        figures.set(s == null ? Map.of() : figures(s));
        revalidate();
        repaint();
        studio.repaintTools();
    }

    /** Die Maße einer Zeichnung, so wie sie im Bereich stehen. */
    static Map<String, String> figures(Sketch s) {
        Map<String, String> out = new LinkedHashMap<>();
        boolean m = s.isMetric();
        if (!s.isClosed()) {
            if (s.size() > 1) {
                out.put("Länge", MeasureText.length(s.getLength(), m));
                if (s.size() > 2) {
                    out.put("Letztes Stück", MeasureText.length(s.getSide(s.getSides() - 1), m));
                }
                out.put("Luftlinie", MeasureText.length(s.getShortest(), m));
                double a = s.getDirection();
                if (a == a) {
                    out.put("Richtung", FileReport.number(Math.rint(a * 10) / 10) + "° " + CoordinateText.direction(a));
                }
            }
            return out;
        }
        if (s.getSides() > 2) {
            if (!s.isCrossed()) {
                out.put("Fläche", MeasureText.area(s.getArea(), m));
            }
            out.put("Umfang", MeasureText.length(s.getLength(), m));
            if (s.getKind() == Sketch.Kind.BOX) {
                out.put("Breite", MeasureText.length(s.getSide(0), m));
                out.put("Höhe", MeasureText.length(s.getSide(1), m));
            }
        } else if (s.getSides() > 0) {
            out.put("Erste Seite", MeasureText.length(s.getSide(0), m));
        }
        return out;
    }

    /** Maße und Eckpunkte als Text mit Tabulatoren. */
    static String table(Sketch s) {
        StringBuilder sb = new StringBuilder(s.getKind().toString()).append('\n');
        figures(s).forEach((k, v) -> sb.append(k).append('\t').append(v).append('\n'));
        String unit = s.isMetric() ? "m" : "Zellen";
        if (s.isClosed()) {
            sb.append(String.format(java.util.Locale.GERMANY, "Fläche genau in %s\t%.3f%n", s.isMetric() ? "m²" : unit, s.getArea()));
        }
        sb.append(String.format(java.util.Locale.GERMANY, "%s genau in %s\t%.4f%n", s.isClosed() ? "Umfang" : "Länge", unit, s.getLength()));
        double[] c = s.getCorners();
        if (s.getPlace().getCrs() != null) {
            sb.append("System\t").append(s.getPlace().getCrs()).append('\n');
        }
        for (int i = 0; i < c.length; i += 2) {
            sb.append("Punkt ").append(i / 2 + 1).append('\t').append(CoordinateText.pair(new double[] {c[i], c[i + 1]}, s.getPlace().getCrs())).append('\n');
        }
        return sb.toString().replace("\r", "");
    }
}
