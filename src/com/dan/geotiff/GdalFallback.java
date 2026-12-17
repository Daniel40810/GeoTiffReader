package com.dan.geotiff;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Wandelt Dateien mit nicht eingebauter Kompression (LERC, WebP, JPEG 2000 …)
 * über ein installiertes GDAL in ein schlichtes TIFF um. Ohne GDAL arbeitet
 * das Programm uneingeschränkt weiter, nur diese seltenen Dateien bleiben zu.
 * <p>
 * Gesucht wird in dieser Reihenfolge: Systemeigenschaft {@code geotiff.gdal}
 * (Ordner), Suchpfad, {@code Program Files\GDAL}, QGIS, OSGeo4W.
 */
public final class GdalFallback {

    /** Variablen, die auf eine bestimmte Installation zeigen und eine andere stören würden. */
    private static final String[] BOUND = {"GDAL_DRIVER_PATH", "GDAL_DATA", "PROJ_LIB", "PROJ_DATA"};

    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    private GdalFallback() { }

    /** Alle gefundenen {@code gdal_translate}, das bevorzugte zuerst. */
    public static List<Path> installations() {
        Set<Path> dirs = new LinkedHashSet<>();
        add(dirs, System.getProperty("geotiff.gdal"));
        String path = System.getenv("PATH");
        if (path != null) {
            for (String p : path.split(java.util.regex.Pattern.quote(File.pathSeparator))) {
                add(dirs, p);
            }
        }
        if (WINDOWS) {
            for (String v : new String[] {"ProgramFiles", "ProgramW6432"}) {
                String root = System.getenv(v);
                if (root != null) {
                    add(dirs, root + "\\GDAL");
                    qgis(dirs, root);
                }
            }
            add(dirs, "C:\\OSGeo4W\\bin");
            add(dirs, "C:\\OSGeo4W64\\bin");
        }
        List<Path> out = new ArrayList<>();
        for (Path d : dirs) {
            Path exe = d.resolve(WINDOWS ? "gdal_translate.exe" : "gdal_translate");
            if (Files.isRegularFile(exe)) {
                out.add(exe);
            }
        }
        return out;
    }

    private static void add(Set<Path> dirs, String dir) {
        if (dir != null && !dir.isBlank()) {
            try {
                dirs.add(Path.of(dir.trim().replace("\"", "")).toAbsolutePath().normalize());
            } catch (java.nio.file.InvalidPathException ex) {
                // unbrauchbarer Eintrag im Suchpfad
            }
        }
    }

    private static void qgis(Set<Path> dirs, String root) {
        List<Path> found = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(Path.of(root), "QGIS*")) {
            ds.forEach(found::add);
        } catch (IOException | java.nio.file.InvalidPathException ex) {
            return;
        }
        found.sort(Comparator.comparing(Path::toString).reversed());
        for (Path p : found) {
            dirs.add(p.resolve("bin"));
        }
    }

    /**
     * Wandelt eine Datei um.
     *
     * @return das unkomprimierte TIFF in einem eigenen Temp-Ordner; der Aufrufer löscht es mit {@link #discard}
     * @throws GeoTiffException wenn kein GDAL da ist oder keines die Datei lesen kann
     */
    static Path convert(Path file, String compression) throws IOException {
        List<Path> tools = installations();
        if (tools.isEmpty()) {
            throw GeoTiffException.unsupported("Die Kompression " + compression + " ist nicht eingebaut. Mit installiertem GDAL oder "
                    + "QGIS liest das Programm solche Dateien darüber. Andernfalls speichere die Datei mit Deflate, LZW oder ZSTD neu.");
        }
        Path dir = Files.createTempDirectory("GeoTiffStudio_");
        Path target = dir.resolve("umgewandelt.tif");
        String reason = "";
        boolean done = false;
        try {
            for (Path tool : tools) {
                reason = run(tool, file, target, dir.resolve("meldung.txt"));
                if (reason == null) {
                    done = true;
                    return target;
                }
            }
        } finally {
            if (!done) {
                discard(target);
            }
        }
        throw GeoTiffException.unsupported("Die Kompression " + compression + " ist nicht eingebaut, und auch GDAL kann die Datei nicht "
                + "lesen: " + reason);
    }

    /** Startet ein {@code gdal_translate}; {@code null} bei Erfolg, sonst der Grund. */
    private static String run(Path tool, Path file, Path target, Path log) throws IOException {
        List<String> cmd = new ArrayList<>(Arrays.asList(tool.toString(), "-q", "-of", "GTiff", "-co", "COMPRESS=NONE",
                "-co", "BIGTIFF=IF_SAFER", "--config", "GDAL_TIFF_INTERNAL_MASK", "YES", "--config", "GDAL_PAM_ENABLED", "NO",
                file.toAbsolutePath().toString(), target.toString()));
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(log.toFile());
        Map<String, String> env = pb.environment();
        for (String name : BOUND) {
            env.keySet().removeIf(k -> k.equalsIgnoreCase(name));
        }
        Path bin = tool.getParent();
        String key = env.keySet().stream().filter(k -> k.equalsIgnoreCase("PATH")).findFirst().orElse("PATH");
        env.put(key, bin + File.pathSeparator + env.getOrDefault(key, ""));
        if (Files.isDirectory(bin.resolve("gdal-data"))) {
            env.put("GDAL_DATA", bin.resolve("gdal-data").toString());
        }
        Process p;
        try {
            p = pb.start();
        } catch (IOException ex) {
            return ex.getMessage();
        }
        try {
            int code = p.waitFor();
            if (code == 0 && Files.isRegularFile(target)) {
                return null;
            }
            String text = new String(Files.readAllBytes(log), StandardCharsets.UTF_8).trim();
            return text.isEmpty() ? "Fehlernummer " + code : text.lines().reduce((a, b) -> b).orElse(text);
        } catch (InterruptedException ex) {
            p.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new GeoTiffException("Das Umwandeln über GDAL wurde abgebrochen", ex);
        }
    }

    /** Löscht eine umgewandelte Datei samt ihrem Temp-Ordner. */
    static void discard(Path target) {
        Path dir = target.getParent();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path p : ds) {
                Files.deleteIfExists(p);
            }
        } catch (IOException ex) {
            target.toFile().deleteOnExit();
        }
        try {
            Files.deleteIfExists(dir);
        } catch (IOException ex) {
            dir.toFile().deleteOnExit();
        }
    }
}
