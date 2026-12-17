package com.dan.studio;

import java.awt.Cursor;
import java.awt.Graphics;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import javax.swing.JComponent;
import javax.swing.JPanel;

/** Karte und Gelände, einzeln oder nebeneinander mit verschiebbarer Trennlinie. */
final class ViewPane extends JPanel {

    private static final long serialVersionUID = 1L;
    private static final int GAP = 7;

    /** Was zu sehen ist. */
    enum Mode {
        MAP("Karte"), TERRAIN("Gelände"), BOTH("Karte und Gelände");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        boolean hasMap() { return this != TERRAIN; }

        boolean hasTerrain() { return this != MAP; }

        @Override
        public String toString() { return label; }
    }

    private final JComponent map;
    private final JComponent terrain;
    private final JComponent divider = new Divider();
    private Mode mode = Mode.BOTH;
    private double share = 0.5;

    ViewPane(JComponent map, JComponent terrain) {
        super(null);
        this.map = map;
        this.terrain = terrain;
        add(map);
        add(divider);
        add(terrain);
    }

    Mode getMode() { return mode; }

    void setMode(Mode m) {
        mode = m;
        map.setVisible(m.hasMap());
        terrain.setVisible(m.hasTerrain());
        divider.setVisible(m == Mode.BOTH);
        revalidate();
        validate();
        repaint();
    }

    /** Anteil der Karte an der Breite, 0,15 bis 0,85. */
    double getShare() { return share; }

    void setShare(double s) {
        share = s >= 0.15 && s <= 0.85 ? s : share;
        revalidate();
        repaint();
    }

    @Override
    public void doLayout() {
        Insets in = getInsets();
        int w = getWidth() - in.left - in.right;
        int h = getHeight() - in.top - in.bottom;
        if (mode == Mode.BOTH) {
            int left = (int) Math.round((w - GAP) * share);
            map.setBounds(in.left, in.top, left, h);
            divider.setBounds(in.left + left, in.top, GAP, h);
            terrain.setBounds(in.left + left + GAP, in.top, w - left - GAP, h);
        } else {
            (mode == Mode.MAP ? map : terrain).setBounds(in.left, in.top, w, h);
        }
    }

    private final class Divider extends JComponent {
        private static final long serialVersionUID = 1L;

        Divider() {
            setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
            setToolTipText("Ziehen: Breite, Doppelklick: gleich breit");
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseDragged(MouseEvent e) {
                    setShare((double) (getX() + e.getX()) / Math.max(1, ViewPane.this.getWidth()));
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2) {
                        setShare(0.5);
                    }
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(Look.deep());
            g.fillRect(0, 0, getWidth(), getHeight());
            g.setColor(Look.line());
            int y = getHeight() / 2;
            for (int i = -2; i <= 2; i++) {
                g.fillRect(2, y + 7 * i, 3, 3);
            }
        }
    }
}
