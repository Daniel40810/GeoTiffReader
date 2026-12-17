package com.dan.layer;

import java.util.Arrays;

import com.dan.raster.Appearance;

/**
 * Wie eine Ebene aussieht. Unveränderlich; die {@code with}-Methoden liefern
 * eine geänderte Fassung.
 *
 * @param mode     wie aus Werten Farben werden
 * @param red      Band für Rot, ab 0; nur bei {@link Mode#PICTURE}
 * @param stretch  welche Werte die Enden der Farbskala bekommen
 * @param low      unteres Ende bei {@link Stretch#MANUAL}
 * @param high     oberes Ende bei {@link Stretch#MANUAL}
 * @param classes  Zahl der Klassen bei {@link Mode#CLASSES}
 * @param division Einteilung der Klassen
 * @param reversed die Palette läuft rückwärts
 * @param opacity  Deckkraft, 0 bis 1
 * @param relief   die Werte formen das Gelände im 3D-Bild; {@code null}: wenn sie Höhen sind
 * @param lines    Aussehen der Linien bei {@link Mode#LINES}
 */
public record Style(Mode mode, int red, int green, int blue, Stretch stretch, float low, float high, int classes, Division division, boolean reversed,
                    float opacity, Boolean relief, Lines lines) {

    public enum Mode {
        RAMP("Farbverlauf"), CLASSES("Klassen"), PICTURE("Farbbild aus drei Bändern"), TABLE("Farbtabelle der Datei"), LINES("Höhenlinien");

        private final String label;

        Mode(String label) {
            this.label = label;
        }

        @Override
        public String toString() { return label; }
    }

    public enum Stretch {
        AUTO("Automatisch"), FULL("Kleinster bis größter Wert"), CUT("Ohne die äußersten 2 %"), MANUAL("Von Hand");

        private final String label;

        Stretch(String label) {
            this.label = label;
        }

        @Override
        public String toString() { return label; }
    }

    public enum Division {
        ROUND("Runde Grenzen"), EQUAL("Gleiche Abstände"), COUNT("Gleich viele Zellen"), VALUES("Jeder Wert eine Klasse");

        private final String label;

        Division(String label) {
            this.label = label;
        }

        @Override
        public String toString() { return label; }
    }

    /** Farbe der Höhenlinien. */
    public enum Ink {
        BROWN("Braun"), BLACK("Schwarz"), WHITE("Weiß"), PALETTE("Nach Höhe, aus der Palette");

        private final String label;

        Ink(String label) {
            this.label = label;
        }

        @Override
        public String toString() { return label; }
    }

    /**
     * Wie Höhenlinien aussehen.
     *
     * @param interval Abstand in der Einheit der Werte, 0 = passend zum Raster
     * @param width    Strichstärke in Bildpunkten; jede vierte oder fünfte Linie ist stärker
     * @param labels   die stärkeren Linien tragen auf der Karte ihre Höhe
     */
    public record Lines(float interval, Ink ink, float width, boolean labels) {

        public static final Lines PLAIN = new Lines(0, Ink.BROWN, 1, true);
        public static final float LEAST_WIDTH = 0.5f;
        public static final float MOST_WIDTH = 4;

        public Lines {
            interval = interval > 0 && interval < Float.MAX_VALUE ? interval : 0;
            width = width >= LEAST_WIDTH ? Math.min(MOST_WIDTH, width) : width > 0 ? LEAST_WIDTH : 1;
        }

        public Lines withInterval(float i) { return new Lines(i, ink, width, labels); }

        public Lines withInk(Ink i) { return new Lines(interval, i, width, labels); }

        public Lines withWidth(float w) { return new Lines(interval, ink, w, labels); }

        public Lines withLabels(boolean on) { return new Lines(interval, ink, width, on); }
    }

    public static final int MAX_CLASSES = 20;

    public static final Style PLAIN = new Style(Mode.RAMP, 0, 1, 2, Stretch.AUTO, 0, 1, 7, Division.ROUND, false, 1, null, Lines.PLAIN);

    public Style {
        classes = Math.max(2, Math.min(MAX_CLASSES, classes));
        opacity = opacity >= 0 ? Math.min(1, opacity) : 1;
        lines = lines == null ? Lines.PLAIN : lines;
        if (!(low < high)) {
            high = Math.nextUp(low);
        }
    }

    /** Ohne Angaben zu Höhenlinien. */
    public Style(Mode mode, int red, int green, int blue, Stretch stretch, float low, float high, int classes, Division division, boolean reversed,
                 float opacity, Boolean relief) {
        this(mode, red, green, blue, stretch, low, high, classes, division, reversed, opacity, relief, Lines.PLAIN);
    }

    /** So, wie die Datei es nahelegt. */
    public static Style suggest(Appearance a) {
        if (a.colourBands() != null) {
            return PLAIN.withMode(Mode.PICTURE).withBands(a.colourBands()[0], a.colourBands()[1], a.colourBands()[2]);
        }
        return a.colourTable() != null ? PLAIN.withMode(Mode.TABLE) : PLAIN.withReversed(a.greyImage() && a.whiteIsZero());
    }

    /** {@code true}: Jeder Wert steht für sich; Mittelwerte zwischen zwei Klassen gäbe es in Wirklichkeit nicht. */
    public boolean isCategories() {
        return mode == Mode.TABLE || mode == Mode.CLASSES && division == Division.VALUES;
    }

    public int[] bands() {
        return new int[] {red, green, blue};
    }

    /** {@code true}: Für den Wechsel zu {@code o} sind andere Zellen zu lesen. */
    boolean needsOtherCells(Style o) {
        return (mode == Mode.PICTURE) != (o.mode == Mode.PICTURE) || mode == Mode.PICTURE && !Arrays.equals(bands(), o.bands()) || isCategories() != o.isCategories();
    }

    public Style withMode(Mode m) {
        return new Style(m, red, green, blue, stretch, low, high, classes, division, reversed, opacity, relief, lines);
    }

    public Style withBands(int r, int g, int b) {
        return new Style(mode, r, g, b, stretch, low, high, classes, division, reversed, opacity, relief, lines);
    }

    public Style withStretch(Stretch s) {
        return new Style(mode, red, green, blue, s, low, high, classes, division, reversed, opacity, relief, lines);
    }

    /** Grenzen von Hand. */
    public Style withRange(float from, float to) {
        return new Style(mode, red, green, blue, Stretch.MANUAL, from, to, classes, division, reversed, opacity, relief, lines);
    }

    public Style withClasses(int n) {
        return new Style(mode, red, green, blue, stretch, low, high, n, division, reversed, opacity, relief, lines);
    }

    public Style withDivision(Division d) {
        return new Style(mode, red, green, blue, stretch, low, high, classes, d, reversed, opacity, relief, lines);
    }

    public Style withReversed(boolean r) {
        return new Style(mode, red, green, blue, stretch, low, high, classes, division, r, opacity, relief, lines);
    }

    public Style withOpacity(float o) {
        return new Style(mode, red, green, blue, stretch, low, high, classes, division, reversed, o, relief, lines);
    }

    public Style withLines(Lines l) {
        return new Style(mode, red, green, blue, stretch, low, high, classes, division, reversed, opacity, relief, l);
    }

    public Style withRelief(Boolean r) {
        return new Style(mode, red, green, blue, stretch, low, high, classes, division, reversed, opacity, r, lines);
    }
}
