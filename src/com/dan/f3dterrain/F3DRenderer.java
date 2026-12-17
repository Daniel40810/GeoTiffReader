package com.dan.f3dterrain;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.stream.IntStream;

/**
 * Zeichnet ein {@link F3DMeshNode} in ein Bild: Tiefenpuffer, eine Farbe je
 * Dreieck, auf Wunsch mit Schummerung.
 * <p>
 * Das Bild wird in waagerechte Streifen geteilt, die alle Prozessorkerne
 * zugleich füllen. Die Farben der Dreiecke bleiben erhalten, solange sich nur
 * die Blickrichtung ändert. Benutzt wird ein Zeichner immer von einem Faden
 * zur Zeit.
 */
public final class F3DRenderer {

    private static final Color DEFAULT_BACKGROUND = new Color(0x1A, 0x1D, 0x21);

    private volatile Color backgroundColor = DEFAULT_BACKGROUND;
    private volatile boolean hillshadeEnabled = true;
    private volatile float hillshadeAzimuth = 315f;   // wie in Karten üblich: Licht aus Nordwesten
    private volatile float hillshadeAltitude = 45f;

    /** Farben der Dreiecke und wofür sie gerechnet wurden. */
    private record Colours(F3DMeshNode mesh, Object palette, ElevationClipRange range, boolean shaded, float azimuth, float altitude, int[] rgb) { }

    private Colours colours;
    private float[] depth = new float[0];

    public void setHillshadeEnabled(boolean enabled) {
        this.hillshadeEnabled = enabled;
    }

    public boolean isHillshadeEnabled() {
        return hillshadeEnabled;
    }

    /** @param azimuthDegrees Richtung, aus der das Licht kommt, 0 = Norden, im Uhrzeigersinn */
    public void setHillshadeAzimuth(float azimuthDegrees) {
        this.hillshadeAzimuth = azimuthDegrees;
    }

    /** @param altitudeDegrees Höhe des Lichts über dem Horizont, 0 bis 90 */
    public void setHillshadeAltitude(float altitudeDegrees) {
        this.hillshadeAltitude = altitudeDegrees;
    }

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
     * Füllt das Bild mit dem Hintergrund und zeichnet das Netz darüber.
     *
     * @param target Bild vom Typ {@code TYPE_INT_ARGB} oder {@code TYPE_INT_RGB}
     */
    public synchronized void render(BufferedImage target, F3DMeshNode mesh, F3DViewMatrix view, F3DColorizer colorizer) {
        int w = target.getWidth();
        int h = target.getHeight();
        int[] pixels = ((DataBufferInt) target.getRaster().getDataBuffer()).getData();
        Arrays.fill(pixels, backgroundColor.getRGB());
        if (depth.length != w * h) {
            depth = new float[w * h];
        }
        float[] near = depth;
        Arrays.fill(near, Float.NEGATIVE_INFINITY);

        int n = mesh.getVertexCount();
        float[] sx = new float[n];
        float[] sy = new float[n];
        float[] sz = new float[n];
        view.projectAll(mesh, sx, sy, sz);

        int[] rgb = colours(mesh, colorizer);
        int[] corners = mesh.triangles();
        int bands = Math.min(h, Runtime.getRuntime().availableProcessors() * 2);
        IntStream.range(0, bands).parallel().forEach(b ->
                fill(pixels, near, w, (int) ((long) h * b / bands), (int) ((long) h * (b + 1) / bands) - 1, corners, rgb, sx, sy, sz));
    }

    private int[] colours(F3DMeshNode mesh, F3DColorizer colorizer) {
        boolean shaded = hillshadeEnabled;
        float azimuth = hillshadeAzimuth;
        float altitude = hillshadeAltitude;
        Colours c = colours;
        if (c != null && c.mesh == mesh && c.palette == colorizer.getPalette() && c.range == colorizer.getClipRange() && c.shaded == shaded
                && (!shaded || c.azimuth == azimuth && c.altitude == altitude)) {
            return c.rgb;
        }
        float[] shading = shaded ? HillshadeCalculator.computeTriangleShading(mesh, azimuth, altitude) : null;
        int[] v = mesh.triangles();
        int[] rgb = new int[mesh.getTriangleCount()];
        IntStream.range(0, rgb.length).parallel().forEach(t -> {
            float mean = (mesh.getRawElevation(v[3 * t]) + mesh.getRawElevation(v[3 * t + 1]) + mesh.getRawElevation(v[3 * t + 2])) / 3f;
            int base = colorizer.getColorRGB(mean);
            rgb[t] = shading == null ? base : shade(base, shading[t]);
        });
        colours = new Colours(mesh, colorizer.getPalette(), colorizer.getClipRange(), shaded, azimuth, altitude, rgb);
        return rgb;
    }

    private static int shade(int rgb, float factor) {
        int r = (int) ((rgb >> 16 & 0xFF) * factor);
        int g = (int) ((rgb >> 8 & 0xFF) * factor);
        int b = (int) ((rgb & 0xFF) * factor);
        return rgb & 0xFF000000 | Math.min(255, r) << 16 | Math.min(255, g) << 8 | Math.min(255, b);
    }

    /** Zeichnet die Zeilen {@code top} bis {@code bottom}; größere Tiefe heißt näher an der Kamera. */
    private static void fill(int[] pixels, float[] near, int w, int top, int bottom, int[] corners, int[] rgb, float[] sx, float[] sy, float[] sz) {
        for (int t = 0; t < rgb.length; t++) {
            int a = corners[3 * t];
            int b = corners[3 * t + 1];
            int c = corners[3 * t + 2];
            float ay = sy[a];
            float by = sy[b];
            float cy = sy[c];
            int minY = Math.max(top, (int) Math.floor(Math.min(ay, Math.min(by, cy))));
            int maxY = Math.min(bottom, (int) Math.ceil(Math.max(ay, Math.max(by, cy))));
            if (minY > maxY) {
                continue;
            }
            float ax = sx[a];
            float bx = sx[b];
            float cx = sx[c];
            int minX = Math.max(0, (int) Math.floor(Math.min(ax, Math.min(bx, cx))));
            int maxX = Math.min(w - 1, (int) Math.ceil(Math.max(ax, Math.max(bx, cx))));
            float area = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy);
            if (minX > maxX || Math.abs(area) < 1e-6f) {
                continue;
            }
            float az = sz[a];
            float bz = sz[b];
            float cz = sz[c];
            int colour = rgb[t];
            for (int y = minY; y <= maxY; y++) {
                float fy = y + 0.5f;
                int at = y * w;
                for (int x = minX; x <= maxX; x++) {
                    float fx = x + 0.5f;
                    float w1 = ((by - cy) * (fx - cx) + (cx - bx) * (fy - cy)) / area;
                    float w2 = ((cy - ay) * (fx - cx) + (ax - cx) * (fy - cy)) / area;
                    float w3 = 1f - w1 - w2;
                    if (w1 < 0 || w2 < 0 || w3 < 0) {
                        continue;
                    }
                    float d = w1 * az + w2 * bz + w3 * cz;
                    if (d > near[at + x]) {
                        near[at + x] = d;
                        pixels[at + x] = colour;
                    }
                }
            }
        }
    }
}
