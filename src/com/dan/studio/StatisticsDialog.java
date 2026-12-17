package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingWorker;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.flabel.FLabel;
import com.dan.layer.Colouring;
import com.dan.layer.Layer;
import com.dan.layer.LayerLoader;
import com.dan.map.Decoration;
import com.dan.raster.CoordinateText;
import com.dan.raster.FileReport;
import com.dan.raster.Picture;
import com.dan.raster.Raster;
import com.dan.raster.RasterMetadataDTO;
import com.dan.raster.Summary;

/**
 * Fenster „Statistik und Histogramm“ zu einer Ebene, gerechnet über alle Zellen
 * der vollen Auflösung. Das Hauptfenster bleibt bedienbar.
 */
final class StatisticsDialog {

    private final Raster[] rasters;
    private final String title;
    private final HistogramView view;
    private final JPanel figures = Dialogs.grid();
    private final FLabel status = Dialogs.label("", Look.quiet());
    private final FButton copy = new FButton();
    private SwingWorker<Summary, Void> worker;
    private Raster shown;
    private Summary summary;

    private StatisticsDialog(Layer layer, Colouring colours) {
        Picture p = layer.getPicture();
        rasters = p == null ? new Raster[] {layer.getRaster()} : new Raster[] {p.getBand(0), p.getBand(1), p.getBand(2)};
        title = layer.getName();
        view = new HistogramView(colours, layer.getAnalysis() == null ? "Wert" : layer.getAnalysis().kind().toString(), rasters[0].getMetadata().getUnit(), Decoration.isCompass(layer));
    }

    /** @param colours Farben der Balken */
    static StatisticsDialog show(Window owner, Layer layer, Colouring colours) {
        StatisticsDialog d = new StatisticsDialog(layer, colours);
        d.open(owner);
        return d;
    }

    private void open(Window owner) {
        FDialog dialog = Dialogs.window(owner, "Statistik und Histogramm - " + title, 820, 620, false);
        FCheckBox logarithmic = new FCheckBox("Seltene Werte hervorheben");
        logarithmic.setToolTipText("Die Höhe der Balken zählt logarithmisch: jede Linie steht für zehnmal so viele Zellen");
        logarithmic.addActionListener(e -> view.setLogarithmic(logarithmic.isSelected()));
        JPanel top = new JPanel(new BorderLayout(12, 0));
        top.setOpaque(false);
        top.add(logarithmic, BorderLayout.EAST);
        if (rasters.length > 1) {
            String[] names = new String[rasters.length];
            for (int i = 0; i < names.length; i++) {
                names[i] = new String[] {"Rot", "Grün", "Blau"}[i] + ": " + rasters[i].getMetadata().getBandName();
            }
            FComboBox band = new FComboBox((Object[]) names);
            band.addActionListener(e -> compute(rasters[Math.max(0, band.getSelectedIndex())]));
            top.add(band, BorderLayout.CENTER);
        }
        copy.setText("Kopieren");
        copy.setToolTipText("Kennzahlen und Klassen als Tabelle, etwa für eine Tabellenkalkulation");
        copy.setEnabled(false);
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(table()), null);
            status.setText("In die Zwischenablage kopiert");
        });
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.add(figures, BorderLayout.NORTH);
        JPanel last = new JPanel(new BorderLayout());
        last.setOpaque(false);
        last.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        last.add(status, BorderLayout.CENTER);
        last.add(Dialogs.buttons(copy, Dialogs.button("Schließen", dialog::dispose)), BorderLayout.EAST);
        south.add(last, BorderLayout.SOUTH);

        JPanel pane = dialog.getComponentPane();
        pane.add(top, BorderLayout.NORTH);
        pane.add(view, BorderLayout.CENTER);
        pane.add(south, BorderLayout.SOUTH);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                worker.cancel(false);
            }
        });
        compute(rasters[0]);
        Dialogs.show(dialog);
    }

    private void compute(Raster raster) {
        if (worker != null) {
            worker.cancel(false);
        }
        shown = raster;
        summary = null;
        copy.setEnabled(false);
        view.set(null);
        view.setWaiting("Wird gerechnet …");
        status.setText("Alle Zellen werden gezählt …");
        SwingWorker<Summary, Void> mine = new SwingWorker<>() {
            @Override
            protected Summary doInBackground() throws Exception {
                return Summary.of(raster, this::isCancelled, p -> setProgress((int) (100 * Math.max(0, Math.min(1, p)))));
            }

            @Override
            protected void done() {
                if (worker == this && !isCancelled()) {
                    try {
                        set(get());
                    } catch (Exception ex) {
                        String why = ex instanceof CancellationException ? "Abgebrochen"
                                : raster.isClosed() ? "Die Ebene wurde inzwischen geschlossen oder neu geladen" : LayerLoader.reason(ex);
                        view.setWaiting(why);
                        status.setText("");
                    }
                }
            }
        };
        mine.addPropertyChangeListener(e -> {
            if ("progress".equals(e.getPropertyName()) && worker == mine && !mine.isDone()) {
                status.setText("Alle Zellen werden gezählt … " + e.getNewValue() + " %");
            }
        });
        worker = mine;
        mine.execute();
    }

    private void set(Summary s) {
        summary = s;
        view.set(s);
        status.setText("Klassenbreite " + Decoration.label(s.getClassWidth(), s.getClassWidth()) + unit(shown.getMetadata()));
        copy.setEnabled(s.getValid() > 0);
        figures.removeAll();
        int i = 0;
        Map<String, String> all = figures();
        int rows = (all.size() + 2) / 3;
        for (Map.Entry<String, String> e : all.entrySet()) {
            JComponent name = Dialogs.label(e.getKey(), Look.quiet());
            JComponent value = Dialogs.label(e.getValue(), Look.text());
            name.setPreferredSize(new Dimension(150, name.getPreferredSize().height));
            Dialogs.cell(figures, 2 * (i / rows), i % rows, name, 0);
            Dialogs.cell(figures, 2 * (i / rows) + 1, i % rows, value, 1);
            i++;
        }
        figures.revalidate();
        figures.repaint();
    }

    private static String unit(RasterMetadataDTO m) {
        return m.getUnit().isEmpty() ? "" : m.getUnit().equals("°") ? "°" : " " + m.getUnit();
    }

    Summary getSummary() { return summary; }

    /** Die Kennzahlen, so wie sie im Fenster stehen. */
    Map<String, String> figures() {
        Summary s = summary;
        RasterMetadataDTO m = shown.getMetadata();
        Map<String, String> out = new LinkedHashMap<>();
        long all = s.getValid() + s.getEmpty();
        out.put("Zellen mit Wert", String.format(Locale.GERMANY, "%,d", s.getValid()));
        out.put(m.getAnalysis() != null && m.getAnalysis().isAngle() ? "Ohne Richtung" : "Ohne Daten",
                String.format(Locale.GERMANY, "%,d", s.getEmpty()) + (s.getEmpty() == 0 ? "" : " (" + HistogramView.percent((double) s.getEmpty() / all) + ")"));
        if (s.getValid() == 0) {
            return out;
        }
        if (m.getAnalysis() != null && m.getAnalysis().isAngle()) {
            boolean any = s.getDirection() == s.getDirection();
            out.put("Mittlere Richtung", any ? m.formatWithUnit((float) s.getDirection()) + ", " + CoordinateText.direction(s.getDirection()) : "keine");
            out.put("Bündelung", HistogramView.percent(s.getFocus()));
            return out;
        }
        out.put("Kleinster Wert", m.formatWithUnit((float) s.getMin()));
        out.put("Größter Wert", m.formatWithUnit((float) s.getMax()));
        out.put("Mittelwert", rounded(m, s.getMean(), s));
        out.put("Median", rounded(m, s.percentile(50), s));
        out.put("Standardabweichung", rounded(m, s.getDeviation(), s));
        out.put("5. Perzentil", rounded(m, s.percentile(5), s));
        out.put("95. Perzentil", rounded(m, s.percentile(95), s));
        return out;
    }

    /** Auf ein Tausendstel der Spanne; mehr Stellen täuschten Genauigkeit nur vor. */
    private static String rounded(RasterMetadataDTO m, double v, Summary s) {
        double span = s.getMax() - s.getMin();
        if (!(span > 0)) {
            return m.formatWithUnit((float) v);
        }
        double unit = Math.pow(10, Math.floor(Math.log10(span)) - 3);
        double per = Math.rint(1 / unit);
        return FileReport.number(per >= 1 ? Math.rint(v * per) / per : Math.rint(v / unit) * unit) + unit(m);
    }

    /** Kennzahlen und Klassen mit Tabulatoren getrennt. */
    String table() {
        StringBuilder sb = new StringBuilder(title).append('\n');
        figures().forEach((k, v) -> sb.append(k).append('\t').append(v).append('\n'));
        sb.append("\nvon\tbis\tZellen\tAnteil in %\n");
        for (int i = 0; i < summary.getClassCount(); i++) {
            double w = summary.getClassWidth();
            sb.append(Decoration.label(summary.getLow(i), w)).append('\t').append(Decoration.label(summary.getLow(i) + w, w)).append('\t')
                    .append(summary.getCount(i)).append('\t').append(String.format(Locale.GERMANY, "%.4f", 100.0 * summary.getCount(i) / summary.getValid())).append('\n');
        }
        return sb.toString();
    }
}
