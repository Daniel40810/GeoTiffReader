package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Window;

import javax.swing.BorderFactory;
import javax.swing.JTable;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;

import com.dan.fDialog.FDialog;
import com.dan.ftable.FScrollPane;
import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.Befehle;

/** Übersicht „Tasten und Maus“: alle Befehle mit Menü und Taste, darüber die Maus. */
final class KeysDialog {

    private static final String[][] MOUSE = {
        {"Ziehen", "drehen und neigen; auch mit den Pfeiltasten"},
        {"Ziehen mit der rechten Taste oder mit Umschalt", "verschieben; auch Umschalt und Pfeiltasten"},
        {"Mausrad", "auf die Stelle unter dem Mauszeiger zoomen"},
        {"Plus, Minus", "auf die Bildmitte zoomen"},
        {"Doppelklick ins Gelände", "alles zeigen"},
        {"Doppelklick auf eine Ebene", "auf diese Ebene zoomen"},
        {"Beim Messen: Klick", "Punkt setzen; Doppelklick oder rechte Taste schließt ab"},
        {"Beim Messen: ziehen", "Rechteck aufziehen, sonst die Ansicht bewegen"},
        {"Ecke einer Messung ziehen", "verschieben, auch nachträglich"},
        {"Ebene in der Liste ziehen", "Reihenfolge ändern"},
        {"Klick auf die Koordinate unten", "ihre Schreibweise wechseln"},
        {"Dateien auf das Fenster ziehen", "öffnen"},
    };

    private KeysDialog() { }

    static void show(Window owner, Befehle commands) {
        FDialog d = Dialogs.window(owner, "Tasten und Maus", 760, 680, false);
        DefaultTableModel rows = new DefaultTableModel(0, 2) {
            private static final long serialVersionUID = 1L;

            @Override
            public boolean isCellEditable(int r, int c) {
                return false;
            }
        };
        rows.addRow(new Object[] {"Maus und Gelände", null});
        for (String[] m : MOUSE) {
            rows.addRow(m);
        }
        for (String group : commands.gruppen()) {
            String heading = group;
            for (Befehl b : commands.inGruppe(group)) {
                if (b.taste != null && b.imMenue()) {
                    if (heading != null) {
                        rows.addRow(new Object[] {"Menü " + heading.replace("/", " › "), null});
                        heading = null;
                    }
                    rows.addRow(new Object[] {Shortcuts.label(b.taste), b.name});
                }
            }
        }
        JTable table = new JTable(rows);
        table.setTableHeader(null);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setRowHeight(25);
        table.setBackground(Look.deep());
        table.setFillsViewportHeight(true);
        table.setDefaultRenderer(Object.class, new Cell());
        int left = 0;
        for (int r = 0; r < rows.getRowCount(); r++) {
            left = Math.max(left, table.getFontMetrics(Look.bold(13f)).stringWidth((String) rows.getValueAt(r, 0)));
        }
        table.getColumnModel().getColumn(0).setMinWidth(left + 28);
        table.getColumnModel().getColumn(0).setMaxWidth(left + 28);
        d.getComponentPane().add(new FScrollPane(table), BorderLayout.CENTER);
        d.getComponentPane().add(Dialogs.buttons(Dialogs.button("Schließen", d::dispose)), BorderLayout.SOUTH);
        Dialogs.show(d);
    }

    private static final class Cell extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            super.getTableCellRendererComponent(table, value, false, false, row, column);
            boolean heading = table.getValueAt(row, 1) == null;
            setOpaque(true);
            setFont(heading ? Look.bold(13f) : Look.font(13f));
            setForeground(heading ? Look.GOLD : column == 0 ? Look.text() : Look.quiet());
            setBackground(heading ? Look.deep() : Look.row(row));
            setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 10));
            return this;
        }
    }
}
