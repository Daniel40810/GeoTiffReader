package com.dan.f3dterrain;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

import com.dan.raster.RasterDTO;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;

/**
 * Die Überhöhung: 1 heißt maßstäblich, das Gelände steht dann so im Bild, wie
 * es ist. Flache Landschaften sind so kaum zu erkennen, deshalb schlägt
 * {@link #suggest} einen Faktor vor, der zum Gelände passt.
 */
public final class Exaggeration {

    /** Anteil der längeren Seite, den das Relief mit dem vorgeschlagenen Faktor etwa einnimmt. */
    private static final double TARGET_RELIEF = 0.17;

    /** Stufen des Reglers je Zehnerpotenz. */
    private static final int STEPS = 100;

    private Exaggeration() { }

    /** Unterschied zwischen unterer und oberer Grenze der Darstellung, geteilt durch die längere Seite des Rasters. */
    static double relief(RasterDTO raster, ElevationClipRange clip) {
        RasterMetadataDTO meta = raster.getMetadata();
        RasterLocation place = meta.getLocation();
        return (double) (clip.getClipMax() - clip.getClipMin()) * TerrainMeshBuilder.metresPerValue(meta)
                / Math.max(place.getGroundWidth(), place.getGroundHeight());
    }

    /**
     * {@code false}: Die Werte sind vermutlich keine Höhen – sie haben eine andere Einheit, oder ihr Unterschied wäre
     * größer als das ganze Raster lang ist.
     */
    public static boolean looksLikeElevation(RasterDTO raster, ElevationClipRange clip) {
        return !Double.isNaN(raster.getMetadata().getMetresPerValue()) && relief(raster, clip) < 1.5;
    }

    /** {@code true}: Breite, Tiefe und Höhe sind in Metern bekannt, ein Faktor 1 ist wirklich maßstäblich. */
    public static boolean hasScale(RasterDTO raster, ElevationClipRange clip) {
        return raster.getMetadata().getLocation().isMetric() && looksLikeElevation(raster, clip);
    }

    /** Ein glatter Faktor, mit dem das Relief gut zu erkennen ist; Höhen werden nie unter 1 gestaucht. */
    public static float suggest(RasterDTO raster, ElevationClipRange clip) {
        double r = relief(raster, clip);
        if (!(r > 0) || Double.isInfinite(r) || raster.getMetadata().getMinValue() == raster.getMetadata().getMaxValue()) {
            return 1;
        }
        double f = Math.min(1e6, TARGET_RELIEF / r);
        if (f < 1 && looksLikeElevation(raster, clip)) {
            return 1;
        }
        double power = Math.pow(10, Math.floor(Math.log10(f)));
        double best = 1;
        for (double m : new double[] {1, 1.5, 2, 3, 4, 5, 6, 8, 10}) {
            if (Math.abs(Math.log(f / power / m)) < Math.abs(Math.log(f / power / best))) {
                best = m;
            }
        }
        return (float) (best * power);
    }

    /** Kleinster und größter Reglerwert: Vorschlag und 1 liegen immer dazwischen, mit einer Zehnerpotenz Luft. */
    static int[] sliderRange(float suggested) {
        return new int[] {(int) Math.floor(STEPS * (Math.min(0, Math.log10(suggested)) - 1)),
            (int) Math.ceil(STEPS * (Math.max(0, Math.log10(suggested)) + 1))};
    }

    static int toSlider(float exaggeration) {
        return (int) Math.round(STEPS * Math.log10(exaggeration));
    }

    /** Auf zwei gültige Stellen gerundet. */
    static float fromSlider(int value) {
        double f = Math.pow(10, value / (double) STEPS);
        double unit = Math.pow(10, Math.floor(Math.log10(f)) - 1);
        return (float) (Math.round(f / unit) * unit);
    }

    /** „maßstäblich“, „3-fach“, „0,0015-fach“. */
    public static String format(float f) {
        if (f == 1) {
            return "maßstäblich";
        }
        DecimalFormat d = new DecimalFormat("#,##0.##########", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        double unit = Math.pow(10, Math.floor(Math.log10(f)) - 2);
        return d.format(Math.round(f / unit) * unit) + "-fach";
    }
}
