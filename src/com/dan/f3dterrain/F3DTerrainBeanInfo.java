package com.dan.f3dterrain;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.geom.GeneralPath;
import java.awt.image.BufferedImage;
import java.beans.SimpleBeanInfo;

/**
 * BeanInfo für {@link F3DTerrainCanvas} - gemaltes Palette-Icon (kein
 * externes Bild-Asset), Türkis→Wein-Gradient mit einem stilisierten
 * Berg-/Terrain-Symbol.
 */
public class F3DTerrainBeanInfo extends SimpleBeanInfo {

    @Override
    public Image getIcon(int iconKind) {
        int size = (iconKind == ICON_COLOR_32x32 || iconKind == ICON_MONO_32x32) ? 32 : 16;
        BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = img.createGraphics();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

            // Glas-Hintergrund: Türkis (oben) -> Wein-Rot (unten), wie ReagenzglasBar-Identität
            g2.setPaint(new GradientPaint(0, size, new Color(0x8B0024), 0, 0, new Color(0x00B5AD)));
            g2.fillRoundRect(1, 1, size - 2, size - 2, size / 4, size / 4);

            // Rim (Glasrand)
            g2.setColor(new Color(140, 200, 255, 180));
            g2.setStroke(new BasicStroke(Math.max(1f, size / 16f)));
            g2.drawRoundRect(1, 1, size - 3, size - 3, size / 4, size / 4);

            // Stilisiertes Terrain: zwei überlappende Bergspitzen
            GeneralPath mountains = new GeneralPath();
            float baseY = size * 0.72f;
            mountains.moveTo(size * 0.12f, baseY);
            mountains.lineTo(size * 0.40f, size * 0.28f);
            mountains.lineTo(size * 0.58f, size * 0.50f);
            mountains.lineTo(size * 0.75f, size * 0.22f);
            mountains.lineTo(size * 0.92f, baseY);
            mountains.closePath();

            g2.setColor(new Color(255, 255, 255, 235));
            g2.fill(mountains);

            g2.setColor(new Color(0x1A, 0x1D, 0x21, 200));
            g2.setStroke(new BasicStroke(Math.max(1f, size / 20f)));
            g2.draw(mountains);

            // Kleiner Shine-Akzent oben links (Glas-Look)
            g2.setColor(new Color(255, 255, 255, 110));
            g2.drawLine((int) (size * 0.18f), (int) (size * 0.18f), (int) (size * 0.18f), (int) (size * 0.35f));

        } finally {
            g2.dispose();
        }
        return img;
    }
}
