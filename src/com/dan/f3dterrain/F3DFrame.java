package com.dan.f3dterrain;

import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * Ein gezeichnetes Bild mit dem, was man hinterher noch wissen will: welche
 * Ebene an einem Bildpunkt zu sehen ist und an welcher Stelle des Geländes.
 */
final class F3DFrame {

    /** Abstand der Stichproben für {@link #visible} in Bildpunkten. */
    private static final int SPACING = 8;

    /**
     * Eine Stelle des Geländes.
     *
     * @param part Nummer der Ebene in der Szene
     * @param x    Modell-X
     * @param y    Modell-Y
     */
    record Hit(int part, double x, double y) { }

    final BufferedImage image;
    final int width;
    final int height;
    /** Tiefe je Bildpunkt, größer = näher an der Kamera. */
    final float[] depth;
    /** Nummer der Ebene, ab 1; 0 = Hintergrund. */
    final short[] owner;
    F3DScene scene;
    F3DViewMatrix view;

    F3DFrame(int width, int height) {
        this(new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB));
    }

    F3DFrame(BufferedImage image) {
        this.image = image;
        width = image.getWidth();
        height = image.getHeight();
        depth = new float[width * height];
        owner = new short[width * height];
    }

    /** Tiefe des Geländes in der Bildmitte, {@code NaN}, wenn dort keines ist. */
    float middle() {
        int i = height / 2 * width + width / 2;
        return owner[i] == 0 ? Float.NaN : depth[i];
    }

    /** Was an einem Bildpunkt zu sehen ist, oder {@code null}. */
    Hit at(int x, int y) {
        if (x < 0 || y < 0 || x >= width || y >= height || owner[y * width + x] == 0) {
            return null;
        }
        double[] p = new double[2];
        view.unproject(x + 0.5, y + 0.5, depth[y * width + x], p);
        return new Hit(owner[y * width + x] - 1, p[0], p[1]);
    }

    /** Je Ebene Modell-X und Modell-Y sichtbarer Stellen, paarweise; der Rand des Bildes gehört immer dazu. */
    float[][] visible() {
        int n = scene.getParts().size();
        float[][] out = new float[n][64];
        int[] used = new int[n];
        double[] at = new double[2];
        for (int y = 0; y < height; y = y + SPACING < height || y == height - 1 ? y + SPACING : height - 1) {
            for (int x = 0; x < width; x = x + SPACING < width || x == width - 1 ? x + SPACING : width - 1) {
                int p = owner[y * width + x] - 1;
                if (p >= 0) {
                    view.unproject(x + 0.5, y + 0.5, depth[y * width + x], at);
                    if (used[p] + 2 > out[p].length) {
                        out[p] = Arrays.copyOf(out[p], 2 * out[p].length);
                    }
                    out[p][used[p]++] = (float) at[0];
                    out[p][used[p]++] = (float) at[1];
                }
            }
        }
        for (int p = 0; p < n; p++) {
            out[p] = Arrays.copyOf(out[p], used[p]);
        }
        return out;
    }
}
