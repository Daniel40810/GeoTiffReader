package com.dan.georaster;

import java.io.StringReader;
import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.InputSource;

import com.dan.geotiff.CellType;
import com.dan.geotiff.GeoTiffException;

/**
 * Die Metadaten eines GeoRasters, gelesen aus dem XML, das Oracle in jedem {@code SDO_GEORASTER} führt: Größe, Bänder,
 * Zelltiefe, Blöcke, Verschachtelung, Kompression, Pyramide, Lage und je Ebene Name, NoData, Skalierung und Farbtabelle.
 * <p>
 * Ebene 0 ist das ganze Objekt, Ebene {@code b + 1} das Band {@code b}. Zeilen zählen nach unten, Spalten nach rechts.
 */
public final class GeoRasterInfo {

    /** Zelltiefe, wie GeoRaster sie nennt. Gespeichert wird big-endian. */
    public enum Depth {
        BIT1("1BIT", 1, CellType.Kind.UNSIGNED),
        BIT2("2BIT", 2, CellType.Kind.UNSIGNED),
        BIT4("4BIT", 4, CellType.Kind.UNSIGNED),
        U8("8BIT_U", 8, CellType.Kind.UNSIGNED),
        S8("8BIT_S", 8, CellType.Kind.SIGNED),
        U16("16BIT_U", 16, CellType.Kind.UNSIGNED),
        S16("16BIT_S", 16, CellType.Kind.SIGNED),
        U32("32BIT_U", 32, CellType.Kind.UNSIGNED),
        S32("32BIT_S", 32, CellType.Kind.SIGNED),
        F32("32BIT_REAL", 32, CellType.Kind.FLOAT),
        F64("64BIT_REAL", 64, CellType.Kind.FLOAT);

        final String text;
        final int bits;
        final CellType.Kind kind;

        Depth(String text, int bits, CellType.Kind kind) {
            this.text = text;
            this.bits = bits;
            this.kind = kind;
        }

        /** Der Name in GeoRaster, etwa {@code 16BIT_S}. */
        public String text() { return text; }

        public int bits() { return bits; }

        public CellType cellType() { return new CellType(kind, bits); }

        static Depth of(String text) throws GeoTiffException {
            for (Depth d : values()) {
                if (d.text.equalsIgnoreCase(text.trim())) {
                    return d;
                }
            }
            throw new GeoTiffException("Unbekannte Zelltiefe im GeoRaster: " + text);
        }

        /** Die Tiefe, in der ein Zahlentyp ohne Verlust Platz hat, oder {@code null}. */
        public static Depth holding(CellType t) {
            return switch (t.kind()) {
                case UNSIGNED -> t.bits() <= 8 ? U8 : t.bits() <= 16 ? U16 : t.bits() <= 32 ? U32 : F64;
                case SIGNED -> t.bits() <= 8 ? S8 : t.bits() <= 16 ? S16 : t.bits() <= 32 ? S32 : F64;
                case FLOAT -> t.bits() <= 32 ? F32 : F64;
                default -> null;
            };
        }
    }

    /** Der Namensraum der GeoRaster-Metadaten. */
    public static final String NAMESPACE = "http://xmlns.oracle.com/spatial/georaster";

    public enum Interleaving { BSQ, BIL, BIP }

    /**
     * Was eine Ebene über sich sagt.
     *
     * @param noData   Werte ohne Daten, je Eintrag {untere, obere} Grenze (gleich bei einem einzelnen Wert)
     * @param scaling  {a0, a1, b0, b1}: Wert = (a0 + a1 · Zelle) / (b0 + b1 · Zelle), oder {@code null}
     * @param colours  Farbtabelle (0xRRGGBB je Wert) oder {@code null}
     */
    public record Layer(String id, List<double[]> noData, double[] scaling, int[] colours) { }

    private int rasterType;
    private int rows;
    private int cols;
    private int bands = 1;
    private int ultRow;
    private int ultCol;
    private int rowBlock;
    private int colBlock;
    private int bandBlock = 1;
    private Depth depth;
    private Interleaving interleaving = Interleaving.BSQ;
    private String compression = "NONE";
    private int pyramidLevels;
    private boolean referenced;
    private int srid;
    private double[] transform;
    private String georeferenceProblem = "";
    private boolean center = true;
    private int[] defaultRgb;
    private final Map<Integer, Layer> layers = new TreeMap<>();

    private GeoRasterInfo() { }

    /**
     * Liest das XML der Metadaten.
     *
     * @throws GeoTiffException wenn Wesentliches fehlt oder nicht zu deuten ist
     */
    public static GeoRasterInfo parse(String xml) throws GeoTiffException {
        Element root;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            f.setNamespaceAware(true);
            root = f.newDocumentBuilder().parse(new InputSource(new StringReader(xml))).getDocumentElement();
        } catch (Exception ex) {
            throw new GeoTiffException("Die Metadaten des GeoRasters sind kein lesbares XML", ex);
        }
        GeoRasterInfo g = new GeoRasterInfo();
        Element object = child(root, "objectInfo");
        Element raster = child(root, "rasterInfo");
        if (raster == null) {
            throw new GeoTiffException("Das GeoRaster hat keine Angaben zum Raster; vielleicht ist es leer oder erst angelegt");
        }
        g.rasterType = (int) number(child(object, "rasterType"), 0);
        g.depth = Depth.of(text(child(raster, "cellDepth"), "8BIT_U"));
        for (Element d : children(raster, "dimensionSize")) {
            int size = (int) number(child(d, "size"), 0);
            switch (d.getAttribute("type").toUpperCase(Locale.ROOT)) {
                case "ROW" -> g.rows = size;
                case "COLUMN" -> g.cols = size;
                case "BAND" -> g.bands = Math.max(1, size);
                default -> { }
            }
        }
        if (g.rows < 1 || g.cols < 1) {
            throw new GeoTiffException("Das GeoRaster nennt keine Größe");
        }
        Element ult = child(raster, "ULTCoordinate");
        g.ultRow = (int) number(child(ult, "row"), 0);
        g.ultCol = (int) number(child(ult, "column"), 0);
        Element blocking = child(raster, "blocking");
        boolean blocked = blocking != null && !"NONE".equalsIgnoreCase(text(child(blocking, "type"), "REGULAR"));
        g.rowBlock = blocked ? (int) number(child(blocking, "rowBlockSize"), g.rows) : g.rows;
        g.colBlock = blocked ? (int) number(child(blocking, "columnBlockSize"), g.cols) : g.cols;
        g.bandBlock = blocked ? (int) number(child(blocking, "bandBlockSize"), g.bands) : g.bands;
        if (g.rowBlock < 1 || g.colBlock < 1 || g.bandBlock < 1) {
            throw new GeoTiffException("Das GeoRaster nennt keine gültige Blockgröße");
        }
        g.interleaving = Interleaving.valueOf(text(child(raster, "interleaving"), "BSQ").trim().toUpperCase(Locale.ROOT));
        Element pyramid = child(raster, "pyramid");
        if (pyramid != null && !"NONE".equalsIgnoreCase(text(child(pyramid, "type"), "NONE"))) {
            g.pyramidLevels = (int) number(child(pyramid, "maxLevel"), 0);
        }
        Element compression = child(raster, "compression");
        g.compression = text(child(compression, "type"), "NONE").trim().toUpperCase(Locale.ROOT);
        int red = (int) number(child(object, "defaultRed"), 0);
        int green = (int) number(child(object, "defaultGreen"), 0);
        int blue = (int) number(child(object, "defaultBlue"), 0);
        if (red > 0 && green > 0 && blue > 0) {
            g.defaultRgb = new int[] {red, green, blue};
        }
        g.location(child(root, "spatialReferenceInfo"));
        Element layerInfo = child(root, "layerInfo");
        if (layerInfo != null) {
            for (Node n = layerInfo.getFirstChild(); n != null; n = n.getNextSibling()) {
                if (n instanceof Element e && (local(e).equals("objectLayer") || local(e).equals("subLayer"))) {
                    g.layers.put((int) number(child(e, "layerNumber"), local(e).equals("objectLayer") ? 0 : -1), layer(e));
                }
            }
        }
        return g;
    }

    /** Lage aus dem Polynom ersten Grades: Zeile und Spalte als lineare Funktion der Koordinaten. */
    private void location(Element sri) {
        if (sri == null || !"true".equalsIgnoreCase(text(child(sri, "isReferenced"), "false"))) {
            return;
        }
        referenced = true;
        srid = (int) number(child(sri, "SRID"), 0);
        if (!"true".equalsIgnoreCase(text(child(sri, "isRectified"), "true"))) {
            georeferenceProblem = "Das GeoRaster ist nicht entzerrt; seine Lage lässt sich nicht als Abbildung angeben";
            return;
        }
        Element model = child(sri, "polynomialModel");
        if (model == null) {
            georeferenceProblem = "Das GeoRaster nennt eine Lage ohne Polynom";
            return;
        }
        BigDecimal[] p = coefficients(child(model, "pPolynomial"));
        BigDecimal[] q = coefficients(child(model, "qPolynomial"));
        BigDecimal[] r = coefficients(child(model, "rPolynomial"));
        BigDecimal[] s = coefficients(child(model, "sPolynomial"));
        if (p == null || r == null || p.length != 3 || r.length != 3 || q == null || s == null || q.length != 1 || s.length != 1
                || q[0].signum() == 0 || s[0].signum() == 0) {
            georeferenceProblem = "Die Lage des GeoRasters ist kein Polynom ersten Grades; solche Raster öffnen sich ohne Lage";
            return;
        }
        // Dezimal gerechnet: Oracle schreibt die Beiwerte als Dezimalzahlen, so kommt aus 0.1 wieder genau 10 heraus
        BigDecimal rowOff = big(model, "rowOff", "0");
        BigDecimal colOff = big(model, "columnOff", "0");
        BigDecimal xOff = big(model, "xOff", "0");
        BigDecimal yOff = big(model, "yOff", "0");
        BigDecimal rowScale = big(model, "rowScale", "1");
        BigDecimal colScale = big(model, "columnScale", "1");
        BigDecimal xScale = big(model, "xScale", "1");
        BigDecimal yScale = big(model, "yScale", "1");
        if (rowScale.signum() == 0 || colScale.signum() == 0 || xScale.signum() == 0 || yScale.signum() == 0) {
            georeferenceProblem = "Die Lage des GeoRasters ist entartet";
            return;
        }
        // Zeile = a0 + a1·X + a2·Y, Spalte = b0 + b1·X + b2·Y, nach Abzug von Versatz und Maßstab der Normierung
        BigDecimal a1 = div(rowScale.multiply(p[1]), q[0].multiply(xScale));
        BigDecimal a2 = div(rowScale.multiply(p[2]), q[0].multiply(yScale));
        BigDecimal a0 = rowOff.add(div(rowScale.multiply(p[0]), q[0])).subtract(a1.multiply(xOff)).subtract(a2.multiply(yOff));
        BigDecimal b1 = div(colScale.multiply(r[1]), s[0].multiply(xScale));
        BigDecimal b2 = div(colScale.multiply(r[2]), s[0].multiply(yScale));
        BigDecimal b0 = colOff.add(div(colScale.multiply(r[0]), s[0])).subtract(b1.multiply(xOff)).subtract(b2.multiply(yOff));
        BigDecimal det = a1.multiply(b2).subtract(a2.multiply(b1));
        if (det.signum() == 0) {
            georeferenceProblem = "Die Lage des GeoRasters ist entartet";
            return;
        }
        // Ganze Zellkoordinaten meinen bei CENTER die Zellmitte, bei UPPERLEFT die linke obere Ecke
        center = "CENTER".equalsIgnoreCase(text(child(sri, "modelCoordinateLocation"), "CENTER"));
        BigDecimal shift = center ? new BigDecimal("0.5") : BigDecimal.ZERO;
        BigDecimal r0 = BigDecimal.valueOf(ultRow).subtract(shift).subtract(a0);
        BigDecimal c0 = BigDecimal.valueOf(ultCol).subtract(shift).subtract(b0);
        transform = new double[] {
            div(b2.multiply(r0).subtract(a2.multiply(c0)), det).doubleValue(), div(a2.negate(), det).doubleValue(), div(b2, det).doubleValue(),
            div(a1.multiply(c0).subtract(b1.multiply(r0)), det).doubleValue(), div(a1, det).doubleValue(), div(b1.negate(), det).doubleValue()};
        if (!Double.isFinite(transform[0] + transform[1] + transform[2] + transform[3] + transform[4] + transform[5])) {
            transform = null;
            georeferenceProblem = "Die Lage des GeoRasters ist entartet";
        }
    }

    private static BigDecimal div(BigDecimal a, BigDecimal b) {
        return a.divide(b, MathContext.DECIMAL128);
    }

    private static BigDecimal big(Element e, String name, String fallback) {
        String s = e.getAttribute(name).trim();
        try {
            return new BigDecimal(s.isEmpty() ? fallback : s);
        } catch (NumberFormatException ex) {
            return new BigDecimal(fallback);
        }
    }

    private static Layer layer(Element e) {
        List<double[]> none = new ArrayList<>();
        for (Element nd : children(e, "NODATA")) {
            Element v = child(nd, "value");
            if (v != null) {
                double x = number(v, Double.NaN);
                if (!Double.isNaN(x)) {
                    none.add(new double[] {x, x});
                }
                continue;
            }
            // Ein Bereich: die ersten beiden Zahlen darin, welche Namen die Grenzen auch tragen
            List<Double> found = new ArrayList<>();
            collectNumbers(nd, found);
            if (found.size() >= 2) {
                none.add(new double[] {Math.min(found.get(0), found.get(1)), Math.max(found.get(0), found.get(1))});
            } else if (found.size() == 1) {
                none.add(new double[] {found.get(0), found.get(0)});
            }
        }
        double[] scaling = null;
        Element sf = child(e, "scalingFunction");
        if (sf != null) {
            scaling = new double[] {number(child(sf, "a0"), 0), number(child(sf, "a1"), 1), number(child(sf, "b0"), 1), number(child(sf, "b1"), 0)};
        }
        int[] colours = null;
        Element map = child(e, "colorMap");
        if (map != null) {
            List<int[]> cells = new ArrayList<>();
            int max = -1;
            for (Element c : children(child(map, "colors"), "cell")) {
                int value = (int) attribute(c, "value", -1);
                if (value >= 0 && value < 65536) {
                    int rgb = ((int) attribute(c, "red", 0) & 0xFF) << 16 | ((int) attribute(c, "green", 0) & 0xFF) << 8 | (int) attribute(c, "blue", 0) & 0xFF;
                    cells.add(new int[] {value, rgb});
                    max = Math.max(max, value);
                }
            }
            if (max >= 0) {
                colours = new int[max + 1];
                for (int[] c : cells) {
                    colours[c[0]] = c[1];
                }
            }
        }
        return new Layer(text(child(e, "layerID"), ""), List.copyOf(none), scaling, colours);
    }

    private static void collectNumbers(Element e, List<Double> out) {
        for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element c) {
                if (c.getFirstChild() != null && c.getFirstChild().getNextSibling() == null && !(c.getFirstChild() instanceof Element)) {
                    double v = number(c, Double.NaN);
                    if (!Double.isNaN(v)) {
                        out.add(v);
                    }
                } else {
                    collectNumbers(c, out);
                }
            }
        }
    }

    private static BigDecimal[] coefficients(Element poly) {
        if (poly == null) {
            return null;
        }
        if (!"1".equals(poly.getAttribute("pType").trim()) && !poly.getAttribute("pType").isEmpty()) {
            return null;
        }
        String s = text(child(poly, "polynomialCoefficients"), "").trim();
        if (s.isEmpty()) {
            return new BigDecimal[0];
        }
        String[] parts = s.split("\\s+");
        BigDecimal[] out = new BigDecimal[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                out[i] = new BigDecimal(parts[i]);
            } catch (NumberFormatException ex) {
                return null;
            }
        }
        // nVars = 2, Grad 1: 1, X, Y. Ein Polynom ohne X- oder Y-Glied kommt nicht vor.
        int vars = (int) attribute(poly, "nVars", 2);
        int order = (int) attribute(poly, "order", 1);
        if (out.length == 1 && order == 0) {
            return out;
        }
        return vars == 2 && order == 1 ? out : null;
    }

    // ------------------------------------------------------------------ XML

    private static String local(Element e) {
        return e.getLocalName() != null ? e.getLocalName() : e.getTagName();
    }

    private static Element child(Element parent, String name) {
        if (parent == null) {
            return null;
        }
        for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && local(e).equals(name)) {
                return e;
            }
        }
        return null;
    }

    private static List<Element> children(Element parent, String name) {
        List<Element> out = new ArrayList<>();
        if (parent == null) {
            return out;
        }
        NodeList list = parent.getChildNodes();
        for (int i = 0; i < list.getLength(); i++) {
            if (list.item(i) instanceof Element e && local(e).equals(name)) {
                out.add(e);
            }
        }
        return out;
    }

    private static String text(Element e, String fallback) {
        return e == null ? fallback : e.getTextContent().trim();
    }

    private static double number(Element e, double fallback) {
        if (e == null) {
            return fallback;
        }
        try {
            return Double.parseDouble(e.getTextContent().trim());
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static double attribute(Element e, String name, double fallback) {
        String s = e.getAttribute(name).trim();
        if (s.isEmpty()) {
            return fallback;
        }
        try {
            return Double.parseDouble(s);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------ Angaben

    /** 20001 = ein Band, 21001 = mehrere. */
    public int getRasterType() { return rasterType; }

    public int getRows() { return rows; }

    public int getColumns() { return cols; }

    public int getBands() { return bands; }

    public int getRowBlock() { return rowBlock; }

    public int getColumnBlock() { return colBlock; }

    public int getBandBlock() { return bandBlock; }

    public Depth getDepth() { return depth; }

    public Interleaving getInterleaving() { return interleaving; }

    /** {@code NONE}, {@code DEFLATE}, {@code JPEG-F} … */
    public String getCompression() { return compression; }

    /** Zahl der Pyramidenstufen über der vollen Auflösung. */
    public int getPyramidLevels() { return pyramidLevels; }

    /** Zeilen einer Pyramidenstufe; jede halbiert die vorige und rundet ab. */
    public int rowsAt(int level) { return Math.max(1, rows >> level); }

    public int columnsAt(int level) { return Math.max(1, cols >> level); }

    public boolean isReferenced() { return referenced; }

    /** Die SRID oder 0. */
    public int getSrid() { return srid; }

    /** Abbildung von Zellecken auf Koordinaten wie in GeoTIFF, oder {@code null}. */
    public double[] getTransform() { return transform == null ? null : transform.clone(); }

    /** {@code true}: Ganze Zellkoordinaten meinen die Zellmitte ({@code CENTER}), sonst die linke obere Ecke. */
    public boolean isCenter() { return center; }

    /** Linke obere Zelle in Oracles Zellkoordinaten: Zeile, Spalte. */
    public int[] getUlt() { return new int[] {ultRow, ultCol}; }

    /** Warum eine genannte Lage nicht übernommen wird, oder leer. */
    public String getGeoreferenceProblem() { return georeferenceProblem; }

    /** Bänder für Rot, Grün und Blau ab 1, oder {@code null}. */
    public int[] getDefaultRgb() { return defaultRgb == null ? null : defaultRgb.clone(); }

    /** Was Ebene {@code n} sagt (0 = ganzes Objekt, {@code b + 1} = Band {@code b}), oder {@code null}. */
    public Layer getLayer(int n) { return layers.get(n); }

    /** Werte ohne Daten, die für ein Band gelten: die des ganzen Objekts und die eigenen. */
    public List<double[]> noDataFor(int band) {
        List<double[]> out = new ArrayList<>();
        for (int n : new int[] {0, band + 1}) {
            Layer l = layers.get(n);
            if (l != null) {
                out.addAll(l.noData());
            }
        }
        return out;
    }

    /** Die Farbtabelle des ersten Bandes oder des ganzen Objekts, oder {@code null}. */
    public int[] colourTable() {
        for (int n : new int[] {1, 0}) {
            Layer l = layers.get(n);
            if (l != null && l.colours() != null) {
                return l.colours().clone();
            }
        }
        return null;
    }
}
