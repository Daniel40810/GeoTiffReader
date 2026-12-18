package com.dan.raster;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BooleanSupplier;

import com.dan.crs.Crs;
import com.dan.crs.CrsRegistry;
import com.dan.crs.CrsTransform;
import com.dan.geotiff.GeoTiffException;
import com.dan.geotiff.GeoTiffWriter;

/**
 * Höhenlinien als GeoJSON: jede Linie ein Feature mit ihrer Höhe und der
 * Angabe, ob sie eine Zähllinie ist. Wie bei {@code gdal_contour} entstehen
 * die Linien aus allen Zellen; nur sehr große Raster werden dafür gleichmäßig
 * ausgedünnt.
 * <p>
 * Nach RFC 7946 stehen die Koordinaten in Länge und Breite (WGS 84). Auf Wunsch
 * bleiben sie im System des Rasters; dann nennt die Datei es im Feld
 * {@code crs}, wie GDAL und QGIS es verstehen.
 */
public final class ContourExport {

    /** Bis zu so vielen Zellen wird jede einzelne genommen. */
    public static final int FULL_CELLS = 32 << 20;

    /**
     * @param lines    geschriebene Linien
     * @param points   Punkte aller Linien
     * @param thinning jede wievielte Zelle genommen wurde; 1 = alle
     */
    public record Result(int lines, long points, int thinning) { }

    private ContourExport() { }

    /**
     * Schreibt die Linien.
     *
     * @param step  Abstand der Linien in Einheiten der Werte
     * @param every jede wievielte ist eine Zähllinie
     * @param wgs84 {@code true}: Länge und Breite nach RFC 7946; sonst im System des Rasters
     * @return {@code null}, wenn abgebrochen
     */
    public static Result write(Raster raster, double step, int every, Path target, boolean wgs84, BooleanSupplier cancelled) throws IOException {
        RasterLocation place = raster.getMetadata().getLocation();
        if (wgs84 && !place.isConvertible()) {
            throw new GeoTiffException("Das Raster nennt kein Koordinatensystem, das sich in Länge und Breite umrechnen lässt");
        }
        RasterGrid grid = grid(raster, cancelled);
        if (grid == null || cancelled.getAsBoolean()) {
            return null;
        }
        CrsTransform toWgs84 = wgs84 ? place.to(CrsRegistry.wgs84()) : null;
        Crs crs = place.getCrs();
        int digits = wgs84 ? 8 : decimals(place);
        Path part = target.resolveSibling(target.getFileName() + ".part");
        int[] lines = {0};
        long[] points = {0};
        try (BufferedWriter out = Files.newBufferedWriter(part, StandardCharsets.UTF_8)) {
            out.write("{\n\"type\": \"FeatureCollection\",\n\"name\": \"" + GeoJson.escape(raster.getMetadata().getSourceName()) + "\",\n");
            if (!wgs84 && crs != null && crs.getCode() > 0) {
                out.write("\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:EPSG::" + crs.getCode() + "\" } },\n");
            }
            out.write("\"features\": [\n");
            IOException[] failed = {null};
            Contours.trace(grid, raster.getWidth(), raster.getHeight(), step, (level, xy, n, closed) -> {
                if (failed[0] != null) {
                    return;
                }
                try {
                    out.write(lines[0] > 0 ? ",\n" : "");
                    out.write("{ \"type\": \"Feature\", \"properties\": { \"hoehe\": ");
                    out.write(GeoJson.number(level * step, 6));
                    out.write(", \"zaehllinie\": " + (level % every == 0) + " }, \"geometry\": { \"type\": \"LineString\", \"coordinates\": [ ");
                    for (int i = 0; i < n; i++) {
                        double[] m = place.toMap(xy[2 * i], xy[2 * i + 1]);
                        if (toWgs84 != null) {
                            m = toWgs84.apply(m[0], m[1]);
                        }
                        out.write(i > 0 ? ", [" : "[");
                        out.write(GeoJson.number(m[0], digits));
                        out.write(", ");
                        out.write(GeoJson.number(m[1], digits));
                        out.write("]");
                    }
                    out.write(" ] } }");
                    lines[0]++;
                    points[0] += n;
                } catch (IOException ex) {
                    failed[0] = ex;
                }
            });
            if (failed[0] != null) {
                throw failed[0];
            }
            out.write("\n]\n}\n");
        } catch (IOException | RuntimeException | Error ex) {
            Files.deleteIfExists(part);
            throw ex;
        }
        if (cancelled.getAsBoolean()) {
            Files.deleteIfExists(part);
            return null;
        }
        GeoTiffWriter.replace(part, target);
        return new Result(lines[0], points[0], (int) Math.round(Math.max(grid.stepX(), grid.stepY())));
    }

    /** Je wie viele Zellen in jeder Richtung zu einem Punkt gemittelt werden; 1 = alle Zellen. */
    public static int thinning(int w, int h) {
        int k = 1;
        while ((long) ((w + k - 1) / k) * ((h + k - 1) / k) > FULL_CELLS) {
            k++;
        }
        return k;
    }

    /**
     * Alle Zellen, solange es nicht zu viele sind; sonst gleichmäßig ausgedünnt: je {@code k × k} Zellen gemittelt, mit dem
     * kleinsten {@code k}, bei dem es höchstens {@link #FULL_CELLS} Punkte werden. Leere Zellen zählen nicht mit.
     */
    private static RasterGrid grid(Raster raster, BooleanSupplier cancelled) throws IOException {
        int w = raster.getWidth();
        int h = raster.getHeight();
        int k = thinning(w, h);
        int nx = (w + k - 1) / k;
        int ny = (h + k - 1) / k;
        float[] v = new float[nx * ny];
        int step = Math.max(1, Math.min(h, (4 << 20) / w / k)) * k;
        float[] rows = new float[step * w];
        double[] sum = new double[nx];
        int[] count = new int[nx];
        for (int y = 0; y < h; y += step) {
            if (cancelled.getAsBoolean()) {
                return null;
            }
            int n = Math.min(step, h - y);
            raster.readUpright(0, y, w, n, rows);
            if (k == 1) {
                System.arraycopy(rows, 0, v, y * w, n * w);
                continue;
            }
            for (int r0 = 0; r0 < n; r0 += k) {
                java.util.Arrays.fill(sum, 0);
                java.util.Arrays.fill(count, 0);
                for (int r = r0; r < Math.min(n, r0 + k); r++) {
                    for (int c = 0; c < w; c++) {
                        float f = rows[r * w + c];
                        if (f == f) {
                            sum[c / k] += f;
                            count[c / k]++;
                        }
                    }
                }
                int line = (y + r0) / k;
                for (int i = 0; i < nx; i++) {
                    v[line * nx + i] = count[i] == 0 ? Float.NaN : (float) (sum[i] / count[i]);
                }
            }
        }
        // Jeder Punkt liegt in der Mitte seines Blocks, auch am Rand, wo der Block schmaler ist
        double[] cols = new double[nx];
        double[] lines = new double[ny];
        for (int i = 0; i < nx; i++) {
            cols[i] = i * k + Math.min(k, w - i * k) / 2.0;
        }
        for (int j = 0; j < ny; j++) {
            lines[j] = j * k + Math.min(k, h - j * k) / 2.0;
        }
        return new RasterGrid(cols, lines, v, k, k);
    }

    /** Nachkommastellen, die ein Hundertstel einer Zelle auflösen, mindestens Millimeter bei Metern. */
    private static int decimals(RasterLocation place) {
        double[] a = place.toMap(0, 0);
        double[] b = place.toMap(1, 1);
        double cell = Math.max(1e-12, Math.min(Math.abs(b[0] - a[0]), Math.abs(b[1] - a[1])));
        return Math.max(3, Math.min(12, (int) Math.ceil(-Math.log10(cell / 100))));
    }
}
