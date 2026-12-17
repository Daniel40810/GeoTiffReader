package com.dan.f3dterrain;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;

/**
 * Baut aus einem {@link Raster} ein Dreiecksnetz ({@link F3DMeshNode}) in
 * echten Proportionen: Breite, Tiefe und Höhe haben denselben Maßstab, sobald
 * die Überhöhung 1 ist. Grundlage ist das Bodenmaß aus {@link RasterLocation},
 * auch für gedrehte Raster und für Raster in Länge und Breite.
 * <p>
 * Das Netz besteht aus einem Gitter über das ganze Raster und auf Wunsch einem
 * feineren über den Ausschnitt, der gerade zu sehen ist. Zellen ohne Daten
 * ({@code NaN}) bleiben leer: Dreiecke mit einer solchen Ecke entstehen nicht,
 * das Gelände hat dort ein Loch.
 */
public final class TerrainMeshBuilder {

    /** Höchstzahl der Ecken des Gitters über das ganze Raster. */
    public static final int DEFAULT_VERTEX_BUDGET = 400 * 400;

    /** Länge der längeren Seite im Modell. Der Zahlenwert ist frei gewählt und begrenzt nur die Rundungsfehler. */
    static final float MODEL_SIZE = 256f;

    private TerrainMeshBuilder() { }

    /** Netz mit der Überhöhung, die zum Gelände passt ({@link Exaggeration#suggest}). */
    public static F3DMeshNode build(Raster raster, ElevationClipRange clipRange) throws IOException {
        return build(raster, clipRange, Exaggeration.suggest(raster, clipRange));
    }

    /** Netz über das ganze Raster. */
    public static F3DMeshNode build(Raster raster, ElevationClipRange clipRange, float exaggeration) throws IOException {
        return build(raster, clipRange, exaggeration, raster.overview(DEFAULT_VERTEX_BUDGET), null);
    }

    /**
     * @param clipRange    Grenzen der dargestellten Höhen
     * @param exaggeration 1 = maßstäblich, 3 = Höhen dreifach überhöht
     * @param base         Gitter über das ganze Raster
     * @param detail       feineres Gitter eines Ausschnitts oder {@code null}
     */
    static F3DMeshNode build(Raster raster, ElevationClipRange clipRange, float exaggeration, RasterGrid base, RasterGrid detail) {
        RasterMetadataDTO meta = raster.getMetadata();
        RasterLocation place = meta.getLocation();
        double scale = modelScale(place);
        double zScale = metresPerValue(meta) * scale * exaggeration;
        int nb = base.values().length;
        int nd = detail == null ? 0 : detail.values().length;
        Parts p = new Parts(nb + nd, 6 * (quads(base) + (detail == null ? 0 : quads(detail))));
        vertices(p, 0, base, place, scale, clipRange, zScale);
        if (detail == null) {
            for (int j = 0; j + 1 < base.height(); j++) {
                row(p, 0, base.width(), j, 0, base.width() - 1);
            }
        } else {
            vertices(p, nb, detail, place, scale, clipRange, zScale);
            for (int j = 0; j + 1 < detail.height(); j++) {
                row(p, nb, detail.width(), j, 0, detail.width() - 1);
            }
            around(p, base, detail);
        }
        RasterGrid finest = detail == null ? base : detail;
        return new F3DMeshNode(base.width(), base.height(), p.x, p.y, p.z, p.raw, p.triangles == p.index.length ? p.index : Arrays.copyOf(p.index, p.triangles),
                scale, exaggeration, Exaggeration.hasScale(raster, clipRange), clipRange.getClipMin(), zScale, finest.stepX(), finest.stepY());
    }

    /** Ecken und Dreiecke im Aufbau. */
    private static final class Parts {
        private float[] x;
        private float[] y;
        private float[] z;
        private float[] raw;
        private int[] index;
        private int triangles;

        Parts(int vertices, int indices) {
            x = new float[vertices];
            y = new float[vertices];
            z = new float[vertices];
            raw = new float[vertices];
            index = new int[indices];
        }

        void triangle(int a, int b, int c) {
            if (triangles + 3 > index.length) {
                index = Arrays.copyOf(index, index.length + 4096);
            }
            index[triangles++] = a;
            index[triangles++] = b;
            index[triangles++] = c;
        }
    }

    private static int quads(RasterGrid g) {
        return (g.width() - 1) * (g.height() - 1);
    }

    /** Modelleinheiten je Meter am Boden. */
    static double modelScale(RasterLocation place) {
        return MODEL_SIZE / Math.max(place.getGroundWidth(), place.getGroundHeight());
    }

    private static void vertices(Parts p, int at, RasterGrid g, RasterLocation place, double scale, ElevationClipRange clip, double zScale) {
        double xCol = place.getEastPerColumn() * scale;
        double xRow = place.getEastPerRow() * scale;
        double yCol = place.getNorthPerColumn() * scale;
        double yRow = place.getNorthPerRow() * scale;
        double[] cols = g.cols();
        double[] rows = g.rows();
        float[] values = g.values();
        IntStream.range(0, rows.length).parallel().forEach(j -> {
            double row = rows[j] - place.getHeight() / 2.0;
            for (int i = 0; i < cols.length; i++) {
                double col = cols[i] - place.getWidth() / 2.0;
                float value = values[j * cols.length + i];
                int v = at + j * cols.length + i;
                p.x[v] = (float) (col * xCol + row * xRow);
                p.y[v] = (float) (col * yCol + row * yRow);
                p.z[v] = Float.isNaN(value) ? Float.NaN : (float) ((clip.clampHeight(value) - clip.getClipMin()) * zScale);
                p.raw[v] = value;
            }
        });
    }

    /** Die Maschen einer Gitterzeile von Spalte {@code from} bis vor {@code to}, je zwei Dreiecke gegen den Uhrzeigersinn: Die Normale zeigt nach oben. */
    private static void row(Parts p, int at, int w, int j, int from, int to) {
        for (int i = from; i < to; i++) {
            int i00 = at + j * w + i;
            int i10 = i00 + 1;
            int i01 = i00 + w;
            int i11 = i01 + 1;
            if (Float.isNaN(p.z[i10]) || Float.isNaN(p.z[i01])) {
                continue;
            }
            if (!Float.isNaN(p.z[i00])) {
                p.triangle(i00, i01, i10);
            }
            if (!Float.isNaN(p.z[i11])) {
                p.triangle(i10, i01, i11);
            }
        }
    }

    // ------------------------------------------------------------------ Naht zwischen grobem und feinem Gitter

    /**
     * Das grobe Gitter rund um den feinen Ausschnitt. Maschen, die über dessen Rand ragen, werden zurechtgeschnitten,
     * sonst stächen sie durch das feine Gelände.
     */
    private static void around(Parts p, RasterGrid g, RasterGrid hole) {
        int w = g.width();
        double left = hole.cols()[0];
        double right = hole.cols()[hole.width() - 1];
        double top = hole.rows()[0];
        double bottom = hole.rows()[hole.height() - 1];
        List<float[]> cut = new ArrayList<>();
        for (int j = 0; j + 1 < g.height(); j++) {
            double r0 = g.rows()[j];
            double r1 = g.rows()[j + 1];
            if (r1 <= top || r0 >= bottom) {
                row(p, 0, w, j, 0, w - 1);
                continue;
            }
            for (int i = 0; i + 1 < w; i++) {
                double c0 = g.cols()[i];
                double c1 = g.cols()[i + 1];
                if (c1 <= left || c0 >= right) {
                    row(p, 0, w, j, i, i + 1);
                    continue;
                }
                // Der Ausschnitt in Anteilen dieser Masche; übrig bleiben bis zu vier Rechtecke ringsum
                float u0 = (float) Math.max(0, (left - c0) / (c1 - c0));
                float u1 = (float) Math.min(1, (right - c0) / (c1 - c0));
                float v0 = (float) Math.max(0, (top - r0) / (r1 - r0));
                float v1 = (float) Math.min(1, (bottom - r0) / (r1 - r0));
                int at = j * w + i;
                cut(p, at, w, 0, 1, 0, v0, cut);
                cut(p, at, w, 0, 1, v1, 1, cut);
                cut(p, at, w, 0, u0, v0, v1, cut);
                cut(p, at, w, u1, 1, v0, v1, cut);
            }
        }
        int n = p.x.length;
        int all = n + cut.size();
        p.x = Arrays.copyOf(p.x, all);
        p.y = Arrays.copyOf(p.y, all);
        p.z = Arrays.copyOf(p.z, all);
        p.raw = Arrays.copyOf(p.raw, all);
        for (int i = 0; i < cut.size(); i++) {
            float[] v = cut.get(i);
            p.x[n + i] = v[0];
            p.y[n + i] = v[1];
            p.z[n + i] = v[2];
            p.raw[n + i] = v[3];
            if (i % 4 == 0) {
                p.triangle(n + i, n + i + 2, n + i + 1);
                p.triangle(n + i + 1, n + i + 2, n + i + 3);
            }
        }
    }

    /** Ein Rechteck aus einer Masche, {@code u} nach rechts und {@code v} nach unten von 0 bis 1; an Datenlücken entfällt es. */
    private static void cut(Parts p, int at, int w, float u0, float u1, float v0, float v1, List<float[]> out) {
        if (u1 <= u0 || v1 <= v0 || Float.isNaN(p.z[at] + p.z[at + 1] + p.z[at + w] + p.z[at + w + 1])) {
            return;
        }
        for (int k = 0; k < 4; k++) {
            float u = k % 2 == 0 ? u0 : u1;
            float v = k < 2 ? v0 : v1;
            out.add(new float[] {on(p.x, at, w, u, v), on(p.y, at, w, u, v), on(p.z, at, w, u, v), on(p.raw, at, w, u, v)});
        }
    }

    /** Wert auf den beiden Dreiecken einer Masche. */
    private static float on(float[] f, int at, int w, float u, float v) {
        return u + v <= 1 ? f[at] + u * (f[at + 1] - f[at]) + v * (f[at + w] - f[at])
                : f[at + w + 1] + (1 - u) * (f[at + w] - f[at + w + 1]) + (1 - v) * (f[at + 1] - f[at + w + 1]);
    }

    /** Meter je Wert; Werte ohne Längeneinheit (Prozent, Grad Celsius) werden wie Meter gezeichnet. */
    static double metresPerValue(RasterMetadataDTO meta) {
        double m = meta.getMetresPerValue();
        return Double.isNaN(m) ? 1 : m;
    }
}
