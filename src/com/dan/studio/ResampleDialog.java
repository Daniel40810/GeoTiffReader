package com.dan.studio;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.Window;
import java.util.List;
import java.util.Locale;

import javax.swing.DefaultComboBoxModel;
import javax.swing.JPanel;

import com.dan.crs.Crs;
import com.dan.fDialog.FDialog;
import com.dan.fbutton.FButton;
import com.dan.fcombobox.FComboBox;
import com.dan.flabel.FLabel;
import com.dan.ftextfield.FTextfield;
import com.dan.layer.Layer;
import com.dan.raster.CoordinateText;
import com.dan.raster.FileReport;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;
import com.dan.raster.Resampling;
import com.dan.raster.Resampling.Method;

/**
 * Fenster „Umprojizieren und Auflösung ändern“: ein anderes Koordinatensystem,
 * eine andere Zellgröße oder beides. Das Ergebnis ist eine neue Ebene.
 */
final class ResampleDialog {

    private final Studio studio;
    private final Layer layer;
    private final RasterLocation place;
    private final double[] centre;
    private final boolean categories;

    private final FComboBox targets = new FComboBox();
    private final FTextfield search = new FTextfield();
    private final FTextfield cell = new FTextfield();
    private final FLabel cellLabel = Dialogs.label("Zellgröße", Look.quiet());
    private final FComboBox method = new FComboBox((Object[]) Method.values());
    private final FLabel size = Dialogs.label("", Look.text());
    private final FLabel ground = Dialogs.label("", Look.text());
    private final FLabel accuracy = Dialogs.label("", Look.quiet());
    private final FButton make = new FButton();
    private List<Crs> offered = List.of();
    private Crs target;
    private Resampling result;
    private boolean filling;
    /** Der Benutzer hat das Verfahren selbst gewählt. */
    private boolean chosen;

    private ResampleDialog(Studio studio, Layer layer) {
        this.studio = studio;
        this.layer = layer;
        RasterMetadataDTO m = layer.getRaster().getMetadata();
        place = m.getLocation();
        centre = place.getCentreWgs84();
        target = place.getCrs();
        categories = m.getAppearance().colourTable() != null || layer.getStyle().isCategories();
    }

    static ResampleDialog show(Window owner, Studio studio, Layer layer) {
        ResampleDialog d = new ResampleDialog(studio, layer);
        d.open(owner);
        return d;
    }

    private void open(Window owner) {
        FDialog dialog = Dialogs.window(owner, "Umprojizieren und Auflösung ändern - " + layer.getName(), 760, 480, false);
        JPanel grid = Dialogs.grid();
        for (FTextfield t : new FTextfield[] {search, cell}) {
            t.setPreferredSize(new Dimension(120, 40));
        }
        Dialogs.row(grid, 0, Dialogs.label("Bisher", Look.quiet()), Dialogs.label((place.getCrs() == null ? "ohne Koordinatensystem" : place.getCrs().toString())
                + ", " + cells(place), Look.text()));
        Dialogs.row(grid, 1, Dialogs.label("Neues System", Look.quiet()), targets);
        Dialogs.row(grid, 2, Dialogs.label("Anderes suchen", Look.quiet()), search);
        Dialogs.row(grid, 3, cellLabel, cell);
        Dialogs.row(grid, 4, Dialogs.label("Verfahren", Look.quiet()), method);
        Dialogs.row(grid, 5, Dialogs.label("Ergebnis", Look.GOLD), size);
        Dialogs.row(grid, 6, Dialogs.label("", Look.quiet()), ground);
        Dialogs.row(grid, 7, Dialogs.label("Genauigkeit", Look.quiet()), accuracy);
        search.setToolTipText("EPSG-Nummer oder Teile des Namens, etwa 25832 oder „Gauss zone 3“");
        cell.setToolTipText("In der Einheit des neuen Systems; leer = am Boden so groß wie bisher");
        targets.setEnabled(place.isConvertible());
        search.setEnabled(place.isConvertible());
        method.setEnabled(!categories);

        make.setText("Als neue Ebene");
        make.addActionListener(e -> {
            studio.resample(layer, result);
            dialog.dispose();
        });
        JPanel pane = dialog.getComponentPane();
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(grid, BorderLayout.NORTH);
        pane.add(top, BorderLayout.CENTER);
        pane.add(Dialogs.buttons(Dialogs.button("Abbrechen", dialog::dispose), make), BorderLayout.SOUTH);
        offer("");
        method.setSelectedItem(categories ? Method.NEAREST : Method.BILINEAR);
        targets.addActionListener(e -> {
            if (!filling && targets.getSelectedIndex() >= 0) {
                target = offered.get(targets.getSelectedIndex());
                sync();
            }
        });
        search.getDocument().addDocumentListener(Dialogs.changed(() -> offer(search.getText())));
        cell.getDocument().addDocumentListener(Dialogs.changed(this::sync));
        method.addActionListener(e -> {
            if (!filling) {
                chosen = true;
                sync();
            }
        });
        sync();
        Dialogs.show(dialog);
    }

    @SuppressWarnings("unchecked")
    private void offer(String text) {
        if (place.getCrs() == null) {
            offered = List.of();
            targets.setModel(new DefaultComboBoxModel<Object>(new Object[] {"unbekannt, es bleibt, wie es ist"}));
            return;
        }
        List<Crs> found = new java.util.ArrayList<>(CrsOffer.of(text, centre, place.getCrs()));
        if (text.isBlank()) {
            found.add(0, place.getCrs());
        }
        if (found.isEmpty()) {
            target = null;
            sync();
            return;
        }
        offered = found;
        filling = true;
        targets.setModel(new DefaultComboBoxModel<Object>(found.stream().map(c -> c == place.getCrs() ? "Wie bisher: " + c : c.toString()).toArray()));
        filling = false;
        target = found.get(0);
        sync();
    }

    /** Wählt, als hätte der Benutzer es getan; {@code null} lässt ein Feld, wie es ist. */
    void choose(String system, String cellSize, Method m) {
        if (system != null) {
            search.setText(system);
        }
        if (cellSize != null) {
            cell.setText(cellSize);
        }
        if (m != null) {
            method.setSelectedItem(m);
        }
    }

    Resampling getResult() { return result; }

    FButton getButton() { return make; }

    private static String cells(RasterLocation l) {
        return String.format(Locale.GERMANY, "%,d × %,d Zellen", l.getWidth(), l.getHeight());
    }

    private void sync() {
        result = null;
        ground.setText("");
        accuracy.setText("");
        make.setEnabled(false);
        boolean same = target == place.getCrs();
        cellLabel.setText("Zellgröße" + (target == null ? "" : " in " + target.getUnitName()));
        if (target == null && place.getCrs() != null) {
            size.setText("Kein System gefunden für „" + search.getText().trim() + "“");
            return;
        }
        double c = cell.getText().isBlank() ? 0 : CoordinateText.parse(cell.getText());
        if (!(c >= 0) || !cell.getText().isBlank() && c == 0) {
            size.setText("Die Zellgröße braucht eine Zahl größer als 0");
            return;
        }
        try {
            RasterLocation grid = new Resampling(same ? 0 : target.getCode(), c, 0, Method.NEAREST).grid(place);
            if (!chosen && !categories) {
                // Werden die Zellen deutlich größer, ist das Mittel aller Zellen darunter das Übliche
                filling = true;
                method.setSelectedItem(grid.getCellWidth() > 1.5 * place.getCellWidth() && grid.getCellHeight() > 1.5 * place.getCellHeight() ? Method.MEAN : Method.BILINEAR);
                filling = false;
            }
            Method m = (Method) method.getSelectedItem();
            method.setToolTipText(m.hint());
            result = new Resampling(same ? 0 : target.getCode(), c, 0, m);
            double[] a = grid.toMap(0, 0);
            double[] b = grid.toMap(1, 1);
            String unit = target == null ? "" : target.getUnitName().equals("°") ? "°" : " " + target.getUnitName();
            size.setText(cells(grid) + ", eine Zelle misst " + FileReport.number(Math.abs(b[0] - a[0])) + " × " + FileReport.number(Math.abs(b[1] - a[1])) + unit);
            ground.setText(grid.isMetric() ? "Am Boden " + CoordinateText.size(grid.getCellWidth(), grid.getCellHeight()) + " je Zelle, bisher "
                    + CoordinateText.size(place.getCellWidth(), place.getCellHeight()) : "");
            accuracy.setText(same ? "Es bleibt beim selben System" : FileReport.accuracy(place.to(target))
                    + (centre == null || target.covers(centre[0], centre[1]) ? "" : "; das Raster liegt außerhalb des Gebiets dieses Systems"));
            boolean nothing = same && isUnchanged(grid);
            if (nothing) {
                size.setText("Bitte ein anderes System oder eine andere Zellgröße wählen");
                ground.setText("");
            }
            make.setEnabled(!nothing);
        } catch (IllegalArgumentException ex) {
            size.setText(ex.getMessage());
        }
    }

    /** {@code true}: Dieselben Zellen wie bisher; ein gedrehtes Raster wird auch ohne andere Angaben geradegerückt. */
    private boolean isUnchanged(RasterLocation grid) {
        double[] a = grid.toMap(0, 0);
        double[] b = place.toMap(0, 0);
        double[] c = grid.toMap(1, 1);
        double[] d = place.toMap(1, 1);
        double cellSize = Math.hypot(c[0] - a[0], c[1] - a[1]);
        return grid.getWidth() == place.getWidth() && grid.getHeight() == place.getHeight() && Math.hypot(a[0] - b[0], a[1] - b[1]) < 1e-6 * cellSize
                && Math.hypot(c[0] - d[0], c[1] - d[1]) < 1e-6 * cellSize;
    }
}
