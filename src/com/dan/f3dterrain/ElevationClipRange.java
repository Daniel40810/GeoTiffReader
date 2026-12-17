package com.dan.f3dterrain;

import com.dan.raster.Raster;
import com.dan.raster.RasterLocation;
import com.dan.raster.ValueDistribution;

/**
 * Die Grenzen der Darstellung: Zwischen ihnen läuft die Farbskala, und
 * Ausreißer dahinter ragen nicht als Nadeln aus dem Gelände. Netz und Farbe
 * benutzen dieselben Grenzen.
 */
public final class ElevationClipRange {

    private final float clipMin;
    private final float clipMax;
    private final float rawMin;
    private final float rawMax;

    private ElevationClipRange(float clipMin, float clipMax, float rawMin, float rawMax) {
        this.clipMin = clipMin;
        this.clipMax = clipMax;
        this.rawMin = rawMin;
        this.rawMax = rawMax;
    }

    /** Grenzen beim unteren und oberen Perzentil, etwa 2 und 98. */
    public static ElevationClipRange computePercentile(Raster raster, double low, double high) {
        if (low < 0 || high > 100 || low >= high) {
            throw new IllegalArgumentException("Ungültige Perzentile: " + low + ", " + high);
        }
        ValueDistribution d = raster.getDistribution();
        float a = d.percentile(low);
        float b = d.percentile(high);
        return new ElevationClipRange(a, b > a || d.getCount() == 0 ? b : a + 1f, d.getMin(), d.getMax());
    }

    /**
     * Grenzen für die Darstellung. Höhen erscheinen vom tiefsten bis zum höchsten Punkt, kein Gipfel wird abgeschnitten;
     * nur einzelne Werte, die weit abgesetzt vom Rest liegen (Messfehler, nicht vermerktes NoData), bleiben außen vor.
     * Sind die Werte offenbar keine Höhen, gelten das 2. und das 98. Perzentil.
     */
    public static ElevationClipRange forDisplay(Raster raster) {
        ElevationClipRange middle = computePercentile(raster, 2, 98);
        if (middle.rawMax <= middle.rawMin) {
            return middle;
        }
        RasterLocation place = raster.getMetadata().getLocation();
        double length = Math.max(place.getGroundWidth(), place.getGroundHeight()) / TerrainMeshBuilder.metresPerValue(raster.getMetadata());
        double gap = Math.max((middle.clipMax - middle.clipMin) / 2.0, length / 10);
        ValueDistribution d = raster.getDistribution();
        ElevationClipRange full = new ElevationClipRange(d.descend(middle.clipMin, gap), d.climb(middle.clipMax, gap), middle.rawMin, middle.rawMax);
        return Exaggeration.looksLikeElevation(raster, full) ? full : middle;
    }

    /** Vom kleinsten bis zum größten Wert. */
    public static ElevationClipRange exact(Raster raster) {
        ValueDistribution d = raster.getDistribution();
        return new ElevationClipRange(d.getMin(), d.getMax(), d.getMin(), d.getMax());
    }

    /** Begrenzt einen Wert auf die Farbskala. */
    public float clamp(float value) {
        return Math.max(clipMin, Math.min(clipMax, value));
    }

    /**
     * Begrenzt einen Wert für das Netz. Solange keine Ausreißer bekannt sind, darf er die Grenzen etwas überschreiten:
     * Sie können aus einer Stichprobe stammen, der nicht jeder Gipfel angehört.
     */
    float clampHeight(float value) {
        float slack = isClipping() ? 0 : (clipMax - clipMin) / 4;
        return Math.max(clipMin - slack, Math.min(clipMax + slack, value));
    }

    /** Lage eines Wertes auf der Farbskala, 0 bis 1. */
    public float normalize(float value) {
        float span = clipMax - clipMin;
        return span <= 0f ? 0f : (clamp(value) - clipMin) / span;
    }

    public float getClipMin() { return clipMin; }

    public float getClipMax() { return clipMax; }

    public float getRawMin() { return rawMin; }

    public float getRawMax() { return rawMax; }

    /** {@code true}: Es gibt Werte außerhalb der Grenzen. */
    public boolean isClipping() {
        return clipMin > rawMin || clipMax < rawMax;
    }

    @Override
    public String toString() {
        return "ElevationClipRange{" + clipMin + " .. " + clipMax + ", vorhanden " + rawMin + " .. " + rawMax + '}';
    }
}
