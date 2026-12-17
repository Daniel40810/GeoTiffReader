package com.dan.geotiff;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

import com.dan.crs.Crs;
import com.dan.crs.WktReader;

/**
 * Angaben aus Dateien neben dem Raster: {@code .aux.xml} (GDAL, QGIS),
 * World-Datei ({@code .tfw} und Verwandte) und {@code .prj}. Was darin nicht
 * lesbar ist, bleibt unbeachtet – das Raster selbst ist ja in Ordnung.
 */
final class Sidecar {

    private static final int MAX_SIZE = 4 << 20;

    /** Name der Datei, aus der die Angabe stammt, für die Auskunft. */
    final String name;
    /** Abbildung wie in {@link GeoReference#getTransform()} oder {@code null}. */
    final double[] transform;
    final Crs crs;
    final GdalMetadata metadata;

    private Sidecar(Path file, double[] transform, Crs crs, GdalMetadata metadata) {
        this.name = file.getFileName().toString();
        this.transform = transform;
        this.crs = crs;
        this.metadata = metadata;
    }

    /** {@code bild.tif.aux.xml} oder {@code null}. */
    static Sidecar pam(Path raster) {
        Path file = raster.resolveSibling(raster.getFileName() + ".aux.xml");
        String xml = text(file);
        if (xml == null) {
            return null;
        }
        try {
            Document d = parseXml(xml);
            double[] t = null;
            Crs crs = null;
            for (Node n = d.getDocumentElement().getFirstChild(); n != null; n = n.getNextSibling()) {
                if (n instanceof Element e) {
                    if (e.getTagName().equals("GeoTransform")) {
                        t = numbers(e.getTextContent().split(","), 6);
                    } else if (e.getTagName().equals("SRS")) {
                        crs = WktReader.read(e.getTextContent());
                    }
                }
            }
            return new Sidecar(file, usable(t), crs, GdalMetadata.ofPam(d.getDocumentElement()));
        } catch (Exception ex) {
            return null;
        }
    }

    /** World-Datei: sechs Zeilen, bezogen auf die Mitte der ersten Zelle. */
    static Sidecar world(Path raster) {
        String file = raster.getFileName().toString();
        int dot = file.lastIndexOf('.');
        String base = dot < 0 ? file : file.substring(0, dot);
        String ext = dot < 0 ? "" : file.substring(dot + 1);
        String shorted = ext.length() > 2 ? "" + ext.charAt(0) + ext.charAt(ext.length() - 1) + "w" : "tfw";
        for (String e : List.of(shorted, "tfw", ext + "w", "tifw", "wld")) {
            for (String name : List.of(base + "." + e.toLowerCase(Locale.ROOT), base + "." + e.toUpperCase(Locale.ROOT))) {
                Path p = raster.resolveSibling(name);
                String s = text(p);
                double[] v = s == null ? null : numbers(s.strip().split("\\s+"), 6);
                if (v != null && v[0] * v[3] - v[1] * v[2] != 0) {
                    return new Sidecar(p, new double[] {v[4] - (v[0] + v[2]) / 2, v[0], v[2], v[5] - (v[1] + v[3]) / 2, v[1], v[3]}, null, null);
                }
            }
        }
        return null;
    }

    /** {@code bild.prj} mit dem Koordinatensystem im Textformat. */
    static Sidecar projection(Path raster) {
        String file = raster.getFileName().toString();
        int dot = file.lastIndexOf('.');
        String base = dot < 0 ? file : file.substring(0, dot);
        for (String name : List.of(base + ".prj", base + ".PRJ", file + ".prj")) {
            Path p = raster.resolveSibling(name);
            Crs crs = WktReader.read(text(p));
            if (crs != null) {
                return new Sidecar(p, null, crs, null);
            }
        }
        return null;
    }

    static Document parseXml(String xml) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
        f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        DocumentBuilder b = f.newDocumentBuilder();
        b.setErrorHandler(null);
        return b.parse(new InputSource(new StringReader(xml)));
    }

    private static double[] usable(double[] t) {
        return t == null || t[1] * t[5] - t[2] * t[4] == 0 ? null : t;
    }

    private static double[] numbers(String[] parts, int n) {
        if (parts.length < n) {
            return null;
        }
        double[] v = new double[n];
        try {
            for (int i = 0; i < n; i++) {
                v[i] = Double.parseDouble(parts[i].trim().replace(',', '.'));
                if (!Double.isFinite(v[i])) {
                    return null;
                }
            }
        } catch (NumberFormatException ex) {
            return null;
        }
        return v;
    }

    private static String text(Path p) {
        try {
            if (!Files.isRegularFile(p) || Files.size(p) > MAX_SIZE) {
                return null;
            }
            byte[] b = Files.readAllBytes(p);
            String s = new String(b, StandardCharsets.UTF_8);
            return s.indexOf('\uFFFD') >= 0 ? new String(b, StandardCharsets.ISO_8859_1) : s.startsWith("\uFEFF") ? s.substring(1) : s;
        } catch (IOException ex) {
            return null;
        }
    }
}
