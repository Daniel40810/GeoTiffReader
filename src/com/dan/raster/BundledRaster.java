package com.dan.raster;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * Zugriff auf das mitgelieferte Beispielraster
 * ({@link TerrainDevConfig#DEFAULT_TIFF_RESOURCE}), das als Ressource neben
 * dieser Klasse im Quellbaum und damit auch im JAR liegt. Die Anwendung braucht
 * dadurch zum Start keine Datei außerhalb ihres eigenen Ordners.
 * <p>
 * Läuft die Anwendung aus {@code build/classes} (NetBeans), wird die Datei dort
 * direkt verwendet. Aus dem JAR heraus wird sie einmal je Programmlauf in einen
 * Temp-Ordner entpackt und beim Beenden gelöscht - Leser und Upload nach
 * Oracle ({@link OracleRasterTerrainDAO#importToOracle}) arbeiten auf echten Dateien.
 */
public final class BundledRaster {

    private static File file;

    private BundledRaster() {
        // Utility-Klasse
    }

    /**
     * Liefert das Beispielraster als lesbare Datei (Datei-I/O - nicht auf dem EDT aufrufen).
     *
     * @throws RasterTerrainException wenn die Ressource fehlt oder nicht entpackt werden kann
     */
    public static synchronized File asFile() throws RasterTerrainException {
        if (file != null && file.isFile()) {
            return file;
        }
        String name = TerrainDevConfig.DEFAULT_TIFF_RESOURCE;
        URL url = BundledRaster.class.getResource(name);
        if (url == null) {
            throw new RasterTerrainException("Mitgeliefertes Raster fehlt im Programm: " + name
                    + " (Projekt mit \"Clean and Build\" neu bauen)");
        }
        try {
            file = "file".equals(url.getProtocol()) ? new File(url.toURI()) : extract(url, name);
            return file;
        } catch (IOException | URISyntaxException e) {
            throw new RasterTerrainException("Mitgeliefertes Raster konnte nicht bereitgestellt werden: " + name, e);
        }
    }

    private static File extract(URL url, String name) throws IOException {
        Path dir = Files.createTempDirectory("GeoTiffStudio_");
        dir.toFile().deleteOnExit();
        Path target = dir.resolve(name);
        target.toFile().deleteOnExit();
        try (InputStream in = url.openStream()) {
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target.toFile();
    }
}
