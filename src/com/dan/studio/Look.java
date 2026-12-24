package com.dan.studio;

import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

import javax.swing.JScrollBar;
import javax.swing.JScrollPane;

import com.dan.fscrollpane.FScrollBarUI;
import com.dan.ftable.FTable;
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
     * Gibt allen Bildlaufflächen darin die Farben des Themas. Die von FStyle bringen Türkis fest mit und bekommen
     * Akzent und Rand; ein einfacher {@link JScrollPane}, wie ihn die Befehlssuche hat, bekommt die Leisten von FStyle
     * statt der hellen von Swing. Die Leisten der Andockbereiche folgen dem Thema von selbst und bleiben.
     */
    static void scrollPanes(Container in) {
        for (Component c : in.getComponents()) {
            if (c instanceof com.dan.fscrollpane.FScrollPane pane) {
                pane.setAccentColor(primary());
                pane.setRimColor(rim());
            } else if (c instanceof com.dan.ftable.FScrollPane pane) {
                pane.setAccentColor(primary());
                pane.setRimColor(rim());
                if (pane.getViewport().getView() instanceof FTable table) {
                    table.setAccentColor(primary()); // die Liste der Dateiauswahl
                }
            } else if (c instanceof JScrollPane pane) {
                for (JScrollBar bar : new JScrollBar[] {pane.getVerticalScrollBar(), pane.getHorizontalScrollBar()}) {
                    if (bar.getUI().getClass().getName().startsWith("com.dan.steuerhaus.")) {
                        continue;
                    }
                    bar.setUI(new FScrollBarUI(primary()));
                    bar.setOpaque(false);
                    if (!bar.isPreferredSizeSet()) {
                        bar.setPreferredSize(new Dimension(10, 10)); // die Länge gibt die Fläche vor
                    }
                }
                pane.setOpaque(false);
            } else if (c instanceof Container inner) {
                scrollPanes(inner);
            }
        }
    }

    private static Color rim() {
        return Thema.mitAlpha(Thema.aktuell().glasRand, 150); // so durchsichtig wie die Vorgabe von FStyle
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
}
