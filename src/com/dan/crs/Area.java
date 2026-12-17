package com.dan.crs;

/** Rechtecke aus West, Süd, Ost, Nord in Grad; liegt West östlich von Ost, reicht das Gebiet über die Datumsgrenze. {@code null}: unbekannt. */
final class Area {

    private Area() { }

    static boolean contains(double[] a, double lon, double lat) {
        return a != null && lat >= a[1] && lat <= a[3] && (a[0] <= a[2] ? lon >= a[0] && lon <= a[2] : lon >= a[0] || lon <= a[2]);
    }

    static double width(double[] a) {
        return a[0] <= a[2] ? a[2] - a[0] : a[2] - a[0] + 360;
    }

    /** Fläche auf der Kugel, Maßstab ohne Bedeutung. */
    static double size(double[] a) {
        return a == null ? Double.MAX_VALUE : width(a) * (Math.sin(Math.toRadians(a[3])) - Math.sin(Math.toRadians(a[1])));
    }
}
