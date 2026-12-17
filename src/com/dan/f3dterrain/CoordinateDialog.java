package com.dan.f3dterrain;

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

/**
 * Fenster „Koordinaten“: Ecken und Mitte des Rasters im System der Datei und
 * in einem frei wählbaren, dazu ein eigener Punkt mit Zelle und Wert.
 */
final class CoordinateDialog {

    private static final Color BODY = new Color(0x0C, 0x10, 0x15);
    private static final Color ROW_A = new Color(0x12, 0x18, 0x20);
    private static final Color ROW_B = new Color(0x16, 0x1D, 0x27);
    private static final Color TEXT = new Color(0xE8, 0xEE, 0xF4);
    private static final Color LABEL = new Color(0x9F, 0xB3, 0xC8);
    private static final Color GOLD = new Color(0xDD, 0xB4, 0x5C);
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
    private final FLabel firstLabel = label("", LABEL);
    private final FLabel secondLabel = label("", LABEL);
    private final FLabel accuracy = label("", LABEL);
    private final FLabel[] result = {label("", TEXT), label("", TEXT), label("", TEXT)};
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

    private CoordinateDialog(Raster raster) {
        this.raster = raster;
        this.place = raster.getMetadata().getLocation();
        this.source = place.getCrs();
        this.centre = place.getCentreWgs84();
    }

    /** @param raster ein Raster, dessen Lage sich umrechnen lässt ({@link RasterLocation#isConvertible}) */
    static FDialog show(Window owner, Raster raster, String fileName) {
        return new CoordinateDialog(raster).open(owner, fileName);
    }

    private FDialog open(Window owner, String fileName) {
        FDialog dialog = new FDialog(owner, "Koordinaten - " + fileName, false);
        dialog.setLogoType(FIconType.GEO);
        dialog.setPreferredDialogSize(new Dimension(900, 760));
        dialog.setResizable(true);

        JPanel top = new JPanel(new GridBagLayout());
        top.setOpaque(false);
        String assumed = place.getBasis() == RasterLocation.Basis.ASSUMED ? " (angenommen, die Datei nennt keines)" : "";
        row(top, 0, label("System der Datei", LABEL), label(source + assumed, TEXT));
        row(top, 1, label("Umrechnen in", LABEL), targets);
        row(top, 2, label("Anderes suchen", LABEL), search);
        row(top, 3, label("Genauigkeit", LABEL), accuracy);
        search.setToolTipText("EPSG-Nummer oder Teile des Namens, etwa 25832 oder „Gauss zone 3“");

        style(table);
        FScrollPane scroll = new FScrollPane(table);
        scroll.setPreferredSize(new Dimension(820, 190));
        for (JComponent c : new JComponent[] {search, first, second}) {
            c.setPreferredSize(new Dimension(120, 40));
        }

        JPanel point = new JPanel(new GridBagLayout());
        point.setOpaque(false);
        row(point, 0, label("Eigener Punkt in", GOLD), inputSystem);
        JPanel fields = new JPanel(new GridBagLayout());
        fields.setOpaque(false);
        cell(fields, 0, 0, firstLabel, 0);
        cell(fields, 1, 0, first, 1);
        cell(fields, 2, 0, secondLabel, 0);
        cell(fields, 3, 0, second, 1);
        row(point, 1, label("Koordinate", LABEL), fields);
        row(point, 2, label("System der Datei", LABEL), result[0]);
        row(point, 3, label("Umgerechnet", LABEL), result[1]);
        row(point, 4, label("Zelle und Wert", LABEL), result[2]);

        FButton copy = new FButton();
        copy.setText("Tabelle kopieren");
        copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(tableText()), null));
        FButton close = new FButton();
        close.setText("Schließen");
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(copy);
        buttons.add(close);
        JPanel south = new JPanel(new BorderLayout(0, 10));
        south.setOpaque(false);
        south.add(point, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.SOUTH);

        JPanel pane = dialog.getComponentPane();
        pane.setLayout(new BorderLayout(0, 10));
        pane.setBorder(BorderFactory.createEmptyBorder(10, 14, 12, 14));
        pane.add(top, BorderLayout.NORTH);
        pane.add(scroll, BorderLayout.CENTER);
        pane.add(south, BorderLayout.SOUTH);

        offer("");
        wire();
        choose(offered.isEmpty() ? CrsRegistry.wgs84() : offered.get(0));
        dialog.setDefaultCloseOperation(FDialog.DISPOSE_ON_CLOSE);
        dialog.setVisible(true);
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
        FLabel l = new FLabel();
        l.setText(text);
        l.setForeground(colour);
        l.setHorizontalAlignment(SwingConstants.LEFT);
        return l;
    }

    private static void row(JPanel panel, int y, JComponent left, JComponent right) {
        cell(panel, 0, y, left, 0);
        cell(panel, 1, y, right, 1);
        left.setPreferredSize(new Dimension(130, left.getPreferredSize().height));
        left.setMinimumSize(left.getPreferredSize());
    }

    private static void cell(JPanel panel, int x, int y, JComponent c, double weight) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = x;
        g.gridy = y;
        g.weightx = weight;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(3, x == 0 ? 0 : 8, 3, 0);
        panel.add(c, g);
    }

    private static void style(JTable table) {
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setRowHeight(27);
        table.setBackground(BODY);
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
            setForeground(header ? GOLD : column == 0 ? LABEL : TEXT);
            setBackground(header ? BODY : selected ? new Color(0x1F, 0x4E, 0x58) : row % 2 == 0 ? ROW_A : ROW_B);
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
