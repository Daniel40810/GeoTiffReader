package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.Timer;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.flabel.FLabel;
import com.dan.layer.Layer;
import com.dan.layer.SceneFrame;
import com.dan.layer.Sketch;
import com.dan.raster.CoordinateText;
import com.dan.raster.MeasureText;
import com.dan.raster.Profile;
import com.dan.raster.Raster;
import com.dan.raster.RasterMetadataDTO;

/**
 * Fenster „Höhenprofil“: die Werte einer Ebene entlang der gemessenen Strecke,
 * auf Wunsch im Vergleich mit einer zweiten. Wird die Strecke verändert oder
 * neu gezogen, folgt das Profil.
 */
final class ProfileDialog {

    /** Das Ergebnis einer Rechnung, mit allem, woraus es entstand. */
    private record Result(Sketch sketch, Sketch.Way way, Layer layer, Layer other, Profile first, Profile second) { }

    private final Studio studio;
    private final LayerChoice layer;
    private final LayerChoice other;
    private final ProfileView view = new ProfileView(this::point);
    private final Figures figures = new Figures(3);
    private final FLabel status = Dialogs.label("", Look.quiet());
    private final FButton copy = new FButton();
    private final Background<Result> work = new Background<>();
    private final Timer soon = new Timer(30, e -> compute());
    private final Runnable follow = soon::restart;
    private Result shown;

    private ProfileDialog(Studio studio) {
        this.studio = studio;
        soon.setRepeats(false);
        layer = new LayerChoice(studio, Studio::canAnalyse, null, studio.layers.getActive(), this::otherLayer);
        other = new LayerChoice(studio, l -> Studio.canAnalyse(l) && l != layer.get() && unit(l).equals(unit(layer.get())), "keiner", null, follow);
    }

    private static String unit(Layer l) {
        return l == null || !l.isReady() ? "" : l.getRaster().getMetadata().getUnit();
    }

    /** Vergleichen lässt sich nur, was dieselbe Einheit hat. */
    private void otherLayer() {
        other.refresh();
        follow.run();
    }

    static ProfileDialog show(Window owner, Studio studio) {
        ProfileDialog d = new ProfileDialog(studio);
        d.open(owner);
        return d;
    }

    private void open(Window owner) {
        FDialog dialog = Dialogs.window(owner, "Höhenprofil", 900, 640, false);
        JPanel top = Dialogs.grid();
        Dialogs.cell(top, 0, 0, Dialogs.label("Ebene", Look.quiet()), 0);
        Dialogs.cell(top, 1, 0, layer.box, 1);
        Dialogs.cell(top, 2, 0, Dialogs.label("Vergleich mit", Look.quiet()), 0);
        Dialogs.cell(top, 3, 0, other.box, 1);
        other.box.setToolTipText("Eine zweite Ebene mit derselben Einheit, etwa dasselbe Gelände zu einer anderen Zeit");
        copy.setText("Kopieren");
        copy.setToolTipText("Alle Stellen mit Entfernung, Koordinate und Wert als Tabelle");
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(table()), null);
            status.setText("In die Zwischenablage kopiert");
        });
        FButton again = Dialogs.button("Neue Strecke", () -> studio.measure(Sketch.Kind.LINE, null));
        JPanel last = new JPanel(new BorderLayout());
        last.setOpaque(false);
        last.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        last.add(status, BorderLayout.CENTER);
        last.add(Dialogs.buttons(again, copy, Dialogs.button("Schließen", dialog::dispose)), BorderLayout.EAST);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(figures, BorderLayout.NORTH);
        south.add(last, BorderLayout.SOUTH);
        JPanel pane = dialog.getComponentPane();
        pane.add(top, BorderLayout.NORTH);
        pane.add(view, BorderLayout.CENTER);
        pane.add(south, BorderLayout.SOUTH);
        studio.drawing.addListener(follow);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                dispose();
            }
        });
        compute();
        Dialogs.show(dialog);
    }

    void dispose() {
        soon.stop();
        work.cancel();
        studio.drawing.removeListener(follow);
        layer.dispose();
        other.dispose();
        point(-1);
    }

    private void compute() {
        Sketch s = studio.drawing.getSketch();
        Layer l = layer.get();
        Layer o = other.get();
        if (studio.drawing.isActive()) {
            status.setText("Die neue Strecke ist noch nicht fertig: Doppelklick oder Eingabe schließt sie ab");
            return; // bis dahin bleibt das bisherige Profil stehen
        }
        if (l == null || s == null || !s.isMeasurable()) {
            work.cancel();
            clear(l == null ? "Keine Ebene mit Messwerten geöffnet" : "Keine Strecke gezeichnet");
            return;
        }
        Raster first = l.getRaster();
        Raster second = o == null ? null : o.getRaster();
        if (shown == null) {
            view.setWaiting("Wird gelesen …");
        }
        work.run((cancelled, progress) -> {
            Sketch.Way way = s.way(first.getMetadata().getLocation());
            Profile p = Profile.of(first, way.cells(), way.distance(), cancelled);
            Profile q = second == null ? null : Profile.of(second, s.cells(way.xy(), second.getMetadata().getLocation()), way.distance(), cancelled);
            return p == null || second != null && q == null ? null : new Result(s, way, l, o, p, q);
        }, this::set, this::clear, n -> { });
    }

    private void clear(String why) {
        shown = null;
        view.set(null);
        view.setWaiting(why);
        status.setText("");
        copy.setEnabled(false);
        figures.set(Map.of());
    }

    private void set(Result r) {
        shown = r;
        RasterMetadataDTO m = r.layer.getRaster() == null ? null : r.layer.getRaster().getMetadata();
        if (m == null) {
            clear("Die Ebene wurde inzwischen geschlossen");
            return;
        }
        view.set(new ProfileView.Content(r.first, r.second, new String[] {r.layer.getName(), r.other == null ? "" : r.other.getName()}, m,
                studio.stage.getColouring(r.layer), r.way.corners(), r.sketch.isMetric()));
        status.setText(r.way.distance().length + " Stellen, im Abstand von " + MeasureText.length(r.first.getLength() / Math.max(1, r.first.size() - 1), r.sketch.isMetric()));
        copy.setEnabled(true);
        figures.set(figures());
    }

    Profile getProfile() { return shown == null ? null : shown.first; }

    Profile getOther() { return shown == null ? null : shown.second; }

    LayerChoice getComparison() { return other; }

    /** Die Kennzahlen, so wie sie im Fenster stehen. */
    Map<String, String> figures() {
        Profile p = shown.first;
        RasterMetadataDTO m = shown.layer.getRaster().getMetadata();
        Map<String, String> out = new LinkedHashMap<>();
        out.put("Länge", MeasureText.length(p.getLength(), shown.sketch.isMetric()));
        if (p.isEmpty()) {
            return out;
        }
        float a = p.getValue(0);
        float b = p.getValue(p.size() - 1);
        out.put("Am Anfang", a != a ? "keine Daten" : value(m, a));
        out.put("Am Ende", b != b ? "keine Daten" : value(m, b));
        if (a == a && b == b) {
            out.put("Unterschied", value(m, (double) b - a));
        }
        out.put("Kleinster Wert", value(m, p.getValue(p.getLowest())));
        out.put("Größter Wert", value(m, p.getValue(p.getHighest())));
        out.put("Mittelwert", value(m, p.getMean()));
        if (p.isHeight()) {
            out.put("Anstieg gesamt", value(m, p.getAscent()));
            out.put("Abstieg gesamt", value(m, p.getDescent()));
            if (shown.sketch.isMetric()) {
                out.put("Über das Gelände", MeasureText.length(p.getSurface(), true));
                out.put("Steilstes Stück", MeasureText.slope(p.getSteepest()));
            }
        }
        if (shown.second != null) {
            double sum = 0;
            double most = 0;
            int n = 0;
            for (int i = 0; i < p.size(); i++) {
                double d = (double) shown.second.getValue(i) - p.getValue(i);
                if (d == d) {
                    sum += d;
                    most = Math.abs(d) > Math.abs(most) ? d : most;
                    n++;
                }
            }
            out.put("Vergleich im Mittel", n == 0 ? "–" : value(m, sum / n));
            out.put("Größte Abweichung", n == 0 ? "–" : value(m, most));
        }
        return out;
    }

    private String value(RasterMetadataDTO m, double v) {
        return rounded(m, v, shown.first.getValue(shown.first.getHighest()) - (double) shown.first.getValue(shown.first.getLowest()));
    }

    /** Ein Wert mit Einheit, gerundet auf ein Zehntausendstel einer Spanne. */
    static String rounded(RasterMetadataDTO m, double v, double span) {
        if (!(span > 0)) {
            return m.formatWithUnit((float) v);
        }
        double unit = Math.pow(10, Math.floor(Math.log10(span)) - 3);
        double per = Math.rint(1 / unit);
        return m.formatWithUnit((float) (per >= 1 ? Math.rint(v * per) / per : Math.rint(v / unit) * unit));
    }

    /** Zeigt die Stelle unter der Maus auch in Karte und 3D-Bild. */
    private void point(int i) {
        SceneFrame f = studio.stage.getFrame();
        double[] at = null;
        if (i >= 0 && shown != null && f != null) {
            double[] cell = shown.sketch.getPlace().toCell(shown.way.xy()[2 * i], shown.way.xy()[2 * i + 1]);
            at = new double[2];
            f.place(shown.sketch.getPlace()).model(cell[0], cell[1], at);
        }
        studio.map.setTwin(at);
        studio.canvas.setTwin(at);
    }

    /** Kennzahlen und alle Stellen mit Tabulatoren getrennt. */
    String table() {
        StringBuilder sb = new StringBuilder("Höhenprofil\t").append(shown.layer.getName()).append('\n');
        figures().forEach((k, v) -> sb.append(k).append('\t').append(v).append('\n'));
        boolean geographic = shown.sketch.getPlace().getCrs() != null && shown.sketch.getPlace().getCrs().isGeographic();
        String unit = shown.sketch.isMetric() ? "m" : "Zellen";
        sb.append("\nEntfernung in ").append(unit).append(geographic ? "\tLänge\tBreite\t" : "\tOst\tNord\t").append(shown.layer.getName());
        sb.append(shown.second == null ? "\n" : "\t" + shown.other.getName() + "\n");
        for (int i = 0; i < shown.first.size(); i++) {
            sb.append(String.format(java.util.Locale.GERMANY, "%.3f", shown.first.getDistance(i)));
            for (int k = 0; k < 2; k++) {
                sb.append('\t').append(CoordinateText.format(shown.way.xy()[2 * i + k], shown.sketch.getPlace().getCrs()).replace(".", ""));
            }
            for (Profile p : new Profile[] {shown.first, shown.second}) {
                if (p != null) {
                    float v = p.getValue(i);
                    sb.append('\t').append(v != v ? "" : String.format(java.util.Locale.GERMANY, "%s", com.dan.raster.FileReport.number(v)).replace(".", ""));
                }
            }
            sb.append('\n');
        }
        return sb.toString();
    }
}
