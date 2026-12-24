package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.InvalidPathException;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileChooserMemory;
import com.dan.ffilechooser.FFileChooserMode;
import com.dan.ffilechooser.FFileChooserStyler;
import com.dan.ffilechooser.FFileFilter;
import com.dan.ficons.FIconType;
import com.dan.flabel.FLabel;
import com.dan.foptionpane.FOptionPane;
import com.dan.geotiff.GeoTiffFile;
import com.dan.steuerhaus.thema.Faerber;

/** Bausteine für Fenster und Auswahl von Dateien. */
final class Dialogs {

    static final FFileFilter RASTERS = new FFileFilter("GeoTIFF", GeoTiffFile.EXTENSIONS.toArray(String[]::new));
    static final FFileFilter PROJECTS = new FFileFilter("GeoTIFF-Studio-Projekt", Project.EXTENSION);

    private Dialogs() { }

    /** Eine Beschriftung. Sie leuchtet nicht auf, wenn die Maus darüberfährt: Zu klicken gibt es dort nichts. */
    static FLabel label(String text, Color colour) {
        FLabel l = new FLabel();
        l.setHoverEnabled(false);
        l.setText(text);
        l.setForeground(colour);
        l.setHorizontalAlignment(SwingConstants.LEFT);
        if (colour.equals(Look.text()) || colour.equals(Look.quiet())) {
            Faerber.rolle(l, colour.equals(Look.text()) ? "text" : "leise"); // folgt einem Wechsel des Themas
        }
        return l;
    }

    static FButton button(String text, Runnable action) {
        FButton b = new FButton();
        b.setText(text);
        b.addActionListener(e -> action.run());
        return b;
    }

    /** Ein Fenster in den Farben des Themas, das Esc schließt. */
    static FDialog window(Window owner, String title, int width, int height, boolean modal) {
        FDialog d = new FDialog(owner, title, modal);
        d.setLogoType(FIconType.GEO);
        d.setPreferredDialogSize(new Dimension(width, height));
        d.setResizable(true);
        d.setDefaultCloseOperation(FDialog.DISPOSE_ON_CLOSE);
        JPanel pane = d.getComponentPane();
        pane.setLayout(new BorderLayout(0, 10));
        pane.setBorder(BorderFactory.createEmptyBorder(10, 14, 12, 14));
        d.getRootPane().getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "zu");
        d.getRootPane().getActionMap().put("zu", new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(ActionEvent e) {
                d.dispose();
            }
        });
        return d;
    }

    static void show(FDialog d) {
        Faerber.faerbe(d.getComponentPane());
        Look.scrollPanes(d.getComponentPane());
        d.setVisible(true);
    }

    static JPanel buttons(Component... parts) {
        JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        p.setOpaque(false);
        for (Component c : parts) {
            p.add(c);
        }
        return p;
    }

    /** Beschriftung links, Bedienelement rechts. */
    static void row(JPanel grid, int y, JComponent left, JComponent right) {
        left.setPreferredSize(new Dimension(150, left.getPreferredSize().height));
        left.setMinimumSize(left.getPreferredSize());
        cell(grid, 0, y, left, 0);
        cell(grid, 1, y, right, 1);
    }

    static void cell(JPanel grid, int x, int y, JComponent c, double weight) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridx = x;
        g.gridy = y;
        g.weightx = weight;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.anchor = GridBagConstraints.WEST;
        g.insets = new Insets(3, x == 0 ? 0 : 8, 3, 0);
        grid.add(c, g);
    }

    static JPanel grid() {
        JPanel p = new JPanel(new GridBagLayout());
        p.setOpaque(false);
        return p;
    }

    /** Ruft {@code action} nach jeder Änderung eines Textes. */
    static DocumentListener changed(Runnable action) {
        return new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                action.run();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                action.run();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                // nur Schrift und Farbe
            }
        };
    }

    // ------------------------------------------------------------------ Dateien

    /**
     * Gibt der Dateiauswahl aus FStyle das Aussehen des Programms und einen Speicher in den Einstellungen: Größe,
     * Sortierung, die Schalter für Vorschau und Verstecktes und die zuletzt benutzten Ordner gelten beim nächsten Start
     * wieder. Der Ordner zum Beginnen steht wie bisher in {@link StudioSettings#getLastFolder()}.
     */
    static void useSettings(StudioSettings settings) {
        FFileChooser.setMemory(new FFileChooserMemory() {
            @Override
            public String get(String key) { return settings.raw().text(key, null); }

            @Override
            public void put(String key, String value) { settings.raw().setze(key, value); }
        });
        FFileChooser.setDefaultStyler(new FFileChooserStyler() {
            @Override
            public void apply(FFileChooser c) {
                paneColor = Look.deep();
                super.apply(c);
                Faerber.faerbe(c.getRootPane());
                Look.scrollPanes(c.getRootPane());
            }
        });
    }

    /** Der fertige, noch nicht gezeigte Dialog; der erste Filter ist gewählt, „Alle Dateien“ kommt von selbst dazu. */
    static FFileChooser chooser(Window owner, FFileChooserMode mode, String title, File folder, FFileFilter... filters) {
        FFileChooser c = new FFileChooser(owner);
        c.setMode(mode); // setzt auch den Titel, deshalb zuerst
        c.setTitle(title);
        for (FFileFilter f : filters) {
            c.addFilter(f);
        }
        if (filters.length > 0) {
            c.setFilter(filters[0]);
        }
        if (folder != null) {
            c.setCurrentDirectory(folder);
        }
        return c;
    }

    /** @return die gewählte Datei oder {@code null} */
    static File open(Window owner, String title, File folder, FFileFilter... filters) {
        return chooser(owner, FFileChooserMode.OPEN_FILE, title, folder, filters).showDialog();
    }

    /** @return der gewählte Ordner oder {@code null} */
    static File directory(Window owner, String title, File folder) {
        return chooser(owner, FFileChooserMode.SELECT_DIRECTORY, title, folder).showDialog();
    }

    /** Wählt einen Ort zum Speichern und ergänzt die Endung. */
    static File save(Window owner, String title, File folder, String name, FFileFilter filter) {
        FFileChooser c = chooser(owner, FFileChooserMode.SAVE_FILE, title, folder, filter);
        c.setFileName(fileName(name));
        File f = c.showDialog();
        if (f == null) {
            return null;
        }
        if (!isValid(f)) {
            error(owner, "„" + f.getName() + "“ geht als Dateiname nicht. Nicht erlaubt sind: \\ / : * ? \" < > |");
            return null;
        }
        String ending = "." + filter.getExtensions().get(0);
        if (f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(ending)) {
            return f; // nach dem Überschreiben hat schon die Auswahl gefragt
        }
        File g = new File(f.getParentFile(), f.getName() + ending);
        return !g.exists() || confirm(owner, "„" + g.getName() + "“ gibt es schon.\nÜberschreiben?", "Überschreiben") ? g : null;
    }

    /** Ein Vorschlag, den jedes System annimmt: aus „Höhen 10:30“ wird „Höhen 10_30“. */
    static String fileName(String wanted) {
        String n = wanted.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_").strip();
        return n.isEmpty() ? "Unbenannt" : n;
    }

    /** {@code false}: Windows würde den Namen ablehnen oder, bei einem Doppelpunkt, unter einem anderen speichern. */
    static boolean isValid(File f) {
        try {
            f.toPath();
            return !f.getName().contains(":");
        } catch (InvalidPathException ex) {
            return false;
        }
    }

    static boolean confirm(Component owner, String question, String title) {
        return FOptionPane.showConfirmDialog(owner, question, title, FOptionPane.YES_NO_OPTION) == FOptionPane.YES_OPTION;
    }

    /** Fehlermeldung; lange Texte werden umbrochen. */
    static void error(Component owner, String message) {
        StringBuilder sb = new StringBuilder();
        int line = 0;
        for (String word : message.split(" ")) {
            if (line > 0 && line + word.length() > 72) {
                sb.append('\n');
                line = 0;
            } else if (line > 0) {
                sb.append(' ');
            }
            sb.append(word);
            line += word.length() + 1;
        }
        FOptionPane.showMessageDialog(owner, sb.toString(), "Fehler", FOptionPane.ERROR_MESSAGE);
    }
}
