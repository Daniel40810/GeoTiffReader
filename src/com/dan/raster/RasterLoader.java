package com.dan.raster;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;

import com.dan.geotiff.GeoReference;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.GeoTiffFile;

/**
 * Lädt ein Band einer GeoTIFF-Datei zur Anzeige: Norden nach oben, Skalierung
 * angewandt, Zellen ohne Daten als {@code NaN}. Passt die volle Auflösung
 * nicht in den Speicher, wird die feinste passende Übersicht der Datei
 * genommen.
 */
public final class RasterLoader {

    /** Werte, die Programme als „keine Daten“ schreiben, ohne es in der Datei zu vermerken. */
    private static final double[] SENTINELS = {-9999, -99999, -32768, -32767};

    private RasterLoader() { }

    /**
     * @param band ab 0 gezählt
     * @throws GeoTiffException mit dem Grund, wenn sich die Datei nicht lesen lässt
     */
    public static RasterDTO load(Path path, int band) throws IOException {
        try (GeoTiffFile file = GeoTiffFile.open(path)) {
            return load(file, band);
        }
    }

    public static RasterDTO load(GeoTiffFile file, int band) throws IOException {
        if (band < 0 || band >= file.getBandCount()) {
            throw new GeoTiffException("Die Datei hat nur " + file.getBandCount() + " Bänder");
        }
        int level = level(file);
        int w = file.getWidth(level);
        int h = file.getHeight(level);
        GeoReference geo = file.getGeoReference();
        double[] t = geo.getTransform();
        boolean flipY = t != null && t[5] > 0;
        boolean flipX = t != null && t[1] < 0;
        double scale = file.getMetadata().getScale(band);
        double offset = file.getMetadata().getOffset(band);

        float[][] values = new float[h][w];
        int step = file.rowsPerPass(level);
        float[] buffer = new float[Math.multiplyExact(step, w)];
        for (int y = 0; y < h; y += step) {
            int n = Math.min(step, h - y);
            file.read(level, band, 0, y, w, n, buffer);
            for (int i = 0; i < n; i++) {
                float[] row = values[flipY ? h - 1 - y - i : y + i];
                System.arraycopy(buffer, i * w, row, 0, w);
                if (flipX) {
                    reverse(row);
                }
            }
        }
        Double guessed = file.getNoData() == null && !file.hasMask() ? guessNoData(values) : null;
        if (guessed != null) {
            float g = guessed.floatValue();
            for (float[] row : values) {
                for (int x = 0; x < w; x++) {
                    if (row[x] == g) {
                        row[x] = Float.NaN;
                    }
                }
            }
        }
        float min = Float.POSITIVE_INFINITY;
        float max = Float.NEGATIVE_INFINITY;
        boolean scaled = scale != 1 || offset != 0;
        for (float[] row : values) {
            for (int x = 0; x < w; x++) {
                if (scaled) {
                    row[x] = (float) (row[x] * scale + offset);
                }
                float v = row[x];
                if (v < min && v != Float.NEGATIVE_INFINITY) {
                    min = v;
                }
                if (v > max && v != Float.POSITIVE_INFINITY) {
                    max = v;
                }
            }
        }
        if (min > max) {
            min = 0;
            max = 0;
        }
        double[] e = extent(file);
        RasterMetadataDTO meta = new RasterMetadataDTO(file.getPath().getFileName().toString(), geo.getEpsg(),
                e[0], e[1], e[2], e[3], min, max, w, h, band, bandNames(file), file.getMetadata().getUnit(band), guessed,
                file.getWidth(), file.getHeight());
        return new RasterDTO(values, meta);
    }

    /** Umschließendes Rechteck in Koordinaten der Datei: minX, minY, maxX, maxY. */
    public static double[] extent(GeoTiffFile file) {
        double[] e = {Double.MAX_VALUE, Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < 4; i++) {
            double[] p = file.getGeoReference().toMap((i & 1) * (double) file.getWidth(), (i >> 1) * (double) file.getHeight());
            e[0] = Math.min(e[0], p[0]);
            e[1] = Math.min(e[1], p[1]);
            e[2] = Math.max(e[2], p[0]);
            e[3] = Math.max(e[3], p[1]);
        }
        return e;
    }

    /** Anzeigenamen der Bänder, etwa „Band 1: Rot“. */
    public static String[] bandNames(GeoTiffFile file) {
        String[] out = new String[file.getBandCount()];
        for (int b = 0; b < out.length; b++) {
            String s = file.getMetadata().getDescription(b);
            if (s.isEmpty()) {
                s = file.getBandMeaning(b);
            }
            out[b] = "Band " + (b + 1) + (s.isEmpty() ? "" : ": " + s);
        }
        return out;
    }

    /** Die feinste Stufe, die mit Reserve für Netz und Bild in den freien Speicher passt. */
    private static int level(GeoTiffFile file) throws GeoTiffException {
        Runtime rt = Runtime.getRuntime();
        long free = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory());
        for (int l = 0; l < file.getLevelCount(); l++) {
            // Zellwerte plus die sortierte Kopie für den Wertebereich
            if ((long) file.getWidth(l) * file.getHeight(l) * 9 < free * 0.8) {
                return l;
            }
        }
        throw new GeoTiffException("Das Raster ist mit " + file.getWidth() + " × " + file.getHeight() + " Zellen zu groß für den "
                + "Arbeitsspeicher und enthält keine kleinere Übersicht. In QGIS lassen sich Übersichten (Pyramiden) ergänzen.");
    }

    /**
     * Erkennt einen nicht vermerkten NoData-Wert: Er muss zu den üblichen
     * gehören, der kleinste Wert sein und mit großem Abstand vom Rest liegen.
     */
    public static Double guessNoData(float[][] values) {
        float min = Float.POSITIVE_INFINITY;
        for (float[] row : values) {
            for (float v : row) {
                if (v < min) {
                    min = v;
                }
            }
        }
        float m = min;
        if (!(min <= -1e30f) && Arrays.stream(SENTINELS).noneMatch(s -> (float) s == m)) {
            return null;
        }
        float next = Float.POSITIVE_INFINITY;
        for (float[] row : values) {
            for (float v : row) {
                if (v > min && v < next) {
                    next = v;
                }
            }
        }
        return next != Float.POSITIVE_INFINITY && next - min >= 1000 ? (double) min : null;
    }

    private static void reverse(float[] row) {
        for (int i = 0, j = row.length - 1; i < j; i++, j--) {
            float v = row[i];
            row[i] = row[j];
            row[j] = v;
        }
    }
}
