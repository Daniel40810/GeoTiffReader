package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.Timer;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fcombobox.FComboBox;
import com.dan.flabel.FLabel;
import com.dan.ftextfield.FTextfield;
import com.dan.layer.Layer;
import com.dan.layer.Sketch;
import com.dan.raster.CoordinateText;
import com.dan.raster.FileReport;
import com.dan.raster.MeasureText;
import com.dan.raster.Outline;
import com.dan.raster.Raster;
import com.dan.raster.RasterMetadataDTO;
import com.dan.raster.Volume;

/**
 * Fenster „Volumen“: der Rauminhalt zwischen einer Ebene und einer
 * Bezugsfläche innerhalb der gemessenen Fläche. Wird die Fläche verändert,
 * rechnet es neu.
 */
final class VolumeDialog {

    /** Wovon aus gemessen wird. */
    enum Reference {
        LOWEST("Tiefster Punkt am Rand", "Eine waagerechte Fläche durch den tiefsten Punkt des Umrisses"),
        HIGHEST("Höchster Punkt am Rand", "Eine waagerechte Fläche durch den höchsten Punkt des Umrisses, gut für Gruben und Becken"),
        PLANE("Ebene durch den Rand", "Die schräge Ebene, die dem Rand am nächsten kommt; gut für Halden am Hang"),
        LEVEL("Feste Höhe", "Eine waagerechte Fläche in der angegebenen Höhe"),
        LAYER("Andere Ebene", "Der Unterschied zu einem anderen Gelände, etwa vor und nach einem Aushub");

        private final String title;
        private final String hint;

        Reference(String title, String hint) {
            this.title = title;
            this.hint = hint;
        }

        @Override
        public String toString() { return title; }
    }

    private record Result(Sketch sketch, Layer layer, Reference reference, Volume volume, Volume.Rim rim, double level) { }

    private final Studio studio;
    private final LayerChoice layer;
    private final LayerChoice other;
    private final FComboBox reference = new FComboBox((Object[]) Reference.values());
    private final FTextfield level = new FTextfield("");
    private final FLabel levelLabel = Dialogs.label("Höhe", Look.quiet());
    private final FLabel otherLabel = Dialogs.label("Vergleich mit", Look.quiet());
    private final Figures figures = new Figures(1);
    private final FLabel status = Dialogs.label("", Look.quiet());
    private final FButton copy = new FButton();
    private final Background<Result> work = new Background<>();
    private final Timer soon = new Timer(60, e -> compute());
    private final Runnable follow = soon::restart;
    private Result shown;

    private VolumeDialog(Studio studio) {
        this.studio = studio;
        soon.setRepeats(false);
        layer = new LayerChoice(studio, Studio::canAnalyse, null, studio.layers.getActive(), this::otherLayer);
        other = new LayerChoice(studio, l -> Studio.canAnalyse(l) && l != layer.get(), null, null, follow);
    }

    private void otherLayer() {
        other.refresh();
        level.setText("");
        follow.run();
    }

    static VolumeDialog show(Window owner, Studio studio) {
        VolumeDialog d = new VolumeDialog(studio);
        d.open(owner);
        return d;
    }

    private void open(Window owner) {
        FDialog dialog = Dialogs.window(owner, "Volumen", 640, 560, false);
        JPanel top = Dialogs.grid();
        level.setPreferredSize(new Dimension(120, 40));
        Dialogs.row(top, 0, Dialogs.label("Ebene", Look.quiet()), layer.box);
        Dialogs.row(top, 1, Dialogs.label("Bezugsfläche", Look.quiet()), reference);
        Dialogs.row(top, 2, levelLabel, level);
        Dialogs.row(top, 3, otherLabel, other.box);
        reference.addActionListener(e -> {
            sync();
            follow.run();
        });
        level.addActionListener(e -> follow.run());
        level.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                if (reference.getSelectedItem() == Reference.LEVEL) {
                    follow.run();
                }
            }
        });
        copy.setText("Kopieren");
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(table()), null);
            status.setText("In die Zwischenablage kopiert");
        });
        FButton again = Dialogs.button("Neue Fläche", () -> studio.measure(Sketch.Kind.AREA, null));
        JPanel middle = new JPanel(new BorderLayout());
        middle.setOpaque(false);
        middle.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        middle.add(figures, BorderLayout.NORTH);
        JPanel south = new JPanel(new BorderLayout(0, 8));
        south.setOpaque(false);
        south.add(status, BorderLayout.NORTH);
        south.add(Dialogs.buttons(again, copy, Dialogs.button("Schließen", dialog::dispose)), BorderLayout.SOUTH);
        JPanel pane = dialog.getComponentPane();
        pane.add(top, BorderLayout.NORTH);
        pane.add(middle, BorderLayout.CENTER);
        pane.add(south, BorderLayout.SOUTH);
        studio.drawing.addListener(follow);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                dispose();
            }
        });
        sync();
        compute();
        Dialogs.show(dialog);
    }

    void dispose() {
        soon.stop();
        work.cancel();
        studio.drawing.removeListener(follow);
        layer.dispose();
        other.dispose();
    }

    private void sync() {
        Reference r = (Reference) reference.getSelectedItem();
        reference.setToolTipText(r.hint);
        level.setVisible(r == Reference.LEVEL);
        levelLabel.setVisible(r == Reference.LEVEL);
        other.box.setVisible(r == Reference.LAYER);
        otherLabel.setVisible(r == Reference.LAYER);
        if (r == Reference.LEVEL && level.getText().isBlank() && shown != null && shown.rim != null) {
            level.setText(FileReport.number((float) shown.rim.low()).replace(".", ""));
        }
        level.revalidate();
    }

    /** Wählt die Bezugsfläche, als hätte der Benutzer es getan. */
    void choose(Reference r, String height, Layer compared) {
        if (height != null) {
            level.setText(height);
        }
        if (compared != null) {
            other.choose(compared);
        }
        reference.setSelectedItem(r);
        sync();
        compute();
    }

    private void compute() {
        Sketch s = studio.drawing.getSketch();
        Layer l = layer.get();
        Reference r = (Reference) reference.getSelectedItem();
        if (studio.drawing.isActive()) {
            status.setText("Die neue Fläche ist noch nicht fertig: Doppelklick oder Eingabe schließt sie ab");
            return;
        }
        Float height = level.getText().isBlank() ? null : LayerSettings.number(level.getText());
        Layer o = other.get();
        String missing = l == null ? "Keine Ebene mit Messwerten geöffnet" : s == null || !s.isClosed() || !s.isMeasurable() ? "Keine Fläche gezeichnet"
                : s.isCrossed() ? "Der Umriss überschneidet sich; was innen liegt, ist nicht eindeutig" : r == Reference.LEVEL && height == null ? "Bitte eine Höhe angeben"
                : r == Reference.LAYER && o == null ? "Keine zweite Ebene mit Messwerten geöffnet" : null;
        if (missing != null) {
            work.cancel();
            clear(missing);
            return;
        }
        Raster raster = l.getRaster();
        Raster compared = r == Reference.LAYER ? o.getRaster() : null;
        status.setText("Wird gerechnet …");
        work.run((cancelled, progress) -> {
            Outline outline = s.outline(raster.getMetadata().getLocation());
            Volume.Rim rim = Volume.rim(raster, outline);
            double base = switch (r) {
                case LOWEST -> rim == null ? Double.NaN : rim.low();
                case HIGHEST -> rim == null ? Double.NaN : rim.high();
                case LEVEL -> height;
                default -> Double.NaN;
            };
            if (rim == null && r != Reference.LEVEL && r != Reference.LAYER) {
                throw new IllegalStateException("Am Rand der Fläche hat die Ebene keine Werte; bitte eine andere Bezugsfläche wählen");
            }
            Volume v = Volume.of(raster, outline, switch (r) {
                case PLANE -> rim.plane();
                case LAYER -> new Volume.Surface(compared);
                default -> new Volume.Level(base);
            }, cancelled, progress);
            return v == null ? null : new Result(s, l, r, v, rim, base);
        }, this::set, this::clear, n -> status.setText("Wird gerechnet … " + n + " %"));
    }

    private void clear(String why) {
        shown = null;
        status.setText(why);
        copy.setEnabled(false);
        figures.set(Map.of());
    }

    private void set(Result r) {
        if (r.layer.getRaster() == null) {
            clear("Die Ebene wurde inzwischen geschlossen");
            return;
        }
        shown = r;
        status.setText(String.format(java.util.Locale.GERMANY, "Aus %,d Zellen, die am Rand anteilig zählen", r.volume.getCells()));
        copy.setEnabled(true);
        figures.set(figures());
        sync();
    }

    Volume getVolume() { return shown == null ? null : shown.volume; }

    /** Was im Fenster steht. */
    Map<String, String> figures() {
        Volume v = shown.volume;
        RasterMetadataDTO m = shown.layer.getRaster().getMetadata();
        boolean metric = shown.sketch.isMetric();
        String unit = v.isCubic() && metric ? null : m.getUnit();
        boolean change = shown.reference == Reference.LAYER;
        Map<String, String> out = new LinkedHashMap<>();
        if (v.getCells() == 0) {
            out.put("Fläche ohne Daten", MeasureText.area(v.getEmpty(), metric));
            return out;
        }
        out.put(change ? "Auftrag (höher als der Vergleich)" : "Volumen über der Bezugsfläche", MeasureText.volume(v.getAbove(), unit));
        out.put(change ? "Abtrag (tiefer als der Vergleich)" : "Volumen darunter", MeasureText.volume(v.getBelow(), unit));
        out.put("Bilanz", MeasureText.volume(v.getAbove() - v.getBelow(), unit));
        if (shown.level == shown.level) {
            out.put("Höhe der Bezugsfläche", value(m, shown.level));
        }
        out.put("Fläche", MeasureText.area(v.getArea(), metric));
        out.put(change ? "davon höher" : "davon darüber", MeasureText.area(v.getAreaAbove(), metric));
        if (v.getEmpty() > 0) {
            out.put("Fläche ohne Daten", MeasureText.area(v.getEmpty(), metric));
        }
        if (v.isCubic() && metric) {
            out.put("Oberfläche des Geländes", MeasureText.area(v.getSurface(), true));
        }
        out.put("Kleinster und größter Wert", value(m, v.getMin()) + " bis " + value(m, v.getMax()));
        out.put("Mittelwert", value(m, v.getMean()));
        return out;
    }

    /** Auf ein Zehntausendstel der Spanne; mehr Stellen täuschten Genauigkeit nur vor. */
    private String value(RasterMetadataDTO m, double v) {
        return ProfileDialog.rounded(m, v, shown.volume.getMax() - shown.volume.getMin());
    }

    /** Alles, was im Fenster steht, und die Rauminhalte mit allen Stellen. */
    String table() {
        Volume v = shown.volume;
        StringBuilder sb = new StringBuilder("Volumen\t").append(shown.layer.getName()).append('\n');
        sb.append("Bezugsfläche\t").append(shown.reference == Reference.LAYER ? other.get() : shown.reference).append('\n');
        figures().forEach((k, t) -> sb.append(k).append('\t').append(t).append('\n'));
        sb.append(String.format(java.util.Locale.GERMANY, "Darüber genau\t%.3f%nDarunter genau\t%.3f%nFläche genau in m²\t%.3f%n", v.getAbove(), v.getBelow(), v.getArea()));
        double[] c = shown.sketch.getCorners();
        for (int i = 0; i < c.length; i += 2) {
            sb.append("Ecke ").append(i / 2 + 1).append('\t').append(CoordinateText.pair(new double[] {c[i], c[i + 1]}, shown.sketch.getPlace().getCrs())).append('\n');
        }
        return sb.toString();
    }
}
