package com.dan.studio;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.Deflater;

import javax.swing.SwingUtilities;

import com.dan.crs.CrsRegistry;
import com.dan.geotiff.CellType;
import com.dan.geotiff.GeoTiffFile;
import com.dan.geotiff.GeoTiffWriter;
import com.dan.geotiff.RasterSource;
import com.dan.georaster.GeoRasterCatalog;
import com.dan.georaster.GeoRasterInfo;
import com.dan.georaster.GeoRasterInfo.Depth;
import com.dan.georaster.GeoRasterKey;
import com.dan.georaster.GeoRasterSource;
import com.dan.georaster.GeoRasterWriter;
import com.dan.georaster.GeoRasterWriter.Compression;
import com.dan.georaster.Profile;
import com.dan.layer.Layer;
import com.dan.raster.RasterExport;

/**
 * Prüflauf der Phase 9 (Oracle GeoRaster), in NetBeans mit Umschalt+F6.
 * <p>
 * Ohne Datenbank: die Metadaten, wie Oracle sie in deiner Datenbank geschrieben hat, und Oracles Ablage der Blöcke,
 * im Speicher nachgebaut, in allen Zelltiefen und Verschachtelungen.
 * <p>
 * Mit Oracle: Das Profil ist {@code DB02@PDBORCL} auf diesem Rechner oder, wenn gesetzt, die Umgebungsvariable
 * {@code GTS_ORACLE} ({@code benutzer@rechner:port/dienst}). Das Passwort kommt aus {@code GTS_ORACLE_PASSWORT} oder
 * aus einem Fenster. Geschrieben wird nur in die Prüftabellen {@code GTS_PRUEF_RASTER}, {@code GTS_PRUEF_RASTER_RDT} und
 * die Sequence dazu; am Ende sind sie wieder weg. Schiedsrichter ist Oracle selbst: {@code SDO_GEOR.getCellValue},
 * {@code SDO_GEOR.getModelCoordinate} und {@code SDO_GEOR.validateGeoRaster}. Ist keine Datenbank erreichbar, wird
 * dieser Teil übersprungen und das gemeldet.
 */
final class Phase9Check extends Bench {

    static final String TABLE = "GTS_PRUEF_RASTER";
    private static final Path FIX = Path.of("test/daten/georaster");
    private static final Path READ = Path.of("test/daten/lesen");
    private static final String NS = "http://xmlns.oracle.com/spatial/georaster";
    private static Profile profile;
    private static char[] password;
    private static final List<GeoRasterKey> written = new ArrayList<>();

    private Phase9Check() { }

    public static void main(String[] args) throws Exception {
        run("Phase9Check", () -> {
            System.out.println("Ohne Datenbank: Metadaten und Blöcke, wie Oracle sie ablegt");
            metadata();
            memory();
            shortNoData();
            keys();
            System.out.println("\nSchreiben ohne Datenbank: was der Schreiber an Oracle schickt, zurückgelesen");
            offline();
            String why = connect();
            if (!why.isEmpty()) {
                System.out.println("\nMit Oracle");
                System.out.println("  --      übersprungen: " + why);
                return;
            }
            try (Connection con = profile.connect(password)) {
                System.out.println("\nMit Oracle: " + profile.describe());
                environment(con);
                GeoRasterWriter.dropTable(con, TABLE);
                try {
                    types(con);
                    copies(con);
                    foreign(con);
                    System.out.println("\nGroße Raster und Abbrechen");
                    large(con);
                    cancel(con);
                    System.out.println("\nIm Programm");
                    launch();
                    program();
                } finally {
                    // Auch nach einem Abbruch des Prüflaufs bleibt nichts in der Datenbank zurück
                    System.out.println("\nAufräumen");
                    cleanup(con);
                }
            }
        });
    }

    private static String say(String format, Object... a) {
        return String.format(Locale.GERMANY, format, a);
    }

    // ------------------------------------------------------------------ Metadaten aus deiner Datenbank

    private static void metadata() throws Exception {
        GeoRasterInfo g = GeoRasterInfo.parse(Files.readString(FIX.resolve("gr_simple_1.xml")));
        double[] t = g.getTransform();
        boolean ok = g.getRows() == 960 && g.getColumns() == 1116 && g.getBands() == 1 && g.getDepth() == Depth.F32 && g.getRowBlock() == 512
                && g.getPyramidLevels() == 4 && g.getSrid() == 3824 && g.isCenter() && t != null && Math.abs(t[0] - 5.8) < 1e-9 && Math.abs(t[3] - 55.2) < 1e-12
                && Math.abs(t[1] - 1 / 120.0) < 1e-15 && Math.abs(t[5] + 1 / 120.0) < 1e-15 && t[2] == 0 && t[4] == 0
                && g.noDataFor(0).size() == 1 && g.noDataFor(0).get(0)[0] == -3.39999995214436E38;
        report(say("GR_SIMPLE 1 (von GDAL, Lage an der Zellmitte): 960 × 1116 Float32, Ecke %.3f° O %.3f° N, Zelle 1/120°, NoData", t == null ? 0 : t[0],
                t == null ? 0 : t[3]), ok, Arrays.toString(t));

        GeoRasterInfo a = GeoRasterInfo.parse(Files.readString(FIX.resolve("probe_a.xml")));
        GeoRasterSource sa = new GeoRasterSource("A", a, CrsRegistry.find(25832), null, new Memory());
        ok = Arrays.equals(a.getTransform(), new double[] {560000, 10, 0, 5930000, 0, -10}) && !a.isCenter() && a.getBands() == 2
                && sa.getMetadata().getDescription(0).equals("Höhe über NN") && sa.getMetadata().getScale(0) == 0.5 && sa.getMetadata().getOffset(0) == 5
                && sa.getGeoReference().getEpsg() == 25832;
        report("Schreibprobe A (Lage an der Ecke): Abbildung genau 560000 / 10 / 5930000 / -10, Bandname mit Umlauten, Skalierung 0,5 und 5", ok,
                Arrays.toString(a.getTransform()));

        GeoRasterInfo c = GeoRasterInfo.parse(Files.readString(FIX.resolve("probe_c.xml")));
        GeoRasterSource sc = new GeoRasterSource("C", c, null, null, new Memory());
        report("Schreibprobe C: Farbtabelle Rot, Grün, Blau an den Werten 0, 1, 2; ohne Lage",
                Arrays.equals(sc.getColorTable(), new int[] {0xFF0000, 0x008000, 0x0000FF}) && sc.getGeoReference().getTransform() == null
                        && sc.getBandMeaning(0).equals("Farbtabelle"), Arrays.toString(sc.getColorTable()));
    }

    // ------------------------------------------------------------------ Oracles Ablage im Speicher nachgebaut

    /** Blöcke im Speicher. */
    static final class Memory implements GeoRasterSource.Blocks {
        final Map<String, byte[]> blocks = new HashMap<>();
        int fetched;

        @Override
        public byte[] fetch(int level, int bandBlock, int rowBlock, int colBlock) {
            fetched++;
            return blocks.get(level + "/" + bandBlock + "/" + rowBlock + "/" + colBlock);
        }

        @Override
        public void close() { }
    }

    /**
     * Wie ein Raster in Oracle liegt.
     *
     * @param bandBlock Bänder je Block
     * @param noData    NoData als {untere, obere} Grenze, oder {@code null}
     * @param ult       linke obere Zelle in Oracles Zählung: Zeile, Spalte
     */
    record Layout(String title, Depth depth, int bands, String interleave, int bandBlock, int rowBlock, int colBlock, int rows, int cols, int levels,
                  String compression, boolean rawDeflate, double[] noData, int[] ult) {
    }

    private static final Layout[] LAYOUTS = {
        new Layout("1BIT", Depth.BIT1, 1, "BSQ", 1, 32, 32, 100, 70, 2, "NONE", false, null, new int[2]),
        new Layout("2BIT", Depth.BIT2, 1, "BSQ", 1, 32, 32, 100, 70, 2, "NONE", false, null, new int[2]),
        new Layout("4BIT", Depth.BIT4, 1, "BSQ", 1, 32, 32, 100, 70, 2, "NONE", false, null, new int[2]),
        new Layout("8BIT_U", Depth.U8, 1, "BSQ", 1, 32, 32, 100, 70, 3, "NONE", false, new double[] {255, 255}, new int[2]),
        new Layout("8BIT_S", Depth.S8, 1, "BSQ", 1, 32, 32, 100, 70, 3, "NONE", false, new double[] {-128, -128}, new int[2]),
        new Layout("16BIT_U", Depth.U16, 1, "BSQ", 1, 32, 32, 100, 70, 3, "NONE", false, new double[] {65535, 65535}, new int[2]),
        new Layout("16BIT_S", Depth.S16, 1, "BSQ", 1, 32, 32, 100, 70, 3, "NONE", false, new double[] {-32768, -32768}, new int[2]),
        new Layout("32BIT_U", Depth.U32, 1, "BSQ", 1, 32, 32, 100, 70, 3, "NONE", false, new double[] {4294967295.0, 4294967295.0}, new int[2]),
        new Layout("32BIT_S", Depth.S32, 1, "BSQ", 1, 32, 32, 100, 70, 3, "NONE", false, new double[] {-2147483648.0, -2147483648.0}, new int[2]),
        new Layout("32BIT_REAL", Depth.F32, 1, "BSQ", 1, 32, 32, 100, 70, 3, "NONE", false, new double[] {-3.39999995214436E38, -3.39999995214436E38},
            new int[2]),
        new Layout("64BIT_REAL", Depth.F64, 1, "BSQ", 1, 32, 32, 100, 70, 3, "NONE", false, new double[] {-9999, -9999}, new int[2]),
        new Layout("4 Bänder BIP zu je 4 (wie GR_SIMPLE 3)", Depth.U8, 4, "BIP", 4, 32, 32, 90, 75, 2, "NONE", false, null, new int[2]),
        new Layout("3 Bänder BIL zu je 3", Depth.U8, 3, "BIL", 3, 32, 32, 90, 75, 2, "NONE", false, null, new int[2]),
        new Layout("3 Bänder BSQ einzeln", Depth.S16, 3, "BSQ", 1, 32, 32, 90, 75, 2, "NONE", false, null, new int[2]),
        new Layout("3 Bänder BSQ zu je 3", Depth.F32, 3, "BSQ", 3, 32, 32, 90, 75, 2, "NONE", false, null, new int[2]),
        new Layout("5 Bänder BIP zu je 2, letzter Block halb leer", Depth.U16, 5, "BIP", 2, 32, 32, 90, 75, 1, "NONE", false, null, new int[2]),
        new Layout("Streifen 3 × 53 (wie GR_SIMPLE 6)", Depth.U16, 1, "BIP", 1, 3, 53, 47, 53, 0, "NONE", false, null, new int[2]),
        new Layout("DEFLATE mit zlib-Kopf", Depth.F32, 1, "BSQ", 1, 32, 32, 100, 70, 3, "DEFLATE", false, null, new int[2]),
        new Layout("DEFLATE ohne Kopf", Depth.S16, 2, "BSQ", 1, 32, 32, 100, 70, 2, "DEFLATE", true, null, new int[2]),
        new Layout("NoData als Bereich -10 bis -5", Depth.F64, 1, "BSQ", 1, 32, 32, 100, 70, 1, "NONE", false, new double[] {-10, -5}, new int[2]),
        new Layout("linke obere Zelle bei 100/200", Depth.S32, 1, "BSQ", 1, 32, 32, 60, 50, 1, "NONE", false, null, new int[] {100, 200}),
    };

    /** Der Wert, den eine Zelle im nachgebauten Raster hat, vor NoData. */
    static double cell(Depth d, int level, int band, int r, int c) {
        long base = Math.floorMod(level * 7919L + band * 104729L + r * 31L + c * 17L, 1000);
        return switch (d) {
            case BIT1 -> base % 2;
            case BIT2 -> base % 4;
            case BIT4 -> base % 16;
            case U8 -> base % 250;
            case S8 -> base % 240 - 120;
            case U16 -> base * 61;
            case S16 -> base * 61 - 30000;
            case U32 -> base * 4_000_000L;
            case S32 -> base * 4_000_000L - 2_000_000_000L;
            case F32 -> (float) (base / 7.0 - 50);
            case F64 -> base / 7.0 - 50 + 1e-9 * band;
        };
    }

    /** Wo das nachgebaute Raster NoData trägt. */
    static boolean hole(int band, int r, int c) {
        return (r * 3 + c * 5 + band) % 37 == 0;
    }

    /** Der erwartete Wert nach dem Lesen: {@code NaN} ohne Daten. */
    static double expected(Layout l, int level, int band, int r, int c) {
        double v = l.noData() != null && l.noData()[0] == l.noData()[1] && hole(band, r, c) ? l.noData()[0] : cell(l.depth(), level, band, r, c);
        if (l.depth() == Depth.F32) {
            v = (float) v; // so steht es in der Zelle
        }
        if (l.noData() != null) {
            double lo = l.depth() == Depth.F32 ? (float) l.noData()[0] : l.noData()[0];
            double hi = l.depth() == Depth.F32 ? (float) l.noData()[1] : l.noData()[1];
            if (v >= lo && v <= hi) {
                return Double.NaN;
            }
        }
        return v;
    }

    /** Legt die Blöcke ab, wie Oracle es tut: big-endian, aufgefüllt, kleine Pyramidenstufen auf ihre Größe geschrumpft. */
    static Memory store(Layout l) throws IOException {
        Memory m = new Memory();
        int bandBlocks = (l.bands() + l.bandBlock() - 1) / l.bandBlock();
        for (int level = 0; level <= l.levels(); level++) {
            int lh = Math.max(1, l.rows() >> level);
            int lw = Math.max(1, l.cols() >> level);
            boolean small = level > 0 && lh <= l.rowBlock() / 2 && lw <= l.colBlock() / 2;
            int br = small ? lh : l.rowBlock();
            int bc = small ? lw : l.colBlock();
            for (int bb = 0; bb < bandBlocks; bb++) {
                for (int rb = 0; rb * br < lh; rb++) {
                    for (int cb = 0; cb * bc < lw; cb++) {
                        // Die Zellen des Blocks in der Reihenfolge, in der sie gespeichert werden
                        List<double[]> order = new ArrayList<>();
                        for (int a = 0; a < (l.interleave().equals("BSQ") ? l.bandBlock() : br); a++) {
                            for (int b = 0; b < (l.interleave().equals("BSQ") ? br : l.interleave().equals("BIL") ? l.bandBlock() : bc); b++) {
                                for (int k = 0; k < (l.interleave().equals("BIP") ? l.bandBlock() : bc); k++) {
                                    int band;
                                    int r;
                                    int c;
                                    switch (l.interleave()) {
                                        case "BSQ" -> {
                                            band = a;
                                            r = b;
                                            c = k;
                                        }
                                        case "BIL" -> {
                                            r = a;
                                            band = b;
                                            c = k;
                                        }
                                        default -> {
                                            r = a;
                                            c = b;
                                            band = k;
                                        }
                                    }
                                    int gb = bb * l.bandBlock() + band;
                                    int gr = rb * br + r;
                                    int gc = cb * bc + c;
                                    boolean inside = gb < l.bands() && gr < lh && gc < lw;
                                    double v = !inside ? 0 : l.noData() != null && l.noData()[0] == l.noData()[1] && hole(gb, gr, gc) ? l.noData()[0]
                                            : cell(l.depth(), level, gb, gr, gc);
                                    order.add(new double[] {v});
                                }
                            }
                        }
                        byte[] raw = pack(l.depth(), order);
                        m.blocks.put(level + "/" + bb + "/" + rb + "/" + cb, l.compression().equals("DEFLATE") ? deflate(raw, l.rawDeflate()) : raw);
                    }
                }
            }
        }
        return m;
    }

    private static byte[] pack(Depth d, List<double[]> values) {
        int bits = d.bits();
        if (bits < 8) {
            byte[] out = new byte[(values.size() * bits + 7) / 8];
            for (int i = 0; i < values.size(); i++) {
                int v = (int) values.get(i)[0];
                int bit = i * bits;
                out[bit / 8] |= (byte) (v << (8 - bits - bit % 8));
            }
            return out;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(values.size() * bits / 8);
        for (double[] x : values) {
            double v = x[0];
            long b = switch (d) {
                case F32 -> Float.floatToRawIntBits((float) v);
                case F64 -> Double.doubleToRawLongBits(v);
                default -> (long) v;
            };
            for (int i = bits / 8 - 1; i >= 0; i--) {
                out.write((int) (b >>> (8 * i)));
            }
        }
        return out.toByteArray();
    }

    private static byte[] deflate(byte[] raw, boolean bare) {
        Deflater d = new Deflater(6, bare);
        d.setInput(raw);
        d.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[1 << 16];
        while (!d.finished()) {
            out.write(buf, 0, d.deflate(buf));
        }
        d.end();
        return out.toByteArray();
    }

    /** Metadaten im Stil von Oracle: dieselben Elemente in derselben Reihenfolge wie in deiner Datenbank. */
    static String xml(Layout l) {
        StringBuilder s = new StringBuilder("<georasterMetadata xmlns=\"" + NS + "\">\n<objectInfo><rasterType>" + (l.bands() == 1 ? 20001 : 21001)
                + "</rasterType><isBlank>false</isBlank></objectInfo>\n<rasterInfo><cellRepresentation>UNDEFINED</cellRepresentation><cellDepth>"
                + l.depth().text() + "</cellDepth><totalDimensions>" + (l.bands() == 1 ? 2 : 3) + "</totalDimensions>"
                + "<dimensionSize type=\"ROW\"><size>" + l.rows() + "</size></dimensionSize><dimensionSize type=\"COLUMN\"><size>" + l.cols()
                + "</size></dimensionSize>");
        if (l.bands() > 1) {
            s.append("<dimensionSize type=\"BAND\"><size>").append(l.bands()).append("</size></dimensionSize>");
        }
        s.append("<ULTCoordinate><row>").append(l.ult()[0]).append("</row><column>").append(l.ult()[1]).append("</column></ULTCoordinate>");
        s.append("<blocking><type>REGULAR</type><rowBlockSize>").append(l.rowBlock()).append("</rowBlockSize><columnBlockSize>").append(l.colBlock())
                .append("</columnBlockSize>");
        if (l.bands() > 1) {
            s.append("<bandBlockSize>").append(l.bandBlock()).append("</bandBlockSize>");
        }
        s.append("</blocking><interleaving>").append(l.interleave()).append("</interleaving>");
        s.append(l.levels() > 0 ? "<pyramid><type>DECREASE</type><resampling>AVERAGE4</resampling><maxLevel>" + l.levels() + "</maxLevel></pyramid>"
                : "<pyramid><type>NONE</type></pyramid>");
        s.append("<compression><type>").append(l.compression()).append("</type></compression></rasterInfo>\n");
        // x = 1000 + 2 · Spalte, y = 5000 - 2 · Zeile, an der Zellecke; Zellkoordinaten mit der linken oberen Zelle von Oracle
        s.append("<spatialReferenceInfo><isReferenced>true</isReferenced><isRectified>true</isRectified><SRID>25832</SRID>"
                + "<modelCoordinateLocation>UPPERLEFT</modelCoordinateLocation><modelType>FunctionalFitting</modelType>"
                + "<polynomialModel rowOff=\"0\" columnOff=\"0\" xOff=\"0\" yOff=\"0\" zOff=\"0\" rowScale=\"1\" columnScale=\"1\" xScale=\"1\" yScale=\"1\" zScale=\"1\">"
                + "<pPolynomial pType=\"1\" nVars=\"2\" order=\"1\" nCoefficients=\"3\"><polynomialCoefficients>" + (2500 + l.ult()[0]) + " 0 -0.5"
                + "</polynomialCoefficients></pPolynomial><qPolynomial pType=\"1\" nVars=\"0\" order=\"0\" nCoefficients=\"1\"><polynomialCoefficients>1"
                + "</polynomialCoefficients></qPolynomial><rPolynomial pType=\"1\" nVars=\"2\" order=\"1\" nCoefficients=\"3\"><polynomialCoefficients>"
                + (l.ult()[1] - 500) + " 0.5 0</polynomialCoefficients></rPolynomial><sPolynomial pType=\"1\" nVars=\"0\" order=\"0\" nCoefficients=\"1\">"
                + "<polynomialCoefficients>1</polynomialCoefficients></sPolynomial></polynomialModel></spatialReferenceInfo>\n");
        if (l.noData() != null) {
            String nd = l.noData()[0] == l.noData()[1] ? "<value>" + l.noData()[0] + "</value>"
                    : "<range><min>" + l.noData()[0] + "</min><max>" + l.noData()[1] + "</max></range>";
            s.append("<layerInfo><layerDimension>BAND</layerDimension><objectLayer><layerNumber>0</layerNumber><layerDimensionOrdinate>0"
                    + "</layerDimensionOrdinate><layerID/><NODATA>").append(nd).append("</NODATA></objectLayer></layerInfo>\n");
        }
        return s.append("</georasterMetadata>\n").toString();
    }

    private static void memory() throws Exception {
        Random random = new Random(9);
        for (Layout l : LAYOUTS) {
            String problem = "";
            try (GeoRasterSource src = new GeoRasterSource(l.title(), GeoRasterInfo.parse(xml(l)), CrsRegistry.find(25832), null, store(l))) {
                if (src.getLevelCount() != l.levels() + 1 || src.getBandCount() != l.bands() || src.getWidth() != l.cols()) {
                    problem = "Stufen, Bänder oder Größe";
                }
                if (!Arrays.equals(src.getGeoReference().getTransform(), new double[] {1000, 2, 0, 5000, 0, -2})) {
                    problem = "Lage " + Arrays.toString(src.getGeoReference().getTransform());
                }
                for (int level = 0; level <= l.levels() && problem.isEmpty(); level++) {
                    int lh = src.getHeight(level);
                    int lw = src.getWidth(level);
                    for (int band = 0; band < l.bands() && problem.isEmpty(); band++) {
                        double[] all = new double[lh * lw];
                        src.read(level, band, 0, 0, lw, lh, all);
                        for (int i = 0; i < all.length && problem.isEmpty(); i++) {
                            double want = expected(l, level, band, i / lw, i % lw);
                            if (Double.compare(all[i], want) != 0) {
                                problem = say("Stufe %d, Band %d, Zelle %d/%d: %s statt %s", level, band, i / lw, i % lw, all[i], want);
                            }
                        }
                        // Stichprobe und Ausschnitt mitten im Raster müssen dasselbe ergeben
                        int[] cols = random.ints(Math.min(12, lw), 0, lw).sorted().distinct().toArray();
                        int[] rows = random.ints(Math.min(12, lh), 0, lh).sorted().distinct().toArray();
                        float[] got = new float[cols.length * rows.length];
                        src.sample(level, band, cols, rows, got);
                        for (int j = 0; j < rows.length && problem.isEmpty(); j++) {
                            for (int i = 0; i < cols.length; i++) {
                                if (Float.compare(got[j * cols.length + i], (float) all[rows[j] * lw + cols[i]]) != 0) {
                                    problem = say("Stichprobe Stufe %d, Band %d, Zelle %d/%d", level, band, rows[j], cols[i]);
                                    break;
                                }
                            }
                        }
                        if (lw > 6 && lh > 6) {
                            float[] part = new float[(lw - 5) * (lh - 6)];
                            src.read(level, band, 3, 5, lw - 5, lh - 6, part);
                            for (int i = 0; i < part.length && problem.isEmpty(); i++) {
                                if (Float.compare(part[i], (float) all[(5 + i / (lw - 5)) * lw + 3 + i % (lw - 5)]) != 0) {
                                    problem = say("Ausschnitt Stufe %d, Band %d", level, band);
                                }
                            }
                        }
                    }
                }
            } catch (Exception ex) {
                problem = ex.toString();
            }
            report("Nachgebaut: " + l.title() + (l.levels() > 0 ? ", " + l.levels() + " Pyramidenstufen" : ""), problem);
        }
    }

    /** GDAL nennt NoData mit 15 Stellen; in den Zellen steht der Wert mit allen 17. Ein Nachbar und eine 16-stellige Ganzzahl bleiben Werte. */
    private static void shortNoData() throws Exception {
        double full = -3.4028234663852886e38;
        double[] cells = {full, -3.40282346638528e38, Math.nextUp(full), 7, -1125899906842623d, -1125899906842624d};
        String[] texts = {"-3.40282346638529e+38", "-1125899906842623"};
        List<String> wrong = new ArrayList<>();
        for (String text : texts) {
            String xml = "<georasterMetadata xmlns=\"" + NS + "\"><objectInfo><rasterType>20001</rasterType></objectInfo><rasterInfo><cellDepth>64BIT_REAL"
                    + "</cellDepth><dimensionSize type=\"ROW\"><size>1</size></dimensionSize><dimensionSize type=\"COLUMN\"><size>6</size></dimensionSize>"
                    + "<ULTCoordinate><row>0</row><column>0</column></ULTCoordinate><blocking><type>REGULAR</type><rowBlockSize>1</rowBlockSize>"
                    + "<columnBlockSize>6</columnBlockSize></blocking><interleaving>BSQ</interleaving><pyramid><type>NONE</type></pyramid><compression>"
                    + "<type>NONE</type></compression></rasterInfo><layerInfo><layerDimension>BAND</layerDimension><objectLayer><layerNumber>0</layerNumber>"
                    + "<NODATA><value>" + text + "</value></NODATA></objectLayer></layerInfo></georasterMetadata>";
            List<double[]> v = new ArrayList<>();
            for (double c : cells) {
                v.add(new double[] {c});
            }
            byte[] block = pack(Depth.F64, v);
            try (GeoRasterSource src = new GeoRasterSource("kurz", GeoRasterInfo.parse(xml), null, null, new GeoRasterSource.Blocks() {
                @Override
                public byte[] fetch(int level, int bandBlock, int rowBlock, int colBlock) {
                    return block;
                }

                @Override
                public void close() { }
            })) {
                double[] got = new double[cells.length];
                src.read(0, 0, 0, 0, cells.length, 1, got);
                boolean first = text.startsWith("-3");
                double[] want = first ? new double[] {Double.NaN, cells[1], Double.NaN, 7, cells[4], cells[5]}
                        : new double[] {cells[0], cells[1], cells[2], 7, Double.NaN, cells[5]};
                if (!Arrays.equals(got, want)) {
                    wrong.add(text + ": " + Arrays.toString(got));
                }
            }
        }
        report("NoData mit 15 Stellen trifft die Zellen mit 17, wie GDAL sie schreibt; Nachbarwerte und 16-stellige Ganzzahlen gelten genau",
                wrong.isEmpty(), wrong);
    }

    private static void keys() {
        GeoRasterKey k = new GeoRasterKey("DB02@PDBORCL", "", "GTS_RASTER", "RASTER", "GTS_RASTER_RDT", 41, "Höhen | Jacksboro");
        GeoRasterKey back = GeoRasterKey.parse(k.text());
        GeoRasterKey old = GeoRasterKey.parse("3");
        boolean refused;
        try {
            GeoRasterKey.parse("DB02||GTS_RASTER");
            refused = false;
        } catch (IllegalArgumentException ex) {
            refused = true;
        }
        report("Kennung eines GeoRasters als Text und zurück; eine alte Nummer meint GR_SIMPLE; Unsinn wird abgelehnt", back.equals(k) && old.isLegacy()
                && old.table().equals("GR_SIMPLE") && old.rasterId() == 3 && refused && back.name().equals("Höhen / Jacksboro"), back + " " + old);
    }

    // ------------------------------------------------------------------ Verbindung

    /** Baut das Profil und holt das Passwort; leer, wenn die Datenbank antwortet, sonst der Grund. */
    private static String connect() throws Exception {
        String given = System.getenv("GTS_ORACLE");
        if (given != null && given.matches("[^@]+@[^:]+:\\d+/.+")) {
            String user = given.substring(0, given.indexOf('@'));
            String rest = given.substring(given.indexOf('@') + 1);
            String host = rest.substring(0, rest.indexOf(':'));
            int port = Integer.parseInt(rest.substring(rest.indexOf(':') + 1, rest.indexOf('/')));
            profile = new Profile(user + "@" + rest.substring(rest.indexOf('/') + 1), host, port, rest.substring(rest.indexOf('/') + 1), user);
        } else {
            profile = Profile.local("DB02");
        }
        try (java.net.Socket probe = new java.net.Socket()) {
            probe.connect(new java.net.InetSocketAddress(profile.host(), profile.port()), 2000);
        } catch (IOException ex) {
            return "auf " + profile.host() + ":" + profile.port() + " lauscht keine Datenbank";
        }
        String env = System.getenv("GTS_ORACLE_PASSWORT");
        if (env != null) {
            password = env.toCharArray();
        } else if (!java.awt.GraphicsEnvironment.isHeadless()) {
            char[][] got = {null};
            SwingUtilities.invokeAndWait(() -> got[0] = OracleLink.PasswordDialog.ask(null, profile, null));
            password = got[0];
        }
        if (password == null) {
            return "kein Passwort für " + profile.describe() + " (Fenster abgebrochen oder GTS_ORACLE_PASSWORT nicht gesetzt)";
        }
        try {
            profile.connect(password).close();
            return "";
        } catch (SQLException ex) {
            return profile.describe() + " antwortet nicht: " + ex.getMessage().strip();
        }
    }

    private static GeoRasterSource open(GeoRasterKey key) throws Exception {
        return GeoRasterSource.open(profile.connect(password), key);
    }

    private static String one(Connection con, String sql) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(sql); ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getString(1) : "";
        }
    }

    private static void environment(Connection con) throws Exception {
        String version = one(con, "SELECT version_full FROM product_component_version WHERE product LIKE 'Oracle%'");
        String spatial = one(con, "SELECT SDO_VERSION FROM dual");
        String valid = one(con, "SELECT COUNT(*) FROM all_objects WHERE owner = 'MDSYS' AND object_name IN ('SDO_GEOR', 'SDO_GEORASTER', 'SDO_RASTER')"
                + " AND status = 'VALID'");
        String rights = one(con, "SELECT COUNT(*) FROM session_privs WHERE privilege IN ('CREATE TABLE', 'CREATE SEQUENCE', 'CREATE TRIGGER')");
        report(say("Oracle %s, Spatial %s, GeoRaster gültig, Rechte für Tabelle, Sequence und Trigger", version, spatial),
                Integer.parseInt(valid) >= 3 && rights.equals("3"), valid + " " + rights);
    }

    // ------------------------------------------------------------------ Hin und zurück

    // ------------------------------------------------------------------ Schreiben ohne Datenbank

    /**
     * Eine nachgemachte Verbindung. Sie nimmt die Anweisungen des Schreibers entgegen, behält die Zeile in der Rastertabelle,
     * die Blöcke und ihre blockMBR und antwortet so, wie deine 21c es in der Schreibprobe tat.
     */
    private static final class Recorder {

        final Map<String, byte[]> blocks = new HashMap<>();
        final Map<String, int[]> mbr = new HashMap<>();
        final Map<Integer, Object> row = new HashMap<>();
        String spec = "";
        String finish = "";

        Connection connection() {
            return (Connection) Proxy.newProxyInstance(Phase9Check.class.getClassLoader(), new Class<?>[] {Connection.class}, (p, m, a) ->
                    switch (m.getName()) {
                        case "prepareStatement", "prepareCall" -> statement((String) a[0]);
                        case "createStatement" -> statement("");
                        case "getAutoCommit" -> Boolean.TRUE;
                        default -> zero(m.getReturnType());
                    });
        }

        private Object statement(String sql) {
            Map<Integer, Object> par = new HashMap<>();
            return Proxy.newProxyInstance(Phase9Check.class.getClassLoader(), new Class<?>[] {java.sql.CallableStatement.class}, (p, m, a) ->
                    switch (m.getName()) {
                        case "setString", "setInt", "setLong", "setBytes" -> {
                            par.put((Integer) a[0], a[1]);
                            yield null;
                        }
                        case "execute" -> {
                            if (sql.contains("createTemplate")) {
                                spec = (String) par.get(3);
                            } else if (sql.contains("validateGeoRaster")) {
                                finish = sql;
                            }
                            yield Boolean.FALSE;
                        }
                        case "executeUpdate" -> {
                            if (sql.startsWith("INSERT INTO") && sql.contains("_RDT")) {
                                String k = "0/" + par.get(2) + "/" + par.get(3) + "/" + par.get(4);
                                blocks.put(k, (byte[]) par.get(9));
                                mbr.put(k, new int[] {(Integer) par.get(5), (Integer) par.get(6), (Integer) par.get(7), (Integer) par.get(8)});
                            } else if (sql.startsWith("INSERT INTO")) {
                                row.putAll(par);
                            }
                            yield 1;
                        }
                        case "executeQuery" -> sql.contains("user_tables") ? result(0) : sql.contains("user_triggers") ? result(1)
                                : sql.contains("rasterID FROM") ? result(77) : sql.contains("cs_srs") ? result(1) : result();
                        case "getGeneratedKeys" -> result(5);
                        case "getString" -> (Integer) a[0] == 2 ? "TRUE" : null;
                        default -> zero(m.getReturnType());
                    });
        }

        private static Object result(Object... values) {
            boolean[] read = {false};
            return Proxy.newProxyInstance(Phase9Check.class.getClassLoader(), new Class<?>[] {ResultSet.class}, (p, m, a) -> switch (m.getName()) {
                case "next" -> {
                    boolean b = !read[0] && values.length > 0;
                    read[0] = true;
                    yield b;
                }
                case "getInt" -> ((Number) values[(Integer) a[0] - 1]).intValue();
                case "getLong" -> ((Number) values[(Integer) a[0] - 1]).longValue();
                case "getString" -> String.valueOf(values[(Integer) a[0] - 1]);
                default -> zero(m.getReturnType());
            });
        }

        private static Object zero(Class<?> type) {
            if (type == boolean.class) {
                return Boolean.FALSE;
            }
            if (type == int.class) {
                return Integer.valueOf(0);
            }
            return type == long.class ? (Object) Long.valueOf(0) : null;
        }

        /** Die Metadaten, die {@code createTemplate}, {@code georeference}, {@code addNODATA} und {@code setLayerID} daraus machen. */
        String metadata() {
            Matcher dim = Pattern.compile("dimSize=\\((\\d+),(\\d+)(?:,(\\d+))?\\) cellDepth=(\\S+) .*blockSize=\\((\\d+),(\\d+).*compression=(\\S+)").matcher(spec);
            if (!dim.find()) {
                throw new IllegalStateException("Vorlage nicht verstanden: " + spec);
            }
            int bands = dim.group(3) == null ? 1 : Integer.parseInt(dim.group(3));
            StringBuilder x = new StringBuilder("<georasterMetadata xmlns=\"" + NS + "\"><objectInfo><rasterType>" + (bands == 1 ? 20001 : 21001)
                    + "</rasterType><isBlank>false</isBlank></objectInfo><rasterInfo><cellRepresentation>UNDEFINED</cellRepresentation><cellDepth>"
                    + dim.group(4) + "</cellDepth><totalDimensions>" + (bands == 1 ? 2 : 3) + "</totalDimensions><dimensionSize type=\"ROW\"><size>"
                    + dim.group(1) + "</size></dimensionSize><dimensionSize type=\"COLUMN\"><size>" + dim.group(2) + "</size></dimensionSize>"
                    + (bands == 1 ? "" : "<dimensionSize type=\"BAND\"><size>" + bands + "</size></dimensionSize>")
                    + "<ULTCoordinate><row>0</row><column>0</column></ULTCoordinate><blocking><type>REGULAR</type><rowBlockSize>" + dim.group(5)
                    + "</rowBlockSize><columnBlockSize>" + dim.group(6) + "</columnBlockSize>" + (bands == 1 ? "" : "<bandBlockSize>1</bandBlockSize>")
                    + "</blocking><interleaving>BSQ</interleaving><pyramid><type>NONE</type></pyramid><compression><type>" + dim.group(7)
                    + "</type></compression></rasterInfo>");
            Matcher geo = Pattern.compile("georeference\\(gr, (\\d+), 1, SDO_NUMBER_ARRAY\\(([^)]*)\\), SDO_NUMBER_ARRAY\\(([^)]*)\\)\\)").matcher(finish);
            if (geo.find()) {
                // x = a · Spalte + b · Zeile + c, y = d · Spalte + e · Zeile + f; Oracle legt die Umkehrung ab: Zeile = p(X, Y), Spalte = r(X, Y)
                BigDecimal[] xs = Arrays.stream(geo.group(2).split(",\\s*")).map(BigDecimal::new).toArray(BigDecimal[]::new);
                BigDecimal[] ys = Arrays.stream(geo.group(3).split(",\\s*")).map(BigDecimal::new).toArray(BigDecimal[]::new);
                MathContext mc = MathContext.DECIMAL128;
                BigDecimal a = xs[0];
                BigDecimal b = xs[1];
                BigDecimal c = xs[2];
                BigDecimal d = ys[0];
                BigDecimal e = ys[1];
                BigDecimal f = ys[2];
                BigDecimal det = a.multiply(e).subtract(b.multiply(d));
                String pp = text(d.multiply(c).subtract(a.multiply(f)).divide(det, mc), d.negate().divide(det, mc), a.divide(det, mc));
                String rr = text(b.multiply(f).subtract(e.multiply(c)).divide(det, mc), e.divide(det, mc), b.negate().divide(det, mc));
                x.append("<spatialReferenceInfo><isReferenced>true</isReferenced><isRectified>true</isRectified><SRID>").append(geo.group(1))
                        .append("</SRID><modelCoordinateLocation>UPPERLEFT</modelCoordinateLocation><modelType>FunctionalFitting</modelType>")
                        .append("<polynomialModel rowOff=\"0\" columnOff=\"0\" xOff=\"0\" yOff=\"0\" zOff=\"0\" rowScale=\"1\" columnScale=\"1\"")
                        .append(" xScale=\"1\" yScale=\"1\" zScale=\"1\"><pPolynomial pType=\"1\" nVars=\"2\" order=\"1\" nCoefficients=\"3\">")
                        .append("<polynomialCoefficients>").append(pp).append("</polynomialCoefficients></pPolynomial><qPolynomial pType=\"1\" nVars=\"0\"")
                        .append(" order=\"0\" nCoefficients=\"1\"><polynomialCoefficients>1</polynomialCoefficients></qPolynomial><rPolynomial pType=\"1\"")
                        .append(" nVars=\"2\" order=\"1\" nCoefficients=\"3\"><polynomialCoefficients>").append(rr).append("</polynomialCoefficients>")
                        .append("</rPolynomial><sPolynomial pType=\"1\" nVars=\"0\" order=\"0\" nCoefficients=\"1\"><polynomialCoefficients>1")
                        .append("</polynomialCoefficients></sPolynomial></polynomialModel></spatialReferenceInfo>");
            }
            x.append("<layerInfo><layerDimension>BAND</layerDimension>");
            Matcher nd = Pattern.compile("addNODATA\\(gr, 0, ([^)]+)\\)").matcher(finish);
            if (nd.find()) {
                x.append("<objectLayer><layerNumber>0</layerNumber><layerDimensionOrdinate>0</layerDimensionOrdinate><layerID/><NODATA><value>")
                        .append(nd.group(1)).append("</value></NODATA></objectLayer>");
            }
            for (int band = 1; band <= bands; band++) {
                Matcher id = Pattern.compile("setLayerID\\(gr, " + band + ", '((?:[^']|'')*)'\\)").matcher(finish);
                x.append("<subLayer><layerNumber>").append(band).append("</layerNumber><layerDimensionOrdinate>").append(band - 1)
                        .append("</layerDimensionOrdinate>").append(id.find() ? "<layerID>" + id.group(1).replace("''", "'").replace("&", "&amp;")
                        .replace("<", "&lt;") + "</layerID>" : "<layerID/>").append("</subLayer>");
            }
            return x.append("</layerInfo></georasterMetadata>").toString();
        }

        private static String text(BigDecimal... v) {
            StringBuilder s = new StringBuilder();
            for (BigDecimal d : v) {
                s.append(s.length() > 0 ? " " : "").append(d.signum() == 0 ? "0" : d.stripTrailingZeros().toPlainString());
            }
            return s.toString();
        }

        /** Jeder Block trägt als blockMBR seine erste und letzte Zelle, auch über den Rand hinaus aufgefüllt. */
        String mbrProblem(int br, int bc) {
            for (Map.Entry<String, int[]> e : mbr.entrySet()) {
                String[] k = e.getKey().split("/");
                int rb = Integer.parseInt(k[2]);
                int cb = Integer.parseInt(k[3]);
                if (!Arrays.equals(e.getValue(), new int[] {rb * br, cb * bc, rb * br + br - 1, cb * bc + bc - 1})) {
                    return "blockMBR von Block " + e.getKey() + ": " + Arrays.toString(e.getValue());
                }
            }
            return "";
        }
    }

    /**
     * Schreibt jeden Zahlentyp mit {@link GeoRasterWriter} in die nachgemachte Verbindung, ungepackt und mit DEFLATE, mit 1 und 3 Bändern,
     * mit NoData-Wert und mit Maske, und liest die gefangenen Blöcke mit {@link GeoRasterSource} wieder; die Metadaten dazu stehen so
     * da, wie Oracle sie aus den Aufrufen des Schreibers macht. So ist der Schreibweg auch ohne Datenbank geprüft.
     */
    private static void offline() throws Exception {
        int w = 150;
        int h = 90;
        int block = 64;
        for (CellType t : TYPES) {
            List<String> wrong = new ArrayList<>();
            int n = 0;
            List<Double> seen = new ArrayList<>();
            for (int layout = 0; layout < 3; layout++) {
                Double nd = Phase8Check.noData(t, layout);
                if (seen.contains(nd)) {
                    continue;
                }
                seen.add(nd);
                for (Compression c : Compression.values()) {
                    for (int bands : new int[] {1, 3}) {
                        Recorder rec = new Recorder();
                        GeoTiffWriter content = content(t, bands, w, h, nd);
                        GeoRasterWriter writer = new GeoRasterWriter(content);
                        String name = say("%s %s, %d %s, %s", t.gdalName(), c, bands, bands == 1 ? "Band" : "Bänder",
                                nd == null ? "Maske" : "NoData " + nd);
                        try {
                            writer.write(rec.connection(), "nachgemacht", new GeoRasterWriter.Settings("GTS_NACHGEMACHT", name, "Phase9Check", c,
                                    block, true), () -> false, null);
                            String[] units = ((String) rec.row.get(3)).split("\\|", -1);
                            Map<String, byte[]> got = rec.blocks;
                            try (GeoRasterSource s = new GeoRasterSource(name, GeoRasterInfo.parse(rec.metadata()), CrsRegistry.find(25832), units,
                                    new GeoRasterSource.Blocks() {
                                        @Override
                                        public byte[] fetch(int level, int bandBlock, int rowBlock, int colBlock) {
                                            return got.get(level + "/" + bandBlock + "/" + rowBlock + "/" + colBlock);
                                        }

                                        @Override
                                        public void close() { }
                                    })) {
                                String p = compare(t, bands, w, h, content, s, nd == null, 0);
                                int expected = bands * ((h + block - 1) / block) * ((w + block - 1) / block);
                                if (p.isEmpty() && got.size() != expected) {
                                    p = got.size() + " Blöcke statt " + expected;
                                }
                                if (p.isEmpty()) {
                                    p = rec.mbrProblem(block, block);
                                }
                                if (p.isEmpty() && !rec.finish.contains("generatePyramid(gr, 'rLevel=2 resampling=AVERAGE4")) {
                                    p = "Pyramide nicht mit 2 Stufen bestellt (150 × 90 passt nach zwei Halbierungen in einen Block zu 64)";
                                }
                                if (!p.isEmpty()) {
                                    wrong.add(name + ": " + p);
                                }
                            }
                            n++;
                        } catch (Exception ex) {
                            wrong.add(name + ": " + ex);
                        }
                    }
                }
            }
            report(say("%s: %d Varianten geschrieben und zurückgelesen (ungepackt/DEFLATE, 1/3 Bänder, NoData/Maske), Werte, Lage, Namen,"
                    + " Einheiten, blockMBR", t.gdalName(), n), wrong.isEmpty() && n > 0, wrong);
        }
    }

    private static boolean diagnosed;

    /** Zum ersten ungültigen Raster des Laufs: was Oracle dazu sagt, mit den Metadaten, die es zu sehen bekam. */
    private static void diagnose(GeoRasterWriter w) {
        if (diagnosed || w == null || w.getDiagnosis().isEmpty()) {
            return;
        }
        diagnosed = true;
        System.out.println("  --      Oracle zum ersten ungültigen Raster:");
        for (String line : w.getDiagnosis().split("\n")) {
            System.out.println("          " + line);
        }
    }

    /** Ein Rasterinhalt wie beim Export, mit den Testwerten aus Phase 8. */
    private static GeoTiffWriter content(CellType t, int bands, int w, int h, Double noData) {
        GeoTiffWriter.Source src = (band, y, rows, out) -> {
            for (int r = 0; r < rows; r++) {
                for (int x = 0; x < w; x++) {
                    out[r * w + x] = Phase8Check.value(t, band, x, y + r);
                }
            }
        };
        GeoTiffWriter g = new GeoTiffWriter(w, h, bands, t, src);
        g.transform(new double[] {560000, 10, 0, 5930000, 0, -10}).crs(CrsRegistry.find(25832), null);
        if (noData == null) {
            g.mask(true);
        } else {
            g.noData(noData);
        }
        for (int b = 0; b < bands; b++) {
            g.band(b, "Band " + (b + 1) + (b == 0 ? " Höhe" : ""), b == 0 ? "m" : "", 1, 0);
        }
        if (bands == 3 && t.bits() == 8 && t.kind() == CellType.Kind.UNSIGNED) {
            g.photometric(GeoTiffWriter.Photometric.RGB, -1);
        }
        return g;
    }

    /** Was GeoRaster aus einem Zahlentyp macht. */
    private static Depth stored(CellType t, boolean mask) {
        Depth d = Depth.holding(GeoTiffWriter.storable(t));
        if (mask && (d == Depth.U8 || d == Depth.S8)) {
            return Depth.S16; // die Testwerte belegen jeden der 256 Werte: keiner bleibt frei für die leeren Zellen
        }
        return d; // ab 16 Bit bleibt neben den Grenzen ein Wert frei
    }

    private static final CellType[] TYPES = Phase8Check.TYPES;

    private static void types(Connection con) throws Exception {
        int w = 300;
        int h = 200;
        for (CellType t : TYPES) {
            List<String> wrong = new ArrayList<>();
            int n = 0;
            double worstMs = 0;
            for (Compression c : Compression.values()) {
                for (int bands : new int[] {1, 3}) {
                    Double nd = Phase8Check.noData(t, 0);
                    GeoTiffWriter content = content(t, bands, w, h, nd);
                    GeoRasterWriter writer = new GeoRasterWriter(content);
                    String name = say("Typen %s %s %d", t.gdalName(), c, bands);
                    long start = System.nanoTime();
                    GeoRasterKey key;
                    try {
                        key = writer.write(con, profile.name(), new GeoRasterWriter.Settings(TABLE, name, "Phase9Check", c, 64, true), () -> false, null);
                    } catch (IOException ex) {
                        wrong.add(name + ": " + ex.getMessage());
                        diagnose(writer);
                        continue;
                    }
                    worstMs = Math.max(worstMs, (System.nanoTime() - start) / 1e6);
                    written.add(key);
                    n++;
                    try (GeoRasterSource s = open(key)) {
                        String p = compare(t, bands, w, h, content, s, nd == null, 2);
                        p += referee(con, key, s, t, w, h);
                        if (!p.isEmpty()) {
                            wrong.add(name + ": " + p + (writer.getWarnings().isEmpty() ? "" : " (Hinweise: " + writer.getWarnings() + ")"));
                        }
                    }
                }
            }
            report(say("%s: %d GeoRaster (ungepackt und DEFLATE, 1 und 3 Bänder, 300 × 200 in Blöcken zu 64 mit Pyramide), Werte, NoData, Lage, Namen;"
                    + " Oracle liest dieselben Zellen und Orte (längstens %.1f s je Raster)", t.gdalName(), n, worstMs / 1000), wrong.isEmpty() && n == 4, wrong);
        }
    }

    /** Liest zurück, was geschrieben wurde, und vergleicht mit den Testwerten. */
    private static String compare(CellType t, int bands, int w, int h, GeoTiffWriter content, GeoRasterSource s, boolean mask, int levels)
            throws IOException {
        if (s.getWidth() != w || s.getHeight() != h || s.getBandCount() != bands) {
            return "Größe";
        }
        Depth want = stored(t, mask);
        if (s.getInfo().getDepth() != want) {
            return "Zelltiefe " + s.getInfo().getDepth() + " statt " + want;
        }
        if (!Arrays.equals(s.getGeoReference().getTransform(), content.getTransform()) || s.getGeoReference().getEpsg() != 25832) {
            return "Lage " + Arrays.toString(s.getGeoReference().getTransform()) + " EPSG " + s.getGeoReference().getEpsg();
        }
        for (int b = 0; b < bands; b++) {
            if (!s.getMetadata().getDescription(b).equals(content.getDescription(b)) || !s.getMetadata().getUnit(b).equals(content.getUnit(b))) {
                return "Name oder Einheit von Band " + (b + 1) + ": " + s.getMetadata().getDescription(b) + " / " + s.getMetadata().getUnit(b);
            }
            double[] got = new double[w * h];
            s.read(0, b, 0, 0, w, h, got);
            for (int i = 0; i < got.length; i++) {
                double v = Phase8Check.value(t, b, i % w, i / w);
                if (Double.compare(got[i], v) != 0 && !(t.kind() == CellType.Kind.FLOAT && t.bits() == 16 && got[i] == v)) {
                    return say("Band %d, Zelle %d/%d: %s statt %s", b, i / w, i % w, got[i], v);
                }
            }
        }
        if (s.getLevelCount() - 1 < levels) {
            return "nur " + (s.getLevelCount() - 1) + " Pyramidenstufen";
        }
        return "";
    }

    /** Oracle als Schiedsrichter: dieselben Zellen auf Stufe 0 und 1 und dieselben Orte. */
    private static String referee(Connection con, GeoRasterKey key, GeoRasterSource s, CellType t, int w, int h) throws SQLException, IOException {
        Random random = new Random(key.rasterId());
        try (PreparedStatement ps = con.prepareStatement("SELECT SDO_GEOR.getCellValue(t.RASTER, ?, ?, ?, ?) FROM " + TABLE
                + " t WHERE t.RASTER.rasterID = ?")) {
            for (int level = 0; level <= 1; level++) {
                int lw = s.getWidth(level);
                int lh = s.getHeight(level);
                for (int i = 0; i < 25; i++) {
                    int r = random.nextInt(lh);
                    int c = random.nextInt(lw);
                    int b = random.nextInt(s.getBandCount());
                    double[] ours = new double[1];
                    s.read(level, b, c, r, 1, 1, ours);
                    if (Double.isNaN(ours[0])) {
                        continue;
                    }
                    ps.setInt(1, level);
                    ps.setInt(2, r);
                    ps.setInt(3, c);
                    ps.setString(4, Integer.toString(b));
                    ps.setLong(5, key.rasterId());
                    double theirs = first(ps);
                    if (!agrees(s.getInfo().getDepth(), theirs, ours[0])) {
                        return say("Oracle liest auf Stufe %d in Band %d, Zelle %d/%d %s statt %s", level, b, r, c, theirs, ours[0]);
                    }
                }
            }
        }
        double[] tr = s.getGeoReference().getTransform();
        for (int[] cell : new int[][] {{0, 0}, {h, w}, {17, 123}}) {
            double[] xy = model(con, TABLE, "RASTER", key.rasterId(), cell[0], cell[1]);
            double x = tr[0] + cell[1] * tr[1] + cell[0] * tr[2];
            double y = tr[3] + cell[1] * tr[4] + cell[0] * tr[5];
            if (Math.abs(xy[0] - x) > 1e-6 || Math.abs(xy[1] - y) > 1e-6) {
                return say("Oracle legt Zelle %d/%d nach %.3f/%.3f statt %.3f/%.3f", cell[0], cell[1], xy[0], xy[1], x, y);
            }
        }
        return "";
    }

    /**
     * Ob ein Wert von {@code SDO_GEOR.getCellValue} zur Zelle passt. Oracle gibt 64-Bit-Kommazahlen als NUMBER mit 15 gültigen
     * Stellen zurück, teils gerundet, teils abgeschnitten (538718874345119,5 wird 538718874345119, 77,07707707707709 wird
     * 77,0770770770771); dort reicht eine Einheit der 15. Stelle. 32 Bit gelten in ihrer Genauigkeit, alles andere genau.
     */
    static boolean agrees(Depth d, double theirs, double ours) {
        if (d == Depth.F32) {
            return (float) theirs == (float) ours;
        }
        if (d == Depth.F64 && ours != 0 && !Double.isInfinite(ours)) {
            java.math.BigDecimal exact = new java.math.BigDecimal(ours);
            int exponent = exact.precision() - exact.scale() - 1;
            java.math.BigDecimal unit = java.math.BigDecimal.ONE.scaleByPowerOfTen(exponent - 14);
            return exact.subtract(new java.math.BigDecimal(theirs)).abs().compareTo(unit) <= 0;
        }
        return theirs == ours;
    }

    private static double first(PreparedStatement ps) throws SQLException {
        try (ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new SQLException("kein Ergebnis");
            }
            Array a = rs.getArray(1);
            Object[] v = (Object[]) a.getArray();
            a.free();
            return ((Number) v[0]).doubleValue();
        }
    }

    /** Wohin Oracle eine Zellkoordinate legt; gelesen als WKT, gleich ob Oracle den Punkt in sdo_point oder in den Ordinaten ablegt. */
    private static double[] model(Connection con, String table, String column, long rasterId, int row, int col) throws SQLException {
        String c = "\"" + column + "\"";
        try (PreparedStatement ps = con.prepareStatement("SELECT SDO_UTIL.TO_WKTGEOMETRY(SDO_GEOR.getModelCoordinate(t." + c + ", 0, SDO_NUMBER_ARRAY(?, ?)))"
                + " FROM \"" + table + "\" t WHERE t." + c + ".rasterID = ?")) {
            ps.setInt(1, row);
            ps.setInt(2, col);
            ps.setLong(3, rasterId);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                java.util.regex.Matcher m = java.util.regex.Pattern.compile("-?\\d+(\\.\\d+)?([eE][-+]?\\d+)?").matcher(rs.getString(1));
                double[] xy = new double[2];
                for (int i = 0; i < 2 && m.find(); i++) {
                    xy[i] = Double.parseDouble(m.group());
                }
                return xy;
            }
        }
    }

    // ------------------------------------------------------------------ Die Lesedateien aus Phase 1

    /** Zwei Quellen, nach dem eigenen Leser verglichen; leer, wenn gleich. */
    static String same(RasterSource x, GeoRasterSource y, boolean located) throws IOException {
        if (x.getWidth() != y.getWidth() || x.getHeight() != y.getHeight() || x.getBandCount() != y.getBandCount()) {
            return "Größe";
        }
        double[] tx = x.getGeoReference().getTransform();
        double[] ty = y.getGeoReference().getTransform();
        if (located) {
            if (tx == null || ty == null) {
                return "Lage fehlt";
            }
            double cell = Math.max(Math.abs(tx[1]) + Math.abs(tx[2]), Math.abs(tx[4]) + Math.abs(tx[5]));
            for (int i = 0; i < 6; i++) {
                double scale = i == 0 || i == 3 ? Math.max(1, Math.abs(tx[i])) : cell;
                if (Math.abs(tx[i] - ty[i]) > 1e-9 * scale) {
                    return "Lage " + Arrays.toString(ty) + " statt " + Arrays.toString(tx);
                }
            }
            if (x.getGeoReference().getEpsg() != y.getGeoReference().getEpsg()) {
                return "EPSG " + y.getGeoReference().getEpsg() + " statt " + x.getGeoReference().getEpsg();
            }
        }
        if (x.getBandCount() == 1 && x.getCellType().isInteger() && x.getCellType().bits() <= 16 && !Arrays.equals(x.getColorTable(), y.getColorTable())) {
            return "Farbtabelle";
        }
        for (int b = 0; b < x.getBandCount(); b++) {
            var mx = x.getMetadata();
            var my = y.getMetadata();
            if (!mx.getDescription(b).equals(my.getDescription(b)) || !mx.getUnit(b).equals(my.getUnit(b)) || mx.getScale(b) != my.getScale(b)
                    || mx.getOffset(b) != my.getOffset(b)) {
                return say("Angaben zu Band %d: „%s“ %s %s %s", b + 1, my.getDescription(b), my.getUnit(b), my.getScale(b), my.getOffset(b));
            }
            int w = x.getWidth();
            int step = Math.max(1, (1 << 20) / w);
            double[] p = new double[w * step];
            double[] q = new double[w * step];
            for (int r = 0; r < x.getHeight(); r += step) {
                int rows = Math.min(step, x.getHeight() - r);
                x.read(0, b, 0, r, w, rows, p);
                y.read(0, b, 0, r, w, rows, q);
                for (int i = 0; i < rows * w; i++) {
                    if (Double.compare(p[i], q[i]) != 0) {
                        return say("Band %d, Zeile %d: %s statt %s", b + 1, r + i / w, q[i], p[i]);
                    }
                }
            }
        }
        return "";
    }

    private static void copies(Connection con) throws Exception {
        List<Path> files;
        try (var s = Files.list(READ)) {
            files = s.filter(p -> p.getFileName().toString().endsWith(".tif")).sorted().toList();
        }
        List<String> wrong = new ArrayList<>();
        int exact = 0;
        int unlocated = 0;
        int refused = 0;
        for (Path f : files) {
            boolean complex;
            boolean hasEpsg;
            boolean builtIn;
            try (GeoTiffFile g = GeoTiffFile.open(f)) {
                complex = g.getCellType().isComplex();
                hasEpsg = g.getGeoReference().getCrs() != null && g.getGeoReference().getCrs().getCode() > 0 && g.getGeoReference().getTransform() != null;
                builtIn = g.isBuiltIn();
            } catch (IOException ex) {
                continue; // absichtlich beschädigt
            }
            if (!builtIn) {
                continue; // braucht GDAL zum Lesen
            }
            GeoRasterKey key;
            GeoRasterWriter writer = null;
            try (RasterExport e = RasterExport.ofSource(RasterSource.file(f))) {
                writer = new GeoRasterWriter(e.writer());
                key = writer.write(con, profile.name(), new GeoRasterWriter.Settings(TABLE, f.getFileName().toString(), "Phase9Check", Compression.DEFLATE, 128,
                        true), () -> false, null);
            } catch (IOException ex) {
                if (complex) {
                    refused++;
                } else {
                    wrong.add(f.getFileName() + ": " + ex.getMessage());
                    diagnose(writer);
                }
                continue;
            }
            written.add(key);
            boolean located = hasEpsg && writer.getWarnings().stream().noneMatch(w -> w.contains("keine Lage"));
            unlocated += hasEpsg && !located ? 1 : 0;
            try (GeoTiffFile g = GeoTiffFile.open(f); GeoRasterSource s = open(key)) {
                String p = same(g, s, located);
                if (p.isEmpty()) {
                    exact++;
                } else {
                    wrong.add(f.getFileName() + ": " + p);
                }
            }
        }
        report(say("Lesedateien aus Phase 1 als GeoRaster und zurück: %d gleich (Werte, leere Zellen, Lage, System, Farbtabelle, Namen, Einheiten,"
                + " Skalierung), %d mit komplexen Zahlen abgelehnt%s", exact, refused, unlocated == 0 ? "" : say(", %d ohne Lage, weil Oracle ihr System nicht"
                + " unter seiner Nummer kennt", unlocated)), wrong.isEmpty() && exact > 60, wrong);
    }

    // ------------------------------------------------------------------ GeoRaster anderer Herkunft

    private static void foreign(Connection con) throws Exception {
        List<GeoRasterCatalog.Entry> all = GeoRasterCatalog.list(con, profile.name());
        List<String> wrong = new ArrayList<>();
        int checked = 0;
        int cells = 0;
        for (GeoRasterCatalog.Entry e : all) {
            if (e.key().table().equals(TABLE) || e.info() == null || !e.problem().isEmpty() || checked >= 20) {
                continue;
            }
            checked++;
            Random random = new Random(e.key().rasterId());
            try (GeoRasterSource s = open(e.key());
                 PreparedStatement ps = con.prepareStatement("SELECT SDO_GEOR.getCellValue(t.\"" + e.key().column() + "\", ?, ?, ?, ?) FROM "
                         + (e.key().owner().isEmpty() ? "" : "\"" + e.key().owner() + "\".") + "\"" + e.key().table() + "\" t WHERE t.\"" + e.key().column()
                         + "\".rasterID = ? AND t.\"" + e.key().column() + "\".rasterDataTable = ?")) {
                for (int level = 0; level < s.getLevelCount(); level++) {
                    for (int b = 0; b < Math.min(4, s.getBandCount()); b++) {
                        for (int i = 0; i < 30; i++) {
                            int r = random.nextInt(s.getHeight(level));
                            int c = random.nextInt(s.getWidth(level));
                            double[] ours = new double[1];
                            s.read(level, b, c, r, 1, 1, ours);
                            ps.setInt(1, level);
                            ps.setInt(2, r + (s.getInfo().getUlt()[0] >> level));
                            ps.setInt(3, c + (s.getInfo().getUlt()[1] >> level));
                            ps.setString(4, Integer.toString(b));
                            ps.setLong(5, e.key().rasterId());
                            ps.setString(6, e.key().rdt());
                            double theirs = first(ps);
                            cells++;
                            boolean none = Double.isNaN(ours[0]) && s.getInfo().noDataFor(b).stream()
                                    .anyMatch(x -> (float) theirs >= (float) x[0] && (float) theirs <= (float) x[1]);
                            boolean same = agrees(s.getInfo().getDepth(), theirs, ours[0]);
                            if (!same && !none) {
                                wrong.add(say("%s: Stufe %d, Band %d, Zelle %d/%d: %s statt %s", e.label(), level, b, r, c, ours[0], theirs));
                                break;
                            }
                        }
                    }
                }
                double[] tr = s.getGeoReference().getTransform();
                if (tr != null && e.key().owner().isEmpty()) {
                    double shift = s.getInfo().isCenter() ? 0.5 : 0;
                    for (int[] cell : new int[][] {{0, 0}, {s.getHeight() - 1, s.getWidth() - 1}}) {
                        double[] xy = model(con, e.key().table(), e.key().column(), e.key().rasterId(), cell[0] + s.getInfo().getUlt()[0],
                                cell[1] + s.getInfo().getUlt()[1]);
                        double x = tr[0] + (cell[1] + shift) * tr[1] + (cell[0] + shift) * tr[2];
                        double y = tr[3] + (cell[1] + shift) * tr[4] + (cell[0] + shift) * tr[5];
                        double tol = 1e-6 * (Math.abs(tr[1]) + Math.abs(tr[5]));
                        if (Math.abs(xy[0] - x) > tol || Math.abs(xy[1] - y) > tol) {
                            wrong.add(say("%s: Zelle %d/%d bei Oracle %.9f/%.9f, hier %.9f/%.9f", e.label(), cell[0], cell[1], xy[0], xy[1], x, y));
                        }
                    }
                }
            } catch (IOException ex) {
                wrong.add(e.label() + ": " + ex.getMessage());
            }
        }
        if (checked == 0) {
            System.out.println("  --      Keine anderen GeoRaster in der Datenbank; nur die eigenen sind geprüft");
            return;
        }
        report(say("%d vorhandene GeoRaster anderer Herkunft (etwa GR_SIMPLE): %,d Zellen auf allen Stufen wie Oracle sie liest, Lage wie getModelCoordinate",
                checked, cells), wrong.isEmpty(), wrong);
    }

    // ------------------------------------------------------------------ Groß und abgebrochen

    private static void large(Connection con) throws Exception {
        int w = 5000;
        int h = 4000;
        CellType f32 = new CellType(CellType.Kind.FLOAT, 32);
        GeoTiffWriter content = content(f32, 1, w, h, Double.NaN);
        GeoRasterWriter writer = new GeoRasterWriter(content);
        long start = System.nanoTime();
        GeoRasterKey key;
        try {
            key = writer.write(con, profile.name(), new GeoRasterWriter.Settings(TABLE, "Groß", "Phase9Check", Compression.NONE, 512, true),
                    () -> false, null);
        } catch (IOException ex) {
            diagnose(writer);
            report("5.000 × 4.000 Zellen (80 MB) hin und zurück", ex.getMessage());
            return;
        }
        double write = (System.nanoTime() - start) / 1e9;
        written.add(key);
        start = System.nanoTime();
        String problem = "";
        try (GeoRasterSource s = open(key)) {
            float[] row = new float[w * 500];
            for (int y = 0; y < h && problem.isEmpty(); y += 500) {
                s.read(0, 0, 0, y, w, 500, row);
                for (int i = 0; i < row.length; i++) {
                    float want = (float) Phase8Check.value(f32, 0, i % w, y + i / w);
                    if (Float.compare(row[i], want) != 0) {
                        problem = say("Zelle %d/%d", y + i / w, i % w);
                        break;
                    }
                }
            }
            problem += s.getLevelCount() >= 4 ? "" : " Pyramide";
        }
        double read = (System.nanoTime() - start) / 1e9;
        report(say("5.000 × 4.000 Zellen (80 MB): geschrieben samt Pyramide in %.1f s, ganz gelesen in %.1f s, alle Werte gleich", write, read), problem);
    }

    private static int count(Connection con, String sql) throws SQLException {
        return Integer.parseInt(one(con, sql));
    }

    private static void cancel(Connection con) throws Exception {
        int rows = count(con, "SELECT COUNT(*) FROM " + TABLE);
        int blocks = count(con, "SELECT COUNT(*) FROM " + TABLE + "_RDT");
        boolean[] stop = {false};
        GeoRasterWriter writer = new GeoRasterWriter(content(new CellType(CellType.Kind.FLOAT, 32), 1, 2000, 2000, Double.NaN));
        GeoRasterKey key = writer.write(con, profile.name(), new GeoRasterWriter.Settings(TABLE, "Abbruch", "Phase9Check", Compression.NONE, 256, true),
                () -> stop[0], p -> stop[0] = p > 0.2);
        boolean clean = key == null && count(con, "SELECT COUNT(*) FROM " + TABLE) == rows && count(con, "SELECT COUNT(*) FROM " + TABLE + "_RDT") == blocks;
        report("Abgebrochen bleibt nichts zurück: keine Zeile, kein Block", clean, key);
    }

    // ------------------------------------------------------------------ Im Programm

    private static void program() throws Exception {
        ui(() -> {
            studio.settings.setProfiles(List.of(profile));
            studio.settings.setActiveProfile(profile.name());
            studio.oracle.remember(profile.name(), password);
            GeoRasterSaveDialog.table = TABLE;
        });
        // Befehle und Tasten
        Map<String, String> want = Map.of("oracle.connections", "ctrl alt L", "oracle.load", "ctrl L", "oracle.save", "ctrl shift L");
        List<String> keysWrong = new ArrayList<>();
        for (var e : want.entrySet()) {
            var b = window.getCommands().finde(e.getKey());
            if (b == null || b.taste == null || !b.taste.toString().equals(e.getValue()) || !b.gruppe.equals("Datei/Oracle")) {
                keysWrong.add(e.getKey() + " " + (b == null ? "fehlt" : b.taste + " " + b.gruppe));
            }
        }
        report("Drei Befehle unter Datei › Oracle, jeder mit eigener Taste", keysWrong.isEmpty(), keysWrong);

        // Verbindungen
        ConnectionDialog[] cd = {null};
        ui(() -> cd[0] = window.oracle.connections());
        ui(() -> cd[0].choose(profile.name(), profile.host(), profile.port(), profile.service(), profile.user()));
        boolean[] applied = {false};
        ui(() -> applied[0] = cd[0].apply());
        ui(() -> cd[0].dialog.dispose());
        report("„Verbindungen“: Profil übernehmen, es ist danach das aktive und in den Einstellungen", applied[0] && studio.oracle.active().equals(profile)
                && studio.settings.getProfiles().contains(profile), studio.settings.getProfiles());

        // Laden: ein Farbbild ohne Lücken
        CellType bytes = new CellType(CellType.Kind.UNSIGNED, 8);
        GeoTiffWriter colours = new GeoTiffWriter(200, 150, 3, bytes, (band, y, rows, out) -> {
            for (int i = 0; i < rows * 200; i++) {
                out[i] = (i % 200 + (y + i / 200) * 2 + band * 40) % 256;
            }
        }).transform(new double[] {560000, 10, 0, 5930000, 0, -10}).crs(CrsRegistry.find(25832), null).photometric(GeoTiffWriter.Photometric.RGB, -1);
        GeoRasterKey rgb;
        GeoRasterWriter rgbWriter = new GeoRasterWriter(colours);
        try (Connection con = profile.connect(password)) {
            rgb = rgbWriter.write(con, profile.name(), new GeoRasterWriter.Settings(TABLE, "Farbbild", "Phase9Check", Compression.NONE, 128, true),
                    () -> false, null);
        } catch (IOException ex) {
            diagnose(rgbWriter);
            report("Im Programm: ein Farbbild als GeoRaster für die Fenster", ex.getMessage());
            return;
        }
        written.add(rgb);
        GeoRasterOpenDialog[] od = {null};
        ui(() -> od[0] = window.oracle.load());
        boolean listed = until(() -> od[0].size() > 0);
        boolean[] chosen = {false};
        ui(() -> chosen[0] = od[0].choose("Farbbild"));
        ui(() -> od[0].getButton().doClick());
        settled();
        Layer opened = studio.layers.getActive();
        boolean picture = opened != null && opened.isReady() && opened.getStyle().mode() == com.dan.layer.Style.Mode.PICTURE;
        report("„GeoRaster laden“ listet die GeoRaster und öffnet das gewählte als Ebene, ein Farbbild als Farbbild", listed && chosen[0] && rgb != null
                && picture && opened.getSource().kind() == Layer.Kind.ORACLE, listed + " " + chosen[0] + " " + opened);

        // Projekt
        String text = studio.snapshot().content();
        Project p = Project.parse(text, dir);
        boolean kept = text.contains("georaster=") && text.contains("version=4") && p.layers().stream()
                .anyMatch(e -> e.source().kind() == Layer.Kind.ORACLE && GeoRasterKey.parse(e.source().id()).rasterId() == rgb.rasterId());
        report("Im Projekt steht die Ebene mit ihrer Kennung (Fassung 4) und kommt so zurück", kept, text.lines().filter(l -> l.contains("oracle")
                || l.contains("georaster") || l.contains("version")).toList());

        // Als GeoTIFF: das GeoRaster unverändert
        Path tif = dir.resolve("aus_oracle.tif");
        String explained = GeoTiffDialog.explain(opened);
        try (RasterExport e = GeoTiffDialog.content(studio, opened)) {
            e.write(tif, GeoTiffWriter.Settings.cog(GeoTiffWriter.Compression.DEFLATE), () -> false, null);
        }
        String sameTif;
        try (GeoTiffFile g = GeoTiffFile.open(tif); GeoRasterSource s = open(rgb)) {
            sameTif = same(g, s, true);
        }
        report("Ein GeoRaster lässt sich als GeoTIFF exportieren: „" + explained + "“, Wert für Wert",
                sameTif.isEmpty() && explained.equals("Das GeoRaster unverändert"),
                sameTif);

        // Speichern aus dem Fenster
        com.dan.f3dterrain.TestTiff t = new com.dan.f3dterrain.TestTiff(400, 300, (x, y) -> 300 + 0.4 * x + 40 * Math.sin(y / 30.0));
        t.cellX = t.cellY = 10;
        t.west = 560000;
        t.north = 5930000;
        Path hoehen = dir.resolve("hoehen.tif");
        t.write(hoehen);
        ui(() -> window.open(List.of(hoehen.toFile())));
        settled();
        Layer dem = studio.layers.getActive();
        said.clear();
        GeoRasterSaveDialog[] sd = {null};
        ui(() -> sd[0] = window.oracle.save(dem));
        ui(() -> {
            sd[0].choose("Aus dem Fenster", Compression.DEFLATE, GeoRasterSaveDialog.Blocks.B256, true);
            sd[0].getForm().getButton().doClick();
        });
        boolean saved = until(() -> said.stream().anyMatch(x -> x.startsWith("GeoRaster gespeichert: „Aus dem Fenster“")));
        String sameSaved = "nicht gespeichert";
        if (saved) {
            List<GeoRasterCatalog.Entry> found;
            try (Connection con = profile.connect(password)) {
                found = GeoRasterCatalog.list(con, profile.name());
            }
            GeoRasterKey k = found.stream().filter(e -> e.label().equals("Aus dem Fenster")).map(GeoRasterCatalog.Entry::key).findFirst().orElse(null);
            if (k != null) {
                written.add(k);
                try (GeoTiffFile g = GeoTiffFile.open(hoehen); GeoRasterSource s = open(k)) {
                    sameSaved = same(g, s, true);
                }
            }
        }
        report("„Ebene als GeoRaster speichern“ schreibt im Hintergrund, meldet es, und das GeoRaster gleicht der Datei", saved && sameSaved.isEmpty(),
                sameSaved + " " + said);
    }

    // ------------------------------------------------------------------ Aufräumen

    private static void cleanup(Connection con) throws Exception {
        ui(() -> studio.layers.clear());
        settled();
        GeoRasterWriter.dropTable(con, TABLE);
        int left = count(con, "SELECT COUNT(*) FROM user_objects WHERE object_name LIKE 'GTS_PRUEF%'");
        int registered = count(con, "SELECT COUNT(*) FROM user_sdo_geor_sysdata WHERE table_name LIKE 'GTS_PRUEF%'");
        report(say("Prüftabellen, Sequence und Trigger entfernt, %d GeoRaster nicht mehr verzeichnet", written.size()), left == 0 && registered == 0,
                left + " Objekte, " + registered + " verzeichnet");
    }
}
