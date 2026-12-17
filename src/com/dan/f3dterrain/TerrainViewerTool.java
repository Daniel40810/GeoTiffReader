package com.dan.f3dterrain;

import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.File;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;

import com.dan.fbutton.FButton;
import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileFilter;
import com.dan.fframe.FFrame;
import com.dan.geotiff.GeoTiffFile;
import com.dan.layer.Layer;
import com.dan.layer.LayerLoader;
import com.dan.layer.LayerStack;
import com.dan.raster.TerrainDevConfig;

/**
 * Schlanker Betrachter ohne Regler. Er zeigt zugleich, wie wenig nötig ist, um
 * die 3D-Ansicht in ein anderes Programm einzubauen: ein Stapel Ebenen, ein
 * Lader und {@link TerrainSceneBuilder}.
 */
public final class TerrainViewerTool {

    private final FFrame frame = new FFrame("GeoTIFF-Betrachter");
    private final F3DTerrainCanvas canvas = new F3DTerrainCanvas();
    private final LayerStack layers = new LayerStack();
    private final LayerLoader loader = new LayerLoader(layers);
    private final TerrainSceneBuilder scene = new TerrainSceneBuilder(layers, canvas);

    private TerrainViewerTool() {
        loader.setErrorListener((layer, reason) -> frame.setTitle(layer + ": " + reason));
        FButton open = button("Datei öffnen");
        open.addActionListener(e -> {
            File f = FFileChooser.showOpenDialog(frame, "GeoTIFF öffnen", new FFileFilter("GeoTIFF", GeoTiffFile.EXTENSIONS.toArray(String[]::new)));
            if (f != null) {
                show(Layer.Source.of(f));
            }
        });
        FButton reset = button("Ansicht zurücksetzen");
        reset.addActionListener(e -> canvas.look(45, 35));
        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        toolbar.setOpaque(false);
        toolbar.add(open);
        toolbar.add(reset);

        JPanel root = frame.getComponentPane();
        root.setLayout(new BorderLayout());
        root.add(toolbar, BorderLayout.NORTH);
        root.add(canvas, BorderLayout.CENTER);
        frame.setPreferredFrameSize(new Dimension(1000, 700));
        frame.setVisible(true);
        show(Layer.Source.bundled());
    }

    private static FButton button(String text) {
        FButton b = new FButton();
        b.setText(text);
        return b;
    }

    private void show(Layer.Source source) {
        layers.clear();
        Layer layer = new Layer(source, 0, TerrainDevConfig.DEFAULT_PALETTE_NAME);
        layers.add(layer, 0);
        scene.fitWhenShown();
        loader.load(layer);
        frame.setTitle("GeoTIFF-Betrachter - " + layer);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(TerrainViewerTool::new);
    }
}
