package com.dan.f3dterrain;

import com.dan.fbutton.FButton;
import com.dan.fDialog.FDialog;
import com.dan.ficons.FIconType;
import com.dan.flabel.FLabel;
import com.dan.ftable.FScrollPane;
import com.dan.geotiff.GeoTiffFile;
import com.dan.raster.BandStatistics;
import com.dan.raster.FileReport;

import javax.swing.BorderFactory;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.ListSelectionModel;
import javax.swing.SwingWorker;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.List;

/**
 * Fenster „Dateiauskunft“: Aufbau, Speicherung, Lage und Zusatzangaben einer
 * Datei sofort, die Kennzahlen der Bänder nach und nach, sobald sie gerechnet
 * sind. Das Hauptfenster bleibt dabei bedienbar.
 */
final class FileInfoDialog {

    private static final Color BODY = new Color(0x0C, 0x10, 0x15);
    private static final Color ROW_A = new Color(0x12, 0x18, 0x20);
    private static final Color ROW_B = new Color(0x16, 0x1D, 0x27);
    private static final Color TEXT = new Color(0xE8, 0xEE, 0xF4);
    private static final Color LABEL = new Color(0x9F, 0xB3, 0xC8);
    private static final Color GOLD = new Color(0xDD, 0xB4, 0x5C);

    private final DefaultTableModel rows = new DefaultTableModel(0, 2) {
        private static final long serialVersionUID = 1L;

        @Override
        public boolean isCellEditable(int row, int column) {
            return false;
        }
    };
    private final StringBuilder text = new StringBuilder();
    private final FLabel status = new FLabel();

    private FileInfoDialog() { }

    static void show(Window owner, File file) {
        new FileInfoDialog().open(owner, file);
    }

    private void open(Window owner, File file) {
        FDialog dialog = new FDialog(owner, "Dateiauskunft - " + file.getName(), false);
        dialog.setLogoType(FIconType.GEO);
        dialog.setPreferredDialogSize(new Dimension(720, 640));
        dialog.setResizable(true);

        JTable table = new JTable(rows);
        table.setTableHeader(null);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setRowHeight(25);
        table.setBackground(BODY);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.setDefaultRenderer(Object.class, new LineRenderer());
        table.getColumnModel().getColumn(0).setPreferredWidth(190);
        table.getColumnModel().getColumn(0).setMaxWidth(230);

        FButton copy = new FButton();
        copy.setText("Kopieren");
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text.toString()), null);
            status.setText("In die Zwischenablage kopiert");
        });
        FButton close = new FButton();
        close.setText("Schließen");
        close.addActionListener(e -> dialog.dispose());
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(copy);
        buttons.add(close);
        JPanel south = new JPanel(new BorderLayout());
        south.setOpaque(false);
        south.setBorder(BorderFactory.createEmptyBorder(8, 0, 0, 0));
        south.add(status, BorderLayout.CENTER);
        south.add(buttons, BorderLayout.EAST);

        JPanel pane = dialog.getComponentPane();
        pane.setLayout(new BorderLayout());
        pane.setBorder(BorderFactory.createEmptyBorder(10, 12, 12, 12));
        pane.add(new FScrollPane(table), BorderLayout.CENTER);
        pane.add(south, BorderLayout.SOUTH);

        SwingWorker<Void, FileReport> worker = worker(file);
        dialog.setDefaultCloseOperation(FDialog.DISPOSE_ON_CLOSE);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                worker.cancel(false);
            }
        });
        status.setText("Kennzahlen werden gerechnet …");
        worker.addPropertyChangeListener(e -> {
            if ("progress".equals(e.getPropertyName()) && !worker.isDone()) {
                status.setText("Kennzahlen werden gerechnet … " + e.getNewValue() + " %");
            }
        });
        worker.execute();
        dialog.setVisible(true);
    }

    private SwingWorker<Void, FileReport> worker(File file) {
        return new SwingWorker<>() {
            @Override
            protected Void doInBackground() throws Exception {
                try (GeoTiffFile f = GeoTiffFile.open(file.toPath())) {
                    publish(FileReport.structure(f));
                    int bands = f.getBandCount();
                    for (int b = 0; b < bands; b++) {
                        int band = b;
                        BandStatistics s = BandStatistics.compute(f, b, this::isCancelled,
                                p -> setProgress((int) (100 * (band + p) / bands)));
                        if (s == null) {
                            return null;
                        }
                        publish(FileReport.statistics(f, b, s));
                    }
                }
                return null;
            }

            @Override
            protected void process(List<FileReport> parts) {
                for (FileReport part : parts) {
                    append(part);
                }
            }

            @Override
            protected void done() {
                if (isCancelled()) {
                    return;
                }
                try {
                    get();
                    status.setText("");
                } catch (Exception ex) {
                    status.setText(ex.getCause() == null ? ex.getMessage() : ex.getCause().getMessage());
                }
            }
        };
    }

    private void append(FileReport part) {
        for (FileReport.Line line : part.getLines()) {
            rows.addRow(new Object[] {line, line});
        }
        text.append(text.length() == 0 ? "" : "\n").append(part.toText());
    }

    /** Überschriften in Gold, darunter Angabe und Wert. */
    private static final class LineRenderer extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row,
                                                       int column) {
            FileReport.Line line = (FileReport.Line) value;
            boolean heading = line.isHeading();
            String shown = column == 0 ? line.label() : heading ? "" : line.value();
            super.getTableCellRendererComponent(table, shown, false, false, row, column);
            setFont(table.getFont().deriveFont(heading ? Font.BOLD : Font.PLAIN, heading ? 14f : 13f));
            setForeground(heading ? GOLD : column == 0 ? LABEL : TEXT);
            setBackground(selected && !heading ? new Color(0x1F, 0x4E, 0x58) : heading ? BODY : row % 2 == 0 ? ROW_A : ROW_B);
            setBorder(BorderFactory.createEmptyBorder(heading ? 4 : 0, heading ? 4 : 12, 0, 8));
            setToolTipText(column == 1 && !heading && shown.length() > 60 ? shown : null);
            return this;
        }
    }
}
