package com.dan.studio;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.crs.CrsTransform;
import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fcombobox.FComboBox;
import com.dan.ficons.FIconType;
import com.dan.flabel.FLabel;
import com.dan.ftable.FScrollPane;
import com.dan.ftextfield.FTextfield;
import com.dan.raster.CoordinateText;
import com.dan.raster.FileReport;
import com.dan.raster.Raster;
import com.dan.raster.RasterLocation;

import javax.swing.BorderFactory;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Fenster „Koordinaten“: Ecken und Mitte des Rasters im System der Datei und
 * in einem frei wählbaren, dazu ein eigener Punkt mit Zelle und Wert, der sich im
 * Gelände zeigen lässt.
 */
final class CoordinateDialog {

    private static final int HITS = 60;

    private static final String[] NAMES = {"Links oben", "Rechts oben", "Rechts unten", "Links unten", "Mitte"};

    private final Raster raster;
    private final RasterLocation place;
    private final Crs source;
    private final double[] centre;

    private final FComboBox targets = new FComboBox();
    private final FTextfield search = new FTextfield();
    private final FComboBox inputSystem = new FComboBox();
    private final FTextfield first = new FTextfield();
    private final FTextfield second = new FTextfield();
    private final FLabel firstLabel = label("", Look.quiet());
    private final FLabel secondLabel = label("", Look.quiet());
    private final FLabel accuracy = label("", Look.quiet());
    private final FLabel[] result = {label("", Look.text()), label("", Look.text()), label("", Look.text())};
    private final DefaultTableModel rows = new DefaultTableModel(0, 5) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final JTable table = new JTable(rows);
    private List<Crs> offered = List.of();
    private Crs target;
    private CrsTransform forth;
    private CrsTransform back;
    private boolean filling;
    private final Predicate<double[]> finder;
    private final FButton shown = new FButton();
    /** Der eigene Punkt im System der Datei, wenn er im Raster liegt. */
    private double[] found;

    private CoordinateDialog(Raster raster, Predicate<double[]> finder) {
        this.raster = raster;
        this.finder = finder;
        this.place = raster.getMetadata().getLocation();
        this.source = place.getCrs();
        this.centre = place.getCentreWgs84();
    }

    /**
     * @param raster ein Raster, dessen Lage sich umrechnen lässt ({@link RasterLocation#isConvertible})
     * @param finder zeigt eine Koordinate aus dem System der Datei im Gelände
     */
    static FDialog show(Window owner, Raster raster, String name, Predicate<double[]> finder) {
        return new CoordinateDialog(raster, finder).open(owner, name);
    }

    private FDialog open(Window owner, String fileName) {
        FDialog dialog = Dialogs.window(owner, "Koordinaten - " + fileName, 900, 760, false);

        JPanel top = new JPanel(new GridBagLayout());
        top.setOpaque(false);
        String assumed = place.getBasis() == RasterLocation.Basis.ASSUMED ? " (angenommen, die Datei nennt keines)" : "";
        row(top, 0, label("System der Datei", Look.quiet()), label(source + assumed, Look.text()));
        row(top, 1, label("Umrechnen in", Look.quiet()), targets);
        row(top, 2, label("Anderes suchen", Look.quiet()), search);
        row(top, 3, label("Genauigkeit", Look.quiet()), accuracy);
        search.setToolTipText("EPSG-Nummer oder Teile des Namens, etwa 25832 oder „Gauss zone 3“");

        style(table);
        FScrollPane scroll = new FScrollPane(table);
        scroll.setPreferredSize(new Dimension(820, 190));
        for (JComponent c : new JComponent[] {search, first, second}) {
            c.setPreferredSize(new Dimension(120, 40));
        }

        JPanel point = new JPanel(new GridBagLayout());
        point.setOpaque(false);
        row(point, 0, label("Eigener Punkt in", Look.GOLD), inputSystem);
        JPanel fields = new JPanel(new GridBagLayout());
        fields.setOpaque(false);
        cell(fields, 0, 0, firstLabel, 0);
        cell(fields, 1, 0, first, 1);
        cell(fields, 2, 0, secondLabel, 0);
        cell(fields, 3, 0, second, 1);
        row(point, 1, label("Koordinate", Look.quiet()), fields);
        row(point, 2, label("System der Datei", Look.quiet()), result[0]);
        row(point, 3, label("Umgerechnet", Look.quiet()), result[1]);
        row(point, 4, label("Zelle und Wert", Look.quiet()), result[2]);

        FButton copy = Dialogs.button("Tabelle kopieren", () -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(tableText()), null));
        shown.addActionListener(e -> {
            if (!finder.test(found)) {
                result[2].setText("Die Ebene ist gerade nicht im Bild");
            }
        });
        shown.setText("Im Gelände zeigen");
        shown.setEnabled(false);
        JPanel buttons = Dialogs.buttons(shown, copy, Dialogs.button("Schließen", dialog::dispose));
        JPanel south = new JPanel(new BorderLayout(0, 10));
        south.setOpaque(false);
        south.add(point, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.SOUTH);

        JPanel pane = dialog.getComponentPane();
        pane.add(top, BorderLayout.NORTH);
        pane.add(scroll, BorderLayout.CENTER);
        pane.add(south, BorderLayout.SOUTH);

        offer("");
        wire();
        choose(offered.isEmpty() ? CrsRegistry.wgs84() : offered.get(0));
        Dialogs.show(dialog);
        return dialog;
    }

    private void wire() {
        targets.addActionListener(e -> {
            int i = targets.getSelectedIndex();
            if (!filling && i >= 0 && i < offered.size()) {
                choose(offered.get(i));
            }
        });
        inputSystem.addActionListener(e -> {
            if (!filling) {
                labels();
                locate();
            }
        });
        search.getDocument().addDocumentListener(new Changed(() -> {
            offer(search.getText());
            if (offered.isEmpty()) {
                offer("");
                accuracy.setText("Kein System gefunden für „" + search.getText().trim() + "“");
            } else {
                choose(offered.get(0));
            }
        }));
        first.getDocument().addDocumentListener(new Changed(this::locate));
        second.getDocument().addDocumentListener(new Changed(this::locate));
    }

    /** Ohne Suchtext die gebräuchlichen Systeme der Gegend, sonst die Treffer, solche für die Gegend zuerst. */
    private void offer(String text) {
        List<Crs> list = new ArrayList<>();
        if (text.isBlank()) {
            list.addAll(centre == null ? List.of(CrsRegistry.wgs84()) : CrsRegistry.suitable(centre[0], centre[1]));
            list.removeIf(c -> c.getCode() == source.getCode());
        } else {
            if (centre != null) {
                list.addAll(CrsRegistry.search(text, centre[0], centre[1], HITS));
            }
            for (Crs c : CrsRegistry.search(text, Double.NaN, Double.NaN, HITS)) {
                if (list.size() < HITS && !list.contains(c)) {
                    list.add(c);
                }
            }
        }
        offered = list;
        filling = true;
        targets.setModel(new DefaultComboBoxModel<Object>(list.toArray()));
        filling = false;
    }

    private void choose(Crs crs) {
        target = crs;
        forth = place.to(crs);
        double[] c = place.toMap(place.getWidth() / 2.0, place.getHeight() / 2.0);
        double[] there = forth.apply(c[0], c[1]);
        back = Double.isFinite(there[0]) ? CrsTransform.between(crs, source, there[0], there[1]) : null;
        accuracy.setText(FileReport.accuracy(forth) + (centre == null || crs.covers(centre[0], centre[1]) ? ""
                : "; das Raster liegt außerhalb des Gebiets dieses Systems"));
        filling = true;
        int kept = Math.max(0, inputSystem.getSelectedIndex());
        inputSystem.setModel(new DefaultComboBoxModel<Object>(new Object[] {target, source}));
        inputSystem.setSelectedIndex(kept);
        filling = false;
        fill();
        labels();
        locate();
    }

    private void fill() {
        rows.setColumnIdentifiers(new Object[] {"Punkt", axis(source, 0), axis(source, 1), axis(target, 0), axis(target, 1)});
        rows.setRowCount(0);
        int w = place.getWidth();
        int h = place.getHeight();
        double[][] at = {{0, 0}, {w, 0}, {w, h}, {0, h}, {w / 2.0, h / 2.0}};
        for (int i = 0; i < NAMES.length; i++) {
            double[] p = place.toMap(at[i][0], at[i][1]);
            double[] q = forth.apply(p[0], p[1]);
            rows.addRow(new Object[] {NAMES[i], CoordinateText.format(p[0], source), CoordinateText.format(p[1], source),
                CoordinateText.format(q[0], target), CoordinateText.format(q[1], target)});
        }
        table.getColumnModel().getColumn(0).setPreferredWidth(90);
    }

    private static String axis(Crs c, int i) {
        return c.isGeographic() ? (i == 0 ? "Länge " : "Breite ") + c.getUnitName() : (i == 0 ? "Ost " : "Nord ") + c.getUnitName();
    }

    private Crs input() {
        return inputSystem.getSelectedIndex() == 1 ? source : target;
    }

    /** Bei Länge und Breite steht die Breite vorn, wie Kartendienste sie ausgeben. */
    private void labels() {
        boolean geographic = input().isGeographic();
        firstLabel.setText(geographic ? "Breite" : "Ost");
        secondLabel.setText(geographic ? "Länge" : "Nord");
        String tip = geographic ? "Grad mit Komma oder Punkt, auch 54°19'24\"N; Süd und West mit Minus oder Buchstabe" : "Mit Komma oder Punkt";
        first.setToolTipText(tip);
        second.setToolTipText(tip);
    }

    private void locate() {
        for (FLabel l : result) {
            l.setText("");
        }
        shown.setEnabled(false);
        if (first.getText().isBlank() && second.getText().isBlank()) {
            return;
        }
        Crs in = input();
        double a = CoordinateText.parse(first.getText());
        double b = CoordinateText.parse(second.getText());
        if (Double.isNaN(a) || Double.isNaN(b)) {
            result[0].setText("Bitte beide Werte angeben");
            return;
        }
        double[] p = in.isGeographic() ? new double[] {b, a} : new double[] {a, b};
        double[] inFile = in == source ? p : back == null ? new double[] {Double.NaN, Double.NaN} : back.apply(p[0], p[1]);
        double[] inTarget = in == source ? forth.apply(p[0], p[1]) : p;
        result[0].setText(CoordinateText.pair(inFile, source));
        result[1].setText(CoordinateText.pair(inTarget, target));
        result[2].setText(cellText(inFile));
        double[] c = place.toCell(inFile[0], inFile[1]);
        found = inFile;
        shown.setEnabled(c[0] >= 0 && c[1] >= 0 && c[0] < place.getWidth() && c[1] < place.getHeight());
    }

    private String cellText(double[] p) {
        if (!Double.isFinite(p[0]) || !Double.isFinite(p[1])) {
            return "";
        }
        double[] c = place.toCell(p[0], p[1]);
        int col = (int) Math.floor(c[0]);
        int row = (int) Math.floor(c[1]);
        if (col < 0 || row < 0 || col >= place.getWidth() || row >= place.getHeight()) {
            return "außerhalb des Rasters";
        }
        if (raster.isClosed() && !raster.isComplete()) {
            return "Spalte " + (col + 1) + ", Zeile " + (row + 1) + ": Die Datei ist nicht mehr geöffnet";
        }
        float v = raster.getElevation(col, row);
        String unit = raster.getMetadata().getUnit();
        return "Spalte " + (col + 1) + ", Zeile " + (row + 1) + ": "
                + (Float.isNaN(v) ? "keine Daten" : FileReport.number(v) + (unit.isEmpty() ? "" : " " + unit));
    }

    private String tableText() {
        StringBuilder sb = new StringBuilder("System der Datei\t" + source + "\nUmgerechnet in\t" + target + "\n");
        for (int c = 0; c < rows.getColumnCount(); c++) {
            sb.append(c > 0 ? "\t" : "").append(rows.getColumnName(c));
        }
        for (int r = 0; r < rows.getRowCount(); r++) {
            for (int c = 0; c < rows.getColumnCount(); c++) {
                sb.append(c > 0 ? "\t" : "\n").append(rows.getValueAt(r, c));
            }
        }
        return sb.append('\n').toString();
    }

    // ------------------------------------------------------------------ Aussehen

    private static FLabel label(String text, Color colour) {
        return Dialogs.label(text, colour);
    }

    private static void row(JPanel panel, int y, JComponent left, JComponent right) {
        cell(panel, 0, y, left, 0);
        cell(panel, 1, y, right, 1);
        left.setPreferredSize(new Dimension(130, left.getPreferredSize().height));
        left.setMinimumSize(left.getPreferredSize());
    }

    private static void cell(JPanel panel, int x, int y, JComponent c, double weight) {
        Dialogs.cell(panel, x, y, c, weight);
    }

    private static void style(JTable table) {
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setRowHeight(27);
        table.setBackground(Look.deep());
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setPreferredSize(new Dimension(0, 28));
        table.getTableHeader().setDefaultRenderer(new Cell(true));
        table.setDefaultRenderer(Object.class, new Cell(false));
    }

    private static final class Cell extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;
        private final boolean header;

        Cell(boolean header) {
            this.header = header;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            super.getTableCellRendererComponent(table, value, false, false, row, column);
            setOpaque(true);
            setFont(table.getFont().deriveFont(13f));
            setForeground(header ? Look.GOLD : column == 0 ? Look.quiet() : Look.text());
            setBackground(header ? Look.deep() : selected ? Look.selected() : Look.row(row));
            setHorizontalAlignment(column == 0 ? SwingConstants.LEFT : SwingConstants.RIGHT);
            setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 12));
            return this;
        }
    }

    private record Changed(Runnable action) implements DocumentListener {
        @Override
        public void insertUpdate(DocumentEvent e) {
            action.run();
        }

        @Override
        public void removeUpdate(DocumentEvent e) {
            action.run();
        }

        @Override
        public void changedUpdate(DocumentEvent e) {
            // nur Schrift und Farbe
        }
    }
}
