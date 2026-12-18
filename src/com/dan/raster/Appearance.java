package com.dan.raster;

import java.io.IOException;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import com.dan.geotiff.CellType;
import com.dan.geotiff.RasterSource;

/**
 * Was eine Datei darüber verrät, wie sie aussehen soll.
 *
 * @param colourBands die Bänder für Rot, Grün und Blau, ab 0, oder {@code null}, wenn es kein Farbbild ist
 * @param alphaBand   Band mit der Deckkraft oder -1
 * @param colourTable Farbe je Wert (0xRRGGBB) oder {@code null}
 * @param greyImage   ein Graustufenbild, also Helligkeiten und keine Messwerte
 * @param whiteIsZero der Wert 0 steht für Weiß
 * @param bytes       jede Zelle ist ein Byte, 0 bis 255
 */
public record Appearance(int[] colourBands, int alphaBand, int[] colourTable, boolean greyImage, boolean whiteIsZero, boolean bytes) {

    /** Ein Raster, über das nichts bekannt ist. */
    public static final Appearance PLAIN = new Appearance(null, -1, null, false, false, false);

    private static final Pattern NOT_VISIBLE = Pattern.compile("edge|kante|infra|nir|swir");

    public static Appearance of(RasterSource f) throws IOException {
        int n = f.getBandCount();
        CellType type = f.getCellType();
        int alpha = -1;
        for (int b = 0; b < n; b++) {
            if (f.getBandMeaning(b).equals("Alpha") || f.getMetadata().getColour(b).equalsIgnoreCase("Alpha")) {
                alpha = b;
            }
        }
        boolean bytes = type.kind() == CellType.Kind.UNSIGNED && type.bits() == 8;
        boolean words = type.kind() == CellType.Kind.UNSIGNED && type.bits() <= 16;
        int[] colours = colours(f, n - (alpha >= 0 ? 1 : 0), words);
        if (colours == null && bytes && n == 2 && alpha == 1) {
            colours = new int[3]; // Grau mit Deckkraft
        }
        boolean measured = !f.getMetadata().getUnit(0).isEmpty() || f.getMetadata().getScale(0) != 1 || f.getMetadata().getOffset(0) != 0;
        return new Appearance(colours, alpha, f.getColorTable(), bytes && n == 1 && f.getColorTable() == null && !measured, f.isWhiteZero(), bytes);
    }

    private static int[] colours(RasterSource f, int bands, boolean words) {
        if (bands < 3) {
            return null;
        }
        if (f.isColourImage()) {
            return new int[] {0, 1, 2};
        }
        int[] named = named(f, bands, "red|rot|rouge", "green|grün|gruen|vert", "blue|blau|bleu");
        if (named == null) {
            // So heißen die sichtbaren Bänder bei Sentinel-2 und bei Landsat 8 und 9
            named = named(f, bands, "(sr_)?b0?4", "(sr_)?b0?3", "(sr_)?b0?2");
        }
        return named != null ? named : words ? new int[] {0, 1, 2} : null;
    }

    private static int[] named(RasterSource f, int bands, String... patterns) {
        int[] out = new int[3];
        for (int i = 0; i < 3; i++) {
            Predicate<String> p = Pattern.compile("(^|[^a-zäöü0-9])(" + patterns[i] + ")($|[^a-zäöü0-9])").asPredicate();
            out[i] = -1;
            for (int b = 0; b < bands && out[i] < 0; b++) {
                String name = f.getMetadata().getDescription(b).toLowerCase(Locale.ROOT);
                String colour = f.getMetadata().getColour(b).toLowerCase(Locale.ROOT);
                if (p.test(name) && !NOT_VISIBLE.matcher(name).find() || p.test(colour)) {
                    out[i] = b;
                }
            }
            if (out[i] < 0) {
                return null;
            }
        }
        return out;
    }
}
