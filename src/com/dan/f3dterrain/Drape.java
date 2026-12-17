package com.dan.f3dterrain;

import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;

import com.dan.map.MapRenderer;

/**
 * Ein Stück Karte, das im 3D-Bild auf dem Gelände liegt. Wo die Karte
 * durchsichtig ist, kommt ein neutrales Grau zum Vorschein.
 */
final class Drape {

    /** Farbe des nackten Geländes. */
    private static final int BARE = 0x9AA3AC;

    private final MapRenderer.Region region;
    private final int[] pixels;
    private final int width;
    private final int height;

    Drape(MapRenderer.Region region, BufferedImage image) {
        this.region = region;
        pixels = ((DataBufferInt) image.getRaster().getDataBuffer()).getData();
        width = image.getWidth();
        height = image.getHeight();
    }

    MapRenderer.Region getRegion() { return region; }

    /** Spalte und Zeile des Bildes zu einer Stelle im Modell: erst verschieben, dann mit {@link #perUnit} malnehmen. */
    float left() { return (float) region.left(); }

    float top() { return (float) region.top(); }

    float perUnit() { return (float) (1 / region.step()); }

    boolean contains(float u, float v) {
        return u >= 0 && v >= 0 && u < width && v < height;
    }

    /**
     * Farbe an einer Stelle des Bildes, zwischen den Bildpunkten gemittelt.
     *
     * @param solid {@code false}: Wo die Karte leer ist, bleibt ein Loch, und das Ergebnis ist 0
     */
    int colour(float u, float v, boolean solid) {
        float x = u - 0.5f;
        float y = v - 0.5f;
        int i = Math.max(0, Math.min(width - 2, (int) x));
        int j = Math.max(0, Math.min(height - 2, (int) y));
        int fx = (int) (Math.max(0, Math.min(1, x - i)) * 256);
        int fy = (int) (Math.max(0, Math.min(1, y - j)) * 256);
        int at = j * width + i;
        int a = pixels[at];
        int b = pixels[at + 1];
        int c = pixels[at + width];
        int d = pixels[at + width + 1];
        int alpha = mix(a >>> 24, b >>> 24, c >>> 24, d >>> 24, fx, fy);
        if (!solid && alpha < 128) {
            return 0;
        }
        int rest = 255 - alpha;
        int r = Math.min(255, mix(a >> 16 & 0xFF, b >> 16 & 0xFF, c >> 16 & 0xFF, d >> 16 & 0xFF, fx, fy) + (BARE >> 16 & 0xFF) * rest / 255);
        int g = Math.min(255, mix(a >> 8 & 0xFF, b >> 8 & 0xFF, c >> 8 & 0xFF, d >> 8 & 0xFF, fx, fy) + (BARE >> 8 & 0xFF) * rest / 255);
        int bl = Math.min(255, mix(a & 0xFF, b & 0xFF, c & 0xFF, d & 0xFF, fx, fy) + (BARE & 0xFF) * rest / 255);
        return 0xFF000000 | r << 16 | g << 8 | bl;
    }

    private static int mix(int a, int b, int c, int d, int fx, int fy) {
        return ((a * (256 - fx) + b * fx) * (256 - fy) + (c * (256 - fx) + d * fx) * fy + 32768) >> 16;
    }
}
