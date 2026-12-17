package com.dan.f3dterrain;

import com.dan.fframe.FFrame;
import com.dan.fbutton.FButton;
import com.dan.raster.TerrainDevConfig;
import com.dan.ffilechooser.FFileChooser;
import com.dan.ficons.FIconComponent;
import com.dan.ficons.FIconType;
import com.dan.foptionpane.FOptionPane;
import com.dan.raster.RasterMetadataDTO;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.io.File;

/**
 * GeoTIFF Studio, Hauptfenster: 3D-Ansicht mit Band- und Palettenwahl,
 * Überhöhung, Schummerung, Dateiauskunft und PNG-Export.
 * <p>
 * Startet automatisch mit dem mitgelieferten Raster
 * ({@link com.dan.raster.BundledRaster}) und
 * {@link TerrainDevConfig#DEFAULT_PALETTE_NAME}; ohne Oracle springt die
 * eingebaute Palette aus {@link TerrainPalettes} ein.
 */
public final class SpatialTerrainStudio {

    /** Name des Programms, wie er in Fenstern steht. */
    static final String APP_NAME = "GeoTIFF Studio";

    private final FFrame frame;
    private final F3DTerrainCanvas canvas;
    private final TerrainStudioModel model;
    private final TerrainStudioController controller;
    private final TerrainStudioPanel controlPanel;
    private final FButton openButton;
    private final FButton openOracleButton;
    private final FButton saveOracleButton;
    private final FButton infoButton;
    private final FButton coordinateButton;

    private SpatialTerrainStudio() {
        frame = new FFrame(APP_NAME);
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

        infoButton = new FButton();
        infoButton.setText("Dateiauskunft");
        infoButton.setEnabled(false);
        infoButton.addActionListener(e -> FileInfoDialog.show(frame, model.getSourceFile()));

        coordinateButton = new FButton();
        coordinateButton.setText("Koordinaten");
        coordinateButton.setEnabled(false);
        coordinateButton.addActionListener(e -> CoordinateDialog.show(frame, model.getRaster(), model.getSourceFileName()));

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        toolbar.setOpaque(false);
        toolbar.add(openButton);
        toolbar.add(infoButton);
        toolbar.add(coordinateButton);
        toolbar.add(openOracleButton);
        toolbar.add(saveOracleButton);

        JPanel root = frame.getComponentPane();
        root.setLayout(new BorderLayout());
        root.add(toolbar, BorderLayout.NORTH);
        root.add(controlPanel, BorderLayout.WEST);
        root.add(canvas, BorderLayout.CENTER);

        model.addPropertyChangeListener(evt -> {
            if (TerrainStudioModel.PROP_TERRAIN_READY.equals(evt.getPropertyName())) {
                RasterMetadataDTO meta = model.getRaster().getMetadata();
                frame.setTitle(APP_NAME + " - " + model.getSourceFileName()
                        + (meta.getBandCount() > 1 ? ", " + meta.getBandName() : "")
                        + " (" + model.getPaletteName() + ")");
                // Nur Raster mit lokaler Ursprungsdatei können 1:1 hochgeladen
                // werden (siehe TerrainStudioModel#getSourceFile()) - bei aus
                // Oracle geladenen Rastern bleibt der Button deaktiviert.
                saveOracleButton.setEnabled(model.getSourceFile() != null);
                infoButton.setEnabled(model.getSourceFile() != null);
                boolean convertible = meta.getLocation().isConvertible();
                coordinateButton.setEnabled(convertible);
                coordinateButton.setToolTipText(convertible ? null : "Dieses Raster hat keine Lage, die sich umrechnen lässt");
            } else if (TerrainStudioModel.PROP_ERROR.equals(evt.getPropertyName())) {
                showError(frame, model.getLastError());
            }
        });

        frame.setVisible(true);
        maximize(frame);

        controller.openBundled(TerrainDevConfig.DEFAULT_PALETTE_NAME);
    }

    /**
     * Vergrößert das Fenster auf den ganzen Arbeitsbereich, die Taskleiste bleibt frei. Das geschieht über den
     * Maximieren-Knopf von {@link FFrame}: Nur so kennt das Fenster seine vorherige Größe und kann sie mit demselben
     * Knopf wiederherstellen; nach {@code setExtendedState} allein bliebe er ohne Wirkung.
     */
    private static void maximize(FFrame frame) {
        FIconComponent button = maximizeButton(frame.getContentPane());
        if (button == null) {
            frame.setMaximizedBounds(GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds());
            frame.setExtendedState(Frame.MAXIMIZED_BOTH);
            return;
        }
        for (int event : new int[] {MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED}) {
            button.dispatchEvent(new MouseEvent(button, event, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK,
                    button.getWidth() / 2, button.getHeight() / 2, 1, false, MouseEvent.BUTTON1));
        }
    }

    private static FIconComponent maximizeButton(Container in) {
        for (Component c : in.getComponents()) {
            if (c instanceof FIconComponent i && i.getType() == FIconType.MAXIMIZE) {
                return i;
            }
            FIconComponent found = c instanceof Container k ? maximizeButton(k) : null;
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** Fehlermeldung im Stil des Programms; lange Texte werden umbrochen. */
    static void showError(Component owner, String message) {
        StringBuilder sb = new StringBuilder();
        int line = 0;
        for (String word : message.split(" ")) {
            if (line > 0 && line + word.length() > 72) {
                sb.append('\n');
                line = 0;
            } else if (line > 0) {
                sb.append(' ');
            }
            sb.append(word);
            line += word.length() + 1;
        }
        FOptionPane.showMessageDialog(owner, sb.toString(), "Fehler", FOptionPane.ERROR_MESSAGE);
    }

    private void onOpenFile() {
        Window owner = SwingUtilities.getWindowAncestor(canvas);
        File selected = FFileChooser.showOpenDialog(owner, "GeoTIFF öffnen", TerrainStudioController.GEOTIFF_FILES);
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
        // Unter Linux kann sich Java aufhängen, wenn diese Klasse erst beim ersten Fenster geladen wird
        MouseEvent.getMouseModifiersText(0);
        SwingUtilities.invokeLater(SpatialTerrainStudio::new);
    }
}
