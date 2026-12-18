package com.dan.studio;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import com.dan.crs.CrsRegistry;
import com.dan.crs.CrsTransform;
import com.dan.geotiff.GeoTiffWriter;
import com.dan.layer.Sketch;
import com.dan.raster.GeoJson;
import com.dan.raster.RasterLocation;

/**
 * Eine Messung als GeoJSON: eine Strecke als Linie, eine Fläche als Polygon,
 * mit Länge, Umfang und Fläche als Eigenschaften. Die Koordinaten stehen nach
 * RFC 7946 in Länge und Breite; hat das Raster keine umrechenbare Lage, in
 * seinen eigenen Koordinaten.
 */
final class MeasureExport {

    private MeasureExport() { }

    static void write(Sketch s, Path target) throws IOException {
        RasterLocation place = s.getPlace();
        double[] c = s.getCorners();
        boolean wgs84 = place.isConvertible();
        CrsTransform t = wgs84 ? place.to(CrsRegistry.wgs84()) : null;
        int n = c.length / 2;
        double[] xy = new double[c.length];
        for (int i = 0; i < n; i++) {
            double[] p = t == null ? new double[] {c[2 * i], c[2 * i + 1]} : t.apply(c[2 * i], c[2 * i + 1]);
            xy[2 * i] = p[0];
            xy[2 * i + 1] = p[1];
        }
        boolean closed = s.isClosed();
        if (closed && signedArea(xy) < 0) {
            // RFC 7946: Der äußere Ring läuft gegen den Uhrzeigersinn
            for (int i = 0, j = n - 1; i < j; i++, j--) {
                for (int k = 0; k < 2; k++) {
                    double v = xy[2 * i + k];
                    xy[2 * i + k] = xy[2 * j + k];
                    xy[2 * j + k] = v;
                }
            }
        }
        int digits = wgs84 ? 9 : 4;
        StringBuilder sb = new StringBuilder("{\n\"type\": \"FeatureCollection\",\n");
        if (!wgs84 && place.getCrs() != null && place.getCrs().getCode() > 0) {
            sb.append("\"crs\": { \"type\": \"name\", \"properties\": { \"name\": \"urn:ogc:def:crs:EPSG::").append(place.getCrs().getCode()).append("\" } },\n");
        }
        sb.append("\"features\": [\n{ \"type\": \"Feature\", \"properties\": { \"art\": \"").append(GeoJson.escape(s.getKind().toString())).append('"');
        String unit = s.isMetric() ? "_m" : "_zellen";
        sb.append(", \"").append(closed ? "umfang" : "laenge").append(unit).append("\": ").append(GeoJson.number(s.getLength(), 3));
        if (closed) {
            sb.append(", \"flaeche").append(s.isMetric() ? "_m2" : "_zellen").append("\": ").append(GeoJson.number(s.getArea(), 3));
        }
        sb.append(" },\n  \"geometry\": { \"type\": \"").append(closed ? "Polygon" : "LineString").append("\", \"coordinates\": ").append(closed ? "[ [ " : "[ ");
        for (int i = 0; i <= (closed ? n : n - 1); i++) {
            int k = i % n;
            sb.append(i > 0 ? ", " : "").append('[').append(GeoJson.number(xy[2 * k], digits)).append(", ").append(GeoJson.number(xy[2 * k + 1], digits)).append(']');
        }
        sb.append(closed ? " ] ]" : " ]").append(" } }\n]\n}\n");
        Path part = target.resolveSibling(target.getFileName() + ".part");
        Files.writeString(part, sb.toString(), StandardCharsets.UTF_8);
        GeoTiffWriter.replace(part, target);
    }

    private static double signedArea(double[] xy) {
        double a = 0;
        int n = xy.length / 2;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            a += xy[2 * i] * xy[2 * j + 1] - xy[2 * j] * xy[2 * i + 1];
        }
        return a / 2;
    }
}
