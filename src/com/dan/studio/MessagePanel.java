package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.ListCellRenderer;

import com.dan.ftable.FScrollPane;

/** Alle Meldungen seit dem Start, die jüngste zuletzt. */
final class MessagePanel extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final int KEPT = 500;

    private record Line(String time, String text, Studio.Tone tone) { }

    private final DefaultListModel<Line> model = new DefaultListModel<>();
    private final JList<Line> list = new JList<>(model) {
        private static final long serialVersionUID = 1L;

        @Override
        protected void paintComponent(Graphics g) {
            setBackground(Look.surface());
            super.paintComponent(g);
            if (model.isEmpty()) {
                Graphics2D g2 = Look.smooth(g);
                g2.setFont(Look.font(12f));
                g2.setColor(Look.quiet());
                g2.drawString("Noch keine Meldungen", 10, 15);
                g2.dispose();
            }
        }
    };

    MessagePanel() {
        super(new BorderLayout());
        setOpaque(false);
        list.setFixedCellHeight(22);
        list.setCellRenderer(new Row());
        list.setFocusable(false);
        add(new FScrollPane(list), BorderLayout.CENTER);
    }

    void add(String text, Studio.Tone tone) {
        if (model.size() >= KEPT) {
            model.remove(0);
        }
        model.addElement(new Line(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")), text, tone));
        list.ensureIndexIsVisible(model.size() - 1);
    }

    private static final class Row extends JComponent implements ListCellRenderer<Line> {
        private static final long serialVersionUID = 1L;
        private transient Line line;

        @Override
        public Component getListCellRendererComponent(JList<? extends Line> l, Line value, int i, boolean sel, boolean focus) {
            line = value;
            setToolTipText(value.text);
            return this;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = Look.smooth(g0);
            g.setFont(Look.font(12f));
            g.setColor(Look.quiet());
            g.drawString(line.time, 10, 15);
            g.setColor(line.tone == Studio.Tone.ERROR ? Look.ERROR : line.tone == Studio.Tone.SUCCESS ? Look.primary() : Look.text());
            g.drawString(Look.clip(line.text, g.getFontMetrics(), getWidth() - 84), 74, 15);
            g.dispose();
        }
    }
}
