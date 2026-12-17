package com.dan.raster;

/** Wie aus vielen Zellen eine wird, wenn das Raster kleiner gezeigt wird, als es ist. */
enum Mix {
    /** Der Mittelwert. */
    MEAN,
    /** Die mittlere Zelle: Zwischen zwei Klassen oder Farbnummern gibt es keinen Mittelwert. */
    NEAREST,
    /** Die mittlere Richtung: Zwischen 350° und 10° liegt Norden, nicht Süden. */
    ANGLE;

    private static final int STEPS = 16;
    private static final float[] COS = new float[360 * STEPS + 1];
    private static final float[] SIN = new float[360 * STEPS + 1];

    static {
        for (int i = 0; i < COS.length; i++) {
            COS[i] = (float) Math.cos(Math.toRadians((double) i / STEPS));
            SIN[i] = (float) Math.sin(Math.toRadians((double) i / STEPS));
        }
    }

    /** Anteil nach Norden einer Richtung von 0 bis 360 Grad, auf 1/16 Grad genau. */
    static float north(float degrees) {
        return COS[(int) (degrees * STEPS + 0.5f)];
    }

    static float east(float degrees) {
        return SIN[(int) (degrees * STEPS + 0.5f)];
    }

    /** Richtung aus den Summen ihrer Anteile, 0 bis unter 360; {@code NaN}, wenn sie sich aufheben. */
    static float direction(double north, double east) {
        if (!(north * north + east * east > 1e-12)) {
            return Float.NaN;
        }
        float a = (float) Math.toDegrees(Math.atan2(east, north));
        a = a < 0 ? a + 360 : a;
        return a >= 360 ? 0 : a;
    }
}
