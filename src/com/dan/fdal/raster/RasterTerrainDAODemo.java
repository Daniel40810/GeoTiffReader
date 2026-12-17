package com.dan.fdal.raster;

import java.io.File;

/**
 * Manueller Test/Demo für Phase 1.
 * <p>
 * <b>Einfach so starten, ohne Argumente</b> - nutzt das mitgelieferte Raster
 * ({@link BundledRaster}) und den NoData-Wert aus {@link TerrainDevConfig}.
 * <p>
 * Optional kann die Datei überschrieben werden:
 * {@code <pfad-zur-geotiff-datei> [noDataOverride]}
 */
public final class RasterTerrainDAODemo {

    private RasterTerrainDAODemo() {
    }

    public static void main(String[] args) {
        Float noDataOverride = TerrainDevConfig.DEFAULT_NODATA;
        if (args.length >= 2) {
            try {
                noDataOverride = Float.parseFloat(args[1]);
            } catch (NumberFormatException e) {
                System.err.println("Ungültiger noDataOverride-Wert: " + args[1]);
                System.exit(1);
            }
        }

        RasterTerrainDAO dao = new FileRasterTerrainDAO();

        try {
            File file = args.length >= 1 ? new File(args[0]) : BundledRaster.asFile();
            long start = System.currentTimeMillis();
            RasterDTO raster = dao.loadFromFile(file, noDataOverride);
            long elapsedMs = System.currentTimeMillis() - start;

            System.out.println("=== GeoTIFF geladen in " + elapsedMs + " ms ===");
            System.out.println("Datei:        " + file.getName());
            System.out.println("Dimensionen:  " + raster.getWidth() + " x " + raster.getHeight());
            System.out.println("Metadaten:    " + raster.getMetadata());

            RasterMetadataDTO meta = raster.getMetadata();
            System.out.println();
            System.out.println("Höhen-Range:  " + meta.getMinElevation() + " .. " + meta.getMaxElevation()
                    + " (Spread: " + meta.getElevationRange() + ")");
            System.out.println("NoData-Wert:  " + (meta.hasNoDataValue() ? meta.getNoDataValue() : "n/a"));

            // Stichprobe: Höhenwert in der Mitte des Rasters
            int cx = raster.getWidth() / 2;
            int cy = raster.getHeight() / 2;
            System.out.println("Höhe Mitte(" + cx + "," + cy + "): " + raster.getElevation(cx, cy));

        } catch (RasterTerrainException e) {
            System.err.println("Fehler beim Laden: " + e.getMessage());
            if (e.getCause() != null) {
                e.getCause().printStackTrace();
            }
            System.exit(2);
        }
    }
}
