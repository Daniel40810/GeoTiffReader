package com.dan.crs;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Setzt ein Koordinatensystem aus Einzelangaben zusammen, wie sie Dateien ohne
 * EPSG-Nummer machen. Beschreibt das Ergebnis ein System des Registers, kommt
 * dieses heraus, samt Nummer.
 */
public final class CrsBuilder {

    private String name = "";
    /** Bezugssysteme, die in Frage kommen; die Abbildung entscheidet, welches im Register steht. */
    private final List<Datum> candidates = new ArrayList<>();
    private String datumName = "";
    private double semiMajor;
    private double inverseFlattening;
    private double primeMeridian;
    private double[] toWgs84;
    private boolean gon;
    private String projection = "longlat";
    private boolean south;
    private boolean spherical;
    private final Map<String, Double> parameters = new TreeMap<>();
    private double unit = 1;

    /** Dasselbe System mit Koordinaten in einer anderen Längeneinheit. */
    public static Crs withUnit(Crs crs, double metres) {
        if (crs.isGeographic() || Math.abs(crs.getMetresPerUnit() / metres - 1) < 1e-7) {
            return crs;
        }
        Crs other = new Crs(0, crs.getName(), crs.datum(), crs.definition(), metres, crs.getArea());
        Crs known = CrsRegistry.identify(other);
        return known == other ? new Crs(0, crs.getName() + " in " + other.getUnitName(), crs.datum(), crs.definition(), metres, crs.getArea()) : known;
    }

    public CrsBuilder name(String text) {
        name = text == null ? "" : text;
        return this;
    }

    /** Bezugssystem nach der Nummer des Datums oder des geografischen Systems. {@code false}: unbekannt. */
    public boolean datum(int epsg) {
        Datum d = CrsRegistry.datum(epsg);
        if (d != null) {
            candidates.add(d);
        }
        return d != null;
    }

    /** Bezugssystem nach seinem Namen. {@code false}: unbekannt. */
    public boolean datum(String text) {
        if (datumName.isEmpty()) {
            datumName = text;
        }
        return candidates.addAll(CrsRegistry.datums(text));
    }

    /** Ellipsoid nach seiner EPSG-Nummer. {@code false}: unbekannt. */
    public boolean ellipsoid(int epsg) {
        Ellipsoid e = CrsRegistry.ellipsoid(epsg);
        if (e == null) {
            return false;
        }
        ellipsoid(e.a(), e.f() == 0 ? 0 : 1 / e.f());
        return true;
    }

    /** @param rf Kehrwert der Abplattung, 0 für eine Kugel */
    public void ellipsoid(double a, double rf) {
        semiMajor = a;
        inverseFlattening = rf;
    }

    /** Länge des Nullmeridians gegen Greenwich in Grad. */
    public void primeMeridian(double degrees) {
        primeMeridian = degrees;
    }

    /** Parameter nach WGS 84: Verschiebung in Metern, Drehung in Bogensekunden (Positionsvektor), Maßstab in ppm. */
    public void toWgs84(double[] values) {
        if (values.length == 3 || values.length == 7) {
            toWgs84 = values.clone();
        }
    }

    /** Länge und Breite stehen in Gon statt in Grad. */
    public void gon(boolean on) {
        gon = on;
    }

    /** @param kind Kurzname nach PROJ, leer: eine Abbildung, die nicht eingebaut ist */
    public void projection(String kind) {
        projection = kind;
    }

    /** Die Projektion rechnet auf der flächengleichen Kugel statt auf dem Ellipsoid. */
    public void spherical() {
        spherical = true;
    }

    /** Angabe zur Projektion mit dem Kurznamen nach PROJ; Winkel in Grad, Längen in Metern. */
    public void parameter(String key, double value) {
        parameters.put(key, value);
    }

    /** UTM-Zone, 1 bis 60. */
    public void utm(int zone, boolean southern) {
        projection = "utm";
        parameters.put("zone", (double) zone);
        south = southern;
    }

    /** Meter je Koordinateneinheit. */
    public void unit(double metres) {
        unit = metres;
    }

    /** @return das System oder {@code null}, wenn das Bezugssystem fehlt */
    public Crs build() {
        Crs first = null;
        for (Datum d : candidates) {
            if (semiMajor > 0 && !fits(d)) {
                continue; // derselbe Name für etwas anderes
            }
            // Parameter aus der Datei gelten, wo das Register für das Bezugssystem keine hat
            Crs c = build(toWgs84 != null && d.shifts.isEmpty() ? new Datum(0, 0, d.name, d.ellipsoid, d.primeMeridian, d.gon, ownShifts(), false) : d);
            if (c.getCode() > 0) {
                return c;
            }
            first = first == null ? c : first;
        }
        return first != null ? first : semiMajor > 0 ? build(ownDatum()) : null;
    }

    private boolean fits(Datum d) {
        double f = inverseFlattening == 0 ? 0 : 1 / inverseFlattening;
        return Math.abs(d.ellipsoid.a() - semiMajor) < 0.02 && Math.abs(d.ellipsoid.f() - f) < 2e-9 && Math.abs(d.primeMeridian - primeMeridian) < 1e-5;
    }

    private List<Datum.Shift> ownShifts() {
        if (toWgs84 == null) {
            return List.of();
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            sb.append(i > 0 ? "," : "").append(i < toWgs84.length ? toWgs84[i] : 0);
        }
        return List.of(Datum.Shift.parse(sb.toString(), -1, null));
    }

    private Datum ownDatum() {
        return new Datum(0, 0, datumName.isEmpty() ? "unbenanntes Bezugssystem" : datumName.replace('_', ' '),
                Ellipsoid.ofInverseFlattening(semiMajor, inverseFlattening), primeMeridian, gon, ownShifts(), false);
    }

    private Crs build(Datum given) {
        Datum d = given;
        if (gon != d.gon && projection.equals("longlat")) {
            d = new Datum(0, 0, d.name, d.ellipsoid, d.primeMeridian, gon, d.shifts, false);
        }
        String label = label(d);
        if (projection.isEmpty()) {
            return new Crs(0, label, d, "", unit, null);
        }
        StringBuilder def = new StringBuilder(projection);
        parameters.forEach((k, v) -> def.append(' ').append(k).append('=').append(k.equals("zone") ? String.valueOf(Math.round(v)) : String.valueOf(v)));
        if (spherical && d.ellipsoid.f() != 0) {
            double es = d.ellipsoid.e2();
            def.append(" R=").append(d.ellipsoid.a() * (1 - es * (1 / 6.0 + es * (17 / 360.0 + es * 67 / 3024.0))));
        }
        if (south) {
            def.append(" south");
        }
        try {
            return CrsRegistry.identify(new Crs(0, label, d, def.toString(), projection.equals("longlat") ? 1 : unit, null));
        } catch (IllegalArgumentException ex) {
            return new Crs(0, label, d, "", unit, null);
        }
    }

    private String label(Datum d) {
        String n = name.trim();
        if (n.isEmpty() || n.toLowerCase(Locale.ROOT).matches("unnamed|unknown|user-defined|undefined")) {
            String p = projection.equals("longlat") || projection.isEmpty() ? "" : Projection.displayName(
                    projection + (parameters.containsKey("zone") ? " zone=" + Math.round(parameters.get("zone")) : "") + (south ? " south" : ""));
            return p.isEmpty() ? d.name : d.name + " / " + p;
        }
        return n;
    }
}
