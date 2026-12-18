package com.dan.studio;

import java.awt.Window;
import java.io.File;
import java.util.Locale;

import com.dan.fcombobox.FComboBox;
import com.dan.ffilechooser.FFileFilter;
import com.dan.flabel.FLabel;
import com.dan.ftextfield.FTextfield;
import com.dan.layer.Layer;
import com.dan.map.MapImage;
import com.dan.raster.CoordinateText;

/**
 * Fenster „Karte als Bild mit World-Datei“: die Karte ohne Beschriftung als
 * PNG oder JPEG, daneben ihre Lage, damit ein GIS das Bild an die richtige
 * Stelle legt.
 */
final class ImageDialog {

    enum Area {
        VIEW("Sichtbarer Ausschnitt"), ALL("Alle sichtbaren Ebenen ganz");

        private final String label;

        Area(String label) { this.label = label; }

        @Override
        public String toString() { return label; }
    }

    enum Kind {
        PNG("PNG, durchsichtig, wo nichts ist", "png"), JPEG("JPEG, kleiner, auf Weiß", "jpg");

        private final String label;
        final String ending;

        Kind(String label, String ending) {
            this.label = label;
            this.ending = ending;
        }

        @Override
        public String toString() { return label; }
    }

    private final Studio studio;
    private final FComboBox area = new FComboBox((Object[]) Area.values());
    private final FComboBox kind = new FComboBox((Object[]) Kind.values());
    private final FTextfield width = new FTextfield();
    private final FLabel size = Dialogs.label("", Look.text());
    private ExportForm form;
    private MapImage image;

    private ImageDialog(Studio studio) {
        this.studio = studio;
    }

    static ImageDialog show(Window owner, Studio studio) {
        ImageDialog d = new ImageDialog(studio);
        d.open(owner);
        return d;
    }

    private void open(Window owner) {
        Layer active = studio.layers.getActive();
        String name = active == null ? "Karte" : active.getName();
        StudioSettings s = studio.settings;
        Kind k = GeoTiffDialog.choice(Kind.class, s.getExport("bild.format", ""), Kind.PNG);
        form = new ExportForm(owner, studio, "Karte als Bild mit World-Datei", 720, 380, name, filter(k));
        area.setSelectedItem(GeoTiffDialog.choice(Area.class, s.getExport("bild.bereich", ""), Area.VIEW));
        kind.setSelectedItem(k);
        width.setText(String.valueOf(suggested()));
        width.setToolTipText("Bildpunkte in der Breite; vorgeschlagen ist die Auflösung der ausgewählten Ebene");
        form.row("Bereich", area);
        form.row("Breite in Bildpunkten", width);
        form.row("Format", kind);
        form.row("Ergebnis", size);
        area.addActionListener(e -> {
            width.setText(String.valueOf(suggested()));
            sync();
        });
        kind.addActionListener(e -> {
            form.setFilter(filter((Kind) kind.getSelectedItem()));
            sync();
        });
        width.getDocument().addDocumentListener(Dialogs.changed(this::sync));
        sync();
        form.before(() -> {
            s.setExport("bild.bereich", ((Area) area.getSelectedItem()).name());
            s.setExport("bild.format", ((Kind) kind.getSelectedItem()).name());
        });
        form.show(this::write, null);
    }

    private static FFileFilter filter(Kind k) {
        return k == Kind.PNG ? new FFileFilter("PNG-Bild", "png") : new FFileFilter("JPEG-Bild", "jpg", "jpeg");
    }

    private double[] extent() {
        return area.getSelectedItem() == Area.ALL ? studio.map.getContentExtent() : studio.map.getViewExtent();
    }

    /** So breit, dass ein Bildpunkt etwa eine Zelle der ausgewählten Ebene zeigt, höchstens 8000. */
    private int suggested() {
        double[] e = extent();
        Layer l = studio.layers.getActive();
        if (e == null || l == null || l.getRaster() == null || studio.stage.getFrame() == null) {
            return 2000;
        }
        double cell = Math.min(l.getRaster().getMetadata().getLocation().getCellWidth(), l.getRaster().getMetadata().getLocation().getCellHeight());
        double metres = (e[2] - e[0]) / studio.stage.getFrame().getUnitsPerMetre();
        long w = Math.round(metres / cell);
        return (int) Math.max(200, Math.min(8000, w));
    }

    private void sync() {
        image = null;
        form.setEnabled(false);
        int w;
        try {
            w = Integer.parseInt(width.getText().strip().replace(".", ""));
        } catch (NumberFormatException ex) {
            size.setText("Die Breite braucht eine ganze Zahl");
            return;
        }
        if (w < 1 || w > 40000) {
            size.setText("Die Breite muss zwischen 1 und 40.000 liegen");
            return;
        }
        image = MapImage.of(studio.stage, extent(), w);
        if (image == null) {
            size.setText("Die Karte zeigt gerade nichts");
            return;
        }
        long pixels = (long) image.getWidth() * image.getHeight();
        String ground = studio.stage.getFrame().getReference().isMetric() ? ", ein Bildpunkt misst am Boden " + CoordinateText.size(image.getMetresPerPixel(),
                image.getMetresPerPixel()) : "";
        size.setText(String.format(Locale.GERMANY, "%,d × %,d Bildpunkte%s", image.getWidth(), image.getHeight(), ground));
        boolean ok = pixels <= MapImage.MAX_PIXELS;
        if (!ok) {
            size.setText(String.format(Locale.GERMANY, "%,d × %,d Bildpunkte sind zu viele; höchstens %,d Millionen", image.getWidth(), image.getHeight(),
                    MapImage.MAX_PIXELS / 1_000_000));
        }
        form.setEnabled(ok);
    }

    private String write(File target, java.util.function.BooleanSupplier cancelled, java.util.function.DoubleConsumer progress) throws Exception {
        boolean jpeg = kind.getSelectedItem() == Kind.JPEG;
        File f = target;
        MapImage.Result r = image.write(f.toPath(), jpeg, cancelled);
        if (r == null) {
            return null;
        }
        return "Bild gespeichert: " + f.getName() + " (" + ExportForm.size(f) + ")" + (r.located() ? " mit World-Datei " + MapImage.world(f.toPath()).getFileName()
                : ", ohne World-Datei, weil die Karte keine Lage hat");
    }

    ExportForm getForm() { return form; }

    void choose(Area a, Kind k, Integer w, File target) {
        if (a != null) {
            area.setSelectedItem(a);
        }
        if (k != null) {
            kind.setSelectedItem(k);
        }
        if (w != null) {
            width.setText(String.valueOf(w));
        }
        if (target != null) {
            form.setFile(target);
        }
    }
}
