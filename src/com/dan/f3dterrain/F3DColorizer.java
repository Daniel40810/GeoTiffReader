package com.dan.f3dterrain;

import com.dan.fdal.color.ColorDTO;
import com.dan.fdal.color.PaletteDTO;

import java.awt.Color;

/**
 * Bindet Höhenwerte an Farben aus einer {@link PaletteDTO} (Elevation,
 * Water_Depth, Viridis, ... aus COLOR_ADMIN).
 * <p>
 * <b>Percentile-Clipping:</b> Standardmäßig wird NICHT das harte Min/Max
 * des Rasters für die Farbnormalisierung genutzt, sondern eine
 * {@link ElevationClipRange} (siehe dort für die Begründung anhand von
 * SH_Topo_Slope.tif aus Phase 1). Das verhindert, dass wenige
 * Ausreißer-Pixel die gesamte Farbskala auf eine einzige Farbe stauchen.
 * <p>
 * Nutzung:
 * <pre>{@code
 * ElevationClipRange clip = ElevationClipRange.computePercentile(raster, 2.0, 98.0);
 * F3DColorizer colorizer = new F3DColorizer(palette, clip);
 * Color c = colorizer.getColor(elevation);
 * }</pre>
 */
public final class F3DColorizer {

    private PaletteDTO palette;
    private ElevationClipRange clipRange;

    public F3DColorizer(PaletteDTO palette, ElevationClipRange clipRange) {
        if (palette == null) {
            throw new IllegalArgumentException("palette darf nicht null sein");
        }
        if (clipRange == null) {
            throw new IllegalArgumentException(
                    "clipRange darf nicht null sein - nutze ElevationClipRange.exact(raster) " +
                    "falls explizit kein Clipping gewünscht ist");
        }
        this.palette = palette;
        this.clipRange = clipRange;
    }

    /** Höhe -> Farbe, normalisiert über die aktuelle {@link ElevationClipRange}. */
    public Color getColor(float elevation) {
        float t = clipRange.normalize(elevation);
        ColorDTO dto = palette.colorAt(t);
        return dto.toColor();
    }

    /** Höhe -> Farbe als packed-RGB-Int (praktisch für direkten Zugriff auf BufferedImage-Pixel-Arrays). */
    public int getColorRGB(float elevation) {
        return getColor(elevation).getRGB();
    }

    public void setPalette(PaletteDTO palette) {
        if (palette == null) {
            throw new IllegalArgumentException("palette darf nicht null sein");
        }
        this.palette = palette;
    }

    public PaletteDTO getPalette() {
        return palette;
    }

    public void setClipRange(ElevationClipRange clipRange) {
        if (clipRange == null) {
            throw new IllegalArgumentException("clipRange darf nicht null sein");
        }
        this.clipRange = clipRange;
    }

    public ElevationClipRange getClipRange() {
        return clipRange;
    }
}
