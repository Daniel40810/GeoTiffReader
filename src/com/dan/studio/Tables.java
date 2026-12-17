package com.dan.studio;

import java.awt.Component;
import java.awt.Dimension;

import javax.swing.BorderFactory;
import javax.swing.JTable;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableCellRenderer;

/** Tabellen in den Farben des Themas: Text links, Zahlen rechts, die erste Spalte leise. */
final class Tables {

    private Tables() { }

    /** @param left so viele Spalten enthalten Text und stehen links */
    static void style(JTable table, int left) {
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setRowHeight(27);
        table.setBackground(Look.deep());
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setPreferredSize(new Dimension(0, 28));
        table.getTableHeader().setDefaultRenderer(new Cell(true, left));
        table.setDefaultRenderer(Object.class, new Cell(false, left));
    }

    private static final class Cell extends DefaultTableCellRenderer {
        private static final long serialVersionUID = 1L;
        private final boolean header;
        private final int left;

        Cell(boolean header, int left) {
            this.header = header;
            this.left = left;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value, boolean selected, boolean focus, int row, int column) {
            super.getTableCellRendererComponent(table, value, false, false, row, column);
            setOpaque(true);
            setFont(table.getFont().deriveFont(13f));
            setForeground(header ? Look.GOLD : column == 0 ? Look.quiet() : Look.text());
            setBackground(header ? Look.deep() : selected ? Look.selected() : Look.row(row));
            setHorizontalAlignment(column < left ? SwingConstants.LEFT : SwingConstants.RIGHT);
            setBorder(BorderFactory.createEmptyBorder(0, 10, 0, 12));
            return this;
        }
    }
}
