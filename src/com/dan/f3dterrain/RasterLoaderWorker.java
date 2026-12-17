package com.dan.f3dterrain;

import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.ConnectionProvider;
import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.BundledRaster;
import com.dan.raster.FileRasterTerrainDAO;
import com.dan.raster.RasterDTO;
import com.dan.raster.RasterTerrainDAO;
import com.dan.raster.TerrainDevConfig;

import javax.swing.SwingWorker;
import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;

/**
 * Kapselt den vollständigen "neue Datei öffnen"-Ladevorgang
 * (GeoTIFF-Datei-I/O + Oracle-DB-Zugriff für die Palette + Mesh-Aufbau)
 * als {@link SwingWorker}, damit die UI währenddessen nicht blockiert.
 * <p>
 * Wird von {@link TerrainStudioController} erzeugt und gestartet; das
 * Ergebnis ({@link Result}) landet in {@code done()} auf dem EDT.
 * <p>
 * <b>Bewusst nicht {@code final}:</b> {@link TerrainStudioController}
 * erzeugt eine anonyme Unterklasse, um {@code done()} zu überschreiben -
 * das ist mit einer {@code final}-Klasse nicht möglich (Compile-Fehler
 * "cannot inherit from final RasterLoaderWorker").
 */
public class RasterLoaderWorker extends SwingWorker<RasterLoaderWorker.Result, Void> {

    private final File tiffFile;
    private final int band;
    private final String paletteName;
    private final float exaggeration;

    /**
     * @param tiffFile zu ladende Datei, oder {@code null} für das mitgelieferte Raster ({@link BundledRaster})
     * @param band     zu ladendes Band, ab 0 gezählt
     */
    public RasterLoaderWorker(File tiffFile, int band, String paletteName, float exaggeration) {
        this.tiffFile = tiffFile;
        this.band = band;
        this.paletteName = paletteName;
        this.exaggeration = exaggeration;
    }

    @Override
    protected Result doInBackground() throws Exception {
        File source = tiffFile != null ? tiffFile : BundledRaster.asFile();
        RasterTerrainDAO rasterDao = new FileRasterTerrainDAO();
        RasterDTO raster = rasterDao.loadFromFile(source, band);

        ElevationClipRange clipRange = ElevationClipRange.computePercentile(raster, 2.0, 98.0);

        ConnectionProvider provider = new ConnectionProvider() {
            @Override
            public Connection getConnection() throws java.sql.SQLException {
                return TerrainDevConfig.openConnection();
            }
        };
        ColorAdminDAO colorDao = new ColorAdminDAO(provider);
        PaletteDTO palette = TerrainPalettes.loadOrBuiltIn(colorDao, paletteName);

        F3DMeshNode mesh = TerrainMeshBuilder.build(raster, clipRange, TerrainMeshBuilder.DEFAULT_TARGET_RESOLUTION, exaggeration);
        F3DColorizer colorizer = new F3DColorizer(palette, clipRange);

        return new Result(raster, clipRange, mesh, palette, colorizer, source.getName(), source,
                palette.getPaletteName(), exaggeration);
    }

    /** Ergebnis-Container - unveränderlich, wird 1:1 ins Model übernommen. */
    public static final class Result {
        public final RasterDTO raster;
        public final ElevationClipRange clipRange;
        public final F3DMeshNode mesh;
        public final PaletteDTO palette;
        public final F3DColorizer colorizer;
        public final String sourceFileName;
        /** Ursprungsdatei, oder {@code null} falls aus Oracle geladen (siehe {@link TerrainStudioModel#getSourceFile()}). */
        public final File sourceFile;
        public final String paletteName;
        public final float exaggeration;

        Result(RasterDTO raster, ElevationClipRange clipRange, F3DMeshNode mesh,
               PaletteDTO palette, F3DColorizer colorizer,
               String sourceFileName, File sourceFile, String paletteName, float exaggeration) {
            this.raster = raster;
            this.clipRange = clipRange;
            this.mesh = mesh;
            this.palette = palette;
            this.colorizer = colorizer;
            this.sourceFileName = sourceFileName;
            this.sourceFile = sourceFile;
            this.paletteName = paletteName;
            this.exaggeration = exaggeration;
        }
    }
}
