package com.dan.raster;

import java.util.List;

/**
 * Eine Auswertung des Geländes: was aus den Höhen gerechnet wird und wie.
 * Jede Zelle ergibt sich aus ihr selbst und ihren acht Nachbarn; gerechnet wird
 * auf dem vollen Raster und mit der Größe der Zellen am Boden.
 *
 * @param variant  welches Maß; passt es nicht zur Art, gilt deren erstes
 * @param gradient wie die Neigung aus den Nachbarn folgt, nur bei {@link Kind#usesGradient}
 * @param azimuth  Richtung, aus der das Licht kommt, 0 bis 359; nur bei der Schummerung
 * @param altitude Höhe des Lichts über dem Horizont, 0 bis 90
 * @param factor   Überhöhung für die Schummerung, 1 = maßstäblich
 */
public record Analysis(Kind kind, Variant variant, Gradient gradient, int azimuth, int altitude, float factor) implements Step {

    public enum Kind {
        SLOPE("Hangneigung", Variant.DEGREES, Variant.PERCENT),
        ASPECT("Hangrichtung", Variant.DIRECTION),
        HILLSHADE("Schummerung", Variant.SINGLE, Variant.COMBINED, Variant.MULTIPLE, Variant.SOFT),
        ROUGHNESS("Rauheit", Variant.RANGE, Variant.RILEY, Variant.WILSON),
        POSITION("Lageindex", Variant.TPI),
        CURVATURE("Krümmung", Variant.PROFILE, Variant.TANGENT, Variant.MEAN);

        private final String title;
        private final List<Variant> variants;

        Kind(String title, Variant... variants) {
            this.title = title;
            this.variants = List.of(variants);
        }

        /** Was sich rechnen lässt, das übliche Maß zuerst. */
        public List<Variant> variants() { return variants; }

        public boolean usesGradient() { return this == SLOPE || this == ASPECT || this == HILLSHADE; }

        /** {@code true}: Die Werte liegen um null herum, beide Vorzeichen zählen gleich. */
        public boolean isSigned() { return this == POSITION || this == CURVATURE; }

        @Override
        public String toString() { return title; }
    }

    public enum Variant {
        DEGREES("In Grad", "0 = eben, 90 = senkrecht"),
        PERCENT("In Prozent", "Meter Anstieg auf 100 Meter"),
        DIRECTION("In Grad", "Wohin der Hang abfällt: 0 = Norden, 90 = Osten; ebene Zellen bleiben leer"),
        SINGLE("Eine Lichtquelle", "Wie viel Licht aus der gewählten Richtung auf den Hang fällt"),
        COMBINED("Licht und Neigung", "Steile Hänge werden zusätzlich dunkler"),
        MULTIPLE("Vier Lichtquellen", "Licht aus Südwest, West, Nordwest und Nord; kein Hang verschwindet im Schatten"),
        SOFT("Weich", "Nur Hänge auf der Schattenseite werden dunkler, Ebenen bleiben hell"),
        RANGE("Spannweite", "Höchster minus tiefster Wert unter der Zelle und ihren Nachbarn"),
        RILEY("Unebenheit nach Riley (TRI)", "Wurzel aus der Summe der quadrierten Unterschiede zu den acht Nachbarn"),
        WILSON("Unebenheit nach Wilson (TRI)", "Mittlerer Unterschied zu den acht Nachbarn, ohne Vorzeichen"),
        TPI("Lageindex (TPI)", "Höhe über dem Mittel der acht Nachbarn: positiv auf Rücken, negativ in Rinnen"),
        PROFILE("In Fallrichtung", "Positiv, wo der Hang nach unten steiler wird, negativ, wo er ausläuft"),
        TANGENT("Quer zum Hang", "Positiv auf Rücken, negativ in Rinnen und Tälern"),
        MEAN("Mittlere Krümmung", "Mittel aller Richtungen: positiv auf Kuppen, negativ in Mulden");

        private final String title;
        private final String hint;

        Variant(String title, String hint) {
            this.title = title;
            this.hint = hint;
        }

        /** Was die Werte bedeuten, in einem Satz. */
        public String hint() { return hint; }

        @Override
        public String toString() { return title; }
    }

    /** Wie die Neigung aus den Nachbarn folgt. */
    public enum Gradient {
        HORN("Nach Horn", "Aus allen acht Nachbarn, gut für raues Gelände; so rechnen auch GDAL, QGIS und ArcGIS"),
        ZEVENBERGEN_THORNE("Nach Zevenbergen und Thorne", "Nur aus den vier direkten Nachbarn, gut für glattes Gelände");

        private final String title;
        private final String hint;

        Gradient(String title, String hint) {
            this.title = title;
            this.hint = hint;
        }

        public String hint() { return hint; }

        @Override
        public String toString() { return title; }
    }

    public Analysis {
        variant = variant != null && kind.variants.contains(variant) ? variant : kind.variants.get(0);
        gradient = gradient == null ? Gradient.HORN : gradient;
        azimuth = Math.floorMod(azimuth, 360);
        altitude = Math.max(0, Math.min(90, altitude));
        factor = factor > 0 && factor <= 1000 ? factor : 1;
    }

    /** Wie üblich: erstes Maß, nach Horn, Licht aus Nordwest. */
    public static Analysis of(Kind kind) {
        return new Analysis(kind, null, Gradient.HORN, 315, 45, 1);
    }

    public Analysis withVariant(Variant v) {
        return new Analysis(kind, v, gradient, azimuth, altitude, factor);
    }

    public Analysis withGradient(Gradient g) {
        return new Analysis(kind, variant, g, azimuth, altitude, factor);
    }

    public Analysis withLight(int from, int height) {
        return new Analysis(kind, variant, gradient, from, height, factor);
    }

    public Analysis withFactor(float f) {
        return new Analysis(kind, variant, gradient, azimuth, altitude, f);
    }

    /** {@code true}: Die Richtung des Lichts lässt sich wählen. */
    public boolean usesAzimuth() { return kind == Kind.HILLSHADE && variant != Variant.MULTIPLE; }

    /** {@code true}: Die Höhe des Lichts lässt sich wählen. */
    public boolean usesAltitude() { return kind == Kind.HILLSHADE && variant != Variant.SOFT; }

    /** {@code true}: Die Werte sind Richtungen; nach 359 kommt 0. */
    public boolean isAngle() { return kind == Kind.ASPECT; }

    /** Einheit des Ergebnisses. */
    public String unit(String sourceUnit) {
        return switch (kind) {
            case SLOPE -> variant == Variant.PERCENT ? "%" : "°";
            case ASPECT -> "°";
            case HILLSHADE -> "";
            case ROUGHNESS, POSITION -> sourceUnit;
            case CURVATURE -> "1/m";
        };
    }

    Mix mix() { return isAngle() ? Mix.ANGLE : Mix.MEAN; }

    /** Eine Schummerung ist ein Graustufenbild aus Bytes, alles andere sind Messwerte. */
    Appearance appearance() {
        return kind == Kind.HILLSHADE ? new Appearance(null, -1, null, true, false, true) : Appearance.PLAIN;
    }

    /** Ein Wert mit so vielen Stellen, wie er hergibt. */
    String format(double v) {
        if (!(Math.abs(v) <= Double.MAX_VALUE) || v == 0) {
            return FileReport.number(v);
        }
        double unit = switch (kind) {
            case SLOPE -> 0.01;
            case ASPECT -> 0.1;
            case HILLSHADE -> 1;
            case ROUGHNESS, POSITION -> 0.001;
            case CURVATURE -> Math.pow(10, Math.floor(Math.log10(Math.abs(v))) - 2);
        };
        // Erst teilen, dann runden: So entsteht 0,07 und nicht 0,07000000000000001
        double per = Math.rint(1 / unit);
        return FileReport.number(per >= 1 ? Math.rint(v * per) / per : Math.rint(v / unit) * unit);
    }
}
