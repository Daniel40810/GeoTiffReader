package com.dan.crs;

import java.util.Locale;
import java.util.Map;

/**
 * Ein Koordinatensystem. Die Reihenfolge ist immer x (Ost, Länge) vor y
 * (Nord, Breite), wie sie in GeoTIFF-Dateien steht, auch wo das
 * EPSG-Register es andersherum festlegt. Unveränderlich.
 */
public final class Crs {

    private final int code;
    private final String name;
    private final Datum datum;
    private final String definition;
    private final double unit;
    private final double[] area;
    private final Projection projection;

    /**
     * @param code       EPSG-Nummer oder 0 für selbst definierte Systeme
     * @param definition Projektion in der Schreibweise von {@link Projection}; {@code longlat} für Länge/Breite,
     *                   leer, wenn sie nicht gerechnet werden kann
     * @param unit       Meter je Einheit (nur projiziert)
     * @param area       Gebiet oder {@code null}
     */
    Crs(int code, String name, Datum datum, String definition, double unit, double[] area) {
        this.code = code;
        this.name = name;
        this.datum = datum;
        this.definition = definition;
        this.unit = unit;
        this.area = area;
        this.projection = definition.isEmpty() || definition.equals("longlat") ? null : Projection.of(definition, datum.ellipsoid);
    }

    /** EPSG-Nummer oder 0. */
    public int getCode() { return code; }

    public String getName() { return name; }

    /** Name des zugrunde liegenden geodätischen Bezugssystems, etwa „ETRS89“. */
    public String getDatumName() { return datum.name; }

    /** {@code true}: Länge und Breite statt ebener Koordinaten. */
    public boolean isGeographic() { return definition.equals("longlat"); }

    /** {@code false}: Das System ist bekannt, seine Abbildung aber nicht eingebaut. */
    public boolean isComputable() { return isGeographic() || projection != null; }

    /** Bezeichnung der Abbildung, etwa „UTM, Zone 32 Nord“; leer bei Länge/Breite. */
    public String getProjectionName() { return projection == null ? "" : Projection.displayName(definition); }

    /** Meter je Koordinateneinheit; bei Länge/Breite 1. */
    public double getMetresPerUnit() { return unit; }

    /** Einheit der Koordinaten: „m“, „ft“, „ft (US)“, „km“, „°“, „gon“ oder der Umrechnungsfaktor. */
    public String getUnitName() {
        if (isGeographic()) {
            return datum.gon ? "gon" : "°";
        }
        if (unit == 1) {
            return "m";
        }
        if (Math.abs(unit - 0.3048) < 1e-12) {
            return "ft";
        }
        if (Math.abs(unit - 1200.0 / 3937) < 1e-9) {
            return "ft (US)";
        }
        return unit == 1000 ? "km" : String.format(Locale.GERMANY, "× %.6g m", unit);
    }

    /** Gebiet West, Süd, Ost, Nord in Grad oder {@code null}. */
    public double[] getArea() { return area == null ? null : area.clone(); }

    /** {@code true}: Der Ort (Grad) liegt im Gebiet, für das das System gedacht ist; ohne bekanntes Gebiet immer. */
    public boolean covers(double lon, double lat) {
        return area == null || Area.contains(area, lon, lat);
    }

    /** Wissenswertes in einer Zeile, etwa „EPSG:25832 – ETRS89 / UTM zone 32N“. */
    @Override
    public String toString() {
        return code > 0 ? "EPSG:" + code + " – " + name : name;
    }

    Datum datum() { return datum; }

    /**
     * Die Bestandteile, um das System in eine Datei zu schreiben.
     *
     * @param projection Abbildung wie in {@link Projection}, etwa „tmerc“ oder „utm“; „longlat“ für Länge/Breite, leer, wenn
     *                   sie nicht eingebaut ist
     * @param parameters ihre Werte: Winkel in Grad, Strecken in Metern
     * @param geographic EPSG-Nummer des geografischen Systems oder 0
     * @param toWgs84    sieben Parameter nach WGS 84 (Meter, Bogensekunden, ppm) oder {@code null}
     */
    public record Parts(String projection, Map<String, Double> parameters, int geographic, String datum, double semiMajor,
                        double inverseFlattening, double primeMeridian, double[] toWgs84, boolean gon) { }

    public Parts parts() {
        String kind = definition.isEmpty() ? "" : definition.trim().split("\\s+", 2)[0];
        Map<String, Double> p = definition.isEmpty() || kind.equals("longlat") ? Map.of() : Map.copyOf(Projection.parameters(definition));
        double f = datum.ellipsoid.f();
        double[] seven = datum.shifts.size() == 1 ? datum.shifts.get(0).sevenParameters() : null;
        return new Parts(kind, p, datum.code, datum.name, datum.ellipsoid.a(), f == 0 ? 0 : 1 / f, datum.primeMeridian, seven, datum.gon);
    }

    /**
     * Das System in der Schreibweise von PROJ, wie GDAL sie in Begleitdateien versteht: „EPSG:25832“ oder
     * „+proj=tmerc +lat_0=0 …“; leer, wenn es sich so nicht beschreiben lässt.
     */
    public String toUserInput() {
        if (code > 0) {
            return "EPSG:" + code;
        }
        Parts p = parts();
        if (p.projection.isEmpty() || p.gon) {
            return "";
        }
        StringBuilder sb = new StringBuilder("+proj=").append(p.projection);
        p.parameters.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            sb.append(" +").append(e.getKey());
            if (!e.getKey().equals("south") && !e.getKey().equals("no_uoff")) {
                sb.append('=').append(e.getKey().equals("zone") ? String.valueOf(Math.round(e.getValue())) : number(e.getValue()));
            }
        });
        if (!p.parameters.containsKey("R")) {
            sb.append(" +a=").append(number(p.semiMajor));
            sb.append(p.inverseFlattening == 0 ? " +b=" + number(p.semiMajor) : " +rf=" + number(p.inverseFlattening));
        }
        if (p.primeMeridian != 0) {
            sb.append(" +pm=").append(number(p.primeMeridian));
        }
        if (p.toWgs84 != null) {
            sb.append(" +towgs84=");
            for (int i = 0; i < 7; i++) {
                sb.append(i > 0 ? "," : "").append(number(p.toWgs84[i]));
            }
        }
        if (!isGeographic()) {
            sb.append(" +to_meter=").append(number(unit));
        }
        return sb.append(" +no_defs").toString();
    }

    private static String number(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? String.valueOf((long) v) : String.valueOf(v);
    }

    String definition() { return definition; }

    /** Länge und Breite in Grad gegen Greenwich, im Bezugssystem dieses Koordinatensystems. */
    public double[] toLonLat(double x, double y) {
        double[] out = toRadians(x, y);
        out[0] = Math.toDegrees(out[0]);
        out[1] = Math.toDegrees(out[1]);
        return out;
    }

    /** Umkehrung von {@link #toLonLat}; {@code NaN}, wo die Abbildung nicht definiert ist. */
    public double[] fromLonLat(double lon, double lat) {
        return fromRadians(Math.toRadians(lon), Math.toRadians(lat));
    }

    double[] toRadians(double x, double y) {
        double[] out = new double[2];
        if (isGeographic()) {
            double f = datum.gon ? Math.PI / 200 : Math.PI / 180;
            out[0] = x * f;
            out[1] = y * f;
        } else if (projection == null) {
            throw new IllegalStateException("Die Abbildung von " + this + " ist nicht eingebaut");
        } else {
            projection.inverse(x * unit, y * unit, out);
        }
        out[0] = Projection.wrap(out[0] + Math.toRadians(datum.primeMeridian));
        return out;
    }

    double[] fromRadians(double lam, double phi) {
        double own = Projection.wrap(lam - Math.toRadians(datum.primeMeridian));
        if (isGeographic()) {
            double f = datum.gon ? 200 / Math.PI : 180 / Math.PI;
            return new double[] {own * f, phi * f};
        }
        if (projection == null) {
            throw new IllegalStateException("Die Abbildung von " + this + " ist nicht eingebaut");
        }
        double[] out = new double[2];
        projection.forward(own, phi, out);
        out[0] /= unit;
        out[1] /= unit;
        return out;
    }

    /** Maße am Boden: Meter je Koordinateneinheit in x- und y-Richtung an diesem Ort und der Winkel zwischen beiden. */
    public GroundScale groundScale(double x, double y) {
        return GroundScale.at(this, x, y);
    }
}
