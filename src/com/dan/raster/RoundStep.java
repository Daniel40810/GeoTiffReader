package com.dan.raster;

/** Runde Schrittweiten für Skalen, Klassen und Höhenlinien. */
public final class RoundStep {

    private static final double[] FACTORS = {1, 2, 2.5, 5, 10};

    private RoundStep() { }

    /** Die kleinste Schrittweite aus 1, 2, 2,5 oder 5 mal einer Zehnerpotenz, die nicht kleiner ist als {@code least}. */
    public static double atLeast(double least) {
        double power = Math.pow(10, Math.floor(Math.log10(least)));
        for (double f : FACTORS) {
            if (f * power >= least * (1 - 1e-9)) {
                return f * power;
            }
        }
        return 10 * power;
    }

    /** Die größte runde Schrittweite, die kleiner ist als {@code most}. */
    public static double below(double most) {
        double power = Math.pow(10, Math.floor(Math.log10(most)) - 1);
        double best = power;
        for (double p = power; p < 100 * power; p *= 10) {
            for (double f : FACTORS) {
                best = f * p < most * (1 - 1e-6) ? f * p : best;
            }
        }
        return best;
    }
}
