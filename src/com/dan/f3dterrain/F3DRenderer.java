package com.dan.f3dterrain;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import com.dan.layer.Colouring;

/**
 * Zeichnet eine {@link F3DScene} in ein Bild: Tiefenpuffer, Farben und
 * Schummerung je Ecke, dazwischen weiche Übergänge.
 * <p>
 * Das Bild wird in waagerechte Streifen geteilt, die alle Prozessorkerne
 * zugleich füllen. Die Farben bleiben erhalten, solange sich nur die
 * Blickrichtung ändert. Benutzt wird ein Zeichner immer von einem Faden
 * zur Zeit.
 */
public final class F3DRenderer {

    private static final Color DEFAULT_BACKGROUND = new Color(0x1A, 0x1D, 0x21);

    private volatile Color backgroundColor = DEFAULT_BACKGROUND;
    private volatile boolean hillshadeEnabled = true;
    private volatile float hillshadeAzimuth = 315f;   // wie in Karten üblich: Licht aus Nordwesten
    private volatile float hillshadeAltitude = 45f;

    /** Liegen zwei Ebenen genau aufeinander, gewinnt die obere; so viele Bildpunkte rückt sie dafür je Ebene nach vorn. */
    private static final double LAYER_STEP = 0.35;

    /** Farben oder, unter einem Kartenbild, nur die Helligkeit der Ecken eines Netzes und wofür sie gerechnet wurden. */
    private record Colours(Colouring colouring, boolean shaded, float azimuth, float altitude, int[] rgb, float[] light) { }

    /** Was sich je Netz aufzuheben lohnt, solange es in der Szene steht. */
    private static final class Kept {
        private Colours colours;
        private HillshadeCalculator hillshade;
        /** Bildkoordinaten der Ecken. */
        private float[][] projected;
    }

    private Map<F3DMeshNode, Kept> kept = new IdentityHashMap<>();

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

    public float getHillshadeAzimuth() { return hillshadeAzimuth; }

    public float getHillshadeAltitude() { return hillshadeAltitude; }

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
     * Füllt das Bild mit dem Hintergrund und zeichnet die Szene darüber.
     *
     * @param target Bild vom Typ {@code TYPE_INT_ARGB} oder {@code TYPE_INT_RGB}
     */
    public void render(BufferedImage target, F3DScene scene, F3DViewMatrix view) {
        render(new F3DFrame(target), scene, view);
    }

    synchronized void render(F3DFrame frame, F3DScene scene, F3DViewMatrix view) {
        int w = frame.width;
        int h = frame.height;
        int[] pixels = ((DataBufferInt) frame.image.getRaster().getDataBuffer()).getData();
        Arrays.fill(pixels, backgroundColor.getRGB());
        Arrays.fill(frame.depth, Float.NEGATIVE_INFINITY);
        Arrays.fill(frame.owner, (short) 0);
        frame.scene = scene;
        frame.view = view;

        Map<F3DMeshNode, Kept> now = new IdentityHashMap<>();
        int n = Math.min(Short.MAX_VALUE - 1, scene.getParts().size());
        boolean draped = scene.isDraped();
        int[][] rgb = new int[n][];
        float[][] light = new float[n][];
        float[][][] at = new float[n][][];
        for (int i = 0; i < n; i++) {
            F3DScene.Part p = scene.getParts().get(i);
            F3DMeshNode mesh = p.mesh();
            Kept k = kept.getOrDefault(mesh, new Kept());
            now.put(mesh, k);
            Colours c = colours(k, mesh, draped ? null : p.colours(), p.flat());
            rgb[i] = c.rgb;
            light[i] = c.light;
            if (k.projected == null) {
                k.projected = new float[3][mesh.getVertexCount()];
            }
            at[i] = k.projected;
            view.projectAll(mesh, scene, at[i][0], at[i][1], at[i][2]);
        }
        kept = now;

        int bands = Math.min(h, Runtime.getRuntime().availableProcessors() * 2);
        double step = LAYER_STEP / view.getScale();
        IntStream.range(0, bands).parallel().forEach(b -> {
            int top = (int) ((long) h * b / bands);
            int bottom = (int) ((long) h * (b + 1) / bands) - 1;
            for (int i = 0; i < n; i++) {
                F3DScene.Part p = scene.getParts().get(i);
                if (draped) {
                    drape(frame, pixels, top, bottom, (short) (i + 1), (float) (-i * step), p.mesh(), light[i], scene.getDrapes(), !p.flat(), at[i]);
                } else {
                    fill(frame, pixels, top, bottom, (short) (i + 1), (float) (-i * step), p.mesh().triangles(), rgb[i], at[i][0], at[i][1], at[i][2]);
                }
            }
        });
    }

    /** @param colouring {@code null}: nur die Helligkeit */
    private Colours colours(Kept k, F3DMeshNode mesh, Colouring colouring, boolean flat) {
        boolean shaded = hillshadeEnabled && !flat;
        float azimuth = hillshadeAzimuth;
        float altitude = hillshadeAltitude;
        Colours c = k.colours;
        if (c != null && c.colouring == colouring && c.shaded == shaded && (!shaded || c.azimuth == azimuth && c.altitude == altitude)) {
            return c;
        }
        if (shaded && k.hillshade == null) {
            k.hillshade = new HillshadeCalculator(mesh);
        }
        float[] light = shaded ? k.hillshade.brightness(azimuth, altitude) : null;
        int[] rgb = colouring == null ? null : new int[mesh.getVertexCount()];
        if (rgb != null) {
            IntStream.range(0, rgb.length).parallel().forEach(i -> {
                int base = colouring.argb(mesh.getRawElevation(i));
                rgb[i] = light == null ? base : shade(base, light[i]);
            });
        }
        k.colours = new Colours(colouring, shaded, azimuth, altitude, rgb, light);
        return k.colours;
    }

    private static int shade(int rgb, float factor) {
        int r = (int) ((rgb >> 16 & 0xFF) * factor);
        int g = (int) ((rgb >> 8 & 0xFF) * factor);
        int b = (int) ((rgb & 0xFF) * factor);
        return rgb & 0xFF000000 | Math.min(255, r) << 16 | Math.min(255, g) << 8 | Math.min(255, b);
    }

    /** Zeichnet die Zeilen {@code top} bis {@code bottom}; größere Tiefe heißt näher an der Kamera. */
    private static void fill(F3DFrame frame, int[] pixels, int top, int bottom, short number, float shift, int[] corners, int[] rgb,
                             float[] sx, float[] sy, float[] sz) {
        int w = frame.width;
        float[] near = frame.depth;
        short[] owner = frame.owner;
        for (int t = 0; t < corners.length; t += 3) {
            int a = corners[t];
            int b = corners[t + 1];
            int c = corners[t + 2];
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
            float az = sz[a] + shift;
            float bz = sz[b] + shift;
            float cz = sz[c] + shift;
            int ca = rgb[a];
            int cb = rgb[b];
            int cc = rgb[c];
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
                        owner[at + x] = number;
                        pixels[at + x] = 0xFF000000 | mix(ca, cb, cc, 16, w1, w2, w3) | mix(ca, cb, cc, 8, w1, w2, w3) | mix(ca, cb, cc, 0, w1, w2, w3);
                    }
                }
            }
        }
    }

    /**
     * Wie {@link #fill}, aber mit den Farben eines Kartenbildes.
     *
     * @param light Helligkeit je Ecke oder {@code null}
     * @param solid {@code false}: Wo das Kartenbild leer ist, bleibt der Hintergrund stehen
     */
    private static void drape(F3DFrame frame, int[] pixels, int top, int bottom, short number, float shift, F3DMeshNode mesh, float[] light,
                              List<Drape> drapes, boolean solid, float[][] projected) {
        int w = frame.width;
        float[] near = frame.depth;
        short[] owner = frame.owner;
        float[] sx = projected[0];
        float[] sy = projected[1];
        float[] sz = projected[2];
        int[] corners = mesh.triangles();
        for (int t = 0; t < corners.length; t += 3) {
            int a = corners[t];
            int b = corners[t + 1];
            int c = corners[t + 2];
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
            float az = sz[a] + shift;
            float bz = sz[b] + shift;
            float cz = sz[c] + shift;
            float la = light == null ? 1 : light[a];
            float lb = light == null ? 1 : light[b];
            float lc = light == null ? 1 : light[c];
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
                    if (d <= near[at + x]) {
                        continue;
                    }
                    float mx = w1 * mesh.getX(a) + w2 * mesh.getX(b) + w3 * mesh.getX(c);
                    float my = w1 * mesh.getY(a) + w2 * mesh.getY(b) + w3 * mesh.getY(c);
                    int rgb = 0;
                    for (int i = 0; i < drapes.size(); i++) {
                        Drape m = drapes.get(i);
                        float u = (mx - m.left()) * m.perUnit();
                        float v = (m.top() - my) * m.perUnit();
                        if (m.contains(u, v) || i == drapes.size() - 1) {
                            rgb = m.colour(u, v, solid);
                            break;
                        }
                    }
                    if (rgb != 0) {
                        near[at + x] = d;
                        owner[at + x] = number;
                        pixels[at + x] = light == null ? rgb : shade(rgb, w1 * la + w2 * lb + w3 * lc);
                    }
                }
            }
        }
    }

    private static int mix(int a, int b, int c, int shift, float w1, float w2, float w3) {
        return (int) ((a >> shift & 0xFF) * w1 + (b >> shift & 0xFF) * w2 + (c >> shift & 0xFF) * w3 + 0.5f) << shift;
    }
}
