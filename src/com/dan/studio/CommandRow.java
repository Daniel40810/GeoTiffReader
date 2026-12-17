package com.dan.studio;

import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;

import javax.swing.JComponent;
import javax.swing.JList;
import javax.swing.ListCellRenderer;

import com.dan.steuerhaus.Befehl;
import com.dan.steuerhaus.thema.Thema;

/**
 * Eine Zeile der Befehlssuche. Sie sieht aus wie die des Steuerhauses, nennt
 * die Tasten aber so, wie sie im Menü und in der Tastenliste heißen.
 */
final class CommandRow extends JComponent implements ListCellRenderer<Befehl> {

    private static final long serialVersionUID = 1L;

    private static final Font NAME = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
    private static final Font SMALL = new Font(Font.SANS_SERIF, Font.PLAIN, 11);

    private transient Befehl command;
    private boolean selected;

    /** Gibt der Liste in diesem Fenster die eigenen Zeilen; ohne Liste bleibt alles, wie es ist. */
    static boolean install(Container window) {
        for (Component c : window.getComponents()) {
            if (c instanceof JList<?> list) {
                @SuppressWarnings("unchecked")
                JList<Befehl> commands = (JList<Befehl>) list;
                commands.setCellRenderer(new CommandRow());
                return true;
            }
            if (c instanceof Container inner && install(inner)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Component getListCellRendererComponent(JList<? extends Befehl> list, Befehl value, int index, boolean isSelected, boolean hasFocus) {
        command = value;
        selected = isSelected;
        return this;
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        Graphics2D g = (Graphics2D) graphics.create();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        Thema t = Thema.aktuell();
        int w = getWidth();
        int h = getHeight();
        g.setColor(selected ? Thema.mische(t.flaeche, t.primaer, 0.3) : t.flaeche);
        g.fillRect(0, 0, w, h);
        if (selected) {
            g.setColor(t.primaer);
            g.fillRect(0, 0, 3, h);
        }
        int x = 12;
        if (command.istSchalter()) {
            g.setColor(command.an() ? t.primaer : t.leise);
            if (command.an()) {
                g.fillOval(x, h / 2 - 4, 8, 8);
            } else {
                g.drawOval(x, h / 2 - 4, 8, 8);
            }
            x += 16;
        }
        g.setColor(command.geht() ? t.text : t.leise);
        x = write(g, NAME, command.name, x, h) + 10;

        String key = command.taste == null ? "" : Shortcuts.label(command.taste);
        String group = command.gruppe.replace("/", " › ");
        FontMetrics fm = g.getFontMetrics(SMALL);
        int right = w - 12 - fm.stringWidth(key);
        if (x + fm.stringWidth(group) < right - 10) {
            g.setColor(t.leise);
            write(g, SMALL, group, x, h);
        }
        g.setColor(t.marke);
        write(g, SMALL, key, right, h);
        g.dispose();
    }

    private static int write(Graphics2D g, Font font, String text, int x, int h) {
        g.setFont(font);
        FontMetrics fm = g.getFontMetrics();
        g.drawString(text, x, (h + fm.getAscent()) / 2 - 2);
        return x + fm.stringWidth(text);
    }
}
