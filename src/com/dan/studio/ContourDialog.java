package com.dan.studio;

import java.awt.Window;
import java.io.File;
import java.util.Locale;

import com.dan.fcombobox.FComboBox;
import com.dan.ffilechooser.FFileFilter;
import com.dan.flabel.FLabel;
import com.dan.ftextfield.FTextfield;
import com.dan.layer.Colouring;
import com.dan.layer.Layer;
import com.dan.layer.Style;
import com.dan.raster.ContourExport;
import com.dan.raster.CoordinateText;
import com.dan.raster.FileReport;
import com.dan.raster.RasterLocation;

/**
 * Fenster „Höhenlinien als GeoJSON“: Linien gleicher Höhe der ausgewählten
 * Ebene aus allen Zellen, wahlweise in Länge und Breite nach RFC 7946 oder im
 * Koordinatensystem des Rasters.
 */
final class ContourDialog {

    static final FFileFilter GEOJSON = new FFileFilter("GeoJSON", "geojson", "json");

    private final Studio studio;
    private final Layer layer;
    private final FTextfield step = new FTextfield();
    private final FComboBox every = new FComboBox(new Object[] {"jede 4.", "jede 5.", "jede 10."});
    private final FComboBox where = new FComboBox();
    private final FLabel note = Dialogs.label("", Look.text());
    private ExportForm form;

    private ContourDialog(Studio studio, Layer layer) {
        this.studio = studio;
        this.layer = layer;
    }

    static ContourDialog show(Window owner, Studio studio, Layer layer) {
        ContourDialog d = new ContourDialog(studio, layer);
        d.open(owner);
        return d;
    }

    @SuppressWarnings("unchecked")
    private void open(Window owner) {
        form = new ExportForm(owner, studio, "Höhenlinien als GeoJSON - " + layer.getName(), 720, 360, layer.getName() + " Höhenlinien", GEOJSON);
        Colouring.Contour now = layer.isLines() ? studio.stage.getColouring(layer).getContour() : Colouring.Contour.of(Style.Lines.PLAIN, layer.getRange());
        String unit = layer.getRaster().getMetadata().getUnit();
        step.setText(FileReport.number(now.step()));
        step.setToolTipText("Abstand zweier Linien" + (unit.isEmpty() ? "" : " in " + unit));
        every.setSelectedIndex(now.every() == 4 ? 0 : now.every() == 10 ? 2 : 1);
        RasterLocation place = layer.getRaster().getMetadata().getLocation();
        String own = place.getCrs() != null ? "Im System des Rasters: " + place.getCrs() : "In Zellen des Rasters, ohne Lage";
        where.addItem("Länge und Breite in WGS 84 (RFC 7946)");
        where.addItem(own);
        boolean wgs84 = place.isConvertible() && !studio.settings.getExport("linien.system", "wgs84").equals("eigen");
        where.setSelectedIndex(wgs84 ? 0 : 1);
        where.setEnabled(place.isConvertible());
        form.row("Abstand" + (unit.isEmpty() ? "" : " in " + unit), step);
        form.row("Zähllinie", every);
        form.row("Koordinaten", where);
        form.row("", note);
        step.getDocument().addDocumentListener(Dialogs.changed(this::sync));
        sync();
        form.before(() -> studio.settings.setExport("linien.system", where.getSelectedIndex() == 0 ? "wgs84" : "eigen"));
        form.show(this::write, null);
    }

    private double step() {
        double v = step.getText().isBlank() ? Double.NaN : CoordinateText.parse(step.getText());
        return v > 0 && Double.isFinite(v) ? v : Double.NaN;
    }

    private void sync() {
        double s = step();
        if (Double.isNaN(s)) {
            note.setText("Der Abstand braucht eine Zahl größer als 0");
            form.setEnabled(false);
            return;
        }
        double span = (double) layer.getRange().getClipMax() - layer.getRange().getClipMin();
        long lines = span > 0 ? (long) Math.floor(span / s) + 1 : 1;
        int w = layer.getRaster().getWidth();
        int h = layer.getRaster().getHeight();
        int k = ContourExport.thinning(w, h);
        String from = k > 1 ? String.format(Locale.GERMANY, "aus je %d × %d Zellen gemittelt (%,d statt %,d Punkte)", k, k,
                (long) ((w + k - 1) / k) * ((h + k - 1) / k), (long) w * h) : String.format(Locale.GERMANY, "aus allen %,d Zellen", (long) w * h);
        note.setText(String.format(Locale.GERMANY, "Etwa %,d Höhen, %s", lines, from));
        form.setEnabled(lines <= 100_000);
        if (lines > 100_000) {
            note.setText("So dicht würden es über 100.000 Höhen; bitte einen größeren Abstand wählen");
        }
    }

    private int every() {
        return switch (every.getSelectedIndex()) {
            case 0 -> 4;
            case 2 -> 10;
            default -> 5;
        };
    }

    private String write(File target, java.util.function.BooleanSupplier cancelled, java.util.function.DoubleConsumer progress) throws Exception {
        ContourExport.Result r = ContourExport.write(layer.getRaster(), step(), every(), target.toPath(), where.getSelectedIndex() == 0, cancelled);
        if (r == null) {
            return null;
        }
        return String.format(Locale.GERMANY, "Höhenlinien gespeichert: %s (%,d Linien, %s)%s", target.getName(), r.lines(), ExportForm.size(target),
                r.thinning() > 1 ? ", aus jeder " + r.thinning() + ". Zelle" : "");
    }

    ExportForm getForm() { return form; }

    void choose(String s, Integer each, Boolean wgs84, File target) {
        if (s != null) {
            step.setText(s);
        }
        if (each != null) {
            every.setSelectedIndex(each == 4 ? 0 : each == 10 ? 2 : 1);
        }
        if (wgs84 != null) {
            where.setSelectedIndex(wgs84 ? 0 : 1);
        }
        if (target != null) {
            form.setFile(target);
        }
    }
}
