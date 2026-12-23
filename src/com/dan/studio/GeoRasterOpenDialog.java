package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.sql.Connection;
import java.util.List;

import javax.swing.DefaultListModel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.ListSelectionModel;

import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.flabel.FLabel;
import com.dan.flistbox.FListBox;
import com.dan.georaster.GeoRasterCatalog;

/**
 * Fenster „GeoRaster laden“: alle GeoRaster, die das aktive Profil lesen darf, mit Größe, Bändern, Zelltiefe und SRID.
 * Ein Doppelklick oder „Öffnen“ legt die gewählten als Ebenen an.
 */
final class GeoRasterOpenDialog {

    /** Ein Eintrag der Liste, wie er dasteht. */
    record Item(GeoRasterCatalog.Entry entry) {
        @Override
        public String toString() {
            return entry.label() + "     " + entry.describe();
        }

        boolean usable() {
            return entry.info() != null && entry.problem().isEmpty();
        }
    }

    private final Studio studio;
    private final OracleLink link;
    final FDialog dialog;
    private final DefaultListModel<Item> items = new DefaultListModel<>();
    final FListBox<Item> list = new FListBox<>(items);
    final FLabel status = Dialogs.label(" ", Look.quiet());
    private final FLabel where = Dialogs.label(" ", Look.text());
    private final FButton open = new FButton();
    private final Background<List<GeoRasterCatalog.Entry>> work = new Background<>();

    private GeoRasterOpenDialog(Window owner, Studio studio, OracleLink link) {
        this.studio = studio;
        this.link = link;
        dialog = Dialogs.window(owner, "GeoRaster aus Oracle laden", 900, 520, false);
    }

    static GeoRasterOpenDialog show(Window owner, Studio studio, OracleLink link) {
        GeoRasterOpenDialog d = new GeoRasterOpenDialog(owner, studio, link);
        d.build(owner);
        d.refresh();
        return d;
    }

    private void build(Window owner) {
        list.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        list.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    openChosen();
                }
            }
        });
        list.addListSelectionListener(e -> open.setEnabled(list.getSelectedValuesList().stream().anyMatch(Item::usable)));
        JScrollPane scroll = new JScrollPane(list);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setBorder(null);
        scroll.setPreferredSize(new Dimension(860, 330));
        JPanel head = new JPanel(new BorderLayout(10, 0));
        head.setOpaque(false);
        head.add(where, BorderLayout.CENTER);
        head.add(Dialogs.buttons(Dialogs.button("Verbindungen …", () -> {
            ConnectionDialog c = ConnectionDialog.show(owner, studio, link);
            c.dialog.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosed(java.awt.event.WindowEvent e) {
                    refresh();
                }
            });
        }), Dialogs.button("Aktualisieren", this::refresh)), BorderLayout.EAST);
        JPanel middle = new JPanel(new BorderLayout(0, 8));
        middle.setOpaque(false);
        middle.add(head, BorderLayout.NORTH);
        middle.add(scroll, BorderLayout.CENTER);
        Look.scrollBars(middle);
        middle.add(status, BorderLayout.SOUTH);
        open.setText("Öffnen");
        open.setEnabled(false);
        open.addActionListener(e -> openChosen());
        dialog.getComponentPane().add(middle, BorderLayout.CENTER);
        dialog.getComponentPane().add(Dialogs.buttons(Dialogs.button("Schließen", dialog::dispose), open), BorderLayout.SOUTH);
        dialog.getRootPane().setDefaultButton(open);
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                work.cancel();
            }
        });
        Dialogs.show(dialog);
    }

    /** Liest die Liste neu, im Hintergrund. */
    void refresh() {
        var p = link.active();
        where.setText("Verbindung: " + p.name() + " (" + p.describe() + ")");
        status.setForeground(Look.quiet());
        status.setText("Die GeoRaster werden gesucht …");
        items.clear();
        open.setEnabled(false);
        work.run((cancelled, progress) -> {
            Connection con;
            try {
                con = link.connect(p.name());
            } catch (java.sql.SQLException ex) {
                throw new com.dan.geotiff.GeoTiffException("Keine Verbindung zu " + p.describe() + ": " + ex.getMessage().strip(), ex);
            }
            try (con) {
                return GeoRasterCatalog.list(con, p.name());
            }
        }, found -> {
            for (GeoRasterCatalog.Entry e : found) {
                items.addElement(new Item(e));
            }
            long usable = found.stream().filter(e -> e.info() != null && e.problem().isEmpty()).count();
            status.setForeground(Look.quiet());
            status.setText(found.isEmpty() ? "Dieses Profil sieht keine GeoRaster. Speichern legt die Tabelle " + com.dan.georaster.GeoRasterWriter.TABLE
                    + " an." : usable + " von " + found.size() + " GeoRastern lassen sich öffnen; mehrere wählen mit Strg oder Umschalt");
            if (!found.isEmpty()) {
                list.setSelectedIndex(0);
            }
        }, reason -> {
            status.setForeground(new java.awt.Color(0xE0, 0x6C, 0x6C));
            status.setText(reason);
        }, n -> { });
    }

    private void openChosen() {
        List<Item> chosen = list.getSelectedValuesList().stream().filter(Item::usable).toList();
        if (chosen.isEmpty()) {
            return;
        }
        for (Item i : chosen) {
            studio.openOracle(i.entry().key());
        }
        dialog.dispose();
    }

    /** Für Prüfläufe: wählt den Eintrag mit dieser Beschriftung; {@code false}, wenn es ihn nicht gibt. */
    boolean choose(String label) {
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).entry().label().equals(label)) {
                list.setSelectedIndex(i);
                return true;
            }
        }
        return false;
    }

    FButton getButton() { return open; }

    int size() { return items.size(); }
}
