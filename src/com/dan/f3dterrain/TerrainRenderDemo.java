package com.dan.f3dterrain;

import java.awt.image.BufferedImage;
import java.io.File;

import javax.imageio.ImageIO;

import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.PaletteDTO;
import com.dan.layer.ElevationClipRange;
import com.dan.layer.Exaggeration;
import com.dan.layer.Palettes;
import com.dan.raster.BundledRaster;
import com.dan.raster.Raster;
import com.dan.raster.RasterLoader;
import com.dan.raster.TerrainDevConfig;

/**
 * Zeichnet ein Raster ohne Fenster in eine PNG-Datei.
 * <p>
 * Argumente, alle wahlweise: {@code <GeoTIFF> <Palette> <PNG>}
 */
public final class TerrainRenderDemo {

    private static final int WIDTH = 1000;
    private static final int HEIGHT = 700;

    private TerrainRenderDemo() { }

    public static void main(String[] args) throws Exception {
        File file = args.length >= 1 ? new File(args[0]) : BundledRaster.asFile();
        String paletteName = args.length >= 2 ? args[1] : TerrainDevConfig.DEFAULT_PALETTE_NAME;
        File target = new File(args.length >= 3 ? args[2] : TerrainDevConfig.DEFAULT_OUTPUT_PNG);

        F3DScene scene;
        try (Raster raster = RasterLoader.load(file.toPath(), 0)) {
            raster.complete(null);
            System.out.println("Raster: " + raster);
            ElevationClipRange range = ElevationClipRange.forDisplay(raster);
            // Ohne Fenster gibt es niemanden, der ein Passwort nennt: nur die eingebauten Paletten
            PaletteDTO palette = Palettes.loadOrBuiltIn(new ColorAdminDAO(() -> {
                throw new java.sql.SQLException("Ohne Oracle");
            }), paletteName);
            System.out.println("Palette: " + palette.getPaletteName());
            scene = F3DScene.of(raster, range, palette, Exaggeration.suggest(raster, range));
        }
        System.out.println("Szene: " + scene);

        F3DViewMatrix view = new F3DViewMatrix();
        view.setScreenCenter(WIDTH / 2, HEIGHT / 2);
        view.fitTo(scene, WIDTH, HEIGHT);
        BufferedImage image = new BufferedImage(WIDTH, HEIGHT, BufferedImage.TYPE_INT_ARGB);
        new F3DRenderer().render(image, scene, view);
        ImageIO.write(image, "png", target);
        System.out.println("Gespeichert: " + target.getAbsolutePath());
    }
}
