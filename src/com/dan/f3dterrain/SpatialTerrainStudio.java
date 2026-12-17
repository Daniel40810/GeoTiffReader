package com.dan.f3dterrain;

import com.dan.fframe.FFrame;
import com.dan.fbutton.FButton;
import com.dan.fdal.raster.TerrainDevConfig;
import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileFilter;
import com.dan.ficons.FIconType;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Window;
import java.io.File;

/**
 * ShowRoom-App (Phase 4): vollständiger Terrain-Viewer mit Paletten-Switcher,
 * Exaggeration- und Hillshade-Reglern, PNG-Export - Fortsetzung von
 * {@link TerrainViewerTool} (Phase 3, reines Utility-Tool ohne Regler).
 * <p>
 * Startet automatisch mit dem mitgelieferten Raster
 * ({@link com.dan.fdal.raster.BundledRaster}) und
 * {@link TerrainDevConfig#DEFAULT_PALETTE_NAME}; ohne Oracle springt die
 * eingebaute Palette aus {@link TerrainPalettes} ein.
 */
public final class SpatialTerrainStudio {

    private final FFrame frame;
    private final F3DTerrainCanvas canvas;
    private final TerrainStudioModel model;
    private final TerrainStudioController controller;
    private final TerrainStudioPanel controlPanel;
    private final FButton openButton;
    private final FButton openOracleButton;
    private final FButton saveOracleButton;

    private SpatialTerrainStudio() {
        frame = new FFrame("Spatial Terrain Studio");
        frame.setPreferredFrameSize(new Dimension(1200, 780));
        frame.setLogoType(FIconType.GEO);
        frame.setIconImages(AppIcon.images());

        canvas = new F3DTerrainCanvas();
        model = new TerrainStudioModel();
        controller = new TerrainStudioController(model, canvas);
        controlPanel = new TerrainStudioPanel(model, controller, canvas);

        openButton = new FButton();
        openButton.setText("Datei öffnen");
        openButton.addActionListener(e -> onOpenFile());

        openOracleButton = new FButton();
        openOracleButton.setText("Aus Oracle laden");
        openOracleButton.addActionListener(e -> onOpenFromOracle());

        saveOracleButton = new FButton();
        saveOracleButton.setText("In Oracle speichern");
        saveOracleButton.setEnabled(false); // erst aktiv, sobald ein per Datei geladenes Raster vorliegt
        saveOracleButton.addActionListener(e -> onSaveToOracle());

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        toolbar.setOpaque(false);
        toolbar.add(openButton);
        toolbar.add(openOracleButton);
        toolbar.add(saveOracleButton);

        JPanel root = frame.getComponentPane();
        root.setLayout(new BorderLayout());
        root.add(toolbar, BorderLayout.NORTH);
        root.add(controlPanel, BorderLayout.WEST);
        root.add(canvas, BorderLayout.CENTER);

        model.addPropertyChangeListener(evt -> {
            if (TerrainStudioModel.PROP_TERRAIN_READY.equals(evt.getPropertyName())) {
                frame.setTitle("Spatial Terrain Studio - " + model.getSourceFileName()
                        + " (" + model.getPaletteName() + ")");
                // Nur Raster mit lokaler Ursprungsdatei können 1:1 hochgeladen
                // werden (siehe TerrainStudioModel#getSourceFile()) - bei aus
                // Oracle geladenen Rastern bleibt der Button deaktiviert.
                saveOracleButton.setEnabled(model.getSourceFile() != null);
            } else if (TerrainStudioModel.PROP_ERROR.equals(evt.getPropertyName())) {
                javax.swing.JOptionPane.showMessageDialog(frame,
                        model.getLastError(), "Fehler", javax.swing.JOptionPane.ERROR_MESSAGE);
            }
        });

        frame.setVisible(true);

        controller.openBundled(TerrainDevConfig.DEFAULT_PALETTE_NAME);
    }

    private void onOpenFile() {
        Window owner = SwingUtilities.getWindowAncestor(canvas);
        File selected = FFileChooser.showOpenDialog(owner, "GeoTIFF öffnen", FFileFilter.ALL_FILES);
        if (selected != null) {
            String paletteName = model.hasTerrain() ? model.getPaletteName() : TerrainDevConfig.DEFAULT_PALETTE_NAME;
            controller.openFile(selected, paletteName);
        }
    }

    private void onOpenFromOracle() {
        Window owner = SwingUtilities.getWindowAncestor(canvas);
        // RID-Auswahl per FComboBox (statt Freitext-Eingabe) - siehe
        // TerrainStudioController#promptAndOpenFromOracle: lädt die
        // verfügbaren RIDs aus GR_SIMPLE, zeigt sie zur Auswahl an und
        // stößt danach automatisch das eigentliche Laden an.
        controller.promptAndOpenFromOracle(owner);
    }

    private void onSaveToOracle() {
        Window owner = SwingUtilities.getWindowAncestor(canvas);
        controller.saveToOracle(owner);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(SpatialTerrainStudio::new);
    }
}
