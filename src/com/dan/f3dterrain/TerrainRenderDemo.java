package com.dan.f3dterrain;

import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.ConnectionProvider;
import com.dan.fdal.color.PaletteDTO;
import com.dan.fdal.raster.BundledRaster;
import com.dan.fdal.raster.FileRasterTerrainDAO;
import com.dan.fdal.raster.RasterDTO;
import com.dan.fdal.raster.RasterTerrainDAO;
import com.dan.fdal.raster.TerrainDevConfig;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;

/**
 * Phase-2-Smoke-Test (kein Swing, keine Canvas) - lädt ein Höhenraster,
 * baut daraus ein Mesh, färbt es über eine Oracle-COLOR_ADMIN-Palette ein
 * und rendert das Ergebnis als PNG. Deckt den kompletten Pfad
 * RasterDTO -> ElevationClipRange -> F3DMeshNode -> F3DRenderer -> PNG ab,
 * bevor in Phase 3 die interaktive Canvas dazukommt.
 * <p>
 * <b>Einfach so starten, ohne Argumente</b> - nutzt das mitgelieferte Raster
 * ({@link BundledRaster}) und die Werte aus {@link TerrainDevConfig}. Kein
 * Eintippen von JDBC-URL/User/Pfad mehr nötig.
 * <p>
 * Optional (nur falls mal was anderes getestet werden soll) können bis zu
 * drei Argumente überschrieben werden, in dieser Reihenfolge:
 * {@code <geotiff-datei> <paletteName> <output-png>}
 */
public final class TerrainRenderDemo {

    private TerrainRenderDemo() {
    }

    public static void main(String[] args) throws Exception {
        File tiffFile = args.length >= 1 ? new File(args[0]) : BundledRaster.asFile();
        String paletteName = args.length >= 2 ? args[1] : TerrainDevConfig.DEFAULT_PALETTE_NAME;
        File outputPng = new File(args.length >= 3 ? args[2] : TerrainDevConfig.DEFAULT_OUTPUT_PNG);

        // 1) Raster laden
        RasterTerrainDAO rasterDao = new FileRasterTerrainDAO();
        RasterDTO raster = rasterDao.loadFromFile(tiffFile, TerrainDevConfig.DEFAULT_NODATA);
        System.out.println("Raster geladen: " + raster);

        // 2) Robuste Clip-Range (2./98. Perzentil) statt hartem Min/Max
        ElevationClipRange clipRange = ElevationClipRange.computePercentile(raster, 2.0, 98.0);
        System.out.println("Clip-Range: " + clipRange);

        // 3) Palette aus COLOR_ADMIN laden
        ConnectionProvider provider = new ConnectionProvider() {
            @Override
            public Connection getConnection() throws java.sql.SQLException {
                return TerrainDevConfig.openConnection();
            }
        };
        ColorAdminDAO colorDao = new ColorAdminDAO(provider);
        PaletteDTO palette = TerrainPalettes.loadOrBuiltIn(colorDao, paletteName);
        System.out.println("Palette geladen: " + palette.getPaletteName());

        F3DColorizer colorizer = new F3DColorizer(palette, clipRange);

        // 4) Mesh bauen (Standard-Auflösung, keine Exaggeration)
        F3DMeshNode mesh = TerrainMeshBuilder.build(raster, clipRange);
        System.out.println("Mesh gebaut: " + mesh);

        // 5) Kamera + Rendering
        F3DViewMatrix view = new F3DViewMatrix();
        view.setYawDegrees(45f);
        view.setPitchDegrees(35f);

        int canvasWidth = 1000;
        int canvasHeight = 700;
        view.setScreenCenter(canvasWidth / 2, canvasHeight / 2);
        view.setZoom(Math.min(canvasWidth, canvasHeight) / (float) Math.max(mesh.getGridWidth(), mesh.getGridHeight()));

        BufferedImage image = new BufferedImage(canvasWidth, canvasHeight, BufferedImage.TYPE_INT_ARGB);

        F3DRenderer renderer = new F3DRenderer();
        renderer.setHillshadeEnabled(true);
        renderer.setHillshadeAzimuth(315f);
        renderer.setHillshadeAltitude(45f);

        long start = System.currentTimeMillis();
        renderer.render(image, mesh, view, colorizer);
        long elapsed = System.currentTimeMillis() - start;
        System.out.println("Gerendert in " + elapsed + " ms");

        // 6) Als PNG speichern
        ImageIO.write(image, "png", outputPng);
        System.out.println("Gespeichert: " + outputPng.getAbsolutePath());
    }
}
