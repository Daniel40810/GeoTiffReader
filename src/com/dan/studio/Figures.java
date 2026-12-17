package com.dan.studio;

import java.awt.Dimension;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JComponent;

/** Beschriftungen mit ihren Werten, dicht untereinander, auf Wunsch in mehreren Spalten. */
final class Figures extends JComponent {

    private static final long serialVersionUID = 1L;
    private static final int ROW = 22;
    private static final int GAP = 14;

    private final int columns;
    private transient Map<String, String> data = Map.of();

    Figures(int columns) {
        this.columns = columns;
    }

    void set(Map<String, String> all) {
        data = new LinkedHashMap<>(all);
        revalidate();
        repaint();
    }

    private int rows() {
        return (data.size() + columns - 1) / columns;
    }

    @Override
    public Dimension getPreferredSize() {
        return new Dimension(180, rows() * ROW + (data.isEmpty() ? 0 : 6));
    }

    @Override
    public Dimension getMaximumSize() {
        return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        if (data.isEmpty()) {
            return;
        }
        Graphics2D g = Look.smooth(g0);
        List<Map.Entry<String, String>> all = new ArrayList<>(data.entrySet());
        int rows = rows();
        int width = getWidth() / columns;
        g.setFont(Look.font(13f));
        FontMetrics plain = g.getFontMetrics();
        g.setFont(Look.bold(13f));
        FontMetrics bold = g.getFontMetrics();
        for (int c = 0; c * rows < all.size(); c++) {
            int names = 0;
            int values = 0;
            for (int i = c * rows; i < Math.min(all.size(), (c + 1) * rows); i++) {
                names = Math.max(names, plain.stringWidth(all.get(i).getKey()));
                values = Math.max(values, bold.stringWidth(all.get(i).getValue()));
            }
            int space = width - GAP;
            // Reicht der Platz nicht, wird die Beschriftung gekürzt, nie der Wert
            names = Math.max(0, Math.min(names, space - GAP - values));
            for (int i = c * rows; i < Math.min(all.size(), (c + 1) * rows); i++) {
                int y = (i - c * rows) * ROW + 17;
                g.setFont(Look.font(13f));
                g.setColor(Look.quiet());
                g.drawString(Look.clip(all.get(i).getKey(), plain, names), c * width + 2, y);
                g.setFont(Look.bold(13f));
                g.setColor(Look.text());
                g.drawString(all.get(i).getValue(), c * width + 2 + names + GAP, y);
            }
        }
        g.dispose();
    }
}
