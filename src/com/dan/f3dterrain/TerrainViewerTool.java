package com.dan.f3dterrain;

import com.dan.fframe.FFrame;
import com.dan.fbutton.FButton;
import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.ConnectionProvider;
import com.dan.fdal.color.PaletteDTO;
import com.dan.fdal.raster.BundledRaster;
import com.dan.fdal.raster.FileRasterTerrainDAO;
import com.dan.fdal.raster.RasterDTO;
import com.dan.fdal.raster.RasterTerrainDAO;
import com.dan.fdal.raster.TerrainDevConfig;
import com.dan.ffilechooser.FFileChooser;
import com.dan.ffilechooser.FFileFilter;
import com.dan.ficons.FIconType;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionEvent;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;

/**
 * Standalone-Utility-Tool (Phase 3): öffnet lokale GeoTIFF-Höhenraster und
 * zeigt sie interaktiv in 3D über {@link F3DTerrainCanvas} an.
 * <p>
 * Startet direkt mit dem mitgelieferten Raster ({@link BundledRaster}),
 * "Datei öffnen" erlaubt beliebige andere GeoTIFFs über {@link FFileChooser}.
 * <p>
 * Nutzt {@link DFrame} statt {@code JFrame} und {@link FButton} für die
 * Toolbar, gemäß F-Style-Konvention.
 */
public final class TerrainViewerTool {

    private final FFrame frame;
    private final F3DTerrainCanvas canvas;
    private final FButton openButton;
    private final FButton resetViewButton;

    private TerrainViewerTool() {
        frame = new FFrame("F3D Terrain Viewer");
        frame.setPreferredFrameSize(new Dimension(1000, 720));
        frame.setLogoType(FIconType.GEO);
        frame.setIconImages(AppIcon.images());

        canvas = new F3DTerrainCanvas();

        openButton = new FButton();
        openButton.setText("Datei öffnen");
        openButton.addActionListener(this::onOpenFile);

        resetViewButton = new FButton();
        resetViewButton.setText("Ansicht zurücksetzen");
        resetViewButton.addActionListener(this::onResetView);

        JPanel toolbar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 8));
        toolbar.setOpaque(false);
        toolbar.add(openButton);
        toolbar.add(resetViewButton);

        JPanel root = frame.getComponentPane();
        root.setLayout(new BorderLayout());
        root.add(toolbar, BorderLayout.NORTH);
        root.add(canvas, BorderLayout.CENTER);

        frame.setVisible(true);

        loadFileAsync(null); // mitgeliefertes Raster
    }

    private void onOpenFile(ActionEvent e) {
        java.awt.Window owner = SwingUtilities.getWindowAncestor(canvas);
        File selected = FFileChooser.showOpenDialog(owner, "GeoTIFF öffnen", FFileFilter.ALL_FILES);
        if (selected != null) {
            loadFileAsync(selected);
        }
    }

    private void onResetView(ActionEvent e) {
        F3DViewMatrix view = canvas.getViewMatrix();
        view.setYawDegrees(45f);
        view.setPitchDegrees(35f);
        view.setZoom(1f);
        canvas.markDirty();
    }

    /**
     * Lädt Raster + Palette abseits des EDT (Datei-I/O und DB-Zugriff
     * blockieren sonst die UI), setzt Mesh/Colorizer danach auf dem EDT.
     *
     * @param tiffFile Datei, oder {@code null} für das mitgelieferte Raster
     */
    private void loadFileAsync(File tiffFile) {
        openButton.setEnabled(false);
        openButton.setText("Lädt...");

        new SwingWorker<F3DTerrainCanvasData, Void>() {
            @Override
            protected F3DTerrainCanvasData doInBackground() throws Exception {
                File source = tiffFile != null ? tiffFile : BundledRaster.asFile();
                RasterTerrainDAO rasterDao = new FileRasterTerrainDAO();
                RasterDTO raster = rasterDao.loadFromFile(source, TerrainDevConfig.DEFAULT_NODATA);

                ElevationClipRange clipRange = ElevationClipRange.computePercentile(raster, 2.0, 98.0);

                ConnectionProvider provider = new ConnectionProvider() {
                    @Override
                    public Connection getConnection() throws java.sql.SQLException {
                        return TerrainDevConfig.openConnection();
                    }
                };
                ColorAdminDAO colorDao = new ColorAdminDAO(provider);
                PaletteDTO palette = TerrainPalettes.loadOrBuiltIn(colorDao, TerrainDevConfig.DEFAULT_PALETTE_NAME);

                F3DMeshNode mesh = TerrainMeshBuilder.build(raster, clipRange);
                F3DColorizer colorizer = new F3DColorizer(palette, clipRange);

                return new F3DTerrainCanvasData(mesh, colorizer, source.getName());
            }

            @Override
            protected void done() {
                openButton.setEnabled(true);
                openButton.setText("Datei öffnen");
                try {
                    F3DTerrainCanvasData data = get();
                    canvas.setMesh(data.mesh);
                    canvas.setColorizer(data.colorizer);
                    frame.setTitle("F3D Terrain Viewer - " + data.sourceName);
                } catch (Exception ex) {
                    frame.setTitle("F3D Terrain Viewer - Fehler beim Laden: " + ex.getMessage());
                }
            }
        }.execute();
    }

    /** Einfacher Träger für das SwingWorker-Ergebnis (Mesh + Colorizer gehören zusammen). */
    private static final class F3DTerrainCanvasData {
        final F3DMeshNode mesh;
        final F3DColorizer colorizer;
        final String sourceName;

        F3DTerrainCanvasData(F3DMeshNode mesh, F3DColorizer colorizer, String sourceName) {
            this.mesh = mesh;
            this.colorizer = colorizer;
            this.sourceName = sourceName;
        }
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(TerrainViewerTool::new);
    }
}
