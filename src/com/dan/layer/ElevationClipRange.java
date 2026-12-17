package com.dan.layer;

import com.dan.raster.Analysis;
import com.dan.raster.Raster;
import com.dan.raster.RasterLocation;
import com.dan.raster.RasterMetadataDTO;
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
     * Sind die Werte offenbar keine Höhen, gelten das 2. und das 98. Perzentil. Richtungen reichen immer einmal im Kreis,
     * und wo beide Vorzeichen gleich viel zählen, liegt die Null in der Mitte.
     */
    public static ElevationClipRange forDisplay(Raster raster) {
        if (raster.getMetadata().getAppearance().greyImage()) {
            // Ein Bild bleibt, wie es ist; nur ein sehr flaues wird gespreizt
            ElevationClipRange all = exact(raster);
            return all.rawMax - all.rawMin < 64 ? all : between(0, 255, raster);
        }
        Analysis analysis = raster.getMetadata().getAnalysis();
        if (analysis != null && analysis.isAngle()) {
            return between(0, 360, raster);
        }
        ElevationClipRange middle = computePercentile(raster, 2, 98);
        if (isTwoSided(raster)) {
            middle = computePercentile(raster, 0.1, 99.9); // was sich geändert hat, ist meist nur ein kleiner Teil
        }
        if (analysis != null && analysis.kind().isSigned() || isTwoSided(raster)) {
            float most = Math.max(Math.abs(middle.clipMin), Math.abs(middle.clipMax));
            return most > 0 ? between(-most, most, raster) : middle;
        }
        if (middle.rawMax <= middle.rawMin) {
            return middle;
        }
        RasterLocation place = raster.getMetadata().getLocation();
        double length = Math.max(place.getGroundWidth(), place.getGroundHeight()) / metresPerValue(raster.getMetadata());
        double gap = Math.max((middle.clipMax - middle.clipMin) / 2.0, length / 10);
        ValueDistribution d = raster.getDistribution();
        ElevationClipRange full = new ElevationClipRange(d.descend(middle.clipMin, gap), d.climb(middle.clipMax, gap), middle.rawMin, middle.rawMax);
        return full.looksLikeElevation(raster) ? full : middle;
    }

    /** {@code true}: Das Ergebnis einer Formel reicht nach beiden Seiten der Null ähnlich weit, etwa der Unterschied zweier Gelände. */
    static boolean isTwoSided(Raster raster) {
        if (!raster.getMetadata().isFormula() || raster.getDistribution().getCount() == 0) {
            return false;
        }
        double low = -raster.getDistribution().percentile(0.1);
        double high = raster.getDistribution().percentile(99.9);
        return low > 0 && high > 0 && Math.min(low, high) > 0.1 * Math.max(low, high);
    }

    /** Feste Grenzen. */
    public static ElevationClipRange between(float low, float high, Raster raster) {
        ValueDistribution d = raster.getDistribution();
        return new ElevationClipRange(low, high, d.getMin(), d.getMax());
    }

    /** Vom kleinsten bis zum größten Wert. */
    public static ElevationClipRange exact(Raster raster) {
        ValueDistribution d = raster.getDistribution();
        return new ElevationClipRange(d.getMin(), d.getMax(), d.getMin(), d.getMax());
    }

    /** Eine gemeinsame Skala für beide; welche Werte Ausreißer sind, bleibt dabei erhalten. */
    public ElevationClipRange union(ElevationClipRange o) {
        return new ElevationClipRange(Math.min(clipMin, o.clipMin), Math.max(clipMax, o.clipMax), Math.min(rawMin, o.rawMin), Math.max(rawMax, o.rawMax));
    }

    /** Meter je Wert; Werte ohne Längeneinheit (Prozent, Grad Celsius) werden wie Meter gezeichnet. */
    public static double metresPerValue(RasterMetadataDTO meta) {
        double m = meta.getMetresPerValue();
        return Double.isNaN(m) ? 1 : m;
    }

    /** Höhenunterschied zwischen den Grenzen, geteilt durch die längere Seite des Rasters. */
    public double relief(Raster raster) {
        RasterLocation place = raster.getMetadata().getLocation();
        return (double) (clipMax - clipMin) * metresPerValue(raster.getMetadata()) / Math.max(place.getGroundWidth(), place.getGroundHeight());
    }

    /**
     * {@code false}: Die Werte sind vermutlich keine Höhen – sie sind das Ergebnis einer Auswertung, haben eine andere
     * Einheit, oder ihr Unterschied wäre größer als das ganze Raster lang ist.
     */
    public boolean looksLikeElevation(Raster raster) {
        RasterMetadataDTO m = raster.getMetadata();
        return m.getAnalysis() == null && !Double.isNaN(m.getMetresPerValue()) && relief(raster) < 1.5;
    }

    /** {@code true}: Breite, Tiefe und Höhe sind in Metern bekannt, ein Faktor 1 ist wirklich maßstäblich. */
    public boolean hasScale(Raster raster) {
        return raster.getMetadata().getLocation().isMetric() && looksLikeElevation(raster);
    }

    /** Begrenzt einen Wert auf die Farbskala. */
    public float clamp(float value) {
        return Math.max(clipMin, Math.min(clipMax, value));
    }

    /**
     * Begrenzt einen Wert für das Netz. Solange keine Ausreißer bekannt sind, darf er die Grenzen etwas überschreiten:
     * Sie können aus einer Stichprobe stammen, der nicht jeder Gipfel angehört.
     */
    public float clampHeight(float value) {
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
