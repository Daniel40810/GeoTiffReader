package com.dan.f3dterrain;

import com.dan.raster.RasterDTO;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;

/**
 * Baut aus einem {@link RasterDTO} ein Dreiecksnetz ({@link F3DMeshNode}) in
 * echten Proportionen: Breite, Tiefe und Höhe haben denselben Maßstab, sobald
 * die Überhöhung 1 ist. Grundlage ist das Bodenmaß aus {@link RasterLocation},
 * auch für gedrehte Raster und für Raster in Länge und Breite.
 * <p>
 * Große Raster werden auf höchstens {@link #DEFAULT_VERTEX_BUDGET} Ecken
 * ausgedünnt, verteilt nach den Seitenlängen am Boden. Zellen ohne Daten
 * ({@code NaN}) bleiben leer: Dreiecke mit einer solchen Ecke entstehen nicht,
 * das Gelände hat dort ein Loch.
 * <p>
 * Die Höhe jeder Ecke wird auf die {@link ElevationClipRange} begrenzt, damit
 * einzelne Ausreißer nicht als Nadeln herausragen. Die Farbgebung benutzt
 * dieselben Grenzen.
 */
public final class TerrainMeshBuilder {

    /** Höchstzahl der Ecken, wenn der Aufrufer nichts anderes verlangt. */
    public static final int DEFAULT_VERTEX_BUDGET = 400 * 400;

    /** Länge der längeren Seite im Modell. Der Zahlenwert ist frei gewählt und begrenzt nur die Rundungsfehler. */
    static final float MODEL_SIZE = 256f;

    private TerrainMeshBuilder() { }

    /** Netz mit der Überhöhung, die zum Gelände passt ({@link Exaggeration#suggest}). */
    public static F3DMeshNode build(RasterDTO raster, ElevationClipRange clipRange) {
        return build(raster, clipRange, Exaggeration.suggest(raster, clipRange));
    }

    public static F3DMeshNode build(RasterDTO raster, ElevationClipRange clipRange, float exaggeration) {
        return build(raster, clipRange, DEFAULT_VERTEX_BUDGET, exaggeration);
    }

    /**
     * @param clipRange    Grenzen der dargestellten Höhen
     * @param vertexBudget Höchstzahl der Ecken; ein kleineres Raster wird Zelle für Zelle übernommen
     * @param exaggeration 1 = maßstäblich, 3 = Höhen dreifach überhöht
     */
    public static F3DMeshNode build(RasterDTO raster, ElevationClipRange clipRange, int vertexBudget, float exaggeration) {
        if (vertexBudget < 4) {
            throw new IllegalArgumentException("vertexBudget muss mindestens 4 sein");
        }
        int rasterWidth = raster.getWidth();
        int rasterHeight = raster.getHeight();
        RasterMetadataDTO meta = raster.getMetadata();
        RasterLocation place = meta.getLocation();
        int[] grid = gridSize(rasterWidth, rasterHeight, place.getGroundWidth() / place.getGroundHeight(), vertexBudget);
        int gridWidth = grid[0];
        int gridHeight = grid[1];

        double scale = MODEL_SIZE / Math.max(place.getGroundWidth(), place.getGroundHeight());
        double xCol = place.getEastPerColumn() * scale;
        double xRow = place.getEastPerRow() * scale;
        double yCol = place.getNorthPerColumn() * scale;
        double yRow = place.getNorthPerRow() * scale;
        double zScale = metresPerValue(meta) * scale * exaggeration;

        float[] vertexX = new float[gridWidth * gridHeight];
        float[] vertexY = new float[gridWidth * gridHeight];
        float[] vertexZ = new float[gridWidth * gridHeight];
        float[] vertexRaw = new float[gridWidth * gridHeight];

        for (int gy = 0; gy < gridHeight; gy++) {
            int srcY = (int) ((long) gy * (rasterHeight - 1) / Math.max(1, gridHeight - 1));
            double row = srcY + 0.5 - rasterHeight / 2.0;
            for (int gx = 0; gx < gridWidth; gx++) {
                int srcX = (int) ((long) gx * (rasterWidth - 1) / Math.max(1, gridWidth - 1));
                double col = srcX + 0.5 - rasterWidth / 2.0;
                float value = raster.getElevation(srcX, srcY);
                int v = gy * gridWidth + gx;
                vertexX[v] = (float) (col * xCol + row * xRow);
                vertexY[v] = (float) (col * yCol + row * yRow);
                vertexZ[v] = Float.isNaN(value) ? Float.NaN : (float) ((clipRange.clamp(value) - clipRange.getClipMin()) * zScale);
                vertexRaw[v] = value;
            }
        }

        // Zwei Dreiecke je Masche, gegen den Uhrzeigersinn: Die Normale zeigt nach oben
        int quadsX = gridWidth - 1;
        int quadsY = gridHeight - 1;
        int[] triangles = new int[quadsX * quadsY * 2 * 3];
        int t = 0;
        for (int gy = 0; gy < quadsY; gy++) {
            for (int gx = 0; gx < quadsX; gx++) {
                int i00 = gy * gridWidth + gx;
                int i10 = i00 + 1;
                int i01 = i00 + gridWidth;
                int i11 = i01 + 1;
                boolean nw = !Float.isNaN(vertexZ[i00]);
                boolean ne = !Float.isNaN(vertexZ[i10]);
                boolean sw = !Float.isNaN(vertexZ[i01]);
                boolean se = !Float.isNaN(vertexZ[i11]);
                if (nw && sw && ne) {
                    triangles[t++] = i00;
                    triangles[t++] = i01;
                    triangles[t++] = i10;
                }
                if (ne && sw && se) {
                    triangles[t++] = i10;
                    triangles[t++] = i01;
                    triangles[t++] = i11;
                }
            }
        }
        return new F3DMeshNode(gridWidth, gridHeight, vertexX, vertexY, vertexZ, vertexRaw,
                t == triangles.length ? triangles : java.util.Arrays.copyOf(triangles, t), scale, exaggeration,
                Exaggeration.hasScale(raster, clipRange));
    }

    /** Meter je Wert; Werte ohne Längeneinheit (Prozent, Grad Celsius) werden wie Meter gezeichnet. */
    static double metresPerValue(RasterMetadataDTO meta) {
        double m = meta.getMetresPerValue();
        return Double.isNaN(m) ? 1 : m;
    }

    /** Ecken in Breite und Höhe: etwa quadratische Maschen am Boden, nie mehr als Zellen da sind. */
    static int[] gridSize(int width, int height, double aspect, int budget) {
        if ((long) width * height <= budget) {
            return new int[] {width, height};
        }
        double w = Math.min(width, Math.sqrt(budget * aspect));
        double h = Math.min(height, budget / w);
        w = Math.min(width, budget / h);
        return new int[] {Math.max(2, (int) w), Math.max(2, (int) h)};
    }
}
