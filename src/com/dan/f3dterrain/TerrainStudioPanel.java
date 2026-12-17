package com.dan.f3dterrain;

import com.dan.fbutton.FButton;
import com.dan.fcheckbox.FCheckBox;
import com.dan.fcombobox.FComboBox;
import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.ConnectionProvider;
import com.dan.raster.RasterMetadataDTO;
import com.dan.raster.TerrainDevConfig;
import com.dan.ffilechooser.FFileChooser;
import com.dan.flabel.FLabel;
import com.dan.fslider.FSlider;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultComboBoxModel;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.event.ChangeEvent;
import javax.swing.event.ChangeListener;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridLayout;
import java.awt.Window;
import java.io.File;
import java.sql.Connection;
import java.util.List;

/**
 * Seitliches Control-Panel der {@link SpatialTerrainStudio}-ShowRoom-App:
 * Palette, Überhöhung, Schummerung, PNG-Export.
 * <p>
 * Die Paletten-Liste wird beim Start dynamisch über
 * {@code ColorAdminDAO.findAllPaletteNames()} aus COLOR_ADMIN geladen
 * (siehe {@code ColorAdminDAO_ADDITION_findAllPaletteNames.java} -
 * musst du einmalig in deine ColorAdminDAO.java einfügen, falls noch
 * nicht geschehen).
 */
public final class TerrainStudioPanel extends JPanel {

    private final TerrainStudioModel model;
    private final TerrainStudioController controller;
    private final F3DTerrainCanvas canvas;

    private final FLabel bandLabel = sectionLabel("Band");
    private final FComboBox bandCombo = new FComboBox();
    private final Component bandGap = Box.createVerticalStrut(16);
    private final FComboBox paletteCombo = new FComboBox();
    private final FLabel exaggerationLabel = sectionLabel("Überhöhung");
    private final FSlider exaggerationSlider = new FSlider();
    private final FButton trueScaleButton = new FButton();
    private final FButton suggestButton = new FButton();
    private final FSlider azimuthSlider = new FSlider();
    private final FSlider altitudeSlider = new FSlider();
    private final FCheckBox hillshadeCheck = new FCheckBox();
    private final FButton exportButton = new FButton();
    private final FLabel statusLabel = new FLabel();

    /** Schutz gegen rückkoppelnde Events, während die UI programmatisch synchronisiert wird. */
    private boolean syncingFromModel = false;

    public TerrainStudioPanel(TerrainStudioModel model, TerrainStudioController controller, F3DTerrainCanvas canvas) {
        this.model = model;
        this.controller = controller;
        this.canvas = canvas;

        setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
        setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        setPreferredSize(new Dimension(240, 100));
        setOpaque(false);

        buildControls();
        wireListeners();

        model.addPropertyChangeListener(evt -> {
            if (TerrainStudioModel.PROP_TERRAIN_READY.equals(evt.getPropertyName())) {
                syncFromModel();
            } else if (TerrainStudioModel.PROP_LOADING.equals(evt.getPropertyName())) {
                setControlsEnabled(!model.isLoading());
                statusLabel.setText(model.isLoading() ? "Lädt..." : "");
            } else if (TerrainStudioModel.PROP_PROGRESS.equals(evt.getPropertyName())) {
                showProgress();
            } else if (TerrainStudioModel.PROP_ERROR.equals(evt.getPropertyName())) {
                statusLabel.setText("Fehler: " + model.getLastError());
            }
        });
    }

    private void buildControls() {
        loadPaletteNamesAsync();

        trueScaleButton.setText("1-fach");
        trueScaleButton.setToolTipText("Maßstäblich: Höhen im selben Maßstab wie Breite und Tiefe");
        suggestButton.setText("Passend");
        suggestButton.setToolTipText("Der Faktor, mit dem dieses Gelände gut zu erkennen ist");

        azimuthSlider.setMinimum(0);
        azimuthSlider.setMaximum(360);
        azimuthSlider.setValue(315);

        altitudeSlider.setMinimum(0);
        altitudeSlider.setMaximum(90);
        altitudeSlider.setValue(45);

        hillshadeCheck.setText("Hillshade aktiv");
        hillshadeCheck.setSelected(true);

        exportButton.setText("PNG exportieren");

        add(bandLabel);
        add(bandCombo);
        add(bandGap);
        showBands(false); // nur bei Dateien mit mehreren Bändern

        add(sectionLabel("Palette"));
        add(paletteCombo);
        add(Box.createVerticalStrut(16));

        add(exaggerationLabel);
        add(exaggerationSlider);
        JPanel factors = new JPanel(new GridLayout(1, 2, 8, 0));
        factors.setOpaque(false);
        factors.add(trueScaleButton);
        factors.add(suggestButton);
        factors.setMaximumSize(new Dimension(Integer.MAX_VALUE, factors.getPreferredSize().height));
        add(factors);
        add(Box.createVerticalStrut(16));

        add(hillshadeCheck);
        add(sectionLabel("Licht-Azimuth"));
        add(azimuthSlider);
        add(sectionLabel("Licht-Höhe"));
        add(altitudeSlider);
        add(Box.createVerticalStrut(16));

        add(exportButton);
        add(Box.createVerticalStrut(8));
        add(statusLabel);
        for (Component c : getComponents()) {
            // Einheitlich linksbündig - gemischte Ausrichtung schiebt im BoxLayout die Beschriftungen aus dem Panel
            ((JComponent) c).setAlignmentX(Component.LEFT_ALIGNMENT);
        }

        setControlsEnabled(false); // erst aktiv, sobald ein Terrain geladen ist
    }

    private void showBands(boolean visible) {
        bandLabel.setVisible(visible);
        bandCombo.setVisible(visible);
        bandGap.setVisible(visible);
    }

    private static FLabel sectionLabel(String text) {
        FLabel label = new FLabel();
        label.setText(text);
        return label;
    }

    /** Lädt die Paletten-Namen einmalig beim Start aus COLOR_ADMIN (nicht auf dem EDT - DB-Roundtrip). */
    private void loadPaletteNamesAsync() {
        new SwingWorker<List<String>, Void>() {
            @Override
            protected List<String> doInBackground() throws Exception {
                ConnectionProvider provider = new ConnectionProvider() {
                    @Override
                    public Connection getConnection() throws java.sql.SQLException {
                        return TerrainDevConfig.openConnection();
                    }
                };
                return TerrainPalettes.names(provider);
            }

            @Override
            protected void done() {
                syncingFromModel = true; // Befüllen darf keinen Palettenwechsel auslösen
                try {
                    for (String name : get()) {
                        paletteCombo.addItem(name);
                    }
                } catch (Exception ex) {
                    statusLabel.setText("Paletten-Liste konnte nicht geladen werden: " + ex.getMessage());
                } finally {
                    paletteCombo.addItem(TerrainPalettes.BUILT_IN_NAME); // geht immer, auch ohne Oracle
                    paletteCombo.setSelectedItem(model.hasTerrain()
                            ? model.getPaletteName() : TerrainDevConfig.DEFAULT_PALETTE_NAME);
                    syncingFromModel = false;
                }
            }
        }.execute();
    }

    private void wireListeners() {
        bandCombo.addActionListener(e -> {
            if (!syncingFromModel && bandCombo.getSelectedIndex() >= 0) {
                controller.changeBand(bandCombo.getSelectedIndex());
            }
        });

        paletteCombo.addActionListener(e -> {
            if (syncingFromModel) return;
            Object selected = paletteCombo.getSelectedItem();
            if (selected != null) {
                controller.changePalette(selected.toString());
            }
        });

        exaggerationSlider.addChangeListener(e -> {
            if (!syncingFromModel) {
                int v = exaggerationSlider.getValue();
                controller.changeExaggeration(Math.abs(v) <= 3 ? 1 : Exaggeration.fromSlider(v)); // rastet bei „maßstäblich“ ein
            }
        });
        trueScaleButton.addActionListener(e -> controller.changeExaggeration(1));
        suggestButton.addActionListener(e -> controller.suggestExaggeration());

        azimuthSlider.addChangeListener(new ChangeListener() {
            @Override
            public void stateChanged(ChangeEvent e) {
                canvas.getRenderer().setHillshadeAzimuth(azimuthSlider.getValue());
                canvas.markDirty();
            }
        });

        altitudeSlider.addChangeListener(new ChangeListener() {
            @Override
            public void stateChanged(ChangeEvent e) {
                canvas.getRenderer().setHillshadeAltitude(altitudeSlider.getValue());
                canvas.markDirty();
            }
        });

        hillshadeCheck.addActionListener(e -> {
            canvas.getRenderer().setHillshadeEnabled(hillshadeCheck.isSelected());
            canvas.markDirty();
        });

        exportButton.addActionListener(e -> onExport());
    }

    private void onExport() {
        Window window = SwingUtilities.getWindowAncestor(this);
        File target = FFileChooser.showSaveDialog(window, "Terrain als PNG exportieren", "terrain_render.png");
        if (target == null) {
            return;
        }
        statusLabel.setText("Exportiere...");
        controller.exportPng(target,
                errorMessage -> {
                    statusLabel.setText("Export fehlgeschlagen");
                    SpatialTerrainStudio.showError(this, "Export fehlgeschlagen: " + errorMessage);
                },
                () -> statusLabel.setText("Exportiert: " + target.getName()));
    }

    /** Übernimmt Palette und Überhöhung aus dem Model in die Regler, ohne erneut Events auszulösen. */
    private void syncFromModel() {
        syncingFromModel = true;
        try {
            RasterMetadataDTO meta = model.getRaster().getMetadata();
            bandCombo.setModel(new DefaultComboBoxModel<>(meta.getBandNames()));
            bandCombo.setSelectedIndex(meta.getBand());
            showBands(meta.getBandCount() > 1 && model.getSourceFile() != null);
            paletteCombo.setSelectedItem(model.getPaletteName());
            if (!exaggerationSlider.getValueIsAdjusting()) {
                int[] range = Exaggeration.sliderRange(model.getSuggestedExaggeration());
                exaggerationSlider.setMinimum(range[0]);
                exaggerationSlider.setMaximum(range[1]);
                exaggerationSlider.setValue(Exaggeration.toSlider(model.getExaggeration()));
            }
            boolean scaled = model.getMesh().isScaled();
            exaggerationLabel.setText(scaled ? "Überhöhung: " + Exaggeration.format(model.getExaggeration()) : "Höhen: frei skaliert");
            exaggerationLabel.setToolTipText(scaled ? null : meta.getLocation().isMetric()
                    ? "Die Werte sind offenbar keine Höhen in Metern, einen Maßstab gibt es deshalb nicht"
                    : "Die Datei nennt keine Lage, die Größe der Zellen ist unbekannt");
        } finally {
            syncingFromModel = false;
        }
        setControlsEnabled(true);
        showProgress();
        statusLabel.setToolTipText(TerrainPalettes.BUILT_IN_NAME.equals(model.getPaletteName())
                ? "Oracle nicht erreichbar oder Palette fehlt - eingebaute Palette aktiv" : null);
    }

    /** Große Dateien werden nach dem ersten Bild im Hintergrund ganz gelesen; bedienen lässt sich derweil alles. */
    private void showProgress() {
        double p = model.getProgress();
        statusLabel.setText(p < 1 ? "Feinheiten werden gelesen: " + (int) (p * 100) + " %"
                : model.getRaster().getDistribution().getCount() == 0 ? "Dieses Band enthält keine Daten"
                : "Bereit - " + model.getSourceFileName());
    }

    private void setControlsEnabled(boolean enabled) {
        bandCombo.setEnabled(enabled);
        paletteCombo.setEnabled(enabled);
        exaggerationSlider.setEnabled(enabled);
        trueScaleButton.setEnabled(enabled && model.hasTerrain() && model.getMesh().isScaled());
        suggestButton.setEnabled(enabled);
        exportButton.setEnabled(enabled);
        // Hillshade-Regler bleiben unabhängig vom Ladezustand bedienbar (wirken direkt auf den Renderer)
    }
}
