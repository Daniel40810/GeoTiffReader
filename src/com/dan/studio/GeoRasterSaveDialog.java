package com.dan.studio;

import java.awt.Dimension;
import java.awt.Window;
import java.io.IOException;
import java.sql.Connection;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.DoubleConsumer;

import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.flabel.FLabel;
import com.dan.ftextfield.FTextfield;
import com.dan.georaster.GeoRasterKey;
import com.dan.georaster.GeoRasterWriter;
import com.dan.georaster.Profile;
import com.dan.layer.Layer;
import com.dan.raster.RasterExport;

/**
 * Fenster „Ebene als GeoRaster speichern“: Was in die Datenbank kommt, ist dasselbe wie beim GeoTIFF-Export. Ziel ist die
 * Tabelle des Programms ({@link GeoRasterWriter#TABLE}), die beim ersten Mal angelegt wird. Geschrieben wird im
 * Hintergrund; abgebrochen bleibt nichts zurück.
 */
final class GeoRasterSaveDialog {

    /** Die Kantenlänge der Blöcke. */
    enum Blocks {
        B256("256 × 256", 256), B512("512 × 512", 512);

        private final String label;
        final int size;

        Blocks(String label, int size) {
            this.label = label;
            this.size = size;
        }

        @Override
        public String toString() { return label; }
    }

    /** Die Zieltabelle; nur Prüfläufe nehmen eine andere. */
    static String table = GeoRasterWriter.TABLE;

    private final Studio studio;
    private final OracleLink link;
    private final Layer layer;
    private ExportForm form;
    private final FTextfield name = new FTextfield();
    private final FComboBox compression = new FComboBox(GeoRasterWriter.Compression.values());
    private final FComboBox blocks = new FComboBox(Blocks.values());
    private final FCheckBox pyramid = new FCheckBox("Pyramide für schnelles Zeichnen (rechnet Oracle)");
    private final FLabel content = Dialogs.label(" ", Look.text());
    private final FLabel target = Dialogs.label(" ", Look.text());

    private GeoRasterSaveDialog(Studio studio, OracleLink link, Layer layer) {
        this.studio = studio;
        this.link = link;
        this.layer = layer;
    }

    static GeoRasterSaveDialog show(Window owner, Studio studio, OracleLink link, Layer layer) {
        GeoRasterSaveDialog d = new GeoRasterSaveDialog(studio, link, layer);
        d.open(owner);
        return d;
    }

    private void open(Window owner) {
        StudioSettings s = studio.settings;
        form = new ExportForm(owner, studio, "Ebene als GeoRaster speichern - " + layer.getName(), 720, 420, layer.getName(), null);
        form.setAction("Speichern");
        name.setText(layer.getName());
        name.setPreferredSize(new Dimension(320, 40));
        compression.setSelectedItem(GeoTiffDialog.choice(GeoRasterWriter.Compression.class, s.getExport("georaster.kompression", ""),
                GeoRasterWriter.Compression.NONE));
        blocks.setSelectedItem(GeoTiffDialog.choice(Blocks.class, s.getExport("georaster.bloecke", ""), Blocks.B512));
        pyramid.setSelected(!s.getExport("georaster.pyramide", "ja").equals("nein"));
        Profile p = link.active();
        target.setText("Tabelle " + table + " · " + p.describe());
        content.setText(GeoTiffDialog.explain(layer) + " …");
        form.row("Inhalt", content);
        form.row("Ziel", target);
        form.row("Name", name);
        form.row("Kompression", compression);
        form.row("Blöcke", blocks);
        form.row("", pyramid);
        form.before(() -> {
            s.setExport("georaster.kompression", ((GeoRasterWriter.Compression) compression.getSelectedItem()).name());
            s.setExport("georaster.bloecke", ((Blocks) blocks.getSelectedItem()).name());
            s.setExport("georaster.pyramide", pyramid.isSelected() ? "ja" : "nein");
        });
        new Background<String>().run((cancelled, progress) -> {
            try (RasterExport e = GeoTiffDialog.content(studio, layer)) {
                return GeoTiffDialog.explain(layer) + ": " + e.getSummary();
            }
        }, text -> content.setText(text), reason -> content.setText(GeoTiffDialog.explain(layer)), n -> { });
        form.show(this::write, null);
    }

    private String write(java.io.File none, BooleanSupplier cancelled, DoubleConsumer progress) throws Exception {
        Profile p = link.active();
        String n = name.getText().strip().isEmpty() ? layer.getName() : name.getText().strip();
        String origin = layer.getSource().title() + (layer.getSteps().isEmpty() ? "" : " · " + GeoTiffDialog.explain(layer));
        GeoRasterWriter.Settings settings = new GeoRasterWriter.Settings(table, n, origin, (GeoRasterWriter.Compression) compression.getSelectedItem(),
                ((Blocks) blocks.getSelectedItem()).size, pyramid.isSelected());
        try (RasterExport e = GeoTiffDialog.content(studio, layer); Connection con = link.connect(p.name())) {
            GeoRasterWriter w = new GeoRasterWriter(e.writer());
            GeoRasterKey key = w.write(con, p.name(), settings, cancelled, progress);
            if (key == null) {
                return null;
            }
            List<String> notes = w.getWarnings();
            return String.format(Locale.GERMANY, "GeoRaster gespeichert: „%s“ in %s (Raster-ID %d)%s", n, table, key.rasterId(),
                    notes.isEmpty() ? "" : ". " + String.join(". ", notes));
        } catch (java.sql.SQLException ex) {
            throw new IOException("Keine Verbindung zu Oracle: " + ex.getMessage().strip(), ex);
        }
    }

    ExportForm getForm() { return form; }

    /** Für Prüfläufe: setzt die Einstellungen, als hätte der Benutzer sie gewählt; {@code null} lässt sie, wie sie sind. */
    void choose(String n, GeoRasterWriter.Compression c, Blocks b, Boolean withPyramid) {
        if (n != null) {
            name.setText(n);
        }
        if (c != null) {
            compression.setSelectedItem(c);
        }
        if (b != null) {
            blocks.setSelectedItem(b);
        }
        if (withPyramid != null) {
            pyramid.setSelected(withPyramid);
        }
    }
}
