package com.dan.geotiff;

import java.io.IOException;

/**
 * Lage eines Rasters, wie sie in der Datei steht: Abbildung von Zellen auf
 * Koordinaten und Nummer des Koordinatensystems. Umgerechnet wird hier nichts.
 */
public final class GeoReference {

    private static final int T_PIXEL_SCALE = 33550;
    private static final int T_TIEPOINT = 33922;
    private static final int T_TRANSFORM = 34264;
    private static final int T_GEOKEYS = 34735;
    private static final int T_GEO_ASCII = 34737;

    private static final int K_MODEL_TYPE = 1024;
    private static final int K_RASTER_TYPE = 1025;
    private static final int K_CITATION = 1026;
    private static final int K_GEOGRAPHIC = 2048;
    private static final int K_GEOG_CITATION = 2049;
    private static final int K_PROJECTED = 3072;
    private static final int K_PCS_CITATION = 3073;
    private static final int K_LINEAR_UNIT = 3076;
    private static final int K_VERTICAL = 4096;

    /** Werte ab hier stehen für „selbst definiert“, nicht für eine EPSG-Nummer. */
    private static final int USER_DEFINED = 32767;

    public enum Model { UNKNOWN, PROJECTED, GEOGRAPHIC, GEOCENTRIC }

    /** x = t[0] + Spalte·t[1] + Zeile·t[2]; y = t[3] + Spalte·t[4] + Zeile·t[5], gemessen an der Zellecke. */
    private final double[] transform;
    private final Model model;
    private final int epsg;
    private final int verticalEpsg;
    private final boolean pixelIsPoint;
    private final String citation;
    private final int controlPoints;
    private final int linearUnit;

    private GeoReference(double[] transform, Model model, int epsg, int verticalEpsg, boolean pixelIsPoint, String citation,
                         int controlPoints, int linearUnit) {
        this.transform = transform;
        this.model = model;
        this.epsg = epsg;
        this.verticalEpsg = verticalEpsg;
        this.pixelIsPoint = pixelIsPoint;
        this.citation = citation;
        this.controlPoints = controlPoints;
        this.linearUnit = linearUnit;
    }

    static GeoReference read(Ifd ifd) throws IOException {
        int modelType = 0;
        int rasterType = 1;
        int geographic = 0;
        int projected = 0;
        int vertical = 0;
        int linearUnit = 0;
        String citation = null;
        long[] keys = ifd.longs(T_GEOKEYS);
        String ascii = ifd.text(T_GEO_ASCII);
        for (int i = 4; i + 3 < keys.length; i += 4) {
            int key = (int) keys[i];
            int where = (int) keys[i + 1];
            int count = (int) keys[i + 2];
            int value = (int) keys[i + 3];
            switch (key) {
                case K_MODEL_TYPE -> modelType = value;
                case K_RASTER_TYPE -> rasterType = value;
                case K_GEOGRAPHIC -> geographic = value;
                case K_PROJECTED -> projected = value;
                case K_VERTICAL -> vertical = value;
                case K_LINEAR_UNIT -> linearUnit = value;
                case K_CITATION, K_PCS_CITATION, K_GEOG_CITATION -> {
                    if (where == T_GEO_ASCII && ascii != null && value < ascii.length() && citation == null) {
                        String s = ascii.substring(value, Math.min(ascii.length(), value + count));
                        citation = s.replaceAll("[|\\s]+$", "");
                    }
                }
                default -> { }
            }
        }
        Model model = switch (modelType) {
            case 1 -> Model.PROJECTED;
            case 2 -> Model.GEOGRAPHIC;
            case 3 -> Model.GEOCENTRIC;
            default -> projected > 0 ? Model.PROJECTED : geographic > 0 ? Model.GEOGRAPHIC : Model.UNKNOWN;
        };
        int epsg = model == Model.PROJECTED ? projected : geographic;
        boolean point = rasterType == 2;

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
        if (t != null && point) {
            // Die Datei nennt die Zellmitte; gerechnet wird überall mit der Zellecke
            t[0] -= (t[1] + t[2]) / 2;
            t[3] -= (t[4] + t[5]) / 2;
        }
        return new GeoReference(t, model, epsg > 0 && epsg < USER_DEFINED ? epsg : 0,
                vertical > 0 && vertical < USER_DEFINED ? vertical : 0, point, citation, gcps, linearUnit);
    }

    /** {@code false}: Die Datei nennt keine Lage (oder nur Passpunkte). */
    public boolean hasTransform() { return transform != null; }

    /** Die sechs Werte der Abbildung oder {@code null}. */
    public double[] getTransform() { return transform == null ? null : transform.clone(); }

    public Model getModel() { return model; }

    /** EPSG-Nummer oder 0, wenn die Datei keine nennt. */
    public int getEpsg() { return epsg; }

    /** EPSG-Nummer des Höhensystems oder 0. */
    public int getVerticalEpsg() { return verticalEpsg; }

    public boolean isPixelIsPoint() { return pixelIsPoint; }

    /** Name des Koordinatensystems aus der Datei oder {@code null}. */
    public String getCitation() { return citation; }

    /** Längeneinheit projizierter Koordinaten („m“, „ft“) oder leer, wenn die Datei keine bekannte nennt. */
    public String getLinearUnit() {
        return switch (linearUnit) {
            case 9001 -> "m";
            case 9002 -> "ft";
            case 9003 -> "ft (US)";
            case 9036 -> "km";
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
