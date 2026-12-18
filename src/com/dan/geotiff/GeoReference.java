package com.dan.geotiff;

import java.io.IOException;

import com.dan.crs.Crs;

/**
 * Lage eines Rasters: Abbildung von Zellen auf Koordinaten und das
 * Koordinatensystem. Beides kann in der Datei selbst stehen oder in einer
 * daneben; woher es kommt, sagen {@link #getTransformSource()} und
 * {@link #getCrsSource()}. Umgerechnet wird hier nichts.
 */
public final class GeoReference {

    private static final int T_PIXEL_SCALE = 33550;
    private static final int T_TIEPOINT = 33922;
    private static final int T_TRANSFORM = 34264;

    public enum Model { UNKNOWN, PROJECTED, GEOGRAPHIC, GEOCENTRIC }

    /** x = t[0] + Spalte·t[1] + Zeile·t[2]; y = t[3] + Spalte·t[4] + Zeile·t[5], gemessen an der Zellecke. */
    private final double[] transform;
    private final Crs crs;
    private final Model model;
    private final int epsg;
    private final int verticalEpsg;
    private final int verticalUnit;
    private final boolean pixelIsPoint;
    private final String citation;
    private final int controlPoints;
    /** Name der Begleitdatei oder leer, wenn die Angabe aus der Datei selbst stammt. */
    private final String transformSource;
    private final String crsSource;
    /** Die Schlüssel der Datei selbst, auch wenn eine Begleitdatei das System nennt; {@code null} ohne. */
    final GeoKeys keys;

    private GeoReference(double[] transform, Crs crs, Model model, int epsg, int verticalEpsg, int verticalUnit, boolean pixelIsPoint,
                         String citation, int controlPoints, String transformSource, String crsSource, GeoKeys keys) {
        this.transform = transform;
        this.crs = crs;
        this.model = model;
        this.epsg = epsg;
        this.verticalEpsg = verticalEpsg;
        this.verticalUnit = verticalUnit;
        this.pixelIsPoint = pixelIsPoint;
        this.citation = citation;
        this.controlPoints = controlPoints;
        this.transformSource = transformSource;
        this.crsSource = crsSource;
        this.keys = keys;
    }

    static GeoReference read(Ifd ifd) throws IOException {
        GeoKeys keys = GeoKeys.read(ifd);
        Model model = keys.model();
        boolean point = keys.code(GeoKeys.RASTER_TYPE) == 2;
        Crs crs = keys.crs();
        int named = keys.epsg(model == Model.PROJECTED ? GeoKeys.PROJECTED : GeoKeys.GEOGRAPHIC);
        int epsg = crs != null ? crs.getCode() : model == Model.PROJECTED || model == Model.GEOGRAPHIC || model == Model.GEOCENTRIC ? named : 0;

        double[] matrix = ifd.doubles(T_TRANSFORM);
        double[] scale = ifd.doubles(T_PIXEL_SCALE);
        double[] tie = ifd.doubles(T_TIEPOINT);
        double[] t = null;
        int gcps = 0;
        if (scale.length >= 2 && scale[0] != 0 && scale[1] != 0 && tie.length >= 6) {
            t = new double[] {tie[3] - tie[0] * scale[0], scale[0], 0, tie[4] + tie[1] * Math.abs(scale[1]), 0, -Math.abs(scale[1])};
        } else if (matrix.length == 16) {
            t = new double[] {matrix[3], matrix[0], matrix[1], matrix[7], matrix[4], matrix[5]};
        } else if (tie.length >= 12) {
            gcps = tie.length / 6;
        }
        if (t != null && java.util.Arrays.equals(t, new double[] {0, 1, 0, 0, 0, 1})) {
            t = null; // Zelle gleich Koordinate: So schreiben Programme ein Raster ohne Lage
        }
        if (t != null && !(Math.abs(t[1] * t[5] - t[2] * t[4]) > 0 && Double.isFinite(t[0] + t[1] + t[2] + t[3] + t[4] + t[5]))) {
            t = null; // alle Zellen auf einer Linie: keine brauchbare Lage
        }
        if (t != null && point) {
            // Die Datei nennt die Zellmitte; gerechnet wird überall mit der Zellecke
            t[0] -= (t[1] + t[2]) / 2;
            t[3] -= (t[4] + t[5]) / 2;
        }
        return new GeoReference(t, crs, model, epsg, keys.epsg(GeoKeys.VERTICAL), keys.code(GeoKeys.VERTICAL_UNIT), point, keys.citation(), gcps, "", "",
                keys.isEmpty() ? null : keys);
    }

    /**
     * Eine Lage, die nicht aus einer Datei stammt, etwa aus einem GeoRaster.
     *
     * @param transform die sechs Werte der Abbildung, gemessen an der Zellecke, oder {@code null}
     * @param crs       das Koordinatensystem oder {@code null}
     * @param code      Nummer, unter der die Quelle das System führt (EPSG oder Oracle-SRID), 0 ohne
     */
    public static GeoReference of(double[] transform, Crs crs, int code) {
        Model model = crs == null ? Model.UNKNOWN : crs.isGeographic() ? Model.GEOGRAPHIC : Model.PROJECTED;
        int epsg = crs != null && crs.getCode() > 0 ? crs.getCode() : code;
        return new GeoReference(transform == null ? null : transform.clone(), crs, model, epsg, 0, 0, false, null, 0, "", "", null);
    }

    /**
     * Ergänzt die Angaben aus Begleitdateien mit der Rangfolge von GDAL: {@code .aux.xml} vor der Datei selbst,
     * diese vor World-Datei und {@code .prj}.
     */
    GeoReference with(Sidecar pam, Sidecar world, Sidecar projection) {
        Sidecar t = pam != null && pam.transform != null ? pam : transform == null ? world : null;
        Sidecar c = pam != null && pam.crs != null ? pam : crs == null && epsg == 0 ? projection : null;
        if (t == null && c == null) {
            return this;
        }
        Crs system = c != null ? c.crs : crs;
        Model kind = c == null ? model : system.isGeographic() ? Model.GEOGRAPHIC : Model.PROJECTED;
        return new GeoReference(t != null ? t.transform : transform, system, kind, c != null ? system.getCode() : epsg, verticalEpsg, verticalUnit,
                pixelIsPoint, c != null ? null : citation, t != null ? 0 : controlPoints, t != null ? t.name : transformSource,
                c != null ? c.name : crsSource, keys);
    }

    /** {@code false}: Die Datei nennt keine Lage (oder nur Passpunkte). */
    public boolean hasTransform() { return transform != null; }

    /** Die sechs Werte der Abbildung oder {@code null}. */
    public double[] getTransform() { return transform == null ? null : transform.clone(); }

    /** Name der Begleitdatei, aus der die Abbildung stammt, oder leer. */
    public String getTransformSource() { return transformSource; }

    public Model getModel() { return model; }

    /** Das Koordinatensystem oder {@code null}, wenn keines angegeben oder es nicht zu deuten ist. */
    public Crs getCrs() { return crs; }

    /** Name der Begleitdatei, aus der das Koordinatensystem stammt, oder leer. */
    public String getCrsSource() { return crsSource; }

    /** EPSG-Nummer oder 0, wenn keine angegeben ist und das System auch im Register nicht vorkommt. */
    public int getEpsg() { return epsg; }

    /** EPSG-Nummer des Höhensystems oder 0. */
    public int getVerticalEpsg() { return verticalEpsg; }

    public boolean isPixelIsPoint() { return pixelIsPoint; }

    /** Name des Koordinatensystems aus der Datei oder {@code null}. */
    public String getCitation() { return citation; }

    /** Einheit der Höhen nach dem Höhensystem („m“, „ft“, „ft (US)“) oder leer. */
    public String getVerticalUnit() {
        return switch (verticalUnit) {
            case 9001 -> "m";
            case 9002 -> "ft";
            case 9003 -> "ft (US)";
            default -> "";
        };
    }

    /** Zahl der Passpunkte, wenn die Datei statt einer Abbildung nur solche enthält. */
    public int getControlPointCount() { return controlPoints; }

    public boolean isRotated() {
        return transform != null && (transform[2] != 0 || transform[4] != 0);
    }

    /** Koordinate einer Zellecke; (0, 0) ist die äußere Ecke der ersten Zelle. */
    public double[] toMap(double col, double row) {
        if (transform == null) {
            return new double[] {col, row};
        }
        return new double[] {transform[0] + col * transform[1] + row * transform[2],
            transform[3] + col * transform[4] + row * transform[5]};
    }
}
