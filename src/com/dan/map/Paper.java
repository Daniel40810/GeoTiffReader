package com.dan.map;

import java.awt.Color;
import java.awt.Shape;
import java.awt.image.BufferedImage;

/**
 * Worauf ein Kartenblatt gezeichnet wird: ein PDF oder ein Bild für die
 * Vorschau. Gemessen wird in Millimetern von der linken oberen Ecke; Text
 * wird in Helvetica gesetzt und in Punkt gemessen.
 */
interface Paper {

    int LEFT = 0;
    int CENTRE = 1;
    int RIGHT = 2;

    void fill(Shape mm, Color colour);

    void stroke(Shape mm, Color colour, double widthMm);

    /**
     * @param y       Grundlinie
     * @param align   {@link #LEFT}, {@link #CENTRE} oder {@link #RIGHT} zum Punkt
     * @param degrees Drehung gegen den Uhrzeigersinn um den Punkt
     */
    void text(String text, double x, double y, boolean bold, double size, Color colour, int align, double degrees);

    /** Ein Bild in ein Rechteck, Zeile 0 oben. */
    void image(BufferedImage image, double x, double y, double w, double h);

    /** Zeichnet nur noch innerhalb der Form, bis {@link #unclip}. */
    void clip(Shape mm);

    void unclip();

    /** Breite eines Textes in Millimetern. */
    static double width(String text, boolean bold, double size) {
        return Helvetica.width(text, bold, size) * 25.4 / 72;
    }
}
