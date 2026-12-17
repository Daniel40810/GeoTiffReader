package com.dan.f3dterrain;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Software-Rasterizer: zeichnet ein {@link F3DMeshNode} in ein
 * {@link BufferedImage}, mit Z-Buffer (Painter-unabhängige Tiefensortierung)
 * und optionalem Hillshade-Overlay.
 * <p>
 * <b>Bewusste Vereinfachungen (Phase 2):</b>
 * <ul>
 *   <li>Flat Shading pro Dreieck (keine Gouraud/Phong-Interpolation) -
 *       passend zum bewusst technischen/kartografischen Look, nicht zum
 *       fotorealistischen 3D-Rendering.</li>
 *   <li>Farbe pro Dreieck aus dem Mittelwert der drei Vertex-Rohhöhen -
 *       konsistent mit dem Flat-Shading-Ansatz.</li>
 *   <li>Keine Anti-Aliasing/Kantenglättung. Bei Bedarf später per
 *       Supersampling nachrüstbar.</li>
 *   <li>Erwartet ein {@code TYPE_INT_ARGB} oder {@code TYPE_INT_RGB}
 *       {@link BufferedImage} als Ziel (für direkten Pixel-Array-Zugriff).</li>
 * </ul>
 * <p>
 * <b>TODO Theme-Anbindung:</b> Der Hintergrund nutzt aktuell einen fest
 * codierten Dunkel-Grauton als Fallback statt {@code FThemePreset.LABORATORY_DARK}
 * zu referenzieren - im Bytecode-Scan des JARs war nicht sicher erkennbar,
 * ob {@code background} ein öffentliches Feld oder nur über einen Getter
 * zugänglich ist. Bitte {@link #setBackgroundColor(Color)} mit dem echten
 * Theme-Wert verdrahten (z.B. {@code FThemePreset.LABORATORY_DARK.background}
 * oder {@code .getBackground()}, je nachdem was tatsächlich existiert).
 */
public final class F3DRenderer {

    /** Fallback-Hintergrund (dunkles Grau) - siehe TODO im Klassen-Javadoc. */
    private static final Color DEFAULT_BACKGROUND = new Color(0x1A, 0x1D, 0x21);

    private Color backgroundColor = DEFAULT_BACKGROUND;

    private boolean hillshadeEnabled = true;
    private float hillshadeAzimuth = 315f;   // Standard-GIS-Konvention: Licht aus Nordwesten
    private float hillshadeAltitude = 45f;

    public void setHillshadeEnabled(boolean enabled) {
        this.hillshadeEnabled = enabled;
    }

    public boolean isHillshadeEnabled() {
        return hillshadeEnabled;
    }

    public void setHillshadeAzimuth(float azimuthDegrees) {
        this.hillshadeAzimuth = azimuthDegrees;
    }

    public void setHillshadeAltitude(float altitudeDegrees) {
        this.hillshadeAltitude = altitudeDegrees;
    }

    /** Setzt die Hintergrundfarbe (siehe TODO im Klassen-Javadoc zur Theme-Anbindung). */
    public void setBackgroundColor(Color color) {
        if (color == null) {
            throw new IllegalArgumentException("color darf nicht null sein");
        }
        this.backgroundColor = color;
    }

    public Color getBackgroundColor() {
        return backgroundColor;
    }

    /**
     * Rendert das Mesh in {@code target}. Löscht den Hintergrund zuvor mit
     * der Laboratory-Dark-Hintergrundfarbe.
     */
    public void render(BufferedImage target, F3DMeshNode mesh, F3DViewMatrix view, F3DColorizer colorizer) {
        int imgWidth = target.getWidth();
        int imgHeight = target.getHeight();

        clearBackground(target);

        float[] zBuffer = new float[imgWidth * imgHeight];
        Arrays.fill(zBuffer, Float.NEGATIVE_INFINITY);

        // Mesh-Mittelpunkt bestimmen, damit die Rotation um das Zentrum erfolgt
        // statt um die Grid-Ecke (0,0).
        float centerX = mesh.getGridWidth() / 2f;
        float centerY = mesh.getGridHeight() / 2f;
        float centerZ = computeAverageZ(mesh);

        float[] shading = hillshadeEnabled
                ? HillshadeCalculator.computeTriangleShading(mesh, hillshadeAzimuth, hillshadeAltitude)
                : null;

        int[] idx = new int[3];
        float[] screenA = new float[2];
        float[] screenB = new float[2];
        float[] screenC = new float[2];

        int triangleCount = mesh.getTriangleCount();
        for (int t = 0; t < triangleCount; t++) {
            mesh.getTriangleVertices(t, idx);

            float depthA = view.project(mesh.getX(idx[0]) - centerX, mesh.getY(idx[0]) - centerY,
                    mesh.getZ(idx[0]) - centerZ, screenA);
            float depthB = view.project(mesh.getX(idx[1]) - centerX, mesh.getY(idx[1]) - centerY,
                    mesh.getZ(idx[1]) - centerZ, screenB);
            float depthC = view.project(mesh.getX(idx[2]) - centerX, mesh.getY(idx[2]) - centerY,
                    mesh.getZ(idx[2]) - centerZ, screenC);

            float avgRawElevation = (mesh.getRawElevation(idx[0])
                    + mesh.getRawElevation(idx[1])
                    + mesh.getRawElevation(idx[2])) / 3f;

            int baseColorRGB = colorizer.getColorRGB(avgRawElevation);
            int shadedColorRGB = shading != null
                    ? applyShading(baseColorRGB, shading[t])
                    : baseColorRGB;

            rasterizeTriangle(target, zBuffer, imgWidth, imgHeight,
                    screenA[0], screenA[1], depthA,
                    screenB[0], screenB[1], depthB,
                    screenC[0], screenC[1], depthC,
                    shadedColorRGB);
        }
    }

    private float computeAverageZ(F3DMeshNode mesh) {
        double sum = 0;
        int n = 0;
        for (int i = 0; i < mesh.getVertexCount(); i++) {
            float z = mesh.getZ(i);
            if (!Float.isNaN(z)) {
                sum += z;
                n++;
            }
        }
        return n > 0 ? (float) (sum / n) : 0f;
    }

    private void clearBackground(BufferedImage target) {
        int bg = backgroundColor.getRGB();
        int w = target.getWidth();
        int h = target.getHeight();
        int[] row = new int[w];
        Arrays.fill(row, bg);
        for (int y = 0; y < h; y++) {
            target.setRGB(0, y, w, 1, row, 0, w);
        }
    }

    private static int applyShading(int rgb, float factor) {
        int a = (rgb >>> 24) & 0xFF;
        int r = (int) (((rgb >> 16) & 0xFF) * factor);
        int g = (int) (((rgb >> 8) & 0xFF) * factor);
        int b = (int) ((rgb & 0xFF) * factor);
        r = Math.min(255, Math.max(0, r));
        g = Math.min(255, Math.max(0, g));
        b = Math.min(255, Math.max(0, b));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    /**
     * Rasterisiert ein Dreieck mittels Bounding-Box-Scan + Barycentric
     * Coordinates, mit Z-Buffer-Test (größerer Tiefenwert = näher an der
     * Kamera, siehe {@link F3DViewMatrix#project}).
     */
    private void rasterizeTriangle(BufferedImage target, float[] zBuffer, int imgWidth, int imgHeight,
                                    float ax, float ay, float az,
                                    float bx, float by, float bz,
                                    float cx, float cy, float cz,
                                    int colorRGB) {

        int minX = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx))));
        int maxX = Math.min(imgWidth - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx))));
        int minY = Math.max(0, (int) Math.floor(Math.min(ay, Math.min(by, cy))));
        int maxY = Math.min(imgHeight - 1, (int) Math.ceil(Math.max(ay, Math.max(by, cy))));

        if (minX > maxX || minY > maxY) {
            return; // komplett außerhalb des sichtbaren Bereichs
        }

        float denom = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy);
        if (Math.abs(denom) < 1e-6f) {
            return; // degeneriertes (entartetes) Dreieck - keine Fläche
        }

        for (int py = minY; py <= maxY; py++) {
            for (int px = minX; px <= maxX; px++) {
                float fx = px + 0.5f;
                float fy = py + 0.5f;

                float w1 = ((by - cy) * (fx - cx) + (cx - bx) * (fy - cy)) / denom;
                float w2 = ((cy - ay) * (fx - cx) + (ax - cx) * (fy - cy)) / denom;
                float w3 = 1f - w1 - w2;

                if (w1 < 0 || w2 < 0 || w3 < 0) {
                    continue; // außerhalb des Dreiecks
                }

                float depth = w1 * az + w2 * bz + w3 * cz;
                int zIdx = py * imgWidth + px;
                if (depth > zBuffer[zIdx]) {
                    zBuffer[zIdx] = depth;
                    target.setRGB(px, py, colorRGB);
                }
            }
        }
    }
}
