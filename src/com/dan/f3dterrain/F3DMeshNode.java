package com.dan.f3dterrain;

/**
 * Ergebnis von {@link TerrainMeshBuilder#build}: ein reguläres Grid-Mesh
 * (aus einem Höhenraster abgeleitet), als flache Vertex-/Index-Arrays für
 * den {@link F3DRenderer}.
 * <p>
 * Modell-Koordinatensystem: X/Y in Pixel-Grid-Einheiten des (downgesampelten)
 * Meshes (nicht Geo-Koordinaten - das ist bewusst so gehalten, damit
 * {@link F3DViewMatrix} unabhängig von CRS/Auflösung arbeitet). X wächst nach
 * Osten, Y nach Norden - die Grid-Zeile {@code gy} zählt dagegen wie im Raster
 * von Norden nach Süden. Z ist die (geclampte, ggf. exaggerierte) Höhe.
 */
public final class F3DMeshNode {

    private final int gridWidth;   // Anzahl Vertices in X-Richtung
    private final int gridHeight;  // Anzahl Vertices in Y-Richtung

    private final float[] vertexX;
    private final float[] vertexY;
    private final float[] vertexZ;

    /** Rohhöhe (VOR Clamping/Exaggeration) je Vertex - für Colorizer, damit Farbe auf echten Werten basiert. */
    private final float[] vertexRawElevation;

    /** Flach: je Dreieck 3 Indizes in die vertex*-Arrays. Länge = 3 * Dreiecksanzahl. */
    private final int[] triangleIndices;

    public F3DMeshNode(int gridWidth, int gridHeight,
                        float[] vertexX, float[] vertexY, float[] vertexZ,
                        float[] vertexRawElevation, int[] triangleIndices) {
        this.gridWidth = gridWidth;
        this.gridHeight = gridHeight;
        this.vertexX = vertexX;
        this.vertexY = vertexY;
        this.vertexZ = vertexZ;
        this.vertexRawElevation = vertexRawElevation;
        this.triangleIndices = triangleIndices;
    }

    public int getGridWidth() {
        return gridWidth;
    }

    public int getGridHeight() {
        return gridHeight;
    }

    public int getVertexCount() {
        return vertexX.length;
    }

    public int getTriangleCount() {
        return triangleIndices.length / 3;
    }

    public float getX(int vertexIndex) {
        return vertexX[vertexIndex];
    }

    public float getY(int vertexIndex) {
        return vertexY[vertexIndex];
    }

    public float getZ(int vertexIndex) {
        return vertexZ[vertexIndex];
    }

    public float getRawElevation(int vertexIndex) {
        return vertexRawElevation[vertexIndex];
    }

    /** Liefert die drei Vertex-Indizes von Dreieck {@code triangleIndex} (0-basiert). */
    public void getTriangleVertices(int triangleIndex, int[] outIndices3) {
        int base = triangleIndex * 3;
        outIndices3[0] = triangleIndices[base];
        outIndices3[1] = triangleIndices[base + 1];
        outIndices3[2] = triangleIndices[base + 2];
    }

    /** Bequemlichkeits-Zugriff: Vertex-Index im Grid an Position (gx, gy). */
    public int gridIndex(int gx, int gy) {
        return gy * gridWidth + gx;
    }

    @Override
    public String toString() {
        return "F3DMeshNode{" +
                "grid=" + gridWidth + "x" + gridHeight +
                ", vertices=" + getVertexCount() +
                ", triangles=" + getTriangleCount() +
                '}';
    }
}
