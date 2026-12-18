package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.KeyAdapter;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.HyperlinkEvent;
import javax.swing.text.BadLocationException;
import javax.swing.text.DefaultHighlighter;
import javax.swing.text.Document;

import com.dan.fDialog.FDialog;
import com.dan.flabel.FLabel;
import com.dan.flistbox.FListBox;
import com.dan.ftable.FScrollPane;
import com.dan.ftextfield.FTextfield;
import com.dan.steuerhaus.Befehle;

/**
 * Fenster „Hilfe“: links die Kapitel, rechts das gewählte, darüber die Suche. Gesucht wird in Titeln, Stichwörtern und
 * Text; die Liste zeigt nur Kapitel mit allen Wörtern, im Text sind die Fundstellen markiert, {@code Eingabe} springt zur
 * nächsten. Verweise im Text öffnen das genannte Kapitel. Es gibt das Fenster nur einmal; ein weiterer Aufruf holt es nach
 * vorn.
 */
final class HelpWindow {

    private static HelpWindow open;

    private final HelpBook book = HelpBook.load();
    private final Befehle commands;
    final FDialog dialog;
    final FTextfield search = new FTextfield();
    private final DefaultListModel<HelpBook.Chapter> shown = new DefaultListModel<>();
    final FListBox<HelpBook.Chapter> list = new FListBox<>(shown);
    final JEditorPane page = new JEditorPane();
    final FLabel found = Dialogs.label(" ", Look.quiet());
    private final List<int[]> hits = new ArrayList<>();
    private int hit = -1;
    private String current;
    private boolean filling;

    private HelpWindow(Window owner, Befehle commands) {
        this.commands = commands;
        dialog = Dialogs.window(owner, "Hilfe · " + AppInfo.name(), 1040, 760, false);
        build();
    }

    /** Öffnet die Hilfe beim Kapitel {@code id} oder holt das offene Fenster dorthin. */
    static HelpWindow show(Window owner, Befehle commands, String id) {
        if (open == null || !open.dialog.isDisplayable()) {
            open = new HelpWindow(owner, commands);
            open.chapter(id);
            Dialogs.show(open.dialog);
        } else {
            open.search.setText("");
            open.chapter(id);
            open.dialog.toFront();
        }
        SwingUtilities.invokeLater(open.search::requestFocusInWindow);
        return open;
    }

    /** Das offene Fenster, oder {@code null}. */
    static HelpWindow current() {
        return open != null && open.dialog.isDisplayable() ? open : null;
    }

    HelpBook book() { return book; }

    private void build() {
        search.setLabelText("Suchen, etwa „Höhenlinien“ oder „Strg+T“");
        search.setPreferredSize(new Dimension(420, 44));
        search.getDocument().addDocumentListener(Dialogs.changed(this::filter));
        search.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                switch (e.getKeyCode()) {
                    case KeyEvent.VK_DOWN -> move(1);
                    case KeyEvent.VK_UP -> move(-1);
                    case KeyEvent.VK_ENTER -> next(e.isShiftDown() ? -1 : 1);
                    default -> { }
                }
            }
        });
        JPanel head = new JPanel(new BorderLayout(12, 0));
        head.setOpaque(false);
        head.add(search, BorderLayout.CENTER);
        head.add(found, BorderLayout.EAST);

        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !filling && list.getSelectedValue() != null) {
                display(list.getSelectedValue());
            }
        });
        FScrollPane left = new FScrollPane(list);
        left.setPreferredSize(new Dimension(290, 400));

        page.setEditable(false);
        page.setContentType("text/html");
        page.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.FALSE);
        page.setBorder(BorderFactory.createEmptyBorder());
        page.addHyperlinkListener(e -> {
            if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getDescription() != null && e.getDescription().startsWith("kapitel:")) {
                search.setText("");
                chapter(e.getDescription().substring("kapitel:".length()));
            }
        });
        FScrollPane right = new FScrollPane(page);

        JPanel middle = new JPanel(new BorderLayout(12, 0));
        middle.setOpaque(false);
        middle.add(left, BorderLayout.WEST);
        middle.add(right, BorderLayout.CENTER);

        JPanel pane = dialog.getComponentPane();
        pane.add(head, BorderLayout.NORTH);
        pane.add(middle, BorderLayout.CENTER);
        pane.add(Dialogs.buttons(Dialogs.button("Schließen", dialog::dispose)), BorderLayout.SOUTH);
        fill(book.chapters());
    }

    /** Zeigt ein Kapitel; ein unbekanntes ist das erste. */
    void chapter(String id) {
        HelpBook.Chapter c = book.find(id);
        if (c == null) {
            c = book.chapters().get(0);
        }
        if (shown.indexOf(c) < 0) {
            fill(book.chapters());
        }
        list.setSelectedValue(c, true);
        display(c);
    }

    /** Die Kennung des gezeigten Kapitels. */
    String currentId() { return current; }

    /** Wie viele Fundstellen das gezeigte Kapitel hat. */
    int hitCount() { return hits.size(); }

    /** Die Titel der Kapitel, die die Liste gerade zeigt. */
    List<String> listed() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < shown.size(); i++) {
            out.add(shown.get(i).title());
        }
        return out;
    }

    private void fill(List<HelpBook.Chapter> chapters) {
        filling = true;
        shown.clear();
        chapters.forEach(shown::addElement);
        filling = false;
    }

    private void filter() {
        List<HelpBook.Chapter> result = book.search(search.getText(), commands);
        HelpBook.Chapter before = book.find(current);
        fill(result);
        boolean any = !search.getText().isBlank();
        found.setText(!any ? " " : result.isEmpty() ? "nichts gefunden" : result.size() == 1 ? "1 Kapitel" : result.size() + " Kapitel");
        found.setForeground(any && result.isEmpty() ? Look.ERROR : Look.quiet());
        if (result.isEmpty()) {
            highlight();
            return;
        }
        HelpBook.Chapter target = result.contains(before) && !any ? before : result.get(0);
        filling = true;
        list.setSelectedValue(target, true);
        filling = false;
        display(target);
    }

    private void move(int step) {
        if (shown.isEmpty()) {
            return;
        }
        int i = Math.max(0, Math.min(shown.size() - 1, list.getSelectedIndex() + step));
        list.setSelectedIndex(i);
        list.ensureIndexIsVisible(i);
    }

    private void display(HelpBook.Chapter c) {
        if (!c.id().equals(current) || page.getDocument().getLength() == 0) {
            current = c.id();
            page.setBackground(Look.deep());
            page.setText(book.html(c, commands));
        }
        highlight();
        if (hits.isEmpty()) {
            page.setCaretPosition(0);
        }
    }

    /** Markiert jedes Wort der Suche im gezeigten Kapitel und springt zur ersten Stelle. */
    private void highlight() {
        page.getHighlighter().removeAllHighlights();
        hits.clear();
        hit = -1;
        List<String> words = HelpBook.words(search.getText());
        if (words.isEmpty()) {
            return;
        }
        Document doc = page.getDocument();
        String text;
        try {
            text = HelpBook.fold(doc.getText(0, doc.getLength()));
        } catch (BadLocationException ex) {
            return;
        }
        if (text.length() != doc.getLength()) {
            return; // Falten hat die Länge geändert; ohne Markierung ist es besser als falsch markiert
        }
        DefaultHighlighter.DefaultHighlightPainter paint = new DefaultHighlighter.DefaultHighlightPainter(new Color(0xDD, 0xB4, 0x5C, 110));
        for (String w : words) {
            for (int at = text.indexOf(w); at >= 0; at = text.indexOf(w, at + w.length())) {
                try {
                    page.getHighlighter().addHighlight(at, at + w.length(), paint);
                    hits.add(new int[] {at, at + w.length()});
                } catch (BadLocationException ex) {
                    break;
                }
            }
        }
        hits.sort((a, b) -> Integer.compare(a[0], b[0]));
        next(1);
    }

    /** Springt zur nächsten (oder vorigen) Fundstelle. */
    private void next(int step) {
        if (hits.isEmpty()) {
            return;
        }
        hit = Math.floorMod(hit + step, hits.size());
        int[] h = hits.get(hit);
        try {
            Rectangle r = page.modelToView2D(h[0]).getBounds();
            r.grow(0, 60);
            page.scrollRectToVisible(r);
        } catch (BadLocationException ex) {
            // bleibt, wo es ist
        }
    }
}
