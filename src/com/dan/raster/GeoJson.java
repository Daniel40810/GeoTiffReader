package com.dan.raster;

/** Kleine Helfer für GeoJSON: Zahlen ohne überflüssige Stellen, Text mit Maskierung. */
public final class GeoJson {

    private GeoJson() { }

    /** Eine Zahl mit höchstens so vielen Nachkommastellen, ohne Nullen am Ende; schneller als {@link String#format}. */
    public static String number(double v, int digits) {
        if (!Double.isFinite(v)) {
            return "null";
        }
        double f = Math.pow(10, digits);
        long n = Math.round(Math.abs(v) * f);
        if (n < 0 || Math.abs(v) * f > 9e15) {
            return Double.toString(v);
        }
        String s = Long.toString(n);
        StringBuilder sb = new StringBuilder(v < 0 && n != 0 ? "-" : "");
        if (s.length() <= digits) {
            sb.append("0.").append("0".repeat(digits - s.length())).append(s);
        } else {
            sb.append(s, 0, s.length() - digits).append('.').append(s, s.length() - digits, s.length());
        }
        int end = sb.length();
        while (sb.charAt(end - 1) == '0') {
            end--;
        }
        if (sb.charAt(end - 1) == '.') {
            end--;
        }
        return sb.substring(0, end);
    }

    public static String escape(String s) {
        StringBuilder sb = new StringBuilder();
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        return sb.toString();
    }
}
