package com.dan.raster;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Schreibweise gemessener Längen, Flächen und Rauminhalte, in der Einheit, in der sie sich gut lesen. */
public final class MeasureText {

    private MeasureText() { }

    private static String number(double v, String pattern) {
        DecimalFormatSymbols de = DecimalFormatSymbols.getInstance(Locale.GERMANY);
        de.setMinusSign('−');
        return new DecimalFormat(pattern, de).format(v == 0 ? 0.0 : v);
    }

    /** So viele Nachkommastellen, dass insgesamt rund sechs Ziffern dastehen. */
    private static String digits(double v) {
        double a = Math.abs(v);
        return number(v, a >= 100_000 ? "#,##0" : a >= 10_000 ? "#,##0.0" : a >= 100 ? "#,##0.00" : "0.000");
    }

    /** @param metric {@code false}: gezählt in Zellen, weil die Größe einer Zelle unbekannt ist */
    public static String length(double v, boolean metric) {
        if (v != v) {
            return "–";
        }
        if (!metric) {
            return number(v, "#,##0.0") + " Zellen";
        }
        return Math.abs(v) >= 10_000 ? digits(v / 1000) + " km" : number(v, Math.abs(v) < 10 ? "0.000" : "#,##0.00") + " m";
    }

    public static String area(double v, boolean metric) {
        if (v != v) {
            return "–";
        }
        if (!metric) {
            return number(v, "#,##0.0") + " Zellen";
        }
        return Math.abs(v) >= 1e6 ? digits(v / 1e6) + " km²" : Math.abs(v) >= 10_000 ? digits(v / 1e4) + " ha" : digits(v) + " m²";
    }

    /** @param unit Einheit der Werte, wenn sie keine Länge ist, oder {@code null} für Kubikmeter */
    public static String volume(double v, String unit) {
        if (v != v) {
            return "–";
        }
        double a = Math.abs(v);
        String u = unit == null ? "m³" : unit.isEmpty() ? "m²" : unit + "·m²";
        return a >= 1e9 ? digits(v / 1e9) + " Mrd. " + u : a >= 1e6 ? digits(v / 1e6) + " Mio. " + u : digits(v) + " " + u;
    }

    /** Steigung 1 = 45° als „12,3 % (7,0°)“. */
    public static String slope(double s) {
        return s != s ? "–" : number(100 * s, "0.0") + " % (" + number(Math.toDegrees(Math.atan(s)), "0.0") + "°)";
    }
}
