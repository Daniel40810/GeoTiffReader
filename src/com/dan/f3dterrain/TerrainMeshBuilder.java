package com.dan.f3dterrain;

import com.dan.raster.RasterDTO;

/**
 * Baut aus einem {@link RasterDTO} ein reguläres Dreiecks-Mesh
 * ({@link F3DMeshNode}) für den {@link F3DRenderer}.
 * <p>
 * Downsampling: Rohraster (z.B. 1366x710) werden auf eine handhabbare
 * Mesh-Auflösung reduziert (Default-Zielgröße: siehe {@link #DEFAULT_TARGET_RESOLUTION}),
 * damit Software-Rendering performant bleibt. Die Farbgebung im
 * {@link F3DColorizer} arbeitet trotzdem mit den rohen Höhenwerten je
 * Vertex (nicht mit downgesampelten Durchschnitten) - siehe
 * {@link F3DMeshNode#getRawElevation(int)}.
 * <p>
 * Zellen ohne Daten ({@code NaN}) bleiben leer: Dreiecke, die eine solche Ecke
 * hätten, entstehen nicht, das Gelände hat dort ein Loch.
 * <p>
 * <b>Wichtig:</b> Die Z-Höhe jedes Vertex wird über die übergebene
 * {@link ElevationClipRange} geclampt, BEVOR die Exaggeration angewendet
 * wird. Das verhindert, dass einzelne Ausreißer-Pixel (siehe Phase 1 -
 * SH_Topo_Slope.tif mit Werten bis 6,5 Mio.) die Geometrie als absurde
 * Nadel dominieren. Die Farbe (im Colorizer) nutzt dieselbe Clip-Range,
 * damit Geometrie und Farbe konsistent bleiben.
 */
public final class TerrainMeshBuilder {

    /** Standard-Zielauflösung des Mesh-Grids (Kanten-Länge). 256 ergibt max. 256x256 Vertices. */
    public static final int DEFAULT_TARGET_RESOLUTION = 256;

    private TerrainMeshBuilder() {
        // Utility-Klasse
    }

    /**
     * Baut ein Mesh mit Standard-Auflösung und ohne Exaggeration (Faktor 1.0).
     */
    public static F3DMeshNode build(RasterDTO raster, ElevationClipRange clipRange) {
        return build(raster, clipRange, DEFAULT_TARGET_RESOLUTION, 1.0f);
    }

    /**
     * Baut ein Mesh aus einem Höhenraster.
     *
     * @param raster           Quelle
     * @param clipRange        Clip-Range für die Z-Höhe (siehe Klassen-Javadoc);
     *                          {@code null} = kein Clamping (Rohwerte 1:1, nicht empfohlen
     *                          bei Rastern mit bekannten Ausreißern)
     * @param targetResolution Ziel-Kantenlänge des Mesh-Grids (z.B. 256 = max. 256x256
     *                          Vertices). Das Raster wird downgesampelt, falls größer;
     *                          bei kleineren Rastern wird 1:1 übernommen (kein Upsampling).
     * @param exaggeration      Multiplikator auf die (geclampte) Höhe, z.B. 3.0 für
     *                          dramatischere Optik bei flachen Geländen. 1.0 = keine Übertreibung.
     * @return das gebaute Mesh
     */
    public static F3DMeshNode build(RasterDTO raster, ElevationClipRange clipRange,
                                     int targetResolution, float exaggeration) {
        if (raster == null) {
            throw new IllegalArgumentException("raster darf nicht null sein");
        }
        if (targetResolution < 2) {
            throw new IllegalArgumentException("targetResolution muss >= 2 sein");
        }

        int rasterWidth = raster.getWidth();
        int rasterHeight = raster.getHeight();

        int gridWidth = Math.min(targetResolution, rasterWidth);
        int gridHeight = Math.min(targetResolution, rasterHeight);

        // Bugfix: Z darf nicht in den rohen Elevation-Einheiten bleiben. X/Y
        // sind Grid-Indizes (0..targetResolution), aber die Elevation kann
        // (siehe SH_Topo_Slope.tif, Ausreißer bis 6,5 Mio.) mehrere
        // Größenordnungen größer sein als die geclampte Range. Ohne
        // Normalisierung projiziert F3DViewMatrix#project() solche Z-Werte
        // (via sin(pitch)) auf Bildschirm-Y-Koordinaten im Millionenbereich -
        // der Software-Rasterizer bekommt dadurch pro Dreieck Bounding-Boxen,
        // die nach dem Clamping die komplette Canvas abdecken, und braucht
        // bei ~targetResolution^2*2 Dreiecken praktisch unendlich lange
        // (App wirkt eingefroren, ohne dass je ein Fehler geworfen wird).
        // Fix: Höhe auf die Clip-Range normalisieren (0..1) und relativ zur
        // Grid-Ausdehnung skalieren, statt absolute Rohwerte zu verwenden.
        float heightScale = ((gridWidth + gridHeight) / 2f) * 0.5f;

        float[] vertexX = new float[gridWidth * gridHeight];
        float[] vertexY = new float[gridWidth * gridHeight];
        float[] vertexZ = new float[gridWidth * gridHeight];
        float[] vertexRaw = new float[gridWidth * gridHeight];

        for (int gy = 0; gy < gridHeight; gy++) {
            // Nearest-Neighbor-Downsampling: Grid-Position -> nächstliegender Roh-Pixel.
            // Bewusst einfach gehalten für Phase 2; bei Bedarf später bilineares
            // Sampling für glattere Meshes nachrüstbar.
            int srcY = (int) ((long) gy * (rasterHeight - 1) / Math.max(1, gridHeight - 1));

            for (int gx = 0; gx < gridWidth; gx++) {
                int srcX = (int) ((long) gx * (rasterWidth - 1) / Math.max(1, gridWidth - 1));

                float rawElevation = raster.getElevation(srcX, srcY);
                // normalizedHeight in [0,1], relativ zur (bereits ausreißer-
                // robusten) Perzentil-Clip-Range - siehe ElevationClipRange.
                float normalizedHeight = Float.isNaN(rawElevation) ? Float.NaN
                        : clipRange != null ? clipRange.normalize(rawElevation) : 0f;

                int vIdx = gy * gridWidth + gx;
                vertexX[vIdx] = gx;
                // Rasterzeile 0 ist der Nordrand. Modell-Y wächst nach Norden
                // (wie von F3DViewMatrix und HillshadeCalculator erwartet) -
                // ohne diese Umkehr erscheint das Gelände spiegelverkehrt und
                // alle Dreiecks-Normalen zeigen nach unten.
                vertexY[vIdx] = gridHeight - 1 - gy;
                vertexZ[vIdx] = normalizedHeight * heightScale * exaggeration;
                vertexRaw[vIdx] = rawElevation; // unverändert - Farbgebung nutzt weiterhin die Rohwerte
            }
        }

        // Zwei Dreiecke pro Quad, Standard-Winding (für Normalen-Berechnung im HillshadeCalculator relevant)
        int quadsX = gridWidth - 1;
        int quadsY = gridHeight - 1;
        int[] triangleIndices = new int[quadsX * quadsY * 2 * 3];
        int t = 0;
        for (int gy = 0; gy < quadsY; gy++) {
            for (int gx = 0; gx < quadsX; gx++) {
                int i00 = gy * gridWidth + gx;
                int i10 = gy * gridWidth + (gx + 1);
                int i01 = (gy + 1) * gridWidth + gx;
                int i11 = (gy + 1) * gridWidth + (gx + 1);

                boolean nw = !Float.isNaN(vertexZ[i00]);
                boolean ne = !Float.isNaN(vertexZ[i10]);
                boolean sw = !Float.isNaN(vertexZ[i01]);
                boolean se = !Float.isNaN(vertexZ[i11]);
                // Dreieck 1: nordwest, südwest, nordost (gegen den Uhrzeigersinn -> Normale zeigt nach oben)
                if (nw && sw && ne) {
                    triangleIndices[t++] = i00;
                    triangleIndices[t++] = i01;
                    triangleIndices[t++] = i10;
                }

                // Dreieck 2: nordost, südwest, südost
                if (ne && sw && se) {
                    triangleIndices[t++] = i10;
                    triangleIndices[t++] = i01;
                    triangleIndices[t++] = i11;
                }
            }
        }

        return new F3DMeshNode(gridWidth, gridHeight, vertexX, vertexY, vertexZ, vertexRaw,
                t == triangleIndices.length ? triangleIndices : java.util.Arrays.copyOf(triangleIndices, t));
    }
}
