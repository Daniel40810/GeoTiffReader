package com.dan.f3dterrain;

import com.dan.fdal.color.ColorAdminDAO;
import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.BundledRaster;
import com.dan.raster.FileRasterTerrainDAO;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.TerrainDevConfig;

import javax.swing.SwingWorker;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Öffnet eine Datei und bereitet das erste Bild vor, abseits des
 * Oberflächen-Threads. Bei einer großen Datei beruht es auf einer Stichprobe;
 * {@link TerrainStudioController} liest sie danach im Hintergrund durch.
 */
class RasterLoaderWorker extends SwingWorker<RasterLoaderWorker.Result, Void> {

    /** So lange wartet das fertige Gelände auf eine Palette aus Oracle; danach erscheint es erst einmal mit der eingebauten. */
    private static final int PALETTE_WAIT_MILLIS = 400;

    private final File tiffFile;
    private final int band;
    private final String paletteName;
    private final PaletteDTO known;

    /**
     * @param tiffFile zu ladende Datei, oder {@code null} für das mitgelieferte Raster ({@link BundledRaster})
     * @param band     zu ladendes Band, ab 0 gezählt
     * @param known    Palette, die schon geladen ist, oder {@code null}; trägt sie den gewünschten Namen, entfällt die Abfrage
     */
    RasterLoaderWorker(File tiffFile, int band, String paletteName, PaletteDTO known) {
        this.tiffFile = tiffFile;
        this.band = band;
        this.paletteName = paletteName;
        this.known = known;
    }

    @Override
    protected Result doInBackground() throws Exception {
        CompletableFuture<PaletteDTO> palette = known != null && paletteName.equals(known.getPaletteName())
                ? CompletableFuture.completedFuture(known)
                : CompletableFuture.supplyAsync(() -> TerrainPalettes.loadOrBuiltIn(new ColorAdminDAO(TerrainDevConfig::openConnection), paletteName));
        File source = tiffFile != null ? tiffFile : BundledRaster.asFile();
        return Result.of(new FileRasterTerrainDAO().loadFromFile(source, band), palette, source.getName(), source);
    }

    /**
     * Alles für ein neues Bild; wird unverändert ins Model übernommen.
     *
     * @param sourceFile  Ursprungsdatei, oder {@code null} bei einem Raster aus Oracle
     * @param latePalette kommt nach, wenn Oracle nicht rechtzeitig geantwortet hat, sonst {@code null}
     */
    record Result(Raster raster, ElevationClipRange clipRange, RasterGrid grid, F3DMeshNode mesh, PaletteDTO palette, F3DColorizer colorizer,
                  String sourceName, File sourceFile, CompletableFuture<PaletteDTO> latePalette) {

        static Result of(Raster raster, CompletableFuture<PaletteDTO> palette, String sourceName, File sourceFile) throws IOException {
            try {
                ElevationClipRange clip = ElevationClipRange.forDisplay(raster);
                RasterGrid grid = raster.overview(TerrainMeshBuilder.DEFAULT_VERTEX_BUDGET);
                F3DMeshNode mesh = TerrainMeshBuilder.build(raster, clip, Exaggeration.suggest(raster, clip), grid, null);
                PaletteDTO ready = palette.copy().completeOnTimeout(null, PALETTE_WAIT_MILLIS, TimeUnit.MILLISECONDS).join();
                PaletteDTO now = ready != null ? ready : TerrainPalettes.builtIn();
                return new Result(raster, clip, grid, mesh, now, new F3DColorizer(now, clip), sourceName, sourceFile,
                        ready != null ? null : palette);
            } catch (IOException | RuntimeException | Error ex) {
                raster.close();
                throw ex;
            }
        }
    }
}
