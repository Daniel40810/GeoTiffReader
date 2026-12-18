package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.io.File;
import java.util.Locale;

import javax.swing.JComponent;
import javax.swing.JPanel;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.ffilechooser.FFileFilter;
import com.dan.flabel.FLabel;
import com.dan.ftextfield.FTextfield;

/**
 * Der gemeinsame Rahmen der Exportfenster: Einstellungen, Zieldatei mit
 * Auswahl, eine Zeile für Hinweise und Fortschritt, „Exportieren“. Geschrieben
 * wird im Hintergrund; „Abbrechen“ hält es an, und dann bleibt keine halbe
 * Datei zurück. Ohne Dateiart geht es nicht in eine Datei, sondern etwa nach
 * Oracle; dann fehlt die Zeile für die Datei.
 */
final class ExportForm {

    /** Die eigentliche Arbeit; gibt die Meldung für den Benutzer zurück oder {@code null}, wenn abgebrochen. */
    interface Job {
        String run(File target, java.util.function.BooleanSupplier cancelled, java.util.function.DoubleConsumer progress) throws Exception;
    }

    final FDialog dialog;
    final JPanel grid = Dialogs.grid();
    final FLabel status = Dialogs.label("", Look.quiet());
    private final FTextfield file = new FTextfield();
    private final FButton go = new FButton();
    private final FButton close;
    private final Studio studio;
    private FFileFilter filter;
    private final Background<String> work = new Background<>();
    private int rows;
    private Job job;
    private Runnable before = () -> { };

    /**
     * @param name   Vorschlag für den Dateinamen ohne Endung
     * @param filter Art der Datei; {@code null}: Es wird keine Datei geschrieben
     */
    ExportForm(Window owner, Studio studio, String title, int width, int height, String name, FFileFilter filter) {
        this.studio = studio;
        this.filter = filter;
        dialog = Dialogs.window(owner, title, width, height, false);
        File folder = studio.settings.getLastFolder();
        if (filter != null) {
            file.setText(new File(folder, Dialogs.fileName(name) + "." + ending()).getPath());
        }
        file.setPreferredSize(new Dimension(320, 40));
        close = Dialogs.button("Abbrechen", this::cancel);
        go.setText("Exportieren");
        go.addActionListener(e -> start());
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                work.cancel();
            }
        });
    }

    private String ending() {
        return filter.getExtensions().get(0);
    }

    /** Eine Zeile mit Beschriftung. */
    void row(String label, JComponent c) {
        Dialogs.row(grid, rows++, Dialogs.label(label, Look.quiet()), c);
    }

    /** Legt die Arbeit fest und zeigt das Fenster; {@code extra} kommt neben die Einstellungen, etwa eine Vorschau. */
    void show(Job j, JComponent extra) {
        job = j;
        if (filter != null) {
            FButton choose = Dialogs.button("…", this::choose);
            JPanel where = new JPanel(new BorderLayout(6, 0));
            where.setOpaque(false);
            where.add(file, BorderLayout.CENTER);
            where.add(choose, BorderLayout.EAST);
            row("Datei", where);
        }
        row("", status);
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(grid, BorderLayout.NORTH);
        JPanel pane = dialog.getComponentPane();
        if (extra != null) {
            JPanel both = new JPanel(new BorderLayout(14, 0));
            both.setOpaque(false);
            both.add(extra, BorderLayout.CENTER);
            both.add(top, BorderLayout.EAST);
            pane.add(both, BorderLayout.CENTER);
        } else {
            pane.add(top, BorderLayout.CENTER);
        }
        pane.add(Dialogs.buttons(close, go), BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(go);
        Dialogs.show(dialog);
    }

    /** Wechselt die Art der Datei; die Endung im Feld wechselt mit. */
    void setFilter(FFileFilter f) {
        String text = file.getText().strip();
        filter = f;
        if (!text.isEmpty()) {
            file.setText(text.replaceFirst("\\.[^.\\\\/]*$", "") + "." + ending());
        }
    }

    /** Wird vor dem Start gerufen, etwa um Einstellungen zu merken. */
    void before(Runnable r) {
        before = r;
    }

    void setEnabled(boolean on) {
        go.setEnabled(on);
    }

    FButton getButton() { return go; }

    /** Beschriftet den Knopf, der die Arbeit startet, etwa „Speichern“. */
    void setAction(String text) {
        go.setText(text);
    }

    /** Setzt die Zieldatei, als hätte der Benutzer sie eingetippt. */
    void setFile(File f) {
        file.setText(f.getPath());
    }

    private void choose() {
        File current = new File(file.getText().strip());
        File f = Dialogs.save(dialog, "Exportieren nach", current.getParentFile(), current.getName().replaceFirst("\\.[^.]*$", ""), filter);
        if (f != null) {
            file.setText(f.getPath());
        }
    }

    /** Die Zieldatei mit Endung oder {@code null}, wenn es sie so nicht geben kann; der Grund steht dann im Fenster. */
    File target() {
        String text = file.getText().strip();
        if (text.isEmpty()) {
            fail("Bitte eine Datei angeben");
            return null;
        }
        File f = new File(text).getAbsoluteFile();
        String lower = f.getName().toLowerCase(Locale.ROOT);
        if (filter.getExtensions().stream().noneMatch(e -> lower.endsWith("." + e))) {
            f = new File(f.getParentFile(), f.getName() + "." + ending());
        }
        if (!Dialogs.isValid(f)) {
            fail("„" + f.getName() + "“ geht als Dateiname nicht. Nicht erlaubt sind: \\ / : * ? \" < > |");
            return null;
        }
        if (f.getParentFile() == null || !f.getParentFile().isDirectory()) {
            fail("Den Ordner gibt es nicht: " + f.getParent());
            return null;
        }
        for (com.dan.layer.Layer l : studio.layers.getLayers()) {
            if (same(l.getFile(), f)) {
                fail("„" + f.getName() + "“ ist als Ebene geöffnet und bleibt, wie sie ist; bitte einen anderen Namen wählen");
                return null;
            }
        }
        return f;
    }

    private void start() {
        if (work.isBusy()) {
            return;
        }
        File f = null;
        if (filter != null) {
            f = target();
            if (f == null) {
                return;
            }
            if (f.exists() && !Dialogs.confirm(dialog, "„" + f.getName() + "“ gibt es schon.\nÜberschreiben?", "Überschreiben")) {
                return;
            }
        }
        before.run();
        if (f != null) {
            studio.settings.setLastFolder(f.getParentFile());
        }
        File target = f;
        go.setEnabled(false);
        status.setForeground(Look.quiet());
        status.setText("Wird geschrieben …");
        work.run((cancelled, progress) -> job.run(target, cancelled, progress), done -> {
            studio.tell(done, Studio.Tone.SUCCESS);
            dialog.dispose();
        }, reason -> {
            go.setEnabled(true);
            fail(reason);
        }, n -> status.setText("Wird geschrieben … " + n + " %"));
    }

    private void cancel() {
        if (work.isBusy()) {
            work.cancel();
            go.setEnabled(true);
            status.setForeground(Look.quiet());
            status.setText("Abgebrochen; es wurde nichts geschrieben");
        } else {
            dialog.dispose();
        }
    }

    private static boolean same(File a, File b) {
        if (a == null) {
            return false;
        }
        try {
            return a.getCanonicalFile().equals(b.getCanonicalFile());
        } catch (java.io.IOException ex) {
            return a.getAbsoluteFile().equals(b.getAbsoluteFile());
        }
    }

    void fail(String reason) {
        status.setForeground(new java.awt.Color(0xE0, 0x6C, 0x6C));
        status.setText(reason);
    }

    /** Größe einer fertigen Datei für Menschen, etwa „12,4 MB“. */
    static String size(File f) {
        long b = f.length();
        return b >= 1 << 20 ? String.format(Locale.GERMANY, "%,.1f MB", b / 1048576.0) : String.format(Locale.GERMANY, "%,d KB", Math.max(1, (b + 1023) / 1024));
    }
}
