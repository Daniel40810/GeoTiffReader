package com.dan.f3dterrain;

import com.dan.raster.RasterDTO;

import java.util.Arrays;

/**
 * Berechnet und kapselt eine robuste Höhen-Range für ein {@link RasterDTO},
 * auf Basis von Perzentilen statt hartem Min/Max.
 * <p>
 * <b>Warum:</b> Reale DEM/Slope-Raster enthalten häufig einzelne
 * Ausreißer-Pixel (Datenlücken, Kanteneffekte, fehlerhafte Quellzellen), die
 * das echte Min/Max um Größenordnungen verzerren (siehe Phase 1:
 * {@code SH_Topo_Slope.tif} hatte echte Werte bis über 6,5 Mio. bei einem
 * Mittelwert von ~426.000). Mit hartem Min/Max würden sowohl die Farbskala
 * als auch die 3D-Geometrie von wenigen Extrempixeln dominiert.
 * <p>
 * Diese Klasse wird zentral einmal pro Raster berechnet und dann sowohl an
 * {@link com.dan.f3dterrain.F3DColorizer} (Farbnormalisierung) als auch an
 * {@link com.dan.f3dterrain.TerrainMeshBuilder} (Z-Höhen-Clamping) übergeben,
 * damit Farbe und Geometrie konsistent auf derselben Range basieren.
 */
public final class ElevationClipRange {

    private final float clipMin;
    private final float clipMax;
    private final float rawMin;
    private final float rawMax;
    private final double lowPercentile;
    private final double highPercentile;

    private ElevationClipRange(float clipMin, float clipMax, float rawMin, float rawMax,
                                double lowPercentile, double highPercentile) {
        this.clipMin = clipMin;
        this.clipMax = clipMax;
        this.rawMin = rawMin;
        this.rawMax = rawMax;
        this.lowPercentile = lowPercentile;
        this.highPercentile = highPercentile;
    }

    /**
     * Berechnet die Clip-Range über Perzentile (empfohlen für reale Daten).
     * <p>
     * <b>Performance-Hinweis:</b> Sortiert alle gültigen (Nicht-NoData,
     * Nicht-NaN) Werte einmalig ({@code O(n log n)}). Für die in Phase 2
     * vorgesehenen Mesh-Auflösungen (downgesampelt, nicht das volle
     * Rohraster) unkritisch; bei sehr großen Rohrastern (mehrere zehn
     * Millionen Pixel) ggf. auf eine Stichprobe statt Vollscan umstellen.
     *
     * @param raster         Quelle
     * @param lowPercentile  z.B. 2.0 für 2. Perzentil
     * @param highPercentile z.B. 98.0 für 98. Perzentil
     * @return berechnete Clip-Range
     */
    public static ElevationClipRange computePercentile(RasterDTO raster, double lowPercentile, double highPercentile) {
        if (lowPercentile < 0 || highPercentile > 100 || lowPercentile >= highPercentile) {
            throw new IllegalArgumentException(
                    "Ungültige Perzentile: low=" + lowPercentile + ", high=" + highPercentile);
        }

        float[][] heights = raster.getHeightValues();

        int validCount = 0;
        for (float[] row : heights) {
            for (float v : row) {
                if (isValid(v)) validCount++;
            }
        }

        if (validCount == 0) {
            // Kompletter NoData-Raster - Fallback auf 0..0, verhindert Division durch 0 andernorts
            return new ElevationClipRange(0f, 0f, 0f, 0f, lowPercentile, highPercentile);
        }

        float[] valid = new float[validCount];
        int idx = 0;
        float rawMin = Float.MAX_VALUE;
        float rawMax = -Float.MAX_VALUE;
        for (float[] row : heights) {
            for (float v : row) {
                if (isValid(v)) {
                    valid[idx++] = v;
                    if (v < rawMin) rawMin = v;
                    if (v > rawMax) rawMax = v;
                }
            }
        }

        Arrays.sort(valid);

        int lowIndex = (int) Math.floor((lowPercentile / 100.0) * (valid.length - 1));
        int highIndex = (int) Math.ceil((highPercentile / 100.0) * (valid.length - 1));
        lowIndex = Math.max(0, Math.min(valid.length - 1, lowIndex));
        highIndex = Math.max(0, Math.min(valid.length - 1, highIndex));

        float clipMin = valid[lowIndex];
        float clipMax = valid[highIndex];
        if (clipMax <= clipMin) {
            // Degenerierter Fall (z.B. extrem schiefe Verteilung) - vermeide Nullbereich
            clipMax = clipMin + 1f;
        }

        return new ElevationClipRange(clipMin, clipMax, rawMin, rawMax, lowPercentile, highPercentile);
    }

    /**
     * Grenzen für die Darstellung. Höhen erscheinen vom tiefsten bis zum höchsten Punkt, kein Gipfel wird abgeschnitten;
     * nur einzelne Werte, die weit abgesetzt vom Rest liegen (Messfehler, nicht vermerktes NoData), bleiben außen vor.
     * Sind die Werte offenbar keine Höhen, gelten das 2. und das 98. Perzentil.
     */
    public static ElevationClipRange forDisplay(RasterDTO raster) {
        ElevationClipRange middle = computePercentile(raster, 2.0, 98.0);
        if (middle.rawMax <= middle.rawMin) {
            return middle;
        }
        float[] v = sortedTails(raster, middle);
        com.dan.raster.RasterLocation place = raster.getMetadata().getLocation();
        double length = Math.max(place.getGroundWidth(), place.getGroundHeight()) / TerrainMeshBuilder.metresPerValue(raster.getMetadata());
        double gap = Math.max((middle.clipMax - middle.clipMin) / 2.0, length / 10);
        float lo = middle.clipMin;
        float hi = middle.clipMax;
        for (float x : v) {
            if (x > hi && x - hi <= gap) {
                hi = x;
            }
        }
        for (int i = v.length - 1; i >= 0; i--) {
            if (v[i] < lo && lo - v[i] <= gap) {
                lo = v[i];
            }
        }
        ElevationClipRange full = new ElevationClipRange(lo, hi, middle.rawMin, middle.rawMax, 0, 100);
        return Exaggeration.looksLikeElevation(raster, full) ? full : middle;
    }

    /** Die Werte außerhalb der Grenzen, aufsteigend. */
    private static float[] sortedTails(RasterDTO raster, ElevationClipRange middle) {
        float[] out = new float[1024];
        int n = 0;
        for (float[] row : raster.getHeightValues()) {
            for (float x : row) {
                if (isValid(x) && (x < middle.clipMin || x > middle.clipMax)) {
                    if (n == out.length) {
                        out = Arrays.copyOf(out, n * 2);
                    }
                    out[n++] = x;
                }
            }
        }
        out = Arrays.copyOf(out, n);
        Arrays.sort(out);
        return out;
    }

    /** Keine Clip-Wirkung - nutzt das echte Min/Max (0./100. Perzentil). Für saubere, ausreißerfreie Raster. */
    public static ElevationClipRange exact(RasterDTO raster) {
        float[][] heights = raster.getHeightValues();

        float min = Float.MAX_VALUE;
        float max = -Float.MAX_VALUE;
        boolean any = false;
        for (float[] row : heights) {
            for (float v : row) {
                if (isValid(v)) {
                    any = true;
                    if (v < min) min = v;
                    if (v > max) max = v;
                }
            }
        }
        if (!any) {
            return new ElevationClipRange(0f, 0f, 0f, 0f, 0, 100);
        }
        return new ElevationClipRange(min, max, min, max, 0, 100);
    }

    private static boolean isValid(float v) {
        return !Float.isNaN(v) && !Float.isInfinite(v);
    }

    /** Begrenzt einen Höhenwert auf [clipMin, clipMax]. */
    public float clamp(float elevation) {
        if (elevation < clipMin) return clipMin;
        if (elevation > clipMax) return clipMax;
        return elevation;
    }

    /** Normalisiert einen Höhenwert (nach Clamping) auf [0, 1] relativ zur Clip-Range. */
    public float normalize(float elevation) {
        float c = clamp(elevation);
        float span = clipMax - clipMin;
        if (span <= 0f) return 0f;
        return (c - clipMin) / span;
    }

    public float getClipMin() {
        return clipMin;
    }

    public float getClipMax() {
        return clipMax;
    }

    public float getRawMin() {
        return rawMin;
    }

    public float getRawMax() {
        return rawMax;
    }

    public double getLowPercentile() {
        return lowPercentile;
    }

    public double getHighPercentile() {
        return highPercentile;
    }

    /** true, wenn Clipping tatsächlich etwas abschneidet (rawMin/rawMax != clipMin/clipMax). */
    public boolean isClipping() {
        return clipMin > rawMin || clipMax < rawMax;
    }

    @Override
    public String toString() {
        return "ElevationClipRange{" +
                "clip=[" + clipMin + " .. " + clipMax + "]" +
                ", raw=[" + rawMin + " .. " + rawMax + "]" +
                ", percentiles=[" + lowPercentile + " .. " + highPercentile + "]" +
                '}';
    }
}
