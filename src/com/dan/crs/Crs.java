package com.dan.crs;

import java.util.Locale;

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
