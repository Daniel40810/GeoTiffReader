package com.dan.f3dterrain;

import com.dan.fdal.color.ColorDTO;
import com.dan.fdal.color.PaletteDTO;
import com.dan.layer.ElevationClipRange;

import java.awt.Color;

/**
 * Ordnet jedem Wert eine Farbe der Palette zu. Anfang und Ende der Palette
 * liegen an den Grenzen der {@link ElevationClipRange}; was darüber oder
 * darunter liegt, bekommt die letzte oder erste Farbe.
 */
public final class F3DColorizer {

    private PaletteDTO palette;
    private ElevationClipRange clipRange;

    public F3DColorizer(PaletteDTO palette, ElevationClipRange clipRange) {
        if (palette == null) {
            throw new IllegalArgumentException("palette darf nicht null sein");
        }
        if (clipRange == null) {
            throw new IllegalArgumentException("clipRange darf nicht null sein");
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
