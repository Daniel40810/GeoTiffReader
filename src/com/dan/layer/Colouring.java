package com.dan.layer;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import com.dan.fdal.color.PaletteDTO;
import com.dan.raster.Appearance;
import com.dan.raster.Raster;
import com.dan.raster.RoundStep;
import com.dan.raster.ValueDistribution;

/**
 * Macht aus den Werten einer Ebene Farben: das Ergebnis von {@link Style},
 * Palette und Wertebereich. Unveränderlich und aus mehreren Threads benutzbar.
 * <p>
 * Farben sind {@code 0xAARRGGBB}; 0 heißt durchsichtig.
 */
public final class Colouring {

    /**
     * Eine Klasse in der Legende.
     *
     * @param low  kleinster Wert; bei einzelnen Werten gleich {@code high}
     * @param high Ende der Klasse, der Wert selbst gehört erst zur nächsten
     */
    public record Step(float low, float high, int rgb) { }

    /**
     * Höhenlinien, wie sie zu zeichnen sind.
     *
     * @param step  Abstand in der Einheit der Werte
     * @param every jede wievielte Linie stärker ist
     * @param style Farbe, Strichstärke, Beschriftung
     */
    public record Contour(double step, int every, Style.Lines style) {

        /** Abstand und Zähllinien für einen Wertebereich; ein eigener Abstand in {@code l} hat Vorrang. */
        public static Contour of(Style.Lines l, ElevationClipRange range) {
            double span = (double) range.getClipMax() - range.getClipMin();
            double step = l.interval() > 0 ? Double.parseDouble(Float.toString(l.interval())) : span > 0 ? RoundStep.atLeast(span / 24) : 1;
            double leading = step / Math.pow(10, Math.floor(Math.log10(step) + 1e-9));
            return new Contour(step, Math.abs(leading - 2.5) < 1e-6 ? 4 : 5, l); // so sind auch die stärkeren Linien runde Höhen
        }
    }

    private static final int SHADES = 2048;
    private static final int OPAQUE = 0xFF000000;

    private final Style style;
    private final ElevationClipRange range;
    /** Farbe über den Bereich, gleichmäßig abgetastet. */
    private final int[] ramp;
    private final List<Step> steps;
    private final float[] borders;
    private final int[] table;
    /** Je Farbe unteres Ende und Faktor auf 0 bis 255. */
    private final float[][] channels;
    private final float alphaScale;
    private Contour contour;

    private Colouring(Style style, ElevationClipRange range, int[] ramp, List<Step> steps, int[] table, float[][] channels, float alphaScale) {
        this.style = style;
        this.range = range;
        this.ramp = ramp;
        this.steps = steps;
        this.table = table;
        this.channels = channels;
        this.alphaScale = alphaScale;
        borders = new float[steps.size()];
        for (int i = 0; i < borders.length; i++) {
            borders[i] = steps.get(i).low;
        }
    }

    /**
     * @param range  Grenzen der Farbskala
     * @param values alle vorkommenden Werte, wenn jeder eine eigene Klasse ist
     */
    static Colouring of(Layer layer, ElevationClipRange range, float[] values) {
        Style s = layer.getStyle();
        Raster raster = layer.getRaster();
        Appearance look = raster.getMetadata().getAppearance();
        PaletteDTO p = layer.getPalette();
        int[] ramp = new int[SHADES];
        for (int i = 0; i < SHADES; i++) {
            ramp[i] = colour(p, (float) i / (SHADES - 1), s.reversed());
        }
        if (s.mode() == Style.Mode.PICTURE && layer.getPicture() != null) {
            float[][] c = new float[3][];
            for (int i = 0; i < 3; i++) {
                ElevationClipRange r = channel(s, layer.getPicture().getBand(i), look);
                float span = r.getClipMax() - r.getClipMin();
                c[i] = new float[] {r.getClipMin(), span > 0 ? 255 / span : 0};
            }
            Raster alpha = layer.getPicture().getAlpha();
            // 8 Bit: 255 deckt ganz; 16 Bit: nach dem größten vorkommenden Wert
            float full = look.bytes() ? 255 : alpha == null ? 1 : alpha.getDistribution().getMax() > 255 ? 65535 : 255;
            return new Colouring(s, channel(s, raster, look), ramp, List.of(), null, c, 1 / full);
        }
        if (s.mode() == Style.Mode.TABLE && look.colourTable() != null) {
            List<Step> present = new ArrayList<>();
            for (float v : values) {
                int i = (int) v;
                if (i >= 0 && i < look.colourTable().length) {
                    present.add(new Step(v, v, OPAQUE | look.colourTable()[i]));
                }
            }
            return new Colouring(s, range, ramp, present, look.colourTable(), null, 1);
        }
        Colouring c = new Colouring(s, range, ramp, s.mode() == Style.Mode.CLASSES ? classes(s, raster, range, p, values) : List.of(), null, null, 1);
        c.contour = s.mode() == Style.Mode.LINES ? Contour.of(s.lines(), range) : null;
        return c;
    }

    /** Ein stufenloser Verlauf der Palette, ohne Ebene. */
    public static Colouring ramp(PaletteDTO palette, ElevationClipRange range) {
        int[] ramp = new int[SHADES];
        for (int i = 0; i < SHADES; i++) {
            ramp[i] = colour(palette, (float) i / (SHADES - 1), false);
        }
        return new Colouring(Style.PLAIN, range, ramp, List.of(), null, null, 1);
    }

    private static int colour(PaletteDTO p, float t, boolean reversed) {
        return OPAQUE | p.colorAt(reversed ? 1 - t : t).toColor().getRGB();
    }

    /** Grenzen eines Farbbandes. Bilder aus Bytes bleiben ohne Zutun, wie sie sind. */
    private static ElevationClipRange channel(Style s, Raster r, Appearance look) {
        return switch (s.stretch()) {
            case AUTO -> look.bytes() ? ElevationClipRange.between(0, 255, r) : ElevationClipRange.computePercentile(r, 2, 98);
            default -> rangeFor(s, r, null);
        };
    }

    /**
     * Die Grenzen, die der Stil vorgibt.
     *
     * @param automatic was ohne Vorgabe gilt
     */
    static ElevationClipRange rangeFor(Style s, Raster r, ElevationClipRange automatic) {
        return switch (s.stretch()) {
            case AUTO -> automatic;
            case FULL -> ElevationClipRange.exact(r);
            case CUT -> ElevationClipRange.computePercentile(r, 2, 98);
            case MANUAL -> ElevationClipRange.between(s.low(), s.high(), r);
        };
    }

    // ------------------------------------------------------------------ Klassen

    private static List<Step> classes(Style s, Raster raster, ElevationClipRange range, PaletteDTO p, float[] values) {
        if (s.division() == Style.Division.VALUES) {
            List<Step> out = new ArrayList<>();
            for (int i = 0; i < values.length; i++) {
                out.add(new Step(values[i], values[i], colour(p, values.length == 1 ? 0.5f : (float) i / (values.length - 1), s.reversed())));
            }
            return out;
        }
        double low = range.getClipMin();
        double high = range.getClipMax();
        double[] b = switch (s.division()) {
            case ROUND -> rounded(low, high, s.classes());
            case COUNT -> counted(raster.getDistribution(), low, high, s.classes());
            default -> even(low, high, s.classes());
        };
        List<Step> out = new ArrayList<>();
        int n = b.length - 1;
        for (int i = 0; i < n; i++) {
            out.add(new Step((float) b[i], (float) b[i + 1], colour(p, n == 1 ? 0.5f : (float) i / (n - 1), s.reversed())));
        }
        return out;
    }

    private static double[] even(double low, double high, int n) {
        double[] b = new double[n + 1];
        for (int i = 0; i <= n; i++) {
            b[i] = low + (high - low) * i / n;
        }
        return b;
    }

    /** Vielfache von 1, 2, 2,5 oder 5 mal einer Zehnerpotenz, höchstens {@code n} Klassen. */
    private static double[] rounded(double low, double high, int n) {
        if (!(high > low)) {
            return new double[] {low, high};
        }
        double step = RoundStep.atLeast((high - low) / n);
        while (Math.ceil(high / step - 1e-9) - Math.floor(low / step + 1e-9) > n) {
            step = RoundStep.atLeast(step * 1.01);
        }
        double from = Math.floor(low / step + 1e-9);
        int count = (int) Math.max(1, Math.ceil(high / step - 1e-9) - from);
        double[] b = new double[count + 1];
        for (int i = 0; i <= count; i++) {
            b[i] = (from + i) * step;
        }
        return b;
    }

    private static double[] counted(ValueDistribution d, double low, double high, int n) {
        double[] b = new double[n + 1];
        int k = 0;
        b[k++] = low;
        for (int i = 1; i < n; i++) {
            double v = d.percentile(100.0 * i / n);
            if (v > b[k - 1] && v < high) {
                b[k++] = v; // häufige Werte können mehrere Klassen füllen, die fallen dann zusammen
            }
        }
        b[k++] = high;
        return Arrays.copyOf(b, k);
    }

    // ------------------------------------------------------------------ Farben

    /** Farbe zu einem Wert. */
    public int argb(float v) {
        if (v != v) {
            return 0;
        }
        if (table != null) {
            int i = (int) v;
            return i >= 0 && i < table.length ? OPAQUE | table[i] : 0;
        }
        if (borders.length > 0) {
            int i = Arrays.binarySearch(borders, v);
            if (style.division() == Style.Division.VALUES) {
                // Ein seltener Wert, der in der Übersicht fehlt, bekommt trotzdem eine eigene Farbe
                return i >= 0 ? steps.get(i).rgb : ramp[(int) (Math.abs(v * 0.618033988749895) % 1 * (SHADES - 1))];
            }
            return steps.get(Math.max(0, i >= 0 ? i : -i - 2)).rgb;
        }
        return ramp[(int) (range.normalize(v) * (SHADES - 1) + 0.5f)];
    }

    /** Farbe aus drei Bändern; leer ist sie nur, wenn in allen dreien nichts steht. */
    public int argb(float r, float g, float b, float alpha) {
        if (r != r && g != g && b != b) {
            return 0;
        }
        int a = alpha != alpha ? 0 : Math.round(Math.max(0, Math.min(1, alpha * alphaScale)) * 255);
        return a << 24 | channel(0, r) << 16 | channel(1, g) << 8 | channel(2, b);
    }

    private int channel(int i, float v) {
        if (v != v) {
            return 0;
        }
        float c = (v - channels[i][0]) * channels[i][1];
        return c <= 0 ? 0 : c >= 255 ? 255 : (int) (c + 0.5f);
    }

    /** {@code true}: {@link #argb(float, float, float, float)} gilt. */
    public boolean isPicture() { return channels != null; }

    /** {@code true}: Zwischen zwei Zellen gibt es keine Übergänge. */
    public boolean isDiscrete() { return table != null || borders.length > 0 && style.division() == Style.Division.VALUES; }

    /** {@code true}: Die Farbe läuft stufenlos über den Wertebereich. */
    public boolean isRamp() { return channels == null && table == null && borders.length == 0 && contour == null; }

    /** {@code true}: Jede Zelle mit einem Wert bekommt eine deckende Farbe. */
    public boolean isFilling() { return channels == null && table == null && contour == null; }

    /** Die Höhenlinien, oder {@code null}, wenn die Ebene Flächen zeigt. */
    public Contour getContour() { return contour; }

    public Style getStyle() { return style; }

    public ElevationClipRange getRange() { return range; }

    /** Alle Klassen, die kleinste zuerst; leer bei Verlauf und Farbbild. */
    public List<Step> getSteps() { return steps; }

    /** Farbe an einer Stelle des Verlaufs, 0 bis 1. */
    public int getRamp(float t) {
        return ramp[(int) (Math.max(0, Math.min(1, t)) * (SHADES - 1) + 0.5f)];
    }
}
