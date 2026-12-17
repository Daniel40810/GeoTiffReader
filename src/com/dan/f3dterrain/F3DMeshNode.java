package com.dan.f3dterrain;

/**
 * Dreiecksnetz des Geländes, das Ergebnis von {@link TerrainMeshBuilder}: ein
 * Gitter über das ganze Raster und dahinter, wenn vorhanden, die Ecken eines
 * feineren Ausschnitts.
 * <p>
 * Modellkoordinaten: X nach Osten, Y nach Norden, Z nach oben, im Maß der
 * Szene ({@link SceneFrame}). Die Netzzeile {@code gy} zählt wie im Raster von
 * Norden nach Süden.
 */
public final class F3DMeshNode {

    private final int gridWidth;
    private final int gridHeight;
    private final float[] vertexX;
    private final float[] vertexY;
    private final float[] vertexZ;
    /** Unbegrenzte Werte je Ecke, für die Farbe. */
    private final float[] vertexRawElevation;
    /** Je Dreieck drei Ecken, hintereinander. */
    private final int[] triangleIndices;
    /** So viele Einträge gehören zum Gelände, dahinter folgen Schürzen am Rand. */
    private final int surface;
    /** Zu jeder unteren Ecke der Schürzen die obere; sie stehen in dieser Folge am Ende der Ecken. */
    private final int[] hems;
    private final double stepX;
    private final double stepY;
    private final float averageZ;
    /** Kleinste und größte Koordinaten: x, y, z, x, y, z. */
    private final float[] bounds;

    F3DMeshNode(int gridWidth, int gridHeight, float[] vertexX, float[] vertexY, float[] vertexZ, float[] vertexRawElevation,
                int[] triangleIndices, int surface, int[] hems, double stepX, double stepY) {
        this.gridWidth = gridWidth;
        this.gridHeight = gridHeight;
        this.vertexX = vertexX;
        this.vertexY = vertexY;
        this.vertexZ = vertexZ;
        this.vertexRawElevation = vertexRawElevation;
        this.triangleIndices = triangleIndices;
        this.surface = surface;
        this.hems = hems;
        this.stepX = stepX;
        this.stepY = stepY;
        double sum = 0;
        int n = 0;
        float inf = Float.POSITIVE_INFINITY;
        float[] b = {inf, inf, inf, -inf, -inf, -inf};
        for (int i = 0; i < gridWidth * gridHeight; i++) {
            float z = vertexZ[i];
            if (!Float.isNaN(z)) {
                sum += z;
                n++;
                float[] v = {vertexX[i], vertexY[i], z};
                for (int k = 0; k < 3; k++) {
                    b[k] = Math.min(b[k], v[k]);
                    b[k + 3] = Math.max(b[k + 3], v[k]);
                }
            }
        }
        averageZ = n == 0 ? 0 : (float) (sum / n);
        bounds = n == 0 ? new float[6] : b;
    }

    public int getGridWidth() { return gridWidth; }
    public int getGridHeight() { return gridHeight; }
    public int getVertexCount() { return vertexX.length; }
    /** Dreiecke des Geländes, ohne Schürzen. */
    public int getTriangleCount() { return surface / 3; }
    public float getX(int vertex) { return vertexX[vertex]; }
    public float getY(int vertex) { return vertexY[vertex]; }
    public float getZ(int vertex) { return vertexZ[vertex]; }
    public float getRawElevation(int vertex) { return vertexRawElevation[vertex]; }
    public float getAverageZ() { return averageZ; }
    public float getMinZ() { return bounds[2]; }
    public float getMaxZ() { return bounds[5]; }
    float[] getBounds() { return bounds; }

    /** Ecken des Gitters über das ganze Raster; sie stehen vorn. */
    int getBaseCount() { return gridWidth * gridHeight; }

    /** Zellen des Rasters je Masche, im feinsten Teil des Netzes. */
    public double getStepX() { return stepX; }
    public double getStepY() { return stepY; }

    /** Die Ecken eines Dreiecks, ab 0 gezählt. */
    public void getTriangleVertices(int triangle, int[] outIndices3) {
        int base = triangle * 3;
        outIndices3[0] = triangleIndices[base];
        outIndices3[1] = triangleIndices[base + 1];
        outIndices3[2] = triangleIndices[base + 2];
    }

    /** Alle Dreiecke, auch die der Schürzen. */
    int[] triangles() { return triangleIndices; }

    int[] getHems() { return hems; }

    /** Ecke an einer Stelle des Netzes. */
    public int gridIndex(int gx, int gy) {
        return gy * gridWidth + gx;
    }

    @Override
    public String toString() {
        return "F3DMeshNode{" + gridWidth + "x" + gridHeight + ", " + getTriangleCount() + " Dreiecke}";
    }
}
