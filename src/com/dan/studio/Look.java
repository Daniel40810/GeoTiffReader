package com.dan.studio;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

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

    static Graphics2D smooth(java.awt.Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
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
