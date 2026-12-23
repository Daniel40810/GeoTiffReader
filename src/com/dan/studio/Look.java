package com.dan.studio;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.plaf.basic.BasicScrollBarUI;

import com.dan.steuerhaus.thema.Thema;

/** Farben und Schriften der eigenen Zeichnungen; alles außer Gold folgt dem Thema. */
final class Look {

    static final Color GOLD = new Color(0xDD, 0xB4, 0x5C);
    static final Color ERROR = new Color(0xE5, 0x6B, 0x62);

    private Look() { }

    static Color text() { return Thema.aktuell().text; }

    static Color quiet() { return Thema.aktuell().leise; }

    static Color primary() { return Thema.aktuell().primaer; }

    static Color surface() { return Thema.aktuell().flaeche; }

    static Color deep() { return Thema.aktuell().tief; }

    static Color line() { return Thema.aktuell().linie; }

    /** Hintergrund einer Tabellenzeile, abwechselnd. */
    static Color row(int i) {
        return Thema.mische(surface(), line(), i % 2 == 0 ? 0.14 : 0.28);
    }

    static Color selected() { return Thema.mische(surface(), primary(), 0.32); }

    static Font font(float size) { return new Font(Font.SANS_SERIF, Font.PLAIN, 12).deriveFont(size); }

    static Font bold(float size) { return new Font(Font.SANS_SERIF, Font.BOLD, 12).deriveFont(size); }

    static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    /**
     * Gibt den Bildlaufleisten darin das Aussehen des Programms statt der hellen von Swing. Nötig bei fremden Fenstern
     * wie der Befehlssuche und bei jedem einfachen {@link JScrollPane}.
     */
    static void scrollBars(Container in) {
        for (Component c : in.getComponents()) {
            if (c instanceof JScrollPane pane) {
                for (JScrollBar bar : new JScrollBar[] {pane.getVerticalScrollBar(), pane.getHorizontalScrollBar()}) {
                    bar.setUI(new ScrollBar());
                    bar.setOpaque(false);
                    if (!bar.isPreferredSizeSet()) {
                        bar.setPreferredSize(new Dimension(10, 10)); // die Länge gibt die Fläche vor
                    }
                }
                pane.setOpaque(false);
            } else if (c instanceof Container inner) {
                scrollBars(inner);
            }
        }
    }

    /** Text, der mit „…“ endet, wenn er nicht in die Breite passt. */
    static String clip(String text, java.awt.FontMetrics fm, int width) {
        if (fm.stringWidth(text) <= width) {
            return text;
        }
        int n = text.length();
        while (n > 0 && fm.stringWidth(text.substring(0, n) + "…") > width) {
            n--;
        }
        return n == 0 ? "" : text.substring(0, n).stripTrailing() + "…";
    }

    /** Bildlaufleiste in den Farben des Themas, wie in den Bereichen am Rand; sie folgt einem Themenwechsel von selbst. */
    private static final class ScrollBar extends BasicScrollBarUI {

        @Override
        protected void configureScrollBarColors() { }

        @Override
        protected JButton createDecreaseButton(int orientation) { return none(); }

        @Override
        protected JButton createIncreaseButton(int orientation) { return none(); }

        private static JButton none() {
            JButton b = new JButton();
            b.setPreferredSize(new Dimension());
            b.setMinimumSize(new Dimension());
            b.setMaximumSize(new Dimension());
            return b;
        }

        @Override
        protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
            g.setColor(surface());
            g.fillRect(r.x, r.y, r.width, r.height);
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
            if (r.isEmpty()) {
                return;
            }
            Graphics2D g2 = smooth(g);
            g2.setColor(isThumbRollover() || isDragging ? primary() : Thema.mische(line(), quiet(), 0.35));
            int d = Math.min(r.width, r.height) - 2;
            g2.fillRoundRect(r.x + 1, r.y + 1, r.width - 2, r.height - 2, d, d);
            g2.dispose();
        }
    }
}
