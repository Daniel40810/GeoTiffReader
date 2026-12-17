package com.dan.map;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

/** Zeichen, die in Karte und 3D-Bild gleich aussehen. */
public final class Marks {

    private static final Color SHADOW = new Color(0x12, 0x15, 0x19, 200);
    private static final Color GOLD = new Color(0xF1, 0xD5, 0x8A);

    private Marks() { }

    /** Eine gesuchte Stelle: Kreis mit Fadenkreuz. */
    public static void marker(Graphics2D g, int x, int y) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (int pass = 0; pass < 2; pass++) {
            g.setColor(pass == 0 ? SHADOW : GOLD);
            g.setStroke(new BasicStroke(pass == 0 ? 5f : 2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawOval(x - 9, y - 9, 18, 18);
            g.drawLine(x - 16, y, x - 9, y);
            g.drawLine(x + 9, y, x + 16, y);
            g.drawLine(x, y - 16, x, y - 9);
            g.drawLine(x, y + 9, x, y + 16);
        }
    }

    /** Wohin der Mauszeiger in der anderen Ansicht weist. */
    public static void twin(Graphics2D g, int x, int y) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (int pass = 0; pass < 2; pass++) {
            g.setColor(pass == 0 ? SHADOW : Color.WHITE);
            g.setStroke(new BasicStroke(pass == 0 ? 4f : 1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawLine(x - 9, y, x - 3, y);
            g.drawLine(x + 3, y, x + 9, y);
            g.drawLine(x, y - 9, x, y - 3);
            g.drawLine(x, y + 3, x, y + 9);
        }
    }

    /** Text in der Mitte einer leeren Ansicht, Zeilen mit {@code \n} getrennt, die erste größer. */
    public static void empty(Graphics2D g, String text, Font font, int width, int height) {
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        String[] lines = text.split("\n");
        int y = height / 2 - 20 * lines.length / 2;
        for (int i = 0; i < lines.length; i++) {
            g.setFont(font.deriveFont(i == 0 ? Font.BOLD : Font.PLAIN, i == 0 ? 20f : 14f));
            g.setColor(new Color(255, 255, 255, i == 0 ? 200 : 130));
            FontMetrics fm = g.getFontMetrics();
            g.drawString(lines[i], (width - fm.stringWidth(lines[i])) / 2, y);
            y += i == 0 ? 30 : 22;
        }
    }
}
