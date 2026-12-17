package com.dan.f3dterrain;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import com.dan.layer.ElevationClipRange;
import com.dan.layer.SceneFrame;
import com.dan.raster.Raster;
import com.dan.raster.RasterGrid;
import com.dan.raster.RasterLocation;

/**
 * Baut aus einem {@link Raster} ein Dreiecksnetz ({@link F3DMeshNode}) in
 * echten Proportionen: Breite, Tiefe und Höhe haben denselben Maßstab, sobald
 * die Überhöhung 1 ist. Wo die Ecken liegen, bestimmt {@link SceneFrame}.
 * <p>
 * Das Netz besteht aus einem Gitter über das ganze Raster und auf Wunsch einem
 * feineren über den Ausschnitt, der gerade zu sehen ist. Zellen ohne Daten
 * ({@code NaN}) bleiben leer: Dreiecke mit einer solchen Ecke entstehen nicht,
 * das Gelände hat dort ein Loch.
 */
public final class TerrainMeshBuilder {

    /** Höchstzahl der Ecken des Gitters über das ganze Raster. */
    public static final int DEFAULT_VERTEX_BUDGET = 400 * 400;

    /** Maschen je Achse für ein Bild ohne Relief. */
    private static final int PLANE = 48;

    private TerrainMeshBuilder() { }

    /**
     * @param range         Grenzen der dargestellten Werte
     * @param place         Lage der Zellen im Modell
     * @param unitsPerMetre Maßstab der Szene
     * @param heights       Nullpunkt und Überhöhung
     * @param base          Gitter über das ganze Raster
     * @param detail        feineres Gitter eines Ausschnitts oder {@code null}
     * @param skirts        Schürzen am Rand, die feine Ritzen zur Nachbarkachel verdecken
     * @param flat          alle Ecken auf der Höhe 0
     */
    static F3DMeshNode build(Raster raster, ElevationClipRange range, SceneFrame.Placement place, double unitsPerMetre, F3DScene.Heights heights,
                             RasterGrid base, RasterGrid detail, boolean skirts, boolean flat) {
        RasterLocation l = raster.getMetadata().getLocation();
        RasterGrid g = toEdges(base, l);
        RasterGrid fine = detail == null ? null : toEdges(detail, l);
        double metres = ElevationClipRange.metresPerValue(raster.getMetadata());
        double zScale = flat ? 0 : unitsPerMetre * heights.exaggeration();
        int nb = g.values().length;
        int nd = fine == null ? 0 : fine.values().length;
        Parts p = new Parts(nb + nd, 6 * (quads(g) + (fine == null ? 0 : quads(fine))));
        vertices(p, 0, g, place, range, metres, heights.zeroMetres(), zScale);
        if (fine == null) {
            for (int j = 0; j + 1 < g.height(); j++) {
                row(p, 0, g.width(), j, 0, g.width() - 1);
            }
        } else {
            vertices(p, nb, fine, place, range, metres, heights.zeroMetres(), zScale);
            for (int j = 0; j + 1 < fine.height(); j++) {
                row(p, nb, fine.width(), j, 0, fine.width() - 1);
            }
            around(p, g, fine);
        }
        int surface = p.triangles;
        List<Integer> hems = new ArrayList<>();
        if (skirts) {
            double cell = Math.max(l.getCellWidth(), l.getCellHeight()) * zScale;
            skirts(p, 0, g, fine, l, cell * Math.max(g.stepX(), g.stepY()), hems);
            if (fine != null) {
                skirts(p, nb, fine, null, l, cell * Math.max(fine.stepX(), fine.stepY()), hems);
            }
        }
        RasterGrid finest = fine == null ? g : fine;
        return new F3DMeshNode(g.width(), g.height(), p.x, p.y, p.z, p.raw, p.triangles == p.index.length ? p.index : Arrays.copyOf(p.index, p.triangles),
                surface, hems.stream().mapToInt(Integer::intValue).toArray(), finest.stepX(), finest.stepY());
    }

    /** Ein gleichmäßiges Gitter ohne Werte, für ein glattes Bild; fein genug, um auch umgerechnete Ränder rund zu zeigen. */
    static RasterGrid plane(RasterLocation l) {
        int nx = Math.min(PLANE + 1, l.getWidth() + 1);
        int ny = Math.min(PLANE + 1, l.getHeight() + 1);
        double[] cols = new double[Math.max(2, nx)];
        double[] rows = new double[Math.max(2, ny)];
        for (int i = 0; i < cols.length; i++) {
            cols[i] = (double) l.getWidth() * i / (cols.length - 1);
        }
        for (int j = 0; j < rows.length; j++) {
            rows[j] = (double) l.getHeight() * j / (rows.length - 1);
        }
        return new RasterGrid(cols, rows, new float[cols.length * rows.length], (double) l.getWidth() / (cols.length - 1), (double) l.getHeight() / (rows.length - 1));
    }

    /**
     * Rückt die äußersten Ecken an den Rand des Rasters. Ohne das endete das Netz in der Mitte der Randzellen, und
     * zwischen benachbarten Kacheln bliebe ein Spalt.
     */
    private static RasterGrid toEdges(RasterGrid g, RasterLocation l) {
        return new RasterGrid(toEdges(g.cols(), g.stepX(), l.getWidth()), toEdges(g.rows(), g.stepY(), l.getHeight()), g.values(), g.stepX(), g.stepY());
    }

    private static double[] toEdges(double[] at, double step, int limit) {
        if (at.length < 2) {
            return at;
        }
        double[] out = at.clone();
        if (at[0] <= step / 2 + 1e-6) {
            out[0] = 0;
        }
        if (at[at.length - 1] >= limit - step / 2 - 1e-6) {
            out[at.length - 1] = limit;
        }
        return out;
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

    private static void vertices(Parts p, int at, RasterGrid g, SceneFrame.Placement place, ElevationClipRange range, double metres, double zero, double zScale) {
        double[] cols = g.cols();
        double[] rows = g.rows();
        float[] values = g.values();
        IntStream.range(0, rows.length).parallel().forEach(j -> {
            double[] xy = new double[2];
            for (int i = 0; i < cols.length; i++) {
                place.model(cols[i], rows[j], xy);
                float value = values[j * cols.length + i];
                int v = at + j * cols.length + i;
                p.x[v] = (float) xy[0];
                p.y[v] = (float) xy[1];
                // Wo es keine Daten oder keine Koordinate gibt, entsteht ein Loch
                p.z[v] = Double.isFinite(xy[0] + xy[1]) ? (float) ((range.clampHeight(value) * metres - zero) * zScale) : Float.NaN;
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

    // ------------------------------------------------------------------ Schürzen

    /**
     * Hängt an die Kanten des Rasters einen schmalen senkrechten Streifen. Benachbarte Kacheln treffen sich am selben Ort,
     * aber selten in genau derselben Höhe; ohne den Streifen blitzte dort der Hintergrund durch.
     *
     * @param hole  Ausschnitt, dessen Kante ein feineres Gitter übernimmt, oder {@code null}
     * @param depth Länge des Streifens nach unten
     * @param hems  nimmt je unterer Ecke die zugehörige obere auf
     */
    private static void skirts(Parts p, int at, RasterGrid g, RasterGrid hole, RasterLocation l, double depth, List<Integer> hems) {
        int start = p.x.length;
        int before = hems.size();
        int w = g.width();
        int h = g.height();
        double[] cols = g.cols();
        double[] rows = g.rows();
        for (int side = 0; side < 4; side++) {
            boolean level = side < 2;
            double edge = side == 0 ? rows[0] : side == 1 ? rows[h - 1] : side == 2 ? cols[0] : cols[w - 1];
            if (edge != (side % 2 == 0 ? 0 : level ? l.getHeight() : l.getWidth())) {
                continue; // der Ausschnitt reicht dort nicht bis an die Kante
            }
            double from = hole == null ? Double.MAX_VALUE : level ? hole.cols()[0] : hole.rows()[0];
            double to = hole == null ? -Double.MAX_VALUE : level ? hole.cols()[hole.width() - 1] : hole.rows()[hole.height() - 1];
            boolean taken = hole != null && (level ? hole.rows()[side == 0 ? 0 : hole.height() - 1] : hole.cols()[side == 2 ? 0 : hole.width() - 1]) == edge;
            for (int i = 0; i + 1 < (level ? w : h); i++) {
                double a = level ? cols[i] : rows[i];
                double b = level ? cols[i + 1] : rows[i + 1];
                int u = at + (level ? (side == 0 ? 0 : h - 1) * w + i : i * w + (side == 2 ? 0 : w - 1));
                int v = u + (level ? 1 : w);
                if (Float.isNaN(p.z[u] + p.z[v]) || taken && b > from && a < to) {
                    continue;
                }
                int n = start + hems.size() - before;
                hems.add(u);
                hems.add(v);
                p.triangle(u, n, v);
                p.triangle(v, n, n + 1);
            }
        }
        int all = start + hems.size() - before;
        p.x = Arrays.copyOf(p.x, all);
        p.y = Arrays.copyOf(p.y, all);
        p.z = Arrays.copyOf(p.z, all);
        p.raw = Arrays.copyOf(p.raw, all);
        for (int n = start; n < all; n++) {
            int top = hems.get(before + n - start);
            p.x[n] = p.x[top];
            p.y[n] = p.y[top];
            p.z[n] = (float) (p.z[top] - depth);
            p.raw[n] = p.raw[top];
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
}
