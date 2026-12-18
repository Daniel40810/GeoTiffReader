package com.dan.studio;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.ZonedDateTime;
import java.util.Locale;

import javax.swing.JComponent;
import javax.swing.Timer;

import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.ffilechooser.FFileFilter;
import com.dan.flabel.FLabel;
import com.dan.ftextfield.FTextfield;
import com.dan.layer.Layer;
import com.dan.map.MapSheet;
import com.dan.raster.CoordinateText;

/**
 * Fenster „Kartenblatt als PDF“: links die Vorschau des Blattes, rechts Titel,
 * Papier, Ausrichtung, Maßstab und Gitter. Die Karte zeigt die Mitte des
 * sichtbaren Ausschnitts; ohne eigenen Maßstab passt der ganze Ausschnitt
 * hinein.
 */
final class SheetDialog {

    static final FFileFilter PDF = new FFileFilter("PDF-Dokument", "pdf");

    private final Studio studio;
    private final FTextfield title = new FTextfield();
    private final FComboBox paper = new FComboBox((Object[]) MapSheet.Size.values());
    private final FComboBox turn = new FComboBox(new Object[] {"Quer", "Hoch"});
    private final FTextfield scale = new FTextfield();
    private final FCheckBox grid = new FCheckBox("Gitterlinien über der Karte");
    private final FLabel info = Dialogs.label("", Look.text());
    private final FLabel geo = Dialogs.label("", Look.quiet());
    private final Preview preview = new Preview();
    private final Background<BufferedImage> work = new Background<>();
    private final Timer later = new Timer(250, e -> render());
    private final double[] view;
    private ExportForm form;
    private MapSheet sheet;

    private SheetDialog(Studio studio) {
        this.studio = studio;
        view = studio.map.getViewExtent();
        later.setRepeats(false);
    }

    static SheetDialog show(Window owner, Studio studio) {
        SheetDialog d = new SheetDialog(studio);
        d.open(owner);
        return d;
    }

    private void open(Window owner) {
        Layer active = studio.layers.getActive();
        String name = active == null ? "Karte" : active.getName();
        form = new ExportForm(owner, studio, "Kartenblatt als PDF", 1080, 600, name, PDF);
        StudioSettings s = studio.settings;
        title.setText(name);
        paper.setSelectedItem(GeoTiffDialog.choice(MapSheet.Size.class, s.getExport("blatt.papier", ""), MapSheet.Size.A4));
        turn.setSelectedIndex(s.getExport("blatt.ausrichtung", "quer").equals("hoch") ? 1 : 0);
        grid.setSelected(s.getExport("blatt.gitter", "nein").equals("ja"));
        scale.setToolTipText("Maßstabszahl, etwa 25000 für 1 : 25 000; leer: Der sichtbare Ausschnitt passt hinein");
        title.setPreferredSize(new Dimension(300, 40));
        form.row("Titel", title);
        form.row("Papier", paper);
        form.row("Ausrichtung", turn);
        form.row("Maßstab 1 :", scale);
        form.row("", grid);
        form.row("Karte", info);
        form.row("", geo);
        for (FComboBox c : new FComboBox[] {paper, turn}) {
            c.addActionListener(e -> sync());
        }
        grid.addItemListener(e -> sync()); // auch wenn das Häkchen vom Programm kommt
        title.getDocument().addDocumentListener(Dialogs.changed(this::sync));
        scale.getDocument().addDocumentListener(Dialogs.changed(this::sync));
        form.before(() -> {
            s.setExport("blatt.papier", ((MapSheet.Size) paper.getSelectedItem()).name());
            s.setExport("blatt.ausrichtung", turn.getSelectedIndex() == 1 ? "hoch" : "quer");
            s.setExport("blatt.gitter", grid.isSelected() ? "ja" : "nein");
        });
        sync();
        form.dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                later.stop();
                work.cancel();
            }
        });
        form.show(this::write, preview);
    }

    private long scale() {
        String t = scale.getText().strip().replace(".", "").replace(" ", "").replace("\u202F", "");
        if (t.isEmpty()) {
            return 0;
        }
        try {
            long v = Long.parseLong(t);
            return v >= 1 && v <= 100_000_000 ? v : -1;
        } catch (NumberFormatException ex) {
            return -1;
        }
    }

    private void sync() {
        long sc = scale();
        sheet = null;
        form.setEnabled(false);
        if (sc < 0) {
            info.setText("Der Maßstab braucht eine ganze Zahl, etwa 25000");
            return;
        }
        String t = title.getText().strip();
        sheet = MapSheet.of(studio.stage, view, new MapSheet.Options((MapSheet.Size) paper.getSelectedItem(), turn.getSelectedIndex() == 0, sc,
                t.isEmpty() ? "Karte" : t, grid.isSelected()), ZonedDateTime.now());
        if (sheet == null) {
            info.setText("Die Karte zeigt gerade nichts");
            return;
        }
        double[] box = sheet.getMapBox();
        String ground = sheet.isMetric() ? ", zeigt " + CoordinateText.size(box[2] * sheet.getScale() / 1000, box[3] * sheet.getScale() / 1000) : "";
        info.setText(String.format(Locale.GERMANY, "1 : %,d%s", sheet.getScale(), ground));
        geo.setText(sheet.isGeoreferenced() ? "Das PDF trägt die Lage der Karte (" + "EPSG:" + sheet.getCrs().getCode() + ")"
                : sheet.isMetric() ? "Ohne Lage im PDF: Das Koordinatensystem hat keine EPSG-Nummer" : "Ohne Lage: Die Karte hat keine");
        form.setEnabled(true);
        later.restart();
    }

    private void render() {
        MapSheet s = sheet;
        if (s == null) {
            return;
        }
        double perMm = Math.min((preview.getWidth() - 16) / s.getWidth(), (preview.getHeight() - 16) / s.getHeight());
        if (!(perMm > 0)) {
            later.restart();
            return;
        }
        work.run((cancelled, progress) -> s.preview(perMm, cancelled), preview::set, form::fail, n -> { });
    }

    private String write(File target, java.util.function.BooleanSupplier cancelled, java.util.function.DoubleConsumer progress) throws Exception {
        MapSheet s = sheet;
        if (!s.writePdf(target.toPath(), cancelled)) {
            return null;
        }
        return String.format(Locale.GERMANY, "Kartenblatt gespeichert: %s (%s, 1 : %,d)", target.getName(), ExportForm.size(target), s.getScale());
    }

    ExportForm getForm() { return form; }

    MapSheet getSheet() { return sheet; }

    void choose(String text, MapSheet.Size size, Boolean landscape, Long denominator, Boolean lines, File target) {
        if (text != null) {
            title.setText(text);
        }
        if (size != null) {
            paper.setSelectedItem(size);
        }
        if (landscape != null) {
            turn.setSelectedIndex(landscape ? 0 : 1);
        }
        if (denominator != null) {
            scale.setText(denominator == 0 ? "" : String.valueOf(denominator));
        }
        if (lines != null) {
            grid.setSelected(lines);
        }
        if (target != null) {
            form.setFile(target);
        }
    }

    /** Das Blatt auf grauem Grund, mit leichtem Schatten. */
    private static final class Preview extends JComponent {
        private static final long serialVersionUID = 1L;
        private transient BufferedImage image;

        Preview() {
            setPreferredSize(new Dimension(560, 440));
        }

        void set(BufferedImage i) {
            image = i;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics graphics) {
            Graphics2D g = (Graphics2D) graphics.create();
            g.setColor(Look.deep());
            g.fillRect(0, 0, getWidth(), getHeight());
            if (image != null) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                int x = (getWidth() - image.getWidth()) / 2;
                int y = (getHeight() - image.getHeight()) / 2;
                g.setColor(new Color(0, 0, 0, 90));
                g.fillRect(x + 4, y + 5, image.getWidth(), image.getHeight());
                g.drawImage(image, x, y, null);
            } else {
                g.setColor(Look.quiet());
                g.drawString("Vorschau wird gezeichnet …", 20, 30);
            }
            g.dispose();
        }
    }
}
