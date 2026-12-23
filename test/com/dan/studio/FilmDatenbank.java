package com.dan.studio;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.math.MathContext;
import java.nio.ByteBuffer;
import java.sql.CallableStatement;
import java.sql.Clob;
import java.sql.Connection;
import java.sql.Driver;
import java.sql.DriverManager;
import java.sql.DriverPropertyInfo;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Eine nachgestellte Oracle-Datenbank im Speicher, nur für die Erklärvideos: ein JDBC-Treiber, der genau die Anweisungen
 * versteht, die GeoTIFF Studio für GeoRaster schickt. Das Programm geht seinen gewöhnlichen Weg; Metadaten, Blöcke und
 * Pyramide sind echt gerechnet, nur Oracle selbst fehlt. Was sie nicht versteht, beantwortet sie wie Oracle mit ORA-00942.
 */
final class FilmDatenbank implements Driver {

    private static final String NS = "http://xmlns.oracle.com/spatial/georaster";

    /** Eine Zeile in {@code GTS_RASTER} mit ihren Blöcken. */
    private static final class Zeile {
        long id;
        String name = "";
        String quelle = "";
        String einheiten;
        String vorlage = "";
        String abschluss = "";
        String metadaten;
        final Map<String, byte[]> bloecke = new HashMap<>();
    }

    private final List<Zeile> zeilen = Collections.synchronizedList(new ArrayList<>());
    private long nummer;
    /** So lange braucht eine Anmeldung, damit sie auch im Film eine ist. */
    private final int warten;

    private FilmDatenbank(int warten) {
        this.warten = warten;
    }

    /** Tritt an die Stelle des Treibers von Oracle. */
    static void anmelden(int warten) throws SQLException {
        for (Driver d : Collections.list(DriverManager.getDrivers())) {
            DriverManager.deregisterDriver(d);
        }
        DriverManager.registerDriver(new FilmDatenbank(warten));
    }

    // ------------------------------------------------------------------ Treiber

    @Override
    public boolean acceptsURL(String url) {
        return url.startsWith("jdbc:oracle:thin:");
    }

    @Override
    public Connection connect(String url, Properties p) throws SQLException {
        if (!acceptsURL(url)) {
            return null;
        }
        try {
            Thread.sleep(warten);
        } catch (InterruptedException ex) {
            throw new SQLException("Abgebrochen", ex);
        }
        Zeile[] offen = {null};
        return neu(Connection.class, (o, m, a) -> switch (m.getName()) {
            case "prepareStatement", "prepareCall" -> anweisung((String) a[0], offen);
            case "createStatement" -> anweisung("", offen);
            case "getAutoCommit" -> Boolean.TRUE;
            case "commit" -> {
                if (offen[0] != null) {
                    zeilen.add(offen[0]);
                    offen[0] = null;
                }
                yield null;
            }
            case "rollback" -> {
                offen[0] = null;
                yield null;
            }
            default -> nichts(m.getReturnType());
        });
    }

    @Override
    public DriverPropertyInfo[] getPropertyInfo(String url, Properties info) { return new DriverPropertyInfo[0]; }

    @Override
    public int getMajorVersion() { return 21; }

    @Override
    public int getMinorVersion() { return 0; }

    @Override
    public boolean jdbcCompliant() { return false; }

    @Override
    public Logger getParentLogger() { return Logger.getGlobal(); }

    // ------------------------------------------------------------------ Anweisungen

    private CallableStatement anweisung(String sql, Zeile[] offen) {
        Map<Integer, Object> p = new HashMap<>();
        return neu(CallableStatement.class, (o, m, a) -> switch (m.getName()) {
            case "setString", "setInt", "setLong", "setBytes" -> {
                p.put((Integer) a[0], a[1]);
                yield null;
            }
            case "execute" -> {
                if (sql.contains("createTemplate")) {
                    offen[0].vorlage = (String) p.get(3);
                } else if (sql.contains("validateGeoRaster")) {
                    offen[0].abschluss = sql;
                    abschliessen(offen[0]);
                }
                yield Boolean.FALSE;
            }
            case "executeUpdate" -> {
                if (sql.contains("_RDT\"")) {
                    offen[0].bloecke.put("0/" + p.get(2) + "/" + p.get(3) + "/" + p.get(4), (byte[]) p.get(9));
                } else {
                    offen[0] = new Zeile();
                    offen[0].id = ++nummer;
                    offen[0].name = (String) p.get(1);
                    offen[0].quelle = (String) p.get(2);
                    offen[0].einheiten = (String) p.get(3);
                }
                yield 1;
            }
            case "getGeneratedKeys" -> ergebnis(List.<Object[]>of(new Object[] {offen[0].id}));
            case "executeQuery" -> ergebnis(frage(sql, p, offen));
            case "getString" -> (Integer) a[0] == 2 ? "TRUE" : null;
            default -> nichts(m.getReturnType());
        });
    }

    private List<Object[]> frage(String sql, Map<Integer, Object> p, Zeile[] offen) throws SQLException {
        if (sql.startsWith("SELECT USER ")) {
            return eins("DB02");
        } else if (sql.contains("product_component_version")) {
            return eins("Oracle Database 21c Enterprise Edition 21.3.0.0.0");
        } else if (sql.contains("SDO_VERSION")) {
            return eins("21.3.0.0.0");
        } else if (sql.contains("COUNT(*) FROM all_sdo_geor_sysdata")) {
            return eins(zeilen.size());
        } else if (sql.contains("FROM all_sdo_geor_sysdata")) {
            return zeilen.stream().map(z -> new Object[] {"DB02", "GTS_RASTER", "RASTER", "GTS_RASTER_RDT", z.id}).toList();
        } else if (sql.contains("COUNT(*)")) {
            return eins(1); // Tabelle, Trigger, Spalten und SRID gibt es
        } else if (sql.contains("all_constraints")) {
            return eins("ID");
        } else if (sql.contains("FROM all_tab_columns")) {
            return List.<Object[]>of(new Object[] {"NAME"}, new Object[] {"EINHEITEN"});
        } else if (sql.contains("rasterID FROM")) {
            return eins(offen[0].id);
        } else if (sql.contains("IS NOT NULL ORDER BY 2")) {
            return zeilen.stream().map(z -> new Object[] {"GTS_RASTER_RDT", z.id, z.metadaten, z.name, Long.toString(z.id)}).toList();
        } else if (sql.startsWith("SELECT XMLSERIALIZE")) {
            return eins(zeile(p.get(2)).metadaten);
        } else if (sql.startsWith("SELECT t.\"NAME\", t.\"EINHEITEN\"")) {
            Zeile z = zeile(p.get(2));
            return List.<Object[]>of(new Object[] {z.name, z.einheiten});
        } else if (sql.startsWith("SELECT rasterBlock")) {
            byte[] b = zeile(p.get(1)).bloecke.get(p.get(2) + "/" + p.get(3) + "/" + p.get(4) + "/" + p.get(5));
            return b == null ? List.of() : List.<Object[]>of(new Object[] {b});
        } else if (sql.startsWith("SELECT columnBlockNumber, rasterBlock")) {
            List<Object[]> out = new ArrayList<>();
            for (int c = (Integer) p.get(5); c <= (Integer) p.get(6); c++) {
                byte[] b = zeile(p.get(1)).bloecke.get(p.get(2) + "/" + p.get(3) + "/" + p.get(4) + "/" + c);
                if (b != null) {
                    out.add(new Object[] {c, b});
                }
            }
            return out;
        }
        throw new SQLException("ORA-00942: Tabelle oder View nicht vorhanden", "42000", 942);
    }

    private Zeile zeile(Object id) throws SQLException {
        return zeilen.stream().filter(z -> z.id == ((Number) id).longValue()).findFirst().orElseThrow(() -> new SQLException("ORA-01403: Keine Daten gefunden"));
    }

    private static List<Object[]> eins(Object o) {
        return List.<Object[]>of(new Object[] {o});
    }

    // ------------------------------------------------------------------ Was in Oracle SDO_GEOR täte

    /** Macht aus Vorlage und Abschluss die Metadaten und rechnet die Pyramide. */
    private static void abschliessen(Zeile z) {
        Matcher d = Pattern.compile("dimSize=\\((\\d+),(\\d+)(?:,(\\d+))?\\) cellDepth=(\\S+) .*blockSize=\\((\\d+),(\\d+)(?:,1)?\\) compression=NONE").matcher(z.vorlage);
        if (!d.find()) {
            throw new IllegalStateException("Nur ungepackt: " + z.vorlage);
        }
        int h = Integer.parseInt(d.group(1));
        int w = Integer.parseInt(d.group(2));
        int baender = d.group(3) == null ? 1 : Integer.parseInt(d.group(3));
        String tiefe = d.group(4);
        int bh = Integer.parseInt(d.group(5));
        int bw = Integer.parseInt(d.group(6));
        Matcher stufen = Pattern.compile("rLevel=(\\d+)").matcher(z.abschluss);
        int n = stufen.find() ? Integer.parseInt(stufen.group(1)) : 0;
        StringBuilder x = new StringBuilder("<georasterMetadata xmlns=\"" + NS + "\"><objectInfo><rasterType>" + (baender == 1 ? 20001 : 21001) + "</rasterType><isBlank>false</isBlank></objectInfo>"
                + "<rasterInfo><cellRepresentation>UNDEFINED</cellRepresentation><cellDepth>" + tiefe + "</cellDepth><totalDimensions>" + (baender == 1 ? 2 : 3) + "</totalDimensions>"
                + "<dimensionSize type=\"ROW\"><size>" + h + "</size></dimensionSize><dimensionSize type=\"COLUMN\"><size>" + w + "</size></dimensionSize>"
                + (baender == 1 ? "" : "<dimensionSize type=\"BAND\"><size>" + baender + "</size></dimensionSize>")
                + "<ULTCoordinate><row>0</row><column>0</column></ULTCoordinate><blocking><type>REGULAR</type><rowBlockSize>" + bh + "</rowBlockSize>"
                + "<columnBlockSize>" + bw + "</columnBlockSize>" + (baender == 1 ? "" : "<bandBlockSize>1</bandBlockSize>") + "</blocking><interleaving>BSQ</interleaving><pyramid>"
                + (n == 0 ? "<type>NONE</type>" : "<type>DECREASE</type><resampling>AVERAGE4</resampling><maxLevel>" + n + "</maxLevel>")
                + "</pyramid><compression><type>NONE</type></compression></rasterInfo>");
        Matcher g = Pattern.compile("georeference\\(gr, (\\d+), 1, SDO_NUMBER_ARRAY\\(([^)]*)\\), SDO_NUMBER_ARRAY\\(([^)]*)\\)\\)").matcher(z.abschluss);
        if (g.find()) {
            lage(x, g.group(1), zahlen(g.group(2)), zahlen(g.group(3)));
        }
        x.append("<layerInfo><layerDimension>BAND</layerDimension>");
        for (int b = 0; b < baender; b++) {
            x.append("<subLayer><layerNumber>").append(b + 1).append("</layerNumber><layerDimensionOrdinate>").append(b)
                    .append("</layerDimensionOrdinate><layerID/></subLayer>");
        }
        x.append("</layerInfo></georasterMetadata>");
        z.metadaten = x.toString();
        boolean kommazahl = tiefe.equals("32BIT_REAL");
        for (int b = 0; b < baender; b++) {
            float[] zellen = lesen(z, b, h, w, bh, bw, kommazahl);
            for (int l = 1; l <= n; l++) {
                int hh = h >> l;
                int ww = w >> l;
                zellen = halbieren(zellen, w >> l - 1, hh, ww);
                boolean klein = hh <= bh / 2 && ww <= bw / 2;
                schreiben(z, l + "/" + b, zellen, hh, ww, klein ? hh : bh, klein ? ww : bw, kommazahl);
            }
        }
    }

    private static BigDecimal[] zahlen(String text) {
        return Arrays.stream(text.split(",\\s*")).map(BigDecimal::new).toArray(BigDecimal[]::new);
    }

    /** x = a · Spalte + b · Zeile + c, y = d · Spalte + e · Zeile + f; Oracle legt die Umkehrung ab. */
    private static void lage(StringBuilder s, String srid, BigDecimal[] xs, BigDecimal[] ys) {
        MathContext mc = MathContext.DECIMAL128;
        BigDecimal det = xs[0].multiply(ys[1]).subtract(xs[1].multiply(ys[0]));
        String zeile = text(ys[0].multiply(xs[2]).subtract(xs[0].multiply(ys[2])).divide(det, mc), ys[0].negate().divide(det, mc), xs[0].divide(det, mc));
        String spalte = text(xs[1].multiply(ys[2]).subtract(ys[1].multiply(xs[2])).divide(det, mc), ys[1].divide(det, mc), xs[1].negate().divide(det, mc));
        String eins = " nVars=\"0\" order=\"0\" nCoefficients=\"1\"><polynomialCoefficients>1</polynomialCoefficients></";
        String drei = " nVars=\"2\" order=\"1\" nCoefficients=\"3\"><polynomialCoefficients>";
        s.append("<spatialReferenceInfo><isReferenced>true</isReferenced><isRectified>true</isRectified><SRID>").append(srid)
                .append("</SRID><modelCoordinateLocation>UPPERLEFT</modelCoordinateLocation><modelType>FunctionalFitting</modelType>")
                .append("<polynomialModel rowOff=\"0\" columnOff=\"0\" xOff=\"0\" yOff=\"0\" zOff=\"0\" rowScale=\"1\" columnScale=\"1\" xScale=\"1\" yScale=\"1\" zScale=\"1\">")
                .append("<pPolynomial pType=\"1\"").append(drei).append(zeile).append("</polynomialCoefficients></pPolynomial>")
                .append("<qPolynomial pType=\"1\"").append(eins).append("qPolynomial><rPolynomial pType=\"1\"").append(drei).append(spalte)
                .append("</polynomialCoefficients></rPolynomial><sPolynomial pType=\"1\"").append(eins).append("sPolynomial></polynomialModel></spatialReferenceInfo>");
    }

    private static String text(BigDecimal... v) {
        StringBuilder s = new StringBuilder();
        for (BigDecimal d : v) {
            s.append(s.isEmpty() ? "" : " ").append(d.signum() == 0 ? "0" : d.stripTrailingZeros().toPlainString());
        }
        return s.toString();
    }

    private static float[] lesen(Zeile z, int band, int h, int w, int bh, int bw, boolean kommazahl) {
        float[] out = new float[h * w];
        for (int y = 0; y < h; y++) {
            for (int c = 0; c < w; c += bw) {
                ByteBuffer b = ByteBuffer.wrap(z.bloecke.get("0/" + band + "/" + y / bh + "/" + c / bw));
                for (int i = 0; i < bw && c + i < w; i++) {
                    int k = y % bh * bw + i;
                    out[y * w + c + i] = kommazahl ? b.getFloat(k * 4) : b.get(k) & 0xFF;
                }
            }
        }
        return out;
    }

    private static void schreiben(Zeile z, String stufe, float[] v, int h, int w, int bh, int bw, boolean kommazahl) {
        for (int r = 0; r * bh < h; r++) {
            for (int c = 0; c * bw < w; c++) {
                ByteBuffer b = ByteBuffer.allocate(bh * bw * (kommazahl ? 4 : 1));
                for (int y = 0; y < bh; y++) {
                    for (int i = 0; i < bw; i++) {
                        int yy = r * bh + y;
                        int xx = c * bw + i;
                        float f = yy < h && xx < w ? v[yy * w + xx] : 0;
                        if (kommazahl) {
                            b.putFloat(f);
                        } else {
                            b.put((byte) Math.round(f));
                        }
                    }
                }
                z.bloecke.put(stufe + "/" + r + "/" + c, b.array());
            }
        }
    }

    /** Das Mittel aus je vier Zellen, leere zählen nicht mit. */
    private static float[] halbieren(float[] v, int breite, int h, int w) {
        float[] out = new float[h * w];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                float summe = 0;
                int n = 0;
                for (int k = 0; k < 4; k++) {
                    float f = v[(2 * y + k / 2) * breite + 2 * x + k % 2];
                    if (!Float.isNaN(f)) {
                        summe += f;
                        n++;
                    }
                }
                out[y * w + x] = n == 0 ? Float.NaN : summe / n;
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ JDBC nachgemacht

    private static ResultSet ergebnis(List<Object[]> zeilen) {
        int[] bei = {-1};
        return neu(ResultSet.class, (o, m, a) -> switch (m.getName()) {
            case "next" -> ++bei[0] < zeilen.size();
            case "getInt" -> ((Number) zeilen.get(bei[0])[(Integer) a[0] - 1]).intValue();
            case "getLong" -> ((Number) zeilen.get(bei[0])[(Integer) a[0] - 1]).longValue();
            case "getBytes" -> zeilen.get(bei[0])[(Integer) a[0] - 1];
            case "getString" -> {
                Object v = zeilen.get(bei[0])[(Integer) a[0] - 1];
                yield v == null ? null : v.toString();
            }
            case "getClob" -> {
                String t = (String) zeilen.get(bei[0])[(Integer) a[0] - 1];
                yield neu(Clob.class, (oo, mm, aa) -> switch (mm.getName()) {
                    case "length" -> (long) t.length();
                    case "getSubString" -> t;
                    default -> nichts(mm.getReturnType());
                });
            }
            default -> nichts(m.getReturnType());
        });
    }

    private static <T> T neu(Class<T> art, InvocationHandler h) {
        return art.cast(Proxy.newProxyInstance(FilmDatenbank.class.getClassLoader(), new Class<?>[] {art}, h));
    }

    private static Object nichts(Class<?> art) {
        return art == boolean.class ? (Object) Boolean.FALSE : art == int.class ? (Object) 0 : art == long.class ? (Object) 0L : null;
    }
}
