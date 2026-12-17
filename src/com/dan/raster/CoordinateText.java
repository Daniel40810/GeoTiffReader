package com.dan.raster;

import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.dan.crs.Crs;

/** Schreibweise von Koordinaten: auf zwei Arten lesen, einheitlich ausgeben. */
public final class CoordinateText {

    private static final Pattern DMS = Pattern.compile(
            "([+\\-−]?\\d+(?:[.,]\\d+)?)\\s*°?\\s*(?:(\\d+(?:[.,]\\d+)?)\\s*['′’]\\s*)?(?:(\\d+(?:[.,]\\d+)?)\\s*(?:\"|″|''|”)\\s*)?");

    private static final String[] DIRECTIONS = {"Norden", "Nordosten", "Osten", "Südosten", "Süden", "Südwesten", "Westen", "Nordwesten"};

    private CoordinateText() { }

    /** Name der nächsten Himmelsrichtung; 0 = Norden, 90 = Osten. */
    public static String direction(double azimuth) {
        return DIRECTIONS[Math.floorMod(Math.round(azimuth / 45), 8)];
    }

    private static DecimalFormatSymbols symbols() {
        DecimalFormatSymbols de = DecimalFormatSymbols.getInstance(Locale.GERMANY);
        de.setMinusSign('−');
        return de;
    }

    /** Ost- und Nordwert bei ebenen Koordinaten, sonst Länge und Breite; Meter auf Zentimeter, Grad auf 1e-7 (rund ein Zentimeter). */
    public static String format(double v, Crs crs) {
        if (!Double.isFinite(v)) {
            return "nicht abbildbar";
        }
        boolean degrees = crs != null && crs.isGeographic();
        return new DecimalFormat(degrees ? "0.0000000" : Math.abs(v) < 10000 ? "0.00" : "#,##0.00", symbols()).format(v);
    }

    /** Punkt als „54,3233000° N, 10,1394000° O“ oder „574.123,45 m Ost, 6.020.123,45 m Nord“. */
    public static String pair(double[] p, Crs crs) {
        if (!Double.isFinite(p[0]) || !Double.isFinite(p[1])) {
            return "nicht abbildbar";
        }
        if (crs != null && crs.isGeographic()) {
            String u = crs.getUnitName().equals("gon") ? " gon" : "°";
            DecimalFormat f = new DecimalFormat("0.000000", symbols());
            return f.format(Math.abs(p[1])) + u + (p[1] < 0 ? " S, " : " N, ") + f.format(Math.abs(p[0])) + u + (p[0] < 0 ? " W" : " O");
        }
        String u = crs == null ? "" : " " + crs.getUnitName();
        return format(p[0], crs) + u + " Ost, " + format(p[1], crs) + u + " Nord";
    }

    /** Länge und Breite in Grad, Minuten und Sekunden, die Breite vorn: 54°19'24,5\"N  10°07'12,0\"O. */
    public static String dms(double lon, double lat) {
        return dms(lat, 'N', 'S') + "  " + dms(lon, 'O', 'W');
    }

    private static String dms(double v, char positive, char negative) {
        long tenths = Math.round(Math.abs(v) * 36000);
        return String.format(Locale.GERMANY, "%d°%02d'%04.1f\"%c", tenths / 36000, tenths / 600 % 60, tenths % 600 / 10.0, v < 0 ? negative : positive);
    }

    /** Entfernung mit passender Einheit: „18,2 m“, „24,8 km“. */
    public static String distance(double metres) {
        return Math.abs(metres) >= 10000 ? plain(metres / 1000) + " km" : plain(metres) + " m";
    }

    /** Breite und Höhe in derselben Einheit: „24,8 × 22 km“. */
    public static String size(double width, double height) {
        boolean km = Math.max(width, height) >= 10000;
        double f = km ? 0.001 : 1;
        return plain(width * f) + " × " + plain(height * f) + (km ? " km" : " m");
    }

    private static String plain(double v) {
        double b = Math.abs(v);
        String pattern = b >= 10000 ? "#,##0" : b >= 1000 ? "0" : b >= 100 ? "0.#" : b >= 1 ? "0.##" : "0.####";
        return new DecimalFormat(pattern, symbols()).format(v);
    }

    /**
     * Liest eine Zahl mit Komma oder Punkt, mit Tausenderzeichen, oder einen Winkel wie {@code 54°19'24"N}.
     *
     * @return der Wert, Süd und West negativ, oder {@code NaN}
     */
    public static double parse(String text) {
        String s = text.trim().toUpperCase(Locale.ROOT).replace('\u00a0', ' ');
        if (s.isEmpty()) {
            return Double.NaN;
        }
        int sign = 1;
        char end = s.charAt(s.length() - 1);
        char start = s.charAt(0);
        if ("NSWEO".indexOf(end) >= 0) {
            sign = end == 'S' || end == 'W' ? -1 : 1;
            s = s.substring(0, s.length() - 1).trim();
        } else if ("NSWEO".indexOf(start) >= 0) {
            sign = start == 'S' || start == 'W' ? -1 : 1;
            s = s.substring(1).trim();
        }
        s = s.replaceFirst("\\s*(M|FT|°)$", "").trim();
        if (s.indexOf('°') > 0 || s.indexOf('\'') > 0 || s.indexOf('′') > 0) {
            Matcher m = DMS.matcher(s);
            if (!m.matches()) {
                return Double.NaN;
            }
            double d = number(m.group(1));
            double part = (m.group(2) == null ? 0 : number(m.group(2))) / 60 + (m.group(3) == null ? 0 : number(m.group(3))) / 3600;
            boolean negative = d < 0 || m.group(1).startsWith("-") || m.group(1).startsWith("−");
            return sign * (negative ? d - part : d + part);
        }
        return sign * number(s);
    }

    private static double number(String text) {
        String s = text.replace('−', '-').replace(" ", "").replace("'", "");
        int comma = s.lastIndexOf(',');
        int dot = s.lastIndexOf('.');
        if (comma >= 0 && dot >= 0) {
            // Das hintere Zeichen trennt die Nachkommastellen, das andere die Tausender
            s = comma > dot ? s.replace(".", "").replace(',', '.') : s.replace(",", "");
        } else if (comma >= 0) {
            s = s.indexOf(',') == comma ? s.replace(',', '.') : s.replace(",", "");
        } else if (dot >= 0 && s.indexOf('.') != dot) {
            s = s.replace(".", "");
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
    }
}
