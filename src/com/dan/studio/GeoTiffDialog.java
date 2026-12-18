package com.dan.studio;

import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;

import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.ffilechooser.FFileFilter;
import com.dan.flabel.FLabel;
import com.dan.geotiff.GeoTiffWriter;
import com.dan.geotiff.RasterSource;
import com.dan.geotiff.GeoTiffWriter.Compression;
import com.dan.layer.Layer;
import com.dan.raster.Analysis;
import com.dan.raster.RasterExport;
import com.dan.raster.Step;

/**
 * Fenster „Ebene als GeoTIFF“: die Ebene so, wie sie ist, als gewöhnliches
 * GeoTIFF oder als Cloud Optimized GeoTIFF. Eine Datei bleibt dabei Bit für
 * Bit, was sie war; ein Zuschnitt holt seine Werte aus der Datei; was
 * gerechnet ist, wird als 32-Bit-Kommazahlen geschrieben.
 */
final class GeoTiffDialog {

    /** Aufbau der Datei. */
    enum Format {
        GEOTIFF("GeoTIFF"), COG("Cloud Optimized GeoTIFF (COG)");

        private final String label;

        Format(String label) { this.label = label; }

        @Override
        public String toString() { return label; }
    }

    /** Wie die Zellen in der Datei liegen. */
    enum Blocks {
        TILES_256("Kacheln zu 256", 256), TILES_512("Kacheln zu 512", 512), STRIPS("Streifen", 0);

        private final String label;
        final int size;

        Blocks(String label, int size) {
            this.label = label;
            this.size = size;
        }

        @Override
        public String toString() { return label; }
    }

    static final FFileFilter TIFF = new FFileFilter("GeoTIFF", "tif");

    private final Studio studio;
    private final Layer layer;
    private final FComboBox format = new FComboBox((Object[]) Format.values());
    private final FComboBox compression = new FComboBox((Object[]) Compression.values());
    private final FComboBox blocks = new FComboBox((Object[]) Blocks.values());
    private final FCheckBox overviews = new FCheckBox("Verkleinerte Fassungen für schnelles Zeichnen");
    private final FLabel content = Dialogs.label("", Look.text());
    private ExportForm form;

    private GeoTiffDialog(Studio studio, Layer layer) {
        this.studio = studio;
        this.layer = layer;
    }

    static GeoTiffDialog show(Window owner, Studio studio, Layer layer) {
        GeoTiffDialog d = new GeoTiffDialog(studio, layer);
        d.open(owner);
        return d;
    }

    /**
     * Was hineinkommt, in eine Datei oder nach Oracle: die Quelle selbst (Datei oder GeoRaster), ihre Bänder nach dem
     * Rechenweg oder das gezeigte Raster.
     */
    static RasterExport content(Studio studio, Layer l) throws IOException {
        List<Step> steps = l.getSteps();
        RasterSource.Opener source = l.getSource().kind() == Layer.Kind.FORMULA ? null : studio.loader.opener(l.getSource());
        if (source != null && steps.isEmpty()) {
            return RasterExport.ofSource(source);
        }
        if (source != null && steps.stream().noneMatch(Analysis.class::isInstance)) {
            boolean classes = l.getStyle().isCategories() || l.getRaster().getMetadata().getAppearance().colourTable() != null;
            RasterExport e = RasterExport.ofSteps(source, classes, steps);
            e.writer().text(l.getName());
            return e;
        }
        RasterExport e = RasterExport.of(l.getRaster(), l.getName());
        e.writer().text(l.getName());
        return e;
    }

    /** Wie die Ebene hineinkommt, in einem Satz. */
    static String explain(Layer l) {
        boolean source = l.getSource().kind() != Layer.Kind.FORMULA;
        if (source && l.getSteps().isEmpty()) {
            return l.getSource().kind() == Layer.Kind.ORACLE ? "Das GeoRaster unverändert" : "Die Datei unverändert";
        }
        if (source && l.getSteps().stream().noneMatch(Analysis.class::isInstance)) {
            return l.getSteps().size() == 1 && l.getSteps().get(0) instanceof com.dan.raster.Crop ? "Alle Bänder zugeschnitten, Werte unverändert"
                    : "Alle Bänder nach dem Rechenweg";
        }
        return "Die gerechneten Werte";
    }

    private void open(Window owner) {
        StudioSettings s = studio.settings;
        Format f = choice(Format.class, s.getExport("geotiff.format", ""), Format.COG);
        form = new ExportForm(owner, studio, "Ebene als GeoTIFF exportieren - " + layer.getName(), 720, 420, layer.getName() + (f == Format.COG ? " COG" : " Export"),
                TIFF);
        format.setSelectedItem(f);
        compression.setSelectedItem(choice(Compression.class, s.getExport("geotiff.kompression", ""), Compression.DEFLATE));
        blocks.setSelectedItem(choice(Blocks.class, s.getExport("geotiff.aufbau", ""), Blocks.TILES_256));
        overviews.setSelected(!s.getExport("geotiff.uebersichten", "ja").equals("nein"));
        content.setText(explain(layer) + " …");
        form.row("Inhalt", content);
        form.row("Format", format);
        form.row("Kompression", compression);
        form.row("Aufbau", blocks);
        form.row("", overviews);
        format.setToolTipText("COG: Kacheln zu 512, Übersichten und eine Ordnung, mit der Programme nur die gebrauchten Teile aus dem Netz laden");
        compression.setToolTipText("Verlustfrei; Deflate packt meist etwas dichter, LZW ist älter und überall bekannt");
        format.addActionListener(e -> sync());
        sync();
        form.before(() -> {
            s.setExport("geotiff.format", ((Format) format.getSelectedItem()).name());
            s.setExport("geotiff.kompression", ((Compression) compression.getSelectedItem()).name());
            s.setExport("geotiff.aufbau", ((Blocks) blocks.getSelectedItem()).name());
            s.setExport("geotiff.uebersichten", overviews.isSelected() ? "ja" : "nein");
        });
        form.show(this::write, null);
        describe();
    }

    /** Größe und Zahlentyp, ohne die Oberfläche aufzuhalten. */
    private void describe() {
        new Background<String>().run((cancelled, progress) -> {
            try (RasterExport e = content(studio, layer)) {
                return explain(layer) + ": " + e.getSummary() + String.format(Locale.GERMANY, ", ungepackt %s", mb(e.writer().rawBytes()));
            }
        }, content::setText, reason -> {
            content.setText(reason);
            form.setEnabled(false);
        }, n -> { });
    }

    private static String mb(long bytes) {
        return bytes >= 1 << 20 ? String.format(Locale.GERMANY, "%,.1f MB", bytes / 1048576.0) : String.format(Locale.GERMANY, "%,d KB", (bytes + 1023) / 1024);
    }

    private void sync() {
        boolean cog = format.getSelectedItem() == Format.COG;
        blocks.setEnabled(!cog);
        overviews.setEnabled(!cog);
        if (cog) {
            overviews.setSelected(true);
        }
    }

    GeoTiffWriter.Settings settings() {
        Compression c = (Compression) compression.getSelectedItem();
        if (format.getSelectedItem() == Format.COG) {
            return GeoTiffWriter.Settings.cog(c);
        }
        return new GeoTiffWriter.Settings(c, ((Blocks) blocks.getSelectedItem()).size, overviews.isSelected(), false);
    }

    private String write(File target, java.util.function.BooleanSupplier cancelled, java.util.function.DoubleConsumer progress) throws IOException {
        GeoTiffWriter.Settings s = settings();
        try (RasterExport e = content(studio, layer)) {
            if (!e.write(target.toPath(), s, cancelled, progress)) {
                return null;
            }
            String note = e.writer().getWarning();
            return (s.cog() ? "COG" : "GeoTIFF") + " gespeichert: " + target.getName() + " (" + ExportForm.size(target) + ")" + (note.isEmpty() ? "" : ". " + note);
        }
    }

    /** Wählt, als hätte der Benutzer es getan; {@code null} lässt ein Feld, wie es ist. */
    void choose(Format f, Compression c, Blocks b, Boolean withOverviews, File target) {
        if (f != null) {
            format.setSelectedItem(f);
        }
        if (c != null) {
            compression.setSelectedItem(c);
        }
        if (b != null) {
            blocks.setSelectedItem(b);
        }
        if (withOverviews != null) {
            overviews.setSelected(withOverviews);
        }
        if (target != null) {
            form.setFile(target);
        }
    }

    ExportForm getForm() { return form; }

    static <E extends Enum<E>> E choice(Class<E> type, String name, E fallback) {
        for (E e : type.getEnumConstants()) {
            if (e.name().equals(name)) {
                return e;
            }
        }
        return fallback;
    }
}
