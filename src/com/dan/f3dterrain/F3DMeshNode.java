package com.dan.f3dterrain;

/**
 * Dreiecksnetz des Geländes, das Ergebnis von {@link TerrainMeshBuilder}: ein
 * Gitter über das ganze Raster und dahinter, wenn vorhanden, die Ecken eines
 * feineren Ausschnitts.
 * <p>
 * Modellkoordinaten: X nach Osten, Y nach Norden, Z nach oben, alle im selben
 * Maßstab ({@link #getUnitsPerMetre}). Der Nullpunkt liegt in der Mitte des
 * Rasters. Die Netzzeile {@code gy} zählt wie im Raster von Norden nach Süden.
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
    private final double unitsPerMetre;
    private final float exaggeration;
    private final boolean scaled;
    private final float zeroValue;
    private final double zScale;
    private final double stepX;
    private final double stepY;
    private final float averageZ;
    private final float minZ;
    private final float maxZ;

    F3DMeshNode(int gridWidth, int gridHeight, float[] vertexX, float[] vertexY, float[] vertexZ, float[] vertexRawElevation,
                int[] triangleIndices, double unitsPerMetre, float exaggeration, boolean scaled, float zeroValue, double zScale,
                double stepX, double stepY) {
        this.gridWidth = gridWidth;
        this.gridHeight = gridHeight;
        this.vertexX = vertexX;
        this.vertexY = vertexY;
        this.vertexZ = vertexZ;
        this.vertexRawElevation = vertexRawElevation;
        this.triangleIndices = triangleIndices;
        this.unitsPerMetre = unitsPerMetre;
        this.exaggeration = exaggeration;
        this.scaled = scaled;
        this.zeroValue = zeroValue;
        this.zScale = zScale;
        this.stepX = stepX;
        this.stepY = stepY;
        double sum = 0;
        int n = 0;
        float lo = Float.POSITIVE_INFINITY;
        float hi = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < gridWidth * gridHeight; i++) {
            float z = vertexZ[i];
            if (!Float.isNaN(z)) {
                sum += z;
                n++;
                lo = Math.min(lo, z);
                hi = Math.max(hi, z);
            }
        }
        averageZ = n == 0 ? 0 : (float) (sum / n);
        minZ = n == 0 ? 0 : lo;
        maxZ = n == 0 ? 0 : hi;
    }

    public int getGridWidth() { return gridWidth; }
    public int getGridHeight() { return gridHeight; }
    public int getVertexCount() { return vertexX.length; }
    public int getTriangleCount() { return triangleIndices.length / 3; }
    public float getX(int vertex) { return vertexX[vertex]; }
    public float getY(int vertex) { return vertexY[vertex]; }
    public float getZ(int vertex) { return vertexZ[vertex]; }
    public float getRawElevation(int vertex) { return vertexRawElevation[vertex]; }
    /** Mittlere Höhe im Modell; um sie dreht sich die Ansicht. */
    public float getAverageZ() { return averageZ; }
    public float getMinZ() { return minZ; }
    public float getMaxZ() { return maxZ; }
    /** Modelleinheiten je Meter am Boden. */
    public double getUnitsPerMetre() { return unitsPerMetre; }
    /** Überhöhung, mit der das Netz gebaut ist. */
    public float getExaggeration() { return exaggeration; }

    /** {@code false}: Die Werte sind keine Höhen, oder die Größe der Zellen ist unbekannt; die Überhöhung sagt dann nichts. */
    public boolean isScaled() { return scaled; }

    /** Ecken des Gitters über das ganze Raster; sie stehen vorn. */
    int getBaseCount() { return gridWidth * gridHeight; }

    /** Höhe im Modell zu einem Wert des Rasters. */
    double zOf(double value) { return (value - zeroValue) * zScale; }

    double valueAt(double z) { return zeroValue + z / zScale; }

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

    int[] triangles() { return triangleIndices; }

    /** Ecke an einer Stelle des Netzes. */
    public int gridIndex(int gx, int gy) {
        return gy * gridWidth + gx;
    }

    @Override
    public String toString() {
        return "F3DMeshNode{" + gridWidth + "x" + gridHeight + ", " + getTriangleCount() + " Dreiecke, Überhöhung " + exaggeration + '}';
    }
}
